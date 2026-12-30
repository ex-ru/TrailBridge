package org.trailbridge

import java.io.File
import kotlin.math.*
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile

data class Road(val kind: Int, val coords: DoubleArray)
data class MapOptions(val corridor:Int=1000,val detail:Int=2,
    val layers:Set<Int> = setOf(1,2,3,4,6,7,8,9),val along:Boolean=true)

object Atlas {
    fun bounds(file: File): DoubleArray {
        val map = MapFile(file)
        try {
            val b = map.boundingBox()
            return doubleArrayOf(b.minLatitude, b.minLongitude, b.maxLatitude, b.maxLongitude)
        } finally { map.close() }
    }

    private fun kind(key:String, value:String):Int = when (key) {
        "highway" -> when(value) {
            "motorway","trunk","primary","secondary","tertiary","primary_link","motorway_link" -> 2
            "residential","living_street","service","unclassified","pedestrian" -> 3
            "track","path","bridleway","steps","footway","cycleway" -> 4
            else -> 0
        }
        "natural" -> if(value == "water" || value == "coastline") 1 else 0
        "waterway" -> if(value == "river" || value == "stream" || value == "canal") 1 else 0
        else -> 0
    }

    fun outline(file:File):Pair<Region,List<Road>> {
        val b=bounds(file)
        val cy=(b[0]+b[2])/2
        val cx=(b[1]+b[3])/2
        val km=max(b[2]-b[0],(b[3]-b[1])*cos(Math.toRadians(cy)))*56.0
        val region=Region(cy,cx,max(1.0,km))
        return region to lines(file,cy,cx,region.km,true)
    }

    /**
     * Дороги и вода страны для средних масштабов. Чем крупнее страна, тем грубее исходный масштаб.
     * Виды здесь означают важность: 1 — берег, 2 — крупные дороги, 3 — местные дороги, 4 — реки и озёра.
     */
    fun network(file:File,country:Region):List<Road> {
        for(z in 12 downTo 6){
            try{return extract(file,country.lat,country.lon,country.km,true,null,null,z,2000,600000,true)}
            catch(_:Dense){continue}
        }
        return emptyList()
    }

    fun lines(file:File, lat:Double, lon:Double, radiusKm:Double,overview:Boolean=false,track:Track?=null,options:MapOptions?=null):List<Road> {
        if(options==null && !overview)return extract(file,lat,lon,radiusKm,false,track,null,if(track==null && radiusKm>6)12 else 14)
        val start=if(overview)floor(log2(75000*cos(Math.toRadians(lat))/radiusKm)).toInt().coerceIn(2,13)
            else if(radiusKm>10 && (track==null || !options!!.along))13 else 14
        for(z in start downTo 2){
            try{return extract(file,lat,lon,radiusKm,overview,track,options,z)}
            catch(_:Dense){continue}
        }
        return emptyList()
    }

    /**
     * Здания лежат в карте только на 15-м масштабе, дороги участка берём с 14-го и мельче.
     * Читаем вокруг центра всё шире, пока не наберётся [enough]: в городе участок целиком слишком велик.
     */
    fun buildings(file:File,region:Region,track:Track?,options:MapOptions,enough:Int):List<Road> {
        fun read(km:Double,t:Track?)=try{
            extract(file,region.lat,region.lon,km,false,t,options.copy(layers=setOf(7)),15,2400,600000)
        }catch(_:Dense){null}
        if(track!=null && options.along)read(region.km,track)?.let{return it}
        var found=emptyList<Road>()
        var km=min(1.5,region.km)
        while(true){
            found=read(km,null) ?: return found
            if(found.size>=enough || km>=region.km)return found
            km=min(km*2,region.km)
        }
    }
    // Соседние тайлы повторяют одну и ту же линию. Для сравнения хватает 64-битного отпечатка.
    private fun mark(kind:Int,a:List<Double>):Long{
        var n=kind+1L
        for(v in a)n=(n xor (v*1e5).roundToInt().toLong())*1099511628211L+(n ushr 29)
        return n
    }
    private class Dense:IllegalArgumentException("Для этого масштаба слишком много объектов")
    private fun extract(file:File,lat:Double,lon:Double,radiusKm:Double,overview:Boolean,track:Track?,options:MapOptions?,zoom:Int,tiles:Int=600,
        points:Int=if(overview)95000 else if(options!=null)300000 else 190000,graded:Boolean=false):List<Road>{
        require(lat in -85.0..85.0 && lon in -180.0..180.0 && radiusKm>=0.5 && (overview || radiusKm<=20))
        val dy = radiusKm / 111.0
        val dx = dy / cos(Math.toRadians(lat))
        val s = lat-dy; val n = lat+dy; val w = lon-dx; val e = lon+dx
        require(overview || (w >= -180 && e <= 180 && n < 85.05 && s > -85.05)) { "Сместите центр карты" }

        val size = 1 shl zoom
        fun x(l:Double) = ((l+180)/360*size).toInt().coerceIn(0,size-1)
        fun y(l:Double) = ((1-asinh(tan(Math.toRadians(l)))/PI)*size/2).toInt().coerceIn(0,size-1)
        val cols = x(w)..x(e); val rows = y(min(85.05,n))..y(max(-85.05,s))
        val window=if(track!=null && (options?.along ?: (radiusKm>3))) Corridor(track,lat,lon,radiusKm,(options?.corridor ?: 250)/250) else null
        if(cols.count().toLong()*rows.count()>(if(window==null)tiles else 6000))throw Dense()
        val map = MapFile(file)
        try {
            val b = map.boundingBox()
            require(b.contains(lat, lon)) { "Центр вне карты. Выберите другую область" }
            val seen = HashSet<Long>()
            val out = ArrayList<Road>()
            var count = 0
            for (row in rows) for (col in cols) {
                if(window!=null && zoom>=14){
                    val ty=Math.toDegrees(atan(sinh(PI*(1.0-2.0*(row+0.5)/size))))
                    val tx=(col+0.5)*360/size-180
                    if(!window.intersects(ty,tx))continue
                }
                val data = map.readMapData(Tile(col,row,zoom.toByte(),256)) ?: continue
                if(options!=null)for(p in data.pois){
                    val a=p.position.latitude; val bLon=p.position.longitude
                    if(a !in s..n || bLon !in w..e || window?.close(listOf(a,bLon))==false)continue
                    val type=when{
                        p.tags.any{it.key=="natural" && it.value=="spring" || it.key=="amenity" && it.value=="drinking_water"}->8
                        p.tags.any{it.key=="tourism" || it.key=="natural" && it.value=="peak" || it.key=="amenity" && it.value=="shelter"}->9
                        else->continue
                    }
                    if(type in options.layers && seen.add(mark(type,listOf(a,bLon))))
                        out.add(Road(type,doubleArrayOf(a,bLon,a,bLon)))
                }
                for (way in data.ways) {
                    var k = 0
                    for (tag in way.tags) {
                        k = when{
                            options!=null && tag.key=="highway" && tag.value=="track"->6
                            options!=null && tag.key=="building"->7
                            graded && tag.key=="highway" && tag.value=="tertiary"->3
                            graded && kind(tag.key,tag.value)==1 && tag.value!="coastline"->4
                            else->kind(tag.key, tag.value)
                        }
                        if (k != 0) break
                    }
                    if (k == 0 || (overview && !graded && k>2) || (options!=null && k !in options.layers)) continue
                    // Внутренние дворы зданий часам не нужны.
                    for (line in if(k==7)way.latLongs.take(1) else way.latLongs.asList()) {
                        val part = ArrayList<Double>()
                        fun flush() {
                            if (part.size>=4 && (window==null || window.close(part)) &&
                                seen.add(mark(k,part))) {
                                count += part.size/2
                                if(count>points)throw Dense()
                                out.add(Road(k,part.toDoubleArray()))
                            }
                            part.clear()
                        }
                        for (i in 1 until line.size) {
                            val a = line[i-1]; val z = line[i]
                            val vx = z.longitude-a.longitude; val vy = z.latitude-a.latitude
                            var lo = 0.0; var hi = 1.0
                            fun clip(p:Double,q:Double):Boolean {
                                if (p == 0.0) return q >= 0.0
                                if (p < 0) lo = max(lo,q/p) else hi = min(hi,q/p)
                                return lo <= hi
                            }
                            if (!clip(-vx,a.longitude-w) || !clip(vx,e-a.longitude) ||
                                !clip(-vy,a.latitude-s) || !clip(vy,n-a.latitude) || lo == hi) {
                                flush(); continue
                            }
                            if (part.isEmpty()) {
                                part.add(a.latitude+vy*lo); part.add(a.longitude+vx*lo)
                            }
                            part.add(a.latitude+vy*hi); part.add(a.longitude+vx*hi)
                            if (hi < 1.0) flush()
                        }
                        flush()
                    }
                }
            }
            return out
        } finally { map.close() }
    }
}

// Сетка 250 м. Храним только ячейки вдоль GPX и их соседей, даже для длинных маршрутов.
private class Corridor(track:Track,private val lat:Double,private val lon:Double, km:Double,width:Int){
    private val cells=HashSet<Long>()
    private val factor=444*cos(Math.toRadians(lat))
    private fun y(v:Double)=floor((v-lat)*444).toInt()
    private fun x(v:Double)=floor((v-lon)*factor).toInt()
    private fun key(r:Int,c:Int)=r.toLong()*1000000+c
    init{
        val visited=HashSet<Long>()
        for(a in track.segments)for(i in a.indices step 2){
            val r=y(a[i]);val c=x(a[i+1])
            require(max(abs(r),abs(c))<=km*4+2){"Маршрут выходит за границы выбранной области"}
            val prev=max(0,i-2)
            val dr=y(a[prev])-r; val dc=x(a[prev+1])-c
            val steps=max(1,max(abs(dr),abs(dc)))
            for(j in 0..steps){
                val cy=r+dr*j/steps;val cx=c+dc*j/steps
                if(!visited.add(key(cy,cx)))continue
                for(u in -width..width)for(v in -width..width)
                    if(u*u+v*v<=width*width+1)cells.add(key(cy+u,cx+v))
            }
        }
    }
    fun intersects(lat:Double,lon:Double):Boolean{
        val r=y(lat);val c=x(lon)
        for(u in -6..6)for(v in -6..6)if(key(r+u,c+v) in cells)return true
        return false
    }
    fun close(a:List<Double>):Boolean{
        for(i in a.indices step 2){
            val r=y(a[i]);val c=x(a[i+1])
            if(key(r,c) in cells)return true
            if(i==0)continue
            val dr=y(a[i-2])-r; val dc=x(a[i-1])-c
            val steps=max(abs(dr),abs(dc))
            for(j in 1 until steps)if(key(r+dr*j/steps,c+dc*j/steps) in cells)return true
        }
        return false
    }
}
