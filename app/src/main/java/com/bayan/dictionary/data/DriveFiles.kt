package com.bayan.dictionary.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Persist only the documents the user selected in Android's system picker. */
internal class DriveFiles(context: Context) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("private_documents", Context.MODE_PRIVATE)
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION

    private fun stored() = JSONObject(prefs.getString("binding", null) ?: "{}")
    private fun documents(o: JSONObject): Set<Uri> =
        o.keys().asSequence().map { Uri.parse(o.getString(it)) }.toSet()

    fun load(parse: (String) -> List<CatalogItem>): List<CatalogItem> {
        val binding = stored()
        val links = binding.optJSONObject("links") ?: return emptyList()
        return attach(binding.getString("catalog"), links, parse)
    }

    private fun attach(text: String, links: JSONObject, parse: (String) -> List<CatalogItem>): List<CatalogItem> {
        val items = parse(text).filter { links.has(it.file) }.map { item ->
            require(item.id.length <= 80 && item.file.matches(Regex("[A-Za-z0-9_.-]+[.]zip")))
            require(item.size > 0 && item.sha256.matches(Regex("[a-f0-9]{64}")))
            require(item.direction in setOf("ar-ar", "ar-en", "en-ar", "en-en"))
            item.copy(id = "drive-" + item.id, document = Uri.parse(links.getString(item.file)))
        }
        require(items.isNotEmpty() && items.size == links.length() && items.distinctBy { it.id }.size == items.size)
        return items
    }

    private fun release(uris: Set<Uri>) {
        for (uri in uris) runCatching { resolver.releasePersistableUriPermission(uri, read) }
    }

    @Synchronized fun bind(uris: List<Uri>, parse: (String) -> List<CatalogItem>): List<CatalogItem> {
        require(uris.size in 2..100 && uris.all { it.scheme == "content" })
        val files = uris.associateBy { uri ->
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                require(it.moveToFirst())
                it.getString(0)
            } ?: error("Missing filename")
        }
        require(files.size == uris.size)
        val manifest = files.getValue("Bayan.json")
        val text = requireNotNull(resolver.openInputStream(manifest)).use { stream ->
            val buffer = ByteArray(8192)
            val bytes = ByteArrayOutputStream()
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                require(bytes.size() + n <= 256 * 1024)
                bytes.write(buffer, 0, n)
            }
            bytes.toString("UTF-8")
        }
        val links = JSONObject()
        for ((name, uri) in files) if (uri != manifest) links.put(name, uri.toString())
        val items = attach(text, links, parse)
        val old = documents(stored().optJSONObject("links") ?: JSONObject())
        val next = documents(links)
        val taken = mutableSetOf<Uri>()
        try {
            for (uri in next) {
                resolver.takePersistableUriPermission(uri, read)
                taken.add(uri)
            }
            val binding = JSONObject().put("catalog", text).put("links", links)
            prefs.edit().putString("binding", binding.toString()).apply()
        } catch (e: Exception) {
            release(taken - old)
            throw e
        }
        release(old - next)
        return items
    }

    @Synchronized fun unlink() {
        val old = documents(stored().optJSONObject("links") ?: JSONObject())
        prefs.edit().clear().apply()
        release(old)
    }
}
