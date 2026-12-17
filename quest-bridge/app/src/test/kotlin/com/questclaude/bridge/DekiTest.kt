package com.questclaude.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.21 две деки: трек в памяти, темп, CUE, переход, край раскодированного, кроссфейдер, «В УХО», 44,1 → 48 кГц. */
class DekiTest {
    /** Дека с «треком» из [n] кадров: кадр i = (i, −i). */
    private fun deka(n: Int, gotov: Boolean = true): DekaZvuk {
        val d = DekaZvuk("A")
        val v = d.nachat("Тест", 7, n.toLong())
        d.dopisat(v, ShortArray(2 * n) { if (it % 2 == 0) (it / 2).toShort() else (-(it / 2)).toShort() }, n)
        if (gotov) d.zakonchit(v)
        return d
    }

    @Test fun igraetKakZapisano() {
        val d = deka(1000)
        d.pusk()
        val l = FloatArray(10); val r = FloatArray(10)
        d.vzyat(10, l, r, 1f, 1f)
        assertArrayEquals(FloatArray(10) { it.toFloat() }, l, 1e-3f)
        assertArrayEquals(FloatArray(10) { -it.toFloat() }, r, 1e-3f)
        assertEquals(10.0, d.poz, 1e-9)
        d.temp = 0.08f                                                       // +8 % — шаг 1,08, между кадрами — прямая
        val l2 = FloatArray(10); d.vzyat(10, l2, FloatArray(10), 1f, 1f)
        assertEquals(10f, l2[0], 1e-3f); assertEquals(11.08f, l2[1], 1e-3f)
        assertEquals(20.8, d.poz, 1e-6)
        d.temp = 0.5f                                                        // больше 8 % — не бывает
        d.vzyat(1, FloatArray(1), FloatArray(1), 1f, 1f)
        assertEquals(21.88, d.poz, 1e-6)
    }

    @Test fun konecIKrayRaskodirovannogo() {
        val d = deka(100)
        d.pusk(); d.poz = 95.0
        d.vzyat(20, FloatArray(20), FloatArray(20), 1f, 1f)
        assertFalse(d.igraet)                                               // трек кончился — стоп, в начало
        assertEquals(0.0, d.poz, 0.0)
        val e = deka(100, gotov = false)                                    // ещё раскодируется
        e.pusk(); e.poz = 95.0
        val l = FloatArray(20); e.vzyat(20, l, FloatArray(20), 1f, 1f)
        assertTrue(e.igraet)                                                 // ждёт, не останавливается
        assertEquals(99.0, e.poz, 1e-9)
        assertEquals(0f, l[10], 0f)                                          // дальше раскодированного — тишина
    }

    @Test fun cueIPerehod() {
        val d = deka(48_000)
        d.perejti(0.5f)
        assertEquals(24_000.0, d.poz, 1.0)
        d.cueNazhat()                                                        // стоит — точка здесь
        assertEquals(24_000L, d.cue)
        d.pusk(); d.poz = 30_000.0
        d.cueNazhat()                                                        // играет — назад к точке и стоп
        assertFalse(d.igraet); assertEquals(24_000.0, d.poz, 0.0)
        val e = deka(48_000, gotov = false)
        e.perejti(0.9f)                                                      // дальше раскодированного — нельзя
        assertTrue(e.poz < 48_000)
        assertEquals(1000L, d.dlitMs)                                        // 48 000 кадров — 1 с
        assertTrue(d.obzor[0] < 0.01f && d.obzor[200] > 0.6f)               // обзор волны: начало тихое, середина громкая
    }

    @Test fun staraZagruzkaMimo() {
        val d = DekaZvuk("B")
        val v1 = d.nachat("Первый", 1, 100)
        val v2 = d.nachat("Второй", 2, 100)
        assertFalse(d.dopisat(v1, ShortArray(20), 10))                       // загрузка прошлого трека — мимо
        assertTrue(d.dopisat(v2, ShortArray(20), 10))
        assertEquals("Второй", d.nazvanie); assertEquals(10L, d.zagruzheno)
    }

    @Test fun krossfeyderIUho() {
        val k = Deki()
        assertEquals(1f, k.krossG(0f).first, 1e-4f); assertEquals(1f, k.krossG(0f).second, 1e-4f)
        assertEquals(0f, k.krossG(1f).first, 1e-4f)
        assertEquals(0f, k.krossG(-1f).second, 1e-4f)
        val a = k.a; val v = a.nachat("A", 1, 100); a.dopisat(v, ShortArray(200) { 1000 }, 100); a.zakonchit(v)
        val b = k.b; val w = b.nachat("B", 2, 100); b.dopisat(w, ShortArray(200) { 2000 }, 100); b.zakonchit(w)
        a.pusk(); b.pusk()
        k.kross = -1f
        val l = FloatArray(4); val r = FloatArray(4); val ul = FloatArray(4); val ur = FloatArray(4)
        assertTrue(k.smeshat(4, l, r, ul, ur))
        assertEquals(1000f, l[3], 1f)                                       // только A
        k.uhoB = true; k.kanalB = 0.5f
        k.smeshat(4, FloatArray(4), FloatArray(4), FloatArray(4), FloatArray(4))   // переключение — плавно, за шаг
        val l2 = FloatArray(4); val ul2 = FloatArray(4)
        k.smeshat(4, l2, FloatArray(4), ul2, FloatArray(4))
        assertEquals(1000f, l2[3], 1f)                                      // B — не в эфир
        assertEquals(1000f, ul2[3], 1f)                                     // B — в ухо, по каналу (2000 × 0,5), мимо кроссфейдера
        a.igraet = false; b.igraet = false
        assertFalse(k.smeshat(4, FloatArray(4), FloatArray(4), FloatArray(4), FloatArray(4)))
    }

    @Test fun peresampl() {
        val p = Peresampl(44_100, 1)
        val n = 4410
        val vhod = ShortArray(n) { 1000 }
        val a = p.obrabotat(vhod.copyOf(2205), 2205)
        val b = p.obrabotat(vhod.copyOfRange(2205, n), 2205)
        val vse = a.size / 2 + b.size / 2
        assertTrue("кадров: $vse", vse in 4798..4801)                       // 0,1 с при 48 кГц
        assertTrue((a + b).all { it == 1000.toShort() })                    // ровный сигнал — ровный, стыка не слышно
        val st = Peresampl(48_000, 2).obrabotat(shortArrayOf(1, 2, 3, 4), 2)
        assertArrayEquals(shortArrayOf(1, 2, 3, 4), st)                      // 48 кГц стерео — как есть
        val rampa = Peresampl(24_000, 1).obrabotat(shortArrayOf(0, 100, 200), 3)
        assertEquals(listOf(0, 50, 100, 150), (0 until rampa.size / 2).map { rampa[2 * it].toInt() })   // 200 — на стыке со следующим
    }

    @Test fun vMiksheIPustojOcheredi() {                 // FonMiks: дека звучит без фоновой музыки; «В УХО» — только шлем
        val m = FonMiks()
        val d = m.deki.a
        val v = d.nachat("A", 1, 48_000); d.dopisat(v, ShortArray(96_000) { 3000 }, 48_000); d.zakonchit(v)
        d.pusk()
        val sh = ShortArray(2 * FonMiks.BLOK); val ef = ShortArray(2 * FonMiks.BLOK)
        assertEquals(FonMiks.BLOK, m.vzyat(FonMiks.BLOK, sh, ef, false, false))
        assertTrue(sh[100] > 2000 && ef[100] > 2000)
        m.deki.uhoA = true
        repeat(3) { m.vzyat(FonMiks.BLOK, sh, ef, false, false) }
        assertTrue(sh[100] > 2000)
        assertEquals(0, ef[100].toInt())
    }
}
