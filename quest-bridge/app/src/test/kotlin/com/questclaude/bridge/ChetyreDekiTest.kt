package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.29 (Александр 09.12: «всего мне надо 4 деки»): деки A–D, стороны кроссфейдера, сохранение, окно-пара. */
class ChetyreDekiTest {
    private fun deka(d: DekaZvuk, v: Short = 1000) {
        val n = d.nachat("Трек ${d.imya}", 7L, 48_000L * 10)
        d.dopisat(n, ShortArray(2 * 48_000 * 10) { v }, 48_000 * 10)
        d.zakonchit(n)
    }
    private fun uroven(dk: Deki): Float {
        val n = FonMiks.BLOK
        val l = FloatArray(n); val r = FloatArray(n)
        repeat(3) { java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); dk.smeshat(n, l, r, FloatArray(n), FloatArray(n)) }
        return l[n - 1]
    }

    @Test fun storonyKrossfejdera() {
        val dk = Deki()
        assertEquals(4, dk.vse.size)
        deka(dk.deka(2)); dk.deka(2).igraet = true                          // C — на стороне A
        dk.krossRukoj(1f)                                                   // кроссфейдер к B — C молчит
        assertEquals(0f, uroven(dk), 1f)
        dk.krossRukoj(-1f)
        assertEquals(1000f, uroven(dk), 1f)                                 // к A — C звучит полностью
        dk.storona[2] = 0                                                   // «мимо» — кроссфейдер не трогает
        dk.krossRukoj(1f)
        assertEquals(1000f, uroven(dk), 1f)
        deka(dk.deka(3)); dk.deka(3).igraet = true                          // D справа — тоже звучит
        assertEquals(2000f, uroven(dk), 2f)
    }

    @Test fun perehodNaDekuCVedyotKrossKStoroneA() {
        val dk = Deki()
        deka(dk.deka(1)); dk.deka(1).igraet = true; dk.krossRukoj(1f)      // играет B
        deka(dk.deka(2))
        val s = dk.perehod(2, 0.5f)
        assertTrue(s.tekst, s.ok)
        assertTrue(dk.deka(2).igraet)
        repeat(60) { dk.smeshat(FonMiks.BLOK, FloatArray(FonMiks.BLOK), FloatArray(FonMiks.BLOK), FloatArray(FonMiks.BLOK), FloatArray(FonMiks.BLOK)) }
        assertEquals(-1f, dk.kross, 1e-3f)                                  // C слева — кроссфейдер к A
        assertFalse("B (другая сторона) остановилась", dk.deka(1).igraet)
        dk.deka(2).igraet = false
    }

    @Test fun sohranenieChetyrehDekIPary() {
        val m = FonMiks()
        m.deki.kanal[3] = 0.4f; m.deki.uho[2] = true; m.deki.storona[3] = 0
        m.deki.deka(3).vosstanovit("Клип шлема", DekaTreki.VIDEO + 5, 48_000L * 60, 48_000L * 3, 0, 0f, null)
        m.deki.fx[2].tip = DekaFx.REVERB
        val t = DjSostoyanie.json(m, DjSostoyanie.Okno(DjPult.DEKI, true, para = 1))
        val m2 = FonMiks()
        val o = DjSostoyanie.primenit(t, m2)!!
        assertEquals(1, o.para)
        assertEquals(0.4f, m2.deki.kanal[3], 1e-3f); assertTrue(m2.deki.uho[2]); assertEquals(0, m2.deki.storona[3])
        assertEquals("Клип шлема", m2.deki.deka(3).nazvanie); assertEquals(DekaTreki.VIDEO + 5, m2.deki.deka(3).id)
        assertTrue(m2.deki.deka(3).nuzhnaZagruzka())
        assertEquals(DekaFx.REVERB, m2.deki.fx[2].tip)
        // старый файл (две деки) читается: C и D — как были
        val star = """{"deki":{"a":{"id":3,"trek":"x","vsego":96000,"poz":0,"cue":0,"temp":0},"kanal_a":0.5}}"""
        val m3 = FonMiks(); DjSostoyanie.primenit(star, m3)
        assertEquals(0.5f, m3.deki.kanal[0], 1e-3f); assertEquals(1f, m3.deki.kanal[2], 1e-3f)
    }

    @Test fun shemyZapominayutVseChetyre() {
        val m = FonMiks()
        val sh = FxShemy(null)
        m.deki.fx[3].apply { tip = DekaFx.GEJT; vkl = true; eq.vysokie = -0.5f }
        sh.sohranit(1, m)
        m.deki.fx[3].sbros()
        sh.vernut(m)
        assertEquals(DekaFx.GEJT, m.deki.fx[3].tip); assertTrue(m.deki.fx[3].vkl)
    }

    /** Ответ /deki для Плюса — все четыре деки и сторона кроссфейдера словом. */
    @Test fun jsonChetyreDeki() {
        val dk = Deki()
        dk.storona[3] = 0; dk.kanal[2] = 0.3f
        val j = Json.obekt(dk.json())!!
        for (k in Deki.KLYUCHI) assertTrue(k, j.containsKey(k))
        @Suppress("UNCHECKED_CAST") val d = j["d"] as Map<String, Any?>
        assertEquals("mimo", d["storona"])
        @Suppress("UNCHECKED_CAST") assertEquals(0.3, ((j["c"] as Map<String, Any?>)["kanal"] as Number).toDouble(), 1e-3)
    }

    @Test fun oknoParaIBukvy() {
        val log = ArrayList<String>()
        val p = DjPult(object : DjPult.Deystviya {
            override fun komanda(k: String, a: String) {}
            override fun ruchka(id: String, v: Float) {}
            override fun kill(n: Int, da: Boolean) {}
            override fun gromkost(id: String, v: Float, konec: Boolean) {}
            override fun pad(n: Int) {}
            override fun derzhat(id: String, da: Boolean) {}
            override fun sbros() {}
            override fun tik() {}
            override fun zapis() {}
            override fun golosVZapis(da: Boolean) {}
            override fun deka(n: Int, k: String, v: Float) { log += "deka $n $k" }
            override fun kross(v: Float) {}
            override fun spisok(n: Int) {}
            override fun zagruzit(n: Int, t: DjPult.Trek) {}
            override fun studiya(k: String, a: Int, b: Int, v: Int) {}
            override fun spisokZvukov(r: Int) {}
        }).apply { raskladka(1600f, 900f) }
        p.stranica = DjPult.DEKI
        assertEquals("A", p.bukva(0)); assertEquals("B", p.bukva(1))
        val r = p.el("para").r
        assertTrue(p.vidno(p.el("para")))
        p.kasanie(1, DjPult.VNIZ, r.cx, r.cy, 0); p.kasanie(1, DjPult.VVERH, r.cx, r.cy, 50)
        assertEquals(1, p.para); assertEquals("C", p.bukva(0)); assertEquals("D", p.bukva(1))
        val a = p.otpechatok(); p.para = 0
        assertTrue(a != p.otpechatok())                                    // смена пары — перерисовка
        p.stranica = DjPult.MIKS
        assertFalse(p.vidno(p.el("para")))
    }
}
