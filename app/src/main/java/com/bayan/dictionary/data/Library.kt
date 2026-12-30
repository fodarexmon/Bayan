package com.bayan.dictionary.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.bayan.dictionary.core.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.*

val DIRECTIONS = listOf("ar-ar", "ar-en", "en-en", "en-ar")

data class Dict(
    val id: String, val name: String, val direction: String, val color: String, val enabled: Boolean,
    val entries: Int, val description: String, val license: String, val catalogId: String?, val types: String,
) {
    fun json() = JSONObject().put("id", id).put("name", name).put("direction", direction).put("color", color).put("enabled", enabled)
        .put("entries", entries).put("description", description).put("license", license).put("catalogId", catalogId).put("types", types)
    companion object {
        fun of(o: JSONObject) = Dict(o.getString("id"), o.getString("name"), o.getString("direction"), o.getString("color"), o.getBoolean("enabled"),
            o.getInt("entries"), o.optString("description"), o.optString("license"), o.optString("catalogId").ifEmpty { null }, o.optString("types"))
    }
}

class Suggestion(val display: String, val key: String)

/** Installed dictionaries: where they live, their order and colours, and searching across them. */
class Library(private val context: Context, private val roots: () -> Roots) {
    private val root = File(context.filesDir, "dicts").apply { mkdirs() }
    private val listFile = File(context.filesDir, "dictionaries.json")
    private val _dicts = MutableStateFlow(load())
    val dicts: StateFlow<List<Dict>> = _dicts

    private class Open(val index: Index, val data: DictData)
    private val opened = HashMap<String, Open?>()

    private fun load(): List<Dict> = try {
        val a = JSONArray(listFile.readText()); (0 until a.length()).map { Dict.of(a.getJSONObject(it)) }.filter { File(root, it.id + "/index.bin").exists() }
    } catch (_: Exception) { emptyList() }

    @Synchronized fun update(f: (List<Dict>) -> List<Dict>) {
        val l = f(_dicts.value); val tmp = File(listFile.path + ".tmp")
        tmp.writeText(JSONArray(l.map { it.json() }).toString()); tmp.renameTo(listFile); _dicts.value = l
    }

    private fun open(id: String): Open? = synchronized(opened) {
        opened.getOrPut(id) {
            try {
                val dir = File(root, id)
                Open(Index(File(dir, "index.bin")), DictData(File(dir, "data.dict.dz").takeIf { it.exists() } ?: File(dir, "data.dict")))
            } catch (e: Exception) { android.util.Log.w("Bayan", "Cannot open $id", e); null }
        }
    }

    fun delete(id: String) {
        update { l -> l.filter { it.id != id } }
        synchronized(opened) { opened.remove(id)?.data?.close() }
        File(root, id).deleteRecursively()
    }

    fun active(direction: String?) = _dicts.value.filter { it.enabled && (direction == null || it.direction == direction) }

    // ---- searching ----

    /** Dictionaries whose headwords are in the language of the query, or all when that is unclear. */
    private fun relevant(q: String, direction: String?): List<Dict> {
        val l = active(direction)
        if (direction != null) return l
        return if (Text.hasArabic(q)) l.filter { it.direction.startsWith("ar") } else if (Text.hasLatin(q)) l.filter { it.direction.startsWith("en") } else l
    }

    fun suggest(query: String, direction: String?, limit: Int = 40): List<Suggestion> {
        val q = Text.normalize(query); if (q.isEmpty()) return emptyList()
        class Best(val hit: Hit, var count: Int)
        val m = HashMap<String, Best>()
        for (d in relevant(query, direction)) for (h in open(d.id)?.index?.prefix(q, 500) ?: continue)
            m.getOrPut(h.key) { Best(h, 0) }.count += if (h.synonym) 1 else 3
        return m.values.sortedByDescending { b -> (if (b.hit.key == q) 1000 else 0) + b.count * 2 - (b.hit.key.length - q.length) * 1.5 }
            .take(limit).map { Suggestion(it.hit.display, it.hit.key) }
    }

    fun search(query: String, direction: String?): List<Card> {
        val q = Text.normalize(query); if (q.isEmpty()) return emptyList()
        val raw = query.trim()
        val stems by lazy { Text.stems(q) }
        val known by lazy { if (Text.hasArabic(q) && ' ' !in q) roots().analyse(raw).readings.take(4).flatMap { Roots.keys(it.root) }.distinct() else emptyList() }
        return relevant(query, direction).mapNotNull { d ->
            val o = open(d.id) ?: return@mapNotNull null
            var hits = o.index.exact(q)
            // Arabic-Arabic dictionaries are arranged by root, so the word's own analysis guides them.
            if (d.direction == "ar-ar" && known.isNotEmpty()) {
                val real = hits.filter { h -> !h.synonym || h.head.let(Text::normalize) in known }
                if (hits.any { it.synonym } && real.isNotEmpty()) hits = real
                if (hits.isEmpty()) hits = known.firstNotNullOfOrNull { k -> o.index.exact(k).filter { !it.synonym }.ifEmpty { null } }.orEmpty()
            }
            if (hits.isEmpty()) for (s in stems) { hits = o.index.exact(s); if (hits.isNotEmpty()) break }
            if (hits.isEmpty()) return@mapNotNull null
            hits = hits.sortedBy { h -> (if (h.display == raw) 0 else if (Text.stripTashkeel(h.display) == Text.stripTashkeel(raw)) 1 else 2) + (if (h.synonym) 3 else 0) }
                .distinctBy { it.offset to it.size }.take(12)
            card(d, o, hits)
        }
    }

    /** The articles on [root] in every Arabic-Arabic dictionary that is switched on, whatever added it. */
    fun rootCards(root: String): List<Card> = active("ar-ar").filter { it.id != "arabic-synonyms" }.mapNotNull { d ->
        val o = open(d.id) ?: return@mapNotNull null
        val hits = Roots.keys(root).flatMap { o.index.exact(it) }.filter { !it.synonym }.distinctBy { it.offset to it.size }.take(12)
        if (hits.isEmpty()) null else card(d, o, hits)
    }

    private fun card(d: Dict, o: Open, hits: List<Hit>): Card? {
            val renderer = Renderer(d.id) { path -> resource(d.id, path)?.takeIf { it.length() < 2_000_000 }?.readText() }
            val entries = hits.mapNotNull { h ->
                try { Entry(h.head, h.display.takeIf { h.synonym && Text.normalize(it) != Text.normalize(h.head) }?.let { "← $it" }, renderer.render(StarDict.parts(o.data.read(h.offset, h.size), d.types))) }
                catch (e: IOException) { null }
            }
            return if (entries.isEmpty()) null else Card(d.id, d.name, d.color, d.direction == "ar-ar", entries)
    }

    /** Close spellings, for when nothing was found. */
    fun similar(query: String, direction: String?, limit: Int = 12): List<String> {
        val q = Text.normalize(query); if (q.length < 3) return emptyList()
        val max = if (q.length < 5) 1 else 2
        val found = HashMap<String, Pair<String, Int>>()
        val starts = linkedSetOf(q.take(2), "" + q[1] + q[0], q.take(1) + q.drop(2).take(1))
        for (d in relevant(query, direction)) { val ix = open(d.id)?.index ?: continue
            for (p in starts) for (h in ix.prefix(p, 25_000)) {
                val n = Text.distance(q, h.key, max); if (n in 1..max) found.getOrPut(h.key) { h.display to n * 10 - h.key.commonPrefixWith(q).length }
            }
        }
        return found.values.sortedBy { it.second }.take(limit).map { it.first }
    }

    fun random(direction: String?): String? {
        val l = active(direction).filter { it.entries > 1000 }.ifEmpty { active(direction) }
        repeat(20) { val h = l.randomOrNull()?.let { open(it.id)?.index?.random() } ?: return null; if (!h.synonym && ' ' !in h.head && h.head.length in 3..14 && h.head[0].isLetter()) return h.head }
        return null
    }

    // ---- files that belong to a dictionary (images, sounds, styles) ----

    fun resource(id: String, path: String): File? {
        val base = File(root, "$id/res"); if (!base.isDirectory) return null
        val f = File(base, path.replace('\\', '/').trimStart('/', '.'))
        if (!f.canonicalPath.startsWith(base.canonicalPath + File.separator)) return null
        return f.takeIf { it.isFile } ?: File(base, f.name).takeIf { it.isFile }
    }

    // ---- installing ----

    class Source(val name: String, val open: () -> InputStream)
    class CatalogInfo(val id: String, val name: String, val direction: String, val color: String, val description: String, val license: String)

    /** Installs every StarDict dictionary found in [sources] (archives are unpacked). Returns the new dictionaries. */
    fun install(sources: List<Source>, info: CatalogInfo? = null, progress: (Float) -> Unit = {}): List<Dict> {
        val work = File(context.cacheDir, "install-" + System.nanoTime()).apply { mkdirs() }
        try {
            for ((i, s) in sources.withIndex()) { unpack(s, work); progress(.3f * (i + 1) / sources.size) }
            var ifos = work.walkTopDown().filter { it.isFile && it.name.endsWith(".ifo", true) }.toList()
            // One archive inside another is common for downloaded dictionaries.
            if (ifos.isEmpty()) {
                for (f in work.walkTopDown().filter { it.isFile && isArchive(it.name) }.toList()) { unpack(Source(f.name) { f.inputStream() }, File(f.path + ".d").apply { mkdirs() }); f.delete() }
                ifos = work.walkTopDown().filter { it.isFile && it.name.endsWith(".ifo", true) }.toList()
            }
            if (ifos.isEmpty()) throw BadDictionary("no-ifo")
            val out = ArrayList<Dict>(); var error: Exception? = null
            for ((i, ifo) in ifos.withIndex()) try {
                out += installOne(ifo, info) { p -> progress(.3f + .7f * (i + p) / ifos.size) }
            } catch (e: IOException) { error = e }
            if (out.isEmpty()) throw error!!
            return out
        } finally { work.deleteRecursively() }
    }

    private fun installOne(ifoFile: File, info: CatalogInfo?, progress: (Float) -> Unit): Dict {
        val ifo = Ifo.parse(ifoFile); val base = ifoFile.name.dropLast(4); val dir = ifoFile.parentFile!!
        fun find(vararg ext: String) = ext.firstNotNullOfOrNull { e -> dir.listFiles()?.firstOrNull { it.name.equals(base + e, true) } }
        val idx = find(".idx", ".idx.gz", ".idx.dz") ?: throw BadDictionary("no-idx")
        val data = find(".dict.dz", ".dict") ?: throw BadDictionary("no-dict")
        val id = info?.id ?: ("u" + java.lang.Long.toString(System.currentTimeMillis(), 36) + (0..99).random())
        val target = File(root, "$id.new").apply { deleteRecursively(); mkdirs() }
        try {
            val count = Index.build(idx, find(".syn", ".syn.gz", ".syn.dz"), ifo.wide, File(target, "index.bin")) { progress(it * .8f) }
            val dz = File(target, "data.dict.dz"); val plain = File(target, "data.dict")
            if (data.name.endsWith(".dz", true)) {
                try { DictData(data).close(); move(data, dz) } catch (_: DictData.NotRandomAccess) { StarDict.gunzip(data, plain) }
            } else move(data, plain)
            val res = File(target, "res")
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory && f.name.equals("res", true)) f.copyRecursively(res, true)
                else if (f.name.equals("res.zip", true)) unpack(Source(f.name) { f.inputStream() }, res.apply { mkdirs() })
                else if (f.isFile && f.extension.lowercase() == "css") { res.mkdirs(); f.copyTo(File(res, f.name), true) }
            }
            val index = Index(File(target, "index.bin")); val dd = DictData(dz.takeIf { it.exists() } ?: plain)
            val direction = info?.direction ?: dd.use { guessDirection(index, it, ifo.types) }
            val old = _dicts.value.find { it.id == id }
            synchronized(opened) { opened.remove(id)?.data?.close() }
            val final = File(root, id); final.deleteRecursively()
            if (!target.renameTo(final)) throw IOException("rename failed")
            val d = Dict(id, info?.name ?: ifo.name.ifEmpty { base }, direction, old?.color ?: info?.color ?: COLORS[_dicts.value.size % COLORS.size], old?.enabled ?: true,
                count, info?.description ?: ifo.description.replace(Regex("<[^>]*>"), " ").trim().take(400), info?.license.orEmpty(), info?.id, ifo.types)
            update { l -> if (old != null) l.map { if (it.id == id) d else it } else if (info == null) listOf(d) + l else l + d }
            progress(1f)
            return d
        } finally { target.deleteRecursively() }
    }

    private fun move(a: File, b: File) { if (!a.renameTo(b)) a.copyTo(b, true) }

    private fun guessDirection(ix: Index, data: DictData, types: String): String {
        var headAr = 0; var headEn = 0; var ar = 0; var en = 0
        val step = maxOf(1, ix.rows / 120)
        for (i in 0 until ix.rows step step) {
            val h = ix.at(i); if (h.synonym) continue
            if (Text.hasArabic(h.head)) headAr++ else headEn++
            val t = StarDict.parts(data.read(h.offset, minOf(h.size, 3000)), types).firstOrNull { it.type.isLowerCase() }?.text ?: continue
            val clean = t.replace(Regex("<[^>]*>?"), " ").replace(h.head, "")
            val a = clean.count(Text::isArabic); val all = clean.count { it.isLetter() }; if (all == 0) continue
            // A bilingual entry often repeats words of its own language, so a fair share of the other script decides.
            if (Text.hasArabic(h.head)) { if ((all - a) * 10 > all) en++ else ar++ } else { if (a * 10 > all) ar++ else en++ }
        }
        return (if (headAr > headEn) "ar" else "en") + "-" + (if (ar > en) "ar" else "en")
    }

    private fun isArchive(n: String) = Regex("\\.(zip|tar|tgz|tbz2?|txz|7z|tar\\.(gz|bz2|xz))$", RegexOption.IGNORE_CASE).containsMatchIn(n)

    private fun unpack(s: Source, to: File) {
        val n = s.name.lowercase()
        if (!isArchive(n)) { safe(to, s.name)?.let { f -> f.parentFile?.mkdirs(); s.open().use { i -> f.outputStream().use { i.copyTo(it) } } }; return }
        if (n.endsWith(".7z")) {
            val tmp = File(context.cacheDir, "tmp-" + System.nanoTime() + ".7z")
            try {
                s.open().use { i -> tmp.outputStream().use { i.copyTo(it) } }
                SevenZFile.builder().setFile(tmp).get().use { z ->
                    while (true) { val e = z.nextEntry ?: break; if (e.isDirectory) continue; safe(to, e.name)?.let { f -> f.parentFile?.mkdirs(); f.outputStream().use { o -> z.getInputStream(e).copyTo(o) } } }
                }
            } finally { tmp.delete() }
            return
        }
        s.open().buffered().use { raw ->
            val a: ArchiveInputStream<*> = when {
                n.endsWith(".zip") -> ZipArchiveInputStream(raw, "UTF-8", true, true)
                n.endsWith("gz") -> TarArchiveInputStream(GzipCompressorInputStream(raw, true))
                n.endsWith("bz2") || n.endsWith("tbz") -> TarArchiveInputStream(BZip2CompressorInputStream(raw, true))
                n.endsWith("xz") -> TarArchiveInputStream(XZCompressorInputStream(raw, true))
                else -> TarArchiveInputStream(raw)
            }
            while (true) { val e = a.nextEntry ?: break; if (e.isDirectory) continue; safe(to, e.name)?.let { f -> f.parentFile?.mkdirs(); f.outputStream().use { a.copyTo(it) } } }
        }
    }

    /** Refuses archive entries that would land outside the folder. */
    private fun safe(dir: File, name: String): File? = File(dir, name).takeIf { it.canonicalPath.startsWith(dir.canonicalPath + File.separator) }

    fun sourcesFrom(uris: List<Uri>): List<Source> = uris.map { u ->
        val name = context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: u.lastPathSegment ?: "file"
        Source(name) { context.contentResolver.openInputStream(u) ?: throw IOException("Cannot open $name") }
    }

    fun sourcesFromTree(tree: Uri): List<Source> {
        val out = ArrayList<Source>()
        fun walk(d: DocumentFile, path: String) {
            for (f in d.listFiles()) { val n = f.name ?: continue
                if (f.isDirectory) walk(f, "$path$n/")
                else if (n.contains(Regex("\\.(ifo|idx|syn|dict|dz|gz|css)$", RegexOption.IGNORE_CASE)) || isArchive(n) || path.contains("res/")) out += Source(path + n) { context.contentResolver.openInputStream(f.uri) ?: throw IOException("Cannot open $n") }
            }
        }
        DocumentFile.fromTreeUri(context, tree)?.let { walk(it, "") }
        return out
    }

    companion object { val COLORS = listOf("#7C3AED", "#DB2777", "#EA580C", "#0D9488", "#2563EB", "#CA8A04", "#16A34A", "#DC2626", "#0891B2", "#9333EA", "#BE123C", "#4F46E5") }
}
