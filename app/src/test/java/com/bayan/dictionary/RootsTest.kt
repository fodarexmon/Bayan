package com.bayan.dictionary

import com.bayan.dictionary.core.Roots
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RootsTest {
    private val roots = Roots(File("src/main/assets/roots.txt").inputStream())
    private fun same(a: String, b: String): Boolean { fun c(s: String) = s.map { if (it in "أإؤئءا") 'ء' else if (it == 'ى') 'ي' else it }.joinToString("")
        val x = c(a); val y = c(b); return x == y || x.dropLast(1) == y.dropLast(1) && x.last() in "وي" && y.last() in "وي" }

    private fun measure(name: String, lines: List<String>): Pair<Double, Double> {
        var n = 0; var first = 0; var four = 0; val t = System.nanoTime(); val wrong = StringBuilder()
        for (l in lines) { val (w, r) = l.split(' '); if (r == "-") continue; n++
            val got = roots.analyse(w).readings.map { it.root }; val ok = r.split(',')
            if (got.isNotEmpty() && ok.any { same(got[0], it) }) first++ else wrong.append("$w=$got ")
            if (got.take(4).any { g -> ok.any { same(g, it) } }) four++ }
        println("$name: $n words, first ${first * 100.0 / n}%, in four ${four * 100.0 / n}%, ${(System.nanoTime() - t) / 1000 / n} us each"); if (n < 500) println(wrong)
        return first * 1.0 / n to four * 1.0 / n
    }

    @Test fun modernWords() { val (a, b) = measure("modern", javaClass.getResource("/modern-roots.txt")!!.readText().trim().lines()); assertTrue(a > .92 && b > .97) }
    @Test fun unseenWords() { System.getenv("ROOTS_TEST")?.let { measure("quran", File(it).readText().trim().lines()) } }
    @Test fun explains() {
        for (w in "استخراج اتصال ميعاد فسيكتبونها يعد قال اضطراب سماء آبار مؤسسة والمستشفيات قف محبوب مدرستهم ترجمة تلفزيون في برتقال مدينة ثقة".split(' ')) { val a = roots.analyse(w)
            println("$w  particle=${a.particle} foreign=${a.foreign}"); a.readings.take(2).forEach { println("   ${it.spaced} | ${it.base} | ${it.pattern} | ${it.steps}") } }
        assertTrue(roots.analyse("فسيكتبونها").readings[0].root == "كتب"); assertTrue(roots.analyse("في").particle); assertTrue(roots.analyse("تلفزيون").readings.isEmpty())
        assertTrue(roots.analyse("hello").readings.isEmpty() && roots.analyse("").readings.isEmpty())
    }
}
