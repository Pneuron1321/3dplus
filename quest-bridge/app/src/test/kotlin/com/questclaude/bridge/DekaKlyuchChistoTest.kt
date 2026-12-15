package com.questclaude.bridge

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/**
 * 2.8.32 (жалоба 15.12: «на 97 % звук рваный»): мерили на стенде — без KEY LOCK дека чистая (ноты аккорда качаются 0,1 дБ),
 * с KEY LOCK аккорд «плавал» на 2–8 дБ (стык зёрен по грубой ненормированной похожести). Теперь похожесть нормированная,
 * по всему нахлёсту, с точной доводкой — держим ноты аккорда ровными (качание ≤ 2,5 дБ) и не тратим лишнего процессора.
 */
class DekaKlyuchChistoTest {
    private val rate = DekaZvuk.RATE
    private val noty = doubleArrayOf(220.0, 261.63, 329.63)

    private fun igrat(sk: Double, klyuch: Boolean, sek: Int): FloatArray {
        val n = rate * (sek + 4)
        val d = DekaZvuk("A"); val v = d.nachat("Am", 7, n.toLong())
        d.dopisat(v, ShortArray(2 * n) { i -> val t = (i / 2).toDouble() / rate; (noty.sumOf { sin(2 * PI * it * t) } / 3 * 12000).toInt().toShort() }, n)
        d.zakonchit(v)
        d.diapazon = 0.5f; d.temp = (sk - 1).toFloat(); d.klyuch = klyuch; d.pusk()
        val out = FloatArray(rate * sek); val l = FloatArray(1024); val r = FloatArray(1024); var o = 0
        while (o + 1024 <= out.size) { l.fill(0f); r.fill(0f); d.vzyat(1024, l, r, 1f, 1f); l.copyInto(out, o); o += 1024 }
        return out
    }

    /** Качание ноты [f], дБ: амплитуда (Гёрцель, окно 4096 с Ханном, шаг 256) — макс/мин после первой секунды. */
    private fun kachanie(x: FloatArray, f: Double): Double {
        val n = 4096; val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val k = 2 * cos(2 * PI * f / rate)
        val a = ArrayList<Double>()
        var o = rate
        while (o + n < x.size) {
            var s1 = 0.0; var s2 = 0.0
            for (i in 0 until n) { val s0 = x[o + i] * w[i] + k * s1 - s2; s2 = s1; s1 = s0 }
            a += sqrt(s1 * s1 + s2 * s2 - k * s1 * s2); o += 256
        }
        return 20 * log10(a.max() / a.min())
    }

    @Test fun akkordNePlavaet() {
        for (sk in doubleArrayOf(0.97, 0.9, 1.03, 1.2)) {
            val y = igrat(sk, true, 5)
            for (f in noty) { val q = kachanie(y, f); assertTrue("KEY LOCK ${sk}×: нота $f Гц качается на %.1f дБ".format(q), q <= 2.5) }
        }
        val y = igrat(0.97, false, 5)                                          // без KEY LOCK — винил, ноты ниже, ровные
        for (f in noty) assertTrue(kachanie(y, f * 0.97) <= 0.5)
    }

    @Test fun neDorogo() {
        igrat(0.97, true, 3)                                                  // прогрев
        val t0 = System.nanoTime(); igrat(0.97, true, 20)
        val ms = (System.nanoTime() - t0) / 1e6
        assertTrue("20 с KEY LOCK считались $ms мс", ms < 2000)               // ≥ 10× быстрее реального времени даже на стенде
    }
}
