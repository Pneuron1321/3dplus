package com.questclaude.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.30: страница в эфире — адрес, место в кадре, Плюс 15 % в своём углу, экран страницы. */
class StranicaMestoTest {
    @Test fun adresa() {
        assertEquals("https://www.twitch.tv/3xsks_fu_gun", StranicaMesto.adres("https://www.twitch.tv/3xsks_fu_gun"))
        assertEquals("https://wikipedia.org", StranicaMesto.adres("wikipedia.org"))
        assertEquals("https://ru.wikipedia.org/wiki/Quest", StranicaMesto.adres("ru.wikipedia.org/wiki/Quest"))
        assertEquals(StranicaMesto.POISK + "%D0%BF%D0%BE%D0%B3%D0%BE%D0%B4%D0%B0+%D0%97%D0%B0%D0%B3%D1%80%D0%B5%D0%B1",
            StranicaMesto.adres("погода Загреб"))                                // слова — поиск
        assertTrue(StranicaMesto.adres("news: today")!!.startsWith(StranicaMesto.POISK))
        for (nelzya in listOf("javascript:alert(1)", "file:///sdcard/x.html", "intent://scan/#Intent;end", "data:text/html,hi",
            "content://com.questclaude.bridge2.apk/x.apk", "http://localhost:8766/status", "http://127.0.0.1:7681",
            "http://192.168.1.5/", "http://10.0.0.1", "http://172.20.1.1", "http://plus.local:8770/klipy", "localhost:8766", ""))
            assertNull(nelzya, StranicaMesto.adres(nelzya))
        assertTrue(StranicaMesto.mozhno("http://172.32.0.1/"))                    // 172.32 — уже не домашняя
        assertFalse(StranicaMesto.mozhno("ftp://example.com"))
    }

    @Test fun ugolGdePlyus() {
        assertEquals("ln", StranicaMesto.ugolPlusa(floatArrayOf(44f, 702f, 240f, 376f)))      // дома: внизу слева
        assertEquals("pn", StranicaMesto.ugolPlusa(floatArrayOf(1668f, 702f, 240f, 376f)))
        assertEquals("pv", StranicaMesto.ugolPlusa(floatArrayOf(1668f, 12f, 240f, 376f)))
    }

    @Test fun mestoStranicy() {
        assertArrayEquals(floatArrayOf(0f, 0f, 1920f, 1080f), StranicaMesto.mesto("ves", "pn", 0.42f), 0.01f)
        val r = StranicaMesto.mesto("ugol", "pv", 0.42f)
        assertEquals(806.4f, r[2], 0.01f); assertEquals(453.6f, r[3], 0.01f)                // 16:9
        assertEquals(1920f - 12f, r[0] + r[2], 0.01f); assertEquals(12f, r[1], 0.01f)      // правый верх, отступ 12
        val n = StranicaMesto.mesto("ugol", "ln", 0.9f)                                   // больше 70 % — 70 %
        assertEquals(1344f, n[2], 0.01f); assertEquals(12f, n[0], 0.01f); assertEquals(1080f - 12f, n[1] + n[3], 0.01f)
        val m720 = StranicaMesto.mesto("ugol", "pn", 0.42f, 1280f, 720f)                  // 720p — так же, в масштабе
        assertEquals(1280f - 8f, m720[0] + m720[2], 0.01f)
    }

    @Test fun obhodKamery() {                                            // окно камеры справа внизу — страница рядом, не под ним
        val kam = floatArrayOf(1573f, 600f, 270f, 480f)
        val r = StranicaMesto.obojti(StranicaMesto.mesto("ugol", "pn", 0.42f), kam)
        assertEquals(1573f - 12f, r[0] + r[2], 0.01f)                                    // слева от окна, зазор 12
        assertEquals(1080f - 12f, r[1] + r[3], 0.01f)                                    // низ — на месте
        val v = StranicaMesto.mesto("ugol", "pv", 0.42f)
        assertArrayEquals(v, StranicaMesto.obojti(v, kam), 0.01f)                        // не пересекает — как была
        val bolshaya = floatArrayOf(0f, 0f, 1920f, 1080f)                                // некуда — как была (камера поверх)
        assertArrayEquals(StranicaMesto.mesto("ugol", "pn", 0.7f), StranicaMesto.obojti(StranicaMesto.mesto("ugol", "pn", 0.7f), bolshaya), 0.01f)
        assertArrayEquals(v, StranicaMesto.obojti(v, null), 0.01f)
    }

    @Test fun plusMenshe85() {
        val p = floatArrayOf(1668f, 692f, 240f, 376f)                                     // справа внизу
        val m = StranicaMesto.plusMalo(p, 0.15f, StranicaMesto.ugolPlusa(p))
        assertEquals(36f, m[2], 0.01f); assertEquals(56.4f, m[3], 0.01f)                   // на 85 % меньше
        assertEquals(p[0] + p[2], m[0] + m[2], 0.01f); assertEquals(p[1] + p[3], m[1] + m[3], 0.01f)   // в своём углу
        val v = StranicaMesto.plusMalo(floatArrayOf(44f, 12f, 240f, 376f), 0.15f, "lv")
        assertEquals(44f, v[0], 0.01f); assertEquals(12f, v[1], 0.01f)
        assertArrayEquals(p, StranicaMesto.plusMalo(p, 1f, "pn"), 0.01f)                 // 100 % — как был
    }

    @Test fun ekran() {
        assertArrayEquals(intArrayOf(1920, 1080, 240), StranicaMesto.ekran("ves", 1f))
        assertArrayEquals(intArrayOf(1280, 720, 320), StranicaMesto.ekran("ugol", 1f))
        assertArrayEquals(intArrayOf(1280, 720, 640), StranicaMesto.ekran("ugol", 5f))     // масштаб — до 2×
    }
}
