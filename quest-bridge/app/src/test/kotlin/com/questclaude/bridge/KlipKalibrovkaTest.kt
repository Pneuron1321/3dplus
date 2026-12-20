package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.8.37: калибровка клипа по его голосу — без Android. */
class KlipKalibrovkaTest {
    private val svoi = setOf("кс", "скс", "кис", "клип")
    private fun w(vararg p: Pair<String, Double>, t0: Double = 0.0) =
        p.mapIndexed { i, (s, c) -> Triggers.Word(s, t0 + i * 0.25, t0 + i * 0.25 + 0.2, c) }

    private fun otkalibrovat(k: KlipKalibrovka, t: Long = 0) {
        k.nachat(t)
        val obr = listOf(
            w("скс" to 0.82, "скс" to 0.79, "скс" to 0.88),
            w("кс" to 0.75, "скс" to 0.81, "скс" to 0.9),
            w("скс" to 0.86, "скс" to 0.84, "кс" to 0.77, "[unk]" to 1.0),
            w("скс" to 0.9, "скс" to 0.83, "скс" to 0.8),
            w("кс" to 0.78, "скс" to 0.85, "скс" to 0.88))
        obr.forEachIndexed { i, o -> assertTrue(k.primer(o, svoi, t + i * 1000L)) }
        assertTrue(k.proverit(t + 6000)!!.contains("5 образцов"))
    }

    @Test fun kalibrovkaIOtsechenieRechi() {
        val k = KlipKalibrovka()
        assertNull(k.sovpadaet(w("скс" to 0.9, "скс" to 0.9), svoi))              // не калиброван — решают старые правила
        otkalibrovat(k)
        val p = k.pravilo!!
        assertEquals(3, p.minSlov)
        assertEquals(0.70, p.porog, 1e-9)                                           // слабейший образец 0,75 − 0,05
        assertTrue(p.otdelno)
        assertEquals(true, k.sovpadaet(w("скс" to 0.8, "скс" to 0.85, "кс" to 0.76), svoi))     // его фраза — клип
        // ложные: два слова клипа посреди речи ([unk] вокруг), одно слово, неуверенно, разбросано по длинной речи
        assertEquals(false, k.sovpadaet(w("[unk]" to 1.0, "скс" to 0.9, "[unk]" to 1.0, "скс" to 0.9, "кс" to 0.8, "[unk]" to 1.0), svoi))
        assertEquals(false, k.sovpadaet(w("скс" to 0.95), svoi))
        assertEquals(false, k.sovpadaet(w("скс" to 0.6, "скс" to 0.65, "кс" to 0.6), svoi))
        val razbros = listOf(Triggers.Word("скс", 0.0, 0.2, 0.9), Triggers.Word("скс", 3.0, 3.2, 0.9), Triggers.Word("скс", 6.0, 6.2, 0.9))
        assertEquals(false, k.sovpadaet(razbros, svoi))
    }

    @Test fun malo_obrazcov_i_vremya() {
        val k = KlipKalibrovka()
        k.nachat(0)
        assertTrue(k.primer(w("скс" to 0.8, "скс" to 0.8), svoi, 1000))
        assertFalse(k.primer(w("[unk]" to 1.0), svoi, 2000))                       // без слов клипа — не образец
        assertNull(k.proverit(10_000))                                              // идёт, мало — ждём
        assertTrue(k.proverit(KlipKalibrovka.SEK * 1000L + 1)!!.contains("мало"))  // время вышло — как было
        assertNull(k.pravilo)
        assertFalse(k.idyot(KlipKalibrovka.SEK * 1000L + 2))
    }

    @Test fun zapominaetISbros() {
        val f = File.createTempFile("klip-kalibr", "").also { it.delete(); it.deleteOnExit() }
        otkalibrovat(KlipKalibrovka(f))
        val k2 = KlipKalibrovka(f)
        assertEquals(3, k2.pravilo!!.minSlov)
        k2.zapomnitKlip("уши: скс 0.90 скс 0.88 кс 0.80", 0)
        assertTrue(k2.json(0).contains("\"poslednie_klipy\":[\"") && k2.json(0).contains("скс 0.90"))
        k2.sbrosit()
        assertNull(k2.pravilo)
        assertFalse(f.exists())
    }
}
