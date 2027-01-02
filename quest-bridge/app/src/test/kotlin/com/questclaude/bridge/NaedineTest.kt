package com.questclaude.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.8.36: режим «наедине» и голос Плюса вкл/выкл — без Android. */
class NaedineTest {
    private fun ton(n: Int) = ShortArray(n) { 10_000 }

    @Test fun vyklNichegoNeMenyaet() {
        val n = Naedine()
        assertFalse(n.nachalo(600f, 1000))                     // режим выключен — вызов эфир не трогает
        val c = ton(1600)
        assertSame(c, n.efir(c, 1600, 2000))                   // тот же кусок, без копии и без задержки
        assertEquals("vsluh", n.rezhim("vsluh", null))
    }

    @Test fun posleVyzovaTishinaDoKonca() {
        val n = Naedine()
        n.ustanovit(naedine = true)
        assertTrue(n.nachalo(600f, 0))
        val a = n.efir(ton(1600), 1600, 10)                    // 0,1 с: затухает за 20 мс и дальше тишина
        assertTrue(a[0] > 9000)                                // без щелчка: начало почти как было
        assertTrue(a.drop(320).all { it.toInt() == 0 })
        assertTrue(n.efir(ton(1600), 1600, 20).all { it.toInt() == 0 })
        n.konec()
        val b = n.efir(ton(1600), 1600, 30)                    // «копи-копи» — возвращается за 20 мс
        assertTrue(b[0] < 1000)
        assertTrue(b.drop(320).all { it.toInt() == 10_000 })
        val c = ton(1600)
        assertSame(c, n.efir(c, 1600, 40))                     // дальше — как будто режима нет
    }

    @Test fun strahovkaPoPredeluFrazy() {
        val n = Naedine()
        n.ustanovit(naedine = true)
        n.nachalo(600f, 0)
        assertTrue(n.tiho(609_000))
        assertFalse(n.tiho(611_000))                           // фраза не кончилась за предел + 10 с — микрофон вернулся сам
    }

    @Test fun vyklyuchiliPosredi() {
        val n = Naedine()
        n.ustanovit(naedine = true)
        n.nachalo(600f, 0)
        n.upr("0", null)
        assertFalse(n.tiho(1))
    }

    @Test fun otvetyPlusaVUho() {
        val n = Naedine()
        n.ustanovit(naedine = true)
        for (m in listOf("vsluh", "oba", "efir")) assertEquals("uho", n.rezhim(m, null))
        assertEquals("uho", n.rezhim("uho", null))
        assertEquals("oba", n.rezhim("oba", "ved"))            // соведущая — как просили
    }

    @Test fun golosPlusa() {
        val n = Naedine()
        assertFalse(n.molchat(null))
        n.upr(null, "pereklyuchit")
        assertTrue(n.molchat(null))
        assertFalse(n.molchat("ved"))
        assertTrue(n.json().contains("\"golos_plusa\":false"))
        n.upr(null, "1")
        assertFalse(n.molchat(null))
    }

    @Test fun zapominaet() {
        val f = File.createTempFile("naedine", ".json").also { it.delete(); it.deleteOnExit() }
        Naedine(f).ustanovit(naedine = true, golos = false)
        val n = Naedine(f)
        assertTrue(n.vkl)
        assertFalse(n.golosPlusa)
        assertFalse(n.tiho())                                  // после перезапуска микрофон — в эфире
        assertTrue(Naedine.nadpisNaedine(true).contains("ВКЛ"))
        assertTrue(Naedine.nadpisGolos(false).contains("ВЫКЛ"))
    }

    @Test fun predelFrazy10Minut() {
        val e = Ear()
        assertEquals(600f, e.maxSec)
        e.set(null, 900f)
        assertEquals(600f, e.maxSec)
        e.set(null, 300f)
        assertEquals(300f, e.maxSec)
    }

    @Test fun tishinaKopiej() {
        val n = Naedine()
        n.ustanovit(naedine = true)
        n.nachalo(600f, 0)
        n.efir(ton(1600), 1600, 1)
        val c = ton(1600)
        n.efir(c, 1600, 2)
        assertArrayEquals(ton(1600), c)                        // исходный кусок не портим: напев и распознавание — как есть
    }
}
