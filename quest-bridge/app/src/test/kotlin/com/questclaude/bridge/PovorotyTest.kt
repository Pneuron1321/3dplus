package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PovorotyTest {
    @Test fun schitaetDvizhenie() {
        val p = Povoroty()
        assertNull(p.zaMinutu(1000)); assertNull(p.zamer(1000))
        var t = 1_000_000L
        p.azimut(t, 350f)
        // четверть оборота через север за секунду
        for (i in 1..30) { t += 33; p.azimut(t, Radar.norm(350f + 3f * i)) }
        assertEquals(90, p.zaMinutu(t))
        assertEquals(0, p.zamer(t))
        // дрожь датчика — не движение
        for (i in 1..900) { t += 66; p.azimut(t, 80f + (if (i % 2 == 0) 0.2f else -0.2f)) }
        assertEquals(0, p.zaMinutu(t))
        assertTrue("${p.zamer(t)}", p.zamer(t)!! in 58..61)
        // медленный поворот не теряется
        for (i in 1..100) { t += 100; p.azimut(t, 80f + 0.3f * i) }
        assertTrue("${p.zaMinutu(t)}", p.zaMinutu(t)!! in 28..31)
        assertTrue("${p.zamer(t)}", p.zamer(t)!! <= 3)
        p.sbrosit(); assertNull(p.zamer(t))
    }
}
