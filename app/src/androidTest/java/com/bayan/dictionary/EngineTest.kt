package com.bayan.dictionary

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bayan.dictionary.core.*
import com.bayan.dictionary.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.*
import java.util.zip.*

/** Push the dictionaries folder to /data/local/tmp/dictionaries before running. */
@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var lib: Library
    private val roots by lazy { Roots(c.assets.open("roots.txt")) }
    private val zips = File("/data/local/tmp/dictionaries")
    private fun install(id: String, dir: String) = lib.install(listOf(Library.Source("$id.zip") { File(zips, "$id.zip").inputStream() }), Library.CatalogInfo(id, id, dir, "#7C3AED", "", "")).single()
    @Before fun fresh() { File(c.filesDir, "dicts").deleteRecursively(); File(c.filesDir, "dictionaries.json").delete(); lib = Library(c) { roots } }

    @Test fun arabicSpellingAndRoots() {
        install("sihah", "ar-ar"); install("buckwalter-ar-en", "ar-en")
        for (w in listOf("كتاب", "كِتَابٌ", "الكتاب", "والكتاب", "كتب")) {
            val r = lib.search(w, null)
            assertTrue("$w in sihah", r.any { it.id == "sihah" && it.entries.any { e -> e.word == "كتب" } })
            assertTrue("$w in buckwalter", r.any { it.id == "buckwalter-ar-en" })
        }
        assertTrue(lib.search("مدرسة", "ar-en").single().entries.joinToString { it.html }.contains("school"))
        assertTrue(lib.search("مدرستهم", "ar-en").single().entries.joinToString { it.html }.contains("school"))
        assertTrue(lib.search("أحمد", "ar-ar").isNotEmpty())
        assertTrue(lib.suggest("كتا", null).any { Text.normalize(it.display) == "كتاب" })
        assertTrue(lib.search("book", null).isEmpty())
    }

    @Test fun everyCatalogDictionaryOpens() {
        val cat = org.json.JSONObject(File(zips, "catalog.json").readText()).getJSONArray("dictionaries")
        fun key(s: String) = s.toByteArray().joinToString("") { "%02x".format(it) }
        for (i in 0 until cat.length()) {
            val o = cat.getJSONObject(i); val id = o.getString("id")
            val t = System.nanoTime(); val d = install(id, o.getString("direction"))
            val n = File(c.filesDir, "dicts/$id/index.bin"); val ix = Index(n)
            android.util.Log.i("EngineTest", "$id: ${(System.nanoTime() - t) / 1_000_000} ms, index ${n.length() / 1_000_000.0} MB, rows ${ix.rows}")
            assertEquals(o.getInt("entries"), d.entries)
            val data = DictData(File(c.filesDir, "dicts/$id/data.dict.dz")); var last = ""
            for (k in 0 until ix.rows step maxOf(1, ix.rows / 400)) {
                val h = ix.at(k); val body = String(data.read(h.offset, h.size))
                assertFalse("$id ${h.display}", body.isEmpty() || body.contains('\u0000') || body.contains('\uFFFD'))
                assertTrue("$id sorted", key(last) <= key(h.key)); last = h.key
                val found = ix.exact(Text.normalize(h.display))
                assertTrue("$id finds ${h.display}", found.any { it.offset == h.offset } || found.size == 60)
            }
            data.close()
            // The guess used for imported files must agree with the catalogue.
            val g = lib.install(listOf(Library.Source("$id.zip") { File(zips, "$id.zip").inputStream() })).single()
            lib.delete(g.id); assertEquals(id, o.getString("direction"), g.direction)
        }
        assertTrue(lib.search("went", "en-en").any { r -> r.entries.any { it.word == "go" } })
        assertTrue(lib.search("running", "en-ar").isNotEmpty())
        assertTrue(lib.similar("recieve", "en-en").contains("receive"))
        assertTrue(lib.similar("beatiful", "en-en").contains("beautiful"))
        var t = System.nanoTime(); lib.suggest("ca", null); android.util.Log.i("EngineTest", "suggest ${(System.nanoTime() - t) / 1e6} ms, index")
        t = System.nanoTime(); lib.search("run", null); android.util.Log.i("EngineTest", "search ${(System.nanoTime() - t) / 1e6} ms, index")
    }

    // ---- hand-made dictionaries in the shapes people have on their phones ----

    private fun make(name: String, type: String?, entries: List<Pair<String, ByteArray>>, syn: List<Pair<String, Int>> = emptyList(), compress: Boolean = false): Map<String, ByteArray> {
        val idx = ByteArrayOutputStream(); val d = ByteArrayOutputStream(); val io = DataOutputStream(idx)
        for ((w, b) in entries) { io.write(w.toByteArray()); io.writeByte(0); io.writeInt(d.size()); io.writeInt(b.size); d.write(b) }
        val sy = ByteArrayOutputStream(); DataOutputStream(sy).run { for ((w, i) in syn) { write(w.toByteArray()); writeByte(0); writeInt(i) } }
        val ifo = "StarDict's dict ifo file\nversion=2.4.2\nbookname=$name\nwordcount=${entries.size}\nidxfilesize=${idx.size()}\n" + (type?.let { "sametypesequence=$it\n" } ?: "")
        fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
        return buildMap {
            put("$name.ifo", ifo.toByteArray())
            if (compress) { put("$name.idx.gz", gz(idx.toByteArray())); put("$name.dict.dz", gz(d.toByteArray())) } else { put("$name.idx", idx.toByteArray()); put("$name.dict", d.toByteArray()) }
            if (syn.isNotEmpty()) put("$name.syn", sy.toByteArray())
        }
    }
    private fun loose(m: Map<String, ByteArray>) = m.map { (n, b) -> Library.Source(n) { b.inputStream() } }

    @Test fun plainTextGetsColours() {
        val txt = "/ˈwɔːtə(r)/\nnoun\n1. a clear liquid (usually cold)\n• a glass of water\nSyn: liquid, H2O\nAnt: fire\nv. to pour \"water the plants daily\"\nماء"
        assertEquals("en-en", lib.install(loose(make("plain", "m", listOf("water" to txt.toByteArray())))).single().direction)
        val h = lib.search("Water", null).single().entries.single().html
        for (x in listOf("x-phon", "x-pos\">noun", "x-num", "x-lab", "x-ex", "x-syn", "bword://liquid", "x-ant", "x-pos\">v.", "dir=\"rtl\"")) assertTrue("$x in $h", h.contains(x))
    }

    @Test fun gzipWithoutChunksAndMixedTypes() {
        val b = ByteArrayOutputStream(); DataOutputStream(b).run { writeByte('t'.code); write("həˈləʊ".toByteArray()); writeByte(0); writeByte('m'.code); write("greeting".toByteArray()); writeByte(0); writeByte('W'.code); writeInt(3); write(byteArrayOf(1, 2, 3)) }
        lib.install(loose(make("mixed", null, listOf("hello" to b.toByteArray()), listOf("hallo" to 0), compress = true)))
        val e = lib.search("hallo", null).single().entries.single(); assertEquals("hello", e.word); assertEquals("← hallo", e.via)
        assertTrue(e.html, e.html.contains("həˈləʊ") && e.html.contains("greeting"))
    }

    @Test fun htmlIsMadeSafeAndKeepsItsStyle() {
        val html = "<link rel=\"stylesheet\" href=\"look.css\"><script>alert(1)</script><div class=\"hw\" onclick=\"x()\">take <a href=\"sound://a/take.mp3\">s</a><img src=\"pic/t.png\"><a href=\"entry://took\">took</a> <font color=\"#0000aa\">to get</font></div>"
        val m = make("Rich", "h", listOf("take" to html.toByteArray())) + mapOf("res/look.css" to "body{margin:0} .hw, b{color:red} @media screen{.x{top:0}}".toByteArray(), "res/pic/t.png" to byteArrayOf(1))
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z -> for ((n, b) in m) { z.putNextEntry(ZipEntry("Rich/$n")); z.write(b); z.closeEntry() }; z.putNextEntry(ZipEntry("../../evil.ifo")); z.write(1); z.closeEntry() }
        val d = lib.install(listOf(Library.Source("rich.zip") { zip.toByteArray().inputStream() })).single()
        val h = lib.search("take", null).single().entries.single().html
        assertFalse(h, h.contains("script") || h.contains("onclick"))
        for (x in listOf("#d-${d.id} .art .hw,#d-${d.id} .art b{color:red}", "https://bayan.local/res/${d.id}/pic/t.png", "bword://took", "sound://${d.id}/a/take.mp3", "#0000aa")) assertTrue("$x in $h", h.contains(x))
        assertNotNull(lib.resource(d.id, "pic/t.png")); assertNull(lib.resource(d.id, "../index.bin"))
        lib.delete(d.id); assertTrue(lib.dicts.value.isEmpty())
    }

    @Test fun tarBz2AndErrors() {
        val m = make("عربي", "m", listOf("ماء" to "سائل شفاف".toByteArray(), "نار" to "لهب".toByteArray()))
        val o = ByteArrayOutputStream()
        org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream(o), "UTF-8").use { t ->
            for ((n, b) in m) { t.putArchiveEntry(org.apache.commons.compress.archivers.tar.TarArchiveEntry("d/$n").apply { size = b.size.toLong() }); t.write(b); t.closeArchiveEntry() } }
        assertEquals("ar-ar", lib.install(listOf(Library.Source("x.tar.bz2") { o.toByteArray().inputStream() })).single().direction)
        assertThrows(BadDictionary::class.java) { lib.install(listOf(Library.Source("a.txt") { "hi".byteInputStream() })) }
        assertThrows(BadDictionary::class.java) { lib.install(loose(m.filterKeys { !it.endsWith(".idx") })) }
        assertEquals(0, c.cacheDir.listFiles().orEmpty().count { it.name.startsWith("install-") })
    }

    @Test fun xdxf() {
        val h = Renderer("x") { null }.xdxf("<ar><k>go</k>\n<tr>ɡəʊ</tr> <abr>v.</abr> <c c=\"teal\">move</c> <kref>went</kref>\n<ex>go home</ex> <rref>go.wav</rref></ar>")
        for (x in listOf("x-hw", "x-phon", "x-pos", "color:teal", "bword://went", "x-ex", "sound://x/go.wav", "<br>")) assertTrue("$x in $h", h.contains(x))
    }
}
