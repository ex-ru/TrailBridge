package org.trailbridge

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*

class BuildingsTest {
    private val lat=50.0
    private val c=cos(Math.toRadians(lat))
    // Точки в единицах сетки от 50° с. ш., 10° в. д.
    private fun ring(vararg p:Int)=Road(7,DoubleArray(p.size+2){i->
        val k=i%p.size
        (if(k%2==0)5000000+p[k] else 1000000+p[k])/1e5
    })
    /** Повторяет разбор на часах, см. walkHouses в Transfer.mc. */
    private fun read(frame:String):List<List<Pair<Int,Int>>> {
        assertEquals("00001B",frame.substring(16,22))
        val y0=frame.substring(0,8).toInt()-9000000;val x0=frame.substring(8,16).toInt()-18000000
        val b=frame.drop(22)
        assertTrue(b.length<=720 && b.all{it.code in 48..111})
        var i=0
        fun next()=b[i++].code-48
        fun wide()=next()*64+next()
        val out=mutableListOf<List<Pair<Int,Int>>>()
        var py=0;var px=0
        while(i<b.length){
            val head=next()
            val n=head and 31
            val a=mutableListOf<Pair<Int,Int>>()
            if(n==1){
                val m=next()
                assertTrue(m in 3..63)
                repeat(m){a+=Pair(wide(),wide())}
            }else{
                assertTrue(n>=2)
                var y=if(head>=32)py+next()-32 else wide()
                var x=if(head>=32)px+next()-32 else wide()
                a+=Pair(y,x)
                repeat(if(n==2)2 else n-1){y+=next()-32;x+=next()-32;a+=Pair(y,x)}
                if(n==2)a+=Pair(a[0].first+a[2].first-a[1].first,a[0].second+a[2].second-a[1].second)
            }
            py=a[0].first;px=a[0].second
            // Вычисленная вершина может выйти за угол кадра на единицу округления.
            assertTrue(a.all{it.first in -1..4096 && it.second in -1..4096})
            out+=a.map{Pair(it.first+y0,it.second+x0)}
        }
        return out
    }
    private fun area(a:List<Pair<Int,Int>>)=abs(a.indices.sumOf{i->
        val p=a[i];val q=a[(i+1)%a.size]
        (p.first-a[0].first).toLong()*(q.second-a[0].second)-(q.first-a[0].first).toLong()*(p.second-a[0].second)
    })/2.0

    @Test fun everyShapeSurvives(){
        val shapes=listOf(
            ring(0,0,10,0,10,20,0,20),                      // прямоугольник: три вершины
            ring(40,5,50,5,50,15,45,15,45,25,40,25),        // Г-образный дом
            ring(60,60,140,60,140,200,60,200),              // длинные стены делятся на части
            ring(1000,1000,2500,1000,2500,2500,1000,2500),  // крупное здание целиком
            ring(1000,900,1010,900,1010,915,1000,915))
        val pack=Buildings.pack(shapes,c,1.0,4)
        assertEquals(0,pack.omitted);assertEquals(1,pack.frames.size)
        val got=pack.frames.flatMap(::read)
        assertEquals(shapes.size,got.size)
        val want=shapes.map{r->(0 until r.coords.size-2 step 2).map{Pair((r.coords[it]*1e5).roundToInt(),(r.coords[it+1]*1e5).roundToInt())}}
        for(w in want)assertTrue(got.any{g->abs(area(g)-area(w))<0.5 && w.all{it in g}})
        assertEquals(shapes.size,pack.lines.size)
        assertTrue(pack.lines.all{it.kind==7 && it.coords[0]==it.coords[it.coords.size-2]})
    }
    @Test fun sharedWallCornerIsNotLost(){
        // Контур начат посреди прямой стены, лишняя вершина уходит.
        val got=read(Buildings.pack(listOf(ring(0,10,0,20,10,20,10,0,0,0)),c,1.0,1).frames.single()).single()
        assertEquals(setOf(Pair(5000000,1000020),Pair(5000010,1000020),Pair(5000010,1000000),Pair(5000000,1000000)),got.toSet())
    }
    @Test fun nearestStayWhenSpaceIsShort(){
        val town=(0 until 40).flatMap{y->(0 until 40).map{x->
            ring(y*30,x*40,y*30+12,x*40,y*30+12,x*40+16,y*30,x*40+16)}}
        val ranked=town.sortedBy{hypot(it.coords[0]-50.006,(it.coords[1]-10.008)*c)}
        val all=Buildings.pack(ranked,c,2.0,99)
        assertEquals(0,all.omitted)
        assertTrue("Кадров "+all.frames.size,all.frames.size<=20)
        val few=Buildings.pack(ranked,c,2.0,5)
        assertTrue(few.frames.size<=5 && few.lines.size>=300)
        assertEquals(town.size-few.lines.size,few.omitted)
        val far=few.lines.maxOf{hypot(it.coords[0]-50.006,(it.coords[1]-10.008)*c)}
        assertTrue(far<0.006)
        assertTrue(Buildings.pack(ranked,c,2.0,0).frames.isEmpty())
    }
    @Test fun farApartGoToDifferentFrames(){
        val pack=Buildings.pack(listOf(ring(0,0,10,0,10,20,0,20),ring(9000,0,9010,0,9010,20,9000,20)),c,1.0,9)
        assertEquals(2,pack.frames.size)
        pack.frames.forEach(::read)
    }
    @Test fun openAndTinyAreSkipped(){
        val open=ring(0,0,10,0,10,20,0,20).let{Road(7,it.coords.copyOf(8))}
        assertEquals(1,Buildings.usable(listOf(open,ring(0,0,2,0,2,2,0,2),ring(0,0,10,0,10,20,0,20)),c,2).size)
    }

    @Test fun realTown(){
        val root=System.getenv("TRAIL_TEST_DIR")
        org.junit.Assume.assumeNotNull(root)
        val file=File(root,"cyprus.map")
        for((name,region) in listOf("Пафос" to Region(34.7787,32.4366,4.9),"Никосия" to Region(35.17,33.36,10.0),"Троодос" to Region(34.9214,32.87695,4.0)))for(detail in 0..2){
            val options=MapOptions(detail=detail)
            val start=System.nanoTime()
            val with=WatchAtlas.build(file,"Кипр",listOf(SavedArea(region,name)),emptyList(),options).packets
            val ms=(System.nanoTime()-start)/1000000
            val without=WatchAtlas.build(file,"Кипр",listOf(SavedArea(region,name)),emptyList(),options.copy(layers=options.layers-7)).packets
            val homes=with.filter{it[36]=='B'}
            val count=homes.sumOf{read(it.drop(15)).size}
            fun roads(p:List<String>)=p.count{it[36]=='E'}
            println("B $name detail=$detail packets=${with.size}/${without.size} frames=${homes.size} houses=$count streets=${roads(with)}/${roads(without)} ms=$ms")
            assertTrue(with.size<=listOf(160,320,384)[detail])
            assertTrue(count>=if(name=="Троодос")60 else listOf(1000,4000,4000)[detail])
            // Здания не вытесняют улицы: их остаётся не меньше двух третей.
            assertTrue(roads(with)*3>=roads(without)*2)
        }
    }
}
