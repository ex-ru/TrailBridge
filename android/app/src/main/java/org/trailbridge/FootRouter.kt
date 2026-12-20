package org.trailbridge

import java.io.File
import java.util.PriorityQueue
import kotlin.math.*
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile

/** Пешеходный граф строится по вершинам локального .map, без сетевых запросов. */
object FootRouter {
    private val allowed=setOf("footway","path","track","steps","pedestrian","residential",
        "living_street","service","unclassified","tertiary","bridleway")
    private class Node(val lat:Double,val lon:Double){
        val edges=mutableSetOf<Node>()
        var distance=Double.POSITIVE_INFINITY
        var prev:Node?=null
    }
    private data class Visit(val node:Node,val dist:Double,val estimate:Double)

    fun route(file:File,a:Region,b:Region):Track{
        val lat=(a.lat+b.lat)/2
        val east=111195*cos(Math.toRadians(lat))
        fun distance(y:Double,x:Double)=hypot(y*111195,x*east)
        val direct=distance(a.lat-b.lat,a.lon-b.lon)
        require(direct in 15.0..30000.0){"Выберите две разные точки на расстоянии от 15 м до 30 км"}
        val margin=(direct*0.25).coerceIn(900.0,3000.0)
        val south=min(a.lat,b.lat)-margin/111195;val north=max(a.lat,b.lat)+margin/111195
        val west=min(a.lon,b.lon)-margin/east;val eastBound=max(a.lon,b.lon)+margin/east
        val nodes=HashMap<Long,Node>()
        fun col(x:Double)=((x+180)/360*16384).toInt().coerceIn(0,16383)
        fun row(y:Double)=((1-asinh(tan(Math.toRadians(y)))/PI)*8192).toInt().coerceIn(0,16383)
        val map=MapFile(file)
        try{
            for(y in row(north)..row(south))for(x in col(west)..col(eastBound)){
                val data=map.readMapData(Tile(x,y,14,256)) ?: continue
                for(way in data.ways){
                    if(way.tags.none{it.key=="highway" && it.value in allowed})continue
                    if(way.tags.any{(it.key=="access" || it.key=="foot") && (it.value=="no" || it.value=="private")})continue
                    for(line in way.latLongs){
                        var prev:Node?=null
                        for(p in line){
                            if(p.latitude !in south..north || p.longitude !in west..eastBound){prev=null;continue}
                            val key=(p.latitude*1e6).roundToLong()*1000000000L+(p.longitude*1e6).roundToLong()
                            val node=nodes.getOrPut(key){Node(p.latitude,p.longitude)}
                            if(prev!=null && prev!==node){prev.edges.add(node);node.edges.add(prev)}
                            prev=node
                        }
                    }
                }
                require(nodes.size<=160000){"Слишком большая сеть улиц. Выберите более близкую промежуточную точку"}
            }
        }finally{map.close()}
        // Ближайшая вершина может принадлежать изолированному фрагменту.
        // Сравниваем связные варианты, штрафуя удаление от выбранных точек.
        val tolerance=min(150.0,direct*0.35)
        fun cost(n:Node,m:Node)=distance(n.lat-m.lat,n.lon-m.lon)
        fun offset(n:Node,p:Region)=distance(n.lat-p.lat,n.lon-p.lon)
        val queue=PriorityQueue<Visit>(compareBy{it.estimate})
        var hasFinish=false
        for(node in nodes.values){
            if(node.edges.isEmpty())continue
            val d=offset(node,a)
            if(offset(node,b)<=tolerance)hasFinish=true
            if(d<=tolerance){
                node.distance=4*d
                queue.add(Visit(node,node.distance,node.distance+offset(node,b)))
            }
        }
        require(hasFinish && queue.isNotEmpty()){"Рядом нет подходящей дороги. Переместите точку ближе к развилке"}
        var end:Node?=null
        var best=Double.POSITIVE_INFINITY
        while(queue.isNotEmpty()){
            val v=queue.poll()!!
            if(v.estimate>=best)break
            if(v.dist!=v.node.distance)continue
            val last=offset(v.node,b)
            if(last<=tolerance && v.dist+4*last<best){
                best=v.dist+4*last;end=v.node
            }
            for(next in v.node.edges){
                val d=v.dist+cost(v.node,next)
                if(d<next.distance){
                    next.distance=d;next.prev=v.node;queue.add(Visit(next,d,d+offset(next,b)))
                }
            }
        }
        require(end!=null){"Связный пеший путь в этом файле не найден. Попробуйте другую точку"}
        val path=generateSequence(end){it.prev}.toList().asReversed()
        val km=path.zipWithNext().sumOf{(u,v)->cost(u,v)}/1000
        val coords=DoubleArray(path.size*2){if(it%2==0)path[it/2].lat else path[it/2].lon}
        return Track("Пешком · %.2f км".format(km),listOf(coords),km)
    }
}
