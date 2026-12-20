package org.trailbridge

import java.io.File
import org.junit.Test
import org.junit.Assert.*
import kotlin.math.*

class TilesTest {
    @Test fun tilesAndResume(){
        val region=Region(34.9,32.8,4.0)
        val roads=List(3100){i->val y=34.874+i*0.000015
            Road(4,doubleArrayOf(y,32.8,y+0.001,32.801))}
        val p=BundleCodec.prepare(region,roads,null,MapOptions())
        assertTrue(p.packets.size in 33..240)
        assertTrue(p.packets.all{it.length in 51..756 && it.startsWith("T3")})
        val s=Shipment(p.packets)
        val id=p.packets.first().substring(2,9)
        assertFalse(s.resume("Rbad"))
        assertFalse(s.resume("R"+id+"240"))
        assertTrue(s.resume("R"+id+"24"))
        assertEquals(p.packets[24],s.current)
        for(i in 24..p.packets.lastIndex)assertTrue(s.sent(i))
        assertFalse(s.complete)
        s.acknowledge(listOf("OK"+id));assertTrue(s.complete)
    }

    @Test fun realCorridor(){
        val root=System.getenv("TRAIL_TEST_DIR")
        org.junit.Assume.assumeNotNull(root)
        val file=File(root,"cyprus.map")
        val coords=DoubleArray(12002){i->if(i%2==0)34.91+0.001*sin(i/250.0) else 32.72+0.325*(i/2)/6000}
        val track=Track("30 км",listOf(coords),30.0)
        val r=BundleCodec.around(track).let{it.copy(km=it.km+1)}
        fun roads(opt:MapOptions)=Atlas.lines(file,r.lat,r.lon,r.km,track=track,options=opt)
        val trails=roads(MapOptions(250,layers=setOf(4,6)))
        assertTrue(trails.isNotEmpty() && trails.all{it.kind==4 || it.kind==6})
        val all=roads(MapOptions())
        assertTrue(all.size>trails.size)
        val pack=BundleCodec.prepare(r,all,track,MapOptions())
        assertTrue(pack.packets.size in 33..384)
        assertEquals(0,pack.omitted)
        assertTrue(pack.lines.any{it.kind==5})
        assertTrue(pack.lines.any{it.kind==4})
        val economical=BundleCodec.prepare(r,all,track,MapOptions(detail=0))
        assertTrue(economical.omitted>0 && economical.packets.size<=48)
        val standard=BundleCodec.prepare(r,all,track,MapOptions(detail=1))
        assertTrue(standard.packets.size<=120 && standard.packets.size>economical.packets.size)
        val region=Region(34.92,32.875,1.6)
        val noRoute=Atlas.lines(file,region.lat,region.lon,region.km,options=MapOptions(along=false))
        val regionOnly=BundleCodec.prepare(region,noRoute,null,MapOptions(along=false))
        assertTrue(regionOnly.lines.none{it.kind==5} && regionOnly.lines.any{it.kind==4})
        assertTrue(pack.lines.any{it.kind==8} && pack.lines.any{it.kind==9})
        File(root,"tiles.txt").writeText(pack.packets.joinToString("\n"))
        println("T3 parts=${pack.packets.size} selected=${pack.lines.size} omitted=${pack.omitted} layers=${pack.lines.groupingBy{it.kind}.eachCount()}")
    }
}
