package com.questclaude.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** 2.8.20 «снимок»: кадр эфира из glReadPixels — сверху вниз и непрозрачно; имя файла; слово — «снимок снимок». */
class SnimokTest {
    @Test fun perevernut() {
        // 2×3: строки снизу вверх (как отдаёт видеокарта), альфа разная
        val gl = byteArrayOf(
            1, 1, 1, 10, 2, 2, 2, 20,        // нижняя строка
            3, 3, 3, 30, 4, 4, 4, 40,        // средняя
            5, 5, 5, 50, 6, 6, 6, 60)        // верхняя
        assertArrayEquals(byteArrayOf(
            5, 5, 5, -1, 6, 6, 6, -1,
            3, 3, 3, -1, 4, 4, 4, -1,
            1, 1, 1, -1, 2, 2, 2, -1), Snimok.perevernut(gl, 2, 3))
        try { Snimok.perevernut(ByteArray(10), 2, 3); throw AssertionError("ждали отказ") } catch (e: IllegalArgumentException) { }
    }

    @Test fun imyaIOtvet() {
        val ms = 1_796_149_805_000L                                  // 2026-12-01 21:30:05 по Москве
        assertEquals("plus-snimok-20261201-213005.jpg", Snimok.imya(ms, TimeZone.getTimeZone("Europe/Moscow")))
        assertEquals("{\"ok\":true,\"put\":\"Pictures/Plus/plus-snimok-1.jpg\",\"w\":1920,\"h\":1080,\"kb\":410,\"otkuda\":\"efir\"}",
            Snimok.json("plus-snimok-1.jpg", 1920, 1080, 420_000, "efir"))
    }

    private fun w(s: String, c: Double = 1.0) = Triggers.Word(s, 0.0, 0.1, c)
    private fun f(vararg x: Pair<String, Double>) = x.map { w(it.first, it.second) }

    /** Клип и снимок — разные правила повтора: «клип клип» не даёт снимок, «снимок снимок» — не клип. */
    @Test fun slovo() {
        val t = Triggers(0.75, mapOf("ru" to mapOf("снимок" to "snimok:odno")),
            povtory = mapOf("ru" to listOf(Triggers.Povtor("клип", 2, "klip"), Triggers.Povtor("снимок", 2, "snimok"))))
        assertEquals("snimok", t.povtor("ru", f("снимок" to 0.9, "снимок" to 1.0), "snimok")?.action)
        assertEquals("snimok", t.povtor("ru", f("плюс" to 1.0, "плюс" to 1.0, "снимок" to 1.0, "[unk]" to 0.2, "снимок" to 0.8), "snimok")?.action)
        assertNull(t.povtor("ru", f("снимок" to 1.0, "снимок" to 1.0), "klip"))
        assertNull(t.povtor("ru", f("клип" to 1.0, "клип" to 1.0), "snimok"))
        assertEquals("klip", t.povtor("ru", f("клип" to 1.0, "клип" to 1.0), "klip")?.action)
        assertNull(t.povtor("ru", f("снимок" to 1.0), "snimok"))                                // одно — не повтор
        assertNull(t.povtor("ru", f("снимок" to 1.0, "снимок" to 0.6), "snimok"))               // неуверенно
        assertEquals("snimok:odno", t.match("ru", "снимок", listOf(0.9))?.action)               // одно — своё действие
        assertNull(t.match("ru", "снимок", listOf(0.6)))
    }

    /** Настоящий triggers.json: «снимок снимок» — повтор, одно «снимок» — snimok:odno (выкл по умолчанию), в грамматике. */
    @Test fun triggersJson() {
        val f = listOf("src/main/assets/triggers.json", "../app/src/main/assets/triggers.json").map { java.io.File(it) }.first { it.exists() }
        val t = f.readText()                                       // без org.json: на столе android.jar — заглушки
        assertTrue(t.contains("\"снимок\": \"snimok:odno\""))
        assertTrue(t.contains("{\"slovo\": \"снимок\", \"skolko\": 2, \"action\": \"snimok\"}"))
        val decoys = t.substringAfter("\"decoys\"").substringBefore("]")
        assertTrue(!decoys.contains("сним"))                       // без приманок (правило 30.11)
    }
}
