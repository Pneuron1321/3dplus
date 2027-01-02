package com.questclaude.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** 2.8.21 запись DJ-пульта — смесь без Android: голос 16 → 48 кГц без щелчков между кусками, стерео, громкость, время. */
class DjZapisTest {
    @Test fun golos48() {
        val pred = shortArrayOf(0)
        val s = DjZapis.Miks.golos48(shortArrayOf(300, 600), 2, pred)
        assertEquals(12, s.size)                                             // 2 отсчёта → 6 кадров стерео
        val g = DjZapis.GOLOS
        val l = (0 until 6).map { s[2 * it].toInt() }
        assertEquals(listOf(100f * g, 200f * g, 300f * g, 400f * g, 500f * g, 600f * g).map { Math.round(it) }, l)
        assertEquals(Math.round(300 * g).toShort(), s[4]); assertEquals(s[4], s[5])   // каналы одинаковые
        assertEquals(600.toShort(), pred[0])
        val s2 = DjZapis.Miks.golos48(shortArrayOf(600), 1, pred)          // следующий кусок — от прошлого отсчёта
        assertEquals(Math.round(600 * g).toShort(), s2[0])
        assertEquals(0, DjZapis.Miks.golos48(shortArrayOf(), 0, pred).size)
    }

    @Test fun stereoIGromkost() {
        assertArrayEquals(shortArrayOf(5, 5, -7, -7), DjZapis.Miks.izMono(shortArrayOf(5, -7)))
        val s = DjZapis.Miks.stereo(floatArrayOf(1000f, 99999f), floatArrayOf(-1000f, -99999f), 2)
        assertEquals(1000.toShort(), s[0]); assertEquals((-1000).toShort(), s[1])
        assertEquals(true, s[2] in 30000..32767 && s[3] in -32768..-30000)   // мягко срезано, без переворота
        assertEquals(0.5f, DjZapis.Miks.uroven(shortArrayOf(100, -16384, 50)), 1e-4f)
        assertEquals("02:15", DjZapis.Miks.vremya(135)); assertEquals("1:02:15", DjZapis.Miks.vremya(3735))
        assertEquals(960, DjZapis.BLOK)                                      // 20 мс при 48 кГц
    }
}
