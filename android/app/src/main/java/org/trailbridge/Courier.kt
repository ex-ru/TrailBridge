package org.trailbridge

/** Что сделать мосту после очередного события. */
internal sealed class Step{
    data class Send(val payload:String):Step()
    data object Wait:Step()
    /** Связь пропала: подождать и спросить часы, с какой части продолжить. */
    data class Retry(val delay:Long,val reason:String):Step()
    /** Повторы кончились. Набор ждёт, пока часы снова не выйдут на связь. */
    data class Pause(val reason:String):Step()
    data class Fail(val reason:String):Step()
    data object Done:Step()
}

/**
 * Протокол одной передачи без Android и Bluetooth. После любого сбоя начинаем с опроса:
 * часы хранят принятые части и называют номер следующей, поэтому сделанное не теряется.
 */
internal class Courier(private val set:SyncSet,private val active:String?){
    private val frames=set.frames
    val clear=frames.first()=="CLEAR07"
    private val atlas=frames.first().startsWith("T4")
    private val id=set.id
    // Z понимают часы с версии 0.12, Y с версии 0.11, W с версии 0.10. Прежние отвечают ошибкой формата.
    private val probe=if(clear)"V0000000" else (when{
        atlas && frames.any{it[36]=='B'}->"Z"
        atlas && frames.any{it[36]=='K' || it[36]=='M'}->"Y"
        atlas && frames.any{it[36]=='E' || it[36]=='P'}->"W"
        atlas->"V"
        else->"Q"
    })+id
    val needs=when(probe[0]){'Z'->"0.12";'Y'->"0.11";'W'->"0.10";else->"0.8"}
    private var delta=Delta(frames)
    private var request=probe
    private var base=""
    private var position=0
    private var end=0
    private var best=0
    private var stalls=0
    private var loading=0
    private var copying=false
    private var receipt=false
    var sent=0
        private set
    var reused=0
        private set
    var retries=0
        private set
    val probing get()=request.isNotEmpty()
    val done get()=end
    val total get()=frames.size

    fun start():Step{
        delta=Delta(frames);request=probe;base="";position=0;end=0;copying=false;receipt=false
        return Step.Send(request)
    }
    /** Часы сообщили, что приложение открыто: счётчик неудач начинается заново. */
    fun hello(){stalls=0;loading=0}
    private fun next():Step{
        if(probing)return Step.Send(request)
        if(position==frames.size)return if(receipt)Step.Done else Step.Wait
        val (payload,step)=delta.next(position,base)
        end=position+step
        copying=payload.startsWith("X4")
        return Step.Send(payload)
    }
    /** Garmin Connect принял сообщение. Для запросов и ссылок ждём ответа самих часов. */
    fun delivered():Step{
        if(probing || copying)return Step.Wait
        sent++;position=end
        return next()
    }
    fun lost(reason:String):Step{
        retries++;stalls++
        val waits=longArrayOf(2000,5000,10000,20000,30000)
        return if(stalls>10)Step.Pause("Часы не отвечают. Откройте TrailBridge на часах, передача продолжится сама")
            else Step.Retry(waits[minOf(stalls,waits.size)-1],reason)
    }
    private fun advance(at:Int){if(at>best){best=at;stalls=0;loading=0}}
    fun reply(r:String):Step{
        when{
            r=="ERRНеверный формат" && probing->return Step.Fail("Обновите TrailBridge на часах до версии $needs")
            r=="ERRИдёт поход"->return Step.Pause("На часах идёт поход. Передача продолжится после него")
            r=="ERRЗагрузка карты"->{
                retries++
                return if(++loading>60)Step.Pause("Часы долго читают карту. Передача продолжится сама") else Step.Retry(3000,"Часы читают карту")
            }
            // Опрос уже ушёл, значит это запоздалый ответ на прежнюю часть.
            r=="ERRПовторите отправку"->return if(probing)Step.Wait else lost("Часть потерялась")
            r.startsWith("ERR")->return Step.Fail(r.drop(3))
            copying && r=="B"+id+end && end<frames.size->{
                reused+=end-position;position=end;copying=false;advance(end);return next()
            }
            r=="OK"+id && (clear || end==frames.size)->{
                if(copying){reused+=end-position;position=end;copying=false}
                receipt=true
                return if(clear || position==frames.size)Step.Done else Step.Wait
            }
            clear && request==probe && r.startsWith("R0000000")->{
                val now=r.substringAfter(':',"")
                if(now.isBlank())return Step.Done
                if(now!=active)return Step.Fail("Набор часов изменился, удаление отменено")
                request="CLEAR07";return next()
            }
            request==probe && r.startsWith("R"+id)->{
                val at=r.drop(8).substringBefore(':').toIntOrNull() ?: return Step.Wait
                if(at !in frames.indices)return Step.Wait
                base=r.substringAfter(':',"")
                position=at;end=at;advance(at)
                request=if(atlas && base.length==7)"I000" else ""
                return next()
            }
            request.startsWith("I") && r.startsWith(request)->{
                try{request=if(delta.add(r))"I"+digits(delta.count) else ""}
                catch(_:Exception){return Step.Fail("Ошибка индекса карты")}
                if(request.isEmpty() && base==id && delta.matches()){reused=frames.size;return Step.Done}
                return next()
            }
        }
        return Step.Wait
    }
}
