package com.bayan.dictionary.core

import java.io.InputStream

/** One reading of a word: its root and how the word leads to it. */
class RootReading(val root: String, val score: Double, val steps: List<String>, val pattern: String?, val base: String?) {
    /** The way roots are written in books: و ع د */
    val spaced get() = root.toList().joinToString(" ")
}
class RootAnalysis(val word: String, val readings: List<RootReading>, val particle: Boolean, val foreign: Boolean)

/**
 * Finds the root of an Arabic word. A word is split into every prefix + stem + suffix the lexicon allows; each
 * stem leads to a dictionary form and its root, and the readings are ordered from likely to unlikely.
 * The data comes from tools/build_roots.py.
 */
class Roots(input: InputStream) {
    private class Affix(val plain: String, val cat: Int, val count: Int, val pieces: List<Pair<String, String>>)
    private class Root(val text: String, val prior: Double, val old: Boolean)
    private class Lemma(val voc: String, val roots: IntArray, val kind: Char)
    private class Stem(val plain: String, val voc: String, val cat: Int, val lemma: Int, val cut: DoubleArray)

    private val prefixes = HashMap<String, MutableList<Affix>>(); private val suffixes = HashMap<String, MutableList<Affix>>()
    private val ab = HashSet<Int>(); private val ac = HashSet<Int>(); private val bc = HashSet<Int>(); private val tools = HashSet<Int>()
    private val roots = ArrayList<Root>(); private val byRoot = HashMap<String, Int>(); private val lemmas = ArrayList<Lemma>()
    // Stems stay as one block of bytes with line offsets: 80,000 small objects would cost far more memory.
    private val stems: ByteArray; private val lines: IntArray

    init {
        val all = input.use { it.readBytes() }; var p = 0
        fun line(): String { val s = p; while (all[p] != 10.toByte()) p++; return String(all, s, p++ - s, Charsets.UTF_8) }
        fun section(each: (List<String>) -> Unit) { repeat(line().substringAfter(' ').toInt()) { each(line().split('\t')) } }
        fun affix(m: HashMap<String, MutableList<Affix>>) = section { f -> m.getOrPut(f[0]) { ArrayList(2) } += Affix(f[1], f[2].toInt(), f[3].toInt(),
            if (f[4].isEmpty()) emptyList() else f[4].split('+').map { it.substringBefore('=') to it.substringAfter('=') }) }
        fun pairs(s: HashSet<Int>) = section { f -> val (a, b) = f[0].split(' '); s += a.toInt() * 1000 + b.toInt() }
        affix(prefixes); affix(suffixes); pairs(ab); pairs(ac); pairs(bc); section { f -> tools += f[0].toInt() }
        section { f -> byRoot[f[0]] = roots.size; roots += Root(f[0], f[1].toInt() / 100.0, f[2] == "1") }
        section { f -> lemmas += Lemma(f[0], if (f[1].isEmpty()) IntArray(0) else f[1].split(',').map { it.toInt() }.toIntArray(), f[2][0]) }
        val n = line().substringAfter(' ').toInt(); lines = IntArray(n + 1); val base = p
        for (i in 0 until n) { lines[i] = p - base; while (all[p] != 10.toByte()) p++; p++ }
        lines[n] = p - base; stems = all.copyOfRange(base, p)
    }

    private fun compare(i: Int, q: ByteArray): Int {
        var a = lines[i]; var k = 0
        while (true) {
            val x = stems[a].toInt() and 255; val end = x == 9
            if (k == q.size) return if (end) 0 else 1
            if (end) return -1
            val d = x - (q[k].toInt() and 255); if (d != 0) return d
            a++; k++
        }
    }
    private fun stems(key: String): List<Stem> {
        val q = key.toByteArray(); var a = 0; var b = lines.size - 1
        while (a < b) { val m = (a + b) ushr 1; if (compare(m, q) < 0) a = m + 1 else b = m }
        val out = ArrayList<Stem>()
        while (a < lines.size - 1 && compare(a, q) == 0) {
            val f = String(stems, lines[a], lines[a + 1] - lines[a] - 1, Charsets.UTF_8).split('\t')
            out += Stem(f[1], f[2], f[3].toInt(), f[4].toInt(), f[5].split(',').map { it.toInt() / 10.0 }.toDoubleArray()); a++
        }
        return out
    }

    private class Best(val score: Double, val stem: Stem?, val pre: Affix?, val suf: Affix?)

    fun analyse(input: String): RootAnalysis {
        val word = input.trim().split(Regex("[\\s،؛,.!؟?:]+")).firstOrNull { Text.hasArabic(it) }.orEmpty()
        val raw = Text.stripTashkeel(word); if (raw.isEmpty()) return RootAnalysis(word, emptyList(), false, false)
        val r = analyse(raw, false)
        return RootAnalysis(word, r.first.entries.sortedBy { it.value.score }.take(5).map { (root, b) -> explain(root, b) }, r.second, r.third)
    }

    private fun analyse(raw: String, inner: Boolean): Triple<Map<String, Best>, Boolean, Boolean> {
        val n = Text.normalize(raw); val best = HashMap<String, Best>(); var particle = false; var foreign = false
        fun offer(r: String, b: Best) { val o = best[r]; if (o == null || b.score < o.score) best[r] = b }
        fun scan(strict: Boolean): Boolean {
            var any = false
            for (i in 0 until minOf(if (strict) 5 else 6, n.length)) {
                val ps = prefixes[n.substring(0, i)] ?: continue
                for (j in n.length downTo maxOf(i, n.length - 7) + 1) {
                    if (!strict && j - i < 2) continue
                    val ss = suffixes[n.substring(j)] ?: continue
                    for (st in stems(n.substring(i, j))) {
                        val lem = lemmas[st.lemma]
                        for (pr in if (strict) ps else ps.take(1)) {
                            if (strict && pr.cat * 1000 + st.cat !in ab) continue
                            for (su in if (strict) ss else ss.take(1)) {
                                if (strict && (st.cat * 1000 + su.cat !in bc || pr.cat * 1000 + su.cat !in ac)) continue
                                if (st.cat in tools) { if (strict) { particle = true; any = true }; continue }
                                any = true
                                if (lem.roots.isEmpty()) { foreign = true; continue }
                                val exact = if (strict) pr.plain + st.plain + su.plain == raw else raw.startsWith(st.plain, i)
                                val sc = (if (strict) 0.0 else 2.0) + (if (exact) 0.0 else 2.6) + pr.count * .7 + su.count * .56 + (pr.plain.length + su.plain.length) * .12
                                lem.roots.forEachIndexed { k, id -> val t = roots[id]
                                    offer(t.text, Best(sc + k * .6 - t.prior * 1.2 + if (su.plain.isEmpty()) st.cut.getOrElse(k) { 0.0 } else 0.0, st, pr, su)) }
                            }
                        }
                    }
                }
            }
            return any
        }
        if (!scan(true)) {
            if (!inner && raw.length > 3 && raw[0] == 'أ') analyse(raw.drop(1), true).let { if (it.first.isNotEmpty()) return it }
            if (!inner && raw.length > 4 && raw.startsWith("يا")) analyse(raw.drop(2), true).let { if (it.first.isNotEmpty()) return it }
            scan(false)
        }
        // Commands of weak verbs keep only two letters, or one: قف، قم، بع، ع
        val z = if (n.length == 3 && (n[0] == 'و' || n[0] == 'ف')) n.drop(1) else n
        if (z.length == 2) for (r in listOf("و$z", "${z[0]}و${z[1]}", "${z[0]}ي${z[1]}", z + "ي")) {
            val t = byRoot[r]?.let { roots[it] } ?: continue
            offer(r, Best(2.6 + (if (z != n) 2 else 0) - t.prior * 1.2, null, null, null))
        }
        ONE[n]?.let { offer(it, Best(1.0, null, null, null)) }
        if (best.isEmpty() && !particle && !foreign) for (i in 0 until minOf(6, n.length)) {
            if (n.substring(0, i) !in prefixes) continue
            for (j in n.length downTo maxOf(i + 2, n.length - 6) + 1) {
                if (n.substring(j) !in suffixes) continue
                for (r in shape(n.substring(i, j))) offer(r, Best(5 + (i + n.length - j) * .4 - roots[byRoot[r]!!].prior * 1.2, null, null, null))
            }
        }
        return Triple(best, particle, foreign)
    }

    private fun shape(t: String): List<String> = PATTERNS.mapNotNull { p ->
        if (p.length != t.length) return@mapNotNull null
        val r = StringBuilder()
        for (k in p.indices) if (p[k] in "فعل") r.append(if (t[k] == 'ا') 'ء' else t[k]) else if (p[k] != t[k]) return@mapNotNull null
        r.toString().takeIf { r.length in 3..4 && it in byRoot }
    }

    // ---- explaining ----

    private fun explain(root: String, b: Best): RootReading {
        val shown = root.replace('ء', 'أ'); val steps = ArrayList<String>()
        val st = b.stem ?: return RootReading(shown, b.score, steps, null, null)
        val lem = lemmas[st.lemma]
        fun list(l: List<Pair<String, String>>) = l.joinToString(" ثم ") { (a, w) -> "«$a»" + if (w.isEmpty()) "" else " ($w)" }
        if (b.pre!!.pieces.isNotEmpty()) steps += "نحذف من الأول: " + list(b.pre.pieces)
        // The feminine ending belongs to the dictionary form itself in words such as مدرسة.
        val own = lem.voc.contains('ة'); val tail = b.suf!!.pieces.filterNot { own && it.first in listOf("ة", "ت") }
        if (tail.isNotEmpty()) steps += "نحذف من الآخر: " + list(tail)
        if (Text.stripTashkeel(lem.voc).let { it != st.plain && it != st.plain + "ة" }) steps += (if (lem.kind == '1') "نرد الفعل إلى الماضي: " else "نرد الكلمة إلى أصلها: ") + "«${lem.voc}»"
        val flat = flatten(lem.voc); val a = align(root, flat)
        var pattern: String? = null
        if (a != null) {
            val used = a.at.filter { it >= 0 }.toSet()
            root.forEachIndexed { i, r ->
                val at = a.at[i]; val name = if (r == 'ء') "الهمزة" else "«$r»"
                if (at < 0) steps += "$name محذوفة، فنعيدها"
                else if (flat[at] != r) steps += "«${flat[at]}» أصلها ${if (r == 'ء') "همزة" else "«$r»"}"
            }
            if (root.length == 3 && root[1] == root[2] && a.at[2] == a.at[1] + 1) steps += "نفك الحرف المشدد: ${root[1]} ${root[2]}"
            val extra = flat.indices.filter { it !in used }.map { if (own && it == flat.lastIndex) 'ة' else flat[it] }
            if (extra.isNotEmpty()) steps += "نحذف حروف الزيادة: " + extra.joinToString("، ") { if (it == 'ء') "الهمزة" else "$it" }
            if (a.at.indices.all { a.at[it] >= 0 && flat[a.at[it]] == root[it] } && root[1] != root.getOrNull(2) && root.drop(1).none { it in "وي" }) pattern = pattern(lem.voc, a.at, root)
        }
        return RootReading(shown, b.score, steps, pattern, lem.voc)
    }

    /** The word's pattern (wazn): its root letters replaced by ف ع ل. */
    private fun pattern(voc: String, at: IntArray, root: String): String {
        val o = StringBuilder(); var k = -1; val names = if (root.length == 4) "فعلل" else "فعل"
        for (c in voc) {
            if (c == '\u0651') { k++; o.append(c); continue }
            if (c in '\u064B'..'\u0652' || c == '\u0670') { o.append(c); continue }
            if (c == 'آ') return ""
            k++; val i = at.indexOf(k)
            o.append(if (i in names.indices) names[i] else if ((c == 'ط' || c == 'د') && at.any { it == k - 1 }) 'ت' else c)
        }
        return o.toString()
    }

    private class Alignment(val cost: Double, val at: IntArray)

    private fun align(root: String, w: String): Alignment? {
        val n = root.length; val m = w.length; val memo = HashMap<Int, Pair<Double, List<Int>>>(); val inf = 99.0
        fun extra(j: Int): Double { val c = w[j]
            return when {
                c in "سءلتمونيها" -> .1
                c == 'ط' && j > 0 && w[j - 1] in "صضطظ" -> .1
                c == 'د' && j > 0 && w[j - 1] in "زذد" -> .1
                j > 0 && w[j - 1] == c || j + 1 < m && w[j + 1] == c -> .1
                j > 1 && w[j - 2] == c && w[j - 1] == 'ا' -> .15
                else -> inf
            } }
        fun sub(i: Int, j: Int): Double { val a = root[i]; val c = w[j]; val weak = "اوي"; val next = j + 1 < m && w[j + 1] == c
            return when {
                a == c -> 0.0
                a in "وي" && c == 'ت' && i == 0 && j <= 2 && next -> .8 // اتصل from وصل
                a in "وي" && c == 'ء' && i == n - 1 && j == m - 1 && w[j - 1] == 'ا' -> .8 // سماء from سمو
                a in weak && c in weak -> 1.0
                a in "وي" && c == 'ء' -> 1.2
                a == 'ء' && c in weak -> 1.1
                a in "وي" && c == 'ت' && j <= 2 -> if (next || j > 0 && w[j - 1] == 'ت') 1.0 else 1.6
                a == 'ء' && c == 'ت' && j <= 2 && next -> 1.6
                a in "ذثظطدصضز" && c in "دتطظ" && j <= 2 && next -> 1.5
                else -> inf
            } }
        fun f(i: Int, j: Int): Pair<Double, List<Int>> = memo[i * 64 + j] ?: run {
            var best: Pair<Double, List<Int>> = inf to emptyList()
            if (i == n) { val t = (j until m).sumOf(::extra); if (t < inf) best = t to emptyList() }
            else {
                if (j < m) {
                    val s = sub(i, j); if (s < inf) f(i + 1, j + 1).let { if (s + it.first < best.first) best = s + it.first to listOf(j) + it.second }
                    val e = extra(j); if (e < inf) f(i, j + 1).let { if (e + it.first < best.first) best = e + it.first to it.second }
                }
                if (root[i] in "ويء") f(i + 1, j).let { if (2 + it.first < best.first) best = 2 + it.first to listOf(-1) + it.second }
            }
            best.also { memo[i * 64 + j] = it }
        }
        if (m > 60) return null
        return f(0, 0).takeIf { it.first < 20 }?.let { Alignment(it.first, it.second.toIntArray()) }
    }

    companion object {
        private val ONE = mapOf("ع" to "وعي", "ق" to "وقي", "ف" to "وفي", "ر" to "رءي", "ش" to "وشي")
        private val PATTERNS = ("فعل فاعل فعال فعول فعيل فعلل افعل تفعل تفاعل انفعل افتعل استفعل فوعل تفعيل افعال انفعال افتعال افعلال استفعال مفعول مفعل مفاعل مفاعيل منفعل مفتعل مستفعل متفعل متفاعل " +
            "مفعال فعلان فعائل فواعل فعاليل افاعل افاعيل يفتعل يستفعل ينفعل يتفعل يتفاعل اتفعل نفتعل تفتعل تنفعل تستفعل نستفعل فاعول فعاله تفعله فعله تفعال").split(' ')

        /** Letters only, a doubled letter written twice, every hamza alike. */
        private fun flatten(v: String): String {
            val o = StringBuilder()
            for (c in v) when {
                c == '\u0651' -> if (o.isNotEmpty()) o.append(o.last())
                c in '\u064B'..'\u0652' || c == '\u0670' || c == '\u0640' -> Unit
                c == 'آ' -> o.append("ءا")
                else -> o.append(when (c) { 'أ', 'إ', 'ؤ', 'ئ' -> 'ء'; 'ى', 'ٱ' -> 'ا'; 'ة' -> 'ه'; else -> c })
            }
            return o.toString()
        }

        /** Normalised spellings under which dictionaries may list a root: عدد is also عد, and دعو also دعا or دعي. */
        fun keys(root: String): List<String> {
            val r = Text.normalize(root.replace('ء', 'أ')); val o = linkedSetOf(r)
            if (r.length == 3 && r[1] == r[2]) o += r.dropLast(1)
            if (r.length >= 3 && root.last() in "وي") for (c in "ويا") o += r.dropLast(1) + c
            if (root.last() in "أء") o += r.dropLast(1) + "ء"
            if (root.length == 3 && root[1] in "أء") o += "${r[0]}ي${r[2]}"
            return o.toList()
        }
    }
}
