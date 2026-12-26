package org.trailbridge

import org.junit.Test
import org.junit.Assert.*
import java.io.File

class WatchAtlasTest {
    // Сколько подробных кадров идёт после каждого заголовка участка.
    private fun detail(frames:List<String>):List<Int>{
        val out=mutableListOf<Int>()
        for(f in frames)if(f[36]=='A')out.add(0) else if(f[36]=='E')out[out.lastIndex]++
        return out
    }
    @Test fun largeAreaAndRestart(){
        val root=System.getenv("TRAIL_TEST_DIR")
        org.junit.Assume.assumeNotNull(root)
        val file=File(root,"cyprus.map")
        val opts=MapOptions(layers=setOf(1,2,3,4,6,7,8,9),along=false)
        val regions=listOf(SavedArea(Region(34.7787,32.4366,20.0),"Пафос"),
            SavedArea(Region(34.685,33.045,4.9),"Лимассол"))
        val pack=WatchAtlas.build(file,"Кипр",regions,emptyList(),opts)
        assertTrue(pack.packets.size in 60..384)
        assertTrue(detail(pack.packets).let{it.size==2 && it.all{n->n>0}})
        val shipment=Shipment(pack.packets)
        val id=pack.packets.first().substring(2,9)
        assertTrue(shipment.resume("R"+id+"47"))
        for(i in 47..pack.packets.lastIndex)assertTrue(shipment.sent(i))
        assertFalse(shipment.complete)
        shipment.acknowledge(listOf("OK"+id));assertTrue(shipment.complete)
        println("T4 regions=2 packets=${pack.packets.size} omitted=${pack.omitted}")
    }

    @Test fun cyprus(){
        val root=System.getenv("TRAIL_TEST_DIR")
        org.junit.Assume.assumeNotNull(root)
        val file=File(root,"cyprus.map")
        val p=Region(34.7787,32.4366,4.9)
        val l=Region(34.685,33.045,3.0)
        val walk=FootRouter.route(file,p,p.copy(lat=p.lat+0.003,lon=p.lon+0.003))
        assertTrue(walk.km>0.15 && walk.segments.single().size>4)
        assertTrue(runCatching{FootRouter.route(file,p,p)}.isFailure)
        val troodos=Region(34.9214,32.87695,1.0)
        val hike=FootRouter.route(file,troodos,troodos.copy(lat=34.92398,lon=32.88125))
        assertTrue(hike.km>0.1)
        val dense=Atlas.lines(file,p.lat,p.lon,20.0,options=MapOptions())
        assertTrue(dense.isNotEmpty())
        fun route(r:Region,n:String)=Track(n,listOf(doubleArrayOf(r.lat,r.lon,r.lat+0.001,r.lon+0.005)),0.5)
        val pack=WatchAtlas.build(file,"Кипр",listOf(SavedArea(p,"Пафос"),SavedArea(l,"Лимассол")),
            listOf(route(p,"Старый город"),route(l,"Набережная")),MapOptions(detail=0))
        val packets=pack.packets
        assertTrue(packets.all{it.length<=757 && it.startsWith("T4")})
        // Быстрый набор: бюджет 160 кадров вместе с сетью дорог и средним слоем.
        assertTrue(packets.size<=160)
        assertTrue(packets.any{it[36]=='K'})
        // У каждого участка есть средний слой и подробные улицы.
        for(area in packets.indices.filter{packets[it][36]=='A'}.map{at->packets.drop(at+1).takeWhile{it[36]!='A'}}){
            assertTrue(area.any{it[36]=='M'} && area.any{it[36]=='E'})
            assertTrue(area.filter{it[36]=='M'}.all{it.substring(31,36).toInt()/1000 in 1..3})
        }
        assertTrue(packets.any{it[36]=='P'})
        assertTrue(packets.any{it[36]=='F'})
        assertTrue(packets.any{it[36]=='N'})
        assertEquals(2,packets.count{it[36]=='R'})
        assertEquals(2,packets.count{it[36]=='A'})
        assertTrue(detail(packets).let{it.size==2 && it.all{n->n>0}})
        val other=File(root,"monaco.map")
        if(other.isFile){
            val monaco=WatchAtlas.build(other,"Монако",emptyList(),emptyList(),MapOptions())
            assertTrue(monaco.packets.first()[36]=='C' && monaco.packets.any{it[36]=='P'})
            assertTrue(monaco.region.lat>42)
        }
        val keys=listOf("demo.map","a/1","a/2","walk.gpx","city.gpx").map{Entry(it,it)}
        val full=SyncSet(keys,packets)
        val less=full.without("walk.gpx")
        assertEquals(1,less.frames.count{it[36]=='R'})
        assertEquals(1,less.frames.count{it[36]=='G'})
        assertEquals(2,less.frames.count{it[36]=='A'})
        val one=less.without("a/1")
        assertEquals(1,one.frames.count{it[36]=='A'})
        assertEquals(detail(packets).drop(1),detail(one.frames))
        assertEquals(listOf("CLEAR07"),one.without("demo.map").frames)
        val delta=Delta(less.frames)
        for(batch in packets.chunked(80)){
            delta.add("I"+digits(delta.count)+batch.joinToString(""){stamp(it).toString().padStart(7,'0')})
        }
        val commands=mutableListOf<String>()
        var pos=0
        while(pos<less.frames.size){
            val (command,size)=delta.next(pos,full.id,4)
            assertTrue(command.startsWith("X4"))
            assertEquals(22+size*3,command.length)
            commands.add(command)
            pos+=size
        }
        assertTrue(commands.size<packets.size/2)
        File(root,"delta7.txt").writeText(commands.joinToString("\n"))
        File(root,"inventory7.txt").writeText(packets.take(80).joinToString(""){stamp(it).toString().padStart(7,'0')})
        File(root,"atlas4.txt").writeText(packets.joinToString("\n"))
    }
}
