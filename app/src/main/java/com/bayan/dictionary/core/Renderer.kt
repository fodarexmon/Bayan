package com.bayan.dictionary.core

/** Turns the content types StarDict allows into coloured HTML that the app's stylesheet understands. */
class Renderer(private val dictId: String, private val res: (String) -> String?) {

    fun render(parts: List<Part>): String = parts.joinToString("") { p ->
        when (p.type) {
            'h' -> if (TAG.containsMatchIn(p.text)) html(p.text) else text(unescape(p.text))
            'g' -> pango(p.text)
            'x' -> xdxf(p.text)
            't' -> "<p class=\"x-phon\">/${esc(p.text.trim().trim('/', '[', ']'))}/</p>"
            'y' -> "<p class=\"x-phon\">${esc(p.text)}</p>"
            'k' -> xdxf(p.text)
            'r' -> resources(p.text)
            'W', 'P', 'X' -> ""
            else -> text(p.text)
        }
    }

    // ---- plain text: recognise the parts of the article and colour them ----

    fun text(raw: String): String {
        val out = StringBuilder("<div class=\"x-text\">")
        for (l in raw.replace("\r", "").split('\n')) {
            val line = l.trim(); if (line.isEmpty()) continue
            val ar = Text.hasArabic(line) && !Text.hasLatin(line.take(12))
            val d = if (ar) " dir=\"rtl\"" else ""
            val c = line[0]
            val phon = PHON.find(line); val pos = POS.find(line); val num = NUM.find(line)
            out.append(when {
                phon != null -> "<p class=\"x-phon\">${esc(phon.value.trimStart('*'))}</p>" +
                    line.substring(phon.range.last + 1).trim().let { if (it.isEmpty()) "" else text(it) }
                c == '@' -> "<p class=\"x-phon\">${esc(line.drop(1))}</p>"
                c == '*' && line.length > 1 && line[1] != '*' -> "<p$d><i class=\"x-pos\">${esc(line.drop(1).trim())}</i></p>"
                c == '=' && line.length > 2 -> line.drop(1).split('+', limit = 2).let { e ->
                    "<q class=\"x-ex\">${esc(e[0].trim())}${if (e.size > 1) "<span class=\"x-gl\"> ${esc(e[1].trim())}</span>" else ""}</q>" }
                c == '!' && line.length > 2 -> "<p$d><b class=\"x-hw\">${esc(line.drop(1).trim())}</b></p>"
                REL.containsMatchIn(line) -> REL.find(line)!!.let { m ->
                    val cls = if (m.value.lowercase().startsWith("ant") || m.value.startsWith("ضد") || m.value.startsWith("أضداد")) "x-ant" else "x-syn"
                    "<div class=\"$cls\"$d>${links(line.substring(m.range.last + 1))}</div>" }
                pos != null -> "<p$d><i class=\"x-pos\">${esc(pos.groupValues[1])}</i> ${inline(line.substring(pos.range.last + 1).trim())}</p>"
                num != null -> "<p class=\"x-num\"$d><b>${esc(num.groupValues[1])}</b> ${inline(line.substring(num.range.last + 1).trim())}</p>"
                c in "•–—→♦▪■►◊" -> "<q class=\"x-ex\"$d>${inline(line.drop(1).trim())}</q>"
                c == '-' && line.length > 1 -> "<p class=\"x-num\"$d><b>•</b> ${inline(line.drop(1).trim())}</p>"
                else -> "<p$d>${inline(line)}</p>"
            })
        }
        return out.append("</div>").toString()
    }

    private fun inline(s: String): String {
        var h = esc(s)
        h = QURAN.replace(h) { "<span class=\"x-quran\">${it.value}</span>" }
        h = IPA.replace(h) { "<span class=\"x-phon\">${it.value}</span>" }
        h = BRACES.replace(h) { "<a href=\"bword://${it.groupValues[1]}\">${it.groupValues[1]}</a>" }
        h = PAREN.replace(h) { "<i class=\"x-lab\">${it.value}</i>" }
        h = QUOTE.replace(h) { "<q class=\"x-ex\">${it.groupValues[1]}</q>" }
        return h
    }

    private fun links(s: String) = s.split(Regex("(?<=[,،;])")).joinToString("") { w ->
        val t = w.trim().trimEnd(',', '،', ';', '.').trim()
        if (t.isEmpty() || t.length > 60) esc(w) else "<a href=\"bword://${attr(t)}\">${esc(t)}</a>" + (if (w.trim() != t) "، ".takeIf { Text.hasArabic(t) } ?: ", " else "")
    }

    // ---- HTML ----

    fun html(raw: String): String {
        var h = SCRIPT.replace(raw, ""); h = HANDLER.replace(h, "")
        h = LINKCSS.replace(h) { m ->
            HREF.find(m.value)?.groupValues?.get(2)?.let { res(it.substringAfterLast("://")) }?.let { "<style>${scope(it)}</style>" } ?: ""
        }
        h = STYLE.replace(h) { if (it.value.contains("#d-$dictId")) it.value else "<style>${scope(it.groupValues[1])}</style>" }
        h = DOC.replace(h, "")
        h = SRC.replace(h) { "${it.groupValues[1]}=\"${resUrl(it.groupValues[3])}\"" }
        h = HREF.replace(h) { "href=\"${href(it.groupValues[2])}\"" }
        // Files that carry no styling of their own still get the app's colours.
        val plain = !COLORED.containsMatchIn(h)
        if (plain) h = LEADPOS.replace(h) { "${it.groupValues[1]}<i class=\"x-pos\">${it.groupValues[3]}</i>" }
        if (!BLOCK.containsMatchIn(h)) h = h.trim().replace("\n", "<br>")
        return "<div class=\"${if (plain) "x-auto" else "x-html"}\">$h</div>"
    }

    private fun resUrl(u: String) = if (u.startsWith("data:") || u.startsWith("http")) u
        else "https://$HOST/res/$dictId/" + java.net.URLEncoder.encode(u.removePrefix("file://").trimStart('/', '.').substringAfter("://"), "UTF-8").replace("+", "%20").replace("%2F", "/")

    private fun href(u: String): String = when {
        u.startsWith("bword://") || u.startsWith("#") || u.startsWith("http") || u.startsWith("mailto:") -> u
        u.startsWith("entry://") || u.startsWith("dict://") || u.startsWith("d:") || u.startsWith("x-dictionary:") ->
            "bword://" + u.removePrefix("x-dictionary:").removePrefix("d:").substringAfter("://")
        AUDIO.containsMatchIn(u) -> "sound://$dictId/" + u.substringAfter("://")
        u.startsWith("sound://") -> "sound://$dictId/" + u.removePrefix("sound://")
        u.contains(':') -> u
        else -> "bword://$u"
    }

    /** Keeps one dictionary's stylesheet from restyling the other dictionaries on the page. */
    fun scope(css: String): String {
        val s = css.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("@(import|charset)[^;]*;"), "")
        val out = StringBuilder(); var i = 0
        while (i < s.length) {
            val open = s.indexOf('{', i); if (open < 0) break
            val sel = s.substring(i, open).trim()
            var depth = 1; var j = open + 1
            while (j < s.length && depth > 0) { if (s[j] == '{') depth++ else if (s[j] == '}') depth--; j++ }
            val body = s.substring(open + 1, if (depth == 0) j - 1 else j)
            if (sel.startsWith("@media") || sel.startsWith("@supports")) out.append(sel).append('{').append(scope(body)).append('}')
            else if (sel.startsWith("@")) out.append(sel).append('{').append(body).append('}')
            else out.append(sel.split(',').joinToString(",") { q ->
                val t = q.trim(); if (t == "body" || t == "html" || t == ":root") "#d-$dictId .art" else "#d-$dictId .art ${t.removePrefix("body ").removePrefix("html ")}"
            }).append('{').append(body).append('}')
            i = j
        }
        return out.toString().replace("</", "")
    }

    // ---- XDXF ----

    fun xdxf(raw: String): String {
        var h = SCRIPT.replace(raw, ""); h = HANDLER.replace(h, "")
        val visual = !h.contains("<def")
        h = Regex("<c c=\"([^\"]*)\"[^>]*>").replace(h) { "<span style=\"color:${attr(it.groupValues[1])}\">" }.replace("<c>", "<span class=\"x-def\">").replace("</c>", "</span>")
        h = Regex("<(kref|iref)(?:[^>]*?(?:k|href)=\"([^\"]*)\")?[^>]*>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL).replace(h) {
            val t = it.groupValues[2].ifEmpty { it.groupValues[3].replace(ANYTAG, "") }
            if (it.groupValues[1] == "kref") "<a href=\"bword://${attr(unescape(t))}\">${it.groupValues[3]}</a>" else "<a href=\"${attr(t)}\">${it.groupValues[3]}</a>"
        }
        h = Regex("<rref[^>]*?(?:lctn=\"([^\"]*)\")?[^>]*>(.*?)</rref>", RegexOption.DOT_MATCHES_ALL).replace(h) { resource(it.groupValues[2].trim().ifEmpty { it.groupValues[1] }) }
        for ((from, to, tag) in XTAGS) h = Regex("<$from(?:\\s[^>]*)?>").replace(h, "<$tag class=\"$to\">").replace("</$from>", "</$tag>")
        h = Regex("</?(ar|lexicon|articles)(\\s[^>]*)?>").replace(h, "")
        if (visual) h = h.trim().replace("\n", "<br>")
        return "<div class=\"x-xdxf\">$h</div>"
    }

    // ---- Pango ----

    private fun pango(raw: String): String {
        var h = SCRIPT.replace(raw, "")
        h = Regex("<span([^>]*)>").replace(h) { m ->
            val st = ATTR.findAll(m.groupValues[1]).mapNotNull { a ->
                val v = attr(a.groupValues[2])
                when (a.groupValues[1]) {
                    "foreground", "fgcolor", "color" -> "color:$v"
                    "background", "bgcolor" -> "background:$v"
                    "weight", "font_weight" -> "font-weight:$v"
                    "style", "font_style" -> "font-style:$v"
                    "size", "font_size" -> if (v.toIntOrNull() != null) "font-size:${v.toInt() / 1024 / 11.0}em" else "font-size:$v"
                    "underline" -> if (v == "none") null else "text-decoration:underline"
                    else -> null
                }
            }.joinToString(";")
            "<span style=\"$st\">"
        }
        h = h.replace("<tt>", "<span class=\"x-phon\">").replace("</tt>", "</span>")
        return "<div class=\"${if (h.contains("color:")) "x-html" else "x-auto"}\">${h.trim().replace("\n", "<br>")}</div>"
    }

    private fun resources(s: String) = s.lines().joinToString("") { l ->
        val f = l.substringAfter(':', "").trim(); if (f.isEmpty()) "" else resource(f)
    }
    private fun resource(f: String) = if (AUDIO.containsMatchIn(f)) "<a class=\"x-snd\" href=\"sound://$dictId/${attr(f)}\">🔊</a> "
        else if (Regex("\\.(png|jpe?g|gif|bmp|webp|svg)$", RegexOption.IGNORE_CASE).containsMatchIn(f)) "<img src=\"${resUrl(f)}\">" else esc(f)

    companion object {
        const val HOST = "bayan.local"
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun attr(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
        private val I = RegexOption.IGNORE_CASE; private val S = RegexOption.DOT_MATCHES_ALL
        private val TAG = Regex("<[a-zA-Z/!][^>]*>")
        private val ANYTAG = Regex("<[^>]*>")
        private val SCRIPT = Regex("<(script|iframe|object|embed)\\b.*?</\\1\\s*>|<(script|iframe|object|embed|meta|base)\\b[^>]*>", setOf(I, S))
        private val HANDLER = Regex("\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", I)
        private val LINKCSS = Regex("<link\\b[^>]*>", I)
        private val STYLE = Regex("<style\\b[^>]*>(.*?)</style>", setOf(I, S))
        private val DOC = Regex("</?(html|head|body|!doctype|title)\\b[^>]*>", I)
        private val SRC = Regex("\\b(src)\\s*=\\s*([\"'])(.*?)\\2", I)
        private val HREF = Regex("\\bhref\\s*=\\s*([\"'])(.*?)\\1", I)
        private val ATTR = Regex("(\\w+)\\s*=\\s*[\"']([^\"']*)[\"']")
        private val COLORED = Regex("class\\s*=|color\\s*[:=]|<style", I)
        private val BLOCK = Regex("<(br|p|div|li|table|dl|blockquote|h\\d)\\b", I)
        private val AUDIO = Regex("\\.(mp3|wav|ogg|spx|aac|m4a|opus)$", I)
        private const val POSWORDS = "noun|verb|adjective|adverb|pronoun|preposition|conjunction|interjection|determiner|article|phrasal verb|idiom|abbreviation|prefix|suffix|transitive verb|intransitive verb|plural noun|modal verb"
        private const val POSABBR = "n|v|vt|vi|v\\.t|v\\.i|a|adj|adv|prep|conj|pron|num|int|interj|abbr|art|aux|pl|n\\.pl|phr|det"
        private const val POSAR = "اسم|فعل|صفة|حرف|ظرف|حال|ضمير|مصدر"
        private val POS = Regex("^((?:$POSWORDS)\\b|(?:$POSABBR)\\.(?=\\s|$|[\\u0600-\\u06FF])|\\((?:$POSAR)\\)|(?:$POSAR)(?=\\s*[:：]))[:\\s]*", I)
        private val LEADPOS = Regex("(^|<br\\s*/?>|<p>|<div>|<li>)\\s*(<(?:i|b|em|strong)>)?\\s*((?:$POSWORDS)|(?:$POSABBR)\\.)(?=\\s|<|$)(?:</(?:i|b|em|strong)>)?", I)
        private val PHON = Regex("^\\*?(\\[[^\\]\\d]{1,60}\\]|/[^/\\d]{1,60}/)(?=\\s|$)")
        private val NUM = Regex("^(\\(?\\d{1,2}[.)]|\\(?[a-hA-H][)]|[IVX]{1,4}\\.|[\\u0660-\\u0669]{1,2}[.\\-)])\\s+")
        private val REL = Regex("^(syn(onyms?|s)?|ant(onyms?|s)?|see also|مرادفات?|مرادف|ضد|أضداد)\\s*[:.]\\s*", I)
        private val IPA = Regex("(?<![\\w<])/[^/\\s<][^/<]{0,40}[ˈˌəɪʊæɑɔɛʌθðʃʒŋɜː][^/<]{0,40}/(?!\\w)")
        private val PAREN = Regex("\\([^()]{2,80}\\)")
        private val BRACES = Regex("\\{([^{}]{1,60})\\}(?![\\u0600-\\u06FF ]*\\[)")
        private val QUOTE = Regex("(?:\"|“|&quot;)([^\"“”<>]{8,300})(?:\"|”|&quot;)")
        private val QURAN = Regex("﴿[^﴾]{2,900}﴾")
        private val XTAGS = listOf(
            Triple("k", "x-hw", "b"), Triple("def", "x-num2", "div"), Triple("dtrn", "x-def", "span"), Triple("ex_orig", "x-exo", "span"), Triple("ex_tran", "x-gl", "span"),
            Triple("ex", "x-ex", "span"), Triple("co", "x-lab", "i"), Triple("tr", "x-phon", "span"), Triple("abr", "x-pos", "i"), Triple("abbr", "x-pos", "i"),
            Triple("gr", "x-pos", "i"), Triple("pos", "x-pos", "i"), Triple("opt", "x-lab", "i"), Triple("deftext", "x-def", "span"), Triple("sr", "x-syn", "div"), Triple("etm", "x-gl", "div"))
    }
}
