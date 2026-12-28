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
    val app = context.app; val c = localized(context); val p = app.settings.state.value
    val cards = app.library.search(query, direction)
    val rtl = c.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    val style = PageStyle(dark, p.font, p.classicFont, rtl, p.tapWords, PALETTES[p.palette.coerceIn(PALETTES.indices)].hex, compact)
    val labels = PageLabels(c.getString(R.string.lookup), "🔊", "", "")
    val notice = if (cards.isNotEmpty()) "" else buildString {
        append("<div class=\"none\"><b>${Renderer.esc(c.getString(R.string.not_found, query))}</b>")
        fun chips(title: Int, l: List<String>) = append("<div>${c.getString(title)}</div><div class=\"chips\">${l.joinToString("") { "<a href=\"bword://${Renderer.attr(it)}\">${Renderer.esc(it)}</a>" }}</div>")
        val words = query.trim().split(Regex("[\\s,،.;؛:!?؟]+")).filter { it.length > 1 }.distinct().take(20)
        val near = if (words.size > 1) emptyList() else app.library.similar(query, direction)
        if (words.size > 1) chips(R.string.try_words, words) else if (near.isNotEmpty()) chips(R.string.did_you_mean, near)
        else append(c.getString(R.string.more_dicts))
        append("</div>")
    }
    return Found(query, Page.build(cards, style, labels, notice), cards)
}
