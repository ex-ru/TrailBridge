package org.trailbridge

import org.junit.Assert.*
import org.junit.Test

class ShipmentTest {
    private val frames = BundleCodec.prepare(Region(34.9,32.8,2.0),
        List(180){Road(4,doubleArrayOf(34.901,32.8,34.9,32.803))},null).packets
    private val ack = "OK" + frames.first().substring(2,9)

    @Test fun delayedReceipt() {
        val s=Shipment(frames)
        assertTrue(frames.size>2)
        s.acknowledge(listOf(ack))
        assertFalse(s.sent(1))
        frames.forEachIndexed{i,p->
            assertEquals(p,s.current)
            assertTrue(s.sent(i))
            assertFalse(s.sent(i))
            assertFalse(s.complete)
        }
        s.acknowledge(listOf("OKwrong"))
        assertFalse(s.complete)
        s.acknowledge(listOf(ack))
        assertTrue(s.complete)
    }
    @Test fun earlyReceipt() {
        val s=Shipment(frames)
        repeat(frames.lastIndex){assertTrue(s.sent(it))}
        s.acknowledge(listOf(ack))
        assertFalse(s.complete)
        assertTrue(s.sent(frames.lastIndex))
        assertTrue(s.complete)
    }
}
