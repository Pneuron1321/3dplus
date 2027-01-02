package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** 2.8.28 «РЕЖИМ» (все эффекты выкл/вкл, ручки на местах) и схемы эффектов 1–6 (Александр 08–09.12). */
class FxShemyTest {
    private fun papka() = File.createTempFile("shemy", "").apply { delete(); mkdirs(); deleteOnExit() }

    /** Уровень синуса [hz] после [d], дБ к исходному (последняя половина секунды — после плавного хода ручек). */
    private fun uroven(obr: (FloatArray, FloatArray, Int) -> Unit, hz: Float): Double {
        val n = FonMiks.BLOK
        var vh = 0.0; var vyh = 0.0; var k = 0
        for (b in 0 until 48) {
            val l = FloatArray(n) { (8000 * sin(2 * PI * hz * (b * n + it) / 48_000)).toFloat() }
            val r = l.copyOf()
            val src = l.copyOf()
            obr(l, r, n)
            if (b >= 24) for (i in 0 until n) { vh += src[i].toDouble() * src[i]; vyh += l[i].toDouble() * l[i]; k++ }
        }
        return 10 * log10(maxOf(vyh, 1e-9) / vh)
    }

    @Test fun rezhimObshchiyZvukChistyyRuchkiNaMeste() {
        val d = DjZvuk().apply { filtr = -1f; vysokie = -1f; eho = 0.6f }
        assertTrue(uroven(d::obrabotat, 5000f) < -24)                       // фильтр работает
        d.obhod = true
        repeat(3) { uroven(d::obrabotat, 5000f) }                            // хвост эха гаснет сам (как при снятой ручке)
        assertEquals(0.0, uroven(d::obrabotat, 5000f), 0.5)                  // «РЕЖИМ»: как пришло
        assertEquals(-1f, d.filtr); assertEquals(-1f, d.vysokie); assertEquals(0.6f, d.eho)   // ручки стоят
        assertEquals("", d.opisanie())
        repeat(200) { d.obrabotat(FloatArray(FonMiks.BLOK), FloatArray(FonMiks.BLOK), FonMiks.BLOK) }
        assertTrue("обход и хвост эха кончился — обработки нет", d.neytralno())
        d.obhod = false
        assertFalse(d.neytralno())
        assertTrue(uroven(d::obrabotat, 5000f) < -24)                       // выключили — звучит как было
    }

    @Test fun rezhimDekiEffektMolchit() {
        val x = DekaFx().apply { tip = DekaFx.KRASH; sila = 1f; vkl = true; eq.filtr = -1f }
        val obr = { l: FloatArray, r: FloatArray, n: Int -> x.obrabotat(l, r, n, 24_000.0) }
        assertTrue(uroven(obr, 5000f) < -10)
        x.obhod = true
        assertEquals(0.0, uroven(obr, 5000f), 0.5)
        assertTrue(x.vkl); assertEquals(DekaFx.KRASH, x.tip)
        val m = FonMiks()
        m.obhod = true
        assertTrue(m.dj.obhod && m.deki.fx.all { it.obhod && it.eq.obhod })
    }

    @Test fun sohranitZagruzitVernutIzmeneno() {
        val m = FonMiks()
        val sh = FxShemy(null)
        assertEquals("схема 2 пустая — сначала «СОХРАНИТЬ В» и 2", sh.zagruzit(2, m))
        m.dj.filtr = -0.92f; m.dj.srednie = -0.5f; m.dj.kill[2] = true; m.dj.eho = 0.39f
        m.deki.fx[1].apply { tip = DekaFx.EHO; sila = 0.7f; vkl = true; eq.nizkie = -0.3f }
        m.deki.fx[0].eq.vysokie = 0.4f
        assertEquals("сохранил в схему 3", sh.sohranit(3, m))
        assertEquals(3, sh.aktivnaya); assertFalse(sh.izmeneno(m))
        m.dj.sbros(); m.deki.fx.forEach { it.sbros() }                     // всё в ноль
        assertTrue(sh.izmeneno(m))
        assertEquals("вернул схему 3", sh.vernut(m))
        assertEquals(-0.92f, m.dj.filtr, 1e-3f); assertEquals(-0.5f, m.dj.srednie, 1e-3f); assertTrue(m.dj.kill[2])
        assertEquals(0.39f, m.dj.eho, 1e-3f)
        assertEquals(DekaFx.EHO, m.deki.fx[1].tip); assertTrue(m.deki.fx[1].vkl); assertEquals(0.7f, m.deki.fx[1].sila, 1e-3f)
        assertEquals(-0.3f, m.deki.fx[1].eq.nizkie, 1e-3f); assertEquals(0.4f, m.deki.fx[0].eq.vysokie, 1e-3f)
        assertFalse(sh.izmeneno(m))
        m.deki.fx[1].vkl = false
        assertEquals("сохранил в схему 1", sh.sohranit(1, m))               // вторая схема — без эффекта
        assertEquals("схема 3", sh.zagruzit(3, m)); assertTrue(m.deki.fx[1].vkl)
        assertEquals("схема 1", sh.zagruzit(1, m)); assertFalse(m.deki.fx[1].vkl)
        assertEquals("схемы 1–6", sh.zagruzit(7, m))
        assertEquals(1, sh.aktivnaya)
    }

    @Test fun shemyIRezhimPerezhivayutPerezapusk() {
        val f = File(papka(), "fx-shemy.json")
        val m = FonMiks()
        val sh = FxShemy(f)
        m.dj.filtr = 0.3f; sh.sohranit(5, m)
        sh.obhod(m, true)
        val m2 = FonMiks()                                                  // «перезапуск моста»
        val sh2 = FxShemy(f).also { it.prochitat(m2) }
        assertTrue(m2.obhod)
        assertEquals(5, sh2.aktivnaya)
        assertTrue(sh2.zanyata(5)); assertFalse(sh2.zanyata(1))
        assertTrue(sh2.izmeneno(m2))                                        // ручки в ноль, схема — нет
        sh2.zagruzit(5, m2)
        assertEquals(0.3f, m2.dj.filtr, 1e-3f)
        assertTrue(sh2.json(m2).contains("\"obhod\":true"))
        File(f.path).writeText("битый {")
        val m3 = FonMiks(); FxShemy(f).prochitat(m3)                        // битый файл — всё пусто, эффекты вкл
        assertFalse(m3.obhod)
    }

    @Test fun fonDjRezhimIShemy() {
        val dir = papka()
        val f = Fon(dir, File(dir, "fon-nastroyki"))
        assertTrue(f.dj(mapOf("obhod" to "1")).contains("\"obhod\":true"))
        assertTrue(f.miks.obhod)
        f.dj(mapOf("obhod" to "perekl"))
        assertFalse(f.miks.obhod)
        f.dj(mapOf("filtr" to "-0.5"))
        assertTrue(f.dj(mapOf("shema_sohrani" to "2")).contains("сохранил в схему 2"))
        f.dj(mapOf("filtr" to "0"))
        assertTrue(f.dj(mapOf("shema_vernut" to "1")).contains("вернул схему 2"))
        assertEquals(-0.5f, f.miks.dj.filtr, 1e-3f)
        f.dj(mapOf("obhod" to "1"))
        val f2 = Fon(dir, File(dir, "fon-nastroyki"))                       // перезапуск моста
        assertTrue(f2.miks.obhod)
        assertEquals(2, f2.shemy.aktivnaya)
    }
}
