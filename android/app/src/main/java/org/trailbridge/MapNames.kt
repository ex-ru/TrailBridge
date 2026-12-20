package org.trailbridge

import java.io.File
import kotlin.math.*
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile

data class MapLabel(val lat:Double,val lon:Double,val text:String,val rank:Int)

object MapNames {
    // Обрезаем замкнутые контуры до границ участка, сохраняя углы.
    private fun clip(a:DoubleArray,r:Region):DoubleArray{
        val b=r.box()
        var line=(0 until a.size-2 step 2).map{doubleArrayOf(a[it],a[it+1])}
        for((i,edge) in listOf(b.minLatitude,b.minLongitude,b.maxLatitude,b.maxLongitude).withIndex()){
            if(line.isEmpty())return doubleArrayOf()
            val axis=i%2
            val out=mutableListOf<DoubleArray>()
            var p=line.last()
            for(q in line){
                val inside=if(i<2)q[axis]>=edge else q[axis]<=edge
                val was=if(i<2)p[axis]>=edge else p[axis]<=edge
                if(inside!=was){
                    val f=(edge-p[axis])/(q[axis]-p[axis])
                    out.add(doubleArrayOf(p[0]+(q[0]-p[0])*f,p[1]+(q[1]-p[1])*f))
                }
                if(inside)out.add(q)
                p=q
            }
            line=out
        }
        if(line.size<3)return doubleArrayOf()
        return DoubleArray(2*(line.size+1)){line[(it/2)%line.size][it%2]}
    }
    fun read(file:File,region:Region,overview:Boolean,land:MutableList<Road>?=null):List<MapLabel>{
        val map=MapFile(file)
        val box=region.box()
        val out=linkedMapOf<String,MapLabel>()
        val z=floor(log2(72000*cos(Math.toRadians(region.lat))/region.km)).toInt().coerceIn(2,if(overview)11 else 15)
        val size=1 shl z
        fun x(l:Double)=((l+180)/360*size).toInt().coerceIn(0,size-1)
        fun y(l:Double)=((1-asinh(tan(Math.toRadians(l)))/PI)*size/2).toInt().coerceIn(0,size-1)
        fun add(lat:Double,lon:Double,name:String?,rank:Int){
            if(name.isNullOrBlank() || !box.contains(lat,lon))return
            val clean=name.substringBefore('\r').substringBefore('\n').trim().take(20)
            if(clean.isEmpty())return
            if((out[clean]?.rank ?: 4)>rank)out[clean]=MapLabel(lat,lon,clean,rank)
        }
        try{
            for(row in y(box.maxLatitude)..y(box.minLatitude))for(col in x(box.minLongitude)..x(box.maxLongitude)){
                val data=map.readMapData(Tile(col,row,z.toByte(),256)) ?: continue
                for(p in data.pois){
                    val rank=when(p.tags.find{it.key=="place"}?.value){
                        "city"->0
                        "town"->1
                        "village","suburb","hamlet","neighbourhood"->2
                        else->continue
                    }
                    add(p.position.latitude,p.position.longitude,p.tags.find{it.key=="name"}?.value,rank)
                }
                if(!overview)for(w in data.ways){
                    if(land!=null && land.size<600 && w.latLongs.size==1){
                        val poly=w.latLongs[0]
                        val kind=when{
                            w.tags.any{it.key=="natural" && it.value=="water" || it.key=="landuse" && it.value=="reservoir"}->1
                            w.tags.any{it.key=="landuse" && it.value=="forest" || it.key=="natural" && it.value=="wood" || it.key=="leisure" && it.value=="park"}->4
                            else->0
                        }
                        if(kind!=0 && poly.size>=4 && poly.first()==poly.last()){
                            val a=DoubleArray(poly.size*2){if(it%2==0)poly[it/2].latitude else poly[it/2].longitude}
                            val clipped=clip(a,region)
                            if(clipped.size>=8)land.add(Road(kind,clipped))
                        }
                    }
                    if(w.tags.none{it.key=="highway"})continue
                    val line=w.latLongs.firstOrNull() ?: continue
                    val center=line.getOrNull(line.size/2) ?: continue
                    add(center.latitude,center.longitude,w.tags.find{it.key=="name"}?.value,3)
                }
            }
        }finally{map.close()}
        return out.values.sortedWith(compareBy<MapLabel>{it.rank}.thenBy{abs(it.lat-region.lat)+abs(it.lon-region.lon)}).take(32)
    }
}
