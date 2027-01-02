package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** 2.8.26: петли, «по кругу», ролл, метки, тормоз, джог, гейн и эффекты деки, правый стик в пульте. */
class DekaPetliTest {
    private val rate = DekaZvuk.RATE

    /** Дека с «треком» [sek] с: кадр i = синус 440 Гц (громкость 8000), 120 BPM, доля 0 с начала. */
    private fun deka(sek: Double = 4.0): DekaZvuk {
        val d = DekaZvuk("A")
        val n = (sek * rate).toInt()
        val v = d.nachat("t", 1, n.toLong())
        d.dopisat(v, ShortArray(2 * n) { (sin(2 * PI * 440 * (it / 2) / rate) * 8000).toInt().toShort() }, n)
        d.zakonchit(v)
        d.bpm = 120.0; d.dolya0 = 0.0
        return d
    }

    private fun igrat(d: DekaZvuk, kadrov: Int) { var k = kadrov; while (k > 0) { val n = minOf(1024, k); d.vzyat(n, FloatArray(n), FloatArray(n), 1f, 1f); k -= n } }

    @Test fun poKruguIPetlya() {
        val d = deka(2.0)
        d.povtor = true; d.igraet = true
        igrat(d, (2.5 * rate).toInt())
        assertTrue("по кругу — играет дальше", d.igraet)
        assertEquals(0.5 * rate, d.poz, rate * 0.01)
        d.povtor = false
        d.poz = 0.6 * rate                                                    // доля 0,5 с: петля 1 доля — с 0,5 с
        val sek = d.petlyu(1.0)
        assertEquals(0.5, sek, 1e-9); assertEquals(0.5 * rate, d.petlyaNach, 1.0)
        igrat(d, rate)                                                        // секунда — всё внутри петли
        assertTrue(d.poz >= d.petlyaNach && d.poz < d.petlyaKon)
        d.petlyaRaz(0.25); assertEquals(0.25, d.petlyaDoli, 1e-9)              // 1/4 доли
        assertEquals(d.petlyaNach + 0.125 * rate, d.petlyaKon, 1.0)
        d.petlyu(0.0); assertFalse(d.petlya)
    }

    @Test fun rollVozvrashchaetKudaNado() {
        val d = deka(4.0)
        d.igraet = true; d.poz = 1.0 * rate
        d.rollNazhat(0.25)                                                    // держит РОЛЛ четверть доли
        igrat(d, rate / 2)
        assertTrue(d.poz < 1.0 * rate + 0.126 * rate)                         // крутится в петле 1/4 доли = 1/8 с
        d.rollOtpustit()
        igrat(d, 1)                                                           // сдвиг забирает звук
        assertEquals(1.5 * rate, d.poz, 3.0)                                  // как будто играл всё это время
        assertFalse(d.petlya)
    }

    @Test fun metkiITormoz() {
        val d = deka(4.0)
        d.poz = 1.25 * rate
        assertTrue(d.metka(0).startsWith("метка 1 — 0:01"))
        d.poz = 3.0 * rate
        assertTrue(d.metka(0).startsWith("к метке 1"))
        assertEquals(1.25 * rate, d.poz, 1.0); assertTrue(d.igraet)
        d.metka(0, udalit = true); assertEquals(-1L, d.metki[0])
        d.tormoz(0.2)
        igrat(d, rate / 2)
        assertFalse("тормоз — остановился", d.igraet)
        val p = d.poz
        assertTrue("за 0,2 с проехал меньше, чем на ходу", p - 1.25 * rate < 0.2 * rate * 0.6)
    }

    @Test fun dzhogIDiapazon() {
        val d = deka(4.0)
        d.igraet = true; d.bend = 0.2f
        igrat(d, 1024)
        assertEquals(1024 * 1.2, d.poz, 1.0)                                  // подтолкнул — быстрее на миг
        assertTrue(abs(d.bend) < 0.2f)                                        // и гаснет сам
        d.diapazon = 0.5f; d.temp = 0.3f; d.bend = 0f
        val p = d.poz; igrat(d, 1000)
        assertEquals(1300.0, d.poz - p, 1.0)                                  // ±50 % — темп +30 % не обрезан
    }

    @Test fun gainIEffektyDeki() {
        val dk = Deki()
        for (d in listOf(dk.a, dk.b)) { val n = rate; val v = d.nachat(d.imya, 1, n.toLong())
            d.dopisat(v, ShortArray(2 * n) { (sin(2 * PI * 440 * (it / 2) / rate) * 8000).toInt().toShort() }, n); d.zakonchit(v) }
        dk.a.igraet = true; dk.a.povtor = true; dk.kross = -1f
        fun uroven(): Double { val l = FloatArray(1024); val r = FloatArray(1024); dk.smeshat(1024, l, r, FloatArray(1024), FloatArray(1024)); return l.maxOf { abs(it).toDouble() } }
        val bylo = uroven()
        dk.a.gainDb = -6f
        uroven()
        assertEquals(bylo / 2, uroven(), bylo * 0.03)                         // −6 дБ — вдвое
        dk.a.gainDb = 0f
        for (t in 1..6) {                                                     // каждый эффект — звучит, без NaN и без перегруза
            val fx = dk.fx[0]; fx.tip = t; fx.vkl = true; fx.sila = 0.8f
            repeat(10) { val x = uroven(); assertTrue("${DekaFx.IMENA[t]}: $x", x.isFinite() && x < 60_000) }
        }
        val fx = dk.fx[0]; fx.tip = DekaFx.GEJT; fx.sila = 1f; fx.dolya = 0.25
        val l = FloatArray(rate / 2); dk.smeshat(l.size, l, FloatArray(l.size), FloatArray(l.size), FloatArray(l.size))
        assertTrue("гейт рубит: есть тишина", l.count { abs(it) < 1f } > l.size / 5)
        fx.vkl = false; fx.tip = DekaFx.NET; repeat(5) { uroven() }
        assertTrue(dk.fx[0].neytralno())
    }

    @Test fun stikVPulte() {
        val log = ArrayList<String>()
        val p = DjPult(object : DjPult.Deystviya {
            override fun komanda(k: String, a: String) { log += "komanda $k $a" }
            override fun ruchka(id: String, v: Float) { log += "ruchka $id ${"%.2f".format(java.util.Locale.ROOT, v)}" }
            override fun kill(n: Int, da: Boolean) {}
            override fun gromkost(id: String, v: Float, konec: Boolean) { log += "gromkost $id $konec" }
            override fun pad(n: Int) {}; override fun derzhat(id: String, da: Boolean) {}; override fun sbros() {}; override fun tik() {}
            override fun zapis() {}; override fun golosVZapis(da: Boolean) {}
            override fun deka(n: Int, k: String, v: Float) { log += "deka $n $k" }
            override fun kross(v: Float) {}; override fun spisok(n: Int) {}; override fun zagruzit(n: Int, t: DjPult.Trek) {}
            override fun studiya(k: String, a: Int, b: Int, v: Int) {}; override fun spisokZvukov(r: Int) {}
            override fun dekaDop(n: Int, q: Map<String, String>, tiho: Boolean) { log += "dop $n $q" }
        })
        p.raskladka(1600f, 900f)
        p.stranica = DjPult.MIKS
        val f = p.el("filtr").r
        assertTrue(p.stik(f.cx, f.cy, 0f, 1f, 0))                             // луч на ФИЛЬТРЕ, стик вверх
        assertEquals("ruchka filtr 0.06", log.last())
        val sh = p.el("shlem").r
        p.stik(sh.cx, sh.cy, 0f, -1f, 100)
        assertEquals("gromkost shlem false", log.last())
        assertFalse(p.kadr(300)); assertTrue(p.kadr(700))                      // полсекунды без стика — «отпустил»
        assertEquals("gromkost shlem true", log.last())
        p.stranica = DjPult.FX
        val g = p.el("gain_b").r
        p.stik(g.cx, g.cy, 0f, 1f, 1000)
        assertTrue(log.last(), log.last().startsWith("dop 1 {gain="))
        p.stranica = DjPult.DEKI
        val o = p.el("obzor_a").r
        p.stik(o.cx, o.cy, 1f, 0f, 2000)                                       // по волне вбок — перемотка (2.8.28)
        assertEquals("dop 0 {sdvig=0.50}", log.last())
        p.stik(o.cx, o.cy, 0f, -1f, 2100)                                      // вниз — назад
        assertEquals("dop 0 {sdvig=-0.50}", log.last())
        DjPult.STIK_PEREMOTKA_S = 2f
        p.stik(o.cx, o.cy, 0f, 1f, 2200)
        assertEquals("dop 0 {sdvig=2.00}", log.last())
        DjPult.STIK_PEREMOTKA_S = 0.5f
        assertFalse(p.stik(5f, 5f, 0f, 1f, 3000))                              // мимо всего — ничего
        DjPult.STIK_NAOBOROT = true
        p.stranica = DjPult.MIKS; p.znach["filtr"] = 0.3f
        p.stik(f.cx, f.cy, 0f, 1f, 4000)
        assertEquals("ruchka filtr 0.24", log.last())
        DjPult.STIK_NAOBOROT = false
    }
}

/** 2.8.26 из списка «на потом»: KEY LOCK, петля руками, сэмплер, свои пэды. */
class DekaKlyuchIPadyTest {
    private val rate = DekaZvuk.RATE

    private fun sinus(gc: Double, sek: Double): DekaZvuk {
        val d = DekaZvuk("A"); val n = (sek * rate).toInt()
        val v = d.nachat("t", 1, n.toLong())
        d.dopisat(v, ShortArray(2 * n) { (sin(2 * PI * gc * (it / 2) / rate) * 8000).toInt().toShort() }, n); d.zakonchit(v)
        return d
    }

    /** Частота по переходам через ноль. */
    private fun chastota(x: FloatArray): Double { var k = 0; for (i in 1 until x.size) if (x[i - 1] < 0 && x[i] >= 0) k++; return k * rate.toDouble() / x.size }

    @Test fun klyuchDerzhitVysotu() {
        val d = sinus(440.0, 4.0)
        d.igraet = true; d.temp = 0.2f; d.diapazon = 0.5f; d.klyuch = true
        val l = FloatArray(rate); var k = 0
        while (k < rate) { val n = minOf(1024, rate - k); val tl = FloatArray(n); d.vzyat(n, tl, FloatArray(n), 1f, 1f); tl.copyInto(l, k); k += n }
        val f = chastota(l.copyOfRange(rate / 4, rate))
        assertEquals("высота та же", 440.0, f, 15.0)
        assertEquals("а трек идёт на 20 % быстрее", 1.2 * rate, d.poz, rate * 0.03)
        d.klyuch = false                                                     // без ключа — как винил: выше
        val l2 = FloatArray(rate / 2); d.vzyat(l2.size, l2, FloatArray(l2.size), 1f, 1f)
        assertEquals(528.0, chastota(l2), 15.0)
    }

    @Test fun petlyaRukamiISempl() {
        val d = sinus(440.0, 4.0)
        d.poz = 1.0 * rate
        assertTrue(d.petlyaVhod().startsWith("IN 0:01"))
        d.poz = 1.5 * rate
        assertTrue(d.petlyaVyhod().startsWith("петля 0.50 с"))
        assertTrue(d.petlya); assertEquals(1.0 * rate, d.petlyaNach, 1.0)
        val s = d.sempl()!!                                                    // петля — в сэмпл
        assertEquals(rate / 2, s.size)
        d.petlyu(0.0); d.poz = 2.0 * rate; d.bpm = 120.0
        assertEquals(rate / 4, d.sempl(0.5)!!.size)                           // полдоли при 120 BPM — 0,25 с
    }

    @Test fun svoiPady() {
        val dir = java.nio.file.Files.createTempDirectory("pady").toFile()
        try {
            val p = SvoiPady(dir)
            val tapy = java.util.concurrent.CopyOnWriteArrayList<(ShortArray, Int) -> Unit>()
            assertTrue(p.nachat(2, tapy)); assertFalse(p.nachat(3, tapy))     // одна запись за раз
            val c = ShortArray(1600) { i -> if (i in 400..1200) (sin(2 * PI * 300 * i / 16000.0) * 5000).toInt().toShort() else 0 }
            for (t in tapy) t(c, c.size)
            val (n, sek) = p.konchit(tapy)!!
            assertEquals(2, n); assertTrue("тишина по краям обрезана: $sek", sek in 0.05..0.07)
            assertTrue(tapy.isEmpty())
            assertEquals(29_500.0, p.dat(2)!!.maxOf { abs(it.toInt()) }.toDouble(), 50.0)        // громкость выровнена
            assertTrue(SvoiPady(dir).est(2))                                       // пережил перезапуск
            assertTrue(p.sbros(2)); assertFalse(SvoiPady(dir).est(2))
            assertEquals(null, p.postavit(1, ShortArray(1000)))                    // тишина — не ставим
            assertTrue(p.json().startsWith("{\"svoi\":[false,"))
            assertEquals(30, SvoiPady.iz16k(ShortArray(10)).size)
        } finally { dir.deleteRecursively() }
    }
}
