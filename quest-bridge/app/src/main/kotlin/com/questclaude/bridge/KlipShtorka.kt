package com.questclaude.bridge

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

/**
 * Шторка клипов (2.8.13, Александр 24.11: «сделай шторку с галочками вкл/выкл» — одним нажатием вернуться к тому,
 * что было, и обратно). «🎬 КЛИПЫ ▸» — под ней кнопка слова клипа (2.8.17, KlipSlovo; 2.8.19 — обе команды / только одна),
 * длина клипа по голосу и «🔕 тихо» (2.8.19, KlipNastroyki)
 * и три галочки KlipNastroyki: высокое качество, чистая игра из Моста 3, камера телефона. Во время эфира галочка
 * качества действует сразу (круг клипа начинается заново), иначе — со следующего эфира. То же голосом: `efir klip kachestvo|most3|kamera vkl|vykl`.
 */
class KlipShtorka(private val ctx: Context, private val soobshchit: (String) -> Unit) {
    private var otkryta = false
    private var stavlyu = false                       // галочки ставит код — не применять
    private val zagolovok = Button(ctx).apply { textSize = 20f; setOnClickListener { otkryt(!otkryta) } }

    private fun galka(t: String, d: (Boolean) -> Unit) = CheckBox(ctx).apply {
        textSize = 18f; text = t
        setOnCheckedChangeListener { _, v -> if (!stavlyu) d(v) }
    }

    private val kachestvo = galka("Клип шлема в высоком качестве: 1080p, 60 к/с, 20 Мбит/с, со всем оформлением и окном " +
        "камеры (выкл — как было: копия эфира, 6 Мбит/с, 30 к/с)") { v -> pomenyat { KlipNastroyki.postavit(kachestvo = v) } }
    private val most3 = galka("Чистая игра из Моста 3: 16 Мбит/с, 60 к/с, без оформления") { v ->
        pomenyat { KlipNastroyki.postavit(most3 = v) } }
    private val kamera = galka("Камера телефона (как пришла с телефона)") { v -> pomenyat { KlipNastroyki.postavit(kamera = v) } }
    private val podskazka = TextView(ctx).apply { textSize = 15f }
    // 2.8.17 (Александр 26.11): кнопка — каким словом звать клип; 2.8.19: по умолчанию обе команды, по кругу:
    // обе → только «кс-кс-кс» → только «клип клип клип»
    private val slovo = Button(ctx).apply {
        textSize = 18f; isAllCaps = false
        setOnClickListener {
            KlipSlovo.pereklyuchit()
            narisovat()
            soobshchit("Клип теперь — «${KlipSlovo.fraza()}».")
        }
    }
    // 2.8.19 (Александр 30.11): длина клипа по голосу — по кругу 1 / 2,5 / 3,5 / 5 мин
    private val dlina = Button(ctx).apply {
        textSize = 18f; isAllCaps = false
        setOnClickListener {
            KlipNastroyki.dalsheDlina()
            narisovat()
            soobshchit("Клип по голосу — ${KlipNastroyki.dlinaSlovami()}.")
        }
    }
    // 2.8.19: тихие клипы — голос не говорит, что клип сохранён (сигнал есть; ошибку скажет)
    private val tiho = galka("🔕 Тихо: голос не говорит, что клип сохранён (сигнал остаётся, об ошибке скажет)") { v ->
        KlipNastroyki.uprDop(mapOf("tiho" to if (v) "1" else "0")); narisovat() }
    private val chtoSohranyaet = TextView(ctx).apply { textSize = 15f }

    private val panel = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(20, 10, 0, 20)
        addView(slovo)
        addView(dlina)
        addView(tiho)
        addView(chtoSohranyaet)
        addView(kachestvo); addView(most3); addView(kamera)
        addView(podskazka)
    }

    private fun pomenyat(d: () -> Boolean) {
        if (!d()) return
        narisovat()
        val f = Hub.klipPrimenit
        if (f == null) { podskazka.text = "Запомнил. Подействует с захватом и эфиром."; return }
        thread(isDaemon = true) {
            val o = try { f() } catch (e: Exception) { "не вышло: ${e.message}" }
            soobshchit("Клипы: $o.")
            podskazka.post { podskazka.text = "Применено: $o." }
        }
    }

    fun vstavit(kuda: LinearLayout) {
        kuda.addView(zagolovok)
        kuda.addView(panel)
        narisovat()
    }

    private fun otkryt(da: Boolean) {
        otkryta = da
        panel.visibility = if (da) View.VISIBLE else View.GONE
        narisovat()
    }

    fun narisovat() {
        val chto = listOfNotNull(if (KlipNastroyki.kachestvo) "шлем HQ" else "шлем (копия эфира)",
            if (KlipNastroyki.most3) "игра Моста 3" else null, if (KlipNastroyki.kamera) "камера" else null)
        zagolovok.text = "🎬 КЛИПЫ ${KlipSlovo.korotko()}, ${KlipNastroyki.dlinaSlovami()}${if (KlipNastroyki.tiho) ", 🔕" else ""}: " +
            chto.joinToString(" + ") + (if (otkryta) " ▾" else " ▸")
        slovo.text = "🗣 Слово клипа: «${KlipSlovo.fraza()}» — нажми, будет «${KlipSlovo.fraza(KlipSlovo.sleduyushchee())}»"
        val sled = KlipNastroyki.DLINY.firstOrNull { it > KlipNastroyki.sek } ?: KlipNastroyki.DLINY.first()
        dlina.text = "⏱ Длина клипа: ${KlipNastroyki.dlinaSlovami()} — нажми, будет ${KlipNastroyki.dlinaSlovami(sled)}"
        chtoSohranyaet.text = "Что сохраняет «${KlipSlovo.fraza()}» (галочки):"
        stavlyu = true
        kachestvo.isChecked = KlipNastroyki.kachestvo
        most3.isChecked = KlipNastroyki.most3
        kamera.isChecked = KlipNastroyki.kamera
        tiho.isChecked = KlipNastroyki.tiho
        stavlyu = false
    }
}
