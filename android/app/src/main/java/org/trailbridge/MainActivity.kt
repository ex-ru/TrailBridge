package org.trailbridge

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.SpannableString
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.garmin.android.connectiq.IQDevice
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.*

class MainActivity:ComponentActivity(){
    private val app get()=application as TrailApp
    private val lib get()=app.lib
    private val bridge get()=app.bridge
    private val saved get()=app.saved
    private val composer get()=app.composer
    private val follow:()->Unit={
        root.keepScreenOn=bridge.busy
        watch.text=bridge.devices.firstOrNull()?.let{"●  "+it.friendlyName} ?: "○  Нет часов"
        if(shown){if(bridge.busy && syncText!=null)tick() else render()}
    }
    private lateinit var root:LinearLayout
    private lateinit var body:LinearLayout
    private lateinit var nav:LinearLayout
    private lateinit var action:LinearLayout
    private var syncText:TextView?=null
    private var syncBar:ProgressBar?=null
    private lateinit var scroll:ScrollView
    private val notify=registerForActivityResult(ActivityResultContracts.RequestPermission()){}
    private lateinit var watch:TextView
    private val worker=Executors.newSingleThreadExecutor()
    private val ui=Handler(Looper.getMainLooper())
    private var page=0
    private var leave:(Boolean)->Unit={}
    private var currentMap:File?=null
    private var currentTrack:File?=null
    private var track:Track?=null
    private var area=Region(34.92,32.875,3.0)
    private var preview:ParcelMap?=null
    private var options=MapOptions()
    private var task=false
    private var transferring=false
    private var note=""
    private var progress=""
    private var shown=false
    private val ink=Color.rgb(240,246,240)
    private val muted=Color.rgb(161,187,178)
    private val green=Color.rgb(191,245,129)
    private val dark=Color.rgb(12,28,26)
    private val tile=Color.rgb(26,49,45)
    private val line=Color.rgb(47,76,69)
    private val orange=Color.rgb(255,169,116)

    private val importer=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)importFile(uri,lib.prefs.getBoolean("importMap",false))
    }

    private val exportLibrary=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null)transferLibrary(uri,true)
    }
    private val restoreLibrary=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)transferLibrary(uri,false)
    }

    private fun transferLibrary(uri:Uri,export:Boolean){
        if(lib.downloading>=0){announce("Дождитесь загрузки карты");return}
        job(if(export)"Сохранение и проверка копии…" else "Проверка и восстановление…",exclusive=true,work={
            if(export){
                val items=saved.snapshot()
                requireNotNull(contentResolver.openOutputStream(uri,"wt")).use{LibraryArchive.write(it,items)}
                val n=requireNotNull(contentResolver.openInputStream(uri)).use{LibraryArchive.verify(it)}
                check(n==items.size){"Повторная проверка не пройдена"}
                "Копия сохранена и проверена. Файлов: $n. Участков: ${items.sumOf{it.areas.size}}."
            }else{
                var areas=0
                val n=requireNotNull(contentResolver.openInputStream(uri)).use{stream->
                    LibraryArchive.read(stream,lib.maps,lib.routes){items->
                        saved.restore(items)
                        areas=items.sumOf{it.areas.size}
                    }
                }
                "Библиотека восстановлена. Файлов: $n. Участков: $areas. Выберите карту и проверьте маршруты."
            }
        }){message->
            setPage(2)
            AlertDialog.Builder(this).setMessage(message).setPositiveButton("Закрыть",null).show()
        }
    }

    private fun libraryDialog(){
        if(task || bridge.busy || lib.downloading>=0){announce("Дождитесь завершения операции");return}
        val files=lib.all(lib.maps)+lib.all(lib.routes)
        AlertDialog.Builder(this).setTitle("Перенос библиотеки")
            .setMessage("Карты, участки и GPX займут примерно ${"%.1f".format(files.sumOf{it.length()}/1048576.0)} МБ. Сохраните файл вне папки приложения. Он содержит личные координаты без шифрования. Дождитесь сообщения о проверке копии. При восстановлении существующие файлы не заменяются.")
            .setPositiveButton("Сохранить"){_,_->
                if(files.isEmpty())announce("Библиотека пуста")
                else exportLibrary.launch("TrailBridge-${System.currentTimeMillis()}.tbbackup")
            }
            .setNegativeButton("Восстановить"){_,_->restoreLibrary.launch(arrayOf("*/*"))}
            .setNeutralButton("Отмена",null).show()
    }

    private fun dp(i:Int)=(i*resources.displayMetrics.density+0.5).toInt()
    private fun round(color:Int,r:Int=16)=GradientDrawable().apply{setColor(color);cornerRadius=dp(r).toFloat()}
    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun row()=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
    private fun LinearLayout.put(v:View,h:Int=-2,gap:Int=0,weight:Float=0f){
        val width=if(orientation==LinearLayout.VERTICAL)-1 else if(weight>0)0 else -2
        addView(v,LinearLayout.LayoutParams(width,if(h>0)dp(h) else h,weight).apply{
            if(orientation==LinearLayout.VERTICAL)topMargin=dp(gap) else marginStart=dp(gap)
        })
    }
    private fun label(str:String,size:Int=15,color:Int=ink,bold:Boolean=false)=TextView(this).apply{
        text=str;textSize=size.toFloat();setTextColor(color);gravity=Gravity.CENTER_VERTICAL
        typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        setLineSpacing(dp(2).toFloat(),1f)
    }
    private fun press(color:Int,r:Int=15)=RippleDrawable(ColorStateList.valueOf(Color.argb(60,255,255,255)),round(color,r),null)
    private fun button(title:String,primary:Boolean=false,action:()->Unit)=Button(this,null,0).apply{
        text=title;textSize=15f;setTextColor(if(primary)dark else ink)
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        gravity=Gravity.CENTER; background=press(if(primary)green else tile)
        setPadding(dp(10),0,dp(10),0);isFocusable=true
        setOnClickListener{action()}
    }
    private fun more(title:String,open:(View)->Unit)=button("⋮"){}.apply{
        textSize=20f;background=press(Color.TRANSPARENT);minWidth=dp(48)
        contentDescription="Действия · $title";setOnClickListener{open(it)}
    }
    private fun twoLines(title:String,sub:String)=SpannableString(title+"\n"+sub).apply{
        setSpan(ForegroundColorSpan(muted),title.length,length,0)
        setSpan(RelativeSizeSpan(0.84f),title.length,length,0)
    }
    private fun check(title:String,sub:String,on:Boolean,menu:(View)->Unit,change:(Boolean)->Unit):View{
        val box=row().apply{background=round(tile,15);setPadding(dp(10),dp(6),dp(4),dp(6))}
        box.put(CheckBox(this).apply{
            text=twoLines(title,sub);textSize=16f;setTextColor(ink);minHeight=dp(52);setPadding(dp(8),0,0,0)
            isChecked=on;setOnCheckedChangeListener{_,yes->change(yes)}
        },weight=1f)
        box.put(more(title,menu),48)
        return box
    }
    private fun card(title:String,sub:String,active:Boolean=false,menu:((View)->Unit)?=null,action:()->Unit):LinearLayout{
        val box=row().apply{background=press(if(active)line else tile,16);setPadding(dp(16),dp(12),dp(if(menu==null)16 else 4),dp(12))}
        val copy=column()
        copy.put(label(title,17,if(active)green else ink,true))
        if(sub.isNotEmpty())copy.put(label(sub,13,muted),gap=3)
        box.put(copy,weight=1f)
        if(menu==null)box.put(label("›",24,muted),gap=8) else box.put(more(title,menu),48)
        box.setOnClickListener{action()}
        return box
    }
    private fun section(value:String){body.put(label(value,13,muted,true).apply{letterSpacing=0.07f},gap=20)}
    private fun announce(message:String){Toast.makeText(this,message,Toast.LENGTH_LONG).show()}
    private fun setPage(n:Int){page=n;render();scroll.scrollTo(0,0)}

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        root=column().apply{setBackgroundColor(dark)}
        ViewCompat.setOnApplyWindowInsetsListener(root){v,ins->
            val p=ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(p.left,p.top,p.right,p.bottom);ins
        }
        val header=row().apply{setPadding(dp(17),0,dp(18),0)}
        header.put(ImageView(this).apply{setImageResource(R.drawable.trail);adjustViewBounds=true},36)
        header.put(label("TrailBridge",20,ink,true),gap=8,weight=1f)
        watch=label("",13,green,true).apply{
            background=press(tile,20);setPadding(dp(13),0,dp(13),0)
            maxLines=1;maxWidth=dp(170);ellipsize=TextUtils.TruncateAt.END
            setOnClickListener{bridge.refresh();announce(bridge.state)}
        }
        header.put(watch,40)
        root.put(header,64)
        body=column().apply{setPadding(dp(20),dp(8),dp(20),dp(24))}
        scroll=ScrollView(this).apply{addView(body);isVerticalScrollBarEnabled=false}
        root.put(scroll,0,weight=1f)
        action=column().apply{setPadding(dp(20),dp(10),dp(20),dp(10));setBackgroundColor(Color.rgb(17,37,34))}
        root.put(action)
        nav=row().apply{setPadding(dp(14),dp(8),dp(14),dp(10));setBackgroundColor(Color.rgb(17,37,34))}
        root.put(nav,72)
        setContentView(root)
        val back=onBackPressedDispatcher.addCallback(this,false){setPage(0)}
        leave={back.isEnabled=it}
        val prefs=lib.prefs
        progress=prefs.getString("lastDownload","").orEmpty().takeIf{it.startsWith("Ошибка")}.orEmpty()
        options=composer.options()
        currentMap=lib.all(lib.maps).firstOrNull{it.name==prefs.getString("map",null)}
        val selected=lib.all(lib.routes).firstOrNull{it.name==prefs.getString("route",null)}
        val saved=prefs.getString("area",null)?.split(",")?.mapNotNull{it.toDoubleOrNull()}
        if(saved?.size==3)area=Region(saved[0],saved[1],saved[2])
        page=savedInstanceState?.getInt("page") ?: 0
        render()
        bridge.watch(follow)
        app.changed={dropPack();if(shown)render()}
        bridge.init();app.follow();follow()
        currentMap?.let{loadOverview(it)}
        if(selected!=null)loadTrack(selected,false)
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putInt("page",page);super.onSaveInstanceState(outState)}
    override fun onStart(){super.onStart();shown=true;render();poll.run()}
    override fun onStop(){shown=false;ui.removeCallbacks(poll);super.onStop()}
    override fun onDestroy(){browser?.dismiss();bridge.unwatch(follow);app.changed={};worker.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy()}
    private val poll=object:Runnable{
        override fun run(){
            if(!shown)return
            if(lib.downloading>=0){
                val old=progress
                progress=runCatching{lib.progress{if(!task && browser==null)opened(it)}}.getOrElse{it.message?:"Ошибка чтения карты"}
                if(old!=progress) {
                    if(lib.downloading<0)lib.prefs.edit().putString("lastDownload",progress).apply()
                    if(lib.downloading<0 && !task)announce(progress)
                    render()
                }
            }
            ui.postDelayed(this,1500)
        }
    }

    private fun <T> job(message:String,work:()->T,exclusive:Boolean=false,done:(T)->Unit){
        if(task || bridge.busy){announce("Дождитесь завершения операции");return}
        transferring=exclusive;task=true;note=message;render()
        worker.execute{
            val result=runCatching(work)
            ui.post{
                if(isDestroyed)return@post
                transferring=false;task=false;note=""
                result.onSuccess(done).onFailure{note=it.message?:"Не удалось открыть данные";announce(note)}
                render()
            }
        }
    }
    private fun save(){
        lib.prefs.edit().putString("map",currentMap?.name).putString("route",currentTrack?.name)
            .putString("area","${area.lat},${area.lon},${area.km}").apply()
    }
    private fun SavedArea.covers(file:File,t:Track):Boolean{
        if(route!=null && route!=file.name)return false
        val b=region.box()
        return t.segments.all{a->(a.indices step 2).all{i->b.contains(a[i],a[i+1])}}
    }
    private fun loadTrack(f:File,fit:Boolean=true){
        val preferred=currentMap
        job("Читаем маршрут…",{
            val t=lib.readTrack(f)
            val matching=(listOfNotNull(preferred)+lib.all(lib.maps)).distinct().firstOrNull{
                runCatching{t.onMap(Atlas.bounds(it))}.getOrDefault(false)
            }
            t to matching
        }){(t,matching)->
            if(matching==null){
                useMap(null);currentTrack=f;track=t
                if(fit)area=BundleCodec.around(t)
                save();if(fit)setPage(0)
                return@job
            }
            useMap(matching);pick(matching,f.name,true)
            if(!fit)return@job
            setPage(0)
            if(saved.all(matching).none{it.covers(f,t)}){
                AlertDialog.Builder(this).setTitle("Добавить карту вокруг маршрута?")
                    .setMessage("Маршрут отмечен для часов. Участок покажет тропы и развилки рядом с ним. Данные возьмём из карты «"+lib.label(matching)+"».")
                    .setNegativeButton("Только маршрут",null).setPositiveButton("Добавить"){_,_->
                        val near=SavedArea(BundleCodec.around(t),lib.label(f),f.name)
                        saved.save(matching,near);pick(matching,near.syncKey(),true);dropPack();render()
                    }.show()
            }
        }
    }
    /** Новая карта. Маршрут, который ждал свою страну, привязываем сразу. */
    private fun opened(file:File){
        val waiting=currentTrack
        if(waiting!=null)loadTrack(waiting) else if(currentMap==null){useMap(file);setPage(0)}
    }
    private fun importFile(uri:Uri,isMap:Boolean){
        job("Импортируем файл…",{lib.import(uri,isMap)}){if(!isMap)loadTrack(it) else if(currentTrack!=null)opened(it) else{useMap(it);setPage(0)}}
    }
    private fun browse(isMap:Boolean){
        lib.prefs.edit().putBoolean("importMap",isMap).apply()
        importer.launch(arrayOf("*/*"))
    }

    private fun prepare(){
        if(task || bridge.busy)return
        bridge.clearTransferResult()
        val t=track;val settings=options
        val f=currentTrack ?: return
        if(t==null)return
        val region=area
        preview=null;note="";save()
        prepared=listOf(Entry(f.name,"GPX · "+lib.label(f)))
        job("Готовим GPX…",{BundleCodec.prepare(region,emptyList(),t,settings)}){preview=it}
    }
    private fun render(){
        leave(page!=0)
        foot()
        body.removeAllViews();nav.removeAllViews()
        listOf("На часы","Маршруты","Карты").forEachIndexed{i,title->
            val item=button(title){setPage(i)}.apply{
                setTextColor(if(i==page)green else muted)
                background=press(if(i==page)line else Color.TRANSPARENT,16);isSelected=i==page
            }
            nav.put(item,48,weight=1f)
        }
        if(transferring){
            body.put(label("Не закрывайте приложение до завершения.",15,muted),gap=12)
            return
        }
        if(page==0)home() else if(page==1)routes() else maps()
    }
    // Сообщения и ход загрузки. Стоят сразу под заголовком, чтобы их не пришлось искать.
    private fun notices(){
        if(page==0)syncPanel()
        if(note.isNotBlank() && !task)body.put(label(note,14,orange),gap=12)
        if(lib.downloading<0 && progress.isNotBlank()){
            body.put(label(progress,14,if(progress.startsWith("Ошибка"))orange else green),gap=10)
            if(progress.startsWith("Ошибка"))body.put(button("Повторить загрузку"){
                lib.prefs.getString("path",null)?.let{download(it)}
            },48,6)
        }
        if(lib.downloading>=0){
            body.put(label(progress.ifBlank{"Загрузка карты…"},14,green),gap=12)
            val percent=Regex("(\\d+)%$").find(progress)?.groupValues?.get(1)?.toInt()
            body.put(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{isIndeterminate=percent==null;this.progress=percent ?: 0},gap=6)
            body.put(button("Отменить загрузку"){lib.cancel();progress="";render()},46,8)
        }
    }

    // Экран подготовки. Три шага на одной странице, действие всегда внизу.
    private fun home(){
        val f=currentMap
        if(f==null){if(currentTrack!=null)trackOnly() else welcome();return}
        loadOverview(f)
        val p=preview
        body.put(label(if(p==null)"Карта для часов" else "Готово к отправке",28,ink,true))
        if(bridge.devices.isEmpty())body.put(label(bridge.state,14,muted).apply{setOnClickListener{bridge.refresh()}},gap=3)
        val overview=baseMap.takeIf{baseFile==f}
        notices()
        if(p!=null || overview!=null){
            val map=Preview(this)
            if(p==null){
                map.region=overview!!.first
                map.lines=overview.second+routesHere.filter{it.file.name in picks(f)}.flatMap{r->r.track.segments.map{Road(5,it)}}
                map.caption="Обзор страны"
            }else{
                map.region=if(p.region.km<=20)p.region else p.region.copy(km=127.0)
                map.names=p.names;map.ground=p.ground;map.paper=true
                map.lines=p.lines.sortedBy{it.kind==5}
                map.caption="Так будет на часах"
            }
            map.contentDescription=map.caption
            map.setOnClickListener{pickCenter(f)}
            body.put(map,220,14)
            if(p!=null && p.omitted>0)body.put(label("Часть мелких деталей не вошла в память часов. Уменьшите участок или отключите лишние слои.",13,orange),gap=8)
            if(p!=null && p.houses>0)body.put(label("Здания вошли не все: взяты ближайшие к "+(if(byRoute(f))"маршруту и центру участка" else "центру участка")+". На часах они видны, когда линейка показывает 160 м и меньше.",13,muted),gap=8)
        }

        section("1 · СТРАНА")
        body.put(card(lib.label(f),"Обзор всей страны входит всегда"){chooseMap()},gap=8)

        section("2 · МЕСТА И МАРШРУТЫ")
        body.put(label("Галочка означает «держать на часах». Изменения уйдут кнопкой «Отправить на часы».",13,muted),gap=4)
        contents(f)
        if(!scanning && saved.all(f).isEmpty())body.put(label("Добавьте участок, чтобы видеть на часах тропы и улицы. Без него останется обзор страны.",14,muted),gap=8)
        val add=row()
        add.put(button("＋ Участок"){pickCenter(f)},50,weight=1f)
        add.put(button("＋ Маршрут GPX"){browse(false)},50,8,1f)
        body.put(add,gap=8)

        body.put(CheckBox(this).apply{
            text=twoLines("Догружать участки по запросу часов","Приблизите на часах место без подробностей, и телефон сам пришлёт участок ±2 км. Нужны связь с телефоном и открытый TrailBridge на часах, во время записи похода не работает")
            setTextColor(ink);background=round(tile,15);setPadding(dp(8),dp(8),dp(12),dp(8));isChecked=app.auto
            setOnCheckedChangeListener{_,on->if(on)askNotify();app.auto=on}
        },gap=8)

        section("3 · ПОДРОБНОСТЬ")
        val group=RadioGroup(this).apply{background=round(tile,15);setPadding(dp(10),dp(6),dp(10),dp(6))}
        listOf("Экономная" to "Главное. Самая короткая передача",
            "Обычная" to "Для большинства прогулок",
            "Подробная" to "Больше мелких троп и изгибов. Передача дольше").forEachIndexed{i,(name,about)->
            group.addView(RadioButton(this).apply{id=i+1;text=twoLines(name,about);setTextColor(ink);minHeight=dp(54)},RadioGroup.LayoutParams(-1,-2))
        }
        group.check(options.detail+1)
        group.setOnCheckedChangeListener{_,id->
            options=options.copy(detail=id-1)
            lib.prefs.edit().putInt("detail",options.detail).apply()
            changed()
        }
        body.put(group,gap=8)
        body.put(button("Слои карты · "+options.layers.size){settings()},48,8)
    }
    private fun contents(f:File){
        val keys=picks(f)
        for(a in saved.all(f)){
            val on=a.syncKey() in keys
            body.put(check(a.title(),"Участок ±%.1f км\n".format(a.region.km)+status(a.syncKey(),on),on,{areaMenu(it,f,a)}){pick(f,a.syncKey(),it)},gap=8)
        }
        for(r in routesHere){
            val on=r.file.name in keys
            body.put(check(lib.label(r.file),"Маршрут GPX %.1f км\n".format(r.track.km)+status(r.file.name,on),on,{routeMenu(it,r.file)}){pick(f,r.file.name,it)},gap=8)
        }
        if(scanning)body.put(label("Ищем маршруты на этой карте…",13,muted),gap=8)
    }
    private fun welcome(){
        body.put(label("Карта для часов",28,ink,true))
        body.put(label("Скачайте страну, отметьте места и маршруты, отправьте на часы. В походе телефон и интернет не нужны.",15,muted),gap=6)
        notices()
        val maps=lib.all(lib.maps)
        if(maps.isEmpty())body.put(button("Скачать карту страны",true){catalogue()},54,18)
        else{
            section("ВЫБЕРИТЕ СТРАНУ")
            for(f in maps)body.put(card(lib.label(f),"%.1f МБ".format(f.length()/1048576.0)){useMap(f);render()},gap=8)
        }
        body.put(button("Открыть файл .map"){browse(true)},50,10)
        body.put(button("Открыть маршрут GPX"){browse(false)},50,10)
    }
    /** Маршрут, для которого нет скачанной страны. На часы уйдёт одна линия. */
    private fun trackOnly(){
        val route=currentTrack ?: return
        body.put(label(lib.label(route),28,ink,true).apply{maxLines=2})
        track?.let{body.put(label("Маршрут · %.1f км".format(it.km),15,muted),gap=3)}
        notices()
        val map=Preview(this)
        map.region=preview?.region ?: area
        map.lines=preview?.lines ?: track?.segments.orEmpty().map{Road(5,it)}
        map.caption="Линия GPX"
        body.put(map,220,14)
        body.put(label("Для этого места нет карты. Скачайте страну, чтобы видеть тропы и развилки вокруг маршрута.",15,orange),gap=14)
        body.put(button("Скачать карту страны",true){catalogue()},54,12)
        body.put(button("Открыть файл .map"){browse(true)},50,8)
        body.put(button("Центр и радиус линии"){coordinates()},50,8)
        body.put(button("Убрать маршрут с экрана"){if(!task&&!bridge.busy){currentTrack=null;track=null;dropPack();save();render()}},50,8)
    }
    private fun chooseMap(){
        val files=lib.all(lib.maps)
        AlertDialog.Builder(this).setTitle("Страна")
            .setSingleChoiceItems(files.map{lib.label(it)}.toTypedArray(),files.indexOf(currentMap)){d,i->
                d.dismiss();useMap(files[i]);setPage(0)
            }
            .setNeutralButton("Скачать другую"){_,_->catalogue()}
            .setNegativeButton("Закрыть",null).show()
    }

    // Нижняя панель: ход операции либо следующий шаг.
    private fun foot(){
        action.removeAllViews();syncText=null;syncBar=null
        fun bar()=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{isIndeterminate=true}
        val f=currentMap
        val p=preview
        when{
            task || queued->{
                action.put(label(if(task)note else "Ищем маршруты на карте…",15,green,true));action.put(bar(),gap=6)
            }
            bridge.busy->{
                syncText=label("",15,green,true).also{action.put(it)}
                syncBar=bar().also{action.put(it,gap=6)}
                action.put(label("Телефон можно убрать. Если часы закроют TrailBridge, откройте его снова: передача продолжится с того же места",13,muted),gap=4)
                action.put(button("Прервать"){bridge.cancel()},48,8)
                tick()
            }
            (f==null && currentTrack==null)->{}
            p==null->{
                if(f==null)action.put(button("Подготовить только линию"){prepare()},52)
                else{
                    val keys=picks(f)
                    val n=saved.all(f).count{it.syncKey() in keys};val m=routesHere.count{it.file.name in keys}
                    val delta=difference(f)
                    action.put(label("Обзор страны  ·  участков: $n  ·  маршрутов: $m"+if(delta.isEmpty())"" else "\n"+delta,13,muted))
                    val pair=row()
                    pair.put(button("Отправить на часы",true){build(true)},52,weight=1.7f)
                    pair.put(button("Просмотр"){build()},52,8,1f)
                    action.put(pair,gap=8)
                }
            }
            else->{
                action.put(label(volume(p),13,muted))
                if(bridge.pending!=null)action.put(label("Сначала продолжите или отмените прошлую передачу",14,orange),gap=6)
                else action.put(button(if(bridge.confirmed?.frames==p.packets)"Сверить с часами" else "Отправить на часы",true){
                    if(f!=null)send(p)
                    else AlertDialog.Builder(this).setTitle("Отправить только линию?").setMessage("Троп и развилок на часах не будет. Можно сначала скачать карту страны.")
                        .setNegativeButton("Назад",null).setPositiveButton("Отправить"){_,_->send(p)}.show()
                },52,8)
            }
        }
        action.visibility=if(action.childCount==0)View.GONE else View.VISIBLE
    }
    private fun tick(){
        syncText?.text=bridge.state
        syncBar?.apply{
            isIndeterminate=bridge.total==0
            if(bridge.total>0){max=bridge.total;setProgress(bridge.done,true)}
        }
    }
    private fun volume(p:ParcelMap):String{
        val known=bridge.confirmed?.frames.orEmpty().mapTo(HashSet()){stamp(it)}
        val fresh=p.packets.filter{stamp(it) !in known}
        val size="%.0f КБ".format(p.packets.sumOf{it.length}/1024.0)
        val time=bridge.minutes(fresh.size)?.let{"  ·  около $it мин"}.orEmpty()
        return when{
            fresh.isEmpty()->"$size  ·  всё уже передано"
            fresh.size==p.packets.size->"$size  ·  частей: ${fresh.size}$time"
            else->"$size  ·  передать частей: ${fresh.size} из ${p.packets.size}$time"
        }
    }

    private fun picks(file:File)=composer.picks(file,bridge.confirmed)
    private fun pick(file:File,key:String,on:Boolean){
        val next=if(on)picks(file)+key else picks(file)-key
        composer.choose(file,next)
        if(file==currentMap)dropPack()
        // Галочка меняет подпись строки, поэтому перерисовываем после её анимации.
        body.post{if(!isDestroyed)render()}
    }
    private fun dropPack(){preview=null;prepared=emptyList();bridge.clearTransferResult()}
    private fun changed(){
        val ready=preview!=null
        dropPack()
        if(ready)render() else foot()
    }
    private fun useMap(file:File?){
        if(file!=currentMap){currentMap=file;dropPack()}
        if(file!=null){currentTrack=null;track=null;loadOverview(file)}
        save()
    }
    private fun build(deliver:Boolean=false){
        val file=currentMap ?: return
        if(scanning){queued=true;direct=deliver;foot();return}
        val keys=picks(file)
        val routes=routesHere
        val setup=options
        job("Собираем карту для часов…",{composer.build(file,keys,routes,setup)}){pack->
            prepared=pack.set.items
            bridge.clearTransferResult()
            preview=pack.map
            if(deliver)ui.post{if(!isDestroyed)send(pack.map)} else setPage(0)
        }
    }
    private fun byRoute(f:File)=saved.all(f).any{it.route!=null}
    private fun settings(){
        val panel=column().apply{setPadding(dp(20),dp(6),dp(20),dp(10))}
        val f=currentMap
        val linked=f!=null && byRoute(f)
        val widths=listOf(250,500,1000,2000)
        var spinner:Spinner?=null
        if(linked){
            panel.put(label("Участки, связанные с маршрутом",14,muted),gap=8)
            spinner=Spinner(this).apply{
                adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("Весь участок")+widths.map{"До $it м от маршрута"})
                setSelection(if(options.along)widths.indexOf(options.corridor)+1 else 0)
            }
            panel.put(spinner,48)
        }
        val labels=mapOf(4 to "Тропы",6 to "Лесные дороги",2 to "Основные дороги",3 to "Улицы",1 to "Реки и вода",7 to "Здания",8 to "Источники воды",9 to "Туристические объекты")
        val selected=options.layers.toMutableSet()
        for((id,title) in labels)panel.put(CheckBox(this).apply{
            text=title;isChecked=id in selected
            setOnCheckedChangeListener{_,yes->if(yes)selected.add(id) else selected.remove(id)}
        },48)
        AlertDialog.Builder(this).setTitle("Слои карты").setView(ScrollView(this).apply{addView(panel)})
            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить"){_,_->
                if(selected.isEmpty()){announce("Выберите хотя бы один слой");return@setPositiveButton}
                val at=spinner?.selectedItemPosition
                options=options.copy(corridor=if(at!=null && at>0)widths[at-1] else options.corridor,layers=selected,along=if(at==null)options.along else at>0)
                lib.prefs.edit().putInt("corridor",options.corridor)
                    .putStringSet("layers",selected.map{it.toString()}.toSet()).putBoolean("along",options.along).apply()
                dropPack();render()
            }.show()
    }

    private var browser:android.app.Dialog?=null
    private var baseFile:File?=null
    private var baseMap:Pair<Region,List<Road>>?=null
    private var routesHere=emptyList<MapRoute>()
    private var scanned=""
    private var scanning=false
    private var queued=false
    private var direct=false
    private fun routesOn(file:File)=composer.routesOn(file)
    private fun loadOverview(file:File){
        val key=file.name+lib.all(lib.routes).joinToString{it.name}
        if(scanned==key)return
        scanned=key;scanning=true;queued=false
        if(baseFile!=file){baseFile=file;baseMap=null;routesHere=emptyList()}
        val known=baseMap
        worker.execute{
            val outline=known ?: runCatching{Atlas.outline(file)}.getOrNull()
            val found=runCatching{routesOn(file)}.getOrDefault(emptyList())
            ui.post{if(!isDestroyed && scanned==key){baseMap=outline;routesHere=found;scanning=false;render();if(queued){queued=false;build(direct)}}}
        }
    }
    private fun editArea(file:File,item:SavedArea,suggested:String="",done:(SavedArea)->Unit){
        val routes=routesHere
        val panel=column().apply{setPadding(dp(20),dp(6),dp(20),dp(10))}
        val field=EditText(this).apply{hint="Например, Троодос";setText(item.name.ifBlank{suggested});isSingleLine=true;selectAll()}
        panel.put(field)
        var route:Spinner?=null
        if(routes.isNotEmpty()){
            panel.put(label("Связать с маршрутом",14,muted),gap=8)
            route=Spinner(this).apply{
                adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("Без связи")+routes.map{lib.label(it.file)})
                setSelection(routes.indexOfFirst{it.file.name==item.route}+1)
            }
            panel.put(route,48)
        }
        AlertDialog.Builder(this).setTitle("Название участка").setView(panel).setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить"){_,_->
                val next=item.copy(name=field.text.toString().trim().take(48),route=route?.let{routes.getOrNull(it.selectedItemPosition-1)?.file?.name})
                saved.save(file,next);done(next)
            }.show()
    }
    private fun menu(anchor:View,vararg items:Pair<String,()->Unit>?){
        val list=items.filterNotNull()
        PopupMenu(this,anchor).apply{
            list.forEachIndexed{i,item->getMenu().add(0,i,i,item.first)}
            setOnMenuItemClickListener{list[it.itemId].second();true}
        }.show()
    }
    private fun onWatch(key:String)=("Удалить с часов" to {removeWatch(key)}).takeIf{bridge.confirmed?.has(key)==true}
    private fun areaMenu(anchor:View,file:File,item:SavedArea)=menu(anchor,
        "Показать на карте" to {pickCenter(file,item.region)},
        "Изменить название" to {editArea(file,item){dropPack();render()}},
        onWatch(item.syncKey()),
        "Удалить с телефона" to {
            AlertDialog.Builder(this).setTitle("Удалить участок с телефона?")
                .setMessage("Сотрётся сохранённая рамка. Карта страны, маршруты и данные на часах останутся.")
                .setNegativeButton("Отмена",null).setPositiveButton("Удалить"){_,_->
                    pick(file,item.syncKey(),false);saved.remove(file,item.region);dropPack();render()
                }.show()
        })
    private fun routeMenu(anchor:View,file:File)=menu(anchor,
        routesHere.find{it.file==file}?.let{r->"Показать на карте" to {currentMap?.let{pickCenter(it,BundleCodec.around(r.track))};Unit}},
        "Переименовать" to {
            val field=EditText(this).apply{setText(lib.label(file));selectAll()}
            AlertDialog.Builder(this).setTitle("Название маршрута").setView(column().apply{setPadding(dp(20),dp(6),dp(20),0);put(field)})
                .setPositiveButton("Сохранить"){_,_->if(field.text.isNotBlank()){lib.rename(file,field.text.toString());dropPack();render()}}
                .setNegativeButton("Отмена",null).show()
        },
        onWatch(file.name),
        "Удалить с телефона" to {removeFile(file,false)})

    private fun pickCenter(file:File,initial:Region?=null){
        job("Открываем карту…",{routesOn(file)}){routes->
            useMap(file)
            val map=runCatching{OfflineMap(this,file,routes)}.getOrElse{
                announce(it.message?:"Не удалось открыть карту");return@job
            }
            val dialog=android.app.Dialog(this,R.style.Trail)
            browser=dialog
            dialog.setOnDismissListener{map.close();if(browser===dialog)browser=null}
            val panel=column().apply{setBackgroundColor(dark)}
            ViewCompat.setOnApplyWindowInsetsListener(panel){v,ins->
                val p=ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(p.left+dp(12),p.top+dp(6),p.right+dp(12),p.bottom+dp(10));ins
            }
            val title=row()
            title.put(button("‹"){dialog.dismiss()}.apply{contentDescription="Назад";textSize=24f;minWidth=dp(48)},48)
            title.put(label(lib.label(file),20,ink,true).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END},gap=12,weight=1f)
            title.put(button("Вся карта"){map.fit()},48,4)
            panel.put(title)
            panel.put(map,0,8,1f)
            panel.put(label("© OpenStreetMap contributors  ·  ODbL  ·  Mapsforge",11,muted),gap=3)
            val hint=label("Приблизьте нужное место и подберите размер квадрата. Он попадёт на часы подробно.",14,ink)
            panel.put(hint,gap=6)
            val size=row()
            val caption=label("",15,green,true)
            val slider=SeekBar(this).apply{max=100;contentDescription="Размер участка"}
            // Логарифмическая шкала: 0,5–20 км.
            fun radius(km:Double){
                map.radius=km
                caption.text="±%.1f км".format(map.radius)
            }
            fun show(r:Region){
                radius(r.km);map.fit(r.box())
                slider.progress=(ln(map.radius/0.5)/ln(40.0)*100).roundToInt()
            }
            slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar,v:Int,user:Boolean){if(user)radius(0.5*40.0.pow(v/100.0))}
                override fun onStartTrackingTouch(bar:SeekBar){}
                override fun onStopTrackingTouch(bar:SeekBar){map.fit(map.selection().box())}
            })
            size.put(label("Размер",14,muted))
            size.put(slider,48,4,1f)
            size.put(caption,gap=4)
            // Масштаб меняется на самой карте, чтобы кнопки не путали с размером участка.
            val zoom=column()
            zoom.put(button("+"){map.zoom(1)}.apply{contentDescription="Приблизить";textSize=20f},48)
            zoom.put(button("−"){map.zoom(-1)}.apply{contentDescription="Отдалить";textSize=20f},48,8)
            map.addView(zoom,FrameLayout.LayoutParams(dp(48),-2,Gravity.END or Gravity.CENTER_VERTICAL).apply{marginEnd=dp(8)})
            panel.put(size,gap=6)
            val walk=button("Пеший путь"){}
            walk.setOnClickListener {
                val point=map.selection()
                val start=map.startPoint
                if(start==null){
                    AlertDialog.Builder(this).setTitle("Проложить пеший маршрут")
                        .setMessage("Центр карты станет стартом. Затем сдвиньте карту до финиша. Путь строится по данным .map, в которых могут отсутствовать ограничения прохода.")
                        .setNegativeButton("Отмена",null).setPositiveButton("Здесь старт"){_,_->
                            map.startPoint=point;walk.text="Финиш здесь"
                            hint.text="Сдвиньте карту до цели и нажмите «Финиш здесь». Красная линия пока показывает прямую."
                        }.show()
                }else{
                    AlertDialog.Builder(this).setTitle("Финиш в центре карты?")
                        .setMessage("Старт и финиш привяжутся к ближайшим вершинам дорог в пределах 150 м. Проверьте путь перед выходом.")
                        .setNegativeButton("Двигать",null).setNeutralButton("Сброс"){_,_->
                            map.startPoint=null;walk.text="Пеший путь";hint.text="Найдите место и подберите размер квадрата."
                        }.setPositiveButton("Построить"){_,_->
                            walk.isEnabled=false;hint.text="Ищем пеший путь…"
                            worker.execute{
                                val result=runCatching{lib.storeTrack(FootRouter.route(file,start,point))}
                                ui.post{
                                    if(isDestroyed || !dialog.isShowing)return@post
                                    walk.isEnabled=true
                                    result.onSuccess{f->
                                        dialog.dismiss();loadTrack(f)
                                    }.onFailure{hint.text=it.message ?: "Не удалось построить путь"}
                                }
                            }
                        }.show()
                }
            }
            val areas=saved.all(file)
            map.showAreas(areas)
            val list=row()
            if(areas.isNotEmpty())list.put(button("Участки · "+areas.size){
                AlertDialog.Builder(this).setTitle("Показать участок")
                    .setItems(areas.map{it.title()+" · %.1f км".format(it.region.km)}.toTypedArray()){_,i->show(areas[i].region);hint.text=areas[i].title()}
                    .setNegativeButton("Закрыть",null).show()
            },48,weight=1f)
            if(routes.isNotEmpty())list.put(button("GPX · "+routes.size){
                AlertDialog.Builder(this).setTitle("Показать маршрут")
                    .setItems(routes.map{lib.label(it.file)+" · %.1f км".format(it.track.km)}.toTypedArray()){_,i->show(BundleCodec.around(routes[i].track));hint.text=lib.label(routes[i].file)}
                    .setNegativeButton("Закрыть",null).show()
            },48,if(list.childCount>0)6 else 0,1f)
            list.put(walk,48,if(list.childCount>0)6 else 0,1f)
            panel.put(list,gap=8)
            val save=button("Добавить этот участок",true){}
            save.setOnClickListener{
                val chosen=map.selection()
                val item=areas.find{it.region==chosen} ?: SavedArea(chosen,"")
                save.isEnabled=false
                worker.execute{
                    val place=composer.place(file,chosen)
                    ui.post{
                        if(isDestroyed || !dialog.isShowing)return@post
                        save.isEnabled=true
                        editArea(file,item,place){
                            pick(file,it.syncKey(),true);dropPack();dialog.dismiss();setPage(0)
                        }
                    }
                }
            }
            panel.put(save,52,8)
            radius(3.0);slider.progress=(ln(6.0)/ln(40.0)*100).roundToInt()
            dialog.setContentView(panel);dialog.show()
            map.post{if(dialog.isShowing){if(initial==null)map.fit() else show(initial)}}
        }
    }
    private var prepared=emptyList<Entry>()
    /** Где лежит карта, участок или маршрут и что с ним будет после отправки. */
    private fun status(key:String,on:Boolean?=null):String{
        val there=bridge.confirmed?.has(key)==true
        return when{
            bridge.pending?.has(key)==true && !there->if(bridge.busy)"● передаётся на часы" else "◐ передача не закончена"
            there && on==false->"● на часах · будет убран при отправке"
            there->"● в телефоне и на часах"
            on==true->"○ пока в телефоне · попадёт на часы при отправке"
            else->"○ только в телефоне"
        }
    }
    private fun askNotify(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            notify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    private fun outdated()=bridge.confirmed?.frames?.let{f->f.first().startsWith("T4") && f.any{it[36]=='A' || it[36]=='C'} && f.none{it[36]=='K'}}==true
    private fun difference(file:File):String{
        val now=bridge.confirmed ?: return "На часы ещё ничего не отправляли"
        if(!now.has(file.name))return if(now.items.isEmpty())"На часах пока нет карт" else "На часах сейчас другая карта, эта её заменит"
        if(outdated())return "На часах карта старого формата. Отправьте её заново, чтобы средние масштабы стали подробными"
        val here=saved.all(file).map{it.syncKey()}+routesHere.map{it.file.name}
        val want=picks(file).filter{it in here}.toSet()
        val have=now.items.map{it.key}.toSet()-file.name
        val plus=(want-have).size;val minus=if(scanning)0 else (have-want).size
        return if(plus+minus==0)"Состав на часах совпадает" else "Изменится на часах: "+listOfNotNull("добавится $plus".takeIf{plus>0},"уберётся $minus".takeIf{minus>0}).joinToString(", ")
    }
    private fun send(p:ParcelMap)=submit(SyncSet(prepared,p.packets))
    private fun submit(set:SyncSet,locked:Boolean=false){
        if(task||bridge.busy)return
        bridge.refresh()
        val devices=bridge.devices.filter{!locked || it.deviceIdentifier.toLong()==bridge.lastDevice}
        if(devices.isEmpty()){announce("Подключите часы через Garmin Connect");return}
        if(devices.size==1){confirm(devices[0],set);return}
        AlertDialog.Builder(this).setTitle("Какие часы?")
            .setItems(devices.map{it.friendlyName}.toTypedArray()){_,i->confirm(devices[i],set)}
            .setNegativeButton("Отмена",null).show()
    }
    private fun confirm(device:IQDevice,set:SyncSet){
        val same=device.deviceIdentifier.toLong()==bridge.lastDevice
        val removed=bridge.confirmed?.items.orEmpty().filterNot{set.has(it.key)}
        val warning=when{
            !same || bridge.confirmed==null->"Что сейчас на часах, неизвестно. Этот набор заменит прежний."
            removed.isEmpty()->"Передадим только изменившиеся части."
            else->"С часов будут удалены: "+removed.joinToString{it.title}+"."
        }
        val replace=if(bridge.pending!=null && bridge.pending!=set)" Незавершённая передача будет отменена." else ""
        AlertDialog.Builder(this).setTitle("Отправить на "+device.friendlyName+"?")
            .setMessage(warning+replace+"\n\nОткройте TrailBridge на часах из списка приложений. Если связь прервётся, передача продолжится с того же места.")
            .setPositiveButton("Отправить"){_,_->
                askNotify()
                bridge.send(device,set);render()
            }
            .setNegativeButton("Отмена",null).show()
    }
    private fun removeWatch(key:String){
        val old=bridge.confirmed ?: return
        if(old.has(key))submit(old.without(key),true)
    }
    private fun syncPanel(){
        if(bridge.busy)return
        if(bridge.result.isNotBlank())body.put(label(bridge.result,14,if(bridge.pending!=null)orange else green),gap=8)
        bridge.pending?.let{q->
            val pair=row()
            pair.put(button("Продолжить передачу",true){submit(q,true)},50,weight=1.6f)
            pair.put(button("Отменить"){bridge.discard()},50,8,1f)
            body.put(pair,gap=8)
        }
    }
    private fun removeFile(file:File,isMap:Boolean){
        if(bridge.busy || task || bridge.pending!=null){announce("Сначала завершите операцию или отмените прошлую передачу");return}
        AlertDialog.Builder(this).setTitle("Удалить с телефона?")
            .setMessage((if(isMap)"Удалятся карта, её участки и кеш. GPX останутся." else "Удалится GPX из библиотеки. Участки останутся.")+" На часах ничего не изменится.")
            .setPositiveButton("Удалить"){_,_->
                if(!file.delete()){announce("Не удалось удалить файл");return@setPositiveButton}
                if(isMap){
                    saved.clear(file);OfflineMap.clearCache(this,file)
                    if(currentMap==file){currentMap=null;baseFile=null;baseMap=null;routesHere=emptyList();scanned="";scanning=false}
                }else{
                    saved.detach(file)
                    if(currentTrack==file){currentTrack=null;track=null}
                }
                lib.prefs.edit().remove("label/"+file.name).remove("source/"+file.name).remove("chosen/"+file.name).apply()
                dropPack();save();render()
            }.setNegativeButton("Отмена",null).show()
    }

    private fun coordinates(){
        if(task||bridge.busy)return
        val box=column().apply{setPadding(dp(22),0,dp(22),0)}
        fun field(title:String,v:Double)=EditText(this).apply{
            box.put(label(title,13,muted),gap=10)
            inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText("%.5f".format(Locale.US,v).trimEnd('0').trimEnd('.'));box.put(this)
        }
        val y=field("Широта",area.lat);val x=field("Долгота",area.lon);val r=field("Радиус, км · 0,5–20",area.km)
        val dialog=AlertDialog.Builder(this).setTitle("Центр области").setView(box)
            .setPositiveButton("Применить"){_,_->
                fun read(v:EditText)=v.text.toString().replace(',','.').toDoubleOrNull() ?: Double.NaN
                val next=Region(read(y),read(x),read(r))
                if(next.lat in -85.0..85.0 && next.lon in -180.0..180.0 && next.km in 0.5..20.0){
                    area=next;prepare()
                }else announce("Проверьте координаты и радиус")
            }.setNegativeButton("Отмена",null)
        track?.let{t->dialog.setNeutralButton("По GPX"){_,_->area=BundleCodec.around(t);prepare()}}
        dialog.show()
    }

    private fun routes(){
        body.put(label("Маршруты",28,ink,true))
        body.put(label("Отметьте маршруты, которые нужны на часах",14,muted),gap=5)
        notices()
        body.put(button("＋ Импортировать GPX",true){browse(false)},54,16)
        val files=lib.all(lib.routes)
        section("В ТЕЛЕФОНЕ · ${files.size}")
        if(files.isEmpty())body.put(label("Здесь появятся GPX и пешие пути, проложенные по карте.",15,muted),gap=12)
        val f=currentMap
        val keys=f?.let{picks(it)}.orEmpty()
        for(file in files){
            val here=routesHere.any{it.file==file}
            val on=file.name in keys
            body.put(if(f!=null && here)check(lib.label(file),status(file.name,on),on,{routeMenu(it,file)}){pick(f,file.name,it)}
                else card(lib.label(file),status(file.name),currentTrack==file,{routeMenu(it,file)}){loadTrack(file)},gap=8)
        }
    }
    private fun maps(){
        body.put(label("Карты",28,ink,true))
        body.put(label("Карта страны хранится в телефоне. На часы уходят её обзор и отмеченные участки с маршрутами. Одновременно на часах помещается одна страна.",14,muted),gap=5)
        body.put(button("Скачать страну",true){catalogue()},54,16)
        notices()
        val files=lib.all(lib.maps)
        section("В ТЕЛЕФОНЕ · ${files.size}")
        for(f in files){
            body.put(card(lib.label(f),"%.1f МБ · участков: %d\n".format(f.length()/1048576.0,saved.all(f).size)+status(f.name),f==currentMap,{
                menu(it,"Открыть карту" to {pickCenter(f)},"Отправить на часы" to {useMap(f);render();build(true)},onWatch(f.name),"Удалить с телефона" to {removeFile(f,true)})
            }){useMap(f);render()},gap=8)
            if(f==currentMap)contents(f)
        }
        section("НА ЧАСАХ")
        val set=bridge.confirmed
        if(set==null || set.items.isEmpty())body.put(label("Состав появится после первой синхронизации.",14,muted),gap=8)
        else{
            val live=bridge.reported
            body.put(label(if(live==null)"По последней отправке" else if(live==set.id)"Часы подтвердили этот набор" else "Часы сообщили о другом наборе. Отправьте карту заново",13,if(live==null || live==set.id)muted else orange),gap=4)
            val local=files.map{it.name}+lib.all(lib.routes).map{it.name}+files.flatMap{saved.all(it)}.map{it.syncKey()}
            for(item in set.items)body.put(card(item.title,if(item.key in local)"" else "Только на часах: в телефоне уже удалено",menu={menu(it,onWatch(item.key))}){},gap=8)
        }
        section("ЕЩЁ")
        body.put(button("Открыть файл .map"){browse(true)},50,8)
        body.put(button("Перенос библиотеки"){libraryDialog()},50,8)
        body.put(button("Источники и лицензии"){
            val credits=assets.open("credits.txt").bufferedReader().use{it.readText()}
            AlertDialog.Builder(this).setTitle("Источники и лицензии").setMessage(credits)
                .setPositiveButton("Закрыть",null).show()
        },50,8)
        body.put(label("Mapsforge v5  ·  © OpenStreetMap contributors\nopenstreetmap.org/copyright  ·  ODbL 1.0",12,muted),gap=16)
    }
    private fun catalogue(){
        val panel=column().apply{setPadding(dp(20),0,dp(20),0)}
        val query=EditText(this).apply{hint="Поиск по названию";isSingleLine=true}
        val list=ListView(this)
        panel.put(query);panel.put(list,360)
        val dialog=AlertDialog.Builder(this).setTitle("Каталог Mapsforge").setView(panel).setNegativeButton("Закрыть",null).create()
        fun filter(q:String){
            val paths=lib.catalog.filter{it.contains(q,true)||lib.title(it).contains(q,true)}.sortedBy{lib.title(it)}
            list.adapter=ArrayAdapter(this,android.R.layout.simple_list_item_1,paths.map{lib.title(it)+"  ·  "+it.substringBeforeLast('/')})
            list.setOnItemClickListener{_,_,i,_->dialog.dismiss();download(paths[i])}
        }
        query.doAfterTextChanged{filter(it.toString().trim())};filter("");dialog.show()
    }
    private fun download(path:String){
        val existing=lib.all(lib.maps).find{lib.prefs.getString("source/"+it.name,null)==path}
        if(existing!=null){announce("Карта уже скачана");useMap(existing);setPage(0);return}
        if(lib.downloading>=0){announce("Карта уже загружается");return}
        AlertDialog.Builder(this).setTitle(lib.title(path)).setMessage("Скачать .map с download.mapsforge.org? Карты крупных стран занимают несколько гигабайт. Рекомендуется Wi-Fi.")
            .setPositiveButton("Скачать"){_,_->runCatching{lib.download(path);progress="Загрузка…";render()}.onFailure{announce("Загрузка недоступна. Откройте файл .map")}}
            .setNegativeButton("Отмена",null).show()
    }
}
