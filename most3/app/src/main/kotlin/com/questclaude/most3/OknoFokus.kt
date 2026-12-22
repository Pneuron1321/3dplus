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
 * 3.3.7 (Александр 22.12: «на эфире постоянно Мост 3, даже если я работаю вне его… если 90 секунд ничего не нажимаю вне
 * Моста 3 — фокус сам на Мост 3; нажимаю снаружи — видно весь шлем»): последнее
 * слово за последним нажатием. Нажал снаружи (мост 2 сообщает про свои окна, уши — про набор в Termux) — вид шлема, даже
 * если Quest не сказал, что фокус ушёл; тишина снаружи [igra] sek — игра. Обычная JVM — OknoFokusTest.
 */
class OknoFokus(private val zashchitaMs: Long = 1500L) {
    @Volatile var aktivno = true
        private set
    @Volatile private var kasanieMs = Long.MIN_VALUE / 2
    private val zapisi = ArrayDeque<String>()
    /** Последнее, что было в окне Моста 3 (нажатие, пришёл фокус) и вне его (нажатие, ушёл фокус); мс. */
    @Volatile private var vnutriMs = 0L
    @Volatile private var snaruzhiMs = Long.MIN_VALUE / 2
    @Volatile private var skrytoOkno = false
    @Volatile private var vEfire = true

    /** Android сообщил фокус окна. Ответ — активно ли окно теперь. */
    fun fokus(est: Boolean, now: Long): Boolean {
        if (!est && now - kasanieMs in 0 until zashchitaMs) {
            zapis(now, "фокус ушёл через ${now - kasanieMs} мс после касания — не верю, окно активно")
            return aktivno
        }
        if (est != aktivno) zapis(now, if (est) "фокус пришёл — игра в эфир" else "фокус ушёл — эфир на вид шлема")
        if (est) { vnutriMs = now; skrytoOkno = false } else if (aktivno) snaruzhiMs = maxOf(snaruzhiMs, now)
        aktivno = est
        return aktivno
    }

    /** Нажатие вне окна Моста 3 (сообщил мост 2): [ms] — когда, [otkuda] — где. */
    fun snaruzhi(ms: Long, otkuda: String) {
        if (ms <= snaruzhiMs) return
        snaruzhiMs = ms
        if (ms < vnutriMs) return
        if (vEfire) zapis(ms, "нажатие снаружи ($otkuda) — эфир на вид шлема")
        vEfire = false
        aktivno = false
    }

    /** Игра ли в эфир сейчас: ты в окне Моста 3 или снаружи тишина [sek] секунд (0 — сам не переходит). */
    fun igra(now: Long, sek: Int): Boolean {
        val r = when {
            skrytoOkno -> false
            vnutriMs >= snaruzhiMs -> true
            else -> sek > 0 && now - snaruzhiMs >= sek * 1000L
        }
        if (r && !vEfire && vnutriMs < snaruzhiMs) zapis(now, "снаружи тихо $sek с — игра в эфир сама")
        vEfire = r
        return r
    }

    /** Сколько секунд прошло с последнего действия снаружи; -1 — его не было. */
    fun tishinaSek(now: Long): Long = if (snaruzhiMs < 0) -1 else (now - snaruzhiMs) / 1000

    /** Нажатие в окне Моста 3. */
    fun kasanie(now: Long) {
        kasanieMs = now; vnutriMs = now; skrytoOkno = false
        if (!aktivno) { aktivno = true; zapis(now, "нажатие в окне без фокуса — окно активно, игра в эфир") }
    }

    /** Окно свёрнуто или скрыто (onStop). */
    fun skryto(now: Long) {
        if (aktivno) zapis(now, "окно скрыто — эфир на вид шлема")
        aktivno = false; skrytoOkno = true
        kasanieMs = Long.MIN_VALUE / 2
    }

    /** Окно снова на экране (onStart): снял и надел шлем — фокус может и не прийти, счёт тишины идёт дальше. */
    fun pokazano() { skrytoOkno = false }

    fun zhurnal(): List<String> = synchronized(zapisi) { zapisi.toList() }

    fun json(): String = zhurnal().joinToString(",", "[", "]") { Json.str(it) }

    private fun zapis(now: Long, t: String) = synchronized(zapisi) {
        zapisi.addLast(SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(now)) + " " + t)
        while (zapisi.size > MAKS) zapisi.removeFirst()
    }

    companion object { const val MAKS = 20 }
}
