package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.24: список «как файлы» — метки плейлистов степенями, папки, информация; полоска трека по очереди моста. */
class MuzKatalogTest {
    private val k = MuzKatalog.izJson("""{"pleylisty":["vice","pixel","tekhno"],"aktivnyy":"","treki":[
        {"imya":"Vice City Nights","dlit":245.4,"avtor":"Kevin MacLeod (CC BY 4.0)","pl":["vice","tekhno"]},
        {"imya":"Pixel Rush","dlit":0,"avtor":"","pl":["pixel"]},
        {"imya":"Odinokij","dlit":61,"avtor":"Ann (CC0)","pl":[]}]}""")!!

    @Test fun metkiStepenyamiICveta() {
        assertEquals("¹³", k.metki("Vice City Nights")); assertEquals("²", k.metki("pixel rush")); assertEquals("", k.metki("Odinokij"))
        assertEquals("¹²", MuzKatalog.stepen(12)); assertEquals(listOf(1, 3), k.nomera("Vice City Nights"))
        assertEquals(MuzKatalog.CVETA[0], MuzKatalog.cvet(1)); assertEquals(MuzKatalog.CVETA[0], MuzKatalog.cvet(9))
    }

    @Test fun infoIPapki() {
        assertEquals("4:05 · Kevin MacLeod (CC BY 4.0)", k.info("Vice City Nights"))
        assertEquals("", k.info("Pixel Rush")); assertEquals("", k.info("нет такого"))
        assertEquals(listOf("Vice City Nights"), k.vPapke("tekhno").map { it.imya })
        assertEquals(listOf("Odinokij"), k.vPapke(MuzKatalog.BEZ).map { it.imya })
        assertEquals(3, k.vPapke("").size)
        assertNull(MuzKatalog.izJson("мусор"))
    }

    @Test fun poloskaTrekaPoOcheredi() {
        val s = """{"igraet":true,"poz_konec":100.0,"dlit_s":245.4,"skorost":1.25}"""
        val p = MuzKatalog.poz(s, 8.0)!!
        assertEquals(90.0, p.first, 1e-9); assertEquals(245.4, p.second, 1e-9); assertEquals(1.25, p.third, 1e-9)
        assertEquals(0.0, MuzKatalog.poz(s, 200.0)!!.first, 1e-9)                  // не меньше нуля
        assertNull(MuzKatalog.poz("""{"igraet":false,"poz_konec":10,"dlit_s":20}""", 1.0))
        assertNull(MuzKatalog.poz("""{"igraet":true,"trek":"x"}""", 1.0))            // старый плеер — без полоски
        assertEquals("1.25×", MuzKatalog.skorostStr(1.25)); assertEquals("1×", MuzKatalog.skorostStr(1.0))
        assertEquals(0.5, MuzKatalog.skorost("""{"skorost":0.1}"""), 1e-9)
    }
}
