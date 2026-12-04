package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** 2.8.24 «СВЕСТИ»: ритм трека на деке (BPM и доли), сведение темпа и долей, «ПЕРЕХОД» кроссфейдером. */
class RitmTest {
    private val rate = DekaZvuk.RATE

    /** Синтетический трек: бочка на каждую долю, хэт между долями, тихий шум; [intro] с — без бочки (пэд). */
    private fun trek(bpm: Double, sek: Double, d0: Double = 0.25, intro: Double = 0.0, seed: Long = 1): ShortArray {
        val n = (sek * rate).toInt()
        val out = ShortArray(2 * n)
        val rnd = java.util.Random(seed)
        val per = 60.0 / bpm
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            var x = rnd.nextGaussian() * 300 + sin(2 * PI * 220 * t) * 1500
            if (t >= intro && t >= d0) {
                val k = ((t - d0) / per)
                val fr = (k - Math.floor(k)) * per                               // с от последней доли
                x += sin(2 * PI * 60 * fr) * 20000 * exp(-fr / 0.12)
                val pol = ((k + 0.5) - Math.floor(k + 0.5)) * per              // с от последней «между»
                x += rnd.nextGaussian() * 3500 * exp(-pol / 0.03)
            }
            val v = x.coerceIn(-32000.0, 32000.0).toInt().toShort()
            out[2 * i] = v; out[2 * i + 1] = v
        }
        return out
    }

    private fun deka(imya: String, pcm: ShortArray): DekaZvuk {
        val d = DekaZvuk(imya)
        val n = pcm.size / 2
        val v = d.nachat("t$imya", 1, n.toLong())
        var p = 0
        while (p < n) { val k = minOf(4096, n - p); d.dopisat(v, pcm.copyOfRange(2 * p, 2 * (p + k)), k); p += k }
        d.zakonchit(v)
        d.ritm(v)
        return d
    }

    @Test fun temp128IDoli() {
        val d = deka("A", trek(128.0, 40.0, d0 = 0.25, intro = 6.0))
        assertEquals(128.0, d.bpm, 0.15)
        // первая доля сетки — у бочки: 0,25 с + целое число долей, точность ~2 куска (≈ 21 мс)
        val per = 60.0 / 128 * rate
        val sdvig = ((d.dolya0 - 0.25 * rate) / per).let { it - Math.rint(it) } * per
        assertTrue("доля сдвинута на ${sdvig / rate * 1000} мс", abs(sdvig) < 0.025 * rate)
    }

    @Test fun temp90() {
        assertEquals(90.0, deka("B", trek(90.0, 30.0, d0 = 0.1)).bpm, 0.15)
    }

    /** Лоу-фай: бочка на 1 и «2 с половиной», малый на 2 и 4, хэт восьмыми — бочка повторяется через полторы доли. */
    private fun lofi(bpm: Double, sek: Double): ShortArray {
        val n = (sek * rate).toInt()
        val out = ShortArray(2 * n)
        val rnd = java.util.Random(3)
        val dolya = 60.0 / bpm
        fun udar(t: Double, gde: List<Double>, takt: Double): Double {         // с от последнего удара в такте
            val v = t % takt
            return gde.map { v - it * dolya }.filter { it >= 0 }.minOrNull() ?: (v + takt - gde.last() * dolya)
        }
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val takt = 4 * dolya
            val kb = udar(t, listOf(0.0, 1.5), takt)
            val sn = udar(t, listOf(1.0, 3.0), takt)
            val hh = t % (dolya / 2)
            val x = sin(2 * PI * 55 * kb) * 18000 * exp(-kb / 0.15) + rnd.nextGaussian() * 6000 * exp(-sn / 0.08) +
                rnd.nextGaussian() * 1500 * exp(-hh / 0.02) + rnd.nextGaussian() * 200
            val v = x.coerceIn(-32000.0, 32000.0).toInt().toShort()
            out[2 * i] = v; out[2 * i + 1] = v
        }
        return out
    }

    @Test fun lofiNe60() {                       // 02.12: настоящая лоу-фай петля студии на 90 давала 60
        assertEquals(90.0, deka("A", lofi(90.0, 24.0)).bpm, 0.2)
    }

    @Test fun shumBezRitma() {
        val n = 20 * rate
        val rnd = java.util.Random(5)
        val pcm = ShortArray(2 * n) { (rnd.nextGaussian() * 4000).toInt().toShort() }
        val d = deka("A", pcm)
        assertEquals(0.0, d.bpm, 0.0)
        assertNull(Ritm.najti(FloatArray(100) { 1f }, 100))                  // меньше 8 с — не угадываем
    }

    @Test fun svestiTempIDoli() {
        val dk = Deki()
        for ((d, bpm) in listOf(dk.a to 128.0, dk.b to 125.0)) {
            val n = 30 * rate
            val v = d.nachat(d.imya, 1, n.toLong())
            d.dopisat(v, ShortArray(2 * n), n); d.zakonchit(v)
            d.bpm = bpm; d.dolya0 = 1000.0
        }
        val s0 = dk.svesti(1)                                                   // обе стоят — только темп
        assertTrue(s0.tekst, s0.ok); assertFalse(s0.tekst.contains("доли")); dk.b.temp = 0f
        dk.a.igraet = true; dk.b.igraet = true
        dk.a.poz = 1000.0 + 60.0 / 128 * rate * 10.3                            // A — в 0,3 доли
        dk.b.poz = 1000.0 + 60.0 / 125 * rate * 20.8                            // B — в 0,8 доли
        val s = dk.svesti(1)
        assertTrue(s.tekst, s.ok)
        assertEquals(128.0 / 125 - 1, dk.b.temp.toDouble(), 1e-4)              // темп B: +2,4 %
        assertTrue(s.tekst, s.tekst.contains("128,0 BPM") && s.tekst.contains("доли вместе"))
        dk.smeshat(1, FloatArray(1), FloatArray(1), FloatArray(1), FloatArray(1))   // сдвиг забирает звук
        assertEquals(dk.a.faza(), dk.b.faza(), 0.01)
        // слишком далеко — не сводит, темп не трогает
        dk.b.bpm = 100.0; dk.b.temp = 0f
        val s2 = dk.svesti(1)
        assertFalse(s2.ok); assertTrue(s2.tekst, s2.tekst.contains("далеко")); assertEquals(0f, dk.b.temp, 0f)
        // вдвое медленнее — сводит по половине
        dk.b.bpm = 64.5
        assertTrue(dk.svesti(1).ok); assertEquals(128.0 / 2 / 64.5 - 1, dk.b.temp.toDouble(), 1e-4)
    }

    @Test fun perehodKrossfejderomSam() {
        val dk = Deki()
        for (d in listOf(dk.a, dk.b)) {
            val n = 10 * rate
            val v = d.nachat(d.imya, 1, n.toLong()); d.dopisat(v, ShortArray(2 * n) { 1000 }, n); d.zakonchit(v)
        }
        dk.a.igraet = true
        dk.kross = -1f
        val s = dk.perehod(1, 0.5f)
        assertTrue(s.tekst, s.ok)
        assertTrue(dk.b.igraet)
        val bl = 1024
        var shagov = 0
        while (!dk.krossCel.isNaN() && shagov < 100) { dk.smeshat(bl, FloatArray(bl), FloatArray(bl), FloatArray(bl), FloatArray(bl)); shagov++ }
        assertEquals(1f, dk.kross, 0f)
        assertTrue("за ~0,5 с, а не $shagov кусков", shagov in 22..25)
        assertFalse(dk.a.igraet)                                                // доехал — A стоп
        dk.perehod(0, 5f); dk.krossRukoj(0.2f)                                  // рукой — переход отменён
        assertTrue(dk.krossCel.isNaN()); assertEquals(0.2f, dk.kross, 0f)
    }
}
