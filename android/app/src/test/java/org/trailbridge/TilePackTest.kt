package org.trailbridge

import org.junit.Test
import org.junit.Assert.*
import kotlin.math.*

/** Обратное чтение компактного кадра, как в Transfer.mc: kind → точки в 1e-5°. */
internal fun unpack(frame:String):List<Pair<Int,List<Pair<Int,Int>>>>{
    val y=frame.substring(0,8).toInt()-9000000;val x=frame.substring(8,16).toInt()-18000000
    val f=frame.substring(16,21).toInt()
    assertTrue(frame[21]=='E' || frame[21]=='P')
    val s=frame.drop(22)
    assertTrue(s.length in 6..TilePack.LIMIT && s.all{it.code in 48..111})
    fun v(i:Int)=((s[i].code-48)*64+s[i+1].code-48)*f
    val result=mutableListOf<Pair<Int,List<Pair<Int,Int>>>>()
    var a=0
    while(a<s.length){
        val kind=s[a].code-48;val n=s[a+1].code-48;a+=2
        assertTrue(kind in 1..9 && n>=(if(kind>=8)1 else 2))
        result.add(kind to List(n){y+v(a+4*it) to x+v(a+4*it+2)})
        a+=4*n
    }
    assertEquals(s.length,a)
    return result
}

class TilePackTest {
    private val c=cos(Math.toRadians(35.0))
    private fun grid(n:Int):List<Road>{
        // Улицы порезаны на отрезки по кварталу, как в исходной карте.
        val step=0.001
        return buildList{
            for(i in 0..n)for(j in 0 until n){
                add(Road(3,doubleArrayOf(35+i*step,33+j*step,35+i*step,33+(j+1)*step)))
                add(Road(4,doubleArrayOf(35+j*step,33+i*step,35+(j+1)*step,33+i*step)))
            }
        }
    }
    // Перекрёстки сдвинуты, поэтому упрощение не может выбросить их.
    private fun town(n:Int):List<Road>{
        fun shift(i:Int,j:Int)=((i*7+j*13)%11-5)*0.00003
        fun y(i:Int,j:Int)=35+i*0.001+shift(i,j)
        fun x(i:Int,j:Int)=33+j*0.001+shift(j,i)
        return buildList{
            for(i in 0..n)for(j in 0 until n){
                add(Road(3,doubleArrayOf(y(i,j),x(i,j),y(i,j+1),x(i,j+1))))
                add(Road(4,doubleArrayOf(y(j,i),x(j,i),y(j+1,i),x(j+1,i))))
            }
        }
    }
    private fun length(lines:List<List<Pair<Int,Int>>>)=lines.sumOf{l->l.zipWithNext().sumOf{(a,b)->hypot((a.first-b.first).toDouble(),(a.second-b.second).toDouble())}}

    @Test fun joinsPiecesAndKeepsGeometry(){
        val pack=TilePack.detail(grid(40),c,1.2,384)
        assertEquals(0,pack.omitted)
        val lines=pack.frames.flatMap(::unpack)
        assertEquals(2*41*4000.0,length(lines.map{it.second}),1.0)
        // 3280 отрезков склеены в 82 улицы, порезанные только границами кадров.
        assertTrue(lines.size<600)
        assertTrue(pack.frames.size<=16)
        // На стыке кадров остаётся общая точка: каждая улица непрерывна.
        for(i in 0..40){
            val row=lines.filter{(k,l)->k==3 && l.all{it.first==3500000+i*100}}.map{(_,l)->l.minOf{it.second} to l.maxOf{it.second}}.sortedBy{it.first}
            assertEquals(3300000,row.first().first);assertEquals(3304000,row.last().second)
            for((p,q) in row.zipWithNext())assertEquals(p.second,q.first)
        }
    }
    @Test fun framesAreCompactOnTheGround(){
        val boxes=TilePack.detail(town(60),c,1.2,384).frames.map{f->
            val p=unpack(f).flatMap{it.second};intArrayOf(p.minOf{it.first},p.maxOf{it.first},p.minOf{it.second},p.maxOf{it.second})
        }
        // Окно 320×320 м в любом месте задевает лишь несколько кадров.
        for(y in 3500500..3505500 step 500)for(x in 3300500..3305500 step 500){
            assertTrue(boxes.count{it[0]<=y+144 && it[1]>=y-144 && it[2]<=x+176 && it[3]>=x-176}<=4)
        }
    }
    @Test fun respectsBudgetAndKeepsImportantRoads(){
        val roads=listOf(Road(6,doubleArrayOf(35.0,33.0,35.03,33.03)))+town(40)
        val pack=TilePack.detail(roads,c,1.2,5)
        assertTrue(pack.frames.size in 4..5 && pack.omitted>0)
        assertTrue(pack.frames.flatMap(::unpack).any{it.first==6})
        assertTrue(TilePack.detail(emptyList(),c,1.2,5).frames.isEmpty())
    }
    @Test fun wideSparseAndPointObjects(){
        val roads=listOf(Road(2,doubleArrayOf(-33.9,-70.4,-33.7,-70.1)),
            Road(8,doubleArrayOf(-33.8,-70.2,-33.8,-70.2)),Road(9,doubleArrayOf(-33.85,-70.3,-33.85,-70.3)))
        val frames=TilePack.detail(roads,c,1.2,384).frames
        assertTrue(frames.all{it.substring(16,21)=="00001"})
        val lines=frames.flatMap(::unpack)
        assertEquals(hypot(20000.0,30000.0),length(lines.map{it.second}),2.0)
        assertEquals(listOf(-3380000 to -7020000),lines.single{it.first==8}.second)
        assertEquals(1,lines.single{it.first==9}.second.size)
    }
    @Test fun coarseGridSavesFramesWhereRoadsAreRare(){
        // Просёлки через 2 км на квадрате около 40 км.
        val roads=List(20){i->Road(4,DoubleArray(42){if(it%2==0)35+i*0.018+(it%4)*0.0004 else 33+it*0.0105})}
        val fine=TilePack.detail(roads,c,3.0,384);val wide=TilePack.detail(roads,c,3.0,384,4)
        assertEquals(0,wide.omitted)
        assertTrue("${fine.frames.size} -> ${wide.frames.size}",wide.frames.size*3<fine.frames.size)
        val points=roads.flatMap{r->List(r.coords.size/2){r.coords[2*it]*1e5 to r.coords[2*it+1]*1e5}}
        for((_,line) in wide.frames.flatMap(::unpack))for(p in listOf(line.first(),line.last()))
            if(points.none{abs(it.first-p.first)<=3 && abs(it.second-p.second)<=3})
                assertTrue(roads.any{r->(2 until r.coords.size step 2).any{k->near(p,r.coords,k)<=6}})
    }
    private fun near(p:Pair<Int,Int>,a:DoubleArray,k:Int):Double{
        val y=a[k-2]*1e5;val x=a[k-1]*1e5;val v=a[k]*1e5-y;val u=a[k+1]*1e5-x
        val t=(((p.first-y)*v+(p.second-x)*u)/(v*v+u*u)).coerceIn(0.0,1.0)
        return hypot(p.first-y-v*t,p.second-x-u*t)
    }
    @Test fun manyPointsInOnePlace(){
        val zig=DoubleArray(4000){if(it%2==0)35+(it/2%2)*0.0004 else 33+(it/2)*0.00001}
        val same=List(300){Road(7,doubleArrayOf(35.0,33.0,35.0001,33.0,35.0001,33.0001,35.0,33.0))}
        val frames=TilePack.detail(same+Road(4,zig),c,1.2,384).frames
        assertTrue(frames.isNotEmpty())
        frames.forEach(::unpack)
    }
    @Test fun overviewUsesFactor(){
        val roads=List(400){i->Road(2,DoubleArray(40){k->if(k%2==0)34.5+(i%20)*0.05+k*0.001 else 32.0+(i/20)*0.1+k*0.002})}
        val frames=TilePack.country(roads,c,110.0,28,'P',listOf(120.0,300.0))
        assertTrue(frames.size in 2..28)
        val factor=frames.maxOf{it.substring(16,21).toInt()}
        assertTrue(factor in 1..200)
        assertTrue(frames.all{it[21]=='P'})
        frames.forEach(::unpack)
    }
}
