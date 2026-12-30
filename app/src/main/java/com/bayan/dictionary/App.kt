package com.bayan.dictionary

import android.app.Application
import android.content.Context
import com.bayan.dictionary.data.*
import com.bayan.dictionary.popup.Pin
import kotlinx.coroutines.*

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: Settings; private set
    lateinit var library: Library; private set
    lateinit var catalog: Catalog; private set
    lateinit var store: Store; private set
    /** Word to root; about a second to load, so first touched from a background thread. */
    val roots by lazy { com.bayan.dictionary.core.Roots(assets.open("roots.txt")) }
    val speaker by lazy { Speaker(this) }

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this); library = Library(this) { roots }; store = Store(this); catalog = Catalog(this, library, settings, scope)
        // From an install that was interrupted; listed now, before a new one can start.
        val leftovers = cacheDir.listFiles()?.filter { it.name.startsWith("install-") || it.name.startsWith("tmp-") }.orEmpty()
        scope.launch(Dispatchers.IO) {
            leftovers.forEach { it.deleteRecursively() }
            store.load()
            roots
        }
        if (settings.state.value.pinned) Pin.show(this)
    }
}

val Context.app get() = applicationContext as App
