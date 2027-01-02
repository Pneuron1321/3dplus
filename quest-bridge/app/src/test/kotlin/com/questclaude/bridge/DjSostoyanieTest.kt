package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.23: пульт закрыли / мост перезапустился — ручки, деки (без звука), окно на месте; звук дек выгружается без дела. */
class DjSostoyanieTest {
    private fun zagruzit(d: DekaZvuk, kadrov: Int, id: Long) {
        val v = d.nachat("Трек $id", id, kadrov.toLong())
        val st = ShortArray(kadrov * 2) { (if (it / 2 < kadrov / 2) 16000 else 4000).toShort() }
        d.dopisat(v, st, kadrov)
        d.zakonchit(v)
    }

    @Test fun sohranitIVosstanovit() {
        val m = FonMiks()
        m.dj.upr(mapOf("filtr" to "-0.4", "nizkie" to "0.3", "kill_s" to "1", "eho" to "0.25", "eho_ms" to "500", "tishe" to "1"))
        zagruzit(m.deki.a, 48000 * 3, 77)
        m.deki.a.perejti(0.5f); m.deki.a.cueNazhat(); m.deki.a.temp = 0.04f
        m.deki.kross = -0.3f; m.deki.kanalB = 0.6f; m.deki.uhoB = true
        DjPult.STIK_PEREMOTKA_S = 1.5f                                    // 2.8.28: скорость перемотки стиком — помнится
        val t = DjSostoyanie.json(m, DjSostoyanie.Okno(DjPult.DEKI, false))
        DjPult.STIK_PEREMOTKA_S = 0.5f

        val n = FonMiks()
        val o = DjSostoyanie.primenit(t, n)!!
        assertEquals(DjPult.DEKI, o.stranica); assertFalse(o.tik)
        assertEquals(-0.4f, n.dj.filtr, 1e-3f); assertEquals(0.3f, n.dj.nizkie, 1e-3f); assertTrue(n.dj.kill[1])
        assertEquals(0.25f, n.dj.eho, 1e-3f); assertEquals(500, n.dj.ehoMs)
        assertFalse(n.dj.tishe)                                         // удержание после перезапуска — нет
        val a = n.deki.a
        assertEquals("Трек 77", a.nazvanie); assertEquals(77L, a.id); assertEquals(72000L, a.cue)
        assertEquals(72000.0, a.poz, 1.0); assertEquals(0.04f, a.temp, 1e-4f)
        assertTrue(a.nuzhnaZagruzka()); assertFalse(a.igraet)
        assertEquals(16000f / 32768f, a.obzor[10], 0.06f); assertEquals(4000f / 32768f, a.obzor[300], 0.06f)   // волна сохранилась
        assertEquals(-0.3f, n.deki.kross, 1e-3f); assertEquals(0.6f, n.deki.kanalB, 1e-3f); assertTrue(n.deki.uhoB)
        assertFalse(n.deki.b.nuzhnaZagruzka())                          // пустая дека — пустая
        assertEquals(1.5f, DjPult.STIK_PEREMOTKA_S, 1e-3f)
        DjPult.STIK_PEREMOTKA_S = 0.5f
        assertNull(DjSostoyanie.primenit("мусор", FonMiks()))
    }

    @Test fun vygruzkaStoyashchejDeki() {
        val d = Deki()
        zagruzit(d.a, 48000, 5)
        d.a.perejti(0.25f); d.a.cueNazhat()
        d.a.pusk()
        assertEquals(0, d.vygruzitStoyashchie())                        // играет — не трогаем
        d.a.pusk()
        assertEquals(1, d.vygruzitStoyashchie())
        assertTrue(d.a.nuzhnaZagruzka()); assertEquals(12000L, d.a.cue); assertEquals(0.25f, d.a.dolya, 1e-3f)
        val l = FloatArray(64); val r = FloatArray(64)
        d.a.igraet = true; d.a.vzyat(64, l, r, 1f, 1f)                   // звука нет — тишина, не падает
        assertTrue(l.all { it == 0f })
        d.a.perejti(0.5f); assertEquals(24000.0, d.a.poz, 1.0)          // место по доле и без звука
        // загрузили снова тот же трек — с места, играет, волна та же
        val volna = d.a.obzor.copyOf()
        val v = d.a.nachat("Трек 5", 5, 48000, poz0 = 24000.0, cue0 = 12000, igrat = true)
        assertTrue(d.a.igraet); assertEquals(24000.0, d.a.poz, 0.1); assertEquals(12000L, d.a.cue)
        assertTrue(volna.contentEquals(d.a.obzor)); assertFalse(d.a.nuzhnaZagruzka())
        d.a.dopisat(v, ShortArray(48000 * 2) { 1000 }, 48000)
        java.util.Arrays.fill(l, 0f); d.a.vzyat(64, l, r, 1f, 1f)
        assertEquals(1000f, l[0], 1f)
    }
}
