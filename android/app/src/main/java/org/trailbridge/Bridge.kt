package org.trailbridge

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice

/** Связь с часами. Живёт вместе с процессом, поэтому закрытый экран не обрывает передачу. */
internal class Bridge(private val ctx:Context){
    private val sdk=ConnectIQ.getInstance(ctx, if(BuildConfig.SIMULATOR)
        ConnectIQ.IQConnectType.TETHERED else ConnectIQ.IQConnectType.WIRELESS)
    private val app=IQApp("6a2a3c759b7844c7ac7395c3a91f39cd")
    private val main=Handler(Looper.getMainLooper())
    // The tethered SDK writes synchronously to a TCP socket.
    private val adbWriter=if(BuildConfig.SIMULATOR) java.util.concurrent.Executors.newSingleThreadExecutor() else null
    private val lock=ctx.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"TrailBridge:sync").apply{setReferenceCounted(false)}
    private val prefs=ctx.getSharedPreferences("library",0)
    private val journal=Journal(ctx.filesDir)
    private val watchers=LinkedHashSet<()->Unit>()
    /** Часы открыли подробный масштаб там, где у них нет участка. */
    var need:(Double,Double)->Unit={_,_->}
    var devices=listOf<IQDevice>()
        private set
    var state="Поиск часов"
        private set
    var busy=false
        private set
    val done get()=courier?.takeIf{!it.probing}?.done ?: 0
    val total get()=courier?.takeIf{!it.probing}?.total ?: 0
    var confirmed:SyncSet?=null
        private set
    var pending:SyncSet?=null
        private set
    var lastDevice=prefs.getLong("syncDevice",-1)
        private set
    var result=prefs.getString("syncResult","").orEmpty()
        private set
    /** Версия набора, которую часы назвали при запуске. Пусто, пока они не выходили на связь. */
    var reported:String?=null
        private set
    /** Прерванный набор продолжим сами, как только часы ответят. Кнопка «Прервать» это отключает. */
    val waiting get()=pending!=null && prefs.getBoolean("syncAuto",false)
    private var courier:Courier?=null
    private var target:IQDevice?=null
    private var epoch=0
    private var ticket=0
    private var hasResult=false
    private var ready=false
    private var prompted=false
    private var started=0L
    private var timer:Runnable?=null
    private val heard=HashSet<Long>()

    init{
        confirmed=journal.read(lastDevice)
        pending=journal.read(lastDevice,true)
        if(pending!=null)result=if(waiting)"Передача не закончена. Продолжится, когда вы откроете TrailBridge на часах" else "Передача прервана"
    }
    fun watch(f:()->Unit){watchers+=f}
    fun unwatch(f:()->Unit){watchers-=f}
    private fun update(s:String){state=s;watchers.toList().forEach{it()}}
    /** Минуты на передачу по скорости прошлой синхронизации. Без неё оценки нет. */
    fun minutes(frames:Int):Int?=prefs.getLong("syncPace",0).takeIf{it>0 && frames>0}?.let{((it*frames+59999)/60000).toInt()}
    fun clearTransferResult(){
        if(!hasResult || busy)return
        hasResult=false
        state=devices.firstOrNull()?.friendlyName ?: "Поиск часов"
    }

    fun init(){
        if(ready){refresh();return}
        runCatching {
            sdk.initialize(ctx,false,object:ConnectIQ.ConnectIQListener {
                override fun onInitializeError(code:ConnectIQ.IQSdkErrorStatus){
                    main.post{update(if(code==ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED)
                        "Для отправки установите Garmin Connect" else "Ошибка Garmin Connect · $code")}
                }
                override fun onSdkReady(){main.post{ready=true;refresh()}}
                override fun onSdkShutDown(){main.post{
                    ready=false;heard.clear();devices=emptyList()
                    if(busy)settle("Garmin Connect отключён. Передача продолжится, когда часы вернутся") else update("Garmin Connect отключён")
                }}
            })
        }.onFailure{update("Garmin Connect недоступен")}
    }
    fun refresh(){
        if(!ready)return
        devices=runCatching{sdk.connectedDevices.orEmpty()}.getOrDefault(emptyList())
        listen()
        if(!busy)update(devices.firstOrNull()?.friendlyName ?: "Подключите часы через Garmin Connect")
    }
    private fun listen(){
        val known=runCatching{sdk.knownDevices.orEmpty()}.getOrDefault(devices)
        for(device in (devices+known).distinctBy{it.deviceIdentifier}){
            if(!heard.add(device.deviceIdentifier))continue
            runCatching{
                sdk.registerForDeviceEvents(device){_,_->main.post{refresh()}}
                sdk.registerForAppEvents(device,if(BuildConfig.SIMULATOR) IQApp("") else app){from,_,data,status->
                    val text=data?.firstOrNull() as? String
                    if(status==ConnectIQ.IQMessageStatus.SUCCESS && text!=null)main.post{hear(from ?: device,text)}
                }
            }.onFailure{heard.remove(device.deviceIdentifier)}
        }
    }
    private fun hear(device:IQDevice,text:String){
        val mine=device.deviceIdentifier==target?.deviceIdentifier || BuildConfig.SIMULATOR
        when{
            text.startsWith("H011")->{
                if(device.deviceIdentifier==lastDevice || BuildConfig.SIMULATOR)reported=text.substringAfter(':')
                if(busy && mine){courier?.hello();again(300,"Часы на связи")}
                else if(!busy && waiting && device.deviceIdentifier==lastDevice)resume(device)
                else update(state)
            }
            text.startsWith("N") && text.length==17->{
                val y=text.substring(1,9).toIntOrNull();val x=text.substring(9).toIntOrNull()
                if(!busy && y!=null && x!=null && device.deviceIdentifier==lastDevice)need((y-9000000)/1e5,(x-18000000)/1e5)
            }
            // Пока ждём повтора, запоздалые ответы не нужны: следующий опрос уточнит всё сам.
            busy && mine && ticket>0->courier?.let{act(it.reply(text))}
        }
    }

    fun discard(){
        if(busy)return
        journal.discard(lastDevice);pending=null;result=""
        prefs.edit().remove("syncResult").putBoolean("syncAuto",false).apply();update("Очередь отменена")
    }
    fun cancel(){if(busy){prefs.edit().putBoolean("syncAuto",false).apply();settle("Прервано. Переданное сохранено на часах")}}
    /** Продолжает начатое, если нужные часы подключены. */
    fun resume(device:IQDevice?=devices.firstOrNull{it.deviceIdentifier==lastDevice}){
        val set=pending
        if(!busy && set!=null && device!=null)send(device,set)
    }
    fun send(device:IQDevice,set:SyncSet){
        if(busy || set.frames.isEmpty())return
        val did=device.deviceIdentifier
        try{if(did!=lastDevice || pending!=set)journal.queue(did,set)}catch(_:Exception){update("Ошибка сохранения очереди");return}
        lastDevice=did;confirmed=journal.read(did);pending=set
        result="";prompted=false;started=0
        prefs.edit().putLong("syncDevice",did).putBoolean("syncAuto",true).remove("syncResult").apply()
        target=device;busy=true;epoch++
        courier=Courier(set,confirmed?.id)
        listen()
        act(courier!!.start())
    }
    private fun later(delay:Long,run:()->Unit){
        timer?.let{main.removeCallbacks(it)}
        val now=epoch
        timer=Runnable{if(epoch==now)run()}.also{main.postDelayed(it,delay)}
    }
    private fun again(delay:Long,reason:String){
        ticket=0
        update("$reason. Продолжим с места остановки…")
        later(delay){courier?.let{act(it.start())}}
    }
    private fun act(step:Step){
        val c=courier ?: return
        when(step){
            is Step.Send->post(c,step.payload)
            Step.Wait->if(!c.probing && c.done==c.total)update("Проверка сохранения на часах…")
            is Step.Retry->{
                // Часы могли закрыть приложение сами. Один раз предлагаем открыть его снова.
                if(step.delay>=5000 && !prompted)target?.let{device->
                    prompted=true
                    runCatching{sdk.openApplication(device,app){_,_,_->}}
                }
                again(step.delay,step.reason)
            }
            is Step.Pause->settle(step.reason)
            is Step.Fail->{prefs.edit().putBoolean("syncAuto",false).apply();settle("Ошибка · "+step.reason)}
            Step.Done->success(c)
        }
    }
    private var number=0
    private fun post(c:Courier,payload:String){
        val device=target ?: return
        val run=epoch
        val mine=++number
        ticket=mine
        lock.acquire(120000)
        if(!c.probing && started==0L)started=SystemClock.elapsedRealtime()
        update(if(c.clear)"Удаление с часов…" else if(c.probing)"Сверяем содержимое часов…" else "Передано ${c.done} из ${c.total}")
        later(25000){act(c.lost("Часы не ответили"))}
        val write=Runnable {
            try{
                sdk.sendMessage(device,app,payload){_,_,status->main.post{
                    if(run==epoch && ticket==mine){
                        if(status==ConnectIQ.IQMessageStatus.SUCCESS){prompted=false;act(c.delivered())}
                        else act(c.lost("Связь прервалась"))
                    }
                }}
            }catch(_:Exception){main.post{if(run==epoch && ticket==mine)act(c.lost("Нет связи с часами"))}}
        }
        if(adbWriter==null)write.run() else adbWriter.execute(write)
    }
    private fun success(c:Courier){
        try{journal.confirm(lastDevice)}catch(_:Exception){settle("Часы ответили, ошибка сохранения статуса");return}
        if(c.sent>=10 && c.retries==0)prefs.edit().putLong("syncPace",(SystemClock.elapsedRealtime()-started)/c.sent).apply()
        confirmed=pending;pending=null;reported=confirmed?.id?.takeIf{!c.clear}.orEmpty()
        settle(if(c.clear)"Готово · набор удалён с часов" else "Готово · карта на часах. Новых частей: ${c.sent} из ${c.total}")
    }
    private fun settle(message:String){
        result=message
        prefs.edit().putString("syncResult",result).apply()
        hasResult=true;epoch++;ticket=0;busy=false;courier=null
        timer?.let{main.removeCallbacks(it)};timer=null
        if(lock.isHeld)lock.release()
        update(message)
    }
}
