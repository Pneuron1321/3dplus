package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** 2.8.24 световая прослойка: кривая, таймер без потоков, портал (старое снаружи кольца, новое внутри), дыхание, превью. */
class SvetPerehodTest {
    private val o = FloatArray(4)
    private fun p(u: Float, v: Float, t: Float, vid: Int = SvetPerehod.VHOD): FloatArray { SvetPerehod.piksel(u, v, 16f / 9f, t, vid, o); return o.copyOf() }

    @Test fun plavnoITajmer() {
        assertEquals(0f, SvetPerehod.plavno(0f), 1e-6f); assertEquals(1f, SvetPerehod.plavno(1f), 1e-6f)
        assertEquals(0.5f, SvetPerehod.plavno(0.5f), 1e-6f)
        var b = -1f
        for (i in 0..100) { val x = SvetPerehod.plavno(i / 100f); assertTrue(x >= b); b = x }
        val tm = SvetPerehod.Tajmer()
        assertNull(tm.t(0))
        tm.start(1000, SvetPerehod.VHOD)
        assertEquals(0.5f, tm.t(1450)!!, 1e-3f)
        assertTrue(tm.idet)
        assertNull(tm.t(1900)); assertFalse(tm.idet)                     // кончился — сам погас
        tm.start(0, SvetPerehod.FOKUS); assertEquals(0.5f, tm.t(325)!!, 1e-3f)
    }

    @Test fun portalStaroeSnaruzhiNovoeVnutri() {
        assertEquals(1f, p(0.02f, 0.02f, 0.05f)[3], 1e-3f)               // в начале угол — ещё старое
        val pol = p(0.5f, 0.5f, 0.5f); val ugol = p(0.01f, 0.01f, 0.5f)
        assertEquals(0f, pol[3], 1e-3f); assertEquals(1f, ugol[3], 1e-3f) // на полпути: середина — новое, угол — старое
        for (u in listOf(0.01f, 0.3f, 0.5f, 0.99f)) assertEquals(0f, p(u, 0.2f, 1f)[3], 1e-4f)   // в конце — всё новое
        for (u in listOf(0.01f, 0.3f, 0.5f, 0.99f)) assertTrue(p(u, 0.2f, 1f)[0] < 0.01f)          // и свет погас
        // кольцо ярче всего на своём радиусе: ищем пик по лучу из середины вправо
        val r = SvetPerehod.plavno(0.5f) * 1.15f
        var pik = 0f; var gde = 0f
        for (i in 0..200) { val u = 0.5f + i / 400f; val s = p(u, 0.5f, 0.5f)[0]; if (s > pik) { pik = s; gde = u } }
        val d = (gde - 0.5f) * 16f / 9f / kotlin.math.sqrt(0.25f * (16f / 9f) * (16f / 9f) + 0.25f)
        assertEquals(r, d, 0.03f)
        assertTrue(pik > 0.6f)
        val c = p(0.5f + 0.0f, 0.5f, 0.15f)
        assertTrue("сердцевина светит в начале", c[0] > 0.2f && c[1] > 0.15f)
        assertTrue("цвет — золото: синего меньше", p(gde, 0.5f, 0.5f).let { it[2] <= it[0] })
    }

    @Test fun dyhanieTolkoSvetPoKrayam() {
        val kraj = p(0.995f, 0.5f, 0.5f, SvetPerehod.FOKUS); val ser = p(0.5f, 0.5f, 0.5f, SvetPerehod.FOKUS)
        assertEquals(0f, kraj[3], 0f); assertEquals(0f, ser[3], 0f)
        assertTrue(kraj[0] > 0.3f); assertTrue(ser[0] < 0.1f)
        assertTrue(p(0.995f, 0.5f, 1f, SvetPerehod.FOKUS)[0] < 1e-3f)
    }

    @Test fun glslTaZheFunkciya() {
        assertTrue(SvetPerehod.GLSL.contains("vec4 svet(vec2 uv, float aspekt, float t, float vid)"))
        assertFalse(SvetPerehod.GLSL.contains("#version"))
    }

    @Test fun bliznecVMoste3Odinakovyj() {
        val m = File("../../most3/app/src/main/kotlin/com/questclaude/most3/SvetPerehod.kt")
        if (!m.exists()) return                                          // в открытом зеркале Моста 3 рядом может не быть
        fun norm(f: File) = f.readLines().filter { !it.startsWith("package ") && !it.contains("близнец") }
        assertEquals("SvetPerehod.kt в мосте 2 и в Мосте 3 разошлись — менять оба", norm(File("../app/src/main/kotlin/com/questclaude/bridge/SvetPerehod.kt")), norm(m))
    }

    @Test fun efirPerehodVyborVFajle() {
        val d = createTempDir("perehod")
        try {
            EfirPerehod.zagruzit(d); assertTrue(EfirPerehod.vkl)
            assertTrue(EfirPerehod.ustanovit("net").contains("\"net\"")); assertFalse(EfirPerehod.vkl)
            EfirPerehod.zagruzit(d); assertFalse(EfirPerehod.vkl)              // пережил перезапуск
            EfirPerehod.ustanovit("proba"); assertTrue(EfirPerehod.proba)
            EfirPerehod.ustanovit("svet"); EfirPerehod.zagruzit(d); assertTrue(EfirPerehod.vkl)
        } finally { d.deleteRecursively(); EfirPerehod.proba = false }
    }
}
