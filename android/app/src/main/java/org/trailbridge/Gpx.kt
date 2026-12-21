package org.trailbridge

import java.io.StringReader
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import kotlin.math.*

data class Track(val name: String, val segments: List<DoubleArray>, val km: Double)

/** Bounded GPX reader. Distinct GPX segments remain distinct throughout. */
object Gpx {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val MAX_POINTS = 80_000
    private const val EARTH_KM = 6371.0088

    fun read(input: InputStream, fallback: String): Track {
        val xml = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(xml.size() + count <= MAX_BYTES) { "Файл GPX больше 8 МБ" }
                xml.write(buffer, 0, count)
            }
        } catch (e: IllegalArgumentException) { throw e }
        catch (e: Exception) { throw IllegalArgumentException("Не удалось прочитать GPX", e) }

        var rootSeen = false
        val path=mutableListOf<String>()
        var pointsSeen = 0
        var current: MutableList<Double>? = null
        var currentKind = ""
        val segments = mutableListOf<DoubleArray>()
        var routeName: String? = null
        var captureName = false
        val text = StringBuilder()

        val handler = object : DefaultHandler() {
            private fun local(localName: String?, qName: String) =
                localName?.takeIf { it.isNotEmpty() } ?: qName.substringAfter(':')

            override fun startElement(uri: String, localName: String, qName: String, attrs: Attributes) {
                val tag = local(localName, qName)
                path.add(tag)
                if (path.size>40 || path.first()!="gpx") throw SAXException("Некорректная структура GPX")
                if (tag == "gpx") {
                    if (rootSeen) throw SAXException("Некорректная структура GPX")
                    rootSeen = true
                }
                if (tag == "trkseg" || tag == "rte") {
                    if ((tag=="trkseg" && (path.size!=3 || path[1]!="trk")) ||
                        (tag=="rte" && path.size!=2))throw SAXException("Некорректная структура GPX")
                    if (current != null) throw SAXException("Некорректная вложенность GPX")
                    current = mutableListOf()
                    currentKind = tag
                } else if (tag == "trkpt" || tag == "rtept") {
                    val expected = if (tag == "trkpt") "trkseg" else "rte"
                    if (current == null || currentKind != expected || path[path.lastIndex-1]!=expected)
                        throw SAXException("Точка GPX вне сегмента")
                    val lat = attrs.getValue("lat")?.toDoubleOrNull()
                    val lon = attrs.getValue("lon")?.toDoubleOrNull()
                    if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() ||
                        lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                        throw SAXException("Некорректные координаты GPX")
                    }
                    current!!.add(lat)
                    current!!.add(lon)
                    pointsSeen++
                    if (pointsSeen > MAX_POINTS) throw SAXException("В GPX больше 80 000 точек")
                } else if (tag == "name" && path.size==3 && path[1] in listOf("trk","rte")) {
                    captureName = true
                    text.setLength(0)
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (captureName && text.length < 512) text.append(ch, start, minOf(length, 512 - text.length))
            }

            override fun endElement(uri: String, localName: String, qName: String) {
                val tag = local(localName, qName)
                path.removeAt(path.lastIndex)
                if (tag == "name" && captureName) {
                    val value = text.toString().trim().take(120)
                    if (value.isNotEmpty() && routeName == null) routeName = value
                    captureName = false
                } else if ((tag == "trkseg" || tag == "rte") && current != null) {
                    if (current!!.size >= 4) segments.add(current!!.toDoubleArray())
                    current = null
                    currentKind = ""
                }
            }
        }

        try {
            val source = xml.toString("UTF-8").removePrefix("\uFEFF")
            require(!source.contains("<!DOCTYPE", ignoreCase = true) && '\u0000' !in source)
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = true
            }
            val reader = factory.newSAXParser().xmlReader
            reader.setEntityResolver { _, _ -> throw SAXException("Внешние сущности запрещены") }
            reader.contentHandler = handler
            reader.parse(InputSource(StringReader(source)))
        } catch (e: Exception) {
            val message = generateSequence(e as Throwable?) { it.cause }.mapNotNull { it.message }
                .firstOrNull { it.startsWith("Файл GPX") || it.startsWith("В GPX") || it.startsWith("Некорректные координаты") }
            throw IllegalArgumentException(message ?: "Не удалось разобрать GPX", e)
        }
        require(rootSeen && segments.isNotEmpty()) { "В GPX не найдены непрерывные участки с двумя точками" }
        var distance = 0.0
        for (segment in segments) {
            var i = 2
            while (i < segment.size) {
                val lat1 = Math.toRadians(segment[i - 2])
                val lat2 = Math.toRadians(segment[i])
                val dLat = lat2 - lat1
                val dLon = Math.toRadians(segment[i + 1] - segment[i - 1])
                val a = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
                distance += 2 * EARTH_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
                i += 2
            }
        }
        val name = routeName ?: fallback.substringBeforeLast('.').trim().ifBlank { "Маршрут" }
        return Track(name, segments, distance)
    }
}
