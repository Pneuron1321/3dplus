package com.questclaude.most3

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Активно ли окно Моста 3 — для режима эфира «fokus» (игра в эфир, пока ты в окне Моста 3).
 * 3.3.4 (Александр 04.12: «в режиме фокусировки окна Мост 3 на стриме экран не открылся на весь экран, а вчера, когда
 * нажимал по окну без фокусировки, становился»): до 3.3.4 верили только onWindowFocusChanged. В режиме фокусировки
 * Quest окну, похоже, фокус не приходит или тут же уходит — эфир оставался на виде шлема. Теперь:
 *  - касание (нажатие лучом или пальцем) в окне Моста 3 — окно активно: ты в нём;
 *  - «фокус ушёл» в первые [zashchitaMs] после касания не считается (дрожание фокуса при входе в режим фокусировки);
 *    настоящий уход к другому окну — позже касания, его видно;
 *  - окно свёрнуто/скрыто (onStop) — не активно всегда;
 *  - последние события — в журнале (статус Моста 3, `most3 efir`): видно, что Quest сообщал на самом деле.
 * Обычная JVM — OknoFokusTest.
 */
class OknoFokus(private val zashchitaMs: Long = 1500L) {
    @Volatile var aktivno = true
        private set
    @Volatile private var kasanieMs = Long.MIN_VALUE / 2
    private val zapisi = ArrayDeque<String>()

    /** Android сообщил фокус окна. Ответ — активно ли окно теперь. */
    fun fokus(est: Boolean, now: Long): Boolean {
        if (!est && now - kasanieMs in 0 until zashchitaMs) {
            zapis(now, "фокус ушёл через ${now - kasanieMs} мс после касания — не верю, окно активно")
            return aktivno
        }
        if (est != aktivno) zapis(now, if (est) "фокус пришёл — игра в эфир" else "фокус ушёл — эфир на вид шлема")
        aktivno = est
        return aktivno
    }

    /** Нажатие в окне Моста 3. */
    fun kasanie(now: Long) {
        kasanieMs = now
        if (!aktivno) { aktivno = true; zapis(now, "нажатие в окне без фокуса — окно активно, игра в эфир") }
    }

    /** Окно свёрнуто или скрыто (onStop). */
    fun skryto(now: Long) {
        if (aktivno) zapis(now, "окно скрыто — эфир на вид шлема")
        aktivno = false
        kasanieMs = Long.MIN_VALUE / 2
    }

    fun zhurnal(): List<String> = synchronized(zapisi) { zapisi.toList() }

    fun json(): String = zhurnal().joinToString(",", "[", "]") { Json.str(it) }

    private fun zapis(now: Long, t: String) = synchronized(zapisi) {
        zapisi.addLast(SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(now)) + " " + t)
        while (zapisi.size > MAKS) zapisi.removeFirst()
    }

    companion object { const val MAKS = 12 }
}
