package org.trailbridge

import java.io.File
import org.json.JSONArray

data class SavedArea(val region:Region,val name:String,val route:String?=null){
    fun title()=name.ifBlank{"%.4f, %.4f".format(region.lat,region.lon)}
}

class SavedAreas(private val lib:Library){
    private fun key(file:File)="areas6/"+file.name
    fun all(file:File):List<SavedArea>{
        val raw=lib.prefs.getString(key(file),null)
        if(raw==null){
            val legacy=lib.prefs.getStringSet("areas/"+file.name,emptySet()).orEmpty().mapNotNull{value->
                val v=value.split(",").mapNotNull{it.toDoubleOrNull()}
                if(v.size==3)SavedArea(Region(v[0],v[1],v[2]),"") else null
            }
            write(file,legacy)
            return legacy
        }
        val a=JSONArray(raw)
        return List(a.length()){i->
            val row=a.getJSONArray(i)
            SavedArea(Region(row.getDouble(0),row.getDouble(1),row.getDouble(2)),row.getString(3),row.optString(4).ifBlank{null})
        }
    }
    fun save(file:File,area:SavedArea){
        val items=all(file).toMutableList()
        val index=items.indexOfFirst{it.region==area.region}
        if(index<0)items.add(area) else items[index]=area
        write(file,items)
    }
    fun remove(file:File,region:Region)=write(file,all(file).filterNot{it.region==region})
    fun clear(file:File)=write(file,emptyList())
    fun detach(route:File){
        for(file in lib.all(lib.maps))write(file,all(file).map{if(it.route==route.name)it.copy(route=null) else it})
    }
    private fun write(file:File,items:List<SavedArea>){
        lib.prefs.edit().putString(key(file),encode(items)).apply()
    }
    private fun encode(items:List<SavedArea>):String{
        val a=JSONArray()
        for((r,name,route) in items)a.put(JSONArray().put(r.lat).put(r.lon).put(r.km).put(name).put(route.orEmpty()))
        return a.toString()
    }

    fun snapshot():List<ArchiveItem> = lib.all(lib.routes).map{ArchiveItem(it,lib.label(it))} +
        lib.all(lib.maps).map{ArchiveItem(it,lib.label(it),all(it),lib.prefs.getString("source/"+it.name,null).orEmpty())}

    fun restore(items:List<ArchiveItem>){
        val edit=lib.prefs.edit()
        for((file,label,areas,source) in items){
            edit.putString("label/"+file.name,label)
            if(file.extension.equals("map",true)){
                edit.putString(key(file),encode(areas))
                if(source in lib.catalog)edit.putString("source/"+file.name,source)
            }
        }
        check(edit.commit()){"Не удалось сохранить описания карт"}
    }
}
