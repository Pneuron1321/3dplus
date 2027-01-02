package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.8.28 (Александр 05.12): «микшеры закрывают play и паузу», «во вкладке FX нет доступа к декам», «стик прокручивает до
 * центра, потом не работает». Кнопки дек вверху на ДЕКАХ и FX; стик не залипает в 0; список не уходит за край.
 */
class DjVerhIStikTest {
    private val log = ArrayList<String>()
    private val p = DjPult(object : DjPult.Deystviya {
        override fun komanda(k: String, a: String) { log += "komanda $k $a" }
        override fun ruchka(id: String, v: Float) { log += "ruchka $id ${"%.2f".format(java.util.Locale.ROOT, v)}" }
        override fun kill(n: Int, da: Boolean) {}
        override fun gromkost(id: String, v: Float, konec: Boolean) {}
        override fun pad(n: Int) {}; override fun derzhat(id: String, da: Boolean) {}; override fun sbros() {}; override fun tik() {}
        override fun zapis() {}; override fun golosVZapis(da: Boolean) {}
        override fun deka(n: Int, k: String, v: Float) { log += "deka $n $k" }
        override fun kross(v: Float) { log += "kross ${"%.2f".format(java.util.Locale.ROOT, v)}" }
        override fun spisok(n: Int) { log += "spisok $n" }; override fun zagruzit(n: Int, t: DjPult.Trek) {}
        override fun studiya(k: String, a: Int, b: Int, v: Int) {}; override fun spisokZvukov(r: Int) {}
        override fun dekaDop(n: Int, q: Map<String, String>, tiho: Boolean) { log += "dop $n $q" }
    }).apply { raskladka(1600f, 900f) }

    private fun nazhat(id: String) {
        val e = p.el(id)
        assertTrue("$id видна", p.vidno(e))
        p.kasanie(1, DjPult.VNIZ, e.r.cx, e.r.cy, 0); p.kasanie(1, DjPult.VVERH, e.r.cx, e.r.cy, 10)
    }

    @Test fun knopkiDekVverhu() {
        for (s in listOf(DjPult.DEKI, DjPult.FX)) {
            p.stranica = s
            for (id in listOf("vpusk_a", "vcue_a", "vtrek_a", "vpusk_b", "vcue_b", "vtrek_b")) assertTrue("$id на $s", p.vidno(p.el(id)))
            for (id in listOf("pl_pred", "pl_sled", "tik")) assertFalse("$id не на $s", p.vidno(p.el(id)))
        }
        for (s in listOf(DjPult.MIKS, DjPult.STUDIYA)) {
            p.stranica = s
            assertFalse(p.vidno(p.el("vpusk_a")))
            assertTrue(p.vidno(p.el("pl_pred")) && p.vidno(p.el("tik")))
        }
        p.stranica = DjPult.FX
        nazhat("vpusk_a"); assertEquals("deka 0 pusk", log.last())
        nazhat("vcue_b"); assertEquals("deka 1 cue", log.last())
        nazhat("vtrek_b"); assertEquals("spisok 1", log.last())
        // шторки на ДЕКАХ кнопки вверху не закрывают
        p.stranica = DjPult.DEKI; p.shtorka[0] = true; p.shtorka[1] = true; p.shtorkaDolya[0] = 1f; p.shtorkaDolya[1] = 1f
        assertFalse(p.vidno(p.el("pusk_a")))                                          // под шторкой
        assertTrue(p.vidno(p.el("vpusk_a")) && p.aktivno(p.el("vpusk_a")))
        nazhat("vpusk_b"); assertEquals("deka 1 pusk", log.last())
    }

    @Test fun stikNeZalipaetVNule() {
        p.stranica = DjPult.MIKS
        val f = p.el("filtr").r
        p.znach["filtr"] = -0.1f
        var t = 0L
        repeat(10) { p.stik(f.cx, f.cy, 0f, 0.3f, t); t += 14 }                      // стик не до упора: шаг 0,018
        val v = p.znach["filtr"]!!
        assertTrue("прошёл середину и пошёл дальше: $v", v > 0.04f)
        // переход через середину — щелчок в 0 (один шаг), потом дальше
        p.znach["filtr"] = 0.01f
        p.stik(f.cx, f.cy, 0f, -0.3f, t); assertEquals(0f, p.znach["filtr"]!!, 0f)
        p.stik(f.cx, f.cy, 0f, -0.3f, t + 14); assertEquals(-DjPult.SHCHELCHOK, p.znach["filtr"]!!, 1e-6f)
        // кроссфейдер (ползунок) — так же
        p.stranica = DjPult.DEKI
        val k = p.el("kross").r
        p.znach["kross"] = 0f
        p.stik(k.cx, k.cy, 0.2f, 0f, t + 100)
        assertNotEquals(0f, p.znach["kross"]!!, 0f)
    }

    @Test fun silaStika() {
        p.stranica = DjPult.MIKS
        val f = p.el("filtr").r
        p.znach["filtr"] = 0.5f
        DjPult.STIK_SILA = 2f
        p.stik(f.cx, f.cy, 0f, 1f, 0)
        assertEquals(0.62f, p.znach["filtr"]!!, 1e-4f)                             // 0,03 × 2 (двусторонняя) × сила 2
        DjPult.STIK_SILA = 1f
        assertTrue(DjPult.stikZhurnal().last().contains("filtr"))
    }

    @Test fun spisokNeUhoditZaKraj() {
        p.stranica = DjPult.DEKI
        p.treki = (1..3).map { DjPult.Trek(it.toLong(), "т$it", DjPult.PAPKA_TREKOV, 1000L) }
        p.spisokDlya = 0
        repeat(50) { p.stik(800f, 500f, 0f, -1f, it.toLong()) }                     // вниз до упора — список короткий
        assertEquals(0f, p.spisokSdvig, 0f)
        p.stik(800f, 500f, 0f, 1f, 100); assertEquals(0f, p.spisokSdvig, 0f)
    }
}
