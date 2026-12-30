package com.bayan.dictionary.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.*
import com.bayan.dictionary.R
import com.bayan.dictionary.app
import com.bayan.dictionary.core.*
import com.bayan.dictionary.data.localized
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException

/** The WebView that shows results; shared by the main screen, the quick window and the floating window. */
@SuppressLint("SetJavaScriptEnabled")
class ResultView(context: Context) : WebView(context) {
    var onWord: (String) -> Unit = {}
    /** A word to find the root of, or word|root to choose one of its roots. */
    var onRoot: (String) -> Unit = { w -> context.startActivity(Intent(context, MainActivity::class.java).putExtra("root", w).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    private val app = context.app

    init {
        setBackgroundColor(0)
        settings.javaScriptEnabled = true
        settings.blockNetworkLoads = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        isVerticalScrollBarEnabled = true
        addJavascriptInterface(Bridge(), "Bayan")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean { open(r.url); return true }
            // Recent WebView versions also ask here about the result page itself, which arrives as a data: address.
            // It must be left alone: answering it like an unknown file replaces the page with an error.
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                if (r.isForMainFrame || r.url.scheme == "data") null else serve(r.url)
        }
    }

    inner class Bridge {
        @JavascriptInterface fun word(w: String) { post { onWord(w) } }
        @JavascriptInterface fun speak(w: String) { post { app.speaker.say(w) } }
    }

    private fun open(u: Uri) {
        val raw = u.toString()
        when (u.scheme) {
            "bword" -> onWord(Uri.decode(raw.substringAfter("://")).trimEnd('/').substringBefore('#'))
            "root" -> onRoot(Uri.decode(raw.substringAfter("://")).trimEnd('/'))
            "sound" -> { val p = Uri.decode(raw.substringAfter("://")); app.library.resource(p.substringBefore('/'), p.substringAfter('/'))?.let(app.speaker::play) ?: app.speaker.say(p.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ')) }
            "http", "https" -> if (u.host != Renderer.HOST) try { context.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }
    }

    private fun serve(u: Uri): WebResourceResponse {
        val s = u.pathSegments
        try {
            if (u.host == Renderer.HOST && s.size == 2 && s[0] == "fonts" && s[1].matches(Regex("[\\w-]+\\.ttf")))
                return WebResourceResponse("font/ttf", null, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), context.assets.open("fonts/${s[1]}"))
            if (u.host == Renderer.HOST && s.size > 2 && s[0] == "res") app.library.resource(s[1], s.drop(2).joinToString("/"))?.let {
                return WebResourceResponse(MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.extension.lowercase()) ?: "application/octet-stream", null, it.inputStream())
            }
        } catch (_: FileNotFoundException) { }
        return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    fun show(html: String) = loadDataWithBaseURL("https://${Renderer.HOST}/", html, "text/html", "utf-8", null)
}

/** Searches and builds the page. Call it off the main thread. */
class Found(val query: String, val html: String, val cards: List<Card>)

fun lookup(context: Context, query: String, direction: String?, dark: Boolean, compact: Boolean = false): Found {
    val app = context.app; val c = localized(context)
    val cards = app.library.search(query, direction)
    val notice = if (cards.isNotEmpty()) rootLine(app, c, query) else buildString {
        append(rootLine(app, c, query))
        append("<div class=\"none\"><b>${Renderer.esc(c.getString(R.string.not_found, query))}</b>")
        fun chips(title: Int, l: List<String>) = append("<div>${c.getString(title)}</div><div class=\"chips\">${l.joinToString("") { "<a href=\"bword://${Renderer.attr(it)}\">${Renderer.esc(it)}</a>" }}</div>")
        val words = query.trim().split(Regex("[\\s,،.;؛:!?؟]+")).filter { it.length > 1 }.distinct().take(20)
        val near = if (words.size > 1) emptyList() else app.library.similar(query, direction)
        if (words.size > 1) chips(R.string.try_words, words) else if (near.isNotEmpty()) chips(R.string.did_you_mean, near)
        else append(c.getString(R.string.more_dicts))
        append("</div>")
    }
    return Found(query, page(context, cards, dark, compact, notice), cards)
}

private fun page(context: Context, cards: List<Card>, dark: Boolean, compact: Boolean, notice: String): String {
    val c = localized(context); val p = context.app.settings.state.value
    val rtl = c.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    val style = PageStyle(dark, p.font, p.classicFont, rtl, p.tapWords, PALETTES[p.palette.coerceIn(PALETTES.indices)].hex, compact)
    return Page.build(cards, style, PageLabels(c.getString(R.string.lookup), "🔊", "", ""), notice)
}

private fun rootLine(app: com.bayan.dictionary.App, c: Context, query: String): String {
    val w = query.trim(); if (!Text.hasArabic(w) || w.contains(' ')) return ""
    val r = app.roots.analyse(w).readings.take(3); if (r.isEmpty()) return ""
    return "<a class=\"rl\" href=\"root://${Renderer.attr(w)}\">${c.getString(R.string.root)}: ${r.joinToString("، ") { "<b>${it.spaced}</b>" }}</a>"
}

/** The page of the root finder: the root, how the word leads to it, then its articles. */
fun lookupRoot(context: Context, word: String, chosen: String?, dark: Boolean): Found {
    val app = context.app; val c = localized(context); val e = Renderer::esc
    val a = app.roots.analyse(word); val r = a.readings.find { it.root == chosen } ?: a.readings.firstOrNull()
    val cards = r?.let { app.library.rootCards(it.root) }.orEmpty()
    val top = buildString {
        append("<section class=\"rt\" dir=\"rtl\">")
        if (a.readings.size > 1) append("<div class=\"chips\">${a.readings.joinToString("") { "<a${if (it === r) " class=\"on\"" else ""} href=\"root://${Renderer.attr(a.word + "|" + it.root)}\">${it.spaced}</a>" }}</div>")
        if (r != null) {
            append("<h1>${r.spaced}</h1><div class=\"meta\">")
            r.base?.let { append("<b>${e(it)}</b>") }; r.pattern?.takeIf { it.isNotEmpty() }?.let { append(" — ${c.getString(R.string.pattern)}: <b>${e(it)}</b>") }
            append("</div>")
            if (r.steps.isNotEmpty()) append("<ol>${r.steps.joinToString("") { "<li>${e(it)}</li>" }}</ol>")
        }
        val note = when { a.particle -> R.string.root_tool; r != null -> null; !Text.hasArabic(word) -> R.string.root_arabic; a.foreign -> R.string.root_foreign; else -> R.string.root_none }
        if (note != null) append("<p class=\"note\">${c.getString(note)}</p>")
        if (a.readings.size > 1) append("<p class=\"note\">${c.getString(R.string.root_many)}</p>")
        if (r != null && cards.isEmpty()) append("<p class=\"note\">${c.getString(R.string.root_no_article)}</p>")
        append("</section>")
    }
    return Found(word, page(context, cards, dark, false, top), cards)
}
