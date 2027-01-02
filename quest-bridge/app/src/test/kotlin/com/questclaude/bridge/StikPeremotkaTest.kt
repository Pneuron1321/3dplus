package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.8.28 (Александр 05.12: «перемотка джойстиком не работает, только если зажму триггером и потяну»): стик на волне деки
 * шлёт sdvig (± секунд), дека сдвигается — и стоящая (сразу), и играющая (заберёт звук на следующем шаге).
 */
class StikPeremotkaTest {
    private val rate = DekaZvuk.RATE

    private fun deka(sek: Int): DekaZvuk {
        val d = DekaZvuk("A"); val n = sek * rate
        val v = d.nachat("t", 1, n.toLong())
        d.dopisat(v, ShortArray(2 * n) { 1000 }, n); d.zakonchit(v)
        return d
    }

    @Test fun stoyashchayaDekaPerematyvaetsya() {
        val d = deka(10)
        d.poz = 5.0 * rate
        assertFalse(d.igraet)
        d.sdvinut(-2.0 * rate)
        assertEquals(3.0 * rate, d.poz, 1.0)                                // стоит — сразу
        d.sdvinut(-100.0 * rate)
        assertEquals(0.0, d.poz, 0.0)                                         // не дальше начала
        d.sdvinut(1000.0 * rate)
        assertTrue(d.poz <= 10.0 * rate - 1)                                  // и не дальше конца
    }

    @Test fun igrayushchayaDekaZabiraetSdvig() {
        val d = deka(10)
        d.poz = 5.0 * rate; d.igraet = true
        d.sdvinut(2.0 * rate)
        assertEquals(5.0 * rate, d.poz, 1.0)                                // звук ещё не взят — место прежнее
        val n = 480
        d.vzyat(n, FloatArray(n), FloatArray(n), 1f, 1f)
        assertEquals(7.0 * rate + n, d.poz, 2.0)                              // взял — сдвиг уже в месте
    }
}
