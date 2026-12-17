package com.questclaude.bridge

import android.content.Context as AContext
import android.graphics.Bitmap as ABitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Typeface as ATypeface
import java.io.File

/** Стенд макета: DJ-пульт (2.8.21) НАСТОЯЩИМ кодом (DjPult + DjRisunok) — окно 1600×900 и 1280×720, с нажатиями. */
fun kadryDj(out: File) {
    val ctx = AContext()
    val zag = VizorKist.shrift(ctx, Vizor.SHRIFT_ZAGOLOVKOV, 700, ATypeface.DEFAULT_BOLD)
    val tekst = VizorKist.shrift(ctx, Vizor.SHRIFT_TEKSTA, 600, ATypeface.DEFAULT)
    val ris = DjRisunok(zag, tekst)
    val nichego = object : DjPult.Deystviya {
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
    }
    for ((imya, w, h) in listOf(Triple("dj-pult", 1600, 900), Triple("dj-pult-1280", 1280, 720), Triple("dj-deki", 1600, 900),
            Triple("dj-deki-spisok", 1600, 900), Triple("dj-fx", 1600, 900), Triple("dj-studiya", 1600, 900), Triple("dj-studiya-1280", 1280, 720),
            Triple("dj-studiya-zvuki", 1600, 900), Triple("dj-deki-shtorka", 1600, 900), Triple("dj-deki-shtorki", 1600, 900),
            Triple("dj-deki-shtorki-1280", 1280, 720), Triple("dj-deki-obshchij", 1600, 900), Triple("dj-miks-polosy-a", 1600, 900),
            Triple("dj-fx-rezhim", 1600, 900), Triple("dj-miks-sohranyayu", 1280, 720), Triple("dj-deki-shtorki-cd", 1600, 900), Triple("dj-deki-zapis", 1600, 900), Triple("dj-deki-zapis-1280", 1280, 720),
            Triple("dj-dirizher", 1600, 900), Triple("dj-dirizher-1280", 1280, 720), Triple("dj-mikser-a", 1040, 1040),
            Triple("dj-mikser-b", 800, 600), Triple("dj-napev", 1600, 900), Triple("dj-napev-zapis", 1600, 900), Triple("dj-napev-itog", 1600, 900),
            Triple("dj-napev-itog-1280", 1280, 720))) {
        val p = DjPult(nichego, when (imya) { "dj-mikser-a" -> 0; "dj-mikser-b" -> 1; else -> -1 })   // 2.8.33: окна микшеров
        p.raskladka(w.toFloat(), h.toFloat())
        p.igraet = true; p.plejerZhiv = true
        p.trek = "Vice City Nights"; p.avtor = "Kevin MacLeod (CC BY 4.0)"; p.pleylist = "vice"
        p.pleylisty = listOf("vice", "pixel", "pixel-b", "novye")
        floatArrayOf(0.35f, 0.62f, 0.8f, 0.7f, 0.55f, 0.48f, 0.4f, 0.3f, 0.22f, 0.12f).copyInto(p.spektr)
        p.znach["filtr"] = -0.45f; p.znach["eho"] = 0.3f; p.znach["nizkie"] = 0.25f; p.znach["vysokie"] = -0.4f
        p.znach["kill1"] = 1f; p.znach["shlem"] = 1f; p.znach["efir"] = 0.72f
        if (imya == "dj-pult") { p.svoiPady[1] = true; p.padPishet = 3; p.eqCel = 0 }
        // 2.8.28: общий звук пульта меняет и деки — подсказка внизу ДЕК/FX и точка на «МИКШЕР» (его состояние 08.12)
        if (imya == "dj-deki-obshchij" || imya == "dj-miks-polosy-a")
            p.obshchij = "фильтр: срез высоких 92 % · низкие −4 дБ · середина −18 дБ · верх −21 дБ · эхо 39 %"
        if (imya == "dj-miks-polosy-a") p.eqCel = 0
        // 2.8.28 «РЕЖИМ» и схемы: занятые 1, 2, 4; загружена 2, ручки сдвинуты
        for (i in listOf(0, 1, 3)) p.shemyZanyaty[i] = true
        p.shemaAkt = 2; p.shemaIzmeneno = imya != "dj-pult"
        if (imya == "dj-fx-rezhim") p.obhod = true
        if (imya == "dj-miks-sohranyayu") p.sohranyayu = true
        if (imya == "dj-deki-shtorki-cd") { p.para = 1; p.deki[1].storona = 0 }                // 2.8.29: пара C·D, D мимо кроссфейдера
        if (imya == "dj-pult") { p.zapisIdet = true; p.zapisSek = 754; p.zapisUroven = 0.62f; p.znach["golos"] = 1f }
        p.muzDlit = 245f; p.muzPoz = 103f; p.muzSkorost = 1.25f; p.znach["skor"] = p.skorV(1.25f); p.znach["muz_krug"] = 1f                  // 2.8.24: полоска трека и скорость
        if (imya == "dj-pult") {
            p.kasanie(1, DjPult.VNIZ, p.el("pad0").r.cx, p.el("pad0").r.cy, 1000)       // пэд под пальцем
            p.navesti(p.el("sled").r.cx, p.el("sled").r.cy)                             // наведение — кайма
        }
        if (imya.startsWith("dj-deki")) {
            p.stranica = DjPult.DEKI
            val volna = { sid: Int -> FloatArray(DekaZvuk.OBZOR) { i -> (0.35f + 0.4f * kotlin.math.abs(kotlin.math.sin(i * 0.11f + sid)) * (0.6f + 0.4f * kotlin.math.sin(i * 0.013f))).coerceIn(0f, 1f) } }
            p.deki[0].apply { nazvanie = "Vice City Nights"; igraet = true; dolya = 0.42f; cue = 0.18f; pozMs = 103_000; dlitMs = 245_000; gotovo = 1f; bpm = 128f; volna(0).copyInto(obzor) }
            p.deki[1].apply { nazvanie = "Neon Highway (Kevin MacLeod)"; igraet = false; dolya = 0.05f; cue = 0.05f; pozMs = 12_000; dlitMs = 231_000; gotovo = 0.64f; bpm = 125f; volna(2).copyInto(obzor) }
            if (imya.startsWith("dj-deki-zapis")) { p.zapisZhdyot = "B · plus-miks-2026-12-09-0215"; p.avtoNaDeku = imya.endsWith("1280") }   // 2.8.29
            if (imya == "dj-deki") p.soobshchit("B под A: 128,0 BPM (темп +2,4 %), доли вместе")
            if (imya == "dj-deki") p.znach["klyuch_a"] = 1f
            if (imya == "dj-deki") { p.znach["igra"] = 0.8f; p.znach["igra_avto"] = 1f; p.igraMuz = 0.72f }
            p.znach["kross"] = -0.35f; p.znach["temp_a"] = 0.25f; p.znach["kanal_a"] = 0.9f; p.znach["kanal_b"] = 0.7f; p.znach["uho_b"] = 1f
            if (imya.startsWith("dj-deki-shtork")) {                          // 2.8.27: шторки микшера дек
                p.shtorka[0] = true; p.shtorkaDolya[0] = 1f
                p.shtorka[1] = true; p.shtorkaDolya[1] = if (imya == "dj-deki-shtorka") 0.45f else 1f
                p.znach["gain_a"] = p.gainV(3f); p.znach["nizkie_a"] = -0.6f; p.znach["vysokie_a"] = 0.3f; p.znach["filtr_a"] = 0.35f
                p.znach["ubrat0_a"] = 1f; p.deki[0].fxTip = DekaFx.EHO; p.znach["fx_sila_a"] = 0.65f; p.znach["fx_vkl_a"] = 1f
                p.znach["srednie_b"] = 0.4f; p.deki[1].fxTip = DekaFx.REVERB; p.znach["fx_sila_b"] = 0.4f
                p.navesti(p.elementy.first { it.id == "srednie_a" && it.shN == 0 }.r.cx, p.elementy.first { it.id == "srednie_a" && it.shN == 0 }.r.cy)
            }
            if (imya == "dj-deki-spisok") {
                p.spisokPleylisty = listOf("vice", "pixel", "tekhno", "novye")    // 2.8.24: плейлисты — папки и метки
                val pl = listOf(listOf("vice", "tekhno"), listOf("vice"), listOf("pixel"), listOf("tekhno", "novye"), listOf("pixel", "vice"),
                    listOf("novye"), emptyList())
                p.treki = listOf("Vice City Nights", "Neon Highway", "Pixel Rush", "Midnight Drive", "Arcade Hearts", "Retro Sunset",
                    "plus-miks-20261202-213005").mapIndexed { i, t ->
                    val dl = 180_000L + i * 13_000
                    DjPult.Trek(i.toLong(), t, if (i < 6) DjPult.PAPKA_TREKOV else "Записи пульта", dl,
                        pometka = MuzKatalog.mmss(dl / 1000.0) + if (i < 6) " · Kevin MacLeod (CC BY 4.0)" else "",
                        pl = pl[i], metki = pl[i].map { p.spisokPleylisty.indexOf(it) + 1 }.sorted())
                }
                p.spisokDlya = 1
            }
        }
        if (imya.startsWith("dj-fx")) {                                       // 2.8.26: вкладка FX
            p.stranica = DjPult.FX
            p.deki[0].apply { nazvanie = "Vice City Nights"; igraet = true; bpm = 128f; petlyaDoli = 4.0; metki[0] = true; metki[2] = true; fxTip = DekaFx.EHO; fxDolya = 0.5 }
            p.deki[1].apply { nazvanie = "Neon Highway"; bpm = 125f; petlyaDoli = 0.25; fxTip = DekaFx.FLANGER; fxDolya = 1.0; diapazon = 16 }
            p.znach["gain_a"] = 0.25f; p.znach["nizkie_a"] = -0.4f; p.znach["filtr_a"] = -0.3f; p.znach["petlya_a"] = 1f; p.znach["povtor_b"] = 1f
            p.znach["fx_vkl_a"] = 1f; p.znach["fx_sila_a"] = 0.65f; p.znach["fx_sila_b"] = 0.3f; p.znach["vysokie_b"] = 0.5f
            p.deki[1].vhod = true
            if (imya == "dj-fx") p.soobshchit("A: петля 4, эффект ЭХО")
        }
        if (imya.startsWith("dj-napev")) {                                       // 2.8.35: напев — выбор, запись, итог
            p.stranica = DjPult.NAPEV
            val n = p.napev
            n.rezhim = 0; n.instr = 43; n.taktov = 4
            if (imya.startsWith("dj-napev-zapis")) { n.sost = Napev.Sost.ZAPIS; n.dolej = 16; n.schet = 6; n.tekst = "Пиши! 4 т."; n.imya = "Ночной тест"; n.bpm = 120.0 }
            if (imya.startsWith("dj-napev-itog")) { n.sost = Napev.Sost.ITOG; n.tekst = "Мелодия → 8 нот, «Cello», такты 3–6, A minor"; n.imya = "Ночной тест"; n.bpm = 120.0 }
        }
        if (imya.startsWith("dj-dirizher")) {                                   // 2.8.32: дирижёр — трек 01 частями, переход ждёт
            p.stranica = DjPult.DIRIZHER
            val z = p.dz
            z.bpm = 130.0; z.takt = 23; z.plan = "plus-trek-01"; z.ozhidaet = "такт 25 — переход на S2 (filtr, 4 т.)"
            val im = arrayOf(arrayOf("вступление", "куплет", "дроп", "спад"), arrayOf("дроп 2 · 808 с глайдом", "бридж", "", ""), arrayOf("пэд", "хор", "райзер", ""))
            for (s in 0..2) for (l in 0..3) { z.imena[s][l] = im[s][l]; z.taktov[s][l] = if (im[s][l].isEmpty()) 0 else listOf(8, 16, 4, 2)[l] }
            z.igraet[0] = 2; z.igraet[2] = 0
            for (n in listOf(1, 2, 3, 5)) z.sceny[n] = true
            z.kvant = 4; z.vid = 1; z.taktovP = 4
            p.znach["dz_f0"] = -0.35f
        }
        if (imya.startsWith("dj-studiya")) {                                    // 2.8.22: студия — демо-бит, играет узор B
            p.stranica = DjPult.STUDIYA
            val pr = StudiyaProekt()
            pr.izJson("""{"bpm":92,"sving":58,"uzor":"B","tsep":true,"uzory":{"A":{"kletki":["x......."]},"B":{"stupen":6,"kletki":[
              "x.....x...x.....","....x.......x...","x.x.x.x.x.x.x.xX","..............x.","............x...","......x.....x...",
              "x.....x...x.....","x.......x......."]},"C":{"kletki":["x"]}}}""")
            pr.stroki[3].vykl = true
            val st = p.st
            st.igraet = true; st.shag = 6; st.uzorIgraet = 1; st.uzor = 1; st.bpm = 92; st.tsep = true; st.stupenN = 6
            st.stupen = pr.rimskaya(6); st.lad = pr.ladImya(); st.uroven = 0.71f
            for (r in 0 until 8) {
                for (k in 0 until 16) st.setka[r][k] = pr.kletka(1, r, k).toByte()
                val z = Presety.najti(pr.stroki[r].zvuk)!!
                st.imena[r] = z.imya; st.vidy[r] = z.vid; st.vykl[r] = pr.stroki[r].vykl
                p.znach["mt$r"] = if (pr.stroki[r].vykl) 1f else 0f
            }
            for (u in 0 until 4) st.pustye[u] = pr.uzory[u].pust()
            p.znach["tsep"] = 1f; p.znach["sving"] = 1f; p.znach["st_grom"] = 0.6f
            if (imya == "dj-studiya") { p.navesti(p.el("sobrat").r.cx, p.el("sobrat").r.cy); st.soobshchenie = "Собрано: plus-studiya-20261202-213005.m4a (64 с) — уже в списке треков дек." }
            if (imya == "dj-studiya-zvuki") {
                val zv = StudiyaZvuki().spisok().sortedBy { if (it.vid == "bas") 0 else 1 }
                p.treki = zv.mapIndexed { i, z -> DjPult.Trek(i.toLong(), z.imya, z.pak, 0, "${Presety.VIDY_IMENA[z.vid]} · ${z.licenziya}") }
                p.spisokDlya = DjPult.SPISOK_STUDIYA + 6
            }
        }
        val b = ABitmap.createBitmap(w, h, ABitmap.Config.ARGB_8888)
        ris.narisovat(ACanvas(b), p, w.toFloat(), h.toFloat())
        File(out, "$imya.png").writeBytes(b.png()); println("ok: $imya")
    }
}
