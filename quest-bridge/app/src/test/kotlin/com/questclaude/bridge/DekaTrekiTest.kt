package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 2.8.24: Плюс ставит трек на деку по словам — поиск по имени, буква деки, время места. */
class DekaTrekiTest {
    private val sp = listOf("Vice City Nights", "Vice City Nights (remix)", "Pixel_Rush", "plus-studiya-2026-12-02-1730",
        "Ёлки-палки", "Neon Drive")

    private fun n(s: String) = DekaTreki.nayti(sp, s) { it }

    @Test fun tochnoeImyaVazhneeNachala() {
        assertEquals(listOf("Vice City Nights"), n("vice city nights"))      // точное — один, хотя начало подходит двум
        assertEquals(listOf("Vice City Nights", "Vice City Nights (remix)"), n("vice city"))  // два — Плюс уточнит
        assertEquals(listOf("Vice City Nights (remix)"), n("vice remix"))    // все слова внутри
    }

    @Test fun znakiIYoNeMeshayut() {
        assertEquals(listOf("Pixel_Rush"), n("pixel rush"))
        assertEquals(listOf("Ёлки-палки"), n("елки палки"))
        assertEquals(listOf("plus-studiya-2026-12-02-1730"), n("studiya 1730"))
        assertEquals(emptyList<String>(), n("drive neon x"))
        assertEquals(emptyList<String>(), n("  "))
    }

    @Test fun bukvaDeki() {
        for (s in listOf("a", "A", "а", "1")) assertEquals(s, 0, DekaTreki.nomerDeki(s))
        for (s in listOf("b", "B", "б", "Б", "в", "бэ", "би", "2")) assertEquals(s, 1, DekaTreki.nomerDeki(s))
        for (s in listOf("c", "C", "с", "си", "3")) assertEquals(s, 2, DekaTreki.nomerDeki(s))     // 2.8.29: четыре деки
        for (s in listOf("d", "D", "д", "ди", "4")) assertEquals(s, 3, DekaTreki.nomerDeki(s))
        assertNull(DekaTreki.nomerDeki("e")); assertNull(DekaTreki.nomerDeki(null))
    }

    @Test fun mestoVremenem() {
        assertEquals(95.0, MuzKatalog.sekundy("95")!!, 1e-9)
        assertEquals(95.0, MuzKatalog.sekundy("1:35")!!, 1e-9)
        assertEquals(0.5, MuzKatalog.sekundy("0.5")!!, 1e-9)
        assertNull(MuzKatalog.sekundy("1:75")); assertNull(MuzKatalog.sekundy("-3")); assertNull(MuzKatalog.sekundy("x"))
    }
}
