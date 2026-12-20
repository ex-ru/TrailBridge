package org.trailbridge

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.Locale
import java.util.UUID

class Library(private val ctx:Context){
    val prefs=ctx.getSharedPreferences("library",Context.MODE_PRIVATE)
    val maps=File(ctx.getExternalFilesDir(null) ?: ctx.filesDir,"atlas").apply{mkdirs()}
    val routes=File(ctx.filesDir,"routes").apply{mkdirs()}
    val catalog=ctx.assets.open("maps.txt").bufferedReader().use{it.readLines()}
    private val dm=ctx.getSystemService(DownloadManager::class.java)
    private val names=Locale.getISOCountries().associate { country->
        val l=Locale.Builder().setRegion(country).build()
        l.getDisplayCountry(Locale.ENGLISH).lowercase().replace(' ','-') to l.getDisplayCountry(Locale.forLanguageTag("ru"))
    } + mapOf("great-britain" to "Великобритания", "turkey" to "Турция", "cyprus" to "Кипр")
    fun title(path:String):String{
        val slug=path.substringAfterLast('/').substringBeforeLast('.')
        return names[slug] ?: slug.replace('-',' ').replaceFirstChar{it.uppercase()}
    }
    fun all(dir:File)=dir.listFiles().orEmpty().filter{
        it.isFile && it.extension.equals(if(dir==maps)"map" else "gpx",true)
    }.sortedBy{it.name.lowercase()}
    fun label(file:File)=prefs.getString("label/"+file.name,null) ?: title(file.name)
    fun rename(file:File,name:String){
        prefs.edit().putString("label/"+file.name,name.trim().take(80)).apply()
    }
    fun storeTrack(t:Track):File{
        val file=File(routes,UUID.randomUUID().toString()+".gpx")
        val tmp=File.createTempFile("route",".part",routes)
        try{
            tmp.bufferedWriter().use{out->
                out.write("<gpx version=\"1.1\" creator=\"TrailBridge\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>"+android.text.TextUtils.htmlEncode(t.name)+"</name>")
                for(segment in t.segments){
                    out.write("<trkseg>")
                    for(i in segment.indices step 2)out.write("<trkpt lat=\"${segment[i]}\" lon=\"${segment[i+1]}\"/>")
                    out.write("</trkseg>")
                }
                out.write("</trk></gpx>")
            }
            readTrack(tmp)
            check(tmp.renameTo(file)){"Не удалось сохранить маршрут"}
            rename(file,t.name);return file
        }finally{if(tmp.isFile)tmp.delete()}
    }
    fun readTrack(f:File)=f.inputStream().use{Gpx.read(it,f.name)}
    fun import(uri:Uri,isMap:Boolean):File{
        val name=ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
            if(it.moveToFirst())it.getString(0) else null
        } ?: if(isMap)"Область.map" else "Маршрут.gpx"
        val dir=if(isMap)maps else routes
        val tmp=File.createTempFile("inbox",".part",dir)
        try{
            requireNotNull(ctx.contentResolver.openInputStream(uri)).use{source->
                tmp.outputStream().buffered().use{out->
                    val buf=ByteArray(65536)
                    var size=0L
                    while(true){
                        val read=source.read(buf)
                        if(read<0)break
                        size+=read
                        require(isMap || size<=8*1024*1024){"GPX больше 8 МБ"}
                        out.write(buf,0,read)
                    }
                }
            }
            val label=if(isMap){Atlas.bounds(tmp);title(name)}else tmp.inputStream().use{Gpx.read(it,name)}.name
            val file=File(dir,UUID.randomUUID().toString()+if(isMap)".map" else ".gpx")
            check(tmp.renameTo(file)){"Не удалось сохранить файл"}
            rename(file,label)
            return file
        } finally {tmp.delete()}
    }

    val downloading get()=prefs.getLong("download",-1L)
    fun download(path:String){
        require(path in catalog && downloading<0)
        val file=File(maps,UUID.randomUUID().toString()+".part")
        val request=DownloadManager.Request(Uri.parse("https://download.mapsforge.org/maps/v5/"+path))
            .setTitle("TrailBridge · "+title(path))
            .setDestinationUri(Uri.fromFile(file))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        val id=dm.enqueue(request)
        prefs.edit().putString("path",path).putString("tmp",file.name).putLong("download",id).apply()
    }
    fun cancel(){
        if(downloading>=0)dm.remove(downloading)
        prefs.edit().remove("download").apply()
    }
    fun progress(ready:(File)->Unit):String{
        val path=prefs.getString("path","")!!
        val id=downloading
        val f=File(maps,prefs.getString("tmp","")!!)
        require(f.name.matches(Regex("[a-f0-9-]{36}[.]part")) && f.parentFile==maps)
        dm.query(DownloadManager.Query().setFilterById(id)).use{q->
            if(!q.moveToFirst()){cancel();return "Загрузка отменена"}
            fun get(key:String)=q.getLong(q.getColumnIndexOrThrow(key))
            val now=get(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val total=get(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            when(get(DownloadManager.COLUMN_STATUS).toInt()){
                DownloadManager.STATUS_PAUSED->return title(path)+" · ожидание сети или повтора загрузки"
                DownloadManager.STATUS_PENDING->return title(path)+" · в очереди"
                DownloadManager.STATUS_FAILED->{
                    val reason=get(DownloadManager.COLUMN_REASON)
                    cancel();return "Ошибка загрузки $reason. Повторите или откройте .map"
                }
                DownloadManager.STATUS_SUCCESSFUL->{
                    prefs.edit().remove("download").apply()
                    try {
                        Atlas.bounds(f)
                        val target=File(maps,f.nameWithoutExtension+".map")
                        check(f.renameTo(target)){"Не удалось сохранить карту"}
                        prefs.edit().putString("source/"+target.name,path).apply()
                        rename(target,title(path))
                        ready(target)
                        return title(path)+" · карта сохранена"
                    } finally {if(f.isFile)f.delete()}
                }
                else->return title(path)+" · "+(if(total>0)"${now*100/total}%" else "${now/1048576} МБ")
            }
        }
    }
}
