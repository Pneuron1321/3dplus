package com.questclaude.bridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 2.8.19: клип без повторов на диске — пересекается с прошлым, сохраняем только новое. */
class KlipPovtorTest {
    @After fun posle() = KlipPovtor.zanovo()
    private val s = 1000L

    @Test fun pervyjICherezDolgoe() {
        assertEquals(150, KlipPovtor.skolko(150, 1_000_000L))
        KlipPovtor.zapomnit(150, 1_000_000L)
        assertEquals(150, KlipPovtor.skolko(150, 1_000_000L + 150 * s))          // не пересекаются
        assertEquals(-1L, KlipPovtor.apply { zanovo() }.sekNazad(5))
    }

    @Test fun vecherDevyatKlipov() {          // 29.11, 19:50–20:03: девять клипов по 2,5 мин за 13 минут
        var t = 1_000_000L * s                    // часы как настоящие (0 — «клипов не было»)
        var vsego = 0
        for (pauza in listOf(0, 60, 90, 45, 120, 30, 100, 80, 50)) {
            t += pauza * s
            val n = KlipPovtor.skolko(150, t) ?: continue
            KlipPovtor.zapomnit(n, t); vsego += n
        }
        assertEquals(150 + 65 + 95 + 50 + 125 + 35 + 105 + 85 + 55, vsego)        // было бы 9 × 150 = 1350 с
    }

    @Test fun ochenSkoroUzhe() {
        KlipPovtor.zapomnit(150, 100 * s)
        assertNull(KlipPovtor.skolko(150, 105 * s))                               // 5 с спустя — всё уже в клипе
        assertEquals(15, KlipPovtor.skolko(150, 110 * s))                         // 10 с — новое 10 + запас 5
        assertEquals(5L, KlipPovtor.sekNazad(105 * s))
    }

    @Test fun dlinneeCelikom() {              // «клип на 5 минут» после 2,5-минутного — целиком, иначе потеряли бы начало
        KlipPovtor.zapomnit(150, 1000 * s)
        assertEquals(300, KlipPovtor.skolko(300, 1060 * s))
        KlipPovtor.zapomnit(300, 1060 * s)
        assertEquals(45, KlipPovtor.skolko(150, 1100 * s))                        // покрытие [760, 1060] — новое 40 + 5
    }

    @Test fun zanyatIVernut() {               // голос и Плюс одновременно: второй видит занятое; не сохранился — свободно
        val a = KlipPovtor.vzyat(150, 500 * s)!!
        assertEquals(150, a.first)
        assertNull(KlipPovtor.vzyat(150, 502 * s))
        KlipPovtor.vernut(a.second)
        assertEquals(150, KlipPovtor.skolko(150, 502 * s))
    }
}
