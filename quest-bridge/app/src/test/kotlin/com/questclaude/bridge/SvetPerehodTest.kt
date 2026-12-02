package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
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

    /** Превью для Александра: build/svet-prevyu — эфир (шлем → игра) и шлем (окно Моста 3 зажигается), кадры PNG. */
    @Test fun prevyu() {
        val w = 640; val h = 360
        val dir = File("build/svet-prevyu"); dir.deleteRecursively(); dir.mkdirs()
        val igra = IntArray(w * h) { i -> igraPiksel(i % w, i / w, w, h) }
        val shlemF = File("../../docs/maket/dj-studiya.png")
        val shlem = if (shlemF.exists()) ImageIO.read(shlemF).let { s ->
            IntArray(w * h) { i -> s.getRGB((i % w) * s.width / w, (i / w) * s.height / h) }
        } else IntArray(w * h) { 0xFF202530.toInt() }
        val chernyj = IntArray(w * h) { 0xFF000000.toInt() }
        for ((imya, staroe, vid) in listOf(Triple("efir", shlem, SvetPerehod.VHOD), Triple("shlem", chernyj, SvetPerehod.VHOD),
                Triple("fokus", igra, SvetPerehod.FOKUS))) {
            val dlit = SvetPerehod.dlitMs(vid)
            val kadrov = (dlit * 30 / 1000).toInt()
            var n = 0
            fun zapisat(t: Float?) {
                val im = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                val px = IntArray(w * h)
                for (y in 0 until h) for (x in 0 until w) {
                    val i = y * w + x
                    if (t == null) { px[i] = if (n == 0) staroe[i] else igra[i]; continue }
                    SvetPerehod.piksel((x + 0.5f) / w, 1f - (y + 0.5f) / h, w.toFloat() / h, t, vid, o)
                    val a = staroe[i]; val b = igra[i]
                    fun k(s: Int, c: Int) = (((b shr s) and 255) * (1f - o[3]) + ((a shr s) and 255) * o[3] + o[c] * 255f).toInt().coerceIn(0, 255)
                    px[i] = (0xFF shl 24) or (k(16, 0) shl 16) or (k(8, 1) shl 8) or k(0, 2)
                }
                im.setRGB(0, 0, w, h, px, 0, w)
                ImageIO.write(im, "png", File(dir, "%s-%03d.png".format(imya, n++)))
            }
            repeat(8) { zapisat(null) }                                         // до — старое
            for (k in 0..kadrov) zapisat(k / kadrov.toFloat())
            repeat(12) { zapisat(1f) }                                           // после — новое
        }
        assertTrue(File(dir, "efir-010.png").exists())
    }

    /** «Игра» для превью: небо, солнце, горы, сетка земли (своё, рисует код). */
    private fun igraPiksel(x: Int, y: Int, w: Int, h: Int): Int {
        val u = x / w.toFloat(); val v = y / h.toFloat()
        val gor = 0.55f + 0.08f * sin(u * 9f) + 0.05f * sin(u * 23f + 1f)
        var r: Float; var g: Float; var b: Float
        if (v < gor) {
            r = 0.9f - v * 0.6f; g = 0.35f + v * 0.2f; b = 0.55f + v * 0.3f
            val ds = kotlin.math.hypot(u - 0.68f, (v - 0.36f) * 0.56f)
            if (ds < 0.07f) { r = 1f; g = 0.85f; b = 0.4f }
        } else if (v < gor + 0.04f) { r = 0.15f; g = 0.08f; b = 0.25f } else {
            val z = 1f / (v - 0.55f + 0.02f)
            val lin = (sin(((u - 0.5f) * z * 6f) * PI.toFloat()) > 0.96f) || (sin((z * 2f) * PI.toFloat()) > 0.97f)
            r = if (lin) 1f else 0.12f; g = if (lin) 0.3f else 0.05f; b = if (lin) 0.8f else 0.2f
        }
        return (0xFF shl 24) or ((r * 255).toInt().coerceIn(0, 255) shl 16) or ((g * 255).toInt().coerceIn(0, 255) shl 8) or (b * 255).toInt().coerceIn(0, 255)
    }
}
