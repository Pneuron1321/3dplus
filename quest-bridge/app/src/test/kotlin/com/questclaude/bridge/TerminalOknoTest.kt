package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.8.33 «Плюс · Терминал»: стик → шаги колеса (вверх — минус, дробное копится, без рывков), JS колеса над xterm (ttyd),
 * страница «не отвечает» с тем, что поставить. Вживую цепочка ttyd → tmux проверена на стенде Chromium (docs/SOSTOYANIE 16.12).
 */
class TerminalOknoTest {
    @Test fun stikVShagi() {
        val p = TerminalProkrutka()
        assertEquals(0, p.shag(0.02f))                                           // дрожь стика — мимо
        var vverh = 0
        repeat(10) { vverh += p.shag(0.4f) }                                     // стик вверх 10 событий по 0,4
        assertTrue("вверх: $vverh", vverh in -7..-6)                              // 10 × 0,4 × 1,6 = 6,4
        var vniz = 0
        repeat(5) { vniz += p.shag(-1f) }
        assertTrue("вниз: $vniz", vniz in 7..9)
        assertEquals(0, p.shag(Float.NaN))
        assertEquals(12, TerminalProkrutka(100f).shag(-1f))                       // одним событием — не больше 12
    }

    @Test fun jsKolesa() {
        val j = TerminalProkrutka.js(-5)
        assertTrue(j.contains("new WheelEvent('wheel'") && j.endsWith("(-5)"))
        assertTrue(j.contains(".xterm-screen"))
        assertTrue(TerminalProkrutka.js(100000).endsWith("(${TerminalProkrutka.V_KONEC})"))
        assertEquals("http://127.0.0.1:7681/", TerminalProkrutka.ADRES)          // только lo — наружу не видно
    }

    @Test fun podskazka() {
        val h = TerminalProkrutka.podskazka("net::ERR_CONNECTION_REFUSED <x>")
        assertTrue(h.contains("! apt install -y ttyd") && h.contains("/exit"))
        assertTrue(h.contains("net::err_connection_refused &lt;x>"))
    }
}
