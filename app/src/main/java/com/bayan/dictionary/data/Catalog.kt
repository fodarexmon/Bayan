package com.bayan.dictionary.data

import android.content.Context
import android.net.Uri
import com.bayan.dictionary.core.BadDictionary
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class CatalogItem(
    val id: String, val direction: String, val nameAr: String, val nameEn: String, val descAr: String, val descEn: String,
    val license: String, val source: String, val color: String, val entries: Int, val size: Long, val sha256: String, val file: String,
    val document: Uri? = null,
) {
    fun info(ar: Boolean) = Library.CatalogInfo(id, if (ar) nameAr else nameEn, direction, color, if (ar) descAr else descEn, license)
}

sealed interface Job { data class Running(val progress: Float, val installing: Boolean) : Job; data class Failed(val reason: Reason) : Job }
enum class Reason { NoRepo, NotFound, Network, Damaged, NotStarDict, Incomplete }

/** The dictionaries offered by the project's GitHub repository, and downloading them. */
class Catalog(private val context: Context, private val library: Library, private val settings: Settings, private val scope: CoroutineScope) {
    private val cached = File(context.filesDir, "catalog.json")
    private val drive = DriveFiles(context)
    private val _items = MutableStateFlow(load().filterNot { it.id.startsWith("drive-") } +
        runCatching { drive.load(::parse) }.getOrDefault(emptyList()))

    suspend fun linkDrive(uris: List<Uri>) = withContext(Dispatchers.IO) {
        val linked = drive.bind(uris, ::parse)
        _items.update { list -> list.filter { it.document == null } + linked }
    }

    suspend fun unlinkDrive() = withContext(Dispatchers.IO) {
        drive.unlink()
        _items.update { list -> list.filter { it.document == null } }
    }
    val items: StateFlow<List<CatalogItem>> = _items
    private val _jobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    val jobs: StateFlow<Map<String, Job>> = _jobs
    private val running = HashMap<String, kotlinx.coroutines.Job>()
    private val gate = kotlinx.coroutines.sync.Semaphore(2)

    private fun load(): List<CatalogItem> =
        try { parse(cached.readText()) } catch (_: Exception) { try { parse(context.assets.open("dictionaries/catalog.json").use { it.reader().readText() }) } catch (_: Exception) { emptyList() } }

    private fun parse(s: String): List<CatalogItem> {
        val a = JSONObject(s).getJSONArray("dictionaries")
        return (0 until a.length()).map { i -> a.getJSONObject(i).run {
            CatalogItem(getString("id"), getString("direction"), getString("nameAr"), getString("nameEn"), getString("descAr"), getString("descEn"), getString("license"),
                getString("source"), getString("color"), getInt("entries"), getLong("size"), getString("sha256"), getString("file"))
        } }.filter { it.id.matches(Regex("[a-z0-9-]+")) }
    }

    fun url(file: String): String? = settings.state.value.repo.takeIf { it.matches(Regex("[\\w.-]+/[\\w.-]+")) }
        ?.let { "https://raw.githubusercontent.com/$it/${settings.state.value.branch.ifBlank { "main" }}/dictionaries/$file" }

    /** Reads the list from the repository. Null when it worked. */
    suspend fun refresh(): Reason? = withContext(Dispatchers.IO) {
        val u = url("catalog.json") ?: return@withContext Reason.NoRepo
        try { val text = connect(u).run { try { inputStream.reader().readText() } finally { disconnect() } }; val publicItems = parse(text).filterNot { it.id.startsWith("drive-") }
            cached.writeText(text)
            _items.update { list -> publicItems + list.filter { it.document != null } }
            null }
        catch (_: FileNotFoundException) { Reason.NotFound } catch (_: IOException) { Reason.Network } catch (_: org.json.JSONException) { Reason.Damaged }
    }

    private fun connect(u: String): HttpURLConnection {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 30_000
        when (c.responseCode) { 200 -> return c; 404 -> { c.disconnect(); throw FileNotFoundException(u) } else -> { val r = c.responseCode; c.disconnect(); throw IOException("HTTP $r") } }
    }

    private fun set(id: String, j: Job?) = _jobs.update { if (j == null) it - id else it + (id to j) }

    fun download(item: CatalogItem) {
        if (running[item.id]?.isActive == true) return
        set(item.id, Job.Running(0f, false))
        running[item.id] = scope.launch(Dispatchers.IO) {
            val tmp = File(context.cacheDir, item.id + "-" + System.nanoTime() + ".zip.part")
            try {
                gate.acquire()
                try {
                    val doc = item.document
                    val c = if (doc == null) {
                        val url = url(item.file)
                        if (url == null) { set(item.id, Job.Failed(Reason.NoRepo)); return@launch }
                        connect(url)
                    } else null
                    val sha = MessageDigest.getInstance("SHA-256")
                    try {
                        val input = if (doc != null) context.contentResolver.openInputStream(doc)
                            ?: throw FileNotFoundException() else requireNotNull(c).inputStream
                        input.use { i -> tmp.outputStream().use { o ->
                            val b = ByteArray(1 shl 16); var n = 0L; var shown = 0L
                            while (true) { val k = i.read(b); if (k < 0) break; ensureActive(); o.write(b, 0, k); sha.update(b, 0, k); n += k
                                if (n - shown > 150_000) { shown = n; set(item.id, Job.Running((n.toFloat() / item.size).coerceAtMost(1f), false)) } }
                        } }
                    } finally { c?.disconnect() }
                    ensureActive()
                    if (tmp.length() != item.size || sha.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) } != item.sha256) { set(item.id, Job.Failed(Reason.Damaged)); return@launch }
                    set(item.id, Job.Running(0f, true))
                    library.install(listOf(Library.Source(item.file) { tmp.inputStream() }), item.info(settings.arabic(context))) { set(item.id, Job.Running(it, true)) }
                    set(item.id, null)
                } finally { gate.release() }
            } catch (e: CancellationException) { set(item.id, null); throw e }
            catch (_: SecurityException) { set(item.id, Job.Failed(Reason.NotFound)) }
            catch (_: FileNotFoundException) { set(item.id, Job.Failed(Reason.NotFound)) }
            catch (_: BadDictionary) { set(item.id, Job.Failed(Reason.Damaged)) }
            catch (_: IOException) { set(item.id, Job.Failed(Reason.Network)) }
            finally { tmp.delete() }
        }
    }

    /** Names and descriptions follow the app's language, unless the user renamed the dictionary. */
    fun relabel() {
        val ar = settings.arabic(context); val by = _items.value.associateBy { it.id }
        fun fix(d: Dict): Dict { val i = by[d.catalogId] ?: return d
            return if (d.name != i.nameAr && d.name != i.nameEn) d else i.info(ar).let { d.copy(name = it.name, description = it.description) } }
        if (library.dicts.value.any { fix(it) != it }) library.update { l -> l.map(::fix) }
    }

    fun cancel(id: String) { running.remove(id)?.cancel(); set(id, null) }

    /** Installs the starter dictionaries that ship inside the APK, once. */
    fun installStarters() {
        if (settings.startersDone) return
        scope.launch(Dispatchers.IO) {
            var ok = true
            for (id in listOf("modern-en-ar", "buckwalter-ar-en", "sihah")) {
                val item = _items.value.find { it.id == id } ?: continue
                if (library.dicts.value.any { it.id == id }) continue
                set(id, Job.Running(0f, true))
                try { library.install(listOf(Library.Source("$id.zip") { context.assets.open("dictionaries/$id.zip") }), item.info(settings.arabic(context))) { set(id, Job.Running(it, true)) } }
                catch (e: IOException) { ok = false; android.util.Log.w("Bayan", "starter $id", e) }
                set(id, null)
            }
            if (ok) settings.startersDone = true
        }
    }
}
