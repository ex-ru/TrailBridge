package org.trailbridge

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Общее состояние процесса. Экран может закрыться, передача и догрузка продолжаются. */
class TrailApp:Application(){
    internal val lib by lazy{Library(this)}
    internal val saved by lazy{SavedAreas(lib)}
    internal val composer by lazy{Composer(lib,saved)}
    internal val bridge by lazy{Bridge(this).also{b->
        b.need={lat,lon->fill(lat,lon)}
        b.watch{follow()}
    }}
    private val worker by lazy{Executors.newSingleThreadExecutor()}
    private val main=Handler(Looper.getMainLooper())
    private var filling=false
    /** Состав набора изменился без участия экрана. */
    internal var changed:()->Unit={}
    internal var auto:Boolean
        get()=lib.prefs.getBoolean("autoFill",false)
        set(on){lib.prefs.edit().putBoolean("autoFill",on).apply();follow()}

    internal fun follow(){
        if(!SyncService.alive && (bridge.busy || auto))
            // Из фона система может не разрешить запуск. Передача тогда идёт, пока жив процесс.
            runCatching{startForegroundService(Intent(this,SyncService::class.java))}
    }
    private fun fill(lat:Double,lon:Double){
        if(!auto || filling || bridge.busy || bridge.pending!=null)return
        val device=bridge.devices.firstOrNull{it.deviceIdentifier==bridge.lastDevice} ?: return
        filling=true
        val now=bridge.confirmed
        worker.execute{
            val pack=runCatching{composer.fill(now,lat,lon)}.getOrNull()
            main.post{
                filling=false
                if(pack!=null){
                    changed()
                    if(!bridge.busy && bridge.pending==null)bridge.send(device,pack.set)
                }
            }
        }
    }
}

/** Держит процесс, пока идёт передача или включена догрузка. */
class SyncService:Service(){
    private val app get()=application as TrailApp
    private val listener={show()}
    private var last=""
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){
        super.onCreate();alive=true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("sync","Передача на часы",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent:Intent?,flags:Int,id:Int):Int{
        val ok=runCatching{
            if(Build.VERSION.SDK_INT>=29)startForeground(1,card(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(1,card())
        }.isSuccess
        if(!ok){stopSelf();return START_NOT_STICKY}
        app.bridge.watch(listener)
        app.bridge.init()
        show()
        return if(app.auto)START_STICKY else START_NOT_STICKY
    }
    override fun onDestroy(){alive=false;app.bridge.unwatch(listener);super.onDestroy()}
    private fun title()=if(app.bridge.busy)app.bridge.state else "Догружаем участки по запросу часов"
    private fun card():Notification{
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,"sync").setSmallIcon(R.drawable.trail_status).setContentTitle("TrailBridge")
            .setContentText(title()).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).apply{
                if(app.bridge.busy)setProgress(app.bridge.total,app.bridge.done,app.bridge.total==0)
            }.build()
    }
    private fun show(){
        val b=app.bridge
        if(!b.busy && !app.auto){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return}
        // Система ограничивает частоту обновлений, поэтому показываем каждый двадцатый шаг.
        val key=if(b.busy && b.total>0)"${b.done*20/b.total}" else title()
        if(key==last)return
        last=key
        getSystemService(Context.NOTIFICATION_SERVICE).let{it as NotificationManager}.notify(1,card())
    }
    companion object{
        internal var alive=false
            private set
    }
}
