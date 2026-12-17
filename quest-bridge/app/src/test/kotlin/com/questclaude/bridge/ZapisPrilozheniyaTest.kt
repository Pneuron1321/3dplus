package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.8.29: запись → «на деку» и «АВТО НА ДЕКУ»; APK через мост; заказ «следующим/третьим» и скорость до 2× на деке A. */
class ZapisPrilozheniyaTest {
    private fun fon(): Fon {
        val dir = File.createTempFile("zap", "").apply { delete(); mkdirs(); deleteOnExit() }
        return Fon(dir, File(dir, "fon-nastroyki"))
    }

    @Test fun svobodnayaDekaPredpochitaetB() {
        val f = fon()
        assertEquals(1, f.svobodnayaDeka())                               // все стоят — B
        f.miks.deki.b.igraet = true
        assertEquals(0, f.svobodnayaDeka())                               // B играет — A
        f.miks.deki.a.igraet = true
        assertEquals(2, f.svobodnayaDeka())                               // A и B — C
        for (d in f.miks.deki.vse) d.igraet = true
        assertEquals(1, f.svobodnayaDeka())
        for (d in f.miks.deki.vse) d.igraet = false
    }

    @Test fun zapisZhdyotKnopkiIliAvto() {
        val f = fon()
        f.avtoNaDeku = false
        f.zapisGotova("plus-miks-1", 42L)
        assertEquals(Triple("plus-miks-1", 42L, 1), f.zapisZhdyot)          // ждёт кнопки «▶ ЗАПИСЬ НА ДЕКУ B»
        assertEquals("мост не запущен", f.zapisNaDeku())                    // без Android загрузить нечем — ждёт дальше
        f.avtoNaDeku = true
        val t = DjSostoyanie.json(f.miks, DjSostoyanie.Okno(DjPult.DEKI, true))
        assertTrue(t.contains("\"avto_na_deku\":true"))
        DjSostoyanie.avtoNaDeku = false
        DjSostoyanie.primenit(t, FonMiks())
        assertTrue("АВТО НА ДЕКУ помнится после перезапуска", DjSostoyanie.avtoNaDeku)
        f.avtoNaDeku = false
    }

    @Test fun knopkaNaDekuTolkoKogdaZhdyot() {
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
            override fun deka(n: Int, k: String, v: Float) {}
            override fun kross(v: Float) {}
            override fun spisok(n: Int) {}
            override fun zagruzit(n: Int, t: DjPult.Trek) {}
            override fun studiya(k: String, a: Int, b: Int, v: Int) {}
            override fun spisokZvukov(r: Int) {}
        }).apply { raskladka(1600f, 900f) }
        p.stranica = DjPult.DEKI
        assertFalse(p.vidno(p.el("na_deku")))
        assertTrue(p.vidno(p.el("avto_deka")))
        p.zapisZhdyot = "B · plus-miks-1"
        assertTrue(p.vidno(p.el("na_deku")))
        val r = p.el("na_deku").r; val a = p.el("avto_deka").r; val s = p.el("para").r
        assertTrue("не налезают", r.x + r.w <= a.x && a.x + a.w <= s.x)
    }

    @Test fun dlinnayaZapisNeNaDeku() {                                  // 2.8.30: дека — до 12 мин; длиннее — честно, без кнопки
        val f = fon()
        f.zapisGotova("plus-miks-dlinnyj", 7L, sek = 40 * 60L)
        assertNull(f.zapisZhdyot)
        assertEquals("запись «plus-miks-dlinnyj» — 40 мин, на деку влезает до 12", f.zapisNaDeku())
        f.zapisGotova("plus-miks-2", 8L, sek = 5 * 60L)
        assertEquals("", f.zapisNeVlezla)
        assertEquals(Triple("plus-miks-2", 8L, 1), f.zapisZhdyot)
    }

    @Test fun avtoSledTolkoMuzyke() {                                    // 2.8.30: трек с пульта на деке A доигрывает и стоит
        assertTrue(MuzDeka.avtoSled(true, "Hope", "Hope"))
        assertFalse(MuzDeka.avtoSled(true, "Hope", "Neon Highway"))     // поставили руками — не «следующий»
        assertFalse(MuzDeka.avtoSled(false, "Hope", "Hope"))
        assertFalse(MuzDeka.avtoSled(true, "", ""))
    }

    @Test fun diapazonPodSkorost() {                                     // 2.8.30: ползунок деки A не становится ±100 % зря
        assertEquals(0.08f, MuzDeka.diapazon(1.0, 0.08f), 1e-6f)
        assertEquals(0.08f, MuzDeka.diapazon(1.05, 0.08f), 1e-6f)
        assertEquals(0.5f, MuzDeka.diapazon(1.3, 0.08f), 1e-6f)
        assertEquals(1f, MuzDeka.diapazon(2.0, 0.08f), 1e-6f)
        assertEquals(0.5f, MuzDeka.diapazon(1.0, 0.5f), 1e-6f)          // назад к 1× — как было, ручку не дёргаем
        val f = fon()
        f.komandaMuzyki("skorost", "1.05")
        assertEquals(0.08f, f.miks.deki.a.diapazon, 1e-6f)
        f.komandaMuzyki("skorost", "1")
    }

    @Test fun apkPapkaChistitsya() {                                     // 2.8.30: прежние APK не копятся в кэше моста
        val d = File.createTempFile("apk", "").apply { delete(); mkdirs(); deleteOnExit() }
        for (n in listOf("old-1.apk", "old-2.APK", "CSVR.apk", "zametka.txt")) File(d, n).writeText("x")
        assertEquals(2, Prilozheniya.ochistit(d, "CSVR.apk"))
        assertEquals(setOf("CSVR.apk", "zametka.txt"), d.list()!!.toSet())
    }

    @Test fun imyaApk() {
        assertEquals("CSVR-1.0.6.apk", Prilozheniya.imyaApk("CSVR-1.0.6.apk"))
        assertEquals("CSVR-1.0.6.apk", Prilozheniya.imyaApk("/sdcard/Download/CSVR-1.0.6.apk"))
        assertEquals("my_game_.apk", Prilozheniya.imyaApk("my game!.apk"))
        assertNull(Prilozheniya.imyaApk("virus.exe"))
        assertNull(Prilozheniya.imyaApk("../../.apk"))
        assertNull(Prilozheniya.imyaApk(null))
    }

    @Test fun zakazISkorost() {
        val f = fon()
        assertEquals("заказ сброшен (было 0)", f.komandaMuzyki("ochered", "sbros"))
        assertTrue(f.komandaMuzyki("ochered", "2|Hope").startsWith("трека «Hope» нет на деках"))   // без Android треков нет
        assertTrue(f.komandaMuzyki("ochered", "").startsWith("дальше: "))
        assertEquals("скорость 2×", f.komandaMuzyki("skorost", "2"))      // как было у muzyka — до 2×
        assertEquals(1f, f.miks.deki.a.temp, 1e-4f)
        assertEquals(2.0, MuzDeka.skorost(1.0, "3")!!, 1e-9)
        f.komandaMuzyki("skorost", "1")
    }
}
