package com.bayan.dictionary.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.bayan.dictionary.BuildConfig
import com.bayan.dictionary.core.Text
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Prefs(
    val theme: String, val palette: Int, val font: Int, val classicFont: Boolean, val tapWords: Boolean, val saveHistory: Boolean,
    val pinned: Boolean, val clipboard: Boolean, val repo: String, val branch: String,
)

class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Prefs> = _state
    var startersDone: Boolean
        get() = p.getBoolean("starters", false)
        set(v) = p.edit().putBoolean("starters", v).apply()

    private fun read() = Prefs(p.getString("theme", "system")!!, p.getInt("palette", 0), p.getInt("font", 100), p.getBoolean("classic", true), p.getBoolean("tap", true),
        p.getBoolean("history", true), p.getBoolean("pinned", false), p.getBoolean("clipboard", true),
        p.getString("repo", null)?.ifBlank { null } ?: BuildConfig.REPO, p.getString("branch", null)?.ifBlank { null } ?: BuildConfig.BRANCH.ifBlank { "main" })

    fun set(n: Prefs) {
        p.edit().putString("theme", n.theme).putInt("palette", n.palette).putInt("font", n.font).putBoolean("classic", n.classicFont).putBoolean("tap", n.tapWords)
            .putBoolean("history", n.saveHistory).putBoolean("pinned", n.pinned).putBoolean("clipboard", n.clipboard)
            .putString("repo", n.repo.takeIf { it != BuildConfig.REPO }).putString("branch", n.branch.takeIf { it != BuildConfig.BRANCH }).apply()
        _state.value = read()
    }

    fun arabic(c: Context) = localized(c).resources.configuration.locales[0].language == "ar"
}

/** Services and dialogs do not follow the in-app language by themselves on older Android versions. */
fun localized(c: Context): Context {
    val l = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales()[0] ?: return c
    return c.createConfigurationContext(android.content.res.Configuration(c.resources.configuration).apply { setLocale(l); setLayoutDirection(l) })
}

data class Saved(val word: String, val time: Long)

/** Search history and favourite words. */
class Store(context: Context) : SQLiteOpenHelper(context, "words.db", null, 1) {
    val history = MutableStateFlow<List<Saved>>(emptyList())
    val favourites = MutableStateFlow<List<Saved>>(emptyList())

    override fun onCreate(db: SQLiteDatabase) {
        for (t in listOf("history", "favourites")) db.execSQL("CREATE TABLE $t(key TEXT PRIMARY KEY, word TEXT NOT NULL, time INTEGER NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) = Unit

    fun load() { reload("history", history); reload("favourites", favourites) }
    private fun reload(t: String, f: MutableStateFlow<List<Saved>>) {
        f.value = readableDatabase.rawQuery("SELECT word,time FROM $t ORDER BY time DESC LIMIT 1000", null).use { c -> buildList { while (c.moveToNext()) add(Saved(c.getString(0), c.getLong(1))) } }
    }
    private fun put(t: String, w: String) = writableDatabase.insertWithOnConflict(t, null, ContentValues().apply {
        put("key", Text.normalize(w)); put("word", w.trim()); put("time", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)

    fun visited(w: String) { put("history", w); reload("history", history) }
    fun toggle(w: String) { if (isFavourite(w)) remove("favourites", w) else { put("favourites", w); reload("favourites", favourites) } }
    fun isFavourite(w: String) = Text.normalize(w).let { k -> favourites.value.any { Text.normalize(it.word) == k } }
    fun remove(t: String, w: String) { writableDatabase.delete(t, "key=?", arrayOf(Text.normalize(w))); reload(t, if (t == "history") history else favourites) }
    fun clear(t: String) { writableDatabase.delete(t, null, null); reload(t, if (t == "history") history else favourites) }
}
