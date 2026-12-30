package org.trailbridge

import java.io.File
import kotlin.math.*

/** Собирает набор для часов из библиотеки телефона. Работает и без открытого экрана. */
internal class Composer(private val lib:Library,private val saved:SavedAreas){
    class Pack(val set:SyncSet,val map:ParcelMap)

    fun options():MapOptions {
        // До 0.12 здания не попадали на часы и были выключены. Включаем один раз, дальше решает пользователь.
        val layers=lib.prefs.getStringSet("layers",null)
        if(!lib.prefs.getBoolean("houses",false))lib.prefs.edit().putBoolean("houses",true)
            .apply{if(layers!=null)putStringSet("layers",layers+"7")}.apply()
        return MapOptions(lib.prefs.getInt("corridor",1000),lib.prefs.getInt("detail",1),
            lib.prefs.getStringSet("layers",null)?.map{it.toInt()}?.toSet() ?: MapOptions().layers,lib.prefs.getBoolean("along",true))
    }

    fun routesOn(file:File):List<MapRoute>{
        val bounds=Atlas.bounds(file)
        return lib.all(lib.routes).mapNotNull{f->
            runCatching{lib.readTrack(f)}.getOrNull()?.takeIf{it.onMap(bounds)}?.let{MapRoute(f,it)}
        }
    }
    /** Отмеченное для страны. До первого выбора берём состав часов, иначе сохранённые участки. */
    fun picks(file:File,confirmed:SyncSet?):Set<String> = lib.prefs.getStringSet("chosen/"+file.name,null)
        ?: confirmed?.takeIf{it.has(file.name)}?.items?.map{it.key}?.filter{it!=file.name}?.toSet()
        ?: saved.all(file).take(12).map{it.syncKey()}.toSet()
    fun choose(file:File,keys:Set<String>)=lib.prefs.edit().putStringSet("chosen/"+file.name,keys).apply()

    fun build(file:File,keys:Set<String>,routes:List<MapRoute>,setup:MapOptions):Pack{
        val items=saved.all(file).filter{it.syncKey() in keys}
        val chosen=routes.filter{it.file.name in keys}
        require(items.size<=12 && chosen.size<=12){"Оставьте до 12 участков и 12 маршрутов"}
        val map=WatchAtlas.build(file,lib.label(file),items,chosen.map{it.track.copy(name=lib.label(it.file))},setup,
            routes.associate{it.file.name to it.track})
        return Pack(SyncSet(listOf(Entry(file.name,"Карта · "+lib.label(file)))+
            items.map{Entry(it.syncKey(),"Участок · "+it.title())}+
            chosen.map{Entry(it.file.name,"GPX · "+lib.label(it.file))},map.packets),map)
    }
    /** Крупнейший населённый пункт внутри квадрата, иначе ближайший рядом. */
    fun place(file:File,r:Region)=runCatching{
        (MapNames.read(file,r,true).firstOrNull() ?: MapNames.read(file,r.copy(km=r.km*3),true)
            .minByOrNull{hypot(it.lat-r.lat,(it.lon-r.lon)*cos(Math.toRadians(r.lat)))})?.text
    }.getOrNull().orEmpty()

    private fun autoKeys(file:File)=lib.prefs.getString("auto/"+file.name,"").orEmpty().split('|').filter{it.isNotEmpty()}

    /** Участок для точки, где часы остались без подробностей. null, если добавлять нечего. */
    fun fill(confirmed:SyncSet?,lat:Double,lon:Double):Pack?{
        val file=lib.all(lib.maps).firstOrNull{confirmed?.has(it.name)==true} ?: return null
        val b=Atlas.bounds(file)
        val step=choice(saved.all(file),picks(file,confirmed),autoKeys(file),confirmed!!,lat,lon,
            lat in minOf(b[0],b[2])..maxOf(b[0],b[2]) && lon in minOf(b[1],b[3])..maxOf(b[1],b[3])) ?: return null
        if(step.fresh)saved.save(file,step.area.copy(name=place(file,step.area.region)))
        for(old in step.dropped)saved.all(file).firstOrNull{it.syncKey()==old}?.let{saved.remove(file,it.region)}
        choose(file,step.keys)
        lib.prefs.edit().putString("auto/"+file.name,step.auto.joinToString("|")).apply()
        return build(file,step.keys,routesOn(file),options())
    }

    class Choice(val area:SavedArea,val fresh:Boolean,val keys:Set<String>,val auto:List<String>,val dropped:List<String>)
    companion object{
        const val AUTO_LIMIT=4
        private fun SavedArea.holds(lat:Double,lon:Double)=abs(lat-region.lat)*111.195<=region.km &&
            abs(lon-region.lon)*111.195*cos(Math.toRadians(region.lat))<=region.km
        /** Готовый участок берём как есть. Новых держим не больше четырёх, лишним становится самый старый из них. */
        fun choice(areas:List<SavedArea>,keys:Set<String>,auto:List<String>,confirmed:SyncSet,lat:Double,lon:Double,onMap:Boolean):Choice?{
            if(!onMap || areas.any{it.holds(lat,lon) && confirmed.has(it.syncKey())})return null
            val ready=areas.filter{it.holds(lat,lon)}.minByOrNull{it.region.km}
            val area=ready ?: SavedArea(Region((lat*1e5).roundToInt()/1e5,(lon*1e5).roundToInt()/1e5,2.0),"")
            val key=area.syncKey()
            var mine=auto.filter{k->areas.any{it.syncKey()==k}}
            if(ready==null)mine=mine+key
            val chosen=(keys+key).toMutableSet()
            val dropped=mutableListOf<String>()
            val areaKeys=areas.map{it.syncKey()}.toSet()+key
            while(mine.size>AUTO_LIMIT || chosen.count{it in areaKeys}>12){
                val old=mine.firstOrNull{it!=key} ?: return null
                mine=mine-old;chosen-=old;dropped+=old
            }
            return Choice(area,ready==null,chosen,mine,dropped)
        }
    }
}
