package com.bayan.dictionary.core

import java.io.*
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

class BadDictionary(message: String) : IOException(message)

/** The .ifo header of a StarDict dictionary. */
class Ifo(val map: Map<String, String>) {
    val name get() = map["bookname"].orEmpty()
    val types get() = map["sametypesequence"].orEmpty()
    val wide get() = map["idxoffsetbits"] == "64"
    val description get() = map["description"].orEmpty()

    companion object {
        fun parse(f: File): Ifo {
            val lines = f.readText(Charsets.UTF_8).removePrefix("\uFEFF").lines()
            if (!lines.first().startsWith("StarDict's dict ifo")) throw BadDictionary("Not a StarDict .ifo file: ${f.name}")
            return Ifo(lines.drop(1).mapNotNull { l ->
                val i = l.indexOf('='); if (i < 0) null else l.substring(0, i).trim() to l.substring(i + 1).trim()
            }.toMap())
        }
    }
}

/** Reads slices of a .dict file, or of a .dict.dz without unpacking all of it. */
class DictData(file: File) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private var chunkLen = 0
    private var offsets = LongArray(0)
    private val zipped: Boolean
    private val cache = object : LinkedHashMap<Int, ByteArray>(16, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, ByteArray>) = size > 12
    }

    init {
        zipped = raf.length() > 2 && raf.read() == 0x1f && raf.read() == 0x8b
        if (zipped) try { readHeader() } catch (e: Exception) { raf.close(); throw e }
    }

    private fun le16() = raf.read() or (raf.read() shl 8)

    private fun readHeader() {
        raf.seek(3)
        val flags = raf.read()
        raf.seek(10)
        if (flags and 4 == 0) throw NotRandomAccess()
        val end = le16() + raf.filePointer
        var sizes: IntArray? = null
        while (raf.filePointer + 4 <= end) {
            val a = raf.read(); val b = raf.read(); val len = le16(); val next = raf.filePointer + len
            if (a == 'R'.code && b == 'A'.code) {
                le16(); chunkLen = le16(); val n = le16()
                val buf = ByteArray(n * 2); raf.readFully(buf)
                sizes = IntArray(n) { (buf[2 * it].toInt() and 255) or ((buf[2 * it + 1].toInt() and 255) shl 8) }
            }
            raf.seek(next)
        }
        val s = sizes ?: throw NotRandomAccess()
        raf.seek(end)
        if (flags and 8 != 0) while (raf.read() > 0) Unit
        if (flags and 16 != 0) while (raf.read() > 0) Unit
        if (flags and 2 != 0) le16()
        offsets = LongArray(s.size + 1)
        offsets[0] = raf.filePointer
        for (i in s.indices) offsets[i + 1] = offsets[i] + s[i]
    }

    private fun chunk(i: Int): ByteArray = cache.getOrPut(i) {
        val raw = ByteArray((offsets[i + 1] - offsets[i]).toInt())
        raf.seek(offsets[i]); raf.readFully(raw)
        val inf = Inflater(true)
        try {
            inf.setInput(raw)
            val out = ByteArray(chunkLen); var n = 0
            while (n < chunkLen) { val k = inf.inflate(out, n, chunkLen - n); if (k == 0) break; n += k }
            if (n == chunkLen) out else out.copyOf(n)
        } finally { inf.end() }
    }

    @Synchronized fun read(offset: Long, size: Int): ByteArray {
        if (size <= 0 || size > 64 shl 20) return ByteArray(0)
        val out = ByteArray(size)
        if (!zipped) { raf.seek(offset); raf.readFully(out); return out }
        var pos = offset; var done = 0
        while (done < size) {
            val c = (pos / chunkLen).toInt()
            if (c >= offsets.size - 1) break
            val data = chunk(c); val from = (pos % chunkLen).toInt()
            val n = minOf(size - done, data.size - from)
            if (n <= 0) break
            System.arraycopy(data, from, out, done, n); done += n; pos += n
        }
        return out
    }

    @Synchronized override fun close() = raf.close()
    class NotRandomAccess : IOException("gzip file without a chunk table")
}

/** One typed piece of an article (see the StarDict format description). */
class Part(val type: Char, val data: ByteArray) { val text get() = String(data, Charsets.UTF_8) }

object StarDict {
    fun parts(data: ByteArray, sequence: String): List<Part> {
        val out = ArrayList<Part>(); var i = 0
        fun take(type: Char, last: Boolean) {
            if (last) { out += Part(type, data.copyOfRange(minOf(i, data.size), data.size)); i = data.size }
            else if (type.isUpperCase()) {
                if (i + 4 > data.size) { i = data.size; return }
                val n = be32(data, i); i += 4
                val e = (i.toLong() + (n.toLong() and 0xffffffffL)).coerceAtMost(data.size.toLong()).toInt()
                out += Part(type, data.copyOfRange(i, e)); i = e
            } else {
                var j = i; while (j < data.size && data[j] != 0.toByte()) j++
                out += Part(type, data.copyOfRange(i, j)); i = j + 1
            }
        }
        if (sequence.isNotEmpty()) sequence.forEachIndexed { k, t -> if (i <= data.size) take(t, k == sequence.lastIndex) }
        else while (i < data.size) { val t = data[i].toInt().toChar(); i++; take(t, false) }
        return out
    }

    fun be32(b: ByteArray, i: Int) =
        ((b[i].toInt() and 255) shl 24) or ((b[i + 1].toInt() and 255) shl 16) or ((b[i + 2].toInt() and 255) shl 8) or (b[i + 3].toInt() and 255)

    fun gunzip(src: File, dst: File) = GZIPInputStream(src.inputStream().buffered()).use { i -> dst.outputStream().buffered().use { i.copyTo(it) } }
}
