package com.questclaude.bridge

import java.io.File

/**
 * 2.8.36 (Александр 19.12): режим «наедине» и голос Плюса вкл/выкл. Обычная JVM — тестируется на столе.
 *
 *  «Наедине» включён: после «плюс плюс» голос Александра уходит из эфира (и из гостей, субтитров, записи пульта),
 *  пока фраза не кончилась («копи-копи», пауза, предел). Задержки в эфире нет: микрофон не задерживаем, а глушим —
 *  первое слово («плюс плюс») может проскочить, это Александр принял. Ответы Плюса в этом режиме — только в ухо.
 *  Страховка: фраза не кончилась за предел фразы + 10 с — микрофон возвращается сам.
 *
 *  Голос Плюса выкл — Плюс молчит в шлеме и в эфире в любом режиме (голос соведущей и телефона — свои).
 */
class Naedine(private val fayl: File? = null) {
    @Volatile var vkl = false
        private set
    @Volatile var golosPlusa = true
        private set
    /** До когда микрофон убран из эфира (часы, мс); 0 — в эфире. */
    @Volatile private var tihoDo = 0L
    /** Громкость микрофона в эфире сейчас (0…1) — плавно, без щелчка. Трогает только поток микрофона. */
    private var gain = 1f

    init { zagruzit() }

    fun tiho(nowMs: Long = System.currentTimeMillis()) = tihoDo > nowMs

    /** Вызов «плюс плюс» (не «дослух» без вызова): в «наедине» — микрофон из эфира. true — убрали. */
    fun nachalo(maxSec: Float, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!vkl) return false
        tihoDo = nowMs + ((maxSec + ZAPAS_SEK) * 1000).toLong()
        return true
    }

    /** Фраза кончилась (отправлена, пустая, команда, уши выключились) — микрофон снова в эфире. */
    fun konec() { tihoDo = 0L }

    /** Кусок микрофона (16 кГц моно) для эфира и всех, кто его слышит. Не глушим — тот же массив (без копии). */
    fun efir(c: ShortArray, n: Int, nowMs: Long = System.currentTimeMillis()): ShortArray {
        val cel = if (tiho(nowMs)) 0f else 1f
        if (gain == 1f && cel == 1f) return c
        val out = ShortArray(n)
        if (gain == 0f && cel == 0f) return out
        for (i in 0 until n) {
            gain = if (cel > gain) minOf(cel, gain + SHAG) else maxOf(cel, gain - SHAG)
            out[i] = (c[i] * gain).toInt().toShort()
        }
        return out
    }

    /** Режим, которым мост играет голос (/say). Соведущая — как просили; Плюс в «наедине» — только в ухо. */
    fun rezhim(mode: String, kto: String?): String =
        if (kto == "ved" || kto == "perevod" || !vkl) mode else if (mode in setOf("vsluh", "oba", "efir")) "uho" else mode

    /** Голос Плюса выключен — мост не играет (запасной замок: голос Плюса сам смотрит /say/status). Перевод соведущей —
     *  своей кнопкой (2.8.42, EfirYazyk). */
    fun molchat(kto: String?) = !golosPlusa && kto != "ved" && kto != "perevod"

    /** /ear/naedine?v=…, /say/golos?v=…: 1|0|pereklyuchit; что не прислали — не трогаем. Ответ — json(). */
    fun upr(naedine: String?, golos: String?): String {
        fun znach(s: String?, bylo: Boolean) = when (s) { "1", "vkl", "da" -> true; "0", "vykl", "net" -> false
            "pereklyuchit" -> !bylo; else -> null }
        ustanovit(znach(naedine, vkl), znach(golos, golosPlusa))
        return json()
    }

    fun ustanovit(naedine: Boolean? = null, golos: Boolean? = null) {
        if (naedine != null) { vkl = naedine; if (!naedine) tihoDo = 0L }
        if (golos != null) golosPlusa = golos
        if (naedine != null || golos != null) sohranit()
    }

    fun json(nowMs: Long = System.currentTimeMillis()) =
        "{\"naedine\":$vkl,\"golos_plusa\":$golosPlusa,\"mikrofon_v_efire\":${!tiho(nowMs)}}"

    private fun zagruzit() {
        val f = fayl ?: return
        val t = try { f.readText() } catch (e: Exception) { return }
        vkl = t.contains("\"naedine\":true")
        golosPlusa = !t.contains("\"golos_plusa\":false")
    }

    private fun sohranit() {
        val f = fayl ?: return
        try { f.parentFile?.mkdirs(); f.writeText("{\"naedine\":$vkl,\"golos_plusa\":$golosPlusa}") } catch (e: Exception) { }
    }

    companion object {
        /** Затухание и возврат — 20 мс (320 отсчётов 16 кГц): без щелчка, слово не съедает. */
        const val SHAG = 1f / 320
        const val ZAPAS_SEK = 10f

        fun nadpisNaedine(vkl: Boolean) = if (vkl) "🤫 НАЕДИНЕ С ПЛЮСОМ: ВКЛ — после «плюс плюс» тебя нет в эфире (нажми — выключить)"
            else "🤫 НАЕДИНЕ С ПЛЮСОМ: выкл — эфир слышит, что ты говоришь Плюсу (нажми — включить)"
        fun nadpisGolos(vkl: Boolean) = if (vkl) "🔊 ГОЛОС ПЛЮСА: вкл (нажми — выключить)"
            else "🔇 ГОЛОС ПЛЮСА: ВЫКЛ — Плюс молчит (нажми — включить)"
    }
}
