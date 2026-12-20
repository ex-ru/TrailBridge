package org.trailbridge

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import org.mapsforge.core.graphics.Style
import org.mapsforge.core.model.*
import org.mapsforge.core.util.LatLongUtils
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.cache.*
import org.mapsforge.map.layer.overlay.Polyline
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.model.common.Observer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.File
import java.security.MessageDigest
import kotlin.math.*

data class MapRoute(val file:File,val track:Track)

fun Track.onMap(bounds:DoubleArray)=segments.any { a ->
    (a.indices step 2).any { a[it] in bounds[0]..bounds[2] && a[it+1] in bounds[1]..bounds[3] }
}

fun Region.box():BoundingBox {
    val dy=km/111
    val dx=dy/cos(Math.toRadians(lat))
    return BoundingBox(max(-85.05,lat-dy),max(-180.0,lon-dx),min(85.05,lat+dy),min(180.0,lon+dx))
}

// Карта читает видимые тайлы из .map независимо от ограничений пакета Venu.
class OfflineMap(activity:Activity,file:File,routes:List<MapRoute>):FrameLayout(activity) {
    companion object {
        private var initialized=false

        fun clearCache(activity:Activity,file:File){
            val id=MessageDigest.getInstance("SHA-256").digest(file.canonicalPath.toByteArray()).joinToString(""){"%02x".format(it)}
            File(activity.cacheDir,"trailbridge-map-$id").deleteRecursively()
        }
    }
    private val overviewKeys=setOf("natural","waterway","landuse","boundary","place")
    private val majorRoads=setOf("motorway","trunk","primary","secondary","tertiary","primary_link","motorway_link")
    private fun distance(lat:Double,pixels:Double)=100*density*40075017*cos(Math.toRadians(lat))/pixels
    private val map:MapView
    private val bounds:BoundingBox
    private val density=resources.displayMetrics.density
    private val position get()=map.model.mapViewPosition
    var radius=3.0
        set(value){field=value.coerceIn(0.5,20.0);frame.invalidate()}
    private var areas:List<SavedArea> = emptyList()
    private val frame=object:View(activity){
        val pen=Paint(Paint.ANTI_ALIAS_FLAG)
        private fun point(lat:Double,lon:Double)=map.mapViewProjection.toPixels(LatLong(lat,lon))
        override fun onDraw(canvas:Canvas){
            val lat=position.center.latitude
            val pixels=map.model.displayModel.tileSize*position.scaleFactor
            val r=(radius*1000*pixels/(40075017*cos(Math.toRadians(lat)))).toFloat()
            val x=width/2f;val y=height/2f
            pen.style=Paint.Style.FILL
            pen.color=0x20288767
            canvas.drawRect(x-r,y-r,x+r,y+r,pen)
            pen.style=Paint.Style.STROKE
            pen.strokeWidth=2*density;pen.color=0xff006857.toInt()
            canvas.drawRect(x-r,y-r,x+r,y+r,pen)
            pen.strokeWidth=1.5f*density
            canvas.drawCircle(x,y,r,pen)
            pen.style=Paint.Style.FILL
            pen.color=0xffffffff.toInt();canvas.drawCircle(x,y,5*density,pen)
            pen.color=0xff006857.toInt();canvas.drawCircle(x,y,3*density,pen)
            for(area in areas){
                val b=area.region.box()
                val nw=point(b.maxLatitude,b.minLongitude) ?: continue
                val se=point(b.minLatitude,b.maxLongitude) ?: continue
                pen.color=0xffbff581.toInt();pen.style=Paint.Style.STROKE;pen.strokeWidth=2*density
                canvas.drawRect(RectF(nw.x.toFloat(),nw.y.toFloat(),se.x.toFloat(),se.y.toFloat()),pen)
            }
            val metres=distance(lat,pixels)
            val caption=if(metres>=1000)"%.1f км".format(metres/1000) else "%.0f м".format(metres)
            pen.style=Paint.Style.FILL;pen.color=0xe6163431.toInt()
            canvas.drawRoundRect(8*density,8*density,224*density,43*density,8*density,8*density,pen)
            pen.textSize=13*density;pen.color=0xffffffff.toInt()
            canvas.drawText(caption+(if(metres<100)"  ·  Детали" else "  ·  Обзор"),16*density,27*density,pen)
            canvas.drawLine(16*density,35*density,116*density,35*density,pen)
            startPoint?.let{a->
                val p=map.mapViewProjection.toPixels(LatLong(a.lat,a.lon)) ?: return@let
                pen.color=0xffe44324.toInt()
                canvas.drawCircle(p.x.toFloat(),p.y.toFloat(),7*density,pen)
                pen.strokeWidth=2*density;pen.style=Paint.Style.STROKE
                canvas.drawLine(p.x.toFloat(),p.y.toFloat(),x,y,pen)
            }
        }
    }
    var startPoint:Region?=null
        set(value){field=value;frame.invalidate()}
    private val observer=Observer{frame.postInvalidateOnAnimation()}
    init{
        if(!initialized){AndroidGraphicFactory.createInstance(activity.application);initialized=true}
        val graphics=AndroidGraphicFactory.INSTANCE
        val source=object:MapFile(file){
            override fun readMapData(tile:Tile):org.mapsforge.map.datastore.MapReadResult? {
                val data=super.readMapData(tile) ?: return null
                val lat=tile.boundingBox.centerPoint.latitude
                if(distance(lat,tile.tileSize.toDouble()*(1 shl tile.zoomLevel.toInt()))>=100){
                    data.pois.removeAll { p->p.tags.none{it.key=="place"} }
                    data.ways.removeAll { way->way.tags.none{
                        it.key in overviewKeys || it.key=="highway" && it.value in majorRoads
                    }}
                }
                return data
            }
        }
        bounds=source.boundingBox()
        map=MapView(activity)
        map.setBuiltInZoomControls(false)
        map.isClickable=true
        map.setZoomLevelMin(2)
        map.setZoomLevelMax(19)
        position.mapLimit=bounds
        val cacheId=MessageDigest.getInstance("SHA-256").digest(file.canonicalPath.toByteArray()).joinToString(""){"%02x".format(it)}
        val cacheDir=File(activity.cacheDir,"trailbridge-map-$cacheId").apply{mkdirs()}
        val cache=TwoLevelTileCache(InMemoryTileCache(32),FileSystemTileCache(320,cacheDir,graphics,true))
        val renderer=TileRendererLayer(cache,source,position,graphics)
        renderer.setXmlRenderTheme(MapsforgeThemes.DEFAULT)
        map.addLayer(renderer)
        val paint=graphics.createPaint().apply{
            setColor(0xffe44324.toInt());setStyle(Style.STROKE);setStrokeWidth(3.5f*density)
        }
        for(route in routes)for(segment in route.track.segments){
            val line=Polyline(paint,graphics)
            line.setPoints((segment.indices step 2).map{LatLong(segment[it],segment[it+1])})
            map.addLayer(line)
        }
        addView(map,-1,-1);addView(frame,-1,-1)
        position.addObserver(observer)
        position.center=bounds.centerPoint
    }
    fun showAreas(value:List<SavedArea>){areas=value.toList();frame.invalidate()}
    fun selection()=position.center.let{Region(it.latitude,it.longitude,radius)}
    fun zoom(delta:Int){
        position.zoom(delta.toByte(),false)
    }
    fun fit(box:BoundingBox=bounds){
        if(width==0 || height==0){post{fit(box)};return}
        position.center=box.centerPoint
        val size=Dimension((width*0.88).toInt(),(height*0.88).toInt())
        position.setZoomLevel(LatLongUtils.zoomForBounds(size,box,map.model.displayModel.tileSize).toInt().coerceIn(2,18).toByte(),false)
    }
    fun close(){position.removeObserver(observer);map.destroyAll()}
}
