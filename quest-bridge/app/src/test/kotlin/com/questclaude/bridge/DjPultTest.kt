package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8.21 DJ-пульт без Android: раскладка, пальцы (несколько сразу), ручки, фейдеры, кнопки, пэды, «держать». */
class DjPultTest {
    private val log = ArrayList<String>()
    private val d: DjPult.Deystviya = object : DjPult.Deystviya {
        override fun komanda(k: String, a: String) { log += "komanda $k $a".trim() }
        override fun ruchka(id: String, v: Float) { log += "ruchka $id ${"%.2f".format(java.util.Locale.ROOT, v)}" }
        override fun kill(n: Int, da: Boolean) { log += "kill $n $da" }
        override fun gromkost(id: String, v: Float, konec: Boolean) { log += "gromkost $id ${"%.2f".format(java.util.Locale.ROOT, v)} $konec" }
        override fun pad(n: Int) { log += "pad $n" }
        override fun derzhat(id: String, da: Boolean) { log += "derzhat $id $da" }
        override fun sbros() { log += "sbros" }
        override fun tik() { log += "tik" }
        override fun zapis() { log += "zapis" }
        override fun golosVZapis(da: Boolean) { log += "golos $da" }
        override fun deka(n: Int, k: String, v: Float) { log += "deka $n $k ${"%.2f".format(java.util.Locale.ROOT, v)}" }
        override fun kross(v: Float) { log += "kross ${"%.2f".format(java.util.Locale.ROOT, v)}" }
        override fun spisok(n: Int) { log += "spisok $n"; p.treki = treki; p.spisokDlya = n }
        override fun zagruzit(n: Int, t: DjPult.Trek) { log += "zagruzit $n ${t.nazvanie}" }
        override fun studiya(k: String, a: Int, b: Int, v: Int) { log += "studiya $k $a $b $v" }
        override fun spisokZvukov(r: Int) { log += "zvuki $r"; p.treki = treki.take(3) }
        override fun dirizher(q: Map<String, String>) { log += "dirizher " + q.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" } }
        override fun trekOkno() { log += "trekOkno" }
    }
    private val treki = (1..20).map { DjPult.Trek(it.toLong(), "Трек $it", if (it <= 15) "Треки Плюса" else "Записи пульта", 200_000) }
    private val p: DjPult = DjPult(d).apply { raskladka(1600f, 900f) }
    private fun el(id: String) = p.el(id).r
    private fun tron(palec: Int, chto: Int, id: String, dy: Float = 0f, t: Long = 0) = p.kasanie(palec, chto, el(id).cx, el(id).cy + dy, t)

    @Test fun raskladkaBezNalozheniyICeliKrupnye() {
        for (w in listOf(1600f to 900f, 1280f to 720f, 1920f to 1080f, 1200f to 900f)) for (str in listOf(DjPult.MIKS, DjPult.DEKI, DjPult.FX, DjPult.STUDIYA, DjPult.DIRIZHER))
                for (sh in 0..3) {                                              // 2.8.27: шторки — закрыты, A, B, обе
            p.raskladka(w.first, w.second)
            p.stranica = str
            for (n in 0..1) { p.shtorka[n] = (sh shr n) and 1 == 1; p.shtorkaDolya[n] = if (p.shtorka[n]) 1f else 0f }
            val e = p.elementy.filter { p.vidno(it) }
            for (i in e.indices) {
                val a = e[i].r
                assertTrue("${e[i].id} в окне", a.x >= 0 && a.y >= 0 && a.x + a.w <= w.first + 0.5f && a.y + a.h <= w.second + 0.5f)
                assertTrue("${e[i].id} мелкий", minOf(e[i].sw, e[i].sh) >= 72f)                   // ≥ 72 точек сетки
                for (j in i + 1 until e.size) {
                    val b = e[j].r
                    val nalozh = a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h
                    assertFalse("${e[i].id} и ${e[j].id} налезают", nalozh)
                }
            }
        }
        for (n in 0..1) { p.shtorka[n] = false; p.shtorkaDolya[n] = 0f }
        p.raskladka(1280f, 720f)
        assertEquals(0.8f, p.masshtab, 1e-6f)
        assertTrue(el("pad0").w >= 0.8f * 132)                                     // пэд в окне 1280 — 123 точки
    }

    @Test fun ruchkaTyanetIDvoinoeKasanie() {
        tron(1, DjPult.VNIZ, "filtr", t = 1000)
        p.kasanie(1, DjPult.DVIG, el("filtr").cx, el("filtr").cy - el("filtr").h * 0.8f, 1100)   // вверх на полхода
        assertEquals(1f, p.znach["filtr"]!!, 0.001f)                                // двухсторонняя: полхода — от 0 до 1
        p.kasanie(1, DjPult.DVIG, el("filtr").cx, el("filtr").cy + el("filtr").h * 0.8f, 1200)   // вниз до −1
        assertEquals(-1f, p.znach["filtr"]!!, 0.001f)
        p.kasanie(1, DjPult.VVERH, el("filtr").cx, el("filtr").cy, 1300)
        assertEquals("ruchka filtr -1.00", log.last())
        tron(1, DjPult.VNIZ, "filtr", t = 2000); tron(1, DjPult.VVERH, "filtr", t = 2050)
        tron(1, DjPult.VNIZ, "filtr", t = 2200)                                     // двойное — в середину
        assertEquals(0f, p.znach["filtr"]!!, 0f)
        p.kasanie(1, DjPult.DVIG, el("filtr").cx, el("filtr").cy - el("filtr").h * 0.16f, 2300)   // и дальше тянется от 0
        assertEquals(0.2f, p.znach["filtr"]!!, 0.01f)
        tron(1, DjPult.VVERH, "filtr", t = 2400)
        // у середины — щелчок в 0
        tron(2, DjPult.VNIZ, "nizkie", t = 5000)
        p.kasanie(2, DjPult.DVIG, el("nizkie").cx, el("nizkie").cy - 3f, 5100)
        assertEquals(0f, p.znach["nizkie"]!!, 0f)
        tron(2, DjPult.VVERH, "nizkie", t = 5200)
    }

    @Test fun dvaFaderaDvumyaRukami() {
        tron(1, DjPult.VNIZ, "shlem"); tron(2, DjPult.VNIZ, "efir")
        val h = el("shlem").h * 0.86f
        p.kasanie(1, DjPult.DVIG, el("shlem").cx, el("shlem").cy - h / 3, 10)    // +0,5
        p.kasanie(2, DjPult.DVIG, el("efir").cx + 200f, el("efir").cy + h / 3, 10)   // ушёл в сторону — ведёт дальше
        assertEquals(1.5f, p.znach["shlem"]!!, 0.01f)
        assertEquals(0.5f, p.znach["efir"]!!, 0.01f)
        assertTrue(p.derzhit("shlem") && p.derzhit("efir"))
        tron(1, DjPult.VVERH, "shlem"); tron(2, DjPult.VVERH, "efir")
        assertTrue(log.contains("gromkost shlem 1.50 true") && log.contains("gromkost efir 0.50 true"))   // отпустил — в файл
        p.izMosta("shlem", 0.3f)
        assertEquals(0.3f, p.znach["shlem"]!!, 0f)                                  // не держат — значение моста
        tron(3, DjPult.VNIZ, "shlem")
        p.izMosta("shlem", 0.9f)
        assertEquals(0.3f, p.znach["shlem"]!!, 0f)                                  // держат — не перебивает
    }

    @Test fun knopkaPriOtpuskaniiNaNey() {
        tron(1, DjPult.VNIZ, "sled")
        assertTrue("sled" in p.nazhato)
        assertEquals(listOf("tik"), log)                                            // щелчок сразу, команда — потом
        tron(1, DjPult.VVERH, "sled")
        assertEquals("komanda sled", log.last())
        log.clear()
        tron(1, DjPult.VNIZ, "pred")
        p.kasanie(1, DjPult.DVIG, el("pred").cx + 300f, el("pred").cy, 0)          // увёл палец — не сработает
        assertFalse("pred" in p.nazhato)
        p.kasanie(1, DjPult.VVERH, el("pred").cx + 300f, el("pred").cy, 0)
        assertFalse(log.any { it.startsWith("komanda") })
        p.igraet = true
        tron(1, DjPult.VNIZ, "pusk"); tron(1, DjPult.VVERH, "pusk")
        assertEquals("komanda stop", log.last())
        p.igraet = false
        tron(1, DjPult.VNIZ, "pusk"); tron(1, DjPult.VVERH, "pusk")
        assertEquals("komanda vkl", log.last())
    }

    @Test fun padyIPereklyuchateliSrazu() {
        tron(1, DjPult.VNIZ, "pad0")
        assertEquals(listOf("tik", "pad 0"), log)
        tron(2, DjPult.VNIZ, "pad6")                                                // второй палец — второй пэд
        assertEquals("pad 6", log.last())
        tron(1, DjPult.VVERH, "pad0"); tron(2, DjPult.VVERH, "pad6")
        tron(1, DjPult.VNIZ, "kill2")
        assertEquals("kill 2 true", log.last()); assertEquals(1f, p.znach["kill2"])
        tron(1, DjPult.VVERH, "kill2"); tron(1, DjPult.VNIZ, "kill2")
        assertEquals("kill 2 false", log.last())
        tron(1, DjPult.VVERH, "kill2")
        log.clear()
        tron(1, DjPult.VNIZ, "tik"); tron(1, DjPult.VVERH, "tik")                // щелчок выключен
        tron(1, DjPult.VNIZ, "pad3")
        assertEquals(listOf("pad 3"), log)
        tron(1, DjPult.VVERH, "pad3")
    }

    @Test fun derzhatIOtpustitVse() {
        tron(1, DjPult.VNIZ, "tishe")
        assertEquals("derzhat tishe true", log.last())
        tron(2, DjPult.VNIZ, "eho_udar")
        assertTrue(p.otpustitVse())                                                // окно потеряло касание
        assertTrue(log.contains("derzhat tishe false") && log.contains("derzhat eho_udar false"))
        assertTrue(p.nazhato.isEmpty())
        assertFalse(p.otpustitVse())
    }

    @Test fun pleylistyPoKrugu() {
        p.pleylisty = listOf("vice", "pixel", "pixel-b")
        p.pleylist = "vice"
        tron(1, DjPult.VNIZ, "pl_sled"); tron(1, DjPult.VVERH, "pl_sled")
        assertEquals("komanda pleylist pixel", log.last())
        p.pleylist = "pixel-b"
        tron(1, DjPult.VNIZ, "pl_sled"); tron(1, DjPult.VVERH, "pl_sled")
        assertEquals("komanda vse", log.last())                                     // после последнего — «все треки»
        p.pleylist = ""
        tron(1, DjPult.VNIZ, "pl_pred"); tron(1, DjPult.VVERH, "pl_pred")
        assertEquals("komanda pleylist pixel-b", log.last())
        tron(1, DjPult.VNIZ, "pl_sled"); tron(1, DjPult.VVERH, "pl_sled")
        assertEquals("komanda pleylist vice", log.last())
    }

    @Test fun zapisIGolos() {                       // 2.8.21: запись — при отпускании на кнопке; голос — переключатель
        tron(1, DjPult.VNIZ, "zapis")
        assertEquals(listOf("tik"), log)
        tron(1, DjPult.VVERH, "zapis")
        assertEquals("zapis", log.last())
        log.clear()
        tron(1, DjPult.VNIZ, "zapis")
        p.kasanie(1, DjPult.DVIG, el("zapis").cx, el("zapis").cy + 400f, 0)         // увёл палец — запись не трогаем
        p.kasanie(1, DjPult.VVERH, el("zapis").cx, el("zapis").cy + 400f, 0)
        assertEquals(listOf("tik"), log)
        tron(1, DjPult.VNIZ, "golos"); tron(1, DjPult.VVERH, "golos")
        assertEquals("golos true", log.last())
        tron(1, DjPult.VNIZ, "sbros"); tron(1, DjPult.VVERH, "sbros")
        assertEquals(1f, p.znach["golos"])                                          // «сброс звука» голос записи не трогает
    }

    @Test fun dekiStranicaIKnopki() {                // 2.8.21: деки — своя страница
        assertNull(p.pod(el("pusk_a").cx, el("pusk_a").cy).takeIf { it?.id == "pusk_a" })   // на «МИКШЕРЕ» дек не видно
        tron(1, DjPult.VNIZ, "tab_deki"); tron(1, DjPult.VVERH, "tab_deki")
        assertEquals(DjPult.DEKI, p.stranica)
        assertNull(p.pod(el("filtr").cx, el("filtr").cy)?.takeIf { it.id == "filtr" })      // а ручек микшера — на «ДЕКАХ»
        tron(1, DjPult.VNIZ, "pusk_b"); tron(1, DjPult.VVERH, "pusk_b")
        assertEquals("deka 1 pusk 0.00", log.last())
        tron(1, DjPult.VNIZ, "cue_a"); tron(1, DjPult.VVERH, "cue_a")
        assertEquals("deka 0 cue 0.00", log.last())
        tron(1, DjPult.VNIZ, "uho_b")
        assertEquals("deka 1 uho 1.00", log.last())
        tron(1, DjPult.VVERH, "uho_b")
        val o = el("obzor_a")
        p.kasanie(2, DjPult.VNIZ, o.x + o.w * 0.25f, o.cy, 0)               // волна — сразу туда
        assertEquals("deka 0 poz 0.25", log.last())
        p.kasanie(2, DjPult.DVIG, o.x + o.w * 0.6f, o.cy, 10)
        assertEquals("deka 0 poz 0.60", log.last())
        p.kasanie(2, DjPult.VVERH, o.x + o.w * 0.6f, o.cy, 20)
        tron(1, DjPult.VNIZ, "tab_miks"); tron(1, DjPult.VVERH, "tab_miks")
        assertEquals(DjPult.MIKS, p.stranica)
    }

    @Test fun krossfeyderTempIKanaly() {
        p.stranica = DjPult.DEKI
        val k = el("kross")
        tron(1, DjPult.VNIZ, "kross", t = 1000)
        p.kasanie(1, DjPult.DVIG, k.cx + k.w * 0.45f, k.cy, 1100)          // вправо на полхода — к B
        assertEquals("kross 1.00", log.last())
        tron(1, DjPult.VVERH, "kross", t = 1200)
        tron(1, DjPult.VNIZ, "kross", t = 1300)                              // двойное — в середину
        assertEquals("kross 0.00", log.last())
        tron(1, DjPult.VVERH, "kross", t = 1350)
        val t = el("temp_b")
        tron(2, DjPult.VNIZ, "temp_b", t = 5000)
        p.kasanie(2, DjPult.DVIG, t.cx - t.w * 0.45f * 0.5f, t.cy, 5100)   // влево на четверть — −0,5 (−4 %)
        assertEquals("deka 1 temp -0.50", log.last())
        tron(2, DjPult.VVERH, "temp_b", t = 5200)
        val a = el("kanal_a")
        tron(3, DjPult.VNIZ, "kanal_a")
        p.kasanie(3, DjPult.DVIG, a.cx, a.cy + a.h * 0.86f / 2, 0)           // канал A — вниз на полхода
        assertEquals("deka 0 kanal 0.50", log.last())
        tron(3, DjPult.VVERH, "kanal_a")
        assertFalse(log.any { it.startsWith("gromkost kanal") })              // каналы — не громкость шлема/эфира
    }

    @Test fun spisokTrekov() {
        p.stranica = DjPult.DEKI
        tron(1, DjPult.VNIZ, "trek_b"); tron(1, DjPult.VVERH, "trek_b")
        assertEquals("spisok 1", log.last()); assertEquals(1, p.spisokDlya)
        fun g(x: Float, y: Float) = Pair(p.x(x), p.y(y))
        // листать: палец вниз от строки 3 вверх на 2 строки
        val (x, y) = g(800f, DjPult.SP_VERH + 3 * DjPult.STROKA + 40f)
        p.kasanie(5, DjPult.VNIZ, x, y, 0)
        p.kasanie(5, DjPult.DVIG, x, y - p.masshtab * 2 * DjPult.STROKA, 0)
        p.kasanie(5, DjPult.VVERH, x, y - p.masshtab * 2 * DjPult.STROKA, 0)
        assertEquals(2 * DjPult.STROKA, p.spisokSdvig, 0.5f)
        assertFalse(log.any { it.startsWith("zagruzit") })                    // листал — не выбрал
        // коснуться первой видимой строки — это «Трек 3»
        val (x1, y1) = g(800f, DjPult.SP_VERH + 40f)
        p.kasanie(5, DjPult.VNIZ, x1, y1, 0); p.kasanie(5, DjPult.VVERH, x1, y1, 0)
        assertEquals("zagruzit 1 Трек 3", log.last())
        assertEquals(-1, p.spisokDlya)                                        // выбрал — список закрылся
        // папка «Записи пульта» — только её треки; «ЗАКРЫТЬ»
        tron(1, DjPult.VNIZ, "trek_a"); tron(1, DjPult.VVERH, "trek_a")
        val (xp, yp) = g(DjPult.SP_X0 + 16f + 1 * (DjPult.PAPKA_W + 12f) + 30f, 250f)   // 2.8.24: «Треки Плюса» — это «ВСЕ»
        p.kasanie(5, DjPult.VNIZ, xp, yp, 0); p.kasanie(5, DjPult.VVERH, xp, yp, 0)
        assertEquals("Записи пульта", p.spisokPapka)
        assertEquals(5, p.vidnyeTreki().size)
        val (xz, yz) = g(DjPult.SP_X1 - 60f, 250f)
        p.kasanie(5, DjPult.VNIZ, xz, yz, 0); p.kasanie(5, DjPult.VVERH, xz, yz, 0)
        assertEquals(-1, p.spisokDlya)
    }

    @Test fun sbrosINavedenie() {
        p.znach["filtr"] = 0.7f; p.znach["kill1"] = 1f; p.znach["eho"] = 0.4f; p.znach["duck"] = 0.1f
        tron(1, DjPult.VNIZ, "sbros"); tron(1, DjPult.VVERH, "sbros")
        assertEquals("sbros", log.last())
        assertEquals(0f, p.znach["filtr"]); assertEquals(0f, p.znach["kill1"]); assertEquals(0f, p.znach["eho"])
        assertEquals(0.1f, p.znach["duck"]!!, 0f)                                   // «под голос» — не звук пульта, не сбрасываем
        assertTrue(p.navesti(el("pad2").cx, el("pad2").cy)); assertEquals("pad2", p.navedeno)
        assertFalse(p.navesti(el("pad2").cx + 1, el("pad2").cy))
        assertTrue(p.navesti(null, null)); assertNull(p.navedeno)
        assertNull(p.pod(5f, 5f))                                                   // пустое место — ничего
        assertEquals("filtr", p.pod(el("filtr").x - 10f, el("filtr").cy)?.id)       // ручку — с запасом вокруг
    }

    // ---- 2.8.22 студия ----
    private fun kletka(r: Int, k: Int) = (DjPult.kletkaX(k) + DjPult.KL_W / 2) to (DjPult.SET_Y0 + r * DjPult.STR_SHAG + DjPult.KL_H / 2)

    @Test fun studiyaSetkaKasanieIKistochka() {
        tron(1, DjPult.VNIZ, "tab_studiya"); tron(1, DjPult.VVERH, "tab_studiya")
        assertEquals(DjPult.STUDIYA, p.stranica)
        log.clear()
        val (x, y) = kletka(2, 5)
        assertTrue(p.kasanie(3, DjPult.VNIZ, x, y, 0))
        assertEquals(1, p.st.setka[2][5].toInt())
        assertTrue(log.contains("studiya kletka 2 5 1") && log.contains("studiya proba 2 0 0"))
        for (k in 6..8) { val (xx, yy) = kletka(2, k); p.kasanie(3, DjPult.DVIG, xx, yy + 20f, 0) }   // ведёт по строке
        val (x9, y9) = kletka(3, 9); p.kasanie(3, DjPult.DVIG, x9, y9, 0)                        // ушёл на другую строку — мимо
        p.kasanie(3, DjPult.VVERH, x9, y9, 0)
        assertEquals(listOf(1, 1, 1, 1), (5..8).map { p.st.setka[2][it].toInt() })
        assertEquals(0, p.st.setka[3][9].toInt())
        p.kasanie(4, DjPult.VNIZ, x, y, 0); p.kasanie(4, DjPult.VVERH, x, y, 0)                // ещё раз — стёрта
        assertEquals(0, p.st.setka[2][5].toInt())
        assertTrue(log.contains("studiya kletka 2 5 0"))
        // на другой странице сетки нет
        p.stranica = DjPult.MIKS
        log.clear(); p.kasanie(5, DjPult.VNIZ, x, y, 0)
        assertTrue(log.none { it.startsWith("studiya kletka") })
    }

    @Test fun studiyaKnopkiIUzory() {
        p.stranica = DjPult.STUDIYA
        tron(1, DjPult.VNIZ, "uz2"); tron(1, DjPult.VVERH, "uz2")
        assertEquals(2, p.st.uzor)
        assertTrue(log.contains("studiya uzor 2 0 0"))
        tron(1, DjPult.VNIZ, "st_pusk"); tron(1, DjPult.VVERH, "st_pusk")
        assertTrue(log.contains("studiya pusk 0 0 0"))
        tron(1, DjPult.VNIZ, "tsep")
        assertTrue(log.contains("studiya tsep 0 0 1"))
        tron(1, DjPult.VNIZ, "mt6")
        assertTrue(log.contains("studiya vykl 6 0 1") && p.st.vykl[6])
        p.st.stupenN = 7
        tron(1, DjPult.VNIZ, "stupen"); tron(1, DjPult.VVERH, "stupen")
        assertTrue(log.contains("studiya stupen 1 0 0"))
        tron(1, DjPult.VNIZ, "kopiya"); tron(1, DjPult.VVERH, "kopiya")
        assertTrue(log.contains("studiya kopiya 3 0 0"))
    }

    @Test fun studiyaTempDerzhishBezhit() {
        p.stranica = DjPult.STUDIYA
        p.st.bpm = 90
        tron(1, DjPult.VNIZ, "bpm_p", t = 1000)
        assertEquals(91, p.st.bpm)
        assertFalse(p.kadr(1200))                                          // меньше 0,4 с — ждёт
        assertTrue(p.kadr(1450)); assertTrue(p.kadr(1600)); assertFalse(p.kadr(1650))
        assertEquals(93, p.st.bpm)
        tron(1, DjPult.VVERH, "bpm_p", t = 1700)
        assertFalse(p.kadr(2500))
        assertEquals(listOf("studiya bpm 1 0 0"), log.filter { it.startsWith("studiya") }.distinct())
        assertTrue(log.none { it.startsWith("derzhat") })
    }

    @Test fun studiyaZvukStrokiIzSpiska() {
        p.stranica = DjPult.STUDIYA
        tron(1, DjPult.VNIZ, "zv4"); tron(1, DjPult.VVERH, "zv4")
        assertEquals(DjPult.SPISOK_STUDIYA + 4, p.spisokDlya)
        assertTrue(log.contains("zvuki 4"))
        val y = p.y(DjPult.SP_VERH + DjPult.STROKA * 1.5f)
        p.kasanie(2, DjPult.VNIZ, p.x(400f), y, 0); p.kasanie(2, DjPult.VVERH, p.x(400f), y, 0)
        assertTrue(log.contains("zagruzit 14 Трек 2"))
        assertEquals(-1, p.spisokDlya)
    }

    @Test fun otpechatokMenyaetsyaTolkoOtVidimogo() {
        p.stranica = DjPult.MIKS
        val a = p.otpechatok()
        assertEquals(a, p.otpechatok())
        p.st.shag = 5                                                    // студия не видна — кадр не нужен
        assertEquals(a, p.otpechatok())
        p.znach["filtr"] = 0.3f
        assertTrue(a != p.otpechatok())
        p.stranica = DjPult.STUDIYA
        val b = p.otpechatok(); p.st.shag = 6
        assertTrue(b != p.otpechatok())
        assertFalse(p.zhivoe())
        p.st.igraet = true
        assertTrue(p.zhivoe())
    }

    @Test fun muzykaPeremotkaISkorost() {                                 // 2.8.24
        p.stranica = DjPult.MIKS
        val e = el("muz_poz")
        p.kasanie(1, DjPult.VNIZ, e.x + e.w / 2, e.cy, 0); p.kasanie(1, DjPult.VVERH, e.x + e.w / 2, e.cy, 0)
        assertTrue("длина не известна — не перематывает", log.none { it.startsWith("komanda poz") })
        p.muzDlit = 200f; p.muzPoz = 10f
        p.kasanie(1, DjPult.VNIZ, e.x + e.w * 0.25f, e.cy, 0)
        p.kasanie(1, DjPult.DVIG, e.x + e.w * 0.5f, e.cy, 0)
        assertEquals(0.5f, p.muzPozTyanu!!, 1e-3f)
        assertTrue(log.none { it.startsWith("komanda poz") })                // пока тянет — не шлёт
        p.kasanie(1, DjPult.VVERH, e.x + e.w * 0.5f, e.cy, 0)
        assertTrue(log.contains("komanda poz 100")); assertNull(p.muzPozTyanu)
        val sk = el("skor")                                                   // 2.8.26: скорость — ползунком, шлёт, когда отпустил
        p.kasanie(2, DjPult.VNIZ, sk.cx, sk.cy, 0)
        p.kasanie(2, DjPult.DVIG, sk.cx + sk.w * 0.45f * 0.322f, sk.cy, 0)   // +0,322 → 2^0,322 ≈ 1,25×
        assertTrue(log.none { it.startsWith("komanda skorost") })
        assertEquals(1.25f, p.muzSkorost, 0.02f)
        p.kasanie(2, DjPult.VVERH, sk.cx + sk.w * 0.45f * 0.322f, sk.cy, 0)
        assertTrue(log.toString(), log.any { it.startsWith("komanda skorost 1.2") })
    }

    @Test fun spisokPapkiPleylistyIMetki() {                               // 2.8.24
        p.spisokPleylisty = listOf("vice", "tekhno")
        p.treki = listOf(DjPult.Trek(1, "A", DjPult.PAPKA_TREKOV, 1000, pl = listOf("vice"), metki = listOf(1)),
            DjPult.Trek(2, "B", DjPult.PAPKA_TREKOV, 1000, pl = listOf("vice", "tekhno"), metki = listOf(1, 2)),
            DjPult.Trek(3, "Mix", "Записи пульта", 1000))
        p.spisokDlya = 0
        assertEquals(listOf("vice", "tekhno", "Записи пульта"), p.papki())
        assertEquals(2, p.nomerPapki("tekhno"))
        p.spisokPapka = "tekhno"; assertEquals(listOf("B"), p.vidnyeTreki().map { it.nazvanie })
        p.spisokPapka = "Записи пульта"; assertEquals(listOf("Mix"), p.vidnyeTreki().map { it.nazvanie })
        p.spisokPapka = ""; assertEquals(3, p.vidnyeTreki().size)
        p.spisokDlya = DjPult.SPISOK_STUDIYA                                // звуки студии — без плейлистов
        assertEquals(0, p.nomerPapki("vice"))
    }

    @Test fun shtorkaMikseraDeki() {                                        // 2.8.27: шторка вбок — A слева, B справа
        val dop = ArrayList<String>()
        val p = DjPult(object : DjPult.Deystviya by d {
            override fun dekaDop(n: Int, q: Map<String, String>, tiho: Boolean) { dop += "$n " + q.entries.joinToString(" ") { "${it.key}=${it.value}" } }
        }).apply { raskladka(1600f, 900f); stranica = DjPult.DEKI }
        fun tr(id: String, chto: Int = -1, x: Float = p.el(id).r.cx, y: Float = p.el(id).r.cy) =
            if (chto >= 0) p.kasanie(1, chto, x, y, 0) else { p.kasanie(1, DjPult.VNIZ, x, y, 0); p.kasanie(1, DjPult.VVERH, x, y, 0) }
        val ruchkaA = p.elementy.first { it.id == "nizkie_a" && it.shN == 0 }
        assertNull(p.pod(ruchkaA.r.cx, ruchkaA.r.cy)?.takeIf { it.shN >= 0 })       // закрыта — шторки нет
        assertTrue(p.el("mikser_a").r.x < p.el("svesti_a").r.x)                       // у A кнопка слева, у B — справа
        assertTrue(p.el("mikser_b").r.x > p.el("perehod_b").r.x)
        tr("mikser_a")
        assertTrue(p.shtorka[0]); assertFalse(p.shtorka[1])
        assertTrue(p.zhivoe())                                                       // едет — окну частые кадры
        val pusk = p.el("pusk_a").r
        assertNull(p.pod(pusk.cx, pusk.cy)?.takeIf { it.id == "pusk_a" })            // едет — карточку под ней не тронуть
        var t = 1000L
        p.kadr(t)
        assertEquals(0.15f, p.shtorkaDolya[0], 0.01f)                                // первый кадр — 33 мс из 220
        repeat(8) { t += 33; p.kadr(t) }
        assertEquals(1f, p.shtorkaDolya[0], 0f)
        assertFalse(p.kadr(t + 33))                                                  // доехала — кадров не просит
        assertFalse(p.zhivoe())
        assertEquals("nizkie_a", p.pod(ruchkaA.r.cx, ruchkaA.r.cy)?.id)
        assertTrue(p.pod(ruchkaA.r.cx, ruchkaA.r.cy)?.shN == 0)
        assertFalse(p.vidno(p.el("pusk_a")))                                         // карточка A под шторкой
        assertTrue(p.vidno(p.el("pusk_b")) && p.pod(p.el("pusk_b").r.cx, p.el("pusk_b").r.cy)?.id == "pusk_b")   // B — как была
        assertTrue(p.el("kanal_a").shN < 0)                                           // el() — центральный фейдер
        // ручки шторки — те же, что на FX: гейн и полосы — в деку A
        p.kasanie(1, DjPult.VNIZ, ruchkaA.r.cx, ruchkaA.r.cy, 0)
        p.kasanie(1, DjPult.DVIG, ruchkaA.r.cx, ruchkaA.r.cy - ruchkaA.r.h * 0.8f, 10)
        p.kasanie(1, DjPult.VVERH, ruchkaA.r.cx, ruchkaA.r.cy - ruchkaA.r.h * 0.8f, 20)
        assertTrue(dop.last(), dop.last().startsWith("0 nizkie=1.00") || dop.last().startsWith("0 nizkie=0.99"))
        assertEquals(1f, p.znach["nizkie_a"]!!, 0.01f)
        val gain = p.elementy.first { it.id == "gain_a" && it.shN == 0 }
        p.kasanie(1, DjPult.VNIZ, gain.r.cx, gain.r.cy, 100)
        p.kasanie(1, DjPult.DVIG, gain.r.cx, gain.r.cy + gain.r.h * 0.4f, 110)
        p.kasanie(1, DjPult.VVERH, gain.r.cx, gain.r.cy + gain.r.h * 0.4f, 120)
        assertTrue(dop.last(), dop.last().startsWith("0 gain=-12.0"))
        val ubrat = p.elementy.first { it.id == "ubrat2_a" }
        tr("ubrat2_a", x = ubrat.r.cx, y = ubrat.r.cy)
        assertEquals("0 ubrat=v da=1", dop.last())
        val flanger = p.elementy.first { it.id == "fx2_a" && it.shN == 0 }
        tr("fx2_a", x = flanger.r.cx, y = flanger.r.cy)
        assertEquals("0 fx=flanger", dop.last())
        val vkl = p.elementy.first { it.id == "fx_vkl_a" && it.shN == 0 }
        tr("fx_vkl_a", x = vkl.r.cx, y = vkl.r.cy)
        assertEquals("0 fx_vkl=1", dop.last())
        val fader = p.elementy.first { it.id == "kanal_a" && it.shN == 0 }
        p.kasanie(1, DjPult.VNIZ, fader.r.cx, fader.r.cy, 200)
        p.kasanie(1, DjPult.DVIG, fader.r.cx, fader.r.cy + fader.r.h * 0.43f, 210)
        p.kasanie(1, DjPult.VVERH, fader.r.cx, fader.r.cy + fader.r.h * 0.43f, 220)
        assertEquals(0.5f, p.znach["kanal_a"]!!, 0.01f)                              // громкость канала — тот же фейдер, что в центре
        // сброс общего микшера ручки деки не трогает
        p.stranica = DjPult.MIKS; tr("sbros"); p.stranica = DjPult.DEKI
        assertEquals(1f, p.znach["nizkie_a"]!!, 0.01f)
        // B — справа, обе сразу; ✕ — закрыть
        tr("mikser_b"); t += 33; p.kadr(t); repeat(8) { t += 33; p.kadr(t) }
        assertTrue(p.shtorkaDolya[0] == 1f && p.shtorkaDolya[1] == 1f)
        assertTrue(p.elementy.first { it.id == "kanal_b" && it.shN == 1 }.r.x < p.elementy.first { it.id == "gain_b" && it.shN == 1 }.r.x)   // фейдер — к центру
        val o0 = p.otpechatok()
        val zakr = p.elementy.first { it.id == "zakr_a" }
        tr("zakr_a", x = zakr.r.cx, y = zakr.r.cy)
        assertFalse(p.shtorka[0])
        t += 33; p.kadr(t)
        assertTrue(p.shtorkaDolya[0] in 0.01f..0.99f)
        assertTrue(o0 != p.otpechatok())
        repeat(8) { t += 33; p.kadr(t) }
        assertEquals(0f, p.shtorkaDolya[0], 0f)
        assertEquals("pusk_a", p.pod(pusk.cx, pusk.cy)?.id)                           // карточка снова под рукой
        // стик под лучом на ручке шторки B
        val verhB = p.elementy.first { it.id == "vysokie_b" && it.shN == 1 }
        assertTrue(p.stik(verhB.r.cx, verhB.r.cy, 0f, 1f, t))
        assertTrue(dop.last(), dop.last().startsWith("1 vysokie=0.06"))
    }

    /** 2.8.28: ▶ дек вверху на FX перерисовывается от игры деки (раньше «отпечаток» FX игру не видел — кнопка не менялась). */
    @Test fun fxVidnoIgruDekiIObshchij() {
        p.stranica = DjPult.FX
        val a = p.otpechatok()
        p.deki[0].igraet = true
        val b = p.otpechatok()
        assertTrue(a != b)
        p.obshchij = "фильтр: срез высоких 92 %"
        assertTrue(b != p.otpechatok())                             // подсказка про общий звук — тоже перерисовка
        p.deki[0].igraet = false; p.obshchij = ""
        p.stranica = DjPult.MIKS
    }

    /** 2.8.28: ▶/⏸ музыки идёт через muzykaPusk (окно помнит нажатое); без окна — как раньше: vkl / stop. */
    @Test fun puskMuzykiCherezNamerenie() {
        val bylo = ArrayList<Boolean>()
        val q = DjPult(object : DjPult.Deystviya by d { override fun muzykaPusk(igraet: Boolean) { bylo += igraet } }).apply { raskladka(1600f, 900f) }
        q.igraet = false
        q.kasanie(1, DjPult.VNIZ, q.el("pusk").r.cx, q.el("pusk").r.cy, 0); q.kasanie(1, DjPult.VVERH, q.el("pusk").r.cx, q.el("pusk").r.cy, 50)
        assertEquals(listOf(false), bylo)
    }

    /** 2.8.28: «РЕЖИМ» и схемы — кнопки ряда на МИКШЕРЕ и FX: номер загружает, после «СОХРАНИТЬ В…» — сохраняет. */
    @Test fun rezhimIShemyKnopki() {
        val sh = ArrayList<String>()
        val q = DjPult(object : DjPult.Deystviya by d { override fun shema(k: String, n: Int) { sh += "$k $n" } }).apply { raskladka(1600f, 900f) }
        fun tap(id: String) { val r = q.el(id).r; q.kasanie(1, DjPult.VNIZ, r.cx, r.cy, 0); q.kasanie(1, DjPult.VVERH, r.cx, r.cy, 50) }
        for (str in listOf(DjPult.MIKS, DjPult.FX)) { q.stranica = str; assertTrue(q.vidno(q.el("sh3")) && q.vidno(q.el("rezhim"))) }
        q.stranica = DjPult.DEKI
        assertFalse(q.vidno(q.el("sh3")))                                   // на ДЕКАХ — спектр, ряда нет
        q.stranica = DjPult.FX
        tap("rezhim"); tap("sh2"); tap("sh_sohr")
        assertTrue(q.sohranyayu)
        tap("sh5")
        assertFalse(q.sohranyayu)
        tap("sh_vernut")
        assertEquals(listOf("obhod 0", "zagruzit 2", "sohranit 5", "vernut 0"), sh)
        tap("sh_sohr"); tap("sh_sohr")                                      // передумал
        assertFalse(q.sohranyayu)
        val a = q.otpechatok(); q.obhod = true
        assertTrue(a != q.otpechatok())
    }

    /** 2.8.32: вкладка ДИРИЖЁР — лист играет с кванта, переход с выбранным видом и длиной, сцены, фильтр студии. */
    @Test fun dirizherVkladka() {
        tron(1, DjPult.VNIZ, "tab_dir"); tron(1, DjPult.VVERH, "tab_dir")
        assertEquals(DjPult.DIRIZHER, p.stranica)
        fun tap(id: String) { tron(2, DjPult.VNIZ, id); tron(2, DjPult.VVERH, id) }
        log.clear()
        tap("dz_l12")                                                          // пустой лист — подсказка, без команды
        assertTrue(log.none { it.startsWith("dirizher") })
        assertTrue(p.soobshchenieSeychas().contains("пуст"))
        p.dz.imena[1][2] = "дроп"; p.dz.taktov[1][2] = 8
        tap("dz_l12"); assertEquals("dirizher igraj=S2&kvant=takt&list=3", log.last { it.startsWith("dirizher") })
        tap("dz_kvant"); tap("dz_vid"); tap("dz_taktov")                       // фраза 4, фильтр, за 8 тактов
        tap("dz_p0"); assertEquals("dirizher kvant=fraza&perehod=S1&taktov=8&vid=filtr", log.last { it.startsWith("dirizher") })
        tap("dz_sc3"); assertTrue(p.soobshchenieSeychas().contains("Сцены 3 нет"))
        p.dz.sceny[3] = true; tap("dz_sc3"); assertEquals("dirizher kvant=fraza&scena=3", log.last { it.startsWith("dirizher") })
        tap("dz_s0"); assertEquals("dirizher kvant=fraza&scena=3", log.last { it.startsWith("dirizher") })  // S1 молчит — стоп не шлём
        p.dz.igraet[0] = 1; tap("dz_s0"); assertEquals("dirizher kvant=fraza&stop=S1", log.last { it.startsWith("dirizher") })
        tap("dz_stop"); assertEquals("dirizher kvant=fraza&stop=vse", log.last { it.startsWith("dirizher") })
        tap("dz_otmena"); assertEquals("dirizher otmena=1", log.last { it.startsWith("dirizher") })
        val f = el("dz_f2")
        p.kasanie(3, DjPult.VNIZ, f.cx, f.cy, 5000); p.kasanie(3, DjPult.DVIG, f.x + f.w * 0.1f, f.cy, 5010); p.kasanie(3, DjPult.VVERH, f.x + f.w * 0.1f, f.cy, 5020)
        assertTrue(log.any { it.startsWith("dirizher filtr=S3&v=-") })
    }

    /** 2.8.35: вкладка НАПЕВ — выбор что/чем/сколько/куда, инструменты двумя страницами, «ОТКРЫТЬ ПАНЕЛЬ ТРЕКА»; ничего не
     *  перекрывает (все кнопки вкладки — внутри окна и не налезают друг на друга и на верхний ряд). */
    @Test fun napevVkladka() {
        tron(1, DjPult.VNIZ, "tab_napev"); tron(1, DjPult.VVERH, "tab_napev")
        assertEquals(DjPult.NAPEV, p.stranica)
        fun tap(id: String) { tron(2, DjPult.VNIZ, id); tron(2, DjPult.VVERH, id) }
        val n = p.napev
        tap("np_r1"); assertEquals(1, n.rezhim)
        tap("np_r0"); tap("np_i2"); assertEquals(41, n.instr)                    // скрипка
        tap("np_iesche"); tap("np_i0"); assertEquals(49, n.instr)                // вторая страница: струнные
        tap("np_t8"); assertEquals(8, n.taktov)
        tap("np_kuda"); assertFalse(n.naGolovku); tap("np_muz"); assertFalse(n.muzykaTishe)
        log.clear(); tap("np_panel"); assertTrue(log.contains("trekOkno"))
        val vid = p.elementy.filter { p.vidno(it) }
        for (a in vid) {
            assertTrue(a.id, a.r.x >= 0f && a.r.y >= 0f)
            for (b in vid) if (a !== b && a.id.startsWith("np_")) assertFalse("${a.id} налезает на ${b.id}",
                a.r.x < b.r.x + b.r.w - 1 && b.r.x < a.r.x + a.r.w - 1 && a.r.y < b.r.y + b.r.h - 1 && b.r.y < a.r.y + a.r.h - 1)
        }
        val t = el("tab_napev"); val d = el("tab_dir")
        assertTrue(t.x + t.w <= el("tab_miks").x)                               // вкладка — до МИКШЕРа, после «DJ»
        assertTrue(d.x > t.x)
    }

    /** 2.8.33: окна «Микшер A|B» — шторка деки во всё окно (любой размер), без крестика; кнопки — те же действия. */
    @Test fun oknoMikshera() {
        for (n in 0..1) for ((w, h) in listOf(1040f to 1040f, 800f to 600f, 600f to 900f)) {
            val m = DjPult(d, n).apply { raskladka(w, h) }
            val e = m.elementy.filter { m.vidno(it) }
            assertTrue(e.size >= 15)
            assertTrue(e.all { it.shN == n }); assertTrue(e.none { it.id.startsWith("zakr_") })
            for (i in e.indices) {
                val a = e[i].r
                assertTrue("${e[i].id} в окне ${w}×$h", a.x >= -0.5f && a.y >= -0.5f && a.x + a.w <= w + 0.5f && a.y + a.h <= h + 0.5f)
                for (j in i + 1 until e.size) {
                    val b = e[j].r
                    assertFalse("${e[i].id} и ${e[j].id}", a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h)
                }
            }
        }
        val m = DjPult(d, 1).apply { raskladka(800f, 800f) }
        log.clear()
        val k = m.el("storona_b").r
        m.kasanie(1, DjPult.VNIZ, k.cx, k.cy, 0); m.kasanie(1, DjPult.VVERH, k.cx, k.cy, 10)
        assertTrue(log.toString(), log.contains("deka 1 storona 0.00"))
        val z = m.el("zakr_b").r
        assertTrue(m.pod(z.cx, z.cy)?.id != "zakr_b")                               // крестика в окне нет — не нажать
    }

    @Test fun knopkaMiksheraOtkryvaetOkno() {
        var prosili = -1
        val dOkno = object : DjPult.Deystviya by d { override fun mikserOkno(n: Int): Boolean { prosili = n; return true } }
        val p2 = DjPult(dOkno).apply { raskladka(1600f, 900f); stranica = DjPult.DEKI }
        val b = p2.el("mikser_b").r
        p2.kasanie(1, DjPult.VNIZ, b.cx, b.cy, 0); p2.kasanie(1, DjPult.VVERH, b.cx, b.cy, 10)
        assertEquals(1, prosili); assertFalse(p2.shtorka[1])                       // окно открыто — шторка не нужна
        p.stranica = DjPult.DEKI                                                    // окно не вышло (по умолчанию) — шторка
        tron(1, DjPult.VNIZ, "mikser_a"); tron(1, DjPult.VVERH, "mikser_a")
        assertTrue(p.shtorka[0])
    }
}
