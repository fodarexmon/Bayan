package com.bayan.dictionary.core

import java.io.*
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * The app's own index: every headword and synonym under its normalised spelling, sorted, so that a
 * lookup is a binary search on a memory-mapped file whatever order the source files were in.
 *
 * header: magic, rows, blobStart | rows of 28 bytes | blob of UTF-8 strings
 */
class Hit(val display: String, val head: String, val key: String, val synonym: Boolean, val offset: Long, val size: Int)

class Index(file: File) {
    private val buf: MappedByteBuffer = RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
    val rows: Int
    private val blob: Int

    init {
        if (buf.capacity() < 12 || buf.getInt(0) != MAGIC) throw BadDictionary("Damaged index")
        rows = buf.getInt(4); blob = buf.getInt(8)
    }

    private fun row(i: Int) = 12 + i * ROW
    private fun str(off: Int, len: Int): String {
        val b = ByteArray(len); val d = buf.duplicate(); d.position(blob + off); d.get(b); return String(b, Charsets.UTF_8)
    }
    private fun u8(p: Int) = buf.get(p).toInt() and 255

    private fun compareKey(i: Int, q: ByteArray, prefix: Boolean): Int {
        val r = row(i); val off = blob + buf.getInt(r); val len = u8(r + 24)
        val n = minOf(len, q.size)
        for (k in 0 until n) { val c = u8(off + k) - (q[k].toInt() and 255); if (c != 0) return c }
        return if (prefix && len >= q.size) 0 else len - q.size
    }

    private fun lower(q: ByteArray): Int {
        var a = 0; var b = rows
        while (a < b) { val m = (a + b) ushr 1; if (compareKey(m, q, false) < 0) a = m + 1 else b = m }
        return a
    }

    private fun hit(i: Int): Hit {
        val r = row(i)
        return Hit(str(buf.getInt(r + 4), u8(r + 25)), str(buf.getInt(r + 8), u8(r + 26)), str(buf.getInt(r), u8(r + 24)),
            u8(r + 27) == 1, buf.getLong(r + 12), buf.getInt(r + 20))
    }

    fun exact(key: String, limit: Int = 60): List<Hit> {
        val q = cut(key.toByteArray()); val out = ArrayList<Hit>(); var i = lower(q)
        while (i < rows && out.size < limit && compareKey(i, q, false) == 0) out += hit(i++)
        return out
    }

    /** Distinct keys that begin with [prefix], reading at most [scan] rows. */
    fun prefix(prefix: String, scan: Int): List<Hit> {
        val q = cut(prefix.toByteArray()); val out = ArrayList<Hit>(); var i = lower(q); var last = ""
        val end = minOf(rows, i + scan)
        while (i < end && compareKey(i, q, true) == 0) { val h = hit(i++); if (h.key != last) { out += h; last = h.key } }
        return out
    }

    fun random(): Hit? = if (rows == 0) null else hit(kotlin.random.Random.nextInt(rows))
    fun at(i: Int) = hit(i)

    companion object {
        private const val MAGIC = 0x42594E31
        private const val ROW = 28
        private fun cut(b: ByteArray) = if (b.size > 255) b.copyOf(255) else b

        /** Builds [out] from the .idx (and .syn) of a dictionary. Returns the number of headwords. */
        fun build(idx: File, syn: File?, wide: Boolean, out: File, progress: (Float) -> Unit = {}): Int {
            val ix = readMaybeGz(idx); val sy = syn?.let { readMaybeGz(it) } ?: ByteArray(0)
            val tail = if (wide) 12 else 8
            var heads = 0; var p = 0
            while (p < ix.size) { while (p < ix.size && ix[p] != 0.toByte()) p++; p += 1 + tail; if (p <= ix.size) heads++ }
            if (heads == 0) throw BadDictionary("The dictionary index is empty")
            var syns = 0; p = 0
            while (p < sy.size) { while (p < sy.size && sy[p] != 0.toByte()) p++; p += 5; if (p <= sy.size) syns++ }
            val n = heads + syns
            val blob = Blob(ix.size + sy.size + 1024)
            val key = IntArray(n); val keyL = ByteArray(n); val disp = IntArray(n); val dispL = ByteArray(n)
            val target = IntArray(n); val off = LongArray(heads); val size = IntArray(heads)

            fun put(i: Int, src: ByteArray, from: Int, to: Int) {
                val len = minOf(to - from, 255)
                disp[i] = blob.add(src, from, len); dispL[i] = len.toByte()
                val k = cut(Text.normalize(String(src, from, len, Charsets.UTF_8)).toByteArray())
                var same = k.size == len
                if (same) for (j in 0 until len) if (k[j] != src[from + j]) { same = false; break }
                key[i] = if (same) disp[i] else blob.add(k, 0, k.size); keyL[i] = k.size.toByte()
            }
            p = 0
            for (i in 0 until heads) {
                val s = p; while (ix[p] != 0.toByte()) p++
                put(i, ix, s, p); p++
                off[i] = if (wide) (StarDict.be32(ix, p).toLong() shl 32) or (StarDict.be32(ix, p + 4).toLong() and 0xffffffffL)
                         else StarDict.be32(ix, p).toLong() and 0xffffffffL
                size[i] = StarDict.be32(ix, p + tail - 4); p += tail; target[i] = i
                if (i and 0x3fff == 0) progress(.5f * i / n)
            }
            p = 0
            var m = heads
            for (i in 0 until syns) {
                val s = p; while (sy[p] != 0.toByte()) p++
                val e = p; val t = StarDict.be32(sy, p + 1); p += 5
                if (t !in 0 until heads) continue
                put(m, sy, s, e); target[m] = t; m++
                if (i and 0x3fff == 0) progress(.5f * (heads + i) / n)
            }
            val b = blob.data
            val order = IntArray(m) { it }
            sort(order) { x, y ->
                val lx = keyL[x].toInt() and 255; val ly = keyL[y].toInt() and 255
                var c = 0; var k = 0; val l = minOf(lx, ly)
                while (k < l) { c = (b[key[x] + k].toInt() and 255) - (b[key[y] + k].toInt() and 255); if (c != 0) break; k++ }
                if (c != 0) c else if (lx != ly) lx - ly else x - y
            }
            progress(.8f)
            DataOutputStream(BufferedOutputStream(FileOutputStream(out), 1 shl 16)).use { o ->
                o.writeInt(MAGIC); o.writeInt(m); o.writeInt(12 + m * ROW)
                for (i in order) {
                    val t = target[i]
                    o.writeInt(key[i]); o.writeInt(disp[i]); o.writeInt(disp[t]); o.writeLong(off[t]); o.writeInt(size[t])
                    o.writeByte(keyL[i].toInt()); o.writeByte(dispL[i].toInt()); o.writeByte(dispL[t].toInt()); o.writeByte(if (i >= heads) 1 else 0)
                }
                o.write(b, 0, blob.size)
            }
            progress(1f)
            return heads
        }

        private fun readMaybeGz(f: File): ByteArray {
            val gz = f.inputStream().use { it.read() == 0x1f && it.read() == 0x8b }
            return if (gz) java.util.zip.GZIPInputStream(f.inputStream().buffered()).use { it.readBytes() } else f.readBytes()
        }

        /** Merge sort on plain ints: no boxing, so half a million words sort on a phone without a memory spike. */
        private inline fun sort(a: IntArray, cmp: (Int, Int) -> Int) {
            var src = a; var dst = IntArray(a.size); var w = 1
            while (w < a.size) {
                var i = 0
                while (i < a.size) {
                    val mid = minOf(i + w, a.size); val end = minOf(i + 2 * w, a.size)
                    var l = i; var r = mid; var k = i
                    while (k < end) dst[k++] = if (l < mid && (r >= end || cmp(src[l], src[r]) <= 0)) src[l++] else src[r++]
                    i = end
                }
                val t = src; src = dst; dst = t; w *= 2
            }
            if (src !== a) System.arraycopy(src, 0, a, 0, a.size)
        }
    }

    private class Blob(cap: Int) {
        var data = ByteArray(cap); var size = 0
        fun add(b: ByteArray, from: Int, len: Int): Int {
            if (size + len > data.size) data = data.copyOf(maxOf(data.size * 3 / 2, size + len))
            System.arraycopy(b, from, data, size, len); size += len; return size - len
        }
    }
}
