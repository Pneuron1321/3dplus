package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.8.37–38: калибровка клипа по ОДНОЙ его фразе (Александр 20.12: «один раз сказал — и это триггер»). Без Android. */
class KlipKalibrovkaTest {
    private val svoi = setOf("кс", "скс", "кис", "клип")
    private fun w(vararg p: Pair<String, Double>, t0: Double = 0.0) =
        p.mapIndexed { i, (s, c) -> Triggers.Word(s, t0 + i * 0.25, t0 + i * 0.25 + 0.2, c) }

    private fun otkalibrovat(k: KlipKalibrovka) {
        k.nachat(0)
        assertFalse(k.primer(w("[unk]" to 1.0, "[unk]" to 1.0), svoi, 500))           // без слов клипа — не она
        assertTrue(k.primer(w("скс" to 0.82, "скс" to 0.79, "кс" to 0.88), svoi, 1000))  // один раз — и хватит
        assertTrue(k.proverit(1100)!!.contains("запомнил твою фразу"))
        assertFalse(k.idyot(1200))
    }

    @Test fun odnaFrazaITriggery() {
        val k = KlipKalibrovka()
        assertNull(k.sovpadaet(w("скс" to 0.9, "скс" to 0.9), svoi))                 // не калиброван — старые правила
        otkalibrovat(k)
        val p = k.pravilo!!
        assertEquals(2, p.minSlov)                                                     // 3 слова — можно на одно меньше
        assertEquals(0.69, p.porog, 1e-9)                                              // его 0,79 − 0,10
        assertTrue(p.otdelno)
        assertEquals(true, k.sovpadaet(w("скс" to 0.8, "скс" to 0.85, "кс" to 0.76), svoi))   // так же — клип
        assertEquals(true, k.sovpadaet(w("скс" to 0.75, "кс" to 0.72), svoi))                 // чуть иначе — тоже клип
        // ложные: посреди речи ([unk] вокруг), одно слово, неуверенно, разбросано по длинной речи
        assertEquals(false, k.sovpadaet(w("[unk]" to 1.0, "скс" to 0.9, "[unk]" to 1.0, "скс" to 0.9, "кс" to 0.8, "[unk]" to 1.0), svoi))
        assertEquals(false, k.sovpadaet(w("скс" to 0.95), svoi))
        assertEquals(false, k.sovpadaet(w("скс" to 0.6, "скс" to 0.65, "кс" to 0.6), svoi))
        val razbros = listOf(Triggers.Word("скс", 0.0, 0.2, 0.9), Triggers.Word("скс", 3.0, 3.2, 0.9), Triggers.Word("скс", 6.0, 6.2, 0.9))
        assertEquals(false, k.sovpadaet(razbros, svoi))
    }

    @Test fun neSkazal_ostalosKakBylo() {
        val k = KlipKalibrovka()
        k.nachat(0)
        assertNull(k.proverit(10_000))                                                 // ждём
        assertTrue(k.proverit(KlipKalibrovka.SEK * 1000L + 1)!!.contains("не услышал"))
        assertNull(k.pravilo)
    }

    @Test fun zapominaetISbros() {
        val f = File.createTempFile("klip-kalibr", "").also { it.delete(); it.deleteOnExit() }
        otkalibrovat(KlipKalibrovka(f))
        val k2 = KlipKalibrovka(f)
        assertEquals(2, k2.pravilo!!.minSlov)
        k2.zapomnitKlip("уши: скс 0.90 скс 0.88 кс 0.80", 0)
        assertTrue(k2.json(0).contains("\"poslednie_klipy\":[\"") && k2.json(0).contains("скс 0.90"))
        k2.sbrosit()
        assertNull(k2.pravilo)
        assertFalse(f.exists())
    }
}
