package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.8.28 (Александр 08.12: «▶ … не включается нормально», «микшеры и деки между собой не работают»): Fon на обычной JVM —
 * без Android (Hub.app нет, звук не поднимается). Проверяем решения, а не звук.
 */
class FonDekiTest {
    private fun fon(): Fon {
        val dir = File.createTempFile("fon", "").apply { delete(); mkdirs(); deleteOnExit() }
        return Fon(dir, File(dir, "fon-nastroyki"))
    }

    /** Горячая метка на выгруженной деке (окно закрывали) раньше ставила «играет» без звука. Без Android загрузить нечем — стоит. */
    @Test fun metkaNaVygruzhennoyNeIgraetMolcha() {
        val f = fon()
        val a = f.miks.deki.a
        a.vosstanovit("Трек", 5L, 48_000L * 60, 48_000L * 10, 0L, 0f, null)
        a.metki[0] = 48_000L * 20
        assertTrue(a.nuzhnaZagruzka())
        val t = f.dekaDop(0, mapOf("metka" to "1"))
        assertNotNull(t)
        assertFalse("выгружена и загрузить нечем — не «играет» молча", a.igraet)
    }

    /** Ручки FX при играющей деке больше не трогают фоновую музыку (раньше окно слало «stop» от каждой ручки): команды плееру нет. */
    @Test fun ruchkaFxNeStopitMuzyku() {
        val f = fon()
        val a = f.miks.deki.a
        val v = a.nachat("Трек", 7L, 48_000L * 30)
        a.dopisat(v, ShortArray(2 * 48_000) { 1000 }, 48_000)
        a.igraet = true                                               // дека уже играет, музыку включили поверх
        f.pult.zapisat("{\"igraet\":true}")
        f.dekaDop(0, mapOf("nizkie" to "-0.5", "fx" to "eho", "fx_sila" to "0.4"))
        assertEquals("{}", f.pult.zhdat(0))
        assertTrue(f.muzykaIgraet())
        a.igraet = false
    }

    /** Петля на стоящей загруженной деке — дека заиграла, музыка на паузу (одна команда «stop», кнопка сразу ▶). */
    @Test fun dekaZaigralaMuzykaNaPauzu() {
        val f = fon()
        val a = f.miks.deki.a
        val v = a.nachat("Трек", 7L, 48_000L * 30)
        a.dopisat(v, ShortArray(2 * 48_000 * 5) { 1000 }, 48_000 * 5)
        f.pult.zapisat("{\"igraet\":true}")
        f.dekaDop(0, mapOf("metka" to "1"))                          // метка 1 пустая — ставит, не играет
        assertEquals("{}", f.pult.zhdat(0))
        f.dekaDop(0, mapOf("metka" to "1"))                          // есть — прыжок и игра
        assertTrue(a.igraet)
        assertTrue(f.pult.zhdat(0).contains("\"stop\""))
        assertEquals("{}", f.pult.zhdat(0))
        assertFalse(f.muzykaIgraet())                                 // кнопка музыки сразу ▶
        a.igraet = false
    }
}
