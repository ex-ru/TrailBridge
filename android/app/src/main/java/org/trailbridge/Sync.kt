package org.trailbridge

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun SavedArea.syncKey()="a/${region.lat}/${region.lon}/${region.km}"
internal data class Entry(val key:String,val title:String)
internal data class SyncSet(val items:List<Entry>,val frames:List<String>){
    val id get()=if(frames.first()=="CLEAR07")"CLEAR07" else frames.first().substring(2,9)
    fun has(key:String)=items.any{it.key==key}
    fun without(key:String):SyncSet{
        require(has(key))
        if(key.endsWith(".map") || !frames.first().startsWith("T4"))return SyncSet(emptyList(),listOf("CLEAR07"))
        val areas=items.filter{it.key.startsWith("a/")}
        val routes=items.filter{it.key.endsWith(".gpx")}
        var a=-1;var g=-1
        val removedCenter=frames.filter{it[36]=='A'}.getOrNull(areas.indexOfFirst{it.key==key})?.substring(15,31)
        val bodies=frames.filter{p->when(p[36]){
            'A'->areas[++a].key!=key
            'D','E','M','B'->areas[a].key!=key
            'R'->routes[++g].key!=key
            'G'->routes[g].key!=key
            'F','N'->p.substring(15,31)!=removedCenter
            else->true
        }}.map{it.drop(15)}
        var sum=0
        for(b in bodies)for(c in b)sum=(sum*31+c.code)%1000003
        return SyncSet(items.filterNot{it.key==key},bodies.mapIndexed{i,b->
            "T4"+sum.toString().padStart(7,'0')+digits(i)+digits(bodies.size)+b
        })
    }
}

// Отдельно храним последний подтверждённый набор и неизменяемую очередь повтора.
internal class Journal(private val dir:File){
    private fun path(device:Long,pending:Boolean)=File(dir,"atlas7-$device-"+if(pending)"pending" else "saved")
    fun read(device:Long,pending:Boolean=false):SyncSet?=runCatching{
        DataInputStream(path(device,pending).inputStream().buffered()).use{input->
            val entries=List(input.readInt().also{require(it in 0..25)}){Entry(input.readUTF(),input.readUTF())}
            val frames=List(input.readInt().also{require(it in 1..384)}){input.readUTF()}
            SyncSet(entries,frames)
        }
    }.getOrNull()
    fun queue(device:Long,set:SyncSet){
        val target=path(device,true)
        val tmp=File.createTempFile("sync",".tmp",dir)
        try{
            DataOutputStream(tmp.outputStream().buffered()).use{out->
                out.writeInt(set.items.size)
                for(e in set.items){out.writeUTF(e.key);out.writeUTF(e.title)}
                out.writeInt(set.frames.size);set.frames.forEach{out.writeUTF(it)}
            }
            Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }finally{tmp.delete()}
    }
    fun confirm(device:Long){
        Files.move(path(device,true).toPath(),path(device,false).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
    }
    fun discard(device:Long){Files.deleteIfExists(path(device,true).toPath())}
}
internal fun digits(i:Int)=i.toString().padStart(3,'0')
internal fun stamp(packet:String):Int{
    var n=0
    for(i in 15 until packet.length)n=(n*131+packet[i].code)%9999991
    return n
}
internal class Delta(private val frames:List<String>){
    private val stamps=mutableListOf<Int>()
    fun matches()=frames.size==count && frames.indices.all{stamp(frames[it])==stamps[it]}
    private val source=mutableMapOf<Int,Int>()
    var count=0
        private set
    fun add(reply:String):Boolean{
        require(reply.startsWith("I"+digits(count)) && (reply.length-4)%7==0 && reply.length<=564)
        for(n in reply.drop(4).chunked(7)){
            require(count<384)
            val value=n.toInt()
            stamps.add(value)
            source[value]=count++
        }
        return reply.length==564 && count<384
    }
    fun next(at:Int,base:String,limit:Int=24):Pair<String,Int>{
        val first=frames[at]
        if(source.isEmpty() || base.length!=7)return first to 1
        val refs=StringBuilder()
        for(i in at until minOf(at+limit,frames.size)){
            val ref=source[stamp(frames[i])] ?: break
            refs.append(digits(ref))
        }
        return if(refs.isEmpty())first to 1 else ("X4"+first.substring(2,15)+base+refs) to refs.length/3
    }
}
