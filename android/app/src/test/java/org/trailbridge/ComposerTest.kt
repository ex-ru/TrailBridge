package org.trailbridge

import org.junit.Assert.*
import org.junit.Test

class ComposerTest {
    private fun area(i:Int)=SavedArea(Region(34.0+i*0.1,33.0,2.0),"Место $i")
    private fun sent(vararg a:SavedArea)=SyncSet(listOf(Entry("a.map","Карта"))+a.map{Entry(it.syncKey(),it.name)},listOf("T4"))
    private fun choice(areas:List<SavedArea>,keys:Set<String>,auto:List<String>,now:SyncSet,lat:Double,lon:Double=33.0,onMap:Boolean=true)=
        Composer.choice(areas,keys,auto,now,lat,lon,onMap)

    @Test fun nothingToAdd(){
        val a=area(0);val keys=setOf(a.syncKey())
        assertNull(choice(listOf(a),keys,emptyList(),sent(a),34.01))
        assertNull(choice(emptyList(),emptySet(),emptyList(),sent(),50.0,onMap=false))
    }
    @Test fun savedAreaGoesFirst(){
        val a=area(0)
        val c=choice(listOf(a),emptySet(),emptyList(),sent(),34.01)!!
        assertFalse(c.fresh);assertEquals(a,c.area);assertEquals(setOf(a.syncKey()),c.keys);assertTrue(c.auto.isEmpty())
    }
    @Test fun oldestAutomaticAreaMakesRoom(){
        val areas=List(5){area(it)};val auto=areas.drop(1).map{it.syncKey()}
        val c=choice(areas,areas.map{it.syncKey()}.toSet(),auto,sent(*areas.toTypedArray()),35.0)!!
        assertTrue(c.fresh);assertEquals(listOf(areas[1].syncKey()),c.dropped)
        assertTrue(areas[0].syncKey() in c.keys);assertEquals(5,c.keys.size);assertEquals(Composer.AUTO_LIMIT,c.auto.size)
    }
    @Test fun manualAreasAreNeverRemoved(){
        val areas=List(12){area(it)};val keys=areas.map{it.syncKey()}.toSet()
        assertNull(choice(areas,keys,emptyList(),sent(*areas.toTypedArray()),36.0))
        val c=choice(areas,keys,listOf(areas[7].syncKey()),sent(*areas.toTypedArray()),36.0)!!
        assertEquals(listOf(areas[7].syncKey()),c.dropped)
    }
}
