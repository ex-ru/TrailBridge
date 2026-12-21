package org.trailbridge

import java.io.*
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

data class ArchiveItem(val file: File, val label: String, val areas: List<SavedArea> = emptyList(),
                       val source: String = "")

/** Потоковая копия без кеша, идентификаторов часов и состояния синхронизации. */
object LibraryArchive {
    private const val MAGIC = "TrailBridge/1"
    private const val BAD = "Неполная или повреждённая копия TrailBridge"
    private fun valid(name: String): Boolean {
        return name.length in 5..200 && !name.startsWith('.') &&
            name.substringAfterLast('.').lowercase() in listOf("gpx", "map") &&
            name.none { it.isISOControl() || it in "/\\:" }
    }

    fun write(output: OutputStream, items: List<ArchiveItem>) {
        require(items.size in 1..10000) { "В библиотеке должно быть от 1 до 10 000 файлов" }
        val digest = MessageDigest.getInstance("SHA-256")
        val stream = DigestOutputStream(output.buffered(), digest)
        val out = DataOutputStream(stream)
        out.writeUTF(MAGIC)
        out.writeInt(items.size)
        for ((file, label, areas, source) in items) {
            require(valid(file.name) && file.isFile) { "Не удалось открыть файл библиотеки" }
            if (file.extension.equals("map",true)) Atlas.bounds(file)
            else file.inputStream().use { Gpx.read(it,label) }
            out.writeUTF(file.name)
            out.writeUTF(label)
            out.writeUTF(source)
            out.writeInt(areas.size)
            for ((r, name, route) in areas) {
                out.writeDouble(r.lat)
                out.writeDouble(r.lon)
                out.writeDouble(r.km)
                out.writeUTF(name)
                out.writeUTF(route.orEmpty())
            }
            val size = file.length()
            out.writeLong(size)
            check(file.inputStream().use { it.copyTo(out, 65536) } == size) { "Файл изменился во время копирования" }
        }
        stream.on(false)
        out.write(digest.digest())
        out.flush()
    }

    fun verify(input: InputStream) = unpack(input, null, null) {}

    fun read(input: InputStream, maps: File, routes: File, commit: (List<ArchiveItem>) -> Unit): Int =
        unpack(input, maps, routes, commit)

    private fun unpack(input: InputStream, maps: File?, routes: File?, commit: (List<ArchiveItem>) -> Unit): Int {
        val stream = DigestInputStream(input.buffered(), MessageDigest.getInstance("SHA-256"))
        val data = DataInputStream(stream)
        val staged = mutableListOf<Pair<File, ArchiveItem>>()
        val created = mutableListOf<File>()
        val temp = mutableListOf<File>()
        val seen = mutableSetOf<String>()
        val buffer = ByteArray(65536)
        var budget = 10000
        var success = false
        try {
            require(data.readUTF() == MAGIC) { BAD }
            val count = data.readInt()
            require(count in 1..10000) { BAD }
            repeat(count) {
                val name = data.readUTF()
                require(valid(name) && seen.add(name)) { BAD }
                val map = name.endsWith(".map",true)
                val label = data.readUTF()
                val source = data.readUTF()
                require(label.length <= 512 && source.length <= 512) { BAD }
                val n = data.readInt()
                require(n in 0..budget && (map || n == 0)) { BAD }
                budget -= n
                val areas = List(n) {
                    val r = Region(data.readDouble(),data.readDouble(),data.readDouble())
                    val title = data.readUTF()
                    val route = data.readUTF().ifBlank { null }
                    require(r.lat in -90.0..90.0 && r.lon in -180.0..180.0 && r.km > 0 && r.km <= 1000 &&
                        title.length <= 512 && (route == null || (valid(route) && route.endsWith(".gpx",true)))) { BAD }
                    SavedArea(r,title,route)
                }
                val dir = if (map) maps else routes
                val left = data.readLong()
                require(left > 0 && (map || left <= 8L * 1024 * 1024)) { BAD }
                val part = dir?.let {
                    it.mkdirs()
                    val target = File(it, name)
                    require(!target.exists()) { "Файл уже есть в библиотеке. Ничего не заменено" }
                    require(left < it.usableSpace) { "Недостаточно места для восстановления" }
                    File.createTempFile("restore", ".part", it).also { stage ->
                        temp.add(stage)
                        staged.add(stage to ArchiveItem(target,label,areas,source))
                    }
                }
                part?.outputStream().use { copyBody(data,it,buffer,left) }
            }
            stream.on(false)
            val checksum = ByteArray(32)
            data.readFully(checksum)
            require(data.read() == -1 && checksum.contentEquals(stream.messageDigest.digest())) { BAD }
            for ((file,item) in staged) {
                if (item.file.extension.equals("map",true)) Atlas.bounds(file)
                else file.inputStream().use { Gpx.read(it,item.label) }
            }
            for ((file,item) in staged) {
                Files.move(file.toPath(),item.file.toPath())
                created.add(item.file)
            }
            if (maps != null) commit(staged.map { it.second })
            success = true
            return count
        } catch (e: EOFException) {
            throw IOException(BAD,e)
        } finally {
            if (!success) created.forEach { it.delete() }
            temp.forEach { it.delete() }
        }
    }

    private fun copyBody(data: DataInputStream, out: OutputStream?, buffer: ByteArray, length: Long) {
        var left = length
        while (left > 0) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Операция прервана")
            val n = minOf(left,buffer.size.toLong()).toInt()
            data.readFully(buffer,0,n)
            out?.write(buffer,0,n)
            left -= n
        }
    }
}
