package org.trailbridge

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity:ComponentActivity(){
    private lateinit var lib:Library
    private lateinit var bridge:Bridge
    private lateinit var body:LinearLayout
    private lateinit var nav:LinearLayout
    private lateinit var scroll:ScrollView
    private lateinit var watch:TextView
    private val worker=Executors.newSingleThreadExecutor()
    private val ui=Handler(Looper.getMainLooper())
    private var page=0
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
    private fun button(title:String,primary:Boolean=false,action:()->Unit)=label(title,15,if(primary)dark else ink,true).apply{
        gravity=Gravity.CENTER; background=round(if(primary)green else tile,15)
        setPadding(dp(10),0,dp(10),0)
        setOnClickListener{action()}
    }
    private fun card(title:String,sub:String,active:Boolean=false,action:()->Unit):LinearLayout{
        val box=row().apply{background=round(if(active)line else tile);setPadding(dp(16),dp(13),dp(16),dp(13))}
        val copy=column()
        copy.put(label(title,17,if(active)green else ink,true))
        copy.put(label(sub,13,muted),gap=3)
        box.put(copy,weight=1f)
        box.put(label(if(active)"✓" else "›",24,if(active)green else muted),gap=8)
        box.setOnClickListener{action()}
        return box
    }
    private fun section(value:String){body.put(label(value,13,muted,true).apply{letterSpacing=0.07f},gap=20)}
    private fun announce(message:String){Toast.makeText(this,message,Toast.LENGTH_LONG).show()}
    private fun setPage(n:Int){page=n;render();scroll.scrollTo(0,0)}

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        lib=Library(this)
        val root=column().apply{setBackgroundColor(dark)}
        ViewCompat.setOnApplyWindowInsetsListener(root){v,ins->
            val p=ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(p.left,p.top,p.right,p.bottom);ins
        }
        val header=row().apply{setPadding(dp(17),0,dp(18),0)}
        header.put(ImageView(this).apply{setImageResource(R.drawable.trail);adjustViewBounds=true},36)
        header.put(label("TrailBridge",20,ink,true),gap=8,weight=1f)
        watch=label("GARMIN",12,green,true).apply{
            background=round(tile,20);setPadding(dp(13),0,dp(13),0)
            setOnClickListener{bridge.refresh();announce(bridge.state)}
        }
        header.put(watch,34)
        root.put(header,64)
        body=column().apply{setPadding(dp(20),dp(8),dp(20),dp(24))}
        scroll=ScrollView(this).apply{addView(body);isVerticalScrollBarEnabled=false}
        root.put(scroll,0,weight=1f)
        nav=row().apply{setPadding(dp(14),dp(8),dp(14),dp(10));setBackgroundColor(Color.rgb(17,37,34))}
        root.put(nav,72)
        setContentView(root)
        bridge=Bridge(this){
            root.keepScreenOn=bridge.busy
            watch.text=if(bridge.devices.isEmpty())"○  GARMIN" else "●  GARMIN"
            if(shown)render()
        }
        val prefs=lib.prefs
        progress=prefs.getString("lastDownload","").orEmpty().takeIf{it.startsWith("Ошибка")}.orEmpty()
        options=MapOptions(prefs.getInt("corridor",1000),prefs.getInt("detail",2),
            prefs.getStringSet("layers",null)?.map{it.toInt()}?.toSet() ?: MapOptions().layers,prefs.getBoolean("along",true))
        currentMap=lib.all(lib.maps).firstOrNull{it.name==prefs.getString("map",null)}
        val selected=lib.all(lib.routes).firstOrNull{it.name==prefs.getString("route",null)}
        val saved=prefs.getString("area",null)?.split(",")?.mapNotNull{it.toDoubleOrNull()}
        if(saved?.size==3)area=Region(saved[0],saved[1],saved[2])
        page=savedInstanceState?.getInt("page") ?: 0
        render()
        bridge.init()
        currentMap?.let{loadOverview(it)}
        if(selected!=null)loadTrack(selected,false)
        else if(savedInstanceState==null && lib.all(lib.maps).isNotEmpty())setPage(2)
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putInt("page",page);super.onSaveInstanceState(outState)}
    override fun onStart(){super.onStart();shown=true;render();poll.run()}
    override fun onStop(){shown=false;ui.removeCallbacks(poll);super.onStop()}
    override fun onDestroy(){browser?.dismiss();bridge.close();worker.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy()}
    private val poll=object:Runnable{
        override fun run(){
            if(!shown)return
            if(lib.downloading>=0){
                val old=progress
                progress=runCatching{lib.progress{if(currentMap==null && currentTrack==null && browser==null)setPage(2)}}.getOrElse{it.message?:"Ошибка чтения карты"}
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
            currentMap=matching;currentTrack=f;track=t;preview=null;matching?.let{loadOverview(it)}
            if(fit)area=BundleCodec.around(t)
            save();if(fit)setPage(0)
            if(fit && matching!=null && saved.all(matching).none{it.covers(f,t)}){
                AlertDialog.Builder(this).setTitle("Сохранить участок для часов?")
                    .setMessage("GPX уже на телефоне. Детали возьмём из скачанной карты «"+lib.label(matching)+"». Скачивать карту ещё раз не нужно.")
                    .setNegativeButton("Позже",null).setPositiveButton("Добавить"){_,_->
                        val r=BundleCodec.around(t)
                        saved.save(matching,SavedArea(r,lib.label(f),f.name))
                        pickCenter(matching,r)
                    }.show()
            }
        }
    }
    private fun importFile(uri:Uri,isMap:Boolean){
        job("Импортируем файл…",{lib.import(uri,isMap)}){if(isMap){setPage(2);pickCenter(it)} else loadTrack(it)}
    }
    private fun browse(isMap:Boolean){
        lib.prefs.edit().putBoolean("importMap",isMap).apply()
        importer.launch(arrayOf("*/*"))
    }

    private fun prepare(){
        if(task || bridge.busy)return
        bridge.clearTransferResult()
        val file=currentMap;val t=track;val settings=options
        if(file!=null){
            pickCenter(file,area,true)
            return
        }
        val f=currentTrack ?: return
        if(t==null)return
        val region=area
        preview=null;atlasSummary="";note="";save()
        prepared=listOf(Entry(f.name,"GPX · "+lib.label(f)))
        job("Готовим GPX…",{BundleCodec.prepare(region,emptyList(),t,settings)}){preview=it}
    }
    private fun render(){
        body.removeAllViews();nav.removeAllViews()
        listOf("Обзор","Маршруты","Карты").forEachIndexed{i,title->
            val item=label(title,14,if(i==page)green else muted,true).apply{
                gravity=Gravity.CENTER
                if(i==page)background=round(line,16)
                setOnClickListener{setPage(i)}
            }
            nav.put(item,48,weight=1f)
        }
        if(transferring){
            body.put(label(note,19,green,true),gap=24)
            body.put(label("Не закрывайте приложение до завершения.",15,muted),gap=12)
            return
        }
        syncPanel()
        if(page==0)home() else if(page==1)routes() else maps()
        if(note.isNotBlank() && (page!=0 || task))body.put(label(note,14,if(task)green else orange),gap=12)
        if(lib.downloading<0 && progress.isNotBlank()){
            body.put(label(progress,14,if(progress.startsWith("Ошибка"))orange else green),gap=10)
            if(progress.startsWith("Ошибка"))body.put(button("Повторить загрузку"){
                lib.prefs.getString("path",null)?.let{download(it)}
            },48,6)
        }
        if(lib.downloading>=0){
            body.put(label(progress.ifBlank{"Загрузка карты…"},14,green),gap=12)
            body.put(button("Отменить загрузку"){lib.cancel();progress="";render()},46,8)
        }
    }

    private fun home(){
        val p=preview
        val f=currentMap
        val route=currentTrack
        val title=route?.let{lib.label(it)} ?: f?.let{lib.label(it)} ?: "Мои карты"
        body.put(label(title,30,ink,true).apply{maxLines=2})
        val details=if(p!=null && atlasSummary.isNotEmpty())atlasSummary else if(p==null && f==null && route==null)"Выберите страну для офлайн-карты"
            else if(route==null) "Участок для часов  ·  радиус %.1f км".format(area.km)
            else listOfNotNull(f?.let{lib.label(it)} ?: "Только GPX",track?.let{"%.1f км".format(it.km)}).joinToString("  ·  ")
        body.put(label(details,15,muted),gap=3)
        if(!task && note.isNotBlank())body.put(label(note,14,orange),gap=8)
        val overview=baseMap.takeIf{baseFile==f}
        if(p!=null || route!=null || overview!=null){
            val map=Preview(this)
            if(p==null && f!=null && overview!=null){
                map.region=overview.first
                map.lines=overview.second+track?.segments.orEmpty().map{Road(5,it)}
                map.caption=if(route==null)"Обзор страны" else "Страна и GPX"
            }else{
                map.region=p?.region ?: area
                map.names=p?.names.orEmpty();map.ground=p?.ground.orEmpty();map.paper=p?.packets?.firstOrNull()?.startsWith("T4")==true
                map.lines=p?.lines?.sortedBy{it.kind==5} ?: track?.segments.orEmpty().map{Road(5,it)}
                map.caption=if(p==null)"Линия GPX" else if(p.region.km>20)"Обзор страны" else "Для часов  ·  %.1f км".format(p.region.km)
            }
            if(f!=null)map.setOnClickListener{pickCenter(f,if(p==null && route==null)null else area)}
            body.put(map,242,16)
        }
        if(f!=null){
            body.put(button("Смотреть карту и GPX",p==null){pickCenter(f,if(p==null && route==null)null else area)},52,12)
        }
        if(f==null && route==null){
            val maps=lib.all(lib.maps)
            if(maps.isEmpty())body.put(button("Скачать карту страны",true){catalogue()},54,16)
            else body.put(button("Открыть скачанные карты · "+maps.size,true){setPage(2)},54,16)
            body.put(button("Открыть GPX"){browse(false)},52,10)
            section("КАТАЛОГ")
            body.put(card("Каталог карт","Выберите страну или откройте файл .map"){setPage(2)},gap=8)
        } else {
            if(p==null && !task && route!=null)body.put(button("Подготовить для часов",f==null){prepare()},50,10)
            if(p==null || atlasSummary.isEmpty())body.put(button("Центр и радиус для часов"){coordinates()},46,9)
            if(f!=null && (p==null || atlasSummary.isEmpty())){
                body.put(button("Слои и детализация  ·  "+if(track!=null && options.along)"±${options.corridor} м" else "Вся область"){if(!task&&!bridge.busy)settings()},46,9)
            }else if(f==null)body.put(label("Без карты на часах будет только линия GPX. Выберите страну в разделе «Карты».",14,orange),gap=8)
            if(p!=null){
                body.put(label("Часы сверят части карты. Передадим только изменения. Список заменит предыдущий состав часов.",13,muted),gap=8)
                val kb=p.packets.sumOf{it.length}/1024.0
                val count=p.packets.size
                val partWord=when{count%100 in 11..14->"частей";count%10==1->"часть";count%10 in 2..4->"части";else->"частей"}
                body.put(label("%.1f КБ  ·  %d $partWord".format(kb,count)+
                    (if(p.omitted>0)"  ·  детали сокращены" else ""),13,muted),gap=12)
                val size=area.km*2
                body.put(label((if(atlasSummary.isBlank())"Рамка %.1f × %.1f км  ·  ".format(size,size) else "")+"Размер указан для полного набора",13,muted),gap=3)
                if(p.omitted>0)body.put(label("Детализация адаптирована к памяти часов. Пропущено объектов или фрагментов: ${p.omitted}.",13,muted),gap=4)
                if(!bridge.busy && bridge.pending==null)body.put(button(if(bridge.confirmed?.frames==p.packets)"Сверить с часами" else "Отправить на часы",true){
                    if(f!=null)send(p)
                    else AlertDialog.Builder(this).setTitle("Отправить только GPX?").setMessage("Троп и развилок не будет. Сначала можно скачать карту страны.")
                        .setNegativeButton("Карты"){_,_->setPage(2)}.setPositiveButton("Только GPX"){_,_->send(p)}.show()
                },54,10)
            }

            if(route!=null)body.put(button("Убрать GPX с предпросмотра"){
                if(!task&&!bridge.busy){currentTrack=null;track=null;preview=null;save();render()}
            },46,10)
        }
        if(!bridge.busy && bridge.result!=bridge.state)body.put(label(bridge.state,14,muted).apply{setOnClickListener{bridge.refresh()}},gap=14)
    }
    private fun settings(){
        val panel=column().apply{setPadding(dp(20),0,dp(20),dp(10))}
        fun choose(caption:String,values:List<String>,selected:Int):Spinner{
            panel.put(label(caption,14,muted),gap=10)
            return Spinner(this).apply{
                adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,values)
                setSelection(selected);panel.put(this,46)
            }
        }
        val along=if(track!=null)choose("Охват",listOf("Вдоль GPX","Вся область"),if(options.along)0 else 1) else null
        val widths=listOf(250,500,1000,2000)
        val width=if(track!=null)choose("От трека в каждую сторону",widths.map{"$it м"},widths.indexOf(options.corridor)) else null
        val detail=choose("Детализация",listOf("Экономичная","Стандартная","Максимальная"),options.detail)
        val labels=mapOf(4 to "Тропы",6 to "Лесные дороги",2 to "Основные дороги",3 to "Улицы",1 to "Реки и вода",7 to "Здания",8 to "Источники воды",9 to "Туристические объекты")
        val selected=options.layers.toMutableSet()
        for((id,title) in labels)panel.put(CheckBox(this).apply{
            text=title;isChecked=id in selected
            setOnCheckedChangeListener{_,yes->if(yes)selected.add(id) else selected.remove(id)}
        },44)
        AlertDialog.Builder(this).setTitle("Карта на часах").setView(ScrollView(this).apply{addView(panel)})
            .setNegativeButton("Отмена",null).setPositiveButton("Подготовить"){_,_->
                if(selected.isEmpty()){announce("Выберите хотя бы один слой");return@setPositiveButton}
                options=MapOptions(width?.let{widths[it.selectedItemPosition]} ?: options.corridor,detail.selectedItemPosition,selected,along?.let{it.selectedItemPosition==0} ?: options.along)
                lib.prefs.edit().putInt("corridor",options.corridor).putInt("detail",options.detail)
                    .putStringSet("layers",selected.map{it.toString()}.toSet()).putBoolean("along",options.along).apply()
                if(options.along) track?.let{area=BundleCodec.around(it)}
                prepare()
            }.show()
    }
    private var browser:android.app.Dialog?=null
    private val saved by lazy{SavedAreas(lib)}
    private var atlasSummary=""
    private var baseFile:File?=null
    private var baseMap:Pair<Region,List<Road>>?=null
    private fun loadOverview(file:File){
        if(baseFile==file)return
        baseFile=file;baseMap=null
        worker.execute{
            val outline=runCatching{Atlas.outline(file)}.getOrNull()
            ui.post{if(!isDestroyed && baseFile==file){baseMap=outline;if(page==0)render()}}
        }
    }
    private fun editArea(file:File,item:SavedArea,routes:List<MapRoute>,done:()->Unit){
        val panel=column().apply{setPadding(dp(18),0,dp(18),dp(10))}
        val field=EditText(this).apply{hint="Название участка";setText(item.name);isSingleLine=true}
        panel.put(field)
        panel.put(label("Привязать к маршруту",14,muted),gap=8)
        val route=Spinner(this).apply{
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("Без привязки")+routes.map{lib.label(it.file)})
            setSelection(routes.indexOfFirst{it.file.name==item.route}+1)
        }
        panel.put(route,48)
        AlertDialog.Builder(this).setTitle("Название участка").setView(panel).setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить"){_,_->
                saved.save(file,item.copy(name=field.text.toString().trim().take(48),route=routes.getOrNull(route.selectedItemPosition-1)?.file?.name))
                done()
            }.show()
    }

    private fun selectAtlas(file:File,routes:List<MapRoute>,center:Region,dialog:android.app.Dialog,chosenArea:Region?=null){
        val areas=saved.all(file)
        val names=listOf("Текущая рамка · %.1f км".format(center.km))+
            areas.map{"▣  "+it.title()+" · %.1f км".format(it.region.km)+" · "+status(it.syncKey())}+
            routes.map{"GPX  "+lib.label(it.file)+" · "+status(it.file.name)}
        val old=bridge.confirmed?.takeIf{it.has(file.name)}
        val active=routes.find{it.file==currentTrack}
        val covered=active?.let{r->areas.firstOrNull{it.covers(r.file,r.track)}}
        val selected=BooleanArray(names.size){i->when{
            i==0->active==null && areas.isEmpty() && old==null
            i<=areas.size->areas[i-1].region==chosenArea || areas[i-1]==covered || old?.has(areas[i-1].syncKey())==true || (active==null && areas[i-1].region==center)
            else->routes[i-areas.size-1].let{it==active || old?.has(it.file.name)==true}
        }}
        AlertDialog.Builder(this).setTitle("На часы · "+lib.label(file))
            .setMultiChoiceItems(names.toTypedArray(),selected){_,i,b->selected[i]=b}
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Подготовить"){_,_->
                val items=(listOf(SavedArea(center,"Выбранная область"))+areas).filterIndexed{i,_->selected[i]}.distinctBy{it.region}
                val chosen=routes.filterIndexed{i,_->selected[areas.size+1+i]}
                val tracks=chosen.map{it.track.copy(name=lib.label(it.file))}
                val settings=options
                if(items.size>12 || tracks.size>12){announce("Оставьте до 12 участков и 12 GPX");return@setPositiveButton}
                dialog.dismiss()
                job("Собираем обзор страны, участки и GPX…",{
                    WatchAtlas.build(file,lib.label(file),items,tracks,settings,routes.associate{it.file.name to it.track})
                }){pack->
                    if(selected[0] && areas.none{it.region==center})saved.save(file,items.first())
                    prepared=listOf(Entry(file.name,"Карта · "+lib.label(file)))+
                        items.map{Entry(it.syncKey(),"Участок · "+it.title())}+
                        chosen.map{Entry(it.file.name,"GPX · "+lib.label(it.file))}
                    bridge.clearTransferResult()
                    currentMap=file;currentTrack=null;track=null;preview=pack
                    area=if(pack.region.km<=20)pack.region else pack.region.copy(km=3.0)
                    atlasSummary="Обзор страны  ·  участков ${items.size}  ·  GPX ${tracks.size}"
                    save();setPage(0)
                }
            }.show()
    }
    private fun pickCenter(file:File,initial:Region?=null,choose:Boolean=false){
        job("Открываем карту…",{
            val bounds=Atlas.bounds(file)
            lib.all(lib.routes).mapNotNull{f->
                runCatching{lib.readTrack(f)}.getOrNull()?.takeIf{it.onMap(bounds)}?.let{MapRoute(f,it)}
            }
        }){routes->
            loadOverview(file)
            if(file!=currentMap){
                currentMap=file;preview=null;atlasSummary="";currentTrack=null;track=null
                val b=Atlas.bounds(file)
                area=Region((b[0]+b[2])/2,(b[1]+b[3])/2,3.0);save()
            }
            val map=runCatching{OfflineMap(this,file,routes)}.getOrElse{
                announce(it.message?:"Не удалось открыть карту");return@job
            }
            val dialog=android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar)
            browser=dialog
            dialog.setOnDismissListener{map.close();if(browser===dialog)browser=null}
            val panel=column().apply{setBackgroundColor(dark)}
            ViewCompat.setOnApplyWindowInsetsListener(panel){v,ins->
                val p=ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(p.left+dp(12),p.top+dp(6),p.right+dp(12),p.bottom+dp(10));ins
            }
            val title=row()
            title.put(button("‹ Назад"){dialog.dismiss()},46)
            title.put(label(lib.label(file),21,ink,true).apply{maxLines=1},gap=12,weight=1f)
            val walk=button("Пешком"){}
            title.put(walk,46,4)
            title.put(button("Вся карта"){map.fit()},46,4)
            panel.put(title)
            panel.put(map,0,8,1f)
            panel.put(label("© OpenStreetMap contributors  ·  ODbL  ·  Mapsforge",11,muted),gap=3)
            val tools=row()
            tools.put(button("−"){map.zoom(-1)},48,weight=1f)
            tools.put(button("К области"){map.fit(map.selection().box())},48,6,2.4f)
            tools.put(button("+"){map.zoom(1)},48,6,1f)
            panel.put(tools,gap=6)
            val caption=label("",15,green,true).apply{gravity=Gravity.CENTER}
            fun radius(km:Double){
                map.radius=km
                caption.text="Радиус %.1f км".format(map.radius)
            }
            radius(initial?.km ?: 3.0)
            val size=row()
            size.put(button("−"){radius(map.radius/1.5);map.fit(map.selection().box())},46,weight=1f)
            size.put(caption,46,6,2.4f)
            size.put(button("+"){radius(map.radius*1.5);map.fit(map.selection().box())},46,6,1f)
            panel.put(size,gap=6)
            val hint=label("Двигайте карту под точкой. Квадрат — границы участка для часов. GPX показаны красным.",13,muted)
            panel.put(hint,gap=5)
            walk.setOnClickListener {
                val point=map.selection()
                val start=map.startPoint
                if(start==null){
                    AlertDialog.Builder(this).setTitle("Проложить пеший маршрут")
                        .setMessage("Центр карты станет стартом. Затем сдвиньте карту до финиша. Путь строится по данным .map, в которых могут отсутствовать ограничения прохода.")
                        .setNegativeButton("Отмена",null).setPositiveButton("Здесь старт"){_,_->
                            map.startPoint=point;walk.text="Финиш"
                            hint.text="Сдвиньте карту до цели и нажмите «Финиш». Красная линия пока показывает прямую."
                        }.show()
                }else{
                    AlertDialog.Builder(this).setTitle("Финиш в центре карты?")
                        .setMessage("Старт и финиш привяжутся к ближайшим вершинам дорог в пределах 150 м. Проверьте путь перед выходом.")
                        .setNegativeButton("Двигать",null).setNeutralButton("Сброс"){_,_->
                            map.startPoint=null;walk.text="Пешком";hint.text="Квадрат — границы участка для часов."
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
            val openRoute=button("Открыть GPX для отправки"){}
            openRoute.visibility=View.GONE
            val list=row()
            var chosenArea:Region?=null
            fun refreshList(){
                list.removeAllViews()
                val areas=saved.all(file)
                map.showAreas(areas)
                list.put(button("GPX · "+routes.size){
                    if(routes.isEmpty()){announce("В границах карты нет сохранённых GPX");return@button}
                    AlertDialog.Builder(this).setTitle("Маршруты · "+lib.label(file))
                        .setItems(routes.map{lib.label(it.file)+"  ·  %.1f км".format(it.track.km)}.toTypedArray()){_,i->
                            val route=routes[i]
                            val region=BundleCodec.around(route.track)
                            radius(region.km);map.fit(region.box())
                            hint.text=lib.label(route.file)+"  ·  %.1f км".format(route.track.km)
                            openRoute.visibility=View.VISIBLE
                            openRoute.setOnClickListener {
                                dialog.dismiss();currentMap=file;loadTrack(route.file)
                            }
                        }.show()
                },46,weight=1f)
                list.put(button("Участки · "+areas.size){
                    if(areas.isEmpty()){announce("Сдвиньте карту и нажмите «Сохранить»");return@button}
                    AlertDialog.Builder(this).setTitle("Участки · "+lib.label(file))
                        .setItems(areas.map{it.title()+" · %.1f км".format(it.region.km)+(if(it.route!=null)" · GPX" else "")+" · сохранён · "+status(it.syncKey())}.toTypedArray()){_,i->
                            val item=areas[i]
                            val linked=routes.find{it.file.name==item.route}
                            val menu=mutableListOf("Открыть на карте","Изменить название или GPX","Удалить участок с телефона")
                            if(bridge.confirmed?.has(item.syncKey())==true)menu.add("Удалить с часов")
                            if(linked!=null)menu.add("Открыть GPX · "+lib.label(linked.file))
                            AlertDialog.Builder(this).setTitle(item.title()).setItems(menu.toTypedArray()){_,action->
                                when(action){
                                    0->{
                                        openRoute.visibility=View.GONE
                                        hint.text=item.title()+" · квадрат — границы участка"
                                        chosenArea=item.region;radius(item.region.km);map.fit(item.region.box())
                                    }
                                    1->editArea(file,item,routes){refreshList();render()}
                                    2->AlertDialog.Builder(this).setTitle("Удалить участок с телефона?")
                                        .setMessage("Сотрётся сохранённая рамка. Карта страны, GPX и данные на часах останутся.")
                                        .setNegativeButton("Отмена",null).setPositiveButton("Удалить"){_,_->
                                            saved.remove(file,item.region);refreshList();render()
                                        }.show()
                                    else->if(menu[action]=="Удалить с часов"){dialog.dismiss();removeWatch(item.syncKey())}else linked?.let{radius(BundleCodec.around(it.track).km);map.fit(BundleCodec.around(it.track).box());hint.text=lib.label(it.file)}
                                }
                            }.show()
                        }.show()
                },46,5,1.35f)
                list.put(button("Сохранить"){
                    val selection=map.selection()
                    editArea(file,SavedArea(selection,""),routes){chosenArea=selection;refreshList();render()}
                },46,5,1.35f)
            }
            refreshList();panel.put(list,gap=8)
            panel.put(openRoute,46,5)
            panel.put(button("На часы · страна, участки и GPX",true){
                selectAtlas(file,routes,map.selection(),dialog,chosenArea)
            },50,8)
            dialog.setContentView(panel);dialog.show()
            if(choose)selectAtlas(file,routes,area,dialog)
            map.post{if(dialog.isShowing){if(initial==null)map.fit() else map.fit(initial.box())}}
        }
    }
    private var prepared=emptyList<Entry>()
    private fun status(key:String)=when{
        bridge.pending?.has(key)==true->"ожидает подтверждения"
        bridge.confirmed?.has(key)==true->"на часах по последней синхронизации"
        bridge.confirmed==null->"часы не проверены"
        else->"только на телефоне"
    }
    private fun send(p:ParcelMap)=submit(SyncSet(prepared,p.packets))
    private fun submit(set:SyncSet,locked:Boolean=false){
        if(task||bridge.busy)return
        bridge.refresh()
        val devices=bridge.devices.filter{!locked || it.deviceIdentifier.toLong()==bridge.lastDevice}
        if(devices.isEmpty()){announce("Подключите часы через Garmin Connect");return}
        AlertDialog.Builder(this).setTitle("Синхронизация с часами")
            .setItems(devices.map{it.friendlyName}.toTypedArray()){_,i->
                val same=devices[i].deviceIdentifier.toLong()==bridge.lastDevice
                val removed=bridge.confirmed?.items.orEmpty().filterNot{set.has(it.key)}
                val warning=when{
                    !same || bridge.confirmed==null->"Текущий состав неизвестен. Набор на часах будет заменён."
                    removed.isEmpty()->"Неизменившиеся части карты будут взяты с часов."
                    else->"С часов будут удалены "+removed.joinToString{it.title}
                }
                val replace=if(bridge.pending!=null && bridge.pending!=set)" Новая передача заменит незавершённую очередь." else ""
                AlertDialog.Builder(this).setTitle(devices[i].friendlyName)
                    .setMessage(warning+replace+"\n\nОставьте TrailBridge открытым на телефоне и часах до подтверждения. Файлы телефона сохранятся.")
                    .setPositiveButton("Начать"){_,_->bridge.send(devices[i],set);render();scroll.scrollTo(0,0)}
                    .setNegativeButton("Отмена",null).show()
            }.setNegativeButton("Отмена",null).show()
    }
    private fun removeWatch(key:String){
        val old=bridge.confirmed ?: return
        if(old.has(key))submit(old.without(key),true)
    }
    private fun syncPanel(){
        if(bridge.busy){
            body.put(label(bridge.state,16,green,true),gap=8)
            body.put(label("Оставьте TrailBridge открытым на телефоне и часах",13,muted),gap=4)
            body.put(button("Прервать"){bridge.cancel()},46,6)
            return
        }
        if(bridge.result.isNotBlank())body.put(label(bridge.result,14,if(bridge.pending!=null)orange else green),gap=8)
        bridge.pending?.let{q->
            body.put(button("Возобновить синхронизацию",true){submit(q,true)},48,6)
            body.put(button("Снять с очереди"){bridge.discard()},44,5)
        }
        val set=bridge.confirmed ?: return
        if(set.items.isEmpty())return
        body.put(button("На часах · последний состав · "+set.items.size){
            AlertDialog.Builder(this).setTitle("Выберите, что удалить с часов")
                .setItems(set.items.map{it.title}.toTypedArray()){_,i->removeWatch(set.items[i].key)}
                .setNegativeButton("Назад",null).show()
        },46,6)
    }
    private fun manage(file:File,isMap:Boolean){
        val menu=mutableListOf("Удалить с телефона")
        if(bridge.confirmed?.has(file.name)==true)menu.add("Удалить с часов")
        AlertDialog.Builder(this).setTitle(lib.label(file)).setItems(menu.toTypedArray()){_,i->
            if(i==1){removeWatch(file.name);return@setItems}
            if(bridge.busy || task || bridge.pending!=null){announce("Сначала завершите операцию или снимите передачу с очереди");return@setItems}
            AlertDialog.Builder(this).setTitle("Удалить с телефона?")
                .setMessage((if(isMap)"Удалятся карта, её участки и кеш. GPX останутся." else "Удалится GPX из библиотеки. Участки останутся.")+" На часах ничего не изменится.")
                .setPositiveButton("Удалить"){_,_->
                    if(!file.delete()){announce("Не удалось удалить файл");return@setPositiveButton}
                    if(isMap){
                        saved.clear(file);OfflineMap.clearCache(this,file)
                        if(currentMap==file){currentMap=null;baseFile=null;baseMap=null}
                    }else{
                        saved.detach(file)
                        if(currentTrack==file){currentTrack=null;track=null}
                    }
                    lib.prefs.edit().remove("label/"+file.name).remove("source/"+file.name).apply()
                    preview=null;atlasSummary="";save();render()
                }.setNegativeButton("Отмена",null).show()
        }.show()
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
        body.put(label("Маршруты",30,ink,true))
        body.put(label("Сохранённые GPX доступны без интернета",14,muted),gap=5)
        body.put(button("＋  Импортировать GPX",true){browse(false)},54,18)
        val files=lib.all(lib.routes)
        section("БИБЛИОТЕКА   ·   ${files.size}")
        if(files.isEmpty())body.put(label("Выберите GPX на телефоне. Имя и длину маршрута определим по файлу.",15,muted),gap=12)
        for(file in files){
            val item=card(lib.label(file),"GPX сохранён · "+status(file.name)+" · удерживайте для переименования",currentTrack==file){loadTrack(file)}
            item.setOnLongClickListener{
                val field=EditText(this).apply{setText(lib.label(file));selectAll()}
                AlertDialog.Builder(this).setTitle("Название маршрута").setView(field)
                    .setPositiveButton("Сохранить"){_,_->if(field.text.isNotBlank()){lib.rename(file,field.text.toString());render()}}
                    .setNegativeButton("Отмена",null).show();true
            }
            body.put(item,gap=10)
            body.put(button("Управление GPX"){manage(file,false)},44,4)
        }
    }
    private fun maps(){
        body.put(label("Карты",30,ink,true))
        body.put(label("Откройте скачанную карту, чтобы увидеть маршруты и сохранённые участки.",15,muted),gap=5)
        body.put(button("Выбрать страну",true){catalogue()},54,16)
        body.put(button("Открыть файл .map"){browse(true)},50,10)
        body.put(button("Перенос библиотеки"){libraryDialog()},50,10)
        val files=lib.all(lib.maps)
        section("НА ТЕЛЕФОНЕ   ·   ${files.size}")
        for(f in files){
            body.put(card(lib.label(f),"%.1f МБ  ·  Участки: %d  ·  Скачана".format(f.length()/1048576.0,saved.all(f).size)+" · "+status(f.name),f==currentMap){pickCenter(f)},gap=10)
            body.put(button("Управление картой"){manage(f,true)},44,4)
        }

        body.put(label("Mapsforge v5  ·  © OpenStreetMap contributors\nopenstreetmap.org/copyright  ·  ODbL 1.0",12,muted),gap=24)
        body.put(button("Об источниках и лицензиях"){
            val credits=assets.open("credits.txt").bufferedReader().use{it.readText()}
            AlertDialog.Builder(this).setTitle("Источники и лицензии").setMessage(credits)
                .setPositiveButton("Закрыть",null).show()
        },46,14)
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
        if(existing!=null){announce("Карта уже скачана");pickCenter(existing);return}
        if(lib.downloading>=0){announce("Карта уже загружается");return}
        AlertDialog.Builder(this).setTitle(lib.title(path)).setMessage("Скачать .map с download.mapsforge.org? Карты крупных стран занимают несколько гигабайт. Рекомендуется Wi-Fi.")
            .setPositiveButton("Скачать"){_,_->runCatching{lib.download(path);progress="Загрузка…";render()}.onFailure{announce("Загрузка недоступна. Откройте файл .map")}}
            .setNegativeButton("Отмена",null).show()
    }
}
