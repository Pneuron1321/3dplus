package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MikrofonZhivTest {
    private val nol = ShortArray(1600)
    private val shum = ShortArray(1600) { (it % 3 - 1).toShort() }

    @Test fun oshibkaOtkryvaetZanovo() {
        val m = MikrofonZhiv(); var t = 100_000L
        assertFalse(m.umer(1600, shum, t)); assertFalse(m.umer(-6, nol, t)); assertTrue(m.umer(-6, nol, t + 500))
        assertFalse(m.umer(-6, nol, t + 1100)); assertTrue(m.umer(-6, nol, t + 4000)); assertEquals(2, m.raz)
    }

    @Test fun nuliIZhivoj() {
        val m = MikrofonZhiv(); var raz = 0
        for (i in 0..299) if (m.umer(1600, nol, 100_000L + i * 100)) raz++
        assertEquals(2, raz)                            // 30 с нулей — на 5-й и 20-й секунде
        for (i in 300..900) assertFalse(m.umer(1600, shum, 100_000L + i * 100))
    }
}
