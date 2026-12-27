package com.questclaude.bridge

import android.content.Context as AContext
import android.graphics.Bitmap as ABitmap
import android.graphics.Canvas as ACanvas
import android.graphics.RectF as ARectF
import android.graphics.Paint as APaint
import java.io.File

/**
 * Стенд макета (2.7.0): кадры эфира в стиле «Визор» и сцены — НАСТОЯЩИМ кодом (Nalozhenie → VizorPlashki,
 * раскладка Vizor), места слоёв — как Razvilka.mestoViz, окно камеры — Okno.mesto в золотых скобах Vizor.skobyKamery.
 * Сверка с docs/maket/vizor-1080.png и zastavka-1080.png.
 */
class VizVaryant(val imya: String, val vid: Okno.Vid, val muzyka: Boolean = true, val sotnya: Boolean = false,
                 val niz: List<Triple<String, String, String>> = emptyList(), val lico: String = "plus",
                 val sost: String = "obychno", val morgaet: Boolean = false, val t: Long = 0L,
                 val prisedT: Long = -1L, val ulybka: Boolean = false, val gostey: Int = 0,
                 val schet: Boolean = false, val pulsT: Long = -1L)

fun kadryVizor(out: File) {
    val ya = Okno.Vid("ugol", "pn", 0.25f, 90, true, 4f)                // айфон стоя, снизу вплотную (как у Александра)
    val bokom = Okno.Vid("ugol", "pn", 0.25f, 0, false, 4f)              // айфон лёжа, с отступами
    val varyanty = listOf(
        VizVaryant("vizor-efir", ya, niz = listOf(
            Triple("plus", "Саша, слева полиция — сверни во двор", "Sasha, police on the left — turn into the yard"),
            Triple("ya", "Держись, сейчас уйдём через мост!", "Hold on, we're losing them over the bridge!"))),
        // 2.7.9: Плюс внизу слева, над ним — плитки гостей (места — Raskladka.plitki; рамки и имена — в gosti-maket)
        VizVaryant("vizor-vmeste", ya, schet = true, niz = listOf(
            Triple("ved", "I had a whole chapter ready for that silver sedan. Magnificent chapter. It had a prologue.", ""),
            Triple("plus", "Поворот через двести метров направо, потом мост.", ""),
            Triple("ya", "Подожди, я сначала посмотрю, что там за шлагбаумом стоит", "Wait, let me first check what's behind that barrier"))),
        VizVaryant("vizor-dvoe", ya, niz = listOf(Triple("plus", "Слышу, меняю звук.", ""), Triple("ya", "Плюс, сделай игру потише", "Plus, turn the game down"))),
        VizVaryant("vizor-gosti-2", ya, gostey = 2),
        // 2.8.2: счётчики зрителей и фолловеров (под налётом), ник внизу, строка доната (под карточкой топа)
        VizVaryant("vizor-schet", ya, schet = true, niz = listOf(
            Triple("plus", "Rex, спасибо за донат!", "Rex, thanks for the donation!"))),
        VizVaryant("vizor-gosti-3", ya, gostey = 3),
        // 2.8.8: пульс плашки ссылок (раз в 377 с) — 7-я ступень (160 %) и финальный пик (180 %); Плюс в приседе, стоит на ней
        VizVaryant("vizor-puls-3", ya, schet = true, pulsT = 3499L),
        VizVaryant("vizor-puls-pik", ya, schet = true, pulsT = 3650L),
        VizVaryant("vizor-efir-bokom", bokom, muzyka = false, sotnya = true, niz = listOf(
            Triple("ya", "Макс, прикрой слева, я захожу на крышу, а ты держи вертолёт подальше от нас",
                "Max, cover the left, I'm going up to the roof, keep the chopper away from us"))),
        // «Плюс-зверь» (vid lico zver): живой рисунок — покой, речь (пасть открыта), моргает
        VizVaryant("zver-efir", ya, lico = "zver", niz = listOf(
            Triple("plus", "Саша, слева полиция — сверни во двор", "Sasha, police on the left — turn into the yard"))),
        VizVaryant("zver-govorit", ya, lico = "zver", sost = "govorit", t = 90L * 5),
        VizVaryant("zver-morgaet", ya, lico = "zver", morgaet = true),
        // 2.7.2: Плюс во весь рост — речь, моргает, приседания (кадры 2 и нижняя точка)
        VizVaryant("plus-govorit", ya, sost = "govorit", t = 90L * 5),
        VizVaryant("plus-ved", ya, sost = "ved", t = 90L * 5),         // 2.8.8: говорит соведущая — её знак, Плюс смотрит вверх
        VizVaryant("plus-morgaet", ya, morgaet = true),
        VizVaryant("plus-ulybka", ya, ulybka = true),
        VizVaryant("plus-prised-2", ya, prisedT = 130L),
        VizVaryant("plus-prised-niz", ya, prisedT = 400L),
    )
    for (v in varyanty) {
        val f = File(out, v.imya + ".png")
        f.writeBytes(kadrViz(v, File(out, "dir-" + v.imya)).png())
        println("ok: $f")
    }
    for ((imya, s, min, t) in listOf(
        listOf("scena-skoro", "skoro", "5", ""), listOf("scena-otoshyol", "otoshyol", "3", ""),
        listOf("scena-konec", "konec", "", ""), listOf("vizor-itogi", "", "", ""))) {
        val f = File(out, "$imya.png")
        f.writeBytes(scenaViz(s, min, t, File(out, "dir-$imya")).png())
        println("ok: $f")
    }
}

private class Sostav(val n: Nalozhenie, val rz: Razvilka, val titry: Titry, val chat: Chat, val itogi: Itogi)

private fun sostav(dir: File, vid: Okno.Vid, sotnya: Boolean): Sostav {
    dir.deleteRecursively(); dir.mkdirs()
    val rz = pustoy(Razvilka::class.java)
    pole(rz, "vid", vid); pole(rz, "kw", 1920); pole(rz, "kh", 1080); pole(rz, "kameraNs", System.nanoTime())
    pole(rz, "gosti", java.util.concurrent.ConcurrentHashMap<Int, Any>())
    pole(rz, "sloi", LinkedHashMap<String, Any>())
    val titry = Titry()
    val chat = Chat({ null }, { })
    for ((kto, t, pl) in listOf(Triple("marko_hr", "как ты это видишь в шлеме??", "tw"),
        Triple("anna.v", "Плюс лучшая!", "kick"), Triple("dimon", "гони на мост!", "tw"),
        Triple("Rex", "Plus, who wins this round?", "tw")))
        chat.upr(mapOf("kto" to kto, "tekst" to t, "pl" to pl))
    val top = Top({ null }, { }).apply { upr(mapOf("imya" to "kotlet_42", "summa" to "25", "valyuta" to "€")) }
    val igra = Igra().apply { upr(mapOf("stavok" to "5", "popal" to "3", "vyzovov" to "3", "sdelano" to "2", "vyzov" to "pistol only")) }
    val cel = Cel({ null }, { }).apply { upr(mapOf("summa" to "700", "imya" to "Quest 3 for Dad", "sobrano" to "434", "valyuta" to "€")) }
    val nalet = Nalet({ 41L * 3600 }, { })
    if (sotnya) pole(nalet, "sotnyaDoMs", System.currentTimeMillis() + 60_000L)
    val itogi = Itogi().apply { upr(mapOf("stroki" to "Two clean getaways in a row\nThe bridge jump at 1:12\nChat voted Plus MVP")) }
    val n = Nalozhenie(AContext(), nalet, pustoy(Kompas::class.java), rz, { null }, { Nalozhenie.Pokaz() }, titry, cel,
        itogi, igra, top, chat, { }, null)
    return Sostav(n, rz, titry, chat, itogi)
}

private fun kadrViz(v: VizVaryant, dir: File): ABitmap {
    val s = sostav(dir, v.vid, v.sotnya)
    val n = s.n
    for ((kto, t, p) in v.niz) s.titry.dobavit(kto, t, 10.0, p)
    val now = System.currentTimeMillis()
    val viz = zvat(n, "getViz") as VizorPlashki
    val W = 1920; val H = 1080
    // окно камеры (GL → картинка) и места правого столбца — как Razvilka.mestoViz
    val r = Okno.mesto(W, H, Okno.proporcii(1920, 1080, v.vid.povorot), v.vid)
    val kamTop = H - r[1] - r[3]
    val kameraVerhGl = r[1] + r[3] + maxOf(2, H / 360)
    val zazor = Vizor.ZAZOR.toInt()
    val chatNiz = H - kameraVerhGl - zazor                                                      // музыка — слева под Плюсом
    val schet = Schet({ null }, { }).apply {
        upr(mapOf("zr_tw" to "37", "zr_kick" to "12", "zr_yt" to "5", "pod_tw" to "37", "pod_kick" to "8",
            "nik" to "3xsks_fu_gun", "ssylka" to "streamelements.com/3xsks_fu_gun/tip"))
    }
    val svH = if (v.schet) Vizor.schetH(2) + Vizor.ZAZOR else 0f
    val chatVerh = (Vizor.CHAT_VERH + svH).toInt()
    s.rz.chatMesto = (chatNiz - chatVerh).coerceIn(0, Vizor.CH)

    // ---------- плашки: настоящий код ----------
    val vv = ABitmap.createBitmap(W, Vizor.RAMKA_H, ABitmap.Config.ARGB_8888)
    viz.ramka(vv)
    Oformlenie.licoUpr(v.lico)
    if (v.morgaet) pole(n, "morgaet", true)
    if (v.ulybka) pole(n, "ulybka", true)
    val tt = if (v.t != 0L) v.t else now
    if (v.prisedT >= 0) pole(n, "prisedS", tt - v.prisedT)
    val tp = if (v.pulsT >= 0) 7 * Vizor.NK_PULS_RAZ_MS + v.pulsT else tt
    if (v.pulsT >= 0) pole(n, "nkVidno", true)
    zvat(n, "risovatViz", Nalozhenie.Pokaz(), v.sost, if (v.pulsT >= 0) tp else tt)
    Oformlenie.licoUpr("plus")
    val pv = zvat(n, "getPvV") as ABitmap
    val pl = zvat(n, "getPlV") as ABitmap
    val lv = zvat(n, "getLvV") as ABitmap
    viz.levyVerh(lv)
    val chatB = zvat(n, "getChatV") as ABitmap
    viz.chat(chatB, s.chat.vidimye(now), now, false, s.rz.chatMesto)
    val ts = s.titry.seychas()
    val titrB = zvat(n, "getTitrV") as ABitmap
    viz.titry(titrB, ts)
    val mzB = zvat(n, "getMzV") as ABitmap
    if (v.muzyka) {
        val fon = Fon(dir, File(dir, "fon-nastroyki"))
        pole(fon, "plashkaTekst", "Night Drive — own playlist")
        floatArrayOf(0.85f, 0.95f, 0.8f, 0.65f, 0.72f, 0.55f, 0.48f, 0.36f, 0.22f, 0.12f).copyInto(fon.miks.spektr)
        viz.muzyka(mzB, fon, now, now)
    }

    // ---------- кадр ----------
    val kadr = ABitmap.createBitmap(W, H, ABitmap.Config.ARGB_8888)
    val kc = ACanvas(kadr)
    val sk = kc.sk()
    igraFon(sk, W, H)
    kc.drawBitmap(vv, 0f, 0f, null)                                                            // vv — под всем (нижних скоб нет)
    chelovek(sk, r[0].toFloat(), kamTop.toFloat(), r[2].toFloat(), r[3].toFloat(), 0xFF3D4656.toInt(), 0xFF1F2430.toInt(),
        shlem = true, radius = 0f)
    val zol = org.jetbrains.skia.Paint().apply { color = Vizor.ZOLOTO }
    for (p in Vizor.skobyKamery(r[0], r[1], r[2], r[3], 1f))                                  // золотые скобы окна
        sk.drawRect(org.jetbrains.skia.Rect.makeXYWH(p[0].toFloat(), (H - p[1] - p[3]).toFloat(), p[2].toFloat(), p[3].toFloat()), zol)
    for (p in Raskladka.plitki(v.gostey, v.gostey)) {                                          // плитки гостей (lg)
        sk.saveLayer(p.x, p.y, p.pravo, p.niz, org.jetbrains.skia.Paint().apply { alpha = (255 * Raskladka.VIDEO_A).toInt() })
        chelovek(sk, p.x, p.y, p.s, p.s, 0xFF2D4B5E.toInt(), 0xFF16222C.toInt(), naushniki = true, radius = Raskladka.RADIUS)
        sk.restore()
    }
    kc.drawBitmap(pv, Vizor.PV.l, Vizor.PV.t, null)                                            // pv
    val pk = if (v.pulsT >= 0) Vizor.nkPuls(v.pulsT) else 1f                                  // пульс плашки (как Razvilka)
    kc.drawBitmap(pl, Vizor.plusDomoy()[0], Vizor.plusDomoy()[1] - Vizor.NK_H * (pk - 1f), null)   // pl (2.8.8: стоит на нике)
    kc.drawBitmap(lv, Vizor.LV.l, Vizor.LV.t, null)                                            // lv
    val nkB = ABitmap.createBitmap(Vizor.NK_W, Vizor.NK_H, ABitmap.Config.ARGB_8888)
    if (v.schet) viz.niki(nkB, "nik", schet.nik, schet.ssylka)
    val levoT = maxOf(Vizor.PL.r, Vizor.NK_X + (if (v.schet) viz.nkShirina else 0f))      // как в Razvilka.titryLevo
    if (ts.isNotEmpty()) {                                                                      // nc (2.8.10: не влезли — меньше)
        val tm = Vizor.titryMesto(minOf(Vizor.PRAVO, r[0].toFloat()), levoT)
        val tv = Vizor.TITRY_VERH_SLOYA + Vizor.TH_SLOY * (1f - tm[1])
        kc.drawBitmap(titrB, null, ARectF(tm[0], tv, tm[0] + titrB.width * tm[1], tv + titrB.height * tm[1]), null)
    }
    if (s.rz.chatMesto >= 60) {                                                                 // pc
        kc.save()
        kc.clipRect(Vizor.STOLB_X, chatVerh.toFloat(), Vizor.PRAVO, chatNiz.toFloat())
        kc.drawBitmap(chatB, Vizor.STOLB_X, (chatNiz - Vizor.CH).toFloat(), null)
        kc.restore()
    }
    if (v.muzyka) kc.drawBitmap(mzB, Vizor.MUZ.l, Vizor.MUZ.t, null)                   // mz
    if (v.schet) {
        val svB = ABitmap.createBitmap(Vizor.SV_W, Vizor.schetH(2).toInt(), ABitmap.Config.ARGB_8888)
        viz.schet(svB, schet)
        kc.drawBitmap(svB, Vizor.STOLB_X, Vizor.SCHET_VERH, null)                              // sv
        val nkNiz = Vizor.NK_VERH + Vizor.NK_H                                                  // nk (2.8.8: под ногами Плюса)
        kc.drawBitmap(nkB, null, ARectF(Vizor.NK_X, nkNiz - Vizor.NK_H * pk, Vizor.NK_X + Vizor.NK_W * pk, nkNiz), null)
        val dnB = ABitmap.createBitmap(Vizor.NK_W, Vizor.NK_H, ABitmap.Config.ARGB_8888)       // nk во вторую очередь — ссылка
        viz.niki(dnB, "donat", schet.nik, schet.ssylka)
        val kd = ABitmap.createBitmap(Vizor.NK_W, Vizor.NK_H, ABitmap.Config.ARGB_8888)
        ACanvas(kd).apply { drawColor(0xFF2A2F3A.toInt()); drawBitmap(dnB, 0f, 0f, null) }
        File(dir.parentFile, "niz-donat.png").writeBytes(kd.png())
        val d = DonatStroka(AContext()) { null }
        zvat(d, "narisovat", "kotlet_42", "€25", 0f, 1f)
        kc.drawBitmap(vzyat<ABitmap>(d, "bmp"), Vizor.LEVO - 4f, Vizor.DN_VERH, null)          // dn
    }
    return kadr
}

/** Сцена во весь кадр поверх игры (s — skoro|otoshyol|konec; пусто — итоги вечера в стиле визора). */
private fun scenaViz(sc: String, min: String, t: String, dir: File): ABitmap {
    val s = sostav(dir, Okno.Vid(), false)
    val n = s.n
    val viz = zvat(n, "getViz") as VizorPlashki
    val b = ABitmap.createBitmap(1920, 1080, ABitmap.Config.ARGB_8888)
    val now = System.currentTimeMillis()
    val plyus = { c: ACanvas, r: android.graphics.RectF -> zvat(n, "plyusKrupno", c, r); Unit }
    viz.zhivoyPlyus = true                                      // 2.8.5: Плюс — живым слоем "sp" поверх (как в приложении)
    if (sc.isEmpty()) viz.itogi(b, 47 * 60_000L, plyus = plyus)
    else {
        Oformlenie.scenaUpr(mapOf("s" to sc, "min" to min, "t" to t), now)
        viz.scena(b, sc, Oformlenie.ostalosMs(now) - 13_000, Oformlenie.doMs != 0L, Oformlenie.fraza, 47 * 60_000L, plyus)
        Oformlenie.sbros()
    }
    // сцена — поверх игры: игра под ней (сцены почти непрозрачны, шторка — на 3 %)
    val kadr = ABitmap.createBitmap(1920, 1080, ABitmap.Config.ARGB_8888)
    val kc = ACanvas(kadr)
    igraFon(kc.sk(), 1920, 1080)
    kc.drawBitmap(b, 0f, 0f, null)
    val (cx, niz, vys) = Vizor.spMesto(sc == "skoro" || sc == "otoshyol")
    val sp = ABitmap.createBitmap(Vizor.SP_W, Vizor.SP_H, ABitmap.Config.ARGB_8888)
    val kt = vys / Vizor.TELO_H
    zvat(n, "teloViz", ACanvas(sp), "govorit", now, (Vizor.SP_W - Vizor.TELO_W * kt) / 2f, Vizor.SP_H - 12f - vys, kt,
        Vizor.SP_W.toFloat(), Vizor.SP_H.toFloat())
    kc.drawBitmap(sp, cx - Vizor.SP_W / 2f, niz + 12f - Vizor.SP_H, null)                       // sp — живой Плюс
    viz.zhivoyPlyus = false
    return kadr
}

/**
 * 2.8.30: страница в эфире — «ves» (вместо игры, всё остальное поверх) и «ugol» (в углу, где Плюс; Плюс там же, 15 %).
 * Раскладка — StranicaMesto (как Razvilka.stranicaNa и plashkaNa для "pl"), Плюс — настоящий слой "pl"; страница —
 * нарисованная заглушка (в шлеме там WebView).
 */
fun kadryStranica(out: File) {
    val ya = Okno.Vid("ugol", "pn", 0.25f, 90, true, 4f)
    for ((imya, rezhim, plus) in listOf(Triple("stranica-ves", "ves", floatArrayOf(1668f, 692f)),
        Triple("stranica-ugol", "ugol", floatArrayOf(1668f, 692f)), Triple("stranica-ugol-verh", "ugol", floatArrayOf(1668f, 12f)),
        Triple("stranica-plus-doma", "ugol", Vizor.plusDomoy()))) {
        val s = sostav(File(out, "dir-$imya"), ya, false)
        val n = s.n
        val now = System.currentTimeMillis()
        zvat(n, "risovatViz", Nalozhenie.Pokaz(), "obychno", now)
        val pl = zvat(n, "getPlV") as ABitmap
        val W = 1920; val H = 1080
        val kadr = ABitmap.createBitmap(W, H, ABitmap.Config.ARGB_8888)
        val kc = ACanvas(kadr)
        val sk = kc.sk()
        val pRect = floatArrayOf(plus[0], plus[1], Vizor.PL_W.toFloat(), Vizor.PL_H.toFloat())
        val ugol = StranicaMesto.ugolPlusa(pRect)
        val ok = Okno.mesto(W, H, Okno.proporcii(1920, 1080, ya.povorot), ya)
        val kam = floatArrayOf(ok[0].toFloat(), (H - ok[1] - ok[3]).toFloat(), ok[2].toFloat(), ok[3].toFloat())
        val r = if (rezhim == "ves") StranicaMesto.mesto(rezhim, ugol, StranicaMesto.DOLYA)
            else StranicaMesto.obojti(StranicaMesto.mesto(rezhim, ugol, StranicaMesto.DOLYA), kam)   // как Razvilka.stranicaNa
        val stranica = { stranicaZaglushka(kc, r) }
        if (rezhim == "ves") stranica() else igraFon(sk, W, H)
        if (rezhim == "ugol") {                                                       // рамка и страница — над игрой, под камерой
            val zol = org.jetbrains.skia.Paint().apply { color = Vizor.ZOLOTO }
            sk.drawRect(org.jetbrains.skia.Rect.makeXYWH(r[0] - 3f, r[1] - 3f, r[2] + 6f, r[3] + 6f), zol)
            stranica()
        }
        chelovek(sk, ok[0].toFloat(), (H - ok[1] - ok[3]).toFloat(), ok[2].toFloat(), ok[3].toFloat(), 0xFF3D4656.toInt(), 0xFF1F2430.toInt(),
            shlem = true, radius = 0f)
        val m = StranicaMesto.plusMalo(pRect, StranicaMesto.PLUS_PROC / 100f, ugol)  // Плюс — 15 %, в своём углу
        kc.drawBitmap(pl, null, ARectF(m[0], m[1], m[0] + m[2], m[1] + m[3]), APaint(APaint.FILTER_BITMAP_FLAG))
        val f = File(out, "$imya.png")
        f.writeBytes(kadr.png())
        println("ok: $f")
    }
}

/** Заглушка веб-страницы: шапка, заголовок, строки текста, картинка. */
private fun stranicaZaglushka(kc: ACanvas, r: FloatArray) {
    val p = APaint(APaint.ANTI_ALIAS_FLAG)
    val k = r[2] / 1280f
    p.color = 0xFFFFFFFF.toInt(); kc.drawRect(r[0], r[1], r[0] + r[2], r[1] + r[3], p)
    p.color = 0xFF1F6FEB.toInt(); kc.drawRect(r[0], r[1], r[0] + r[2], r[1] + 70f * k, p)
    p.color = 0xFFFFFFFF.toInt(); p.textSize = 34f * k; kc.drawText("Wikipedia — Meta Quest 3", r[0] + 30f * k, r[1] + 48f * k, p)
    p.color = 0xFF111111.toInt(); p.textSize = 46f * k; kc.drawText("Meta Quest 3", r[0] + 40f * k, r[1] + 150f * k, p)
    p.color = 0xFFCCCCCC.toInt()
    for (i in 0 until 8) kc.drawRect(r[0] + 40f * k, r[1] + (200f + i * 46f) * k, r[0] + (40f + 700f - (i % 3) * 90f) * k, r[1] + (222f + i * 46f) * k, p)
    p.color = 0xFF8FA6C8.toInt(); kc.drawRect(r[0] + 840f * k, r[1] + 120f * k, r[0] + 1220f * k, r[1] + 420f * k, p)
}
