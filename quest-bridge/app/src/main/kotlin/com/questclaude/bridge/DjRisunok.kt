package com.questclaude.bridge

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Рисунок DJ-пульта (2.8.21) — палитра и шрифты «Визора» (графит, золото, красный; Unbounded и Manrope). Всё рисуется
 * одним полотном: ручки — дуга хода и золотая дуга значения, фейдеры — паз и колпачок, пэды и кнопки — плитки;
 * значки транспорта — векторами (символы ⏮ ⏯ ⏭ есть не в каждом шрифте). Наведение — золотая кайма, нажатие — золото.
 * Тот же код рисует и в окне (DjOkno), и на стенде макета (proba-maket → dj-pult.png).
 */
class DjRisunok(zagolovki: Typeface?, tekst: Typeface?) {
    private val aa = Paint.ANTI_ALIAS_FLAG
    private val zalivka = Paint(aa).apply { style = Paint.Style.FILL }
    private val linia = Paint(aa).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val zag = Paint(aa).apply { typeface = zagolovki; color = Vizor.LED; textAlign = Paint.Align.CENTER }
    private val txt = Paint(aa).apply { typeface = tekst; color = Vizor.LED; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val rect = RectF()

    fun narisovat(c: Canvas, p: DjPult, w: Float, h: Float) {
        val m = p.masshtab
        gradient(LinearGradient(0f, 0f, 0f, h, FON_VERH, FON_NIZ, Shader.TileMode.CLAMP))
        c.drawRect(0f, 0f, w, h, zalivka)
        zalivka.shader = null
        if (p.mikser >= 0) {                                                  // 2.8.33: окно «Микшер A|B» — только шторка
            shtorka(c, p, p.mikser, m)
            if (p.soobshchenieSeychas().isNotEmpty()) {
                txt.textAlign = Paint.Align.LEFT; txt.textSize = 16 * m; txt.color = Vizor.ZOLOTO
                c.drawText(obrezat(p.soobshchenieSeychas(), txt, w - 20 * m), p.x(DjPult.shtorkaX(p.mikser) + 16f), p.y(806f), txt)
            }
            return
        }
        // карточки групп
        val studiya = p.stranica == DjPult.STUDIYA
        for (k in when (p.stranica) { DjPult.DEKI -> KARTOCHKI_DEKI; DjPult.FX -> KARTOCHKI_FX; DjPult.STUDIYA -> KARTOCHKI_STUDIYA; DjPult.DIRIZHER -> KARTOCHKI_DIR; DjPult.NAPEV -> KARTOCHKI_NAPEV; else -> KARTOCHKI }) {
            rect.set(p.x(k[0]), p.y(k[1]), p.x(k[2]), p.y(k[3]))
            zalivka.color = KARTA; c.drawRoundRect(rect, 26 * m, 26 * m, zalivka)
            linia.color = KANT; linia.strokeWidth = 2 * m; c.drawRoundRect(rect, 26 * m, 26 * m, linia)
        }
        verh(c, p, m)
        if (studiya) setka(c, p, m) else if (p.stranica == DjPult.DEKI) spektr(c, p, m)     // 2.8.28: на МИКШЕРЕ и FX — ряд схем
        if (p.stranica == DjPult.MIKS || p.stranica == DjPult.FX) {
            zag.textAlign = Paint.Align.CENTER; zag.textSize = 18 * m; zag.color = SERYJ
            c.drawText("СХЕМЫ", p.x(355f), p.y(168f), zag)
        }
        if (p.stranica == DjPult.DEKI) { shapkaDeki(c, p, 0, 24f, m); shapkaDeki(c, p, 1, 960f, m) }
        if (p.stranica == DjPult.FX) for (n in 0..1) {                                    // 2.8.26: чья половина — внизу карточки
            val d = p.deki[n]
            txt.textAlign = Paint.Align.LEFT; txt.textSize = 17 * m; txt.color = SERYJ
            val t = "${p.bukva(n)} · ${d.nazvanie.ifEmpty { "пусто" }}" + (if (d.bpm > 0) " · ${Ritm.bpmStr(d.bpm.toDouble())} BPM" else "")
            c.drawText(obrezat(t, txt, 560 * m), p.x(200f + n * 792f), p.y(792f), txt)
        }
        if (p.stranica == DjPult.NAPEV) napevPodpisi(c, p, m)
        for (e in p.elementy) if (e.shN < 0 && p.vidno(e)) element(c, p, e, m)
        if (p.obshchij.isNotEmpty()) p.elementy.firstOrNull { it.id == "tab_miks" }?.let { e ->      // 2.8.28: общий звук включён
            zalivka.color = Vizor.ZOLOTO
            c.drawCircle(e.r.x + e.r.w - 14 * m, e.r.y + 14 * m, 7 * m, zalivka)
        }
        if (p.stranica == DjPult.DEKI) for (n in 0..1) shtorka(c, p, n, m)
        txt.textAlign = Paint.Align.LEFT; txt.textSize = 17 * m; txt.color = PODSKAZKA
        val sv = p.st.soobshchenie
        val shirStroki = p.x(1568f) - p.x(40f)
        if (studiya) { if (sv.isNotEmpty()) txt.color = Vizor.ZOLOTO; c.drawText(sv.ifEmpty { "Клетка — коснись, проведи по строке — закрасишь подряд. " +
            "Название строки — выбрать звук. ЦЕПЬ — узоры A→D подряд. СОБРАТЬ — трек на деки." }, p.x(40f), p.y(856f), txt) }
        else if (p.soobshchenieSeychas().isNotEmpty()) { txt.color = Vizor.ZOLOTO; c.drawText(p.soobshchenieSeychas(), p.x(40f), p.y(856f), txt) }
        else if (p.stranica == DjPult.NAPEV) {                                                       // 2.8.35
            val n = p.napev
            c.drawText(obrezat(if (n.imya.isNotEmpty()) "Трек «${n.imya}» · ${Ritm.bpmStr(n.bpm)} BPM · отсчёт — такт щелчками, потом пой; нажми ещё раз — хватит раньше"
                else "Пишет в трек, открытый на панели «Плюс · Трек» (нет — в самый свежий). Нужны уши: «Начать захват».", txt, shirStroki), p.x(40f), p.y(856f), txt)
        }
        else if (p.stranica == DjPult.DIRIZHER) {                                                    // 2.8.32: такт, план, что ждёт
            val z = p.dz
            val t = if (z.igraet.any { it >= 0 } || z.ozhidaet.isNotEmpty()) "${Ritm.bpmStr(z.bpm)} BPM · такт ${z.takt}" +
                (if (z.plan.isNotEmpty()) " · план «${z.plan}»" else "") + (if (z.ozhidaet.isNotEmpty()) " · ждёт: ${z.ozhidaet}" else "")
                else "Листы кладёт Плюс (части трека — дорожками). Касание листа — играть с ближайшего такта или фразы; ПЕРЕХОД → — туда, остальные уходят."
            if (z.ozhidaet.isNotEmpty()) txt.color = Vizor.ZOLOTO
            c.drawText(obrezat(t, txt, shirStroki), p.x(40f), p.y(856f), txt)
        }
        else if (p.sohranyayu && (p.stranica == DjPult.MIKS || p.stranica == DjPult.FX)) {
            txt.color = Vizor.ZOLOTO
            c.drawText("Нажми номер 1–6 — сохраню туда все ручки эффектов (общие и обеих дек). Передумал — «КУДА? ЖМИ 1–6» ещё раз.",
                p.x(40f), p.y(856f), txt)
        }
        else if (p.obhod && p.stranica != DjPult.STUDIYA) {                                          // 2.8.28 «РЕЖИМ»
            txt.color = Vizor.ZOLOTO
            c.drawText(obrezat("РЕЖИМ: эффекты выключены — трек звучит как есть (без фильтров, полос, эха и эффектов дек). " +
                "Ручки на местах; вернуть — «ЭФФЕКТЫ ВЫКЛ» на МИКШЕРЕ или FX.", txt, shirStroki), p.x(40f), p.y(856f), txt)
        }
        else if ((p.stranica == DjPult.DEKI || p.stranica == DjPult.FX) && p.obshchij.isNotEmpty()) {   // 2.8.28: что глушит деки
            txt.color = Vizor.ZOLOTO
            c.drawText(obrezat("Общий звук МИКШЕРА меняет и деки: ${p.obshchij}. Убрать — МИКШЕР → СБРОС ЗВУКА.", txt, shirStroki),
                p.x(40f), p.y(856f), txt)
        }
        else if (p.stranica == DjPult.MIKS && p.eqCel >= 0 && p.obshchij.isNotEmpty()) {
            txt.color = Vizor.ZOLOTO
            c.drawText(obrezat("Ручки — полосы деки ${if (p.eqCel == 0) "A" else "B"}. Общий звук тоже работает: ${p.obshchij} " +
                "(его ручки — «ПОЛОСЫ: ВСЁ»).", txt, shirStroki), p.x(40f), p.y(856f), txt)
        }
        else if (p.stranica == DjPult.FX) c.drawText("ПЕТЛЯ — кругом по долям (½ ×2 — короче/длиннее), РОЛЛ — держи: повтор, отпустил — трек идёт дальше. " +
            "Метка: пусто — ставит, есть — прыжок. Ручки и фейдеры — и правым стиком (наведи луч).", p.x(40f), p.y(856f), txt)
        else c.drawText(if (p.stranica == DjPult.DEKI && (p.shtorka[0] || p.shtorka[1])) "Шторка — микшер деки: громкость, гейн, " +
            "полосы, фильтр, «убрать», эффект. Крестик — закрыть. Ручки — и правым стиком (наведи луч)."
            else if (p.stranica == DjPult.DEKI) "Волна — коснись, чтобы перейти. CUE — точка / назад к ней. «В УХО» — только тебе. " +
            "СВЕСТИ — под другую деку. МИКШЕР — шторка с ручками деки."
            else "Ручка — тяни вверх или вниз, двойное касание — в середину. Фейдер — тяни за любое место. " +
            "Двумя руками — два сразу.", p.x(40f), p.y(856f), txt)
        if (p.spisokDlya >= 0) spisok(c, p, w, h, m)
        if (!p.mostEst) zaglushka(c, w, h, m, "Мост не запущен", "Открой Quest Claude Bridge 2 и нажми «ВСЁ СРАЗУ» — пульт оживёт сам.")
    }

    private fun element(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        when (e.tip) {
            DjPult.Tip.RUCHKA, DjPult.Tip.RUCHKA0 -> ruchka(c, p, e, m)
            DjPult.Tip.FADER -> fader(c, p, e, m)
            DjPult.Tip.PAD, DjPult.Tip.DERZHAT -> if (e.id.startsWith("bpm_")) bpmKnopka(c, p, e, m) else plitka(c, p, e, m)
            DjPult.Tip.KNOPKA, DjPult.Tip.PEREKL -> { knopka(c, p, e, m); if (e.id == "igra_avto") igraAvtoPodpis(c, p, e, m)
                if (e.id.startsWith("fdol_p_")) dolyaPodpis(c, p, e, m) }
            DjPult.Tip.VKLADKA -> vkladka(c, p, e, m)
            DjPult.Tip.POLOSA -> if (e.id == "muz_poz") muzPoz(c, p, e, m) else obzor(c, p, e, m)
            DjPult.Tip.GORIZ -> goriz(c, p, e, m)
        }
    }

    /**
     * 2.8.27 шторка «МИКШЕР» деки [n]: выезжает поверх карточки деки от своего края (A — слева, B — справа), плавно
     * (замедляясь к концу). Рисуется только в пределах карточки.
     */
    private fun shtorka(c: Canvas, p: DjPult, n: Int, m: Float) {
        val f = if (p.mikser >= 0) 1f else p.shtorkaDolya[n]                 // 2.8.33: окно микшера — шторка всегда вся
        if (f <= 0f) return
        val k = 1f - (1f - f) * (1f - f) * (1f - f)
        val x0 = if (n == 0) 24f else 960f
        val l = p.x(x0); val r = p.x(x0 + 616f); val t = p.y(204f); val b = p.y(816f)
        c.save()
        c.clipRect(l, t, r, b)
        c.translate((1f - k) * (r - l) * (if (n == 0) -1f else 1f), 0f)
        rect.set(l, t, r, b)
        zalivka.color = SHTORKA; c.drawRoundRect(rect, 26 * m, 26 * m, zalivka)
        linia.color = Vizor.ZOLOTO; linia.strokeWidth = 2 * m; c.drawRoundRect(rect, 26 * m, 26 * m, linia)
        // шапка: буква деки, «МИКШЕР», трек
        val hx = if (n == 0) x0 + 16f else x0 + 112f
        zalivka.color = Vizor.ZOLOTO
        c.drawCircle(p.x(hx + 28f), p.y(248f), 26 * m, zalivka)
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 26 * m; zag.color = Vizor.GRAFIT
        c.drawText(p.bukva(n), p.x(hx + 28f), p.y(258f), zag)
        zag.textAlign = Paint.Align.LEFT; zag.textSize = 24 * m; zag.color = Vizor.ZOLOTO
        c.drawText("МИКШЕР", p.x(hx + 70f), p.y(242f), zag)
        txt.textAlign = Paint.Align.LEFT; txt.textSize = 18 * m; txt.color = SERYJ
        val d = p.deki[n]
        val tr = d.nazvanie.ifEmpty { "пусто" } + (if (d.bpm > 0) " · ${Ritm.bpmStr(d.bpm.toDouble())} BPM" else "")
        c.drawText(obrezat(tr, txt, 400 * m), p.x(hx + 70f), p.y(270f), txt)
        for (e in p.elementy) if (e.shN == n && (p.mikser < 0 || !e.id.startsWith("zakr_"))) element(c, p, e, m)
        c.restore()
    }

    // ---- верх: название, что играет, плейлист ----
    private fun verh(c: Canvas, p: DjPult, m: Float) {
        zag.textAlign = Paint.Align.LEFT; zag.textSize = 40 * m; zag.color = Vizor.ZOLOTO
        c.drawText("DJ", p.x(40f), p.y(90f), zag)
        if (p.stranica == DjPult.DEKI || p.stranica == DjPult.FX) { verhDeki(c, p, m); return }   // 2.8.28: кнопки дек
        // сейчас играет (фон: плеер muzyka)
        val x0 = p.x(752f)
        zalivka.color = if (p.igraet) Vizor.ZOLOTO else SERYJ
        c.drawCircle(x0 + 9 * m, p.y(62f), 9 * m, zalivka)
        txt.textAlign = Paint.Align.LEFT
        val shir = p.x(980f) - x0 - 34 * m
        val (t1, t2) = when {
            !p.mostEst -> "—" to ""
            !p.plejerZhiv -> "Плеер молчит" to "скажи Плюсу «включи музыку»"
            p.trek.isEmpty() -> (if (p.igraet) "Играет" else "Музыка на паузе") to ""
            else -> p.trek to p.avtor
        }
        txt.textSize = 30 * m; txt.color = Vizor.LED
        c.drawText(obrezat(t1, txt, shir), x0 + 30 * m, p.y(74f), txt)
        txt.textSize = 21 * m; txt.color = SERYJ
        c.drawText(obrezat(t2, txt, shir), x0 + 30 * m, p.y(104f), txt)
        // плейлист между ‹ и ›
        txt.textAlign = Paint.Align.CENTER; txt.textSize = 15 * m; txt.color = SERYJ
        c.drawText("ПЛЕЙЛИСТ", p.x(1382f), p.y(56f), txt)
        txt.textSize = 26 * m; txt.color = Vizor.LED
        c.drawText(obrezat(p.pleylist.ifEmpty { "все треки" }, txt, 180 * m), p.x(1382f), p.y(94f), txt)
    }

    /** 2.8.28: вверху на ДЕКАХ и FX — буквы дек у их кнопок ▶/⏸, CUE, ТРЕК (кнопки рисуются как все). */
    private fun verhDeki(c: Canvas, p: DjPult, m: Float) {
        for ((n, x) in listOf(0 to 778f, 1 to 1192f)) {
            val igraet = p.deki[n].igraet
            zalivka.color = if (igraet) Vizor.ZOLOTO else KNOPKA
            c.drawCircle(p.x(x), p.y(72f), 22 * m, zalivka)
            zag.textAlign = Paint.Align.CENTER; zag.textSize = 26 * m; zag.color = if (igraet) Vizor.GRAFIT else Vizor.LED
            c.drawText(p.bukva(n), p.x(x), p.y(72f) + 9 * m, zag)
        }
    }

    private fun spektr(c: Canvas, p: DjPult, m: Float) {
        val n = SPEKTR_POLOS
        val x0 = p.x(650f); val x1 = p.x(1360f); val niz = p.y(190f); val vys = 54 * m     // 2.8.29: справа — кнопка пары дек
        val prom = 10 * m
        val sh = (x1 - x0 - prom * (n - 1)) / n
        val k = p.spektr.size - 1
        for (i in 0 until n) {
            val f = i.toFloat() / (n - 1) * k                       // 10 полос моста — плавно на 40 столбиков
            val a = f.toInt().coerceAtMost(k - 1); val t = f - a
            val v = (p.spektr[a] * (1 - t) + p.spektr[a + 1] * t).coerceIn(0f, 1f)
            val x = x0 + i * (sh + prom)
            rect.set(x, niz - 4 * m, x + sh, niz)
            zalivka.color = KANT; c.drawRoundRect(rect, 2 * m, 2 * m, zalivka)
            if (v > 0.02f) {
                rect.set(x, niz - 4 * m - v * vys, x + sh, niz)
                gradient(LinearGradient(0f, niz - vys, 0f, niz, Vizor.ZOLOTO, ZOLOTO_TUSKLO, Shader.TileMode.CLAMP))
                c.drawRoundRect(rect, sh / 2, sh / 2, zalivka)
                zalivka.shader = null
            }
        }
    }

    // ---- ручка ----
    private fun ruchka(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val v = p.znach[e.id] ?: 0f
        val dvuh = e.tip == DjPult.Tip.RUCHKA
        val norm = if (dvuh) (v + 1f) / 2f else v
        val cx = e.r.cx; val cy = e.r.cy
        val R = e.r.w * 0.43f
        val akt = e.id in p.nazhato
        val nav = p.navedeno == e.id
        linia.strokeWidth = e.r.w * 0.065f
        linia.color = PAZ
        duga(c, cx, cy, R, 135f, 405f)
        val a = 135f + 270f * norm.coerceIn(0f, 1f)
        if (dvuh) { if (kotlin.math.abs(v) > 0.001f) { linia.color = Vizor.ZOLOTO; duga(c, cx, cy, R, minOf(270f, a), maxOf(270f, a)) } }
        else if (v > 0.001f) { linia.color = Vizor.ZOLOTO; duga(c, cx, cy, R, 135f, a) }
        // тело
        val rt = e.r.w * 0.31f
        gradient(RadialGradient(cx - rt * 0.3f, cy - rt * 0.4f, rt * 1.6f, if (akt) TELO_AKT else TELO_SVET, TELO_TEN, Shader.TileMode.CLAMP))
        c.drawCircle(cx, cy, rt, zalivka)
        zalivka.shader = null
        linia.strokeWidth = (if (nav || akt) 3f else 1.5f) * m
        linia.color = if (nav || akt) Vizor.ZOLOTO else KANT
        c.drawCircle(cx, cy, rt, linia)
        // точка-указатель на краю тела
        val ar = Math.toRadians(a.toDouble())
        zalivka.color = Vizor.LED
        c.drawCircle(cx + (rt - 9 * m) * cos(ar).toFloat(), cy + (rt - 9 * m) * sin(ar).toFloat(), 5.5f * m, zalivka)
        // значение внутри, надпись под
        txt.textAlign = Paint.Align.CENTER; txt.color = Vizor.LED; txt.textSize = max(15f * m, e.r.w * 0.1f)
        c.drawText(znachenie(e.id, v), cx, cy + txt.textSize * 0.35f, txt)
        zag.textAlign = Paint.Align.CENTER; zag.textSize = (if (e.r.w > 200 * m) 20f else 16f) * m
        zag.color = if (nav || akt) Vizor.ZOLOTO else Vizor.LED
        c.drawText(e.nadpis, cx, e.r.y + e.r.h + 26 * m, zag)
    }

    /** 2.8.26: между ‹ › — доля эффекта и ролла. */
    private fun dolyaPodpis(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val n = if (e.id.endsWith("_b")) 1 else 0
        val lev = p.el("fdol_m_" + (if (n == 0) "a" else "b")).r
        val cx = (lev.x + lev.w + e.r.x) / 2
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 30 * m; zag.color = Vizor.ZOLOTO
        c.drawText(DekaFx.dolyaStr(p.deki[n].fxDolya), cx, e.r.cy + 2 * m, zag)
        txt.textAlign = Paint.Align.CENTER; txt.textSize = 13 * m; txt.color = SERYJ
        c.drawText("ДОЛИ", cx, e.r.cy + 24 * m, txt)
    }

    /** 2.8.26: кнопка FX «горит»: метка поставлена, эффект выбран, тормозит. */
    private fun fxGoryt(p: DjPult, e: DjPult.El): Boolean {
        if (e.str != DjPult.FX && e.shN < 0) return false
        val d = p.deki[if (e.id.endsWith("_b")) 1 else 0]
        return when {
            e.id.startsWith("metka") -> d.metki[e.id[5] - '0']
            e.id.startsWith("fx") && e.id[2].isDigit() -> d.fxTip == e.id[2] - '0'
            e.id.startsWith("tormoz_") -> d.tormozit
            e.id.startsWith("vhod_") -> d.vhod
            else -> false
        }
    }

    private fun znachenie(id: String, v: Float): String = when {
        id.startsWith("gain_") -> "%+.1f дБ".format(java.util.Locale.ROOT, if (v < 0) v * 24 else v * 12).replace('.', ',')
        id.startsWith("fx_sila_") -> "${(v * 100).roundToInt()}%"
        id.startsWith("filtr_") -> znachenie("filtr", v)
        else -> znachenieM(id, v)
    }

    private fun znachenieM(id: String, v: Float): String = when (id) {
        "filtr" -> when { v < -0.02f -> "LP ${(-v * 100).roundToInt()}%"; v > 0.02f -> "HP ${(v * 100).roundToInt()}%"; else -> "—" }
        "eho" -> if (v < 0.01f) "выкл" else "${(v * 100).roundToInt()}%"
        "duck" -> if (v < 0.01f) "не стихает" else "−${(v * 100).roundToInt()}%"
        else -> when {
            v <= -0.98f -> "убрано"
            v < 0f -> "−${(-v * 26).roundToInt()} дБ"
            v > 0f -> "+${(v * 6).let { (it * 10).roundToInt() / 10f }} дБ".replace('.', ',')
            else -> "0 дБ"
        }
    }

    // ---- фейдер ----
    private fun fader(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val v = p.znach[e.id] ?: 1f
        val verh = e.r.y + e.r.h * 0.07f; val niz = e.r.y + e.r.h * 0.93f
        val cx = e.r.cx
        val yc = niz - (v / e.maks) * (niz - verh)
        val akt = e.id in p.nazhato
        val nav = p.navedeno == e.id
        // паз и заливка
        rect.set(cx - 7 * m, verh, cx + 7 * m, niz)
        zalivka.color = PAZ; c.drawRoundRect(rect, 7 * m, 7 * m, zalivka)
        rect.set(cx - 7 * m, yc, cx + 7 * m, niz)
        zalivka.color = ZOLOTO_TUSKLO; c.drawRoundRect(rect, 7 * m, 7 * m, zalivka)
        // риски: 0, 50, 100 %, 150 %
        linia.strokeWidth = 2 * m
        for (k in listOf(0f, 0.5f, 1f, 1.5f).filter { it <= e.maks }) {
            val y = niz - (k / e.maks) * (niz - verh)
            linia.color = if (k == 1f && e.maks > 1f) Vizor.ZOLOTO else KANT
            c.drawLine(e.r.x + 6 * m, y, e.r.x + 22 * m, y, linia)
            c.drawLine(e.r.x + e.r.w - 22 * m, y, e.r.x + e.r.w - 6 * m, y, linia)
        }
        // колпачок
        rect.set(e.r.x + 6 * m, yc - 28 * m, e.r.x + e.r.w - 6 * m, yc + 28 * m)
        gradient(LinearGradient(0f, rect.top, 0f, rect.bottom, if (akt) Vizor.ZOLOTO else KOLPAK_SVET, if (akt) ZOLOTO_GLUBOKO else KOLPAK_TEN, Shader.TileMode.CLAMP))
        c.drawRoundRect(rect, 12 * m, 12 * m, zalivka)
        zalivka.shader = null
        linia.strokeWidth = (if (nav || akt) 3f else 1.5f) * m; linia.color = if (nav || akt) Vizor.ZOLOTO else KANT
        c.drawRoundRect(rect, 12 * m, 12 * m, linia)
        linia.strokeWidth = 3 * m; linia.color = if (akt) Vizor.GRAFIT else Vizor.ZOLOTO
        c.drawLine(rect.left + 14 * m, yc, rect.right - 14 * m, yc, linia)
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 17 * m; zag.color = if (nav || akt) Vizor.ZOLOTO else Vizor.LED
        val nad = if (e.shN < 0 && (e.id == "kanal_a" || e.id == "kanal_b")) p.bukva(if (e.id.endsWith("b")) 1 else 0) else e.nadpis   // 2.8.29: C·D
        c.drawText(nad, cx, e.r.y + e.r.h + 30 * m, zag)
        txt.textAlign = Paint.Align.CENTER; txt.textSize = 18 * m; txt.color = SERYJ
        c.drawText("${(v * 100).roundToInt()}%", cx, e.r.y + e.r.h + 56 * m, txt)
    }

    /** 2.8.24 «АВТО»: под надписью — насколько музыка сейчас уступает игре. */
    private fun igraAvtoPodpis(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        if ((p.znach[e.id] ?: 0f) < 0.5f) return
        val u = ((1f - p.igraMuz) * 100).roundToInt()
        txt.textAlign = Paint.Align.CENTER; txt.textSize = 14 * m; txt.color = if (u > 0) Vizor.ZOLOTO else SERYJ
        c.drawText(if (u > 0) "музыка тише на $u %" else "игра тихая — музыка как есть", e.r.cx, e.r.y + e.r.h - 10 * m, txt)
    }

    // ---- пэд и «держать» ----
    private fun plitka(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val akt = e.id in p.nazhato
        val nav = p.navedeno == e.id
        val derzh = e.tip == DjPult.Tip.DERZHAT
        rect.set(e.r.x, e.r.y, e.r.x + e.r.w, e.r.y + e.r.h)
        gradient(if (akt) LinearGradient(0f, rect.top, 0f, rect.bottom, Vizor.ZOLOTO, ZOLOTO_NAZHAT, Shader.TileMode.CLAMP)
            else LinearGradient(0f, rect.top, 0f, rect.bottom, PLITKA_SVET, PLITKA_TEN, Shader.TileMode.CLAMP))
        c.drawRoundRect(rect, 20 * m, 20 * m, zalivka)
        zalivka.shader = null
        linia.strokeWidth = (if (nav) 3f else 1.5f) * m
        linia.color = when { nav -> Vizor.ZOLOTO; derzh -> FIOLET_KANT; else -> KANT }
        c.drawRoundRect(rect, 20 * m, 20 * m, linia)
        zag.textAlign = Paint.Align.CENTER
        zag.color = if (akt) Vizor.GRAFIT else Vizor.LED
        if (e.id == "tishe") {
            zag.textSize = 34 * m
            c.drawText(e.nadpis, e.r.cx, e.r.cy + 4 * m, zag)
            txt.textAlign = Paint.Align.CENTER; txt.textSize = 18 * m; txt.color = if (akt) Vizor.GRAFIT else SERYJ
            c.drawText((if (e.r.w < 200 * m) "держи — говори" else "держи — говори поверх"), e.r.cx, e.r.cy + 40 * m, txt)
        } else {
            zag.textSize = (if (e.nadpis.length > 8) 15f else 18f) * m
            c.drawText(e.nadpis, e.r.cx, e.r.cy + 7 * m, zag)
            if (derzh) {
                txt.textAlign = Paint.Align.CENTER; txt.textSize = 14 * m; txt.color = if (akt) Vizor.GRAFIT else SERYJ
                c.drawText("держи", e.r.cx, e.r.cy + 34 * m, txt)
            }
            if (e.tip == DjPult.Tip.PAD) {                                               // 2.8.26: свой звук, запись
                val n = e.id.last() - '0'
                txt.textAlign = Paint.Align.CENTER; txt.textSize = 13 * m
                when {
                    p.padPishet == n -> { zalivka.color = Vizor.VIZOR; c.drawCircle(e.r.cx - 34 * m, e.r.cy + 30 * m, 6 * m, zalivka)
                        txt.color = Vizor.VIZOR; c.drawText("  ЗАПИСЬ", e.r.cx, e.r.cy + 35 * m, txt) }
                    p.svoiPady.getOrElse(n) { false } -> { txt.color = if (akt) Vizor.GRAFIT else Vizor.ZOLOTO; c.drawText("свой", e.r.cx, e.r.cy + 34 * m, txt) }
                }
            }
        }
    }

    // ---- кнопка и переключатель ----
    private fun knopka(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val akt = e.id in p.nazhato
        val nav = p.navedeno == e.id
        val vkl = e.tip == DjPult.Tip.PEREKL && (p.znach[e.id] ?: 0f) > 0.5f
        rect.set(e.r.x, e.r.y, e.r.x + e.r.w, e.r.y + e.r.h)
        val rad = minOf(e.r.w, e.r.h) * 0.24f
        zalivka.color = when {
            akt && e.tip == DjPult.Tip.KNOPKA -> Vizor.ZOLOTO
            e.id == "zapis" && p.zapisIdet -> Vizor.VIZOR
            fxGoryt(p, e) -> TELO_AKT                                                        // 2.8.26: метка есть, эффект выбран
            vkl && (e.id.startsWith("povtor_") || e.id.startsWith("petlya_") || e.id == "muz_krug" || e.id.startsWith("fx_vkl_") ||
                e.id.startsWith("klyuch_")) -> ZOLOTO_GLUBOKO
            e.id == "eq_cel" && p.eqCel >= 0 -> TELO_AKT
            e.id == "na_deku" -> ZOLOTO_GLUBOKO                                               // 2.8.29: запись ждёт
            e.id == "avto_deka" && p.avtoNaDeku -> TELO_AKT
            e.id == "rezhim" && p.obhod -> Vizor.VIZOR                                         // 2.8.28: эффекты выключены
            e.id == "sh_sohr" && p.sohranyayu -> Vizor.VIZOR
            e.id.length == 3 && e.id.startsWith("sh") && p.sohranyayu -> UHO_ZALIVKA          // выбери, куда сохранить
            e.id.length == 3 && e.id.startsWith("sh") && p.shemaAkt == e.id.last() - '0' -> TELO_AKT
            vkl && (e.id.startsWith("kill") || e.id.startsWith("ubrat")) -> Vizor.VIZOR
            vkl && e.id.startsWith("uho_") -> UHO_ZALIVKA
            vkl && e.id.startsWith("mt") -> Vizor.VIZOR
            e.id == "st_pusk" && p.st.igraet -> ZOLOTO_GLUBOKO
            e.id.startsWith("uz") && p.st.uzor == e.id.last() - '0' -> TELO_AKT
            e.id == "sobrat" && p.st.sobiraet -> TELO_AKT
            e.id.length == 6 && e.id.startsWith("dz_l") && p.dz.igraet[e.id[4] - '0'] == e.id[5] - '0' -> TELO_AKT          // 2.8.32: лист играет
            e.id.length == 5 && e.id.startsWith("dz_s") && p.dz.igraet[e.id[4] - '0'] >= 0 -> ZOLOTO_GLUBOKO
            e.id.startsWith("np_") && napevVybran(p, e.id) -> TELO_AKT                                   // 2.8.35: выбранное
            e.id == "np_zap" && p.napev.sost == Napev.Sost.ZAPIS -> Vizor.VIZOR
            e.id == "np_zap" && p.napev.sost == Napev.Sost.OTSCHET -> ZOLOTO_GLUBOKO
            else -> KNOPKA
        }
        val krug = e.id.startsWith("pusk") || e.id.startsWith("vpusk")
        if (krug) c.drawCircle(e.r.cx, e.r.cy, e.r.w / 2, zalivka) else c.drawRoundRect(rect, rad, rad, zalivka)
        linia.strokeWidth = (if (nav) 3f else 1.5f) * m
        linia.color = when { nav -> Vizor.ZOLOTO; vkl && !e.id.startsWith("kill") && !e.id.startsWith("ubrat") -> Vizor.ZOLOTO; else -> KANT }
        if (krug) c.drawCircle(e.r.cx, e.r.cy, e.r.w / 2, linia) else c.drawRoundRect(rect, rad, rad, linia)
        val cvet = if (akt && e.tip == DjPult.Tip.KNOPKA) Vizor.GRAFIT else Vizor.LED
        when (e.id) {
            "pred", "sled", "pusk", "pl_pred", "pl_sled" -> znachok(c, e, cvet, p.igraet, m)
            "pusk_a", "pusk_b", "vpusk_a", "vpusk_b" -> znachok(c, e, cvet, p.deki[if (e.id.endsWith("b")) 1 else 0].igraet, m)
            "zapis" -> zapis(c, p, e, m)
            "zakr_a", "zakr_b" -> {                                              // 2.8.27: крестик шторки (в шрифте «✕» нет)
                linia.color = cvet; linia.strokeWidth = 5 * m
                val k = e.r.w * 0.2f
                c.drawLine(e.r.cx - k, e.r.cy - k, e.r.cx + k, e.r.cy + k, linia); c.drawLine(e.r.cx - k, e.r.cy + k, e.r.cx + k, e.r.cy - k, linia)
            }
            "st_pusk" -> {
                zalivka.color = cvet
                val s = e.r.h * 0.2f; val cx = e.r.x + 56 * m; val cy = e.r.cy
                if (p.st.igraet) { rect.set(cx - s, cy - s, cx + s, cy + s); c.drawRoundRect(rect, 4 * m, 4 * m, zalivka) }
                else { path.reset(); path.moveTo(cx - s * 0.8f, cy - s * 1.1f); path.lineTo(cx + s * 1.1f, cy); path.lineTo(cx - s * 0.8f, cy + s * 1.1f); path.close(); c.drawPath(path, zalivka) }
                zag.textAlign = Paint.Align.LEFT; zag.textSize = 22 * m; zag.color = cvet
                c.drawText(if (p.st.igraet) "СТОП" else "ИГРАТЬ", e.r.x + 100 * m, cy + 8 * m, zag)
            }
            else -> if (e.id.startsWith("zv")) zvukStroki(c, p, e, m, cvet) else {
                zag.textAlign = Paint.Align.CENTER; zag.color = cvet
                zag.textSize = (if (e.id == "np_zap") 30f else if (e.id.startsWith("fdol_") || e.id.startsWith("zakr_")) 34f else if (e.id.length == 3 && e.id.startsWith("sh")) 28f else if (e.id == "muz_krug" || e.id.startsWith("fx") && e.id[2].isDigit()) 12f else if (e.id == "sbros" || e.id.startsWith("uz")) 20f
                    else if (e.id.startsWith("mt") || e.id == "igra_avto") 13f else 15f) * m
                if (e.id.startsWith("uz") && p.st.pustye[e.id.last() - '0'] && p.st.uzor != e.id.last() - '0') zag.color = SERYJ
                if (e.id.length == 3 && e.id.startsWith("sh") && !p.sohranyayu && !p.shemyZanyaty[e.id.last() - '1']) zag.color = SERYJ   // пустая
                if (e.id == "sh_vernut" && !p.shemaIzmeneno) zag.color = SERYJ                              // возвращать нечего
                if (e.id.length == 6 && e.id.startsWith("dz_l") && p.dz.imena[e.id[4] - '0'][e.id[5] - '0'].isEmpty()) zag.color = SERYJ   // пустой лист
                if (e.id.startsWith("dz_sc") && !p.dz.sceny.getOrElse(e.id.removePrefix("dz_sc").toIntOrNull() ?: 0) { false }) zag.color = SERYJ
                val t = when {
                    e.id == "tik" -> if (vkl) "ЩЕЛЧОК ВКЛ" else "ЩЕЛЧОК ВЫКЛ"
                    e.id == "rezhim" -> if (p.obhod) "ЭФФЕКТЫ ВЫКЛ" else "ЭФФЕКТЫ ВКЛ"
                    e.id == "para" -> if (p.para == 0) "ДЕКИ C · D ›" else "‹ ДЕКИ A · B"
                    e.id == "na_deku" -> "▶ ЗАПИСЬ НА ДЕКУ ${p.zapisZhdyot.substringBefore(' ')}"
                    e.id == "avto_deka" -> if (p.avtoNaDeku) "АВТО НА ДЕКУ: ВКЛ" else "АВТО НА ДЕКУ: ВЫКЛ"
                    e.id.startsWith("storona_") -> when (p.deki[if (e.id.endsWith("b")) 1 else 0].storona) { -1 -> "КРОСС A"; 1 -> "КРОСС B"; else -> "МИМО" }
                    e.id == "sh_sohr" -> if (p.sohranyayu) "КУДА? ЖМИ 1–6" else "СОХРАНИТЬ В…"
                    e.id == "golos" -> if (vkl) "ГОЛОС ПИШЕТСЯ" else "+ ГОЛОС В ЗАПИСЬ"
                    e.id.startsWith("uho_") -> e.nadpis
                    e.id == "lad" -> "ЛАД: ${p.st.lad}"
                    e.id == "sving" -> if (vkl) "СВИНГ ВКЛ" else "СВИНГ"
                    e.id == "tsep" -> if (vkl) "ЦЕПЬ A→D ВКЛ" else "ЦЕПЬ A→D"
                    e.id.startsWith("petlya_") -> "ПЕТЛЯ ${DekaFx.dolyaStr(p.deki[if (e.id.endsWith("_b")) 1 else 0].petlyaDoli)}"
                    e.id.startsWith("diap_") -> "±${p.deki[if (e.id.endsWith("_b")) 1 else 0].diapazon} %"
                    e.id.startsWith("fx_vkl_") -> if (vkl) "ЭФФЕКТ ВКЛ" else "ЭФФЕКТ"
                    e.id.startsWith("roll_") -> "РОЛЛ ${DekaFx.dolyaStr(p.deki[if (e.id.endsWith("_b")) 1 else 0].fxDolya.coerceAtMost(1.0))}"
                    e.id == "muz_krug" || e.id.startsWith("povtor_") -> "ПО КРУГУ"
                    e.id == "eq_cel" -> when (p.eqCel) { 0 -> "ПОЛОСЫ: ДЕКА A"; 1 -> "ПОЛОСЫ: ДЕКА B"; else -> "ПОЛОСЫ: ВСЁ" }
                    e.id.startsWith("klyuch_") -> if (vkl) "KEY ВКЛ" else "KEY"
                    e.id == "stupen" -> "АККОРД УЗОРА: ${p.st.stupen}"
                    e.id == "ochistit" -> "ОЧИСТИТЬ ${'A' + p.st.uzor}"
                    e.id == "kopiya" -> "КОПИЯ ${'A' + p.st.uzor} → ${'A' + (p.st.uzor + 1) % 4}"
                    e.id == "sobrat" -> if (p.st.sobiraet) "СОБИРАЮ…" else e.nadpis
                    e.id.startsWith("mt") -> if (vkl) "ТИХО" else "ЗВУК"
                    e.id == "igra_avto" -> if (vkl) "АВТО ВКЛ" else "АВТО: УСТУПАТЬ ИГРЕ"
                    e.id.length == 6 && e.id.startsWith("dz_l") -> {                                 // 2.8.32: имя листа и длина
                        val st = e.id[4] - '0'; val li = e.id[5] - '0'; val im = p.dz.imena[st][li]
                        if (im.isEmpty()) "${li + 1} · пусто" else obrezat("${li + 1} · $im · ${p.dz.taktov[st][li]} т.", zag, e.r.w - 16 * m)
                    }
                    e.id.startsWith("dz_sc") -> e.nadpis
                    e.id.length == 5 && e.id.startsWith("dz_s") -> { val st = e.id[4] - '0'; val l = p.dz.igraet[st]; if (l >= 0) "S${st + 1} · ЛИСТ ${l + 1}" else "S${st + 1} · ТИХО" }
                    e.id.length == 5 && e.id.startsWith("np_i") -> Napev.INSTR[p.napevStr * 6 + (e.id[4] - '0')].second
                    e.id == "np_kuda" -> if (p.napev.naGolovku) "НА ГОЛОВКУ ПАНЕЛИ" else "В КОНЕЦ ТРЕКА"
                    e.id == "np_muz" -> if (p.napev.muzykaTishe) "МУЗЫКА ТИШЕ" else "МУЗЫКА КАК ИГРАЕТ"
                    e.id == "np_zap" -> when (p.napev.sost) {
                        Napev.Sost.OTSCHET -> if (p.napev.schet > 0) "${p.napev.schet}…" else "ЖДУ…"
                        Napev.Sost.ZAPIS -> "ПИШУ ${(p.napev.schet + 3) / 4}/${p.napev.dolej / 4} · ${(p.napev.schet - 1) % 4 + 1}"
                        Napev.Sost.RAZBOR -> "РАЗБИРАЮ…"
                        else -> "● ЗАПИСЬ"
                    }
                    e.id == "dz_kvant" -> when (p.dz.kvant) { 0 -> "КВАНТ: СРАЗУ"; 4 -> "КВАНТ: ФРАЗА 4"; 8 -> "КВАНТ: ФРАЗА 8"; else -> "КВАНТ: ТАКТ" }
                    e.id == "dz_vid" -> "ВИД: ${Dirizher.VIDY_RU[Dirizher.VIDY[p.dz.vid]]}"
                    e.id == "dz_taktov" -> "ЗА ${p.dz.taktovP} ${if (p.dz.taktovP == 1) "ТАКТ" else if (p.dz.taktovP < 5) "ТАКТА" else "ТАКТОВ"}"
                    e.tip == DjPult.Tip.PEREKL && vkl -> "УБРАНО"
                    else -> e.nadpis
                }
                c.drawText(t, e.r.cx, e.r.cy + zag.textSize * 0.36f - (if (e.id == "igra_avto" && vkl) 10 * m else 0f), zag)
            }
        }
    }

    // ---- 2.8.35 напев ----
    private fun napevVybran(p: DjPult, id: String): Boolean {
        val n = p.napev
        return when {
            id.length == 5 && id.startsWith("np_r") -> n.rezhim == id[4] - '0'
            id.length == 5 && id.startsWith("np_i") -> n.rezhim != 1 && n.instr == Napev.INSTR[p.napevStr * 6 + (id[4] - '0')].first
            id.startsWith("np_t") -> n.taktov == id.removePrefix("np_t").toIntOrNull()
            else -> false
        }
    }

    /** Подписи рядов, итог дубля и подсказка на вкладке НАПЕВ. */
    private fun napevPodpisi(c: Canvas, p: DjPult, m: Float) {
        val n = p.napev
        zag.textAlign = Paint.Align.LEFT; zag.textSize = 15 * m; zag.color = SERYJ
        c.drawText("ЧЕМ ИГРАТЬ" + if (n.rezhim == 1) " — РИТМ ИГРАЮТ УДАРНЫЕ" else "", p.x(44f), p.y(272f), zag)
        c.drawText("СКОЛЬКО · КУДА · МУЗЫКА", p.x(44f), p.y(398f), zag)
        txt.textAlign = Paint.Align.LEFT; txt.textSize = 26 * m
        txt.color = when (n.sost) { Napev.Sost.OSHIBKA -> Vizor.VIZOR; Napev.Sost.ITOG -> Vizor.ZOLOTO; else -> Vizor.LED }
        val t = n.tekst.ifEmpty { when (n.rezhim) {
            1 -> "Настучи или «бум-тс» голосом — бочка, малый и хэт лягут клипом ударных."
            2 -> "Наговори или напой идею — запись и слова уйдут Плюсу, он сочинит дальше."
            else -> "Намычи, напой «ля-ля» или свистни — ноты лягут клипом выбранного инструмента."
        } }
        c.drawText(obrezat(t, txt, p.x(1560f) - p.x(44f)), p.x(44f), p.y(586f), txt)
    }

    // ---- деки ----
    private fun vkladka(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val akt = when (e.id) { "tab_deki" -> DjPult.DEKI; "tab_fx" -> DjPult.FX; "tab_studiya" -> DjPult.STUDIYA; "tab_dir" -> DjPult.DIRIZHER; "tab_napev" -> DjPult.NAPEV; else -> DjPult.MIKS } == p.stranica
        rect.set(e.r.x, e.r.y, e.r.x + e.r.w, e.r.y + e.r.h)
        zalivka.color = if (akt) KNOPKA else 0x00000000
        c.drawRoundRect(rect, 16 * m, 16 * m, zalivka)
        if (p.navedeno == e.id && !akt) { linia.strokeWidth = 2 * m; linia.color = Vizor.ZOLOTO; c.drawRoundRect(rect, 16 * m, 16 * m, linia) }
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 16 * m; zag.color = if (akt) Vizor.ZOLOTO else SERYJ
        c.drawText(e.nadpis, e.r.cx, e.r.cy + 7 * m, zag)
        if (akt) { zalivka.color = Vizor.ZOLOTO; rect.set(e.r.x + 24 * m, e.r.y + e.r.h - 6 * m, e.r.x + e.r.w - 24 * m, e.r.y + e.r.h - 2 * m); c.drawRoundRect(rect, 2 * m, 2 * m, zalivka) }
    }

    /** Шапка деки: буква, трек, время, загрузка или ошибка. */
    private fun shapkaDeki(c: Canvas, p: DjPult, n: Int, x0: Float, m: Float) {
        val d = p.deki[n]
        zalivka.color = Vizor.ZOLOTO
        c.drawCircle(p.x(x0 + 44f), p.y(246f), 26 * m, zalivka)
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 26 * m; zag.color = Vizor.GRAFIT
        c.drawText(p.bukva(n), p.x(x0 + 44f), p.y(256f), zag)
        txt.textAlign = Paint.Align.RIGHT; txt.textSize = 22 * m; txt.color = Vizor.LED
        val vremya = when {
            d.nazvanie.isNotEmpty() && d.oshibka == null && d.gotovo < 0.999f -> "загружаю ${(d.gotovo * 100).roundToInt()}%"
            d.dlitMs > 0 -> "${mmss(d.pozMs)} / ${mmss(d.dlitMs)}"
            else -> ""
        }
        c.drawText(vremya, p.x(x0 + 600f), p.y(254f), txt)
        val shir = p.x(x0 + 600f) - p.x(x0 + 84f) - txt.measureText(vremya) - 20 * m
        txt.textAlign = Paint.Align.LEFT; txt.textSize = 24 * m
        val (t, cv) = when {
            d.oshibka != null -> "Не загрузился: ${d.oshibka}" to Vizor.VIZOR
            d.nazvanie.isEmpty() -> "Пусто — нажми «ТРЕК»" to SERYJ
            else -> d.nazvanie to Vizor.LED
        }
        txt.color = cv
        c.drawText(obrezat(t, txt, shir), p.x(x0 + 84f), p.y(256f), txt)
    }

    /** Обзор волны: сыгранное — золото, впереди — светлое, не раскодированное — тускло; белая черта — где играет. */
    /** 2.8.24: полоска трека фоновой музыки: прошло — золото, тяни — перемотка; время и скорость. */
    private fun muzPoz(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val izvestno = p.muzDlit > 0f && p.muzPoz >= 0f
        val f = (p.muzPozTyanu ?: if (izvestno) p.muzPoz / p.muzDlit else 0f).coerceIn(0f, 1f)
        val x0 = e.r.x + 12 * m; val x1 = e.r.x + e.r.w - 12 * m; val y = e.r.y + e.r.h * 0.66f
        rect.set(x0, y - 4 * m, x1, y + 4 * m)
        zalivka.color = PAZ; c.drawRoundRect(rect, 4 * m, 4 * m, zalivka)
        if (izvestno) {
            rect.set(x0, y - 4 * m, x0 + (x1 - x0) * f, y + 4 * m)
            zalivka.color = Vizor.ZOLOTO; c.drawRoundRect(rect, 4 * m, 4 * m, zalivka)
            val tyanu = p.muzPozTyanu != null
            zalivka.color = if (tyanu) Vizor.ZOLOTO else Vizor.LED
            c.drawCircle(x0 + (x1 - x0) * f, y, (if (tyanu || p.navedeno == e.id) 13f else 10f) * m, zalivka)
        }
        txt.textSize = 17 * m; txt.color = SERYJ
        txt.textAlign = Paint.Align.LEFT
        c.drawText(if (izvestno) MuzKatalog.mmss((f * p.muzDlit).toDouble()) else "перемотка", x0, e.r.y + 24 * m, txt)
        txt.textAlign = Paint.Align.RIGHT
        c.drawText(if (izvestno) MuzKatalog.mmss(p.muzDlit.toDouble()) else if (p.igraet) "обнови muzyka" else "—", x1, e.r.y + 24 * m, txt)
    }

    private fun obzor(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val d = p.deki[if (e.id.endsWith("b")) 1 else 0]
        rect.set(e.r.x, e.r.y, e.r.x + e.r.w, e.r.y + e.r.h)
        zalivka.color = POLOSA_FON; c.drawRoundRect(rect, 14 * m, 14 * m, zalivka)
        linia.strokeWidth = (if (p.navedeno == e.id) 2.5f else 1.5f) * m
        linia.color = if (p.navedeno == e.id) Vizor.ZOLOTO else KANT; c.drawRoundRect(rect, 14 * m, 14 * m, linia)
        val n = d.obzor.size
        val x0 = e.r.x + 10 * m; val shir = e.r.w - 20 * m; val cy = e.r.cy; val h2 = e.r.h / 2 - 10 * m
        val shag = shir / n
        linia.strokeWidth = maxOf(1f, shag * 0.7f)
        for (i in 0 until n) {
            val f = i.toFloat() / n
            val v = d.obzor[i].coerceIn(0f, 1f)
            linia.color = when { f > d.gotovo -> KANT; f <= d.dolya -> Vizor.ZOLOTO; else -> VOLNA }
            val x = x0 + i * shag
            c.drawLine(x, cy - maxOf(1.5f * m, v * h2), x, cy + maxOf(1.5f * m, v * h2), linia)
        }
        if (d.cue > 0f) {                                                     // CUE — красный треугольник сверху
            val x = x0 + d.cue * shir
            path.reset(); path.moveTo(x - 9 * m, e.r.y + 2 * m); path.lineTo(x + 9 * m, e.r.y + 2 * m); path.lineTo(x, e.r.y + 16 * m); path.close()
            zalivka.color = Vizor.VIZOR; c.drawPath(path, zalivka)
        }
        val xp = x0 + d.dolya * shir
        linia.strokeWidth = 3 * m; linia.color = Vizor.LED
        c.drawLine(xp, e.r.y + 6 * m, xp, e.r.y + e.r.h - 6 * m, linia)
    }

    /** Горизонтальный фейдер (темп, кроссфейдер): паз, середина, колпачок; −1…1. */
    private fun goriz(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val v = (p.znach[e.id] ?: 0f).coerceIn(-1f, 1f)
        val akt = e.id in p.nazhato; val nav = p.navedeno == e.id
        val lev = e.r.x + e.r.w * 0.05f; val prav = e.r.x + e.r.w * 0.95f
        val cy = e.r.y + e.r.h * 0.42f
        rect.set(lev, cy - 6 * m, prav, cy + 6 * m)
        zalivka.color = PAZ; c.drawRoundRect(rect, 6 * m, 6 * m, zalivka)
        val xc = (lev + prav) / 2; val x = xc + v * (prav - lev) / 2
        if (kotlin.math.abs(v) > 0.001f) {
            rect.set(minOf(xc, x), cy - 6 * m, maxOf(xc, x), cy + 6 * m)
            zalivka.color = ZOLOTO_TUSKLO; c.drawRoundRect(rect, 6 * m, 6 * m, zalivka)
        }
        linia.strokeWidth = 2 * m; linia.color = Vizor.ZOLOTO
        c.drawLine(xc, cy - 18 * m, xc, cy + 18 * m, linia)
        rect.set(x - 22 * m, cy - 30 * m, x + 22 * m, cy + 30 * m)
        gradient(LinearGradient(0f, rect.top, 0f, rect.bottom, if (akt) Vizor.ZOLOTO else KOLPAK_SVET, if (akt) ZOLOTO_GLUBOKO else KOLPAK_TEN, Shader.TileMode.CLAMP))
        c.drawRoundRect(rect, 10 * m, 10 * m, zalivka); zalivka.shader = null
        linia.strokeWidth = (if (nav || akt) 3f else 1.5f) * m; linia.color = if (nav || akt) Vizor.ZOLOTO else KANT
        c.drawRoundRect(rect, 10 * m, 10 * m, linia)
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 15 * m; zag.color = if (nav || akt) Vizor.ZOLOTO else Vizor.LED
        val podpis = if (e.id == "kross") e.nadpis
            else if (e.id == "skor") "СКОРОСТЬ ${MuzKatalog.skorostStr(p.skorIz(v).toDouble())}"
            else if (e.id == "st_grom") "${e.nadpis} ${((v + 1f) / 2f * 100f).roundToInt()} %"
            else if (e.id.startsWith("dz_f")) when {                                               // 2.8.32: фильтр студии дирижёра
                v < -0.02f -> "${e.nadpis}: СРЕЗ ВЕРХА ${(-v * 100).roundToInt()} %"
                v > 0.02f -> "${e.nadpis}: СРЕЗ НИЗА ${(v * 100).roundToInt()} %"
                else -> "${e.nadpis}: ВЫКЛ"
            }
            else p.deki[if (e.id.endsWith("b")) 1 else 0].let { dk ->                      // 2.8.31: % — от диапазона деки (было — всегда 8)
                val pr = v * dk.diapazon
                "${e.nadpis} ${if (pr >= 0) "+" else "−"}${"%.1f".format(java.util.Locale.ROOT, kotlin.math.abs(pr)).replace('.', ',')} %" +
                    (if (pr < -100f) " · НАЗАД" else "") + (dk.bpm.takeIf { it > 0 }?.let { " · ${Ritm.bpmStr(it.toDouble())} BPM" } ?: "")
            }
        c.drawText(podpis, e.r.cx, e.r.y + e.r.h - 4 * m, zag)
        if (e.id == "kross") {
            zag.textSize = 20 * m; zag.color = SERYJ
            c.drawText("A", e.r.x + 4 * m, cy + 8 * m, zag); c.drawText("B", e.r.x + e.r.w - 4 * m, cy + 8 * m, zag)
        }
    }

    /** Список треков поверх страницы: папки, строки (название, папка, длительность), прокрутка пальцем. */
    private fun spisok(c: Canvas, p: DjPult, w: Float, h: Float, m: Float) {
        zalivka.color = 0xC00B0D11.toInt(); c.drawRect(0f, 0f, w, h, zalivka)
        rect.set(p.x(DjPult.SP_X0), p.y(204f), p.x(DjPult.SP_X1), p.y(DjPult.SP_NIZ + 16f))
        zalivka.color = KARTA; c.drawRoundRect(rect, 26 * m, 26 * m, zalivka)
        linia.strokeWidth = 2 * m; linia.color = Vizor.ZOLOTO; c.drawRoundRect(rect, 26 * m, 26 * m, linia)
        // папки и ✕
        val papki = listOf("") + p.papki()
        for ((i, pk) in papki.withIndex()) {
            val x = DjPult.SP_X0 + 16f + i * (DjPult.PAPKA_W + 12f)
            rect.set(p.x(x), p.y(220f), p.x(x + DjPult.PAPKA_W), p.y(292f))
            val akt = pk == p.spisokPapka
            zalivka.color = if (akt) Vizor.ZOLOTO else KNOPKA; c.drawRoundRect(rect, 18 * m, 18 * m, zalivka)
            zag.textAlign = Paint.Align.CENTER; zag.textSize = 15 * m; zag.color = if (akt) Vizor.GRAFIT else Vizor.LED
            val nm = p.nomerPapki(pk)
            val nadp = if (pk.isEmpty()) "ВСЕ" else obrezat(pk.uppercase(), zag, DjPult.PAPKA_W * m - 56 * m)
            c.drawText(nadp, rect.centerX() + (if (nm > 0) 10 * m else 0f), rect.centerY() + 6 * m, zag)
            if (nm > 0) {                                                       // 2.8.24: метка плейлиста — степень его цветом
                val w = zag.measureText(nadp)
                zag.textSize = 19 * m; zag.color = if (akt) Vizor.GRAFIT else MuzKatalog.cvet(nm)
                c.drawText(MuzKatalog.stepen(nm), rect.centerX() + 10 * m - w / 2 - 12 * m, rect.centerY() + 2 * m, zag)
                zag.textSize = 15 * m
            }
        }
        rect.set(p.x(DjPult.SP_X1 - DjPult.ZAKRYT_W - 16f), p.y(220f), p.x(DjPult.SP_X1 - 16f), p.y(292f))
        zalivka.color = KNOPKA; c.drawRoundRect(rect, 18 * m, 18 * m, zalivka)
        zag.textSize = 18 * m; zag.color = Vizor.LED
        c.drawText("ЗАКРЫТЬ", rect.centerX(), rect.centerY() + 7 * m, zag)
        txt.textAlign = Paint.Align.RIGHT; txt.textSize = 17 * m; txt.color = SERYJ
        c.drawText(if (p.spisokDlya >= DjPult.SPISOK_STUDIYA) "звук строки «${Presety.VIDY_IMENA[Presety.VIDY.getOrElse(p.spisokDlya - DjPult.SPISOK_STUDIYA) { "" }] ?: ""}»"
            else "на деку ${p.bukva(p.spisokDlya)}", p.x(DjPult.SP_X1 - DjPult.ZAKRYT_W - 32f), p.y(264f), txt)
        val v = p.vidnyeTreki()
        if (v.isEmpty()) {
            txt.textAlign = Paint.Align.CENTER; txt.textSize = 22 * m; txt.color = Vizor.LED
            c.drawText(p.spisokPusto.ifEmpty { "Треков нет." }, p.x(800f), p.y(470f), txt)
            return
        }
        c.save()
        c.clipRect(p.x(DjPult.SP_X0), p.y(DjPult.SP_VERH), p.x(DjPult.SP_X1), p.y(DjPult.SP_NIZ))
        val nachalo = (p.spisokSdvig / DjPult.STROKA).toInt()
        for (i in nachalo until minOf(v.size, nachalo + 8)) {
            val y = DjPult.SP_VERH + i * DjPult.STROKA - p.spisokSdvig
            rect.set(p.x(DjPult.SP_X0 + 16f), p.y(y + 6f), p.x(DjPult.SP_X1 - 16f), p.y(y + DjPult.STROKA - 6f))
            zalivka.color = if (i % 2 == 0) STROKA_1 else STROKA_2; c.drawRoundRect(rect, 14 * m, 14 * m, zalivka)
            txt.textAlign = Paint.Align.LEFT; txt.textSize = 26 * m; txt.color = Vizor.LED
            val metki = v[i].metki
            val imya = obrezat(v[i].nazvanie, txt, 1000 * m - metki.size * 26 * m)
            c.drawText(imya, p.x(DjPult.SP_X0 + 40f), p.y(y + 54f), txt)
            var mx = p.x(DjPult.SP_X0 + 40f) + txt.measureText(imya) + 4 * m           // 2.8.24: метки плейлистов — степенями
            zag.textAlign = Paint.Align.LEFT; zag.textSize = 22 * m
            for (nm in metki) {
                zag.color = MuzKatalog.cvet(nm)
                val st = MuzKatalog.stepen(nm)
                c.drawText(st, mx, p.y(y + 40f), zag)
                mx += zag.measureText(st) + 3 * m
            }
            txt.textAlign = Paint.Align.RIGHT; txt.textSize = 20 * m; txt.color = SERYJ
            c.drawText(v[i].pometka.ifEmpty { "${v[i].papka} · ${mmss(v[i].dlitMs)}" }, p.x(DjPult.SP_X1 - 40f), p.y(y + 52f), txt)
        }
        c.restore()
        val vsego = v.size * DjPult.STROKA; val okno = DjPult.SP_NIZ - DjPult.SP_VERH
        if (vsego > okno) {                                                   // полоса прокрутки
            val h0 = okno * okno / vsego; val y0 = DjPult.SP_VERH + (okno - h0) * p.spisokSdvig / (vsego - okno)
            rect.set(p.x(DjPult.SP_X1 - 12f), p.y(y0), p.x(DjPult.SP_X1 - 6f), p.y(y0 + h0))
            zalivka.color = Vizor.ZOLOTO; c.drawRoundRect(rect, 3 * m, 3 * m, zalivka)
        }
    }

    // ---- студия: сетка 8×16, темп ----
    private fun setka(c: Canvas, p: DjPult, m: Float) {
        val s = p.st
        val bezhit = s.igraet && s.uzorIgraet == s.uzor
        for (r in 0 until 8) {
            val melod = s.vidy[r] == "bas" || s.vidy[r] == "akkord"
            val tiho = s.vykl[r]
            for (k in 0 until 16) {
                val x = DjPult.kletkaX(k); val y = DjPult.SET_Y0 + r * DjPult.STR_SHAG
                rect.set(p.x(x), p.y(y), p.x(x + DjPult.KL_W), p.y(y + DjPult.KL_H))
                val v = s.setka[r][k].toInt()
                zalivka.color = when {
                    v > 0 && tiho -> TELO_SVET
                    v > 0 && melod -> if (v == 2) MELOD_AKCENT else MELOD
                    v == 2 -> Vizor.LED
                    v > 0 -> Vizor.ZOLOTO
                    k % 4 == 0 -> PLITKA_SVET
                    else -> KNOPKA
                }
                c.drawRoundRect(rect, 12 * m, 12 * m, zalivka)
                if (bezhit && k == s.shag) {
                    linia.strokeWidth = 3 * m; linia.color = Vizor.LED
                    c.drawRoundRect(rect, 12 * m, 12 * m, linia)
                }
            }
        }
        // номера долей над сеткой
        txt.textAlign = Paint.Align.CENTER; txt.textSize = 14 * m; txt.color = PODSKAZKA
        for (k in 0 until 16 step 4) c.drawText("${k / 4 + 1}", p.x(DjPult.kletkaX(k) + DjPult.KL_W / 2), p.y(DjPult.SET_Y0 - 8f), txt)
        // уровень студии — тонкая полоска над правой колонкой
        rect.set(p.x(1328f), p.y(199f), p.x(1328f + 248f * s.uroven.coerceIn(0f, 1f)), p.y(203f))
        zalivka.color = if (s.uroven > 0.88f) Vizor.VIZOR else Vizor.ZOLOTO; c.drawRoundRect(rect, 3 * m, 3 * m, zalivka)
    }

    private fun zvukStroki(c: Canvas, p: DjPult, e: DjPult.El, m: Float, cvet: Int) {
        val r = e.id.last() - '0'
        txt.textAlign = Paint.Align.LEFT; txt.textSize = 13 * m; txt.color = if (cvet == Vizor.GRAFIT) cvet else SERYJ
        c.drawText(Presety.VIDY_IMENA[p.st.vidy[r].ifEmpty { Presety.VIDY[r] }] ?: "", e.r.x + 14 * m, e.r.y + 26 * m, txt)
        txt.textSize = 18 * m; txt.color = cvet
        c.drawText(obrezat(p.st.imena[r].ifEmpty { "—" }, txt, e.r.w - 28 * m), e.r.x + 14 * m, e.r.y + 54 * m, txt)
    }

    private fun bpmKnopka(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val akt = e.id in p.nazhato
        rect.set(e.r.x, e.r.y, e.r.x + e.r.w, e.r.y + e.r.h)
        zalivka.color = if (akt) Vizor.ZOLOTO else KNOPKA; c.drawRoundRect(rect, 18 * m, 18 * m, zalivka)
        linia.strokeWidth = (if (p.navedeno == e.id) 3f else 1.5f) * m; linia.color = if (p.navedeno == e.id) Vizor.ZOLOTO else KANT
        c.drawRoundRect(rect, 18 * m, 18 * m, linia)
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 34 * m; zag.color = if (akt) Vizor.GRAFIT else Vizor.LED
        c.drawText(e.nadpis, e.r.cx, e.r.cy + 12 * m, zag)
        if (e.id == "bpm_m") {                                           // темп между «−» и «+»
            zag.textSize = 34 * m; zag.color = Vizor.LED
            c.drawText("${p.st.bpm}", p.x(1452f), p.y(356f), zag)
            txt.textAlign = Paint.Align.CENTER; txt.textSize = 13 * m; txt.color = SERYJ
            c.drawText("BPM", p.x(1452f), p.y(380f), txt)
        }
    }

    private fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    /** «ЗАПИСЬ»: красная точка; идёт — время, громкость полоской, «СТОП»; только что сохранено — «СОХРАНЕНО». */
    private fun zapis(c: Canvas, p: DjPult, e: DjPult.El, m: Float) {
        val cx = e.r.cx
        zag.textAlign = Paint.Align.CENTER; txt.textAlign = Paint.Align.CENTER
        if (p.zapisIdet) {
            zalivka.color = Vizor.LED
            rect.set(cx - 10 * m, e.r.y + 14 * m, cx + 10 * m, e.r.y + 34 * m)
            c.drawRoundRect(rect, 3 * m, 3 * m, zalivka)                                  // ■ — «нажми, чтобы кончить»
            zag.textSize = 22 * m; zag.color = Vizor.LED
            c.drawText(DjZapis.Miks.vremya(p.zapisSek), cx, e.r.y + 64 * m, zag)
            val shir = e.r.w - 32 * m
            rect.set(e.r.x + 16 * m, e.r.y + e.r.h - 20 * m, e.r.x + 16 * m + shir, e.r.y + e.r.h - 13 * m)
            zalivka.color = 0x55000000; c.drawRoundRect(rect, 4 * m, 4 * m, zalivka)
            rect.right = rect.left + shir * p.zapisUroven.coerceIn(0f, 1f)
            zalivka.color = Vizor.LED; c.drawRoundRect(rect, 4 * m, 4 * m, zalivka)
            return
        }
        val nedavno = System.currentTimeMillis() - p.zapisSohranenMs < 5000
        zalivka.color = if (nedavno) Vizor.ZOLOTO else Vizor.VIZOR
        c.drawCircle(cx, e.r.y + 32 * m, 14 * m, zalivka)
        zag.textSize = (if (nedavno || p.zapisOshibka != null) 13f else 18f) * m; zag.color = Vizor.LED
        c.drawText(when { p.zapisOshibka != null -> "ОШИБКА"; nedavno -> "СОХРАНЕНО"; else -> e.nadpis }, cx, e.r.y + 76 * m, zag)
        if (nedavno) {
            txt.textSize = 13 * m; txt.color = SERYJ
            c.drawText("Музыка/Plus", cx, e.r.y + 94 * m, txt)
        }
    }

    /** Значки транспорта — векторами. */
    private fun znachok(c: Canvas, e: DjPult.El, cvet: Int, igraet: Boolean, m: Float) {
        zalivka.color = cvet
        val cx = e.r.cx; val cy = e.r.cy; val s = e.r.w * 0.16f
        path.reset()
        when (if (e.id.startsWith("pusk") || e.id.startsWith("vpusk")) "pusk" else e.id) {
            "pusk" -> if (igraet) {
                rect.set(cx - s * 0.95f, cy - s * 1.05f, cx - s * 0.3f, cy + s * 1.05f); c.drawRoundRect(rect, 3 * m, 3 * m, zalivka)
                rect.set(cx + s * 0.3f, cy - s * 1.05f, cx + s * 0.95f, cy + s * 1.05f); c.drawRoundRect(rect, 3 * m, 3 * m, zalivka)
                return
            } else { path.moveTo(cx - s * 0.7f, cy - s * 1.1f); path.lineTo(cx + s * 1.1f, cy); path.lineTo(cx - s * 0.7f, cy + s * 1.1f) }
            "pred" -> {
                rect.set(cx - s * 1.2f, cy - s, cx - s * 0.85f, cy + s); c.drawRect(rect, zalivka)
                path.moveTo(cx + s, cy - s); path.lineTo(cx - s * 0.7f, cy); path.lineTo(cx + s, cy + s)
            }
            "sled" -> {
                rect.set(cx + s * 0.85f, cy - s, cx + s * 1.2f, cy + s); c.drawRect(rect, zalivka)
                path.moveTo(cx - s, cy - s); path.lineTo(cx + s * 0.7f, cy); path.lineTo(cx - s, cy + s)
            }
            else -> {                                        // ‹ ›
                val z = if (e.id == "pl_pred") 1f else -1f
                linia.color = cvet; linia.strokeWidth = 5 * m
                path.moveTo(cx + z * s * 0.5f, cy - s); path.lineTo(cx - z * s * 0.5f, cy); path.lineTo(cx + z * s * 0.5f, cy + s)
                c.drawPath(path, linia)
                return
            }
        }
        path.close()
        c.drawPath(path, zalivka)
    }

    private fun zaglushka(c: Canvas, w: Float, h: Float, m: Float, t1: String, t2: String) {
        zalivka.color = 0xD90E1014.toInt(); c.drawRect(0f, 0f, w, h, zalivka)
        zag.textAlign = Paint.Align.CENTER; zag.textSize = 38 * m; zag.color = Vizor.ZOLOTO
        c.drawText(t1, w / 2, h / 2 - 10 * m, zag)
        txt.textAlign = Paint.Align.CENTER; txt.textSize = 24 * m; txt.color = Vizor.LED
        c.drawText(t2, w / 2, h / 2 + 34 * m, txt)
    }

    /** Дуга ломаной (drawArc есть не везде): от a0 до a1 градусов, 0 — вправо, по часовой. */
    private fun duga(c: Canvas, cx: Float, cy: Float, r: Float, a0: Float, a1: Float) {
        path.reset()
        val n = maxOf(2, ((a1 - a0) / 3f).toInt())
        for (i in 0..n) {
            val a = Math.toRadians((a0 + (a1 - a0) * i / n).toDouble())
            val x = cx + r * cos(a).toFloat(); val y = cy + r * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        c.drawPath(path, linia)
    }

    /** Градиент — непрозрачной кистью: прозрачность прошлого цвета кисти иначе гасит и градиент. */
    private fun gradient(s: Shader) { zalivka.color = 0xFFFFFFFF.toInt(); zalivka.shader = s }

    private fun obrezat(t: String, p: Paint, shir: Float): String {
        if (p.measureText(t) <= shir) return t
        var s = t
        while (s.length > 1 && p.measureText("$s…") > shir) s = s.dropLast(1)
        return "$s…"
    }

    companion object {
        const val FON_VERH = 0xFF141821.toInt()
        const val FON_NIZ = 0xFF0B0D11.toInt()
        const val KARTA = 0xFF161A21.toInt()
        const val SHTORKA = 0xFF1C212A.toInt()
        const val KANT = 0xFF2A2F3A.toInt()
        const val PAZ = 0xFF252A34.toInt()
        const val SERYJ = 0xFF8B93A1.toInt()
        const val KNOPKA = 0xFF1C2029.toInt()
        const val TELO_SVET = 0xFF333948.toInt()
        const val TELO_AKT = 0xFF4A4127.toInt()
        const val TELO_TEN = 0xFF15181E.toInt()
        const val KOLPAK_SVET = 0xFFEEF2F7.toInt()
        const val KOLPAK_TEN = 0xFFB9C0CB.toInt()
        const val PLITKA_SVET = 0xFF22262F.toInt()
        const val PLITKA_TEN = 0xFF181B22.toInt()
        const val ZOLOTO_TUSKLO = 0x66F2C230
        const val ZOLOTO_GLUBOKO = 0xFFB8891A.toInt()
        const val ZOLOTO_NAZHAT = 0xFFD9A520.toInt()
        const val PODSKAZKA = 0xFF5D6470.toInt()
        const val SPEKTR_POLOS = 40
        const val FIOLET_KANT = 0xFF6D4BD1.toInt()
        /** Карточки групп (сетка 1600×900): плеер, звук, громкость, пэды. */
        val KARTOCHKI_DEKI = listOf(floatArrayOf(24f, 204f, 640f, 816f), floatArrayOf(652f, 204f, 948f, 816f),
            floatArrayOf(960f, 204f, 1576f, 816f))
        /** 2.8.26 вкладка FX: половина деки A и половина деки B. */
        val KARTOCHKI_FX = listOf(floatArrayOf(24f, 204f, 784f, 816f), floatArrayOf(816f, 204f, 1576f, 816f))
        const val POLOSA_FON = 0xFF10131A.toInt()
        const val VOLNA = 0xFF6B7280.toInt()
        const val UHO_ZALIVKA = 0xFF4A3A8A.toInt()
        const val STROKA_1 = 0xFF1B1F27.toInt()
        /** Студия: бас и аккорд — фиолетовые (ноты лада), ударные — золото; карточки: строки+сетка, управление. */
        const val MELOD = 0xFF7A5CE0.toInt()
        const val MELOD_AKCENT = 0xFFB9A6FF.toInt()
        /** 2.8.32 дирижёр: студии, правая колонка, сцены. */
        /** 2.8.35 НАПЕВ: выбор (что, чем, сколько) слева, ЗАПИСЬ справа, итог и его кнопки внизу. */
        val KARTOCHKI_NAPEV = listOf(floatArrayOf(16f, 124f, 1240f, 504f), floatArrayOf(1244f, 124f, 1584f, 504f), floatArrayOf(16f, 540f, 1584f, 752f))
        val KARTOCHKI_DIR = listOf(floatArrayOf(16f, 124f, 1384f, 712f), floatArrayOf(1388f, 124f, 1584f, 596f), floatArrayOf(16f, 716f, 1384f, 812f))
        val KARTOCHKI_STUDIYA = listOf(floatArrayOf(16f, 196f, 1316f, 828f), floatArrayOf(1320f, 196f, 1584f, 828f))
        const val STROKA_2 = 0xFF171A21.toInt()
        val KARTOCHKI = listOf(floatArrayOf(24f, 204f, 456f, 816f), floatArrayOf(464f, 204f, 988f, 816f),
            floatArrayOf(996f, 204f, 1232f, 816f), floatArrayOf(1240f, 204f, 1588f, 816f))
    }
}
