package org.trailbridge

import org.junit.Test
import org.junit.Assert.*
import java.io.File

class FieldTest {
    private val sample = """<gpx><trk><name>Троодос</name><trkseg>
        <trkpt lat="34.9201" lon="32.8745"/><trkpt lat="34.9232" lon="32.8759"/>
        </trkseg><trkseg><trkpt lat="34.9240" lon="32.8758"/><trkpt lat="34.9231" lon="32.8781"/>
        </trkseg></trk></gpx>"""
    private fun read(s:String)=Gpx.read(s.byteInputStream(),"demo.gpx")
    @Test fun gpx(){
        val t=read(sample)
        assertEquals(2,t.segments.size)
        assertEquals("Троодос",t.name)
        val named=read("<gpx><metadata><name>Source</name></metadata><rte><name>Поход</name><rtept lat='10' lon='10'/><rtept lat='10' lon='11'/></rte></gpx>")
        assertEquals("Поход",named.name)
        assertTrue(t.km in 0.55..0.65)
        for (bad in listOf("<!DOCTYPE gpx>"+sample,sample.replace("34.9201","NaN"),"<gpx/>","<other>"+sample+"</other>"))
            assertTrue(runCatching{read(bad)}.isFailure)
        val pack=BundleCodec.prepare(BundleCodec.around(t),emptyList(),t)
        assertEquals(2,pack.lines.size)
        assertTrue(runCatching{BundleCodec.prepare(Region(20.0,12.0,1.0),emptyList(),t)}.isFailure)
    }

    @Test fun largeTrack(){
        val t=Track("Long",listOf(DoubleArray(20000){if(it%2==0) 34.0+it*0.00001 else 33.25}),22.2)
        val p=BundleCodec.prepare(BundleCodec.around(t),emptyList(),t)
        assertEquals(4,p.lines.single().coords.size)
        assertArrayEquals(doubleArrayOf(34.0,33.25,34.19998,33.25),p.lines.single().coords,1e-8)
    }

    @Test fun realMap(){
        val root=System.getenv("TRAIL_TEST_DIR")
        org.junit.Assume.assumeNotNull(root)
        val file=File(root,"cyprus.map")
        val b=Atlas.bounds(file)
        assertTrue(b[0]<35 && b[2]>35)
        assertTrue(read(sample).onMap(b))
        val box=Region(35.17,33.36,20.0).box()
        assertTrue(box.contains(35.17,33.36))
        assertFalse(box.contains(34.92,32.875))
        val outline=Atlas.outline(file)
        assertTrue(outline.second.size>10)
        println("Cyprus overview "+outline.second.size)
        val monaco=File(root,"monaco.map")
        if(monaco.isFile) {
            assertFalse(read(sample).onMap(Atlas.bounds(monaco)))
            val (_,roads)=Atlas.outline(monaco)
            println("Monaco overview "+roads.size)
            assertTrue(roads.isNotEmpty())
        }
        val track=read(sample)
        for ((key,region) in listOf("mountain" to Region(34.92,32.875,3.0),"urban" to Region(35.17,33.36,5.0))) {
            val roads=Atlas.lines(file,region.lat,region.lon,region.km)
            assertTrue(roads.size>20)
            val pack=BundleCodec.prepare(region,roads,if(key=="mountain")track else null)
            assertTrue(pack.packets.size in 2..32)
            assertTrue(pack.packets.all{it.length<=754})
            val payload=pack.packets.first().substring(13,34)+pack.packets.joinToString(""){it.drop(34)}
            assertEquals(pack.packets.first().substring(2,9).toInt(),payload.fold(0){h,ch->(h*31+ch.code)%1000003})
            File(root,"$key.txt").writeText(pack.packets.joinToString("\n"))
            println("$key: ${roads.size} ways / ${pack.lines.size} selected / ${pack.packets.size} messages / ${pack.lines.groupingBy { it.kind }.eachCount()}")
            if(key=="mountain")assertTrue(pack.lines.any{it.kind==4})
        }
    }

    @Test fun dayHike(){
        val root=System.getenv("TRAIL_TEST_DIR")
        org.junit.Assume.assumeNotNull(root)
        val coords=DoubleArray(12002){i->
            if(i%2==0)34.91+0.001*kotlin.math.sin(i/250.0) else 32.72+0.325*(i/2)/6000
        }
        val t=Track("Тест 30 км",listOf(coords),30.0)
        val r=BundleCodec.around(t)
        val roads=Atlas.lines(File(root,"cyprus.map"),r.lat,r.lon,r.km,track=t)
        val pack=BundleCodec.prepare(r,roads,t)
        println("day hike ${roads.size} ways / ${pack.lines.size} selected / ${pack.packets.size} messages")
        assertTrue(pack.lines.any{it.kind==4})
        assertTrue(pack.lines.any{it.kind==5})
    }
}
