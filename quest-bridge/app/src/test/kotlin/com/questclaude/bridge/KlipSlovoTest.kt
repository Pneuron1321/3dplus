package com.questclaude.bridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 2.8.17–2.8.19: слово клипа — по умолчанию обе команды («кс-кс-кс» и «клип клип»), кнопкой по кругу; правила ушей. */
class KlipSlovoTest {
    @After fun posle() = KlipSlovo.zanovo()

    @Test fun poUmolchaniyuObeIFajlPomnit() {
        val d = Files.createTempDirectory("slovo").toFile()
        java.io.File(d, "klip-slovo").writeText("sks 0")                              // от 2.8.18 — не читаем
        KlipSlovo.zanovo(); KlipSlovo.zagruzit(d)
        assertEquals(KlipSlovo.OBA, KlipSlovo.slovo); assertTrue(KlipSlovo.primanki)
        assertEquals("кс-кс-кс или клип клип", KlipSlovo.fraza())
        assertTrue(KlipSlovo.beret(Triggers.SKS)); assertTrue(KlipSlovo.beret("klip"))
        assertTrue(KlipSlovo.beret("wake")); assertTrue(KlipSlovo.beret("zoom:x2"))     // другое не трогаем
        assertTrue(KlipSlovo.pereklyuchit())                                           // кнопка: оба → кс
        assertEquals("sks", java.io.File(d, KlipSlovo.FAJL).readText())
        assertTrue(KlipSlovo.beret(Triggers.SKS)); assertFalse(KlipSlovo.beret("klip"))
        assertTrue(KlipSlovo.pereklyuchit())                                           // кс → клип
        assertTrue(KlipSlovo.beret("klip")); assertFalse(KlipSlovo.beret(Triggers.SKS))
        assertFalse(KlipSlovo.ks()); assertTrue(KlipSlovo.klip())
        KlipSlovo.zanovo(); KlipSlovo.zagruzit(d)
        assertEquals(KlipSlovo.KLIP, KlipSlovo.slovo)                                 // после перезапуска — то же
        assertEquals(KlipSlovo.OBA, KlipSlovo.sleduyushchee())                         // клип → оба
        assertFalse(KlipSlovo.postavit("klip")); assertFalse(KlipSlovo.postavit("chush")); assertFalse(KlipSlovo.postavit(null))
        assertTrue(KlipSlovo.postavit("оба"))
        assertEquals("{\"slovo\":\"oba\",\"fraza\":\"кс-кс-кс или клип клип\",\"primanki\":true,\"porog\":null,\"varianty\":\"strogo\"}", KlipSlovo.json())
        java.io.File(d, KlipSlovo.FAJL).writeText("musor")
        KlipSlovo.zanovo(); KlipSlovo.zagruzit(d)
        assertEquals(KlipSlovo.OBA, KlipSlovo.slovo)                                  // мусор в файле — по умолчанию
        d.deleteRecursively()
    }

    private val t = Triggers(0.75, mapOf("ru" to mapOf("клип клип клип" to "klip")),
        seriya = mapOf("ru" to Triggers.Seriya(setOf("скс", "кс"), setOf("скс"), listOf("скажи", "скорее"), Triggers.SKS, setOf("клик"))),
        povtory = mapOf("ru" to listOf(Triggers.Povtor("клип", 2, "klip"))))
    private fun w(s: String, c: Double = 1.0) = Triggers.Word(s, 0.0, 0.1, c)
    private fun f(vararg x: Pair<String, Double>) = x.map { w(it.first, it.second) }

    @Test fun grammatika() {
        assertEquals("[\"клип клип клип\",\"скс\",\"кс\",\"клик\",\"скажи\",\"скорее\",\"[unk]\"]", t.grammar("ru"))
        assertEquals("[\"клип клип клип\",\"скс\",\"кс\",\"клик\",\"[unk]\"]", t.grammar("ru", sPrimankami = false))
        assertEquals("[\"клип клип клип\",\"[unk]\"]", t.grammar("ru", sSeriej = false))   // только «клип клип клип»
    }

    @Test fun egoKsKsKs() {                          // его живые итоги 26.11 и 29.11
        assertEquals(Triggers.SKS, t.seriya("ru", f("скс" to 0.79))?.action)
        assertEquals(0.835, t.seriya("ru", f("скс" to 1.0, "кс" to 0.67))!!.conf, 1e-9)
        assertEquals(Triggers.SKS, t.seriya("ru", f("скс" to 1.0))?.action)
        assertEquals(Triggers.SKS, t.seriya("ru", f("скс" to 0.9, "клик" to 0.8, "скс" to 0.9))?.action)   // 2.8.18 не брал
        assertEquals(Triggers.SKS, t.seriya("ru", f("[unk]" to 0.4, "скс" to 0.9, "кс" to 0.9, "кс" to 0.8))?.action)
    }

    @Test fun posredi() {                            // посреди фразы после «плюс плюс» — два уверенных слова
        assertEquals(Triggers.SKS, t.seriya("ru", f("плюс" to 1.0, "плюс" to 1.0, "скс" to 0.9, "кс" to 0.8, "зум" to 0.6))?.action)
        assertNull(t.seriya("ru", f("плюс" to 1.0, "плюс" to 1.0, "скс" to 1.0)))          // одно «скс» в фразе — мало
        assertNull(t.seriya("ru", f("скажи" to 1.0, "скс" to 0.9, "кс" to 0.6)))
        assertEquals("klip", t.povtor("ru", f("плюс" to 1.0, "плюс" to 1.0, "клип" to 0.9, "клип" to 0.8))?.action)
        assertEquals("klip", t.povtor("ru", f("клип" to 1.0, "клип" to 1.0, "клип" to 1.0))?.action)
        assertEquals("klip", t.povtor("ru", f("клип" to 1.0, "[unk]" to 0.3, "клип" to 1.0))?.action)
        assertNull(t.povtor("ru", f("клип" to 1.0, "зум" to 1.0, "клип" to 1.0)))
        assertNull(t.povtor("ru", f("клип" to 1.0, "клип" to 0.6)))
        assertNull(t.povtor("ru", f("клип" to 1.0)))
        assertNull(t.povtor("en", f("клип" to 1.0, "клип" to 1.0)))
    }

    @Test fun neKlip() {
        assertNull(t.seriya("ru", f("кс" to 1.0)))                      // одно «кс» — английские six, sucks, next
        assertNull(t.seriya("ru", f("кс" to 1.0, "кс" to 1.0)))           // без «скс» — нет
        assertNull(t.seriya("ru", f("скс" to 0.7)))                     // неуверенно
        assertNull(t.seriya("ru", f("скс" to 0.9, "кс" to 0.5)))          // средняя 0,7, второго уверенного нет
        assertNull(t.seriya("ru", f("клик" to 1.0)))
        assertNull(t.seriya("ru", f("скорее" to 1.0)))
        assertNull(t.seriya("ru", f("[unk]" to 1.0)))
        assertNull(t.seriya("ru", emptyList()))
        assertNull(t.seriya("en", f("скс" to 1.0)))
        assertNull(Triggers(0.75, emptyMap()).seriya("ru", f("скс" to 1.0)))
    }

    @Test fun primankiIVersiya() {
        val d = Files.createTempDirectory("prim").toFile()
        KlipSlovo.zanovo(); KlipSlovo.zagruzit(d)
        assertTrue(KlipSlovo.primanki)
        val v = KlipSlovo.versiya
        assertTrue(KlipSlovo.postavitPrimanki("vykl"))
        assertTrue(KlipSlovo.versiya > v)                                // уши пересоберут грамматику
        assertFalse(KlipSlovo.postavitPrimanki("0")); assertFalse(KlipSlovo.postavitPrimanki("chush"))
        assertEquals("oba 0", java.io.File(d, KlipSlovo.FAJL).readText())
        assertTrue(KlipSlovo.postavit("klip"))
        assertEquals("klip 0", java.io.File(d, KlipSlovo.FAJL).readText())
        KlipSlovo.zanovo(); KlipSlovo.zagruzit(d)
        assertEquals(KlipSlovo.KLIP, KlipSlovo.slovo); assertFalse(KlipSlovo.primanki)
        assertTrue(KlipSlovo.postavitPrimanki("1"))
        assertEquals("klip", java.io.File(d, KlipSlovo.FAJL).readText())
        d.deleteRecursively()
    }

    @Test fun zhurnalUshej() {
        val e = Ear()
        e.zapomnit("скс кс", listOf(1.0, 0.784), ms = 5)
        e.zapomnit("[unk]", listOf(0.5)); e.zapomnit(" ", emptyList())                  // пустое и [unk] — нет
        e.zapomnit("плюс \"плюс\"", listOf(0.9, 0.9), ms = 6)
        assertEquals("[{\"ms\":5,\"t\":\"скс кс\",\"c\":[1.00,0.78]},{\"ms\":6,\"t\":\"плюс плюс\",\"c\":[0.90,0.90]}]", e.slyshalJson())
        repeat(Ear.SLYSHAL + 5) { e.zapomnit("кс", listOf(1.0), ms = 100L + it) }
        assertEquals(Ear.SLYSHAL, e.slyshalJson().split("\"t\"").size - 1)
        assertTrue(e.slyshalJson().endsWith("{\"ms\":134,\"t\":\"кс\",\"c\":[1.00]}]"))
        e.zapomnit("скс кс", listOf(1.0, 1.0), ms = 200, fraza = true)               // 2.8.19: посреди фразы — с меткой
        assertTrue(e.slyshalJson().endsWith("{\"ms\":200,\"t\":\"скс кс\",\"c\":[1.00,1.00],\"fraza\":true}]"))
    }

    /** 2.8.20: проба на время теста — сама кончается, счёт с нуля у новой пробы, json показывает остаток и счёт. */
    @Test fun proba() {
        KlipSlovo.zanovo()
        try {
            val t = 1_000_000L
            assertFalse(KlipSlovo.proba(t))
            assertEquals("{\"slovo\":\"oba\",\"fraza\":\"кс-кс-кс или клип клип\",\"primanki\":true,\"porog\":null,\"varianty\":\"strogo\"}", KlipSlovo.json(t))
            assertTrue(KlipSlovo.postavitProbu(10.0, t))
            assertTrue(KlipSlovo.proba(t + 599_000)); assertFalse(KlipSlovo.proba(t + 600_000))   // ровно 10 минут
            KlipSlovo.probaUslyshal(); KlipSlovo.probaUslyshal()
            assertTrue(KlipSlovo.json(t + 60_000).endsWith(",\"proba\":{\"sek\":540,\"slyshal\":2}}"))
            assertTrue(KlipSlovo.json(t + 700_000).endsWith(",\"proba\":{\"sek\":0,\"slyshal\":2}}"))   // итог остаётся
            assertTrue(KlipSlovo.postavitProbu(0.5, t + 700_000))                                   // меньше минуты — минута
            assertTrue(KlipSlovo.proba(t + 759_000)); assertFalse(KlipSlovo.proba(t + 760_000))
            assertEquals(0, KlipSlovo.probaSchet)                                                    // новая проба — с нуля
            assertTrue(KlipSlovo.postavitProbu(999.0, t)); assertTrue(KlipSlovo.proba(t + 3_599_000))   // до 60 минут
            assertFalse(KlipSlovo.proba(t + 3_600_000))
            assertTrue(KlipSlovo.postavitProbu(0.0, t)); assertFalse(KlipSlovo.proba(t))             // кончить сразу
            assertFalse(KlipSlovo.postavitProbu(0.0, t)); assertFalse(KlipSlovo.postavitProbu(null, t))
            assertEquals(KlipSlovo.OBA, KlipSlovo.slovo)                                             // слово не трогает
        } finally { KlipSlovo.zanovo() }
    }

    @Test fun porogIVseVarianty() {                    // 2.8.26: файл Плюса 02.12 — ловится ~50 %, считать все варианты
        KlipSlovo.zanovo()
        assertNull(t.seriya("ru", f("скс" to 0.56)))                                   // как было: 0,56 < 0,75
        assertTrue(KlipSlovo.postavitPorog("0.5", "vse"))
        val por = KlipSlovo.porogIli(t.minConf)
        assertEquals(0.5, por, 1e-9)
        assertEquals(Triggers.SKS, t.seriya("ru", f("скс" to 0.56), por, KlipSlovo.vse)?.action)
        assertEquals(Triggers.SKS, t.seriya("ru", f("кс" to 0.75, "кс" to 0.66), por, true)?.action)   // «кс кс» — тоже
        assertNull(t.seriya("ru", f("кс" to 0.9), por, true))                           // одно «кс» — нет
        assertEquals(1, t.slovKlipa("ru", f("кс" to 0.53), por))
        assertFalse(KlipSlovo.nakopit(1, 1000)); assertTrue(KlipSlovo.nakopit(1, 5000))  // два «кс» в разных итогах за 6 с
        assertFalse(KlipSlovo.nakopit(1, 20_000)); assertFalse(KlipSlovo.nakopit(1, 27_000))   // далеко друг от друга — нет
        assertTrue(KlipSlovo.json().contains("\"porog\":0.5,\"varianty\":\"vse\""))
        assertFalse(KlipSlovo.postavitPorog("0.5", "vse"))                             // то же — без изменений
        KlipSlovo.postavitPorog("net", "strogo"); assertEquals(0.75, KlipSlovo.porogIli(0.75), 1e-9)
        KlipSlovo.zanovo()
    }
}
