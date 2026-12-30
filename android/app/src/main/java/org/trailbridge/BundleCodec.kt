package org.trailbridge

import kotlin.math.*

data class Region(val lat:Double,val lon:Double,val km:Double)
data class ParcelMap(val region:Region, val lines:List<Road>, val packets:List<String>, val omitted:Int, val names:List<MapLabel> = emptyList(), val ground:List<Road> = emptyList(),
    /** Сколько зданий не вошло. */ val houses:Int=0)

/** Порядок важности: тропы и источники у маршрута, местные улицы в центре, затем остальное. */
internal class Nearby(region:Region,tracks:List<DoubleArray>){
    private val lat=region.lat;private val lon=region.lon;private val km=region.km
    private val c=cos(Math.toRadians(lat))
    private val cells=HashSet<Long>()
    private fun cell(y:Int,x:Int)=y.toLong()*1000000+x
    private fun row(y:Double)=floor((y-lat)*444).toInt()
    private fun col(x:Double)=floor((x-lon)*444*c).toInt()
    init{
        for(a in tracks)for(i in a.indices step 2){
            val prev=max(0,i-2)
            val steps=max(1,max(abs(row(a[i])-row(a[prev])),abs(col(a[i+1])-col(a[prev+1]))))
            for(j in 0..steps) {
                val f=j.toDouble()/steps
                val y=row(a[prev]*(1-f)+a[i]*f); val x=col(a[prev+1]*(1-f)+a[i+1]*f)
                for(u in -1..1) for(v in -1..1) cells.add(cell(y+u,x+v))
            }
        }
    }
    fun priority(road:Road):Double {
        val a=road.coords
        var near=false;var d=Double.MAX_VALUE
        for(i in a.indices step 2){
            if(cell(row(a[i]),col(a[i+1])) in cells) near=true
            d=min(d,max(abs(a[i]-lat),abs(a[i+1]-lon)*c))
        }
        val rank=when {
            near && road.kind in listOf(4,6,8,9) -> 0
            near -> 1
            road.kind==2 -> 2
            road.kind==4 || road.kind==6 -> 3
            road.kind==1 -> 4
            else -> 5
        }
        // Reserve the inner quarter for local streets before distant main roads.
        if (!near && d*111.0 < km*0.25) return 2.0 + d*111.0/km + rank*0.01
        return rank + 1.0 + d - (if (near) 1.0 else 0.0)
    }
}

object BundleCodec {
    private const val CAP = 32
    private fun decimal(v:Int,n:Int) = v.toString().padStart(n,'0')
    private fun symbol(v:Int) = (48 + (v and 63)).toChar()

    fun around(track: Track):Region {
        var s=90.0; var n=-90.0; var w=180.0; var e=-180.0
        for (a in track.segments) for(i in a.indices step 2) {
            s=min(s,a[i]); n=max(n,a[i]); w=min(w,a[i+1]); e=max(e,a[i+1])
        }
        val lat=(s+n)/2
        return Region(lat,(w+e)/2,ceil(max(n-s,(e-w)*cos(Math.toRadians(lat)))*55.6+0.4).coerceIn(1.0,20.0))
    }

    // Iterative Ramer-Douglas-Peucker. Never join separate GPX segments.
    internal fun simplify(a:DoubleArray, cosLat:Double, metres:Double):DoubleArray {
        if (a.size <= 4) return a
        val keep = BooleanArray(a.size)
        val stack = ArrayDeque<Pair<Int,Int>>()
        keep[0]=true; keep[a.size-2]=true
        stack.add(0 to a.size-2)
        while(stack.isNotEmpty()) {
            val (i,j)=stack.removeLast()
            val vx=(a[j+1]-a[i+1])*cosLat; val vy=a[j]-a[i]
            val denom=max(1e-22,vx*vx+vy*vy)
            var best=(metres/111000).pow(2); var idx=-1
            for(k in i+2 until j step 2) {
                val x=(a[k+1]-a[i+1])*cosLat; val y=a[k]-a[i]
                val t=((vx*x+vy*y)/denom).coerceIn(0.0,1.0)
                val d=(x-t*vx)*(x-t*vx)+(y-t*vy)*(y-t*vy)
                if(d>best){best=d;idx=k}
            }
            if(idx>=0){keep[idx]=true;stack.add(i to idx);stack.add(idx to j)}
        }
        val result=DoubleArray(keep.count{it}*2)
        var at=0
        for(i in a.indices step 2) if(keep[i]){result[at++]=a[i];result[at++]=a[i+1]}
        return result
    }

    fun prepare(region:Region, roads:List<Road>, track:Track?, options:MapOptions?=null,frameLimit:Int=384,priorityTracks:List<Track> = emptyList()):ParcelMap {
        val (lat,lon,km)=region
        require(lat in -85.0..85.0 && lon in -180.0..180.0 && km in 0.5..20.0)
        val cy=(lat*1e5).roundToInt(); val cx=(lon*1e5).roundToInt()
        val meta=decimal(cy+9000000,8)+decimal(cx+18000000,8)+decimal((km*1000).roundToInt(),5)
        val c=cos(Math.toRadians(lat))
        val bodies=mutableListOf(StringBuilder())
        val selected=mutableListOf<Road>()
        val route=track?.segments.orEmpty().map{ Road(5,simplify(it,c,2.5)) }
        val cap=min(frameLimit,when(options?.detail){0->48;1->120;2->384;else->CAP})
        if(track!=null)for(a in track.segments)for(i in a.indices step 2)
            require(abs(a[i]-lat)*111 <= km+0.01 && abs(a[i+1]-lon)*111*c <= km+0.01) {
                "Маршрут выходит за границы. Выберите область по GPX или увеличьте радиус"
            }
        val near=Nearby(region,route.map{it.coords}+priorityTracks.flatMap{it.segments})
        fun append(r:Road):Boolean {
            val a=r.coords
            var start=0
            while(start < a.size-2) {
                val end=min(a.size,start+230)
                val count=(end-start)/2
                if(bodies.last().length+3+6*count>720){
                    if(bodies.size==cap) return false
                    bodies.add(StringBuilder())
                }
                val buf=bodies.last()
                buf.append(symbol(r.kind)).append(symbol(count shr 6)).append(symbol(count))
                for(i in start until end){
                    val v=(a[i]*1e5).roundToInt()-(if(i%2==0)cy else cx)+131072
                    require(v in 0..262143){"Уменьшите радиус на этой широте"}
                    buf.append(symbol(v shr 12)).append(symbol(v shr 6)).append(symbol(v))
                }
                selected.add(Road(r.kind,a.copyOfRange(start,end)))
                start=end-2
            }
            return true
        }
        for(r in route) require(append(r)) {"GPX слишком подробный для часов. Разделите маршрут"}
        if(options!=null)require(route.sumOf{it.coords.size/2}<=2400 && selected.size<=120){
            "Слишком сложный GPX. Разделите маршрут на этапы"
        }
        var omitted=0
        val tiles=linkedMapOf<Long,MutableList<Road>>()
        val fills=HashMap<Long,Int>()
        var framesUsed=if(route.isEmpty())0 else bodies.size
        for((road,score) in roads.map{it to near.priority(it)}.sortedBy{it.second}) {
            if(bodies.size==cap && bodies.last().length>705){omitted++;continue}
            val eps=when(options?.detail){0->8.0;1->3.0;2->1.2;else->if(score<2) 3.0 else max(4.0,km*1.5)}
            val line=Road(road.kind,simplify(road.coords,c,eps))
            if(options==null){
                if(!append(line))omitted++
            } else {
                // Сначала резервируем место под весь объект, включая разрывы на границах.
                val pieces=ArrayList<Pair<Long,Road>>()
                val proposed=HashMap<Long,Int>()
                var required=framesUsed
                splitTiles(line,lat,lon,c){id,piece->
                    var used=proposed[id] ?: fills[id] ?: 720
                    var left=piece.coords.size/2
                    while(left>1){
                        val n=min(115,left)
                        val length=3+6*n
                        if(used+length>720){required++;used=0}
                        used+=length;left-=n-1
                    }
                    proposed[id]=used
                    pieces.add(id to piece)
                }
                if(required>cap){omitted++;continue}
                framesUsed=required
                fills.putAll(proposed)
                for((id,piece) in pieces)tiles.getOrPut(id){mutableListOf()}.add(piece)
            }
        }
        // Трек хранится отдельно. Каждая часть карты имеет собственный пространственный индекс на часах.
        for(tile in tiles.values){
            if(bodies.last().isNotEmpty() && bodies.size<cap)bodies.add(StringBuilder())
            for(line in tile)if(!append(line))omitted++
        }
        if(bodies.last().isEmpty())bodies.removeAt(bodies.lastIndex)
        require(selected.isNotEmpty()){"Нет дорог в этой области. Сместите центр карты"}
        var hash=0
        fun update(chars:CharSequence){for(ch in chars)hash=(hash*31+ch.code)%1000003}
        update(meta)
        bodies.forEach(::update)
        val frames=bodies.mapIndexed { i,b ->
            if(options==null)"T2"+decimal(hash,7)+decimal(i,2)+decimal(bodies.size,2)+meta+b
            else "T3"+decimal(hash,7)+decimal(i,3)+decimal(bodies.size,3)+meta+b
        }
        return ParcelMap(region,selected,frames,omitted)
    }

    // Сетка 1 км. На границах тайлов сохраняем общие концы отрезков.
    private fun splitTiles(line:Road,lat:Double,lon:Double,c:Double,emit:(Long,Road)->Unit){
        val a=line.coords
        var last=Long.MIN_VALUE
        val buf=ArrayList<Double>()
        fun flush(){if(buf.size>=4)emit(last,Road(line.kind,buf.toDoubleArray()));buf.clear()}
        for(i in 2 until a.size step 2){
            val y=a[i-2]; val x=a[i-1]; val dy=a[i]-y; val dx=a[i+1]-x
            val cuts=sortedSetOf(0.0,1.0)
            fun cross(start:Double,d:Double){
                if(d==0.0)return
                for(edge in floor(min(start,start+d)).toInt()+1..floor(max(start,start+d)).toInt()){
                    val f=(edge-start)/d
                    if(f>0 && f<1)cuts.add(f)
                }
            }
            cross((y-lat)*111,dy*111);cross((x-lon)*111*c,dx*111*c)
            var start=0.0
            for(end in cuts){
                if(end==0.0)continue
                val f=(start+end)/2
                val id=floor((y-lat+dy*f)*111).toLong()*10000+floor((x-lon+dx*f)*111*c).toLong()
                if(last!=id){flush();last=id;buf.add(y+dy*start);buf.add(x+dx*start)}
                buf.add(y+dy*end);buf.add(x+dx*end)
                start=end
            }
        }
        flush()
    }
}
