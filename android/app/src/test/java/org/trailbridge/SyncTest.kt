package org.trailbridge

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncTest {
    @get:Rule val folder=TemporaryFolder()
    @Test fun journalRestoresOnlyAcknowledgedContent(){
        val dir=folder.newFolder()
        val a=SyncSet(listOf(Entry("1.gpx","Маршрут")),listOf("T30000001000001data"))
        val b=a.without("1.gpx")
        val journal=Journal(dir)
        journal.queue(12,a)
        assertNull(journal.read(12))
        assertEquals(a,Journal(dir).read(12,true))
        journal.confirm(12)
        journal.queue(12,b)
        assertEquals(a,Journal(dir).read(12))
        assertNull(journal.read(13))
        journal.discard(12)
        assertNull(journal.read(12,true))
        assertEquals(a,journal.read(12))
        journal.queue(12,b);journal.confirm(12)
        assertEquals(b,Journal(dir).read(12))
    }

    @Test fun onlyChangedBodiesAreSent(){
        val frames=List(90){"T40000012"+digits(it)+"090data"+it}
        val delta=Delta(frames)
        val old=frames.toMutableList()
        old[4]="T40000013"+"004090different"
        for(batch in old.chunked(80))delta.add("I"+digits(delta.count)+batch.joinToString(""){stamp(it).toString().padStart(7,'0')})
        assertFalse(delta.matches())
        assertEquals(frames[4] to 1,delta.next(4,"0000013"))
        assertEquals(4,delta.next(0,"0000013").second)
        assertEquals(1,delta.next(89,"0000013").second)
        assertTrue(delta.next(89,"0000013").first.startsWith("X4"))
        val same=Delta(frames)
        for(batch in frames.chunked(80))same.add("I"+digits(same.count)+batch.joinToString(""){stamp(it).toString().padStart(7,'0')})
        assertTrue(same.matches())
        assertEquals(24,same.next(0,"0000012").second)
        assertTrue(runCatching{same.add("I000123")}.isFailure)
    }
}
