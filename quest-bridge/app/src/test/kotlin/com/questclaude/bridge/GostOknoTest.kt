package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 2.8.31 окно «Плюс · Гость»: решения окна и проводка второго декодера. MediaCodec на JVM нет — его «не создан» и есть
 * знак, что кадр дошёл до декодера окна; поверхность — пустышка в обход конструктора (окну важна только она сама).
 */
class GostOknoTest {
    private val h264Klyuch = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0, 0x1e, 0x11, 0, 0, 0, 1, 0x68, 0xce.toByte(), 0x3c, 0x80.toByte(),
        0, 0, 0, 1, 0x65, 0x88.toByte(), 0x84.toByte(), 0x21)

    /** android.view.Surface — пустышка в обход конструктора; на столе без android.jar в тестах — null (проверка пропускается). */
    private val klassPoverhnosti: Class<*>? = try { Class.forName("android.view.Surface") } catch (e: Throwable) { null }

    private fun pustayaPoverhnost(): Any {
        val u = Class.forName("sun.misc.Unsafe")
        val f = u.getDeclaredField("theUnsafe").apply { isAccessible = true }
        return u.getMethod("allocateInstance", Class::class.java).invoke(f.get(null), klassPoverhnosti) as Any
    }

    /** okno(v, s, id) — отражением: тест компилируется и без android.jar. */
    private fun okno(v: GostiVideo, s: Any?, id: Int) {
        GostiVideo::class.java.getMethod("okno", klassPoverhnosti, Int::class.javaPrimitiveType, Function2::class.java).invoke(v, s, id, null)
    }

    @Test fun vpisat() {
        assertEquals(640 to 360, GostOknoRamka.vpisat(1280, 720, 640, 400))    // лёжа — поля сверху и снизу
        assertEquals(225 to 400, GostOknoRamka.vpisat(360, 640, 640, 400))     // телефон стоя — поля по бокам
        assertEquals(400 to 400, GostOknoRamka.vpisat(240, 240, 640, 400))
        assertEquals(1 to 1, GostOknoRamka.vpisat(1, 1000, 1, 1))
    }

    @Test fun nadpisi() {
        val s = GostOknoRamka::status
        assertEquals("Гости закрыты — мост не запущен", s(false, null, false, false, false, 0))
        assertEquals("Гостей пока нет", s(true, null, false, false, false, 0))
        assertEquals("Оля: камера выключена модератором", s(true, "Оля", true, true, true, 0))
        assertEquals("Оля: камера выключена", s(true, "Оля", false, false, true, 0))
        assertEquals("Оля: жду картинку…", s(true, "Оля", true, false, false, 9))
        assertEquals("", s(true, "Оля", true, false, true, 2))                   // идёт — надписи нет
        assertEquals("Оля: картинка не идёт (связь?)", s(true, "Оля", true, false, true, 3))
    }

    @Test fun dekoderOkna() {
        assumeTrue("нет android.jar в тестах (стол; в CI — есть)", klassPoverhnosti != null)
        val prosili = mutableListOf<Int>()
        val v = GostiVideo { id -> prosili += id }
        v.kadr(5, true, h264Klyuch, 0, h264Klyuch.size, 'h')                   // ни эфира, ни окна — ничего
        assertNull(v.oshibka); assertTrue(prosili.isEmpty())
        val s = pustayaPoverhnost()
        okno(v, s, 5)
        assertEquals(listOf(5), prosili)                                       // новое окно — сразу просим ключевой кадр
        assertEquals(5, v.oknoId)
        v.kadr(7, true, h264Klyuch, 0, h264Klyuch.size, 'h')                   // другой гость — мимо окна
        assertNull(v.oshibka)
        v.kadr(5, true, h264Klyuch, 0, h264Klyuch.size, 'h')                   // его кадр — в декодер окна (и без эфира)
        assertTrue(v.oshibka, v.oshibka!!.contains("не создан"))
        okno(v, s, 5); assertEquals(listOf(5), prosili)                         // то же окно, тот же гость — ничего заново
        okno(v, s, 7); assertEquals(listOf(5, 7), prosili); assertEquals(7, v.oknoId)   // листнул — другой гость
        v.ubrat(7); assertEquals(-1, v.oknoId)                                  // ушёл — декодер окна отпущен
        okno(v, s, 5); assertEquals(5, v.oknoId)
        okno(v, null, -1); assertEquals(-1, v.oknoId)                            // окно скрыли
        val n = prosili.size
        v.kadr(5, true, h264Klyuch, 0, h264Klyuch.size, 'h'); assertEquals(n, prosili.size)
        okno(v, s, -1); assertEquals(-1, v.oknoId)                               // гостей нет — декодера нет
    }

    /** Ссылка гостя в мосте: ключ гостя (не модератора и не хозяина), на экране — без ключа; без туннеля — нет. */
    @Test fun ssylkaGostya() {
        val dir = java.io.File.createTempFile("gosti", "").apply { delete(); mkdirs(); deleteOnExit() }
        val g = Gosti(dir) { null }
        assertNull(g.ssylkaGostya())
        g.adres("https://abc-def.trycloudflare.com/")
        val s = g.ssylkaGostya()!!
        assertTrue(s, s.startsWith("https://abc-def.trycloudflare.com/#k="))
        assertTrue(s, !s.contains("&r="))                                      // не пульт хозяина и не модератор
        val k = s.substringAfter("#k=")
        assertEquals(16, k.length)
        assertTrue(g.komnata.ssylkiJson().contains("\"gost\":\"$s\""))
        assertEquals("https://abc-def.trycloudflare.com/#k=••••", Ssylki.bezKlyucha(s))
        assertTrue(!Ssylki.bezKlyucha(s).contains(k))
        assertTrue(Ssylki.podpisGost(false, false).contains("ОТКРЫТЬ ВХОД"))
        assertTrue(Ssylki.podpisGost(true, false).contains("Впускаешь ты"))
        g.adres(null); assertNull(g.ssylkaGostya())                           // туннель закрыт — ссылки нет
    }
}
