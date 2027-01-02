package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 2.8.31 (Плюс 14.12, «темп дек намного шире»): темп −200…+200 % (скорость −1×…3×; меньше −100 % — назад, Александр 14.12),
 * кнопка диапазона 8/16/50/200, командой — весь диапазон, сведение не ломается на больших значениях.
 */
class DekiTempShirokoTest {
    private fun fon(): Fon {
        val dir = File.createTempFile("fon", "").apply { delete(); mkdirs(); deleteOnExit() }
        return Fon(dir, File(dir, "fon-nastroyki"))
    }

    private fun deka(n: Int, znach: (Int) -> Short = { it.toShort() }): DekaZvuk {
        val d = DekaZvuk("A")
        val v = d.nachat("Тест", 7, n.toLong())
        d.dopisat(v, ShortArray(2 * n) { znach(it / 2) }, n)
        d.zakonchit(v)
        return d
    }

    @Test fun komandaTempRazdvigaetDiapazon() {
        val a = DekaZvuk("A")
        fun k(vararg p: Pair<String, String>) = assertTrue(DekaZvuk.tempIzZaprosa(a, mapOf(*p)))
        assertEquals(0.08f, a.diapazon, 1e-6f)
        k("temp" to "-30"); assertEquals(-0.3f, a.temp, 1e-6f); assertEquals(0.5f, a.diapazon, 1e-6f)
        k("temp" to "+150"); assertEquals(1.5f, a.temp, 1e-6f); assertEquals(2f, a.diapazon, 1e-6f)
        k("temp" to "-150%"); assertEquals(-1.5f, a.temp, 1e-6f); assertTrue(a.nazad)
        k("temp" to "-500"); assertEquals(-2f, a.temp, 1e-6f)
        k("temp" to "500"); assertEquals(2f, a.temp, 1e-6f)
        k("skorost" to "0,7X"); assertEquals(-0.3f, a.temp, 1e-5f); assertEquals(2f, a.diapazon, 1e-6f); assertFalse(a.nazad)
        k("skorost" to "-1"); assertEquals(-2f, a.temp, 1e-6f)
        k("temp" to "3"); assertEquals(0.03f, a.temp, 1e-6f); assertEquals(2f, a.diapazon, 1e-6f)   // широкий не сужает
        assertFalse(DekaZvuk.tempIzZaprosa(a, mapOf("temp" to "быстро"))); assertFalse(DekaZvuk.tempIzZaprosa(a, mapOf("kanal" to "1")))
        assertFalse(DekaZvuk.tempIzZaprosa(a, mapOf("temp" to "NaN")))
        assertEquals(0.03f, a.temp, 1e-6f)
        val b = DekaZvuk("B")
        k2(b, "12"); assertEquals(0.16f, b.diapazon, 1e-6f); assertEquals(0.12f, b.temp, 1e-6f)
        b.diapazon = 0.08f                                                   // сузили кнопкой — звучит ±8 % (temp тот же, как раньше)
        assertEquals(0.08f, DekaZvuk.tempV(b.temp, b.diapazon), 1e-6f)
    }
    private fun k2(d: DekaZvuk, t: String) = assertTrue(DekaZvuk.tempIzZaprosa(d, mapOf("temp" to t)))

    @Test fun dekaDopDiapazon() {
        val dir = File.createTempFile("fon", "").apply { delete(); mkdirs(); deleteOnExit() }
        val f = Fon(dir, File(dir, "fon-nastroyki"))
        val b = f.miks.deki.b
        b.diapazon = 0.16f; b.temp = 0.12f
        f.dekaDop(1, mapOf("diapazon" to "8")); assertEquals(0.08f, b.temp, 1e-6f)
        f.dekaDop(1, mapOf("diapazon" to "999")); assertEquals(2f, b.diapazon, 1e-6f)
        f.dekaDop(1, mapOf("diapazon" to "200")); b.temp = -1.7f
        f.dekaDop(1, mapOf("diapazon" to "50")); assertEquals(-0.5f, b.temp, 1e-6f)   // сузили из реверса — вперёд, 0,5×
    }

    @Test fun shagPriBolshomTempe() {
        for ((t, shag) in listOf(-0.3f to 0.7, -0.9f to 0.1, 2f to 3.0, 1f to 2.0, -1f to 0.0)) {
            val d = deka(20_000)
            d.diapazon = 2f; d.temp = t; d.pusk()
            d.vzyat(1000, FloatArray(1000), FloatArray(1000), 1f, 1f)
            assertEquals("темп $t", 1000 * shag, d.poz, 1e-3)
            assertTrue(d.igraet)
        }
        val d = deka(20_000)                                                  // узкий диапазон по-прежнему держит ±8 %
        d.temp = 2f; d.pusk(); d.vzyat(100, FloatArray(100), FloatArray(100), 1f, 1f)
        assertEquals(108.0, d.poz, 1e-6)
    }

    /** KEY LOCK на краях: высота тона та же (440 Гц), трек идёт со скоростью темпа. */
    @Test fun klyuchNaKrayah() {
        val rate = DekaZvuk.RATE
        for (sk in doubleArrayOf(3.0, 0.1, 0.5, 2.0)) {
            val n = rate * 40
            val d = deka(n) { (8000 * sin(2 * PI * 440 * it / rate)).toInt().toShort() }
            d.diapazon = 2f; d.temp = (sk - 1).toFloat(); d.klyuch = true; d.pusk()
            val m = rate / 2
            val l = FloatArray(m); val r = FloatArray(m)
            d.vzyat(m, l, r, 1f, 1f); d.vzyat(m, l, r, 1f, 1f)                 // второй кусок — после разгона
            var nuli = 0
            for (i in 1 until m) if ((l[i - 1] < 0) != (l[i] < 0)) nuli++
            val gc = nuli / 2.0 / (m.toDouble() / rate)
            assertTrue("скорость $sk: тон $gc Гц", abs(gc - 440) < 15)
            assertEquals("скорость $sk: место", sk * 2 * m, d.poz, rate * 0.1)
            assertTrue("скорость $sk: звук есть", l.any { abs(it) > 3000 })
        }
    }

    @Test fun svestiDaleko() {
        val rate = DekaZvuk.RATE
        val dk = Deki()
        for ((d, bpm) in listOf(dk.a to 128.0, dk.b to 90.0)) {
            val n = 10 * rate
            val v = d.nachat(d.imya, 1, n.toLong()); d.dopisat(v, ShortArray(2 * n), n); d.zakonchit(v)
            d.bpm = bpm; d.dolya0 = 0.0
        }
        assertFalse(dk.svesti(1).ok)                                           // ±8 % — далеко
        dk.b.diapazon = 0.5f
        val s = dk.svesti(1)
        assertTrue(s.tekst, s.ok); assertEquals(128.0 / 2 / 90 - 1, dk.b.temp.toDouble(), 1e-4)   // ближе — вполовину: −28,9 %
        dk.a.diapazon = 2f; dk.a.temp = 1.9f                                   // мастер на 2,9× — 371 BPM; ближе всего половина: 185,6
        assertFalse(dk.svesti(1).ok)                                           // +106 % — не в ±50 %
        dk.b.diapazon = 2f
        val s2 = dk.svesti(1)
        assertTrue(s2.tekst, s2.ok)
        assertEquals(128.0 * 2.9 / 2 / 90 - 1, dk.b.temp.toDouble(), 1e-4)
        dk.a.temp = -1.5f                                                      // мастер играет назад — не сводим, темп B не трогаем
        val bylo = dk.b.temp
        val s3 = dk.svesti(1); assertFalse(s3.ok); assertTrue(s3.tekst, s3.tekst.contains("назад")); assertEquals(bylo, dk.b.temp, 0f)
    }

    /** Реверс: −200 % — тот же звук задом наперёд; −150 % — назад вполовину; у начала — стоп; ПО КРУГУ — с конца; петля назад. */
    @Test fun revers() {
        val d = deka(1000)
        d.diapazon = 2f; d.temp = -2f; d.poz = 500.0; d.igraet = true
        val l = FloatArray(10); val r = FloatArray(10)
        d.vzyat(10, l, r, 1f, 1f)
        assertEquals(500f, l[0], 1e-3f); assertEquals(491f, l[9], 1e-3f)       // кадр i = i: идёт вниз
        assertEquals(490.0, d.poz, 1e-9)
        d.temp = -1.5f
        val l2 = FloatArray(4); d.vzyat(4, l2, FloatArray(4), 1f, 1f)
        assertEquals(490f, l2[0], 1e-3f); assertEquals(489.5f, l2[1], 1e-3f); assertEquals(488.0, d.poz, 1e-9)
        d.temp = -2f; d.poz = 5.0                                              // до начала — стоп, «кончился»
        val k0 = d.konchilsya
        d.vzyat(20, FloatArray(20), FloatArray(20), 1f, 1f)
        assertFalse(d.igraet); assertEquals(0.0, d.poz, 0.0); assertEquals(k0 + 1, d.konchilsya)
        d.pusk()                                                               // ▶ у начала в реверсе — играет с конца
        assertTrue(d.igraet); assertEquals(998.0, d.poz, 0.0)
        d.poz = 3.0; d.povtor = true
        d.vzyat(10, FloatArray(10), FloatArray(10), 1f, 1f)
        assertTrue("по кругу — с конца", d.igraet); assertTrue(d.poz > 900)
        d.povtor = false
        d.petlya = true; d.petlyaNach = 100.0; d.petlyaKon = 200.0; d.poz = 110.0  // петля назад: 110 → 100 → 199 …
        d.vzyat(30, FloatArray(30), FloatArray(30), 1f, 1f)
        assertEquals(180.0, d.poz, 1e-9); assertTrue(d.igraet)
        d.petlya = false
        d.temp = -1f; d.poz = 300.0                                            // −100 % — стоит на месте
        d.vzyat(50, FloatArray(50), FloatArray(50), 1f, 1f); assertEquals(300.0, d.poz, 0.0); assertTrue(d.igraet)
        d.temp = -2f; d.klyuch = true                                          // KEY LOCK назад — как винил, без него
        d.vzyat(10, FloatArray(10), FloatArray(10), 1f, 1f); assertEquals(290.0, d.poz, 1e-9)
        d.tormoz(0.1); d.vzyat(DekaZvuk.RATE, FloatArray(DekaZvuk.RATE), FloatArray(DekaZvuk.RATE), 1f, 1f)
        assertFalse("тормоз и назад останавливает", d.igraet)
        assertTrue(d.poz < 290.0 && d.poz >= 0.0)
    }

    @Test fun pomoshniki() {
        assertEquals(0.08f, DekaZvuk.diapazonDlya(0.05f, 0.08f), 0f)
        assertEquals(0.5f, DekaZvuk.diapazonDlya(-0.3f, 0.08f), 0f)
        assertEquals(2f, DekaZvuk.diapazonDlya(0.6f, 0.16f), 0f)
        assertEquals(0.5f, DekaZvuk.diapazonDlya(0.1f, 0.5f), 0f)
        assertEquals(-0.5f, DekaZvuk.tempV(-5f, 0.5f), 0f)
        assertEquals("-30.0 % (0.70×)", DekaZvuk.tempStr(-0.3f))
        assertEquals("-150.0 % (назад 0.50×)", DekaZvuk.tempStr(-1.5f))
        assertEquals(-2f, DekaZvuk.tempV(-5f, 2f), 0f)
        assertEquals(0.5f, DekaZvuk.diapazonDlya(-0.45f, 0.08f), 0f)
        assertEquals(2f, DekaZvuk.diapazonDlya(-1.2f, 0.5f), 0f)
    }
}
