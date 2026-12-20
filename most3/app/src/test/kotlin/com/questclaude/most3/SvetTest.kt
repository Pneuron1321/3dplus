package com.questclaude.most3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.3.3 свет входа в игру: портал и дыхание по возврату в окно, вкл/выкл, близнец формулы моста 2. */
class SvetTest {
    @Test fun poVozvratu() {
        assertNull(SvetMost3.poVozvratu(800))
        assertEquals(SvetPerehod.FOKUS, SvetMost3.poVozvratu(5_000))
        assertEquals(SvetPerehod.VHOD, SvetMost3.poVozvratu(60_000))
    }

    @Test fun fokusZapuskaetSvet() {
        SvetMost3.vkl = true; SvetMost3.tajmer.stop()
        SvetMost3.fokus(true, 0)                                  // первый фокус без ухода — ничего
        assertFalse(SvetMost3.tajmer.idet)
        SvetMost3.fokus(false, 1_000); SvetMost3.fokus(true, 4_000)
        assertTrue(SvetMost3.tajmer.idet); assertEquals(SvetPerehod.FOKUS, SvetMost3.tajmer.vid)
        SvetMost3.fokus(false, 10_000); SvetMost3.fokus(true, 40_000)
        assertEquals(SvetPerehod.VHOD, SvetMost3.tajmer.vid)
        assertNull(SvetMost3.tajmer.t(40_000 + SvetPerehod.VHOD_MS))  // кончился — погас
        SvetMost3.upr("vykl", 0)
        SvetMost3.fokus(false, 50_000); SvetMost3.fokus(true, 90_000)
        assertFalse(SvetMost3.tajmer.idet)                         // выключен — тихо
        SvetMost3.pervyjKadr(0); assertFalse(SvetMost3.tajmer.idet)
        assertTrue(SvetMost3.upr("proba", 100).contains("\"idet\":true"))
        SvetMost3.vkl = true
    }

    @Test fun portalIzTemnoty() {
        val o = FloatArray(4)
        SvetPerehod.piksel(0.02f, 0.02f, 16f / 9f, 0.3f, SvetPerehod.VHOD, o); assertEquals(1f, o[3], 1e-3f)
        SvetPerehod.piksel(0.5f, 0.5f, 16f / 9f, 0.5f, SvetPerehod.VHOD, o); assertEquals(0f, o[3], 1e-3f)
        assertTrue(SvetPerehod.GLSL.contains("vec4 svet("))
    }
}
