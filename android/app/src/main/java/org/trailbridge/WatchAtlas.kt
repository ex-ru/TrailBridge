package org.trailbridge

import java.io.File
import kotlin.math.*

/** T4. Один атомарный набор, у каждой части собственный центр координат. */
object WatchAtlas {
    private fun number(v:Int,n:Int)=v.toString().padStart(n,'0')
    private fun origin(r:Region)=number((r.lat*1e5).roundToInt()+9000000,8)+number((r.lon*1e5).roundToInt()+18000000,8)
    private fun meta(r:Region)=origin(r)+number((r.km*1000).roundToInt(),5)
    private fun code(n:Int)=buildString{
        for(s in listOf(12,6,0))append((48+((n shr s) and 63)).toChar())
    }
    private fun name(s:String)=s.filterNot{it.isSurrogate()}.trim().ifEmpty{"—"}.take(22).map{code(it.code)}.joinToString("")
    private fun fills(r:Region,roads:List<Road>,limit:Int,preview:MutableList<Road>?):List<String>{
        val result=mutableListOf<String>()
        val c=cos(Math.toRadians(r.lat))
        val seen=hashSetOf<String>()
        val header=origin(r)+"00001F"
        val body=StringBuilder()
        fun area(a:DoubleArray)=abs((2 until a.size step 2).sumOf{i->a[i-2]*a[i+1]-a[i]*a[i-1]})
        for(road in roads.sortedByDescending{area(it.coords)}){
            var eps=max(2.0,r.km*1.6)
            var a=BundleCodec.simplify(road.coords,c,eps)
            while(a.size>128){eps*=1.6;a=BundleCodec.simplify(road.coords,c,eps)}
            if(a.size<8 || area(a)<1e-8)continue
            val record=buildString{
                append((48+road.kind).toChar());append((48+a.size/128).toChar());append((48+(a.size/2)%64).toChar())
                for(i in a.indices){
                    val offset=(a[i]*1e5).roundToInt()-((if(i%2==0)r.lat else r.lon)*1e5).roundToInt()
                    append(code(offset+131072))
                }
            }
            if(!seen.add(record))continue
            if(body.length+record.length>720){
                result.add(header+body);body.clear()
                if(result.size==limit)return result
            }
            preview?.add(Road(road.kind,a))
            body.append(record)
        }
        if(body.isNotEmpty())result.add(header+body)
        return result
    }
    private fun overview(r:Region,roads:List<Road>):List<String>{
        val factor=ceil(r.km/(111*cos(Math.toRadians(r.lat)))*1e5/131000).toInt().coerceIn(1,200)
        val head=origin(r)+number(factor,5)+"O"
        val result=mutableListOf<String>()
        val body=StringBuilder()
        val c=cos(Math.toRadians(r.lat))
        val ranked=roads.map{Road(it.kind,BundleCodec.simplify(it.coords,c,max(12.0,r.km*1.1)))}
            .sortedByDescending{road->val a=road.coords;hypot(a.first()-a[a.size-2],(a[1]-a.last())*c)}
        var room=28*665
        val lines=ranked.filter{road->
            val bytes=3*road.coords.size+3
            if(bytes<=room){room-=bytes;true}else false
        }.sortedBy{road->
            val a=road.coords
            floor((a[0]-r.lat)*444/r.km)*100+floor((a[1]-r.lon)*444*c/r.km)
        }
        for(line in lines){
            val a=line.coords
            var i=0
            while(i<a.size-2){
                val end=min(i+228,a.size)
                val count=(end-i)/2
                if(body.length+3+6*count>720){
                    result.add(head+body);body.clear()
                    if(result.size==28)return result
                }
                body.append((48+line.kind).toChar()).append((48+count/64).toChar()).append((48+count%64).toChar())
                for(j in i until end){
                    val offset=(a[j]-if(j%2==0)r.lat else r.lon)*1e5/factor
                    body.append(code(offset.roundToInt().coerceIn(-131072,131071)+131072))
                }
                i=end-2
            }
        }
        if(body.isNotEmpty())result.add(head+body)
        return result
    }
    fun build(file:File,title:String,regions:List<SavedArea>,routes:List<Track>,settings:MapOptions,linked:Map<String,Track> = emptyMap()):ParcelMap{
        require(regions.size<=12 && routes.size<=12){"Выберите до 12 участков и 12 GPX за одну отправку"}
        val (country,roads)=Atlas.outline(file)
        val frames=mutableListOf(origin(country)+number(ceil(country.km).toInt(),5)+"C"+name(title))
        val base=overview(country,roads)
        val labels=linkedSetOf<String>()
        val captions=mutableListOf<MapLabel>()
        val ground=mutableListOf<Road>()
        fun labelsFor(r:Region,all:Boolean){
            val land=mutableListOf<Road>()
            val names=MapNames.read(file,r,all,land)
            if(!all)frames+=fills(r,land,if(regions.size>4)1 else 3,ground.takeIf{regions.first().region==r})
            val buf=StringBuilder()
            val head=meta(if(all)country.copy(km=1.0) else r)+"N"
            for(p in names.take(if(all)32 else min(32,128/max(1,regions.size)))){
                if(all || regions.firstOrNull()?.region==r)captions.add(p)
                val text=name(p.text)
                val record=origin(Region(p.lat,p.lon,1.0))+p.rank+number(text.length,2)+text
                if(!labels.add(record))continue
                if(buf.length+record.length>720){frames+=head+buf;buf.clear()}
                buf.append(record)
            }
            if(buf.isNotEmpty())frames+=head+buf
        }
        labelsFor(country,true)
        var omitted=0
        val preview=mutableListOf<Road>()
        var vertices=0
        val routeStart=frames.size
        for(t in routes){
            val r=BundleCodec.around(t)
            val gpx=BundleCodec.prepare(r,emptyList(),t,settings)
            vertices+=gpx.lines.sumOf{it.coords.size/2}
            require(vertices<=6000){"В выбранных GPX более 6000 точек после упрощения. Выберите меньше маршрутов"}
            frames+=meta(r)+"R"+name(t.name)
            frames+=gpx.packets.map{meta(r)+"G"+it.drop(36)}
            if(preview.isEmpty())preview+=gpx.lines
        }
        val routeCount=frames.size-routeStart
        regions.forEach{labelsFor(it.region,false)}
        frames+=base
        val budget=when(settings.detail){0->96;1->208;else->384}
        val room=budget-(12-routeCount).coerceAtLeast(0)
        for((i,area) in regions.withIndex()){
            val r=area.region
            frames+=meta(r)+"A"+name(area.name.ifBlank{"Участок "+(i+1)})
            val cap=(max(room,frames.size+(regions.size-i)*4)-frames.size)/(regions.size-i)-1
            val t=area.route?.let{linked[it]}?.takeIf{track->
                val box=r.box()
                track.segments.all{a->(a.indices step 2).all{k->box.contains(a[k],a[k+1])}}
            }
            val ways=Atlas.lines(file,r.lat,r.lon,r.km,track=t,options=if(t!=null)settings else settings.copy(along=false))
            require(ways.isNotEmpty()){"Нет выбранных дорог для участка «"+area.title()+"». Проверьте слои и границы."}
            val pack=BundleCodec.prepare(r,ways,null,settings,cap.coerceAtLeast(2),listOfNotNull(t))
            frames+=pack.packets.map{meta(r)+"D"+it.drop(36)}
            omitted+=pack.omitted
            if(i==0){preview.clear();preview+=pack.lines}
        }
        require(frames.size<=384){"Для всех GPX не хватает памяти часов. Выберите меньше маршрутов"}
        if(regions.isNotEmpty() && routes.isNotEmpty()){
            val box=regions.first().region.box()
            for(t in routes)for(a in t.segments)if(box.contains(a[0],a[1]))preview.add(Road(5,a))
        }
        var hash=0
        for(frame in frames)for(ch in frame)hash=(hash*31+ch.code)%1000003
        val packets=frames.mapIndexed{i,s->"T4"+number(hash,7)+number(i,3)+number(frames.size,3)+s}
        return ParcelMap(regions.firstOrNull()?.region ?: routes.firstOrNull()?.let{BundleCodec.around(it)} ?: country,
            preview.ifEmpty{roads},packets,omitted,captions,ground)
    }
}
