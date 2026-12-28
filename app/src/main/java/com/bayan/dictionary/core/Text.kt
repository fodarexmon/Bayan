package com.bayan.dictionary.core

/** Folds spelling differences so that a word is found however it is typed. */
object Text {
    fun isArabic(c: Char) = c in '\u0621'..'\u064A' || c in '\u0671'..'\u06D3' || c in '\uFB50'..'\uFEFC'
    fun hasArabic(s: String) = s.any(::isArabic)
    fun hasLatin(s: String) = s.any { it.isLetter() && it.code < 0x250 }
    private fun isArabicMark(c: Char) =
        c in '\u064B'..'\u065F' || c == '\u0670' || c in '\u0610'..'\u061A' || c in '\u06D6'..'\u06ED' || c == '\u0640'

    fun stripTashkeel(s: String) = s.filterNot(::isArabicMark)

    fun normalize(input: String): String {
        var s = input
        // Only unusual characters need the slow Unicode path.
        if (s.any { it.code in 0xC0..0x24F || it.code in 0x300..0x36F || it.code in 0x1E00..0x1EFF || it.code >= 0xFB00 })
            s = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD)
        val b = StringBuilder(s.length)
        var space = false
        for (ch in s) {
            if (isArabicMark(ch) || ch == '\u0300' || Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
            val c = when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى', 'ئ', 'ی' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ک' -> 'ك'
                else -> if (ch < '\u0080') { if (ch in 'A'..'Z') ch + 32 else ch } else ch.lowercaseChar()
            }
            if (c.isLetterOrDigit()) {
                if (space && b.isNotEmpty()) b.append(' ')
                space = false
                b.append(c)
            } else if (c != '\'' && c != '’') space = true
        }
        return if (b.isEmpty()) input.trim().lowercase() else b.toString()
    }

    private val PREFIXES = listOf("ال", "وال", "بال", "فال", "كال", "لل", "ولل", "و", "ف", "ب", "ل", "ك", "س", "وس", "ي", "ت", "ن")
    private val SUFFIXES = listOf("ه", "ها", "هم", "هن", "كم", "نا", "ي", "ك", "ات", "ون", "ين", "ان", "وا", "ت", "تم", "ني", "يه", "تين", "تان", "هما", "ا")

    /** Simpler forms to try when the exact word is not a headword, most likely first. [n] is normalised. */
    fun stems(n: String): List<String> {
        val out = LinkedHashSet<String>()
        if (n.length < 3) return emptyList()
        if (hasArabic(n)) {
            val min = 3
            fun add(s: String) { if (s.length >= min && s != n) out += s }
            for (p in PREFIXES) if (n.startsWith(p)) { val r = n.drop(p.length); if (p.length > 1) add(r) }
            val bases = listOf(n) + out.toList()
            for (w in bases) for (s in SUFFIXES.sortedByDescending { it.length }) if (w.endsWith(s)) {
                val r = w.dropLast(s.length)
                if (s == "ات") add(r + "ه")
                add(r)
                if (r.endsWith("ت")) add(r.dropLast(1) + "ه")
            }
            for (p in PREFIXES) if (p.length == 1 && n.startsWith(p)) {
                val r = n.drop(1); add(r)
                for (s in SUFFIXES) if (r.endsWith(s)) add(r.dropLast(s.length))
            }
        } else {
            fun add(s: String) { if (s.length >= 2 && s != n) out += s }
            fun undouble(s: String) { if (s.length > 2 && s[s.length - 1] == s[s.length - 2]) add(s.dropLast(1)) }
            if (n.endsWith("ies")) add(n.dropLast(3) + "y")
            if (n.endsWith("ied")) add(n.dropLast(3) + "y")
            if (n.endsWith("ier")) add(n.dropLast(3) + "y")
            if (n.endsWith("iest")) add(n.dropLast(4) + "y")
            if (n.endsWith("ily")) add(n.dropLast(3) + "y")
            if (n.endsWith("ves")) { add(n.dropLast(3) + "f"); add(n.dropLast(3) + "fe") }
            if (n.endsWith("s") && !n.endsWith("ss")) add(n.dropLast(1))
            if (n.endsWith("es")) add(n.dropLast(2))
            for (e in listOf("ing", "ed", "er", "est")) if (n.endsWith(e) && n.length > e.length + 1) {
                val r = n.dropLast(e.length); undouble(r); add(r + "e"); add(r)
            }
            if (n.endsWith("ly")) add(n.dropLast(2))
        }
        return out.toList()
    }

    /** Edit distance with swaps, giving up above [max]. */
    fun distance(a: String, b: String, max: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        var pp = IntArray(b.length + 1); var p = IntArray(b.length + 1) { it }; var c = IntArray(b.length + 1)
        for (i in 1..a.length) {
            c[0] = i; var best = i
            for (j in 1..b.length) {
                var v = minOf(p[j] + 1, c[j - 1] + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, pp[j - 2] + 1)
                c[j] = v; if (v < best) best = v
            }
            if (best > max) return max + 1
            val t = pp; pp = p; p = c; c = t
        }
        return p[b.length]
    }
}
