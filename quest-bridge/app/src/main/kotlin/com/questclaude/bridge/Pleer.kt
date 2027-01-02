package com.questclaude.bridge

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject

/**
 * Шторка мини-плеера (2.5.7, Александр 17.10): «назад / вперёд», громкость ползунком, плейлисты, треки
 * активного плейлиста, стоп и «сейчас играет» с автором. Рисует то, что прислал плеер muzyka
 * (Hub.fon.pult), и кладёт ему команды — те же, что голосом; голосовое управление остаётся.
 * 2.8.24 (Александр 02.12): полоска трека — перемотка пальцем (muzyka poz), скорость «− 1× +» (muzyka skorost, высота
 * та же), список «как файлы»: «📁 ПАПКИ» — плейлисты папками (внутри — треки), «☰ ВСЕ» — все треки, у каждого метки
 * плейлистов степенями (¹ ² ³ — номер и цвет плейлиста, как в строке плейлистов) и строка: длина · автор (лицензия).
 */
class Pleer(private val ctx: Context) {
    private val ui = Handler(Looper.getMainLooper())
    private var otkryta = false
    private var bylSpisok = ""
    private var bylPleylisty = ""
    private var tyanu = false
    private var igraet = false

    private val seychas = TextView(ctx).apply { textSize = 18f }
    private val pusk = knopka("▶") { muzykaPusk() }
    private val gromkost = SeekBar(ctx).apply {
        max = 100
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, ot: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar) { tyanu = true }
            override fun onStopTrackingTouch(s: SeekBar) { tyanu = false; komanda("gromkost", s.progress.toString()) }
        })
    }
    private var seychasTrek = ""
    // 2.8.24: полоска трека и скорость
    private var tyanuPoz = false
    private val vremya = TextView(ctx).apply { textSize = 14f; text = "—" }
    private val poz = SeekBar(ctx).apply {
        max = 1000
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, ot: Boolean) {
                if (ot) dlit?.let { vremya.text = "${MuzKatalog.mmss(it * p / 1000.0)} / ${MuzKatalog.mmss(it)}" }
            }
            override fun onStartTrackingTouch(s: SeekBar) { tyanuPoz = true }
            override fun onStopTrackingTouch(s: SeekBar) {
                tyanuPoz = false
                dlit?.let { komanda("poz", (it * s.progress / 1000.0).toInt().toString()) }
            }
        })
    }
    private var dlit: Double? = null
    private val skorost = TextView(ctx).apply { textSize = 16f; text = "1×"; setPadding(24, 0, 24, 0) }
    // 2.8.24: список «как файлы» — папки (плейлисты) или все с метками
    private var vid = "vse"                         // "vse" | "papki"
    private var papka: String? = null               // открытая папка в виде «папки»
    private val vidVse = knopka("☰ ВСЕ ¹²³") { vid = "vse"; papka = null; bylSpisok = ""; obnovit() }
    private val vidPapki = knopka("📁 ПАПКИ") { vid = "papki"; papka = null; bylSpisok = ""; obnovit() }
    private val udalitKnopka = knopka("🗑 удалить этот трек") { if (seychasTrek.isNotEmpty()) udalit(seychasTrek) }
    private val pleylisty = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private val treki = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val panel = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(0, 10, 0, 20)
        // 2.8.21: DJ-пульт — своё окно (DjOkno), пальцами
        addView(knopka("🎛 DJ-ПУЛЬТ — открыть окно") {
            ctx.startActivity(android.content.Intent(ctx, DjOkno::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        addView(seychas)
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(knopka("⏮ назад") { komanda("pred") })
            addView(pusk)
            addView(knopka("вперёд ⏭") { komanda("sled") })
        })
        addView(vremya)                                   // 2.8.24: перемотка
        addView(poz)
        addView(HorizontalScrollView(ctx).apply { addView(LinearLayout(ctx).apply {   // 2.8.24: скорость (высота та же)
            orientation = LinearLayout.HORIZONTAL                                     // 2.8.42: в узком окне ряд листается вбок
            addView(TextView(ctx).apply { text = "Скорость"; textSize = 15f; setPadding(0, 0, 16, 0) })
            addView(knopka("−") { komanda("skorost", "-") })
            addView(skorost)
            addView(knopka("+") { komanda("skorost", "+") })
            addView(knopka("1×") { komanda("skorost", "1") })
        }) })
        addView(udalitKnopka)
        addView(TextView(ctx).apply { text = "Громкость музыки"; textSize = 15f })
        addView(gromkost)
        addView(TextView(ctx).apply { text = "Плейлисты"; textSize = 15f })
        addView(HorizontalScrollView(ctx).apply { addView(pleylisty) })
        addView(TextView(ctx).apply { text = "Треки (нажми — заиграет, держи — удалить)"; textSize = 15f })
        addView(LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; addView(vidVse); addView(vidPapki) })
        addView(treki)
    }
    private val zagolovok = knopka("🎵 МУЗЫКА ▸") { otkryt(!otkryta) }

    /** Кнопка-шторка и сама шторка — в главный экран. */
    fun vstavit(kuda: LinearLayout) {
        kuda.addView(zagolovok)
        kuda.addView(panel)
    }

    private fun otkryt(da: Boolean) {
        otkryta = da
        panel.visibility = if (da) View.VISIBLE else View.GONE
        zagolovok.text = if (da) "🎵 МУЗЫКА ▾" else "🎵 МУЗЫКА ▸"
        if (da) obnovit()
    }

    private val tik = object : Runnable {
        override fun run() {
            if (!otkryta) return
            obnovit()
        }
    }

    /** 2.8.24: пока открыта — раз в 0,5 с (полоска трека движется), список перерисовывается только при перемене. */
    private fun obnovit() {
        ui.removeCallbacks(tik)
        narisovat(Hub.fon)
        if (otkryta) ui.postDelayed(tik, 500)
    }

    private fun narisovat(f: Fon?) {
        if (f == null) { seychas.text = "Музыка: мост ещё не запущен («ВСЁ СРАЗУ» или уши)."; return }
        // 2.8.29: музыка — дека A пульта (Fon.muzykaSostoyanie): ▶ здесь, на МИКШЕРЕ и на деке A — одна кнопка
        val j = try { JSONObject(f.muzykaSostoyanie()) } catch (e: Exception) { return }
        igraet = j.optBoolean("igraet")
        val trek = j.optString("trek")
        val avtor = j.optString("avtor")
        seychasTrek = if (igraet) trek else ""
        udalitKnopka.visibility = if (seychasTrek.isNotEmpty()) View.VISIBLE else View.GONE
        seychas.text = when {
            igraet && trek.isNotEmpty() -> "▶ $trek — $avtor"
            igraet -> "▶ включаю…"
            trek.isNotEmpty() -> "⏸ пауза: $trek — дека A"
            j.optBoolean("vkl") -> "Включена, пауза: ${j.optString("prichina").ifEmpty { "ждёт" }}"
            else -> "Музыка выключена"
        }
        pusk.text = if (igraet) "⏸ пауза" else "▶ играть"
        if (!tyanu) gromkost.progress = j.optInt("vol", gromkost.progress)
        // 2.8.24: полоска трека и скорость
        val mp = Hub.fon?.muzPoz()
        dlit = mp?.second
        poz.isEnabled = mp != null
        if (!tyanuPoz) {
            poz.progress = if (mp != null) (mp.first / mp.second * 1000).toInt() else 0
            vremya.text = if (mp != null) "${MuzKatalog.mmss(mp.first)} / ${MuzKatalog.mmss(mp.second)}" else
                if (igraet) "перемотка — с muzyka 02.12 (обнови скрипты)" else "—"
        }
        skorost.text = MuzKatalog.skorostStr(j.optDouble("skorost", 1.0))
        val kat = Hub.fon?.katalog
        val akt = j.optString("aktivnyy")
        val pl = j.optJSONArray("pleylisty")
        val plSpisok = (0 until (pl?.length() ?: 0)).map { pl!!.optString(it) }
        if ("$akt|$plSpisok|${kat?.pleylisty}" != bylPleylisty) {
            bylPleylisty = "$akt|$plSpisok|${kat?.pleylisty}"
            pleylisty.removeAllViews()
            pleylisty.addView(knopka(if (akt.isEmpty()) "• все" else "все") { komanda("vse") })
            for (n in plSpisok) pleylisty.addView(knopka("") { komanda("pleylist", n) }.apply {
                text = s { if (n == akt) append("• "); metka(this, kat?.nomer(n) ?: 0); append(" "); append(n) }
            })
        }
        val tr = j.optJSONArray("treki")
        val aktivnye = (0 until (tr?.length() ?: 0)).map { tr!!.optString(it) }
        val klyuch = "$trek|$aktivnye|$vid|$papka|${kat?.treki?.size}|${kat?.pleylisty}"
        if (klyuch != bylSpisok) {
            bylSpisok = klyuch
            vidVse.text = if (vid == "vse") "• ☰ ВСЕ ¹²³" else "☰ ВСЕ ¹²³"
            vidPapki.text = if (vid == "papki") "• 📁 ПАПКИ" else "📁 ПАПКИ"
            treki.removeAllViews()
            if (kat == null) {                                         // старый плеер — как было
                for (n in aktivnye.take(150)) treki.addView(strokaTreka(n, trek, null))
            } else if (vid == "papki" && papka == null) {
                for (n in kat.pleylisty) treki.addView(knopka("") { papka = n; bylSpisok = ""; obnovit() }.apply {
                    text = s { append("📁 "); metka(this, kat.nomer(n)); append(" $n  "); seryj(this, "${kat.vPapke(n).size}") }
                })
                val bez = kat.vPapke(MuzKatalog.BEZ).size
                if (bez > 0) treki.addView(knopka("📁 без плейлиста  $bez") { papka = MuzKatalog.BEZ; bylSpisok = ""; obnovit() })
            } else {
                if (vid == "papki") treki.addView(knopka("← папки  ·  ${if (papka == MuzKatalog.BEZ) "без плейлиста" else papka}") {
                    papka = null; bylSpisok = ""; obnovit() })
                for (t in kat.vPapke(if (vid == "papki") papka.orEmpty() else "").take(300)) treki.addView(strokaTreka(t.imya, trek, kat))
            }
        }
    }

    /** Строка трека: имя, метки-степени цветом плейлистов, ниже мелко — длина · автор (лицензия). */
    private fun strokaTreka(n: String, igraetTrek: String, kat: MuzKatalog?) = knopka("") { komanda("vkl", n) }.apply {
        text = s {
            if (n == igraetTrek) append("▶ ")
            val a = length; append(n); setSpan(StyleSpan(Typeface.BOLD), a, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            kat?.nomera(n)?.forEach { metka(this, it) }
            kat?.info(n)?.takeIf { it.isNotEmpty() }?.let { append("\n"); seryj(this, it) }
        }
        gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
        setOnLongClickListener { udalit(n); true }
    }

    private fun s(f: SpannableStringBuilder.() -> Unit) = SpannableStringBuilder().apply(f)

    /** Метка плейлиста — степень его номера, его цветом. */
    private fun metka(b: SpannableStringBuilder, nomer: Int) {
        if (nomer <= 0) return
        val a = b.length; b.append(MuzKatalog.stepen(nomer))
        b.setSpan(ForegroundColorSpan(MuzKatalog.cvet(nomer)), a, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        b.setSpan(StyleSpan(Typeface.BOLD), a, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun seryj(b: SpannableStringBuilder, t: String) {
        val a = b.length; b.append(t)
        b.setSpan(ForegroundColorSpan(0xFF8B93A1.toInt()), a, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        b.setSpan(RelativeSizeSpan(0.8f), a, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Удалить трек — только после «да» с его названием (17.10 удалился не тот). */
    private fun udalit(trek: String) {
        android.app.AlertDialog.Builder(ctx)
            .setTitle("Удалить трек?")
            .setMessage("«$trek» уйдёт из папки и из всех плейлистов.")
            .setPositiveButton("Удалить") { _, _ -> komanda("udalit", trek) }
            .setNegativeButton("Нет", null)
            .show()
    }

    /** 2.8.28: ▶/⏸ — по намерению (PleerPult.pusk): пока плеер не ответил, второе нажатие — «стоп», а не «vkl» снова. */
    private fun muzykaPusk() = komanda("pusk")                          // 2.8.29: ▶/⏸ деки A

    /** 2.8.29: команды музыки — деке A (Fon.komandaMuzyki), сразу, без ожидания плеера в Ubuntu. */
    private fun komanda(k: String, a: String = "") {
        val f = Hub.fon
        if (f == null) { seychas.text = "Музыка: мост ещё не запущен."; return }
        Thread { f.komandaMuzyki(k, a); ui.post { if (otkryta) obnovit() } }.start()   // список треков — запрос к MediaStore
    }

    private fun knopka(t: String, action: () -> Unit) = Button(ctx).apply {
        text = t
        isAllCaps = false
        setOnClickListener { action() }
    }
}
