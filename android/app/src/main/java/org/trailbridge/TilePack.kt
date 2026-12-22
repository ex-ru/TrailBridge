package org.trailbridge

import kotlin.math.*

/** Ломаная в стотысячных долях градуса: y0,x0,y1,x1… Объекты 8 и 9 состоят из одной точки. */
internal class Trace(val kind:Int,val at:IntArray){val size get()=at.size/2}

/**
 * Компактные кадры T4: E — подробная карта, P — обзор.
 * Кадр покрывает небольшой участок, поэтому для одного экрана часы читают всего несколько кадров.
 * Точки отсчитываются от угла кадра: два символа на координату вместо трёх.
 */
internal object TilePack {
    const val LIMIT=720
    private const val SPAN=4095
    private const val WHOLE=50
    private val order=intArrayOf(0,2,6,5,4,9,3,1,7,8)
    private fun number(v:Int,n:Int)=v.toString().padStart(n,'0')
    private fun cost(points:Int):Int{
        var left=points;var size=0
        do{val n=min(63,left);size+=2+4*n;left-=n-1}while(left>1)
        return size
    }
    fun trace(road:Road):Trace?{
        val a=road.coords
        if(road.kind>=8)return Trace(road.kind,intArrayOf((a[0]*1e5).roundToInt(),(a[1]*1e5).roundToInt()))
        return compact(road.kind,IntArray(a.size){(a[it]*1e5).roundToInt()})
    }
    fun road(t:Trace)=if(t.size==1)Road(t.kind,DoubleArray(4){t.at[it%2]/1e5}) else Road(t.kind,DoubleArray(t.at.size){t.at[it]/1e5})
    private fun compact(kind:Int,a:IntArray):Trace?{
        var n=2
        for(i in 2 until a.size step 2)if(a[i]!=a[n-2] || a[i+1]!=a[n-1]){a[n]=a[i];a[n+1]=a[i+1];n+=2}
        return if(n<4)null else Trace(kind,if(n==a.size)a else a.copyOf(n))
    }

    // Карта режет дороги на короткие отрезки. Общий конец у линий одного вида хранить дважды незачем.
    fun join(lines:List<Trace>):List<Trace>{
        fun key(t:Trace,i:Int)=(t.at[i].toLong() shl 32 or (t.at[i+1].toLong() and 0xffffffffL))*10+t.kind
        val ends=HashMap<Long,ArrayList<Int>>()
        val free=BooleanArray(lines.size)
        for((i,t) in lines.withIndex()){
            if(t.size<2 || key(t,0)==key(t,t.at.size-2))continue
            free[i]=true
            ends.getOrPut(key(t,0)){ArrayList(2)}.add(i)
            ends.getOrPut(key(t,t.at.size-2)){ArrayList(2)}.add(i)
        }
        val result=ArrayList<Trace>()
        for((i,t) in lines.withIndex()){
            if(!free[i]){if(t.size==1 || key(t,0)==key(t,t.at.size-2))result.add(t);continue}
            free[i]=false
            val chain=ArrayDeque<Int>()
            t.at.forEach(chain::addLast)
            for(tail in listOf(true,false))while(true){
                val y=if(tail)chain[chain.size-2] else chain[0]
                val x=if(tail)chain[chain.size-1] else chain[1]
                val here=key(Trace(t.kind,intArrayOf(y,x)),0)
                val next=ends[here]?.firstOrNull{free[it]} ?: break
                free[next]=false
                val b=lines[next].at
                val forward=key(lines[next],0)==here
                for(j in 1 until b.size/2){
                    val k=if(forward)2*j else b.size-2-2*j
                    if(tail){chain.addLast(b[k]);chain.addLast(b[k+1])}
                    else{chain.addFirst(b[k+1]);chain.addFirst(b[k])}
                }
            }
            result.add(Trace(t.kind,chain.toIntArray()))
        }
        return result
    }

    private fun low(t:Trace,axis:Int):Int{var v=t.at[axis];for(i in axis until t.at.size step 2)v=min(v,t.at[i]);return v}
    private fun high(t:Trace,axis:Int):Int{var v=t.at[axis];for(i in axis until t.at.size step 2)v=max(v,t.at[i]);return v}

    /** Делит линии, пока каждая группа не помещается в кадр. [cos] переводит долготу в масштаб широты. */
    fun split(lines:List<Trace>,cos:Double,factor:Int=1):List<List<Trace>>{
        val result=ArrayList<List<Trace>>()
        fun visit(group:List<Trace>){
            if(group.isEmpty())return
            val total=group.sumOf{cost(it.size)}
            val lo=IntArray(2){a->group.minOf{low(it,a)}}
            val span=IntArray(2){a->group.maxOf{high(it,a)}-lo[a]}
            val wide=max(span[0],span[1])>SPAN*factor
            if(total<=LIMIT && !wide){result.add(group);return}
            val axis=if(span[1]*(if(wide)1.0 else cos)>span[0])1 else 0
            val parts=max(2,ceil(total/(LIMIT*0.96)).toInt())
            val middle=if(total<=LIMIT)lo[axis]+span[axis]/2 else{
                val values=IntArray(group.sumOf{it.size})
                var n=0
                for(t in group)for(i in axis until t.at.size step 2)values[n++]=t.at[i]
                values.sort()
                values[(n.toLong()*(parts/2)/parts).toInt()]
            }.coerceIn(lo[axis]+min(1,span[axis]),lo[axis]+span[axis])
            val left=ArrayList<Trace>();val right=ArrayList<Trace>()
            for(t in group){
                val a=low(t,axis);val b=high(t,axis)
                if(b<=middle || a>=middle || b-a<=WHOLE*factor)(if(a+b<2*middle)left else right).add(t)
                else cut(t,axis,middle,left,right)
            }
            if(left.isEmpty() || right.isEmpty()){
                left.clear();right.clear()
                if(group.size==1){
                    val a=group[0].at;val half=a.size/4*2
                    left.add(Trace(group[0].kind,a.copyOf(half+2)));right.add(Trace(group[0].kind,a.copyOfRange(half,a.size)))
                }else{left.addAll(group.subList(0,group.size/2));right.addAll(group.subList(group.size/2,group.size))}
            }
            visit(left);visit(right)
        }
        visit(lines)
        return result
    }
    // Точка разреза общая для обеих сторон, поэтому на стыке кадров нет щели.
    private fun cut(t:Trace,axis:Int,edge:Int,left:MutableList<Trace>,right:MutableList<Trace>){
        val a=t.at
        val buf=ArrayList<Int>()
        var side=0
        fun flush(){if(buf.size>=4)compact(t.kind,buf.toIntArray())?.let{(if(side<0)left else right).add(it)};buf.clear()}
        fun segment(y:Int,x:Int,v:Int,u:Int,to:Int){
            if(side!=to){flush();side=to;buf.add(y);buf.add(x)}
            buf.add(v);buf.add(u)
        }
        for(i in 2 until a.size step 2){
            val p=a[i-2+axis]-edge;val q=a[i+axis]-edge
            if(p.toLong()*q<0){
                val f=p.toDouble()/(p-q)
                val other=(a[i-1-axis]+(a[i+1-axis]-a[i-1-axis])*f).roundToInt()
                val y=if(axis==0)edge else other;val x=if(axis==0)other else edge
                segment(a[i-2],a[i-1],y,x,if(p<0)-1 else 1)
                segment(y,x,a[i],a[i+1],if(q<0)-1 else 1)
            }else segment(a[i-2],a[i-1],a[i],a[i+1],if(p+q<0)-1 else 1)
        }
        flush()
    }

    fun encode(group:List<Trace>,mark:Char):String=buildString{
        val y=group.minOf{low(it,0)};val x=group.minOf{low(it,1)}
        val span=max(group.maxOf{high(it,0)}-y,group.maxOf{high(it,1)}-x)
        val factor=max(1,ceil(span/SPAN.toDouble()).toInt())
        append(number(y+9000000,8)).append(number(x+18000000,8)).append(number(factor,5)).append(mark)
        fun code(v:Int){val n=(v+factor/2)/factor;append((48+(n shr 6)).toChar()).append((48+(n and 63)).toChar())}
        // Линии одного вида идут подряд: часам не нужно переключать цвет и толщину для каждой.
        for(t in group.sortedBy{order[it.kind]}){
            var from=0
            do{
                val n=min(63,t.size-from)
                append((48+t.kind).toChar()).append((48+n).toChar())
                for(i in from until from+n){code(t.at[2*i]-y);code(t.at[2*i+1]-x)}
                from+=n-1
            }while(from<t.size-1)
        }
    }

    class Pack(val frames:List<String>,val lines:List<Road>,val omitted:Int)

    /**
     * [ranked] упорядочены по важности. Берём столько линий с начала списка, сколько помещается в [cap] кадров.
     * [factor] — наибольший шаг сетки, около метра на единицу. Там, где дорог мало, кадр накрывает больше места.
     */
    fun detail(ranked:List<Road>,cos:Double,metres:Double,cap:Int,factor:Int=1):Pack{
        val traces=ranked.map{trace(if(it.kind>=8)it else Road(it.kind,BundleCodec.simplify(it.coords,cos,metres)))}
        fun groups(n:Int):List<List<Trace>>{
            val joined=join(traces.subList(0,n).filterNotNull()).mapNotNull{t->
                if(t.size<3)t else trace(Road(t.kind,BundleCodec.simplify(road(t).coords,cos,metres/2)))
            }
            return split(joined,cos,factor)
        }
        var good=0;var best=groups(ranked.size)
        if(best.size<=cap)good=ranked.size else{
            var bad=ranked.size
            best=emptyList()
            while(bad-good>max(1,ranked.size/200)){
                val n=(good+bad)/2
                val attempt=groups(n)
                if(attempt.size<=cap){good=n;best=attempt}else bad=n
            }
        }
        return Pack(best.map{encode(it,'E')},best.flatten().map(::road),ranked.size-good)
    }
    fun overview(lines:List<Road>,cos:Double,cap:Int):List<String>{
        var take=lines
        while(true){
            val groups=split(join(take.mapNotNull(::trace)),cos,9000)
            if(groups.size<=cap)return groups.map{encode(it,'P')}
            take=take.subList(0,take.size*9/10)
        }
    }
}
