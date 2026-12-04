package com.questclaude.bridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 2.8.13: что сохраняет «клип клип клип» — по умолчанию качество и игра Моста 3, камера выкл; файл помнит. */
class KlipNastroykiTest {
    @After fun posle() = KlipNastroyki.zanovo()

    @Test fun poUmolchaniyuIFajl() {
        val d = Files.createTempDirectory("klip").toFile()
        KlipNastroyki.zanovo()
        KlipNastroyki.zagruzit(d)
        assertTrue(KlipNastroyki.kachestvo); assertTrue(KlipNastroyki.most3); assertFalse(KlipNastroyki.kamera)
        assertTrue(KlipNastroyki.upr(mapOf("kachestvo" to "vykl", "kamera" to "1")))
        assertFalse(KlipNastroyki.upr(mapOf("kachestvo" to "0")))                 // ничего не поменялось
        assertFalse(KlipNastroyki.upr(mapOf("kachestvo" to "chush")))
        assertEquals("0 1 1 150 0 1 0", java.io.File(d, KlipNastroyki.FAJL).readText())
        KlipNastroyki.zanovo(); KlipNastroyki.zagruzit(d)
        assertFalse(KlipNastroyki.kachestvo); assertTrue(KlipNastroyki.kamera)
        assertTrue(KlipNastroyki.postavit(kachestvo = true))                      // одним нажатием — обратно
        assertEquals("\"kachestvo\":true,\"most3\":true,\"kamera\":true,\"sek\":150,\"tiho\":false,\"aifon\":true,\"snimok\":\"dva\"",
            KlipNastroyki.json())
        d.deleteRecursively()
    }

    @Test fun dlinaITiho() {                     // 2.8.19
        val d = Files.createTempDirectory("klip2").toFile()
        java.io.File(d, KlipNastroyki.FAJL).writeText("1 0 0")                     // файл до 2.8.19 — длина по умолчанию
        KlipNastroyki.zanovo(); KlipNastroyki.zagruzit(d)
        assertFalse(KlipNastroyki.most3); assertEquals(150, KlipNastroyki.sek); assertFalse(KlipNastroyki.tiho)
        assertEquals("2,5 мин", KlipNastroyki.dlinaSlovami())
        assertTrue(KlipNastroyki.uprDop(mapOf("min" to "3,5", "tiho" to "vkl")))
        assertEquals(210, KlipNastroyki.sek); assertTrue(KlipNastroyki.tiho)
        assertEquals("1 0 0 210 1 1 0", java.io.File(d, KlipNastroyki.FAJL).readText())
        assertFalse(KlipNastroyki.uprDop(mapOf("sek" to "210")))
        assertTrue(KlipNastroyki.uprDop(mapOf("sek" to "9999"))); assertEquals(300, KlipNastroyki.sek)   // до 5 мин
        assertTrue(KlipNastroyki.uprDop(mapOf("sek" to "3"))); assertEquals(30, KlipNastroyki.sek)
        assertEquals(60, KlipNastroyki.dalsheDlina()); assertEquals(150, KlipNastroyki.dalsheDlina())   // кнопка по кругу
        assertEquals(210, KlipNastroyki.dalsheDlina()); assertEquals(300, KlipNastroyki.dalsheDlina())
        assertEquals(60, KlipNastroyki.dalsheDlina()); assertEquals("1 мин", KlipNastroyki.dlinaSlovami())
        KlipNastroyki.zanovo(); KlipNastroyki.zagruzit(d)
        assertEquals(60, KlipNastroyki.sek); assertTrue(KlipNastroyki.tiho)          // после перезапуска — то же
        d.deleteRecursively()
    }

    @Test fun aifonISnimok() {                   // 2.8.20
        val d = Files.createTempDirectory("klip3").toFile()
        java.io.File(d, KlipNastroyki.FAJL).writeText("1 1 0 150 0")              // файл 2.8.19 — айфон вкл, снимок «два»
        KlipNastroyki.zanovo(); KlipNastroyki.zagruzit(d)
        assertTrue(KlipNastroyki.aifon); assertFalse(KlipNastroyki.snimokOdno)
        assertTrue(KlipNastroyki.uprDop(mapOf("aifon" to "0", "snimok" to "odno")))
        assertFalse(KlipNastroyki.aifon); assertTrue(KlipNastroyki.snimokOdno)
        assertEquals("1 1 0 150 0 0 1", java.io.File(d, KlipNastroyki.FAJL).readText())
        assertFalse(KlipNastroyki.uprDop(mapOf("snimok" to "1", "aifon" to "vykl")))   // уже так
        assertFalse(KlipNastroyki.uprDop(mapOf("snimok" to "tri")))                    // непонятное — не трогаем
        KlipNastroyki.zanovo(); KlipNastroyki.zagruzit(d)
        assertFalse(KlipNastroyki.aifon); assertTrue(KlipNastroyki.snimokOdno)          // после перезапуска — то же
        assertTrue(KlipNastroyki.json().endsWith("\"aifon\":false,\"snimok\":\"odno\""))
        assertTrue(KlipNastroyki.uprDop(mapOf("snimok" to "dva", "aifon" to "1")))
        assertTrue(KlipNastroyki.aifon); assertFalse(KlipNastroyki.snimokOdno)
        d.deleteRecursively()
    }
}
