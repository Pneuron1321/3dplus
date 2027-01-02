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

    // ---------- 3.3.7 (22.12): 90 с тишины снаружи — игра сама, нажал снаружи — вид шлема ----------

    @Test fun rabotaetSnaruzhiVidenVesShlem() {
        val f = OknoFokus()
        f.kasanie(1_000)
        assertTrue(f.igra(2_000, 90))
        f.fokus(false, 5_000)                                 // ушёл к другому окну
        assertFalse(f.igra(5_100, 90))
        for (t in 10_000L..400_000L step 60_000) {            // работает там 6 минут, нажимая раз в минуту
            f.snaruzhi(t, "Termux")
            assertFalse(f.igra(t + 59_000, 90))
        }
    }

    @Test fun tishina90SekundIgraSamaINazhatieVozvrashchaet() {
        val f = OknoFokus()
        f.fokus(false, 10_000)
        assertFalse(f.igra(99_000, 90))
        assertTrue(f.igra(100_000, 90))                       // 90 с тишины
        assertTrue(f.zhurnal().last().contains("игра в эфир сама"))
        f.snaruzhi(120_000, "окно моста")                     // нажал снаружи — сразу весь шлем (22.12: раньше стрим застревал)
        assertFalse(f.igra(120_100, 90))
        assertFalse(f.igra(209_000, 90))
        assertTrue(f.igra(210_000, 90))
    }

    @Test fun vyklyucheno() {
        val f = OknoFokus()
        f.snaruzhi(10_000, "x")
        assertFalse(f.igra(9_000_000, 0))                     // 0 — сам не переходит
    }

    @Test fun nazhatieSnaruzhiSilneeZastryavshegoFokusa() {   // режим фокусировки Quest: «фокус ушёл» не пришёл вовсе
        val f = OknoFokus()
        f.kasanie(10_000)
        f.snaruzhi(10_500, "x")
        assertFalse(f.igra(10_600, 90)); assertFalse(f.aktivno)
        f.kasanie(12_000)                                     // нажал в Мост 3 — сразу игра, 90 с не ждём
        assertTrue(f.igra(12_010, 90)); assertTrue(f.aktivno)
        f.snaruzhi(11_000, "x")                               // опоздавшее старое нажатие не перебивает
        assertTrue(f.igra(12_100, 90))
    }

    @Test fun svernutoNikogdaNeIgra() {
        val f = OknoFokus()
        f.skryto(1_000)
        assertFalse(f.igra(900_000, 90))
        f.pokazano()                                          // снял и надел шлем, фокус не пришёл
        assertTrue(f.igra(900_001, 90))
    }

    @Test fun nastroykiPerezhivayutPerezapusk() {
        val bylo = Struny.avto
        assertEquals(90, bylo)
        Struny.avtoIzStroki("45\n"); assertEquals(45, Struny.avto)
        Struny.avtoIzStroki("0"); assertEquals(0, Struny.avto)
        Struny.avtoIzStroki("мусор"); assertEquals(0, Struny.avto)
        Struny.avto = bylo
    }
}
