package io.github.bxiidn.andwindow.vm

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Writes a small ISO 9660 image with Joliet names: enough to hand Windows Setup an answer file
 * and a few drivers. Not meant for large trees; everything is held in memory.
 */
class IsoWriter(private val volume: String) {
    private class Dir(val name: String, val parent: Dir?) {
        val dirs = sortedMapOf<String, Dir>()
        val files = sortedMapOf<String, ByteArray>()
        val sector = IntArray(2)
        val size = IntArray(2)
        var number = 0
    }

    private val root = Dir("", null)

    fun add(path: String, content: ByteArray) {
        val parts = path.split('/').filter { it.isNotEmpty() }
        require(parts.isNotEmpty())
        var dir = root
        for (p in parts.dropLast(1)) dir = dir.dirs.getOrPut(p) { Dir(p, dir) }
        dir.files[parts.last()] = content
    }

    fun write(out: OutputStream) {
        // Breadth first with parents before children, the order a path table requires.
        val dirs = mutableListOf(root)
        var i = 0
        while (i < dirs.size) dirs.addAll(dirs[i++].dirs.values)
        dirs.forEachIndexed { n, d -> d.number = n + 1 }

        for (k in 0..1) for (d in dirs) d.size[k] = sectors(records(d, k, null).size) * SECTOR
        val tableSize = IntArray(2) { pathTable(dirs, it, ByteOrder.LITTLE_ENDIAN).size }

        var next = 19 // 16 primary, 17 Joliet, 18 terminator
        val table = Array(2) { k -> IntArray(2) { next.also { next += sectors(tableSize[k]) } } }
        for (k in 0..1) for (d in dirs) { d.sector[k] = next; next += d.size[k] / SECTOR }
        val fileSector = HashMap<ByteArray, Int>() // arrays hash by identity, which is what we want
        val files = dirs.flatMap { it.files.values }
        for (f in files) { fileSector[f] = next; next += sectors(f.size) }

        out.write(ByteArray(16 * SECTOR))
        for (k in 0..1) out.write(descriptor(k, next, tableSize[k], table[k]))
        out.write(ByteArray(SECTOR).also { it[0] = -1; "CD001".toByteArray().copyInto(it, 1); it[6] = 1 })
        for (k in 0..1) {
            out.write(pad(pathTable(dirs, k, ByteOrder.LITTLE_ENDIAN)))
            out.write(pad(pathTable(dirs, k, ByteOrder.BIG_ENDIAN)))
        }
        for (k in 0..1) for (d in dirs) out.write(pad(records(d, k, fileSector)))
        for (f in files) out.write(pad(f))
    }

    private fun name(s: String, joliet: Int, file: Boolean) = when {
        joliet == 1 -> s.toByteArray(Charsets.UTF_16BE)
        file -> (s.uppercase() + ";1").toByteArray(Charsets.US_ASCII)
        else -> s.uppercase().toByteArray(Charsets.US_ASCII)
    }

    private fun records(d: Dir, k: Int, fileSector: Map<ByteArray, Int>?): ByteArray {
        val out = ByteArrayOutputStream()
        fun put(id: ByteArray, sector: Int, size: Int, dir: Boolean) {
            val rec = record(id, sector, size, dir)
            // A record may not cross a sector boundary.
            val left = SECTOR - out.size() % SECTOR
            if (rec.size > left) out.write(ByteArray(left))
            out.write(rec)
        }
        val up = d.parent ?: d
        put(byteArrayOf(0), d.sector[k], d.size[k], true)
        put(byteArrayOf(1), up.sector[k], up.size[k], true)
        val entries = d.dirs.values.map { Triple(name(it.name, k, false), it, null) } +
            d.files.map { Triple(name(it.key, k, true), null, it.value) }
        for ((id, sub, data) in entries.sortedWith { a, b -> compare(a.first, b.first) }) {
            if (sub != null) put(id, sub.sector[k], sub.size[k], true)
            else put(id, fileSector?.get(data!!) ?: 0, data!!.size, false)
        }
        return out.toByteArray()
    }

    private fun record(id: ByteArray, sector: Int, size: Int, dir: Boolean): ByteArray {
        val length = 33 + id.size + (if (id.size % 2 == 0) 1 else 0)
        val b = ByteBuffer.allocate(length)
        b.put(length.toByte()).put(0)
        both32(b, sector); both32(b, size)
        b.put(DATE)
        b.put(if (dir) 2 else 0).put(0).put(0)
        both16(b, 1)
        b.put(id.size.toByte()).put(id)
        return b.array()
    }

    private fun pathTable(dirs: List<Dir>, k: Int, order: ByteOrder): ByteArray {
        val out = ByteArrayOutputStream()
        for (d in dirs) {
            val id = if (d === root) byteArrayOf(0) else name(d.name, k, false)
            val b = ByteBuffer.allocate(8 + id.size + id.size % 2).order(order)
            b.put(id.size.toByte()).put(0).putInt(d.sector[k]).putShort((d.parent ?: d).number.toShort()).put(id)
            out.write(b.array())
        }
        return out.toByteArray()
    }

    private fun descriptor(k: Int, total: Int, tableSize: Int, table: IntArray): ByteArray {
        val b = ByteBuffer.allocate(SECTOR)
        fun text(s: String, len: Int) {
            val raw = if (k == 1) s.take(len / 2).padEnd(len / 2).toByteArray(Charsets.UTF_16BE) else s.take(len).padEnd(len).toByteArray(Charsets.US_ASCII)
            b.put(raw.copyOf(len))
        }
        b.put(if (k == 1) 2 else 1).put("CD001".toByteArray()).put(1).put(0)
        text("", 32); text(volume, 32)
        b.position(80); both32(b, total)
        if (k == 1) "%/E".toByteArray().let { b.position(88); b.put(it) } // UCS-2 level 3
        b.position(120); both16(b, 1); both16(b, 1); both16(b, SECTOR); both32(b, tableSize)
        b.order(ByteOrder.LITTLE_ENDIAN).putInt(table[0]).putInt(0)
        b.order(ByteOrder.BIG_ENDIAN).putInt(table[1]).putInt(0)
        b.put(record(byteArrayOf(0), root.sector[k], root.size[k], true))
        text("", 128); text("", 128); text("", 128); text("ANDWINDOW", 128)
        text("", 37); text("", 37); text("", 37)
        repeat(4) { b.put("0".repeat(16).toByteArray()).put(0) }
        b.put(1)
        return b.array()
    }

    private fun both32(b: ByteBuffer, v: Int) {
        b.order(ByteOrder.LITTLE_ENDIAN).putInt(v).order(ByteOrder.BIG_ENDIAN).putInt(v)
    }

    private fun both16(b: ByteBuffer, v: Int) {
        b.order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).order(ByteOrder.BIG_ENDIAN).putShort(v.toShort())
    }

    private fun pad(b: ByteArray) = b.copyOf(sectors(b.size) * SECTOR)
    private fun sectors(bytes: Int) = (bytes + SECTOR - 1) / SECTOR

    private fun compare(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return (a[i].toInt() and 255) - (b[i].toInt() and 255)
        return a.size - b.size
    }

    private companion object {
        const val SECTOR = 2048
        val DATE = byteArrayOf(125, 1, 1, 0, 0, 0, 0) // fixed, so the same input gives the same image
    }
}
