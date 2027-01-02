package com.questclaude.bridge

/**
 * 2.8.42: кнопки моста, которые делает не сам мост, а скрипт в шлеме (вход для гостей: туннель поднимает `gosti start`).
 * Кнопка кладёт событие, уши (ushi) забирают его с /knopki?posle=N&zhdat=S. Уши не слушают (Плюс не запущен) — кнопка сразу
 * об этом скажет, а не будет ждать молча. Обычная JVM — KnopkiTest.
 */
class Knopki(private val chasy: () -> Long = { System.currentTimeMillis() }) {
    class Nazhatie(val id: Long, val chto: String, val ms: Long)

    private val spisok = ArrayDeque<Nazhatie>()
    private var sled = 1L
    @Volatile private var slushaliMs = Long.MIN_VALUE / 2

    /** Скрипты шлема на связи: спрашивали кнопки недавно. */
    fun slushayut(): Boolean = chasy() - slushaliMs < SVYAZ_MS

    @Synchronized fun nazhat(chto: String): Long {
        spisok.addLast(Nazhatie(sled, chto, chasy()))
        while (spisok.size > 20) spisok.removeFirst()
        return sled++
    }

    /** События после [posle]; старые (мост нажали, а шлем спал) не отдаём. */
    @Synchronized private fun posle(posle: Long): List<Nazhatie> = spisok.filter { it.id > posle && chasy() - it.ms < ZHIVYOT_MS }

    @get:Synchronized val poslednee: Long get() = sled - 1

    /** /knopki?posle=N&zhdat=S: ждёт до S секунд; posle=-1 — только узнать последний номер (уши запустились). */
    fun otvet(n: Long, zhdatMs: Long, spat: (Long) -> Unit = { Thread.sleep(it) }): String {
        slushaliMs = chasy()
        val konec = chasy() + zhdatMs.coerceIn(0, 25_000)
        var s = if (n < 0) emptyList() else posle(n)
        while (n >= 0 && s.isEmpty() && chasy() < konec) { spat(200); slushaliMs = chasy(); s = posle(n) }
        return "{\"posl\":$poslednee,\"knopki\":[" + s.joinToString(",") { "{\"id\":${it.id},\"chto\":\"${it.chto}\"}" } + "]}"
    }

    companion object {
        const val SVYAZ_MS = 35_000L
        const val ZHIVYOT_MS = 30_000L
    }
}

/**
 * Кнопки гостей на главном экране (2.8.42, Александр 24.12: «кнопка, которая открывает вход для гостей, открывает ссылку для
 * гостей, и кнопка, которая впускает гостей»). Решения — здесь, без Android (KnopkiTest).
 */
class VhodGostej(private val chasy: () -> Long = { System.currentTimeMillis() }) {
    /** Что с комнатой гостей: нет захвата, закрыта, открыта без ссылки (туннель поднимается), открыта. */
    class Komnata(val est: Boolean, val otkryta: Boolean, val ssylka: Boolean, val zhdut: List<String>, val vnutri: Int, val sam: Boolean)

    @Volatile private var otkryvaemS = 0L
    @Volatile var soobshchenie = ""; private set

    /** Нажали «открыть»: true — просить скрипт шлема; иначе причина — в [soobshchenie]. */
    fun nazhali(k: Komnata, shlemSlushaet: Boolean): Boolean {
        soobshchenie = ""
        if (!k.est) { soobshchenie = "Гости: сначала «ВСЁ СРАЗУ» (или «Начать захват»)."; return false }
        if (k.ssylka) return false
        if (!shlemSlushaet) { soobshchenie = "Гости: Плюс не запущен — вход открывает он. Нажми «ВСЁ СРАЗУ», потом ещё раз сюда."; return false }
        otkryvaemS = chasy()
        return true
    }

    fun zakryli() { otkryvaemS = 0; soobshchenie = "" }

    private fun otkryvaem(k: Komnata): Boolean {
        if (k.ssylka || otkryvaemS == 0L) { otkryvaemS = 0; return false }
        if (chasy() - otkryvaemS < ZHDAT_MS) return true
        otkryvaemS = 0
        soobshchenie = "Гости: ссылка не появилась за ${ZHDAT_MS / 1000} с — нет интернета или туннель не ответил. Нажми ещё раз."
        return false
    }

    fun nadpisVhod(k: Komnata): String = when {
        k.ssylka -> { soobshchenie = ""; "🚪 ВХОД ДЛЯ ГОСТЕЙ ОТКРЫТ — ссылка ниже, «КОПИРОВАТЬ» (держи — закрыть вход)" }
        otkryvaem(k) -> "🚪 ОТКРЫВАЮ ВХОД… ссылка появится ниже (обычно 5–10 секунд)"
        else -> "🚪 ОТКРЫТЬ ВХОД ДЛЯ ГОСТЕЙ (появится ссылка)"
    }

    fun nadpisVpustit(k: Komnata): String = when {
        k.zhdut.isNotEmpty() -> "✅ ВПУСТИТЬ ГОСТЕЙ: ${k.zhdut.joinToString(", ")} — ${if (k.zhdut.size == 1) "ждёт" else "ждут"}"
        k.sam && k.otkryta -> "✅ ВПУСТИТЬ ГОСТЕЙ: входят сами (держи — снова ждать меня)"
        k.vnutri > 0 -> "✅ ВПУСТИТЬ ГОСТЕЙ: никто не ждёт, внутри — ${k.vnutri}"
        else -> "✅ ВПУСТИТЬ ГОСТЕЙ: никто не ждёт"
    }

    companion object { const val ZHDAT_MS = 75_000L }
}

/** Две кнопки камеры на главном экране (2.8.42): (скрыть, показать) — что видно зрителям сейчас. */
object KnopkiKamery {
    fun nadpisi(skryta: Boolean, idyot: Boolean): Pair<String, String> =
        if (skryta) "🙈 КАМЕРА СКРЫТА" to "📷 ПОКАЗАТЬ КАМЕРУ"
        else "🙈 СКРЫТЬ КАМЕРУ" to (if (idyot) "📷 КАМЕРУ ВИДНО" else "📷 АЙФОН НЕ ПОДКЛЮЧЁН")
}

/** Голос гостя (2.8.42): куда идёт — три кнопки в ряд, одно нажатие — сразу нужное. */
object GolosGostya {
    /** Куда → надпись кнопки, по порядку. */
    val KNOPKI = listOf("efir" to "🎙 В ЭФИР", "uho" to "👂 ТОЛЬКО МНЕ В УХО", "vykl" to "🔇 ВЫКЛ")

    fun podpis(imya: String, kuda: String, mikrofon: Boolean): String = "Голос гостя $imya: " + when {
        kuda == "vykl" -> "выключен — не слышит никто"
        !mikrofon -> "микрофон у него выключен" + (if (kuda == "uho") " (включит — услышишь только ты)" else "")
        kuda == "uho" -> "слышишь только ты, в эфире его нет"
        else -> "в эфире"
    }
}
