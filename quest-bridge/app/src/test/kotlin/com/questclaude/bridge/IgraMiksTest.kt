package com.questclaude.bridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** 2.8.24: сведение звука шлема (игра) с музыкой и деками — уровень игры, «АВТО» уступает, громкость ИГРА в эфире. */
class IgraMiksTest {
    @After fun nazad() { IgraMiks.gromkost = 1f; IgraMiks.avto = false; IgraMiks.glubina = 0.5f; IgraMiks.izmerit(ShortArray(2), 1, 0L) }

    private fun igra(amp: Double, kadrov: Int = 1024) = ShortArray(2 * kadrov) { (sin(2 * PI * 200 * (it / 2) / 48_000.0) * amp).toInt().toShort() }

    @Test fun avtoUstupaetGromkoyIgre() {
        val t = 100_000L
        assertEquals(1f, IgraMiks.muzG(t), 0f)                                // выключено — не трогает
        IgraMiks.avto = true
        repeat(20) { IgraMiks.izmerit(igra(16_000.0), 1024, t) }              // взрыв в игре: ~−9 дБ
        assertEquals(0.5f, IgraMiks.muzG(t), 0.01f)                           // уступает на всю глубину — вдвое
        assertEquals(1f, IgraMiks.muzG(t + 1500), 0f)                         // игры не слышно (эфир кончился) — как было
        repeat(200) { IgraMiks.izmerit(igra(200.0), 1024, t) }                // тихо (−50 дБ) — музыка возвращается
        assertEquals(1f, IgraMiks.muzG(t), 0.01f)
        IgraMiks.izmerit(igra(16_000.0), 1024, t)                             // вверх быстро: за кусок (21 мс) — заметно
        assertTrue(IgraMiks.muzG(t) < 0.8f)
    }

    @Test fun gromkostIgryVEfire() {
        val b = shortArrayOf(1000, -1000, 30_000, -30_000)
        IgraMiks.primenit(b, 4)                                               // 100 % — как есть
        assertEquals(1000, b[0].toInt())
        assertTrue(IgraMiks.upr(mapOf("igra" to "60")))
        IgraMiks.primenit(b, 4)
        assertEquals(600, b[0].toInt()); assertEquals(18_000, b[2].toInt())
        IgraMiks.upr(mapOf("igra" to "150")); IgraMiks.primenit(b, 4)
        assertEquals(27_000, b[2].toInt())
        assertFalse(IgraMiks.upr(emptyMap()))
        IgraMiks.upr(mapOf("igra_avto" to "1", "igra_glubina" to "80"))
        assertTrue(IgraMiks.avto); assertEquals(0.8f, IgraMiks.glubina, 1e-6f)
        assertTrue(IgraMiks.json(0L).contains("\"gromkost\":150,\"avto\":true,\"glubina\":80"))
    }

    @Test fun muzykaVMikseUstupaet() {
        val m = FonMiks()
        IgraMiks.avto = true
        val now = System.currentTimeMillis()
        repeat(20) { IgraMiks.izmerit(igra(16_000.0), 1024, now) }
        m.dobavit(ShortArray(2 * 48_000) { 10_000 }, m.zhdatMesta(1000))
        val sh = ShortArray(2 * FonMiks.BLOK)
        repeat(12) { m.vzyat(FonMiks.BLOK, sh, null, false, false) }         // ~0,25 с — успела уступить
        assertEquals(0.5f, m.gIgra, 0.02f)
        assertEquals(5_000.0, sh[0].toDouble(), 300.0)
    }

    @Test fun sohranyaetsya() {
        IgraMiks.gromkost = 0.7f; IgraMiks.avto = true; IgraMiks.glubina = 0.6f
        val j = DjSostoyanie.json(FonMiks(), DjSostoyanie.Okno(DjPult.DEKI, true))
        IgraMiks.gromkost = 1f; IgraMiks.avto = false; IgraMiks.glubina = 0.5f
        DjSostoyanie.primenit(j, FonMiks())
        assertEquals(0.7f, IgraMiks.gromkost, 1e-3f); assertTrue(IgraMiks.avto); assertEquals(0.6f, IgraMiks.glubina, 1e-3f)
    }
}
