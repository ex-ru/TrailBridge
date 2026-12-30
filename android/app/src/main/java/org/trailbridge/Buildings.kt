package org.trailbridge

import kotlin.math.*

/**
 * Кадры зданий (метка B). Здание — замкнутый контур с шагом 1e-5°, около метра на единицу.
 * Соседние здания в кадре стоят рядом, поэтому каждому хватает 7–11 знаков.
 *
 * Запись начинается со знака n (младшие 5 бит) и признака 32 «начало считается от предыдущего здания»:
 * - n = 2: три вершины параллелограмма, четвёртую часы вычисляют сами;
 * - n = 1: крупное здание, дальше число вершин и сами вершины от угла кадра;
 * - иначе n вершин, каждая следующая — смещение от предыдущей.
 */
internal object Buildings {
    /** Больше зданий не поместится и при одном участке. */
    const val MANY=16000
    private const val BODY=720
    private const val SPAN=4095
    private const val STEP=31
    private const val MOST=63

    class Pack(val frames:List<String>,val lines:List<Road>,val omitted:Int)
    /** Контур без повторной последней точки: широта и долгота по очереди. */
    private class House(val at:IntArray){
        val size get()=at.size/2
        val lo=IntArray(2){a->(a until at.size step 2).minOf{at[it]}}
        val hi=IntArray(2){a->(a until at.size step 2).maxOf{at[it]}}
        val order=hilbert((lo[0]+hi[0])/2+9000000,(lo[1]+hi[1])/2+18000000)
        fun y(i:Int)=at[i%size*2]
        fun x(i:Int)=at[i%size*2+1]
    }
    private class Record(val house:House,val first:Int,val near:Boolean,val mode:Int,val length:Int)

    /** Контуры, пригодные для часов, в прежнем порядке. Мелкие постройки и обрезанные краем участка пропускаем. */
    fun usable(roads:List<Road>,cos:Double,detail:Int):List<Road> {
        val least=if(detail==2)20.0 else 40.0
        return roads.filter{r->
            val a=r.coords
            a.size>=8 && a[0]==a[a.size-2] && a[1]==a[a.size-1] && area(a)*cos*111195.0*111195.0>=least
        }
    }
    private fun area(a:DoubleArray)=abs((2 until a.size step 2).sumOf{(a[it-2]-a[0])*(a[it+1]-a[1])-(a[it]-a[0])*(a[it-1]-a[1])})/2

    /** [ranked] упорядочены по важности. Берём столько зданий с начала списка, сколько помещается в [cap] кадров. */
    fun pack(ranked:List<Road>,cos:Double,metres:Double,cap:Int):Pack {
        if(cap<=0)return Pack(emptyList(),emptyList(),ranked.size)
        val houses=ranked.take(MANY).map{house(it.coords,cos,metres)}
        fun groups(n:Int)=group(houses.subList(0,n).filterNotNull().sortedBy{it.order})
        var good=houses.size
        var best=groups(good)
        if(best.size>cap){
            var bad=good
            good=0;best=emptyList()
            while(bad-good>max(1,houses.size/200)){
                val n=(good+bad)/2
                val attempt=groups(n)
                if(attempt.size<=cap){good=n;best=attempt}else bad=n
            }
        }
        return Pack(best.map(::encode),best.flatten().map{r->
            val a=r.house.at
            Road(7,DoubleArray(a.size+2){a[it%a.size]/1e5})
        },ranked.size-good)
    }

    private fun house(a:DoubleArray,cos:Double,metres:Double):House? {
        var eps=metres
        while(true){
            val s=BundleCodec.simplify(a,cos,eps)
            val at=ArrayList<Int>()
            for(i in 0 until s.size-2 step 2){
                val y=(s[i]*1e5).roundToInt();val x=(s[i+1]*1e5).roundToInt()
                if(at.size<2 || y!=at[at.size-2] || x!=at[at.size-1]){at.add(y);at.add(x)}
            }
            while(at.size>2 && at[0]==at[at.size-2] && at[1]==at[at.size-1])repeat(2){at.removeAt(at.size-1)}
            // Точка, с которой начат контур, остаётся при упрощении всегда, даже посреди прямой стены.
            if(at.size>8 && offset(at,cos)*1.11<eps)repeat(2){at.removeAt(0)}
            if(at.size<6)return null
            if(at.size/2>MOST){eps*=1.6;continue}
            val house=House(at.toIntArray())
            return house.takeIf{it.hi[0]-it.lo[0]<=SPAN && it.hi[1]-it.lo[1]<=SPAN}
        }
    }
    // Расстояние первой точки от отрезка между соседними, в единицах сетки.
    private fun offset(at:List<Int>,cos:Double):Double {
        val n=at.size
        val vy=(at[2]-at[n-2]).toDouble();val vx=(at[3]-at[n-1])*cos
        val y=(at[0]-at[n-2]).toDouble();val x=(at[1]-at[n-1])*cos
        val t=((vy*y+vx*x)/max(1e-9,vy*vy+vx*vx)).coerceIn(0.0,1.0)
        return hypot(y-t*vy,x-t*vx)
    }

    private fun group(sorted:List<House>):List<List<Record>> {
        val result=ArrayList<List<Record>>()
        var part=ArrayList<Record>()
        var length=0
        val lo=IntArray(2);val hi=IntArray(2)
        for(h in sorted){
            var record=record(h,part.lastOrNull())
            val wide=part.isNotEmpty() && (0..1).any{max(hi[it],h.hi[it])-min(lo[it],h.lo[it])>SPAN}
            if(wide || length+record.length>BODY){
                result.add(part);part=ArrayList();length=0
                record=record(h,null)
            }
            for(a in 0..1){
                lo[a]=if(part.isEmpty())h.lo[a] else min(lo[a],h.lo[a])
                hi[a]=if(part.isEmpty())h.hi[a] else max(hi[a],h.hi[a])
            }
            part.add(record);length+=record.length
        }
        if(part.isNotEmpty())result.add(part)
        return result
    }
    // Начальную вершину выбираем так, чтобы запись вышла короче.
    private fun record(h:House,last:Record?):Record {
        var best:Record?=null
        for(first in 0 until h.size){
            val near=last!=null && abs(h.y(first)-last.house.y(last.first))<=STEP && abs(h.x(first)-last.house.x(last.first))<=STEP
            val steps=(0 until h.size-1).sumOf{splits(h,first+it)}
            val mode=if(h.size==4 && abs(h.y(0)+h.y(2)-h.y(1)-h.y(3))<=1 && abs(h.x(0)+h.x(2)-h.x(1)-h.x(3))<=1 &&
                splits(h,first)==1 && splits(h,first+1)==1)2 else if(steps<STEP)steps+1 else 1
            val length=if(mode==1)2+h.size*4 else 1+(if(near)2 else 4)+(if(mode==2)4 else steps*2)
            if(best==null || length<best.length)best=Record(h,first,near && mode!=1,mode,length)
        }
        return best!!
    }
    private fun splits(h:House,i:Int)=ceil(max(abs(h.y(i+1)-h.y(i)),abs(h.x(i+1)-h.x(i)))/STEP.toDouble()).toInt()

    private fun encode(part:List<Record>):String {
        val y0=part.minOf{it.house.lo[0]};val x0=part.minOf{it.house.lo[1]}
        val body=StringBuilder()
        fun put(v:Int){body.append((48+v).toChar())}
        fun wide(y:Int,x:Int){for(v in listOf(y-y0,x-x0)){put(v shr 6);put(v and 63)}}
        var last:Record?=null
        for(r in part){
            val h=r.house
            put(r.mode+if(r.near)32 else 0)
            if(r.mode==1){
                put(h.size)
                for(i in 0 until h.size)wide(h.y(r.first+i),h.x(r.first+i))
            }else{
                val y=h.y(r.first);val x=h.x(r.first)
                if(r.near){put(y-last!!.house.y(last.first)+32);put(x-last.house.x(last.first)+32)}else wide(y,x)
                for(i in r.first until r.first+if(r.mode==2)2 else h.size-1){
                    val n=splits(h,i)
                    val dy=h.y(i+1)-h.y(i);val dx=h.x(i+1)-h.x(i)
                    for(j in 1..n){
                        put((dy.toDouble()*j/n).roundToInt()-(dy.toDouble()*(j-1)/n).roundToInt()+32)
                        put((dx.toDouble()*j/n).roundToInt()-(dx.toDouble()*(j-1)/n).roundToInt()+32)
                    }
                }
            }
            last=r
        }
        return (y0+9000000).toString().padStart(8,'0')+(x0+18000000).toString().padStart(8,'0')+"00001B"+body
    }

    // Порядок вдоль кривой Гильберта: соседи в списке — соседи на местности.
    private fun hilbert(y:Int,x:Int):Long {
        var u=x;var v=y
        var d=0L
        var s=1 shl 25
        while(s>0){
            val rx=if(u and s!=0)1 else 0
            val ry=if(v and s!=0)1 else 0
            d+=s.toLong()*s*((3*rx) xor ry)
            if(ry==0){
                if(rx==1){u=s-1-(u and (s-1));v=s-1-(v and (s-1))}
                val t=u;u=v;v=t
            }
            s=s shr 1
        }
        return d
    }
}
