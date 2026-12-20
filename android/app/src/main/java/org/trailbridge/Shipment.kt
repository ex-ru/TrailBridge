package org.trailbridge

/** SDK подтверждает отправку части. Только ответ часов подтверждает сохранение всей области. */
internal class Shipment(private val packets: List<String>) {
    var position = 0
        private set
    val current get() = packets.getOrNull(position)
    private var receipt = false
    val complete get() = receipt && current == null
    fun resume(reply:String):Boolean {
        if(position!=0 || !reply.startsWith("R"+packets.first().substring(2,9)))return false
        val offset=reply.drop(8).toIntOrNull() ?: return false
        if(offset !in packets.indices)return false
        position=offset
        return true
    }

    fun sent(index: Int): Boolean {
        if (position != index || current == null) return false
        position++
        return true
    }

    fun acknowledge(data: List<*>?) {
        val expected = "OK" + packets.first().substring(2, 9)
        if (position >= packets.lastIndex && data?.contains(expected) == true) receipt = true
    }
}
