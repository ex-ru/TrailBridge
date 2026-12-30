package org.trailbridge

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

class Preview(context:Context):View(context) {
    var region=Region(35.08,33.42,127.0)
    var lines=listOf<Road>()
    var caption=""
    var paper=false
    var names=listOf<MapLabel>()
    var ground=listOf<Road>()
    private val light=listOf("#F5F3EE","#68B7DE","#E2A21A","#A6A39C","#428047","#E44528","#947352","#C5B9B0","#008AC5","#863F65").map(Color::parseColor)
    private val d=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val outline=Path()
    private val medium=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    // Тысячи линий рисуются один раз в картинку. Иначе они перерисовывались на каждом кадре прокрутки.
    init{setLayerType(LAYER_TYPE_SOFTWARE,null)}
    private fun unit()=(if(region.km==127.0)width*0.49 else min(width,height)*0.46)/region.km*111
    private val colors=listOf("#153C37","#70B7D6","#ECCD93","#769591","#B8E5B1","#FF8452","#77BE80","#927E71","#56DFFF","#FEE180").map(Color::parseColor)
    override fun onDraw(canvas:Canvas){
        val w=width.toFloat(); val h=height.toFloat()
        outline.rewind()
        outline.addRoundRect(0f,0f,w,h,22*d,22*d,Path.Direction.CW)
        canvas.clipPath(outline)
        val palette=if(paper)light else colors
        canvas.drawColor(palette[0])
        paint.color=Color.parseColor("#24504A");paint.strokeWidth=d*0.55f
        if(!paper)for(i in 0..12){
            canvas.drawLine(i*36*d,0f,i*36*d,h,paint)
            canvas.drawLine(0f,i*36*d,w,i*36*d,paint)
        }
        val ys=unit()
        val xs=ys*cos(Math.toRadians(region.lat))
        val cx=w/2; val cy=h/2
        paint.strokeJoin=Paint.Join.ROUND; paint.strokeCap=Paint.Cap.ROUND
        paint.style=Paint.Style.FILL
        for(line in ground){
            val a=line.coords
            path.rewind()
            for(i in a.indices step 2){
                val x=(cx+(a[i+1]-region.lon)*xs).toFloat()
                val y=(cy-(a[i]-region.lat)*ys).toFloat()
                if(i==0)path.moveTo(x,y) else path.lineTo(x,y)
            }
            path.close()
            paint.color=if(line.kind==1)0xffaad8ee.toInt() else 0xffa7c99a.toInt()
            canvas.drawPath(path,paint)
        }
        paint.style=Paint.Style.STROKE
        for(line in lines){
            val a=line.coords
            path.rewind()
            for(i in a.indices step 2){
                val x=(cx+(a[i+1]-region.lon)*xs).toFloat()
                val y=(cy-(a[i]-region.lat)*ys).toFloat()
                if(i==0)path.moveTo(x,y) else path.lineTo(x,y)
            }
            paint.color=palette[line.kind]
            if(line.kind==7){
                paint.style=Paint.Style.FILL
                canvas.drawPath(path,paint)
                paint.style=Paint.Style.STROKE
                continue
            }
            paint.strokeWidth=d*when(line.kind){1->1.5f;2->1.15f;5->3.6f;else->0.8f}
            if(line.kind>=8)canvas.drawCircle((cx+(a[1]-region.lon)*xs).toFloat(),(cy-(a[0]-region.lat)*ys).toFloat(),2*d,paint)
            else canvas.drawPath(path,paint)
        }
        paint.style=Paint.Style.FILL

        paint.typeface=medium
        paint.textSize=11*d
        val used=mutableListOf<RectF>()
        for(name in names.sortedBy{it.rank}){
            if(name.rank==3 && region.km>1.2)continue
            val x=(cx+(name.lon-region.lon)*xs).toFloat()
            val y=(cy-(name.lat-region.lat)*ys).toFloat()
            val half=paint.measureText(name.text)/2+4*d
            val rect=RectF(x-half,y-8*d,x+half,y+8*d)
            if(rect.left<6*d || rect.right>w-6*d || rect.top<40*d || rect.bottom>h-24*d || used.any{RectF.intersects(it,rect)})continue
            paint.color=0xe510201d.toInt();canvas.drawRoundRect(rect,4*d,4*d,paint)
            paint.color=Color.WHITE;canvas.drawText(name.text,rect.left+4*d,y+4*d,paint)
            used.add(rect);if(used.size>=6)break
        }
        paint.color=Color.parseColor("#132C29")
        paint.textSize=12*d
        val label=caption
        canvas.drawRoundRect(12*d,12*d,36*d+paint.measureText(label),38*d,13*d,13*d,paint)
        paint.color=Color.parseColor("#CEF68C")
        canvas.drawText(label,24*d,30*d,paint)
        paint.textSize=10*d
        paint.color=Color.parseColor("#112F2B")
        canvas.drawRect(0f,h-21*d,w,h,paint)
        paint.color=Color.parseColor("#D2E3DB")
        canvas.drawText("© OpenStreetMap contributors  ·  ODbL",14*d,h-7*d,paint)
        paint.textAlign=Paint.Align.RIGHT
        canvas.drawText("N ↑",w-16*d,h-7*d,paint)
        paint.textAlign=Paint.Align.LEFT
    }
}
