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
    fun build(file:File,title:String,regions:List<SavedArea>,routes:List<Track>,settings:MapOptions,linked:Map<String,Track> = emptyMap()):ParcelMap{
        require(regions.size<=12 && routes.size<=12){"Выберите до 12 участков и 12 GPX за одну отправку"}
        val (country,roads)=Atlas.outline(file)
        val frames=mutableListOf(origin(country)+number(ceil(country.km).toInt(),5)+"C"+name(title))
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
        // Слои страны идут раньше слоёв участка: часы закрывают их фоном там, где есть свой участок.
        // P показывает страну целиком, K — от 160 м до 10 км в полуэкране.
        val network=Atlas.network(file,country)
        val c=cos(Math.toRadians(country.lat))
        frames+=TilePack.country(network.filter{it.kind<3},c,country.km,12,'P',listOf(120.0,200.0,300.0,450.0))
        frames+=TilePack.country(network,c,country.km,when(settings.detail){0->44;1->64;else->88},'K',listOf(15.0,25.0,40.0,60.0,90.0))
        regions.forEach{labelsFor(it.region,false)}
        val budget=when(settings.detail){0->160;1->320;else->384}
        val room=budget-(12-routeCount).coerceAtLeast(0)
        val plain=settings.copy(layers=settings.layers-7)
        class Part(val r:Region,val track:Track?,val near:Nearby,val houses:List<Road>,var roads:List<String> = emptyList())
        val parts=regions.map{area->
            val r=area.region
            val t=area.route?.let{linked[it]}?.takeIf{track->
                val box=r.box()
                track.segments.all{a->(a.indices step 2).all{k->box.contains(a[k],a[k+1])}}
            }
            val near=Nearby(r,t?.segments.orEmpty())
            Part(r,t,near,if(7 !in settings.layers)emptyList() else Buildings.usable(
                Atlas.buildings(file,r,t,settings,Buildings.MANY),cos(Math.toRadians(r.lat)),settings.detail)
                .map{it to near.priority(it)}.sortedBy{it.second}.map{it.first})
        }
        // Дороги важнее зданий: зданиям отложена часть кадров и достаётся всё, что дороги не заняли.
        val aside=min(when(settings.detail){0->20;1->56;else->60},parts.sumOf{(it.houses.size+59)/60})
        val total=max(room,frames.size+regions.size*4)
        var used=frames.size
        var firstRoads=emptyList<Road>()
        for((i,area) in regions.withIndex()){
            val part=parts[i];val r=part.r;val t=part.track;val near=part.near
            val cap=((max(total-aside,used+(regions.size-i)*4)-used)/(regions.size-i)-1).coerceAtLeast(3)
            val ways=Atlas.lines(file,r.lat,r.lon,r.km,track=t,options=if(t!=null)plain else plain.copy(along=false))
            require(ways.isNotEmpty()){"Нет выбранных дорог для участка «"+area.title()+"». Проверьте слои и границы."}
            // Средний слой покрывает весь участок, даже если подробности взяты только вдоль маршрута.
            val wide=if(t==null)ways else Atlas.lines(file,r.lat,r.lon,r.km,
                options=plain.copy(along=false))
            val middle=TilePack.middle(if(2 in settings.layers)wide else wide+
                Atlas.lines(file,r.lat,r.lon,r.km,options=MapOptions(layers=setOf(2),along=false)),
                cos(Math.toRadians(r.lat)),max(2,cap*2/5))
            val eps=when(settings.detail){0->8.0;1->3.0;else->1.2}
            val pack=TilePack.detail(ways.map{it to near.priority(it)}.sortedBy{it.second}.map{it.first},
                cos(Math.toRadians(r.lat)),eps,(cap-middle.size).coerceAtLeast(2),when(settings.detail){0->4;1->2;else->1})
            omitted+=pack.omitted
            if(i==0)firstRoads=pack.lines
            part.roads=middle+pack.frames
            used+=1+part.roads.size
        }
        var homeless=0
        for((i,p) in parts.withIndex()){
            val pack=Buildings.pack(p.houses,cos(Math.toRadians(p.r.lat)),if(settings.detail==2)1.5 else 2.0,(total-used)/(parts.size-i))
            // Здания раньше дорог: часы рисуют кадры по порядку, и дороги остаются сверху.
            frames+=meta(p.r)+"A"+name(regions[i].name.ifBlank{"Участок "+(i+1)})
            frames+=pack.frames
            frames+=p.roads
            used+=pack.frames.size
            homeless+=pack.omitted
            if(i==0){preview.clear();preview+=pack.lines;preview+=firstRoads}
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
            preview.ifEmpty{roads},packets,omitted,captions,ground,homeless)
    }
}
