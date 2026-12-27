package org.trailbridge

import org.junit.Assert.*
import org.junit.Test

class CourierTest {
    private fun frames(id:String,n:Int,mark:String="a",kind:Char='K')=List(n){"T4"+id+digits(it)+digits(n)+"0".repeat(21)+kind+mark+it}
    private fun set(id:String,n:Int,mark:String="a",kind:Char='K')=SyncSet(listOf(Entry("a.map","Карта")),frames(id,n,mark,kind))

    /** Повторяет поведение Transfer.mc: хранит принятые части и называет номер следующей. */
    private class Watch(var version:String="",var active:List<String> = emptyList()){
        var token="";var size=0
        val parts=mutableListOf<String>()
        fun hear(p:String):String?=when(p[0]){
            'Y'->"R"+p.drop(1)+(if(parts.isNotEmpty() && token==p.drop(1))parts.size else 0)+":"+version
            'I'->{val at=p.drop(1).toInt();"I"+digits(at)+active.drop(at).take(80).joinToString(""){stamp(it).toString().padStart(7,'0')}}
            'X'->{
                val refs=p.drop(22).chunked(3).map{it.toInt()};var start=p.substring(9,12).toInt();var out:String?=null
                for(r in refs){
                    out=accept("T4"+p.substring(2,9)+digits(start)+p.substring(12,15)+active[r].drop(15)) ?: out
                    start++
                }
                out ?: "B"+p.substring(2,9)+start
            }
            else->accept(p)
        }
        private fun accept(p:String):String?{
            val id=p.substring(2,9);val part=p.substring(9,12).toInt()
            if(parts.isNotEmpty() && token==id && part<parts.size)return null
            if(part==0){parts.clear();token=id;size=p.substring(12,15).toInt()}
            if(parts.isEmpty() && part!=0 || token!=id || part!=parts.size)return "ERRПовторите отправку"
            parts+=p
            if(parts.size<size)return null
            active=parts.toList();version=id;parts.clear()
            return "OK"+id
        }
    }
    /** Гоняет обмен. lose решает судьбу каждого сообщения: 0 дошло, 1 пропало, 2 дошло без подтверждения. */
    private fun run(c:Courier,watch:Watch,limit:Int=5000,lose:(Int,String)->Int={_,_->0}):Step{
        var step=c.start();var n=0
        while(n++<limit)when(val now=step){
            is Step.Send->{
                val fate=lose(n,now.payload)
                val answer=if(fate==1)null else watch.hear(now.payload)
                step=if(fate>0)c.lost("Связь прервалась") else{
                    val after=c.delivered()
                    if(answer==null)after else c.reply(answer).let{if(it==Step.Wait)after else it}
                }
            }
            is Step.Retry->step=c.start()
            Step.Wait->step=c.lost("Часы не ответили")
            else->return now
        }
        fail("Обмен не закончился");return Step.Wait
    }

    @Test fun plainTransferSendsEveryPartOnce(){
        val goal=set("0000011",120);val watch=Watch();val c=Courier(goal,null)
        assertEquals(Step.Done,run(c,watch))
        assertEquals(goal.frames,watch.active);assertEquals(120,c.sent);assertEquals(0,c.retries)
    }
    @Test fun lostMessagesContinueFromTheSamePlace(){
        for(fate in 1..2){
            val goal=set("0000012",150);val watch=Watch();val c=Courier(goal,null)
            // Повторять можно только то, чего у часов ещё нет.
            var extra=0
            assertEquals(Step.Done,run(c,watch){n,p->if(p in watch.parts)extra++;if(n%7==0)fate else 0})
            assertEquals(goal.frames,watch.active)
            assertEquals(0,extra)
        }
    }
    @Test fun restartedPhoneContinuesAndReusesOldParts(){
        val old=frames("0000001",90);val watch=Watch("0000001",old)
        val goal=SyncSet(listOf(Entry("a.map","Карта")),frames("0000013",100).mapIndexed{i,f->if(i<60)f else f.dropLast(1)+"z$i"})
        var count=0
        assertTrue(run(Courier(goal,null),watch){_,p->if(p.startsWith("T4") && ++count>5)1 else 0} is Step.Pause)
        val kept=watch.parts.size
        assertTrue("$kept",kept>=60)
        val c=Courier(goal,null)
        assertEquals(Step.Done,run(c,watch));assertEquals(goal.frames,watch.active)
        assertEquals(100-kept,c.sent)
    }
    @Test fun sameContentIsNotSentAgain(){
        val goal=set("0000014",40);val watch=Watch("0000014",goal.frames);val c=Courier(goal,null)
        assertEquals(Step.Done,run(c,watch));assertEquals(0,c.sent)
    }
    @Test fun busyWatchIsNotAnError(){
        val c=Courier(set("0000015",5),null);c.start()
        assertTrue(c.reply("ERRЗагрузка карты") is Step.Retry)
        assertTrue(c.reply("ERRИдёт поход") is Step.Pause)
        c.start()
        assertEquals(Step.Wait,c.reply("ERRПовторите отправку"))
        assertTrue(c.reply("R00000150:") is Step.Send)
        assertTrue(c.reply("ERRПовторите отправку") is Step.Retry)
        assertTrue(c.reply("ERRОшибка хранения") is Step.Fail)
    }
    @Test fun oldWatchGetsTheVersionItNeeds(){
        fun text(kind:Char)=(Courier(set("0000016",5,kind=kind),null).also{it.start()}.reply("ERRНеверный формат") as Step.Fail).reason
        assertTrue(text('B').endsWith("0.12"))
        assertTrue(text('K').endsWith("0.11"));assertTrue(text('E').endsWith("0.10"))
    }
    @Test fun silentWatchPausesInsteadOfLoopingForever(){
        val c=Courier(set("0000017",5),null);var step:Step=c.start();var n=0
        while(step !is Step.Pause){step=c.lost("Часы не ответили");n++;if(n>50)fail()}
        c.hello();assertTrue(c.lost("") is Step.Retry)
    }
    @Test fun removalChecksWhatIsOnTheWatch(){
        val clear=SyncSet(emptyList(),listOf("CLEAR07"))
        Courier(clear,"0000001").let{it.start();assertEquals(Step.Send("CLEAR07"),it.reply("R00000000:0000001"));assertEquals(Step.Done,it.reply("OK"+clear.id))}
        Courier(clear,"0000001").let{it.start();assertTrue(it.reply("R00000000:0000002") is Step.Fail)}
        Courier(clear,"0000001").let{it.start();assertEquals(Step.Done,it.reply("R00000000:"))}
    }
}
