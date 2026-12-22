package org.trailbridge

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice

internal class Bridge(private val owner:Activity,private val changed:()->Unit) {
    private val sdk=ConnectIQ.getInstance(owner, if(BuildConfig.SIMULATOR)
        ConnectIQ.IQConnectType.TETHERED else ConnectIQ.IQConnectType.WIRELESS)
    private val app=IQApp("6a2a3c759b7844c7ac7395c3a91f39cd")
    private val main=Handler(Looper.getMainLooper())
    // The tethered SDK writes synchronously to a TCP socket.
    private val adbWriter=if(BuildConfig.SIMULATOR) java.util.concurrent.Executors.newSingleThreadExecutor() else null
    var devices=listOf<IQDevice>()
        private set
    var state="Поиск часов"
        private set
    var busy=false
        private set
    var done=0
        private set
    var total=0
        private set
    /** Минуты на передачу по скорости прошлой синхронизации. Без неё оценки нет. */
    fun minutes(frames:Int):Int?=prefs.getLong("syncPace",0).takeIf{it>0 && frames>0}?.let{((it*frames+59999)/60000).toInt()}
    private var epoch=0
    private var closed=false
    private var hasResult=false
    fun clearTransferResult(){
        if(!hasResult || busy)return
        hasResult=false
        state=devices.firstOrNull()?.friendlyName ?: "Поиск часов"
    }
    private var timeout:Runnable?=null
    private fun update(s:String){state=s; if(!closed)changed()}
    fun init(){
        runCatching {
            sdk.initialize(owner,false,object:ConnectIQ.ConnectIQListener {
                override fun onInitializeError(code:ConnectIQ.IQSdkErrorStatus){
                    main.post{update(if(code==ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED)
                        "Для отправки установите Garmin Connect" else "Ошибка Garmin Connect · $code")}
                }
                override fun onSdkReady(){main.post{refresh()}}
                override fun onSdkShutDown(){main.post{devices=emptyList();finish("Garmin Connect отключён")}}
            })
        }.onFailure{update("Garmin Connect недоступен")}
    }
    fun refresh(){
        if(busy || closed)return
        devices=runCatching{sdk.connectedDevices.orEmpty()}.getOrDefault(emptyList())
        update(devices.firstOrNull()?.friendlyName ?: "Подключите часы через Garmin Connect")
    }
    private fun finish(message:String){
        if(busy){
            result=message
            prefs.edit().putString("syncResult",result).apply()
        }
        hasResult=busy
        epoch++
        timeout?.let { main.removeCallbacks(it) }
        busy=false
        update(message)
    }
    private val journal=Journal(owner.filesDir)
    private val prefs=owner.getSharedPreferences("library",0)
    var confirmed:SyncSet?=null
        private set
    var pending:SyncSet?=null
        private set
    var lastDevice=prefs.getLong("syncDevice",-1)
        private set
    var result=prefs.getString("syncResult","").orEmpty()
        private set
    init{
        confirmed=journal.read(lastDevice)
        pending=journal.read(lastDevice,true)
        if(pending!=null)result="Синхронизация прервана · сохранена очередь"
    }
    fun discard(){
        if(busy)return
        journal.discard(lastDevice);pending=null;result=""
        prefs.edit().remove("syncResult").apply();update("Очередь отменена")
    }
    fun cancel(){if(busy)finish("Прервано · можно продолжить")}
    fun send(device:IQDevice,set:SyncSet){
        if(busy || set.frames.isEmpty())return
        val frames=set.frames
        val clear=frames.first()=="CLEAR07"
        val atlas=frames.first().startsWith("T4")
        val id=if(clear)"CLEAR07" else set.id
        val did=device.deviceIdentifier.toLong()
        try{journal.queue(did,set)}catch(_:Exception){update("Ошибка сохранения очереди");return}
        lastDevice=did;confirmed=journal.read(did);pending=set
        result=""
        prefs.edit().putLong("syncDevice",did).remove("syncResult").apply()
        busy=true
        val run=++epoch
        var resumed=0
        var position=0
        var base=""
        // Компактные блоки понимают часы с версии 0.10. Старые ответят на W ошибкой формата.
        val compact=atlas && frames.any{it[36]=='E' || it[36]=='P'}
        var request=if(clear)"V0000000" else (if(compact)"W" else if(atlas)"V" else "Q")+id
        val delta=Delta(frames)
        var sent=0
        var reused=0
        var sequence=0
        var end=0
        var receipt=false
        var copying=false
        var started=0L
        done=0;total=0
        fun success(){
            try{journal.confirm(did)}catch(_:Exception){finish("Часы ответили, ошибка сохранения статуса");return}
            if(sent>=10)prefs.edit().putLong("syncPace",(SystemClock.elapsedRealtime()-started)/sent).apply()
            confirmed=set;pending=null
            finish(if(clear)"Успешная синхронизация · набор удалён с часов" else
                "Успешная синхронизация · новых частей: $sent из $total")
        }
        fun next(){
            if(run!=epoch || closed)return
            val ticket=++sequence
            timeout?.let{main.removeCallbacks(it)}
            timeout=Runnable{if(epoch==run)finish("Ошибка · часы не подтвердили сохранение")}.also{main.postDelayed(it,25000)}
            if(request.isEmpty() && position==frames.size){
                if(receipt)success() else update("Проверка сохранения на часах…")
                return
            }
            val probe=request.isNotEmpty()
            val (payload,step)=if(probe) request to 0 else delta.next(position,base)
            end=position+step
            if(!probe){done=end;total=frames.size;if(started==0L)started=SystemClock.elapsedRealtime()}
            copying=payload.startsWith("X4")
            update(if(clear)"Удаление с часов…" else if(probe)"Сверяем содержимое часов…" else
                "Синхронизация $end / ${frames.size} · повторно использовано $reused")
            val write=Runnable {
                try{
                    sdk.sendMessage(device,app,payload){_,_,status->main.post{
                        if(run!=epoch || sequence!=ticket)return@post
                        if(status!=ConnectIQ.IQMessageStatus.SUCCESS)finish("Ошибка связи · $status")
                        else if(!probe){
                            if(copying)return@post
                            sent++
                            position=end;next()
                        }
                    }}
                }catch(_:Exception){main.post{if(run==epoch && ticket==sequence)finish("Ошибка связи с часами")}}
            }
            if(adbWriter==null)write.run() else adbWriter.execute(write)
        }
        runCatching{
            sdk.unregisterAllForEvents()
            val replyApp=if(BuildConfig.SIMULATOR) IQApp("") else app
            sdk.registerForAppEvents(device,replyApp){_,_,data,status->main.post{
                if(run!=epoch || status!=ConnectIQ.IQMessageStatus.SUCCESS)return@post
                val reply=data?.firstOrNull() as? String ?: return@post
                when{
                    reply=="ERRНеверный формат" && request.startsWith("W")->
                        finish("Ошибка · обновите TrailBridge на часах до версии 0.10")
                    reply.startsWith("ERR")->finish("Ошибка · "+reply.drop(3))
                    copying && reply=="B"+id+end && end<frames.size->{
                        reused+=end-position;position=end;next()
                    }
                    reply=="OK"+id && (clear || end==frames.size)->{
                        if(copying){reused+=end-position;position=end}
                        receipt=true
                        if(clear || position==frames.size)success()
                    }
                    clear && request=="V0000000" && reply.startsWith("R0000000")->{
                        val active=reply.substringAfter(':',"")
                        when{
                            active.isBlank()->success()
                            active!=confirmed?.id->finish("Ошибка · набор часов изменился, удаление отменено")
                            else->{request="CLEAR07";next()}
                        }
                    }
                    reply.startsWith("R"+id) && request.firstOrNull() in setOf('V','W','Q')->{
                        val start=reply.drop(8).substringBefore(':').toIntOrNull() ?: return@post
                        if(start !in frames.indices)return@post
                        base=reply.substringAfter(':',"")
                        resumed=start
                        position=start
                        request=if(atlas && base.length==7)"I000" else ""
                        next()
                    }
                    request.startsWith("I") && reply.startsWith(request)->{
                        try{request=if(delta.add(reply))"I"+digits(delta.count) else ""}
                        catch(_:Exception){finish("Ошибка индекса карты");return@post}
                        if(request.isEmpty() && base==id && delta.matches()){
                            reused=frames.size;success()
                        }else next()
                    }
                }
            }}
            next()
        }.onFailure{finish("Ошибка · откройте TrailBridge на часах")}
    }
    fun close(){
        closed=true; epoch++; main.removeCallbacksAndMessages(null)
        adbWriter?.shutdownNow()
        runCatching{sdk.unregisterAllForEvents()}
        runCatching{sdk.shutdown(owner)}
    }
}
