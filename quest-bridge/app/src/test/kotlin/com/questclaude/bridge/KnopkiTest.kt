package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.42: кнопки гостей и канал «кнопка моста → скрипт шлема». */
class KnopkiTest {
    private var now = 1_000_000L
    private val kn = Knopki { now }
    private val v = VhodGostej { now }
    private fun k(est: Boolean = true, otkryta: Boolean = false, ssylka: Boolean = false, zhdut: List<String> = emptyList(), vnutri: Int = 0, sam: Boolean = false) =
        VhodGostej.Komnata(est, otkryta, ssylka, zhdut, vnutri, sam)

    @Test fun skriptZabiraetNazhatieOdinRaz() {
        assertFalse(kn.slushayut())
        val n = Regex("\"posl\":(\\d+)").find(kn.otvet(-1, 0))!!.groupValues[1].toLong()
        assertTrue(kn.slushayut())
        kn.nazhat("gosti_start")
        val o = kn.otvet(n, 5000) { now += it }
        assertTrue(o, o.contains("\"chto\":\"gosti_start\""))
        assertEquals("{\"posl\":1,\"knopki\":[]}", kn.otvet(1, 1000) { now += it })
        now += 40_000
        assertFalse(kn.slushayut())                                  // Плюс закрылся — кнопка об этом скажет
    }

    @Test fun staroeNazhatieNeVypolnyaetsya() {
        kn.nazhat("gosti_start"); now += 31_000                       // шлем спал: через полминуты открывать уже не к месту
        assertEquals("{\"posl\":1,\"knopki\":[]}", kn.otvet(0, 0))
    }

    @Test fun vhodDlyaGostej() {
        assertFalse(v.nazhali(k(est = false), true)); assertTrue(v.soobshchenie.contains("ВСЁ СРАЗУ"))
        assertFalse(v.nazhali(k(), false)); assertTrue(v.soobshchenie.contains("Плюс не запущен"))
        assertTrue(v.nadpisVhod(k()).contains("ОТКРЫТЬ ВХОД"))
        assertTrue(v.nazhali(k(), true)); assertEquals("", v.soobshchenie)
        assertTrue(v.nadpisVhod(k(otkryta = true)).contains("ОТКРЫВАЮ"))
        assertTrue(v.nadpisVhod(k(otkryta = true, ssylka = true)).contains("ОТКРЫТ"))
        assertFalse(v.nazhali(k(otkryta = true, ssylka = true), true))      // уже открыт — второй туннель не просим
    }

    @Test fun ssylkaNePoyavilas() {
        v.nazhali(k(), true); now += VhodGostej.ZHDAT_MS + 1
        assertTrue(v.nadpisVhod(k(otkryta = true)).contains("ОТКРЫТЬ ВХОД"))
        assertTrue(v.soobshchenie.contains("не появилась"))
        assertTrue(v.nazhali(k(otkryta = true), true))                        // можно ещё раз
    }

    @Test fun ktoZhdyot() {
        assertTrue(v.nadpisVpustit(k()).contains("никто не ждёт"))
        assertTrue(v.nadpisVpustit(k(zhdut = listOf("Макс"))).contains("Макс — ждёт"))
        assertTrue(v.nadpisVpustit(k(zhdut = listOf("Макс", "Лена"))).contains("Макс, Лена — ждут"))
        assertTrue(v.nadpisVpustit(k(otkryta = true, sam = true)).contains("входят сами"))
        assertTrue(v.nadpisVpustit(k(vnutri = 2)).contains("внутри — 2"))
    }

    @Test fun kamera() {
        assertEquals("🙈 КАМЕРА СКРЫТА" to "📷 ПОКАЗАТЬ КАМЕРУ", KnopkiKamery.nadpisi(true, true))
        assertEquals("🙈 СКРЫТЬ КАМЕРУ", KnopkiKamery.nadpisi(false, true).first)
        assertTrue(KnopkiKamery.nadpisi(false, false).second.contains("НЕ ПОДКЛЮЧЁН"))
    }
}
