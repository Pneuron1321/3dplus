package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.8.29 «Музыка = дека A» (Александр 08.12: «play означает play на первой деке»; 09.12: «одобряю»). */
class MuzDekaTest {
    private val kat = MuzKatalog(listOf("vice", "pixel"), listOf(
        MuzKatalog.Trek("Vice City Nights", 200.0, "Kevin MacLeod", listOf("vice")),
        MuzKatalog.Trek("Neon Highway", 180.0, "", listOf("vice", "pixel")),
        MuzKatalog.Trek("Pixel Rush", 150.0, "", listOf("pixel")),
        MuzKatalog.Trek("Net na dekah", 100.0, "", listOf("vice"))), aktivnyy = "vice")
    private val naDekah = listOf("Neon Highway", "Pixel Rush", "Vice City Nights")

    @Test fun ocheredPoPleylistu() {
        assertEquals(listOf("Vice City Nights", "Neon Highway"), MuzDeka.ochered(kat, "vice", naDekah))   // порядок каталога, только что на деках
        assertEquals(naDekah, MuzDeka.ochered(kat, "", naDekah))                                         // все
        assertEquals(naDekah, MuzDeka.ochered(kat, "nет такого", naDekah))
        assertEquals(naDekah, MuzDeka.ochered(null, "vice", naDekah))
    }

    @Test fun sleduyushchiyIPredydushchiy() {
        val o = listOf("A1", "B2", "C3")
        assertEquals("A1", MuzDeka.sleduyushchiy(o, ""))
        assertEquals("C3", MuzDeka.sleduyushchiy(o, "b2"))                  // без регистра
        assertEquals("A1", MuzDeka.sleduyushchiy(o, "C3"))                  // по кругу
        assertEquals("C3", MuzDeka.predydushchiy(o, "A1"))
        assertEquals("A1", MuzDeka.predydushchiy(o, "нет"))
        assertNull(MuzDeka.sleduyushchiy(emptyList(), "A1"))
    }

    @Test fun skorost() {
        assertEquals(1.05, MuzDeka.skorost(1.0, "+")!!, 1e-9)
        assertEquals(0.95, MuzDeka.skorost(1.0, "-")!!, 1e-9)
        assertEquals(2.0, MuzDeka.skorost(1.0, "2")!!, 1e-9)                // 2.8.29: дека тянет до 2× (как было у muzyka)
        assertEquals(1.25, MuzDeka.skorost(1.0, "1,25")!!, 1e-9)
        assertNull(MuzDeka.skorost(1.0, "быстро"))
    }

    @Test fun konecTrekaSchitaetsya() {
        val d = DekaZvuk("A")
        val v = d.nachat("T", 1L, 4800L)
        d.dopisat(v, ShortArray(2 * 4800) { 100 }, 4800); d.zakonchit(v)
        d.igraet = true
        repeat(10) { d.vzyat(1024, FloatArray(1024), FloatArray(1024), 1f, 1f) }
        assertFalse(d.igraet)
        assertEquals(1, d.konchilsya)                                       // музыка на деке A — следующий трек
    }

    /** Fon без Android: ▶/⏸ шторки и пульта — это ▶/⏸ деки A; скорость, «по кругу», громкость, перемотка — её. */
    @Test fun komandyMuzykiNaDekeA() {
        val dir = File.createTempFile("muz", "").apply { delete(); mkdirs(); deleteOnExit() }
        val f = Fon(dir, File(dir, "fon-nastroyki"))
        val a = f.miks.deki.a
        assertEquals("мост не запущен", f.komandaMuzyki("vkl", "Neon"))    // без Android трек не загрузить
        val v = a.nachat("Neon Highway", 5L, 48_000L * 60)
        a.dopisat(v, ShortArray(2 * 48_000 * 60) { 500 }, 48_000 * 60); a.zakonchit(v)
        f.komandaMuzyki("pusk")
        assertTrue(a.igraet); assertTrue(f.muzVkl)
        assertTrue(f.muzykaSostoyanie().contains("\"igraet\":true"))
        assertTrue(f.muzykaSostoyanie().contains("\"trek\":\"Neon Highway\""))
        f.komandaMuzyki("pusk")
        assertFalse(a.igraet)                                               // второе нажатие — пауза, место то же
        f.komandaMuzyki("poz", "0:30")
        assertEquals(30_000.0, a.pozMs.toDouble(), 50.0)
        f.komandaMuzyki("pusk"); f.komandaMuzyki("pred")                    // > 3 с — трек сначала
        f.miks.deki.a.igraet = false
        assertEquals("скорость 1.1×", f.komandaMuzyki("skorost", "1.1"))
        assertEquals(0.1f, a.temp, 1e-4f)
        f.komandaMuzyki("povtor", "1"); assertTrue(a.povtor); assertTrue(f.muzPovtor)
        f.komandaMuzyki("gromkost", "40"); assertEquals(0.4f, f.miks.deki.kanal[0], 1e-3f)
        f.komandaMuzyki("stop"); assertFalse(a.igraet)
        val m = f.muzPoz()!!
        assertEquals(60.0, m.second, 0.1); assertEquals(1.1, m.third, 1e-4)
        assertTrue(f.muzyka(mapOf("k" to "stop")).contains("\"soobshchenie\":\"пауза\""))
    }
}
