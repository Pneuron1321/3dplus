package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** 2.8.21 DJ-пульт: фильтр, полосы, эхо, «тише» — на синусах 48 кГц; в нуле — музыка как пришла. */
class DjZvukTest {
    private val rate = 48_000
    private val blok = FonMiks.BLOK

    /** Прогнать синус [hz] [sek] секунд блоками; уровень последней четверти, дБ относительно входа. */
    private fun uroven(d: DjZvuk, hz: Float, sek: Float = 1f): Double {
        val n = (rate * sek).toInt()
        var faza = 0.0
        var vh = 0.0; var vyh = 0.0; var k = 0
        val l = FloatArray(blok); val r = FloatArray(blok)
        var i = 0
        while (i < n) {
            val m = minOf(blok, n - i)
            for (j in 0 until m) { val v = (8000 * sin(faza)).toFloat(); l[j] = v; r[j] = v; faza += 2 * PI * hz / rate }
            val iskh = l.copyOf()
            d.obrabotat(l, r, m)
            if (i > n * 3 / 4) for (j in 0 until m) { vh += iskh[j].toDouble() * iskh[j]; vyh += l[j].toDouble() * l[j]; k++ }
            i += m
        }
        return 10 * log10(maxOf(vyh, 1e-9) / maxOf(vh, 1e-9))
    }

    @Test fun vNuleKakPrishlo() {
        val d = DjZvuk()
        assertTrue(d.neytralno())
        assertEquals(0.0, uroven(d, 60f), 0.05)          // полосы складываются ровно в исходное
        assertEquals(0.0, uroven(DjZvuk(), 1000f), 0.05)
        assertEquals(0.0, uroven(DjZvuk(), 9000f), 0.05)
        d.filtr = 0.5f
        assertFalse(d.neytralno())
        d.sbros()
        assertEquals(0f, d.filtr)
    }

    @Test fun filtrVlevoSrezaetVysokie() {
        val d = DjZvuk().apply { filtr = -1f }
        assertTrue("5 кГц: ${uroven(d, 5000f)}", uroven(d, 5000f) < -24)
        assertTrue(uroven(DjZvuk().apply { filtr = -1f }, 60f) > -3)
        assertTrue(uroven(DjZvuk().apply { filtr = -0.4f }, 1000f) > -3)          // на полпути — середина ещё есть
    }

    @Test fun filtrVpravoSrezaetNizkie() {
        val d = DjZvuk().apply { filtr = 1f }
        assertTrue("100 Гц: ${uroven(d, 100f)}", uroven(d, 100f) < -24)
        assertTrue(uroven(DjZvuk().apply { filtr = 1f }, 12000f) > -3)
    }

    @Test fun polosyIKill() {
        assertTrue(uroven(DjZvuk().apply { nizkie = -1f }, 50f) < -15)               // низкие убраны ручкой
        assertTrue(uroven(DjZvuk().apply { kill[0] = true }, 50f) < -15)              // и кнопкой
        val sred = uroven(DjZvuk().apply { kill[0] = true }, 1200f)
        assertTrue("1200 Гц без низких: $sred", abs(sred) < 3)                        // середина на месте
        assertTrue(uroven(DjZvuk().apply { kill[2] = true }, 12000f) < -15)
        assertTrue(uroven(DjZvuk().apply { vysokie = 1f }, 12000f) in 4.0..7.0)       // +6 дБ
        assertTrue(uroven(DjZvuk().apply { kill[1] = true }, 900f) < -10)
    }

    @Test fun eho() {
        val d = DjZvuk().apply { eho = 1f; ehoMs = 100 }
        val l = FloatArray(blok); val r = FloatArray(blok)
        repeat(20) { d.obrabotat(l, r, blok) }                                       // ручка дошла
        l[0] = 10000f; r[0] = 10000f
        val vyh = ArrayList<Float>()
        d.obrabotat(l, r, blok); vyh.addAll(l.toList())
        for (b in 0 until 10) { l.fill(0f); r.fill(0f); d.obrabotat(l, r, blok); vyh.addAll(l.toList()) }
        val zad = 100 * rate / 1000
        assertTrue("эхо: ${vyh[zad]}", vyh[zad] > 4000f)                            // отзвук через 100 мс
        assertTrue(abs(vyh[zad / 2]) < 1f)                                            // между — тихо
        assertTrue(vyh[2 * zad] in 1000f..vyh[zad])                                   // второй — тише первого
        d.eho = 0f                                                                    // убрали — хвост гаснет сам
        var posl = 0f
        repeat(200) { l.fill(0f); r.fill(0f); d.obrabotat(l, r, blok); posl = l.maxOf { abs(it) } }
        assertTrue(posl < 1f)
        assertTrue(d.neytralno())
    }

    @Test fun tishe() {
        val d = DjZvuk().apply { tishe = true }
        assertEquals(20 * log10(DjZvuk.TISHE.toDouble()), uroven(d, 440f), 0.5)
        d.tishe = false
        assertEquals(0.0, uroven(d, 440f, 2f), 0.3)                                  // отпустили — вернулась
    }

    @Test fun uprIJson() {
        val d = DjZvuk()
        assertTrue(d.upr(mapOf("filtr" to "-0,5", "eho" to "3", "kill_n" to "1", "eho_ms" to "5000", "tishe" to "1")))
        assertEquals("{\"filtr\":-0.50,\"nizkie\":0.00,\"srednie\":0.00,\"vysokie\":0.00,\"kill\":[true,false,false]," +
            "\"eho\":1.00,\"eho_ms\":990,\"tishe\":true}", d.json())
        assertFalse(d.upr(mapOf("filtr" to "-0.5")))
        assertTrue(d.upr(mapOf("sbros" to "1")))
        assertEquals(0f, d.filtr); assertFalse(d.kill[0]); assertFalse(d.tishe)
    }

    @Test fun vMiksheDoGromkosti() {                 // FonMiks: пульт стоит до громкостей, в шлем и в эфир одинаково
        val m = FonMiks()
        val n = rate / 2
        val st = ShortArray(2 * n) { i -> (8000 * sin(2 * PI * 5000 * (i / 2) / rate)).toInt().toShort() }
        m.dobavit(st, m.zhdatMesta(1000))
        m.dj.filtr = -1f
        val sh = ShortArray(2 * FonMiks.BLOK); val ef = ShortArray(2 * FonMiks.BLOK)
        var rmsSh = 0.0; var rmsEf = 0.0
        repeat(n / FonMiks.BLOK) { b ->
            m.vzyat(FonMiks.BLOK, sh, ef, false, false)
            if (b > 10) { rmsSh += sh.sumOf { it.toDouble() * it }; rmsEf += ef.sumOf { it.toDouble() * it } }
        }
        assertTrue(sqrt(rmsSh) < 0.1 * sqrt(8000.0 * 8000 / 2 * 2 * FonMiks.BLOK * 10))
        assertEquals(rmsSh, rmsEf, rmsSh * 0.01 + 1)
    }

    /** 2.8.28: что общий пульт меняет — словами (для ДЕК и FX); его состояние 08.12 — как в журнале Плюса. */
    @Test fun opisanieObshchegoZvuka() {
        val d = DjZvuk()
        assertEquals("", d.opisanie())
        d.upr(mapOf("filtr" to "-0.92", "nizkie" to "-0.154", "srednie" to "-0.692", "vysokie" to "-0.808", "eho" to "0.39"))
        assertEquals("фильтр: срез высоких 92 % · низкие −4 дБ · середина −18 дБ · верх −21 дБ · эхо 39 %", d.opisanie())
        d.sbros()
        assertEquals("", d.opisanie())
        d.kill[1] = true; d.vysokie = 0.5f; d.filtr = 0.3f
        assertEquals("фильтр: срез низких 30 % · середина убрана · верх +3 дБ", d.opisanie())
    }
}
