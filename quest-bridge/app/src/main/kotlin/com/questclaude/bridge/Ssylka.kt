package com.questclaude.bridge

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Полная ссылка в окне моста с кнопкой «КОПИРОВАТЬ» (2.8.31, Александр 14.12: «plus.local, скорее всего, не
 * откроется — пусть будет полная ссылка, и рядом кнопка скопировать: печатать адрес руками на телефоне неудобно,
 * а с кнопкой перешлю сообщением»). Адрес — по IP шлема в Wi-Fi, обновляется раз в секунду (Wi-Fi сменился — новый).
 * Секретов в этих ссылках нет: страница эфира — только чтение, клипы — постоянный адрес без ключа (ключ на 15 минут
 * страница подставляет сама, пока клипы открыты).
 */
class Ssylka(
    private val a: Activity,
    zagolovok: String,
    private val adres: () -> String?,
    private val podpis: () -> String,
    /** Что писать, когда ссылки нет. */
    private val net: String = "шлем не в Wi-Fi — ссылки нет",
    /** Как показывать на экране (ссылка гостя — без ключа: окно моста бывает в эфире); копируется — полная. */
    private val pokaz: (String) -> String = { it },
) {
    private val url = TextView(a).apply { textSize = 22f; setTypeface(typeface, Typeface.BOLD); setTextIsSelectable(true) }
    private val pod = TextView(a).apply { textSize = 16f }
    private val knopka = Button(a).apply { text = KOPIROVAT; setOnClickListener { kopirovat() } }
    private val ui = Handler(Looper.getMainLooper())
    private val zag = TextView(a).apply { textSize = 18f; text = zagolovok }

    fun vstavit(v: LinearLayout) {
        v.addView(zag)
        v.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(url, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(knopka)
        })
        v.addView(pod)
        obnovit()
    }

    /** Раз в секунду из окна: адрес (IP мог смениться) и подпись. */
    fun obnovit() {
        val s = adres()
        url.text = s?.let(pokaz) ?: net
        knopka.isEnabled = s != null
        pod.text = podpis()
    }

    private fun kopirovat() {
        val s = adres() ?: return
        try {
            a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ссылка", s))
            knopka.text = "СКОПИРОВАНО ✓"
        } catch (e: Exception) {
            knopka.text = "НЕ ВЫШЛО"
        }
        ui.removeCallbacksAndMessages(null)
        ui.postDelayed({ knopka.text = KOPIROVAT }, 2500)
    }

    companion object {
        const val KOPIROVAT = "КОПИРОВАТЬ"
    }
}

/** Тексты ссылок — обычная JVM (SsylkaTest). */
object Ssylki {
    /** Страница эфира для источника «Ссылка» в TikTok LIVE Studio. */
    fun tiktok(ip: String?): String? = LiveStranica.ssylka(ip)

    /** Постоянный адрес клипов для айфона (без ключа; работает, пока клипы открыты). */
    fun klipy(ip: String?): String? = ip?.let { "http://$it:${KameraStranica.PORT}/klipy" }

    fun podpisTiktok(efirIdyot: Boolean, smotryat: Int): String =
        if (!efirIdyot) "Вставь в Live Studio: источник «Ссылка». Эфир не идёт — картинка появится сама, когда начнёшь эфир."
        else "Эфир идёт · смотрят по ссылке: $smotryat" + if (smotryat == 0) " (Live Studio ещё не подключилась)" else ""

    /** 2.8.31 (Александр 14.12: «кнопка копировать ссылки для гостя — пригласить прямо из Моста 2»): ссылка гостя с ключом. */
    fun gost(adres: String?): String? = adres

    /** На экране — без ключа (секрет не в кадр): «https://….trycloudflare.com/#k=••••». */
    fun bezKlyucha(s: String): String = if ('#' in s) s.substringBefore('#') + "#k=••••" else s

    fun podpisGost(est: Boolean, vpuskAvto: Boolean): String =
        if (!est) "Нажми «ОТКРЫТЬ ВХОД ДЛЯ ГОСТЕЙ» выше (или скажи «плюс, гости») — ссылка появится здесь."
        else "Скопируй и перешли гостю сообщением. Ключ на экране скрыт." +
            if (vpuskAvto) " Входят сами." else " Впускаешь ты — кнопкой «ВПУСТИТЬ ГОСТЕЙ» (или модератор)."

    fun podpisKlipy(otkryty: Boolean): String =
        if (otkryty) "Клипы открыты — ссылка работает. Без ключа: можно переслать сообщением."
        else "Откроется, когда откроешь клипы (кнопка «КЛИПЫ» или клип голосом). Без ключа: можно переслать сообщением."
}
