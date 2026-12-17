package com.questclaude.most3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.3.4: окно Моста 3 активно по фокусу Android и по нажатию; дрожание фокуса после нажатия не уводит эфир. */
class OknoFokusTest {
    @Test fun nazhatieBezFokusaDelaetAktivnym() {             // 04.12: режим фокусировки Quest — фокус не пришёл
        val f = OknoFokus()
        f.fokus(false, 1_000)
        assertFalse(f.aktivno)
        assertFalse(otdavatIgru("fokus", f.aktivno))
        f.kasanie(5_000)
        assertTrue(f.aktivno)
        assertTrue(otdavatIgru("fokus", f.aktivno))          // нажал в окно — игра в эфир
        assertTrue(f.zhurnal().last().contains("нажатие в окне без фокуса"))
    }

    @Test fun drozhanieFokusaPosleNazhatiyaNeSchitaetsya() {
        val f = OknoFokus()
        f.kasanie(10_000)
        assertTrue(f.fokus(false, 10_300))                    // фокус «ушёл» через 0,3 с после нажатия — не верим
        assertTrue(f.zhurnal().last().contains("не верю"))
        assertFalse(f.fokus(false, 14_000))                   // ушёл позже — к другому окну, эфир на вид шлема
    }

    @Test fun skrytoVsegdaNeAktivno() {
        val f = OknoFokus()
        f.kasanie(1_000)
        f.skryto(1_200)
        assertFalse(f.aktivno)                                // свернул — вид шлема, даже сразу после нажатия
        assertFalse(f.fokus(false, 1_300))
        f.fokus(true, 9_000)
        assertTrue(f.aktivno)
    }

    @Test fun zhurnalKorotkijIJson() {
        val f = OknoFokus()
        for (i in 0 until 30) { f.fokus(i % 2 == 0, 100_000L + i * 5_000) }
        assertEquals(OknoFokus.MAKS, f.zhurnal().size)
        assertTrue(f.json().startsWith("[\"") && f.json().endsWith("\"]"))
    }
}
