package com.questclaude.bridge

/**
 * Клип без повторов на диске (2.8.19, Александр 30.11: «место на диске — да»; за вечер 29.11 — 73 клипа шлема, каждый
 * 0,1–0,6 ГБ, а зовёт он часто подряд: в 19:50–20:03 — девять клипов за 13 минут, каждый по 2,5 мин — те же кадры
 * по нескольку раз). Помним, какой отрезок уже сохранён (покрытие подряд идущих клипов). Новый клип пересекается с ним —
 * сохраняем только новое: от конца покрытия (с запасом ZAPAS_MS, чтобы не было щели) до сейчас. Новое короче MIN_SEK —
 * всё уже в прошлом клипе, не сохраняем (уши дают короткий сигнал «уже»). Просят дальше назад, чем начало покрытия
 * («клип на 5 минут» после 2,5-минутного), — целиком: иначе потеряли бы несохранённое. Обычная JVM — KlipPovtorTest.
 */
object KlipPovtor {
    const val ZAPAS_MS = 5_000L
    const val MIN_SEK = 10
    private var nachalo = 0L                 // покрытие: [nachalo, konec] мс; konec = 0 — клипов не было
    private var konec = 0L

    /** Сколько секунд сохранить на просьбу [sek] сейчас; null — всё уже в прошлом клипе. */
    @Synchronized fun skolko(sek: Int, now: Long = System.currentTimeMillis()): Int? {
        if (konec == 0L || now - konec >= sek * 1000L) return sek     // не пересекаются
        if (now - sek * 1000L < nachalo) return sek                   // просят дальше назад, чем сохранено, — целиком
        if (now - konec < MIN_SEK * 1000L) return null
        return minOf(sek, ((now - konec + ZAPAS_MS + 999) / 1000).toInt())
    }

    /** Сохранили [sek] секунд по [now]: покрытие растёт, если клип с ним стыкуется, иначе — новое. */
    @Synchronized fun zapomnit(sek: Int, now: Long = System.currentTimeMillis()) {
        val n = now - sek * 1000L
        nachalo = if (konec != 0L && n <= konec) minOf(nachalo, n) else n
        konec = now
    }

    /** Занять отрезок сразу (два зова одновременно — голос и Плюс — не сохранят одно и то же): сколько секунд сохранить
     *  и как было до — для [vernut], если клип не сохранился; null — всё уже в прошлом клипе. */
    @Synchronized fun vzyat(sek: Int, now: Long = System.currentTimeMillis()): Pair<Int, LongArray>? {
        val s = skolko(sek, now) ?: return null
        val bylo = longArrayOf(nachalo, konec)
        zapomnit(s, now)
        return s to bylo
    }

    /** Клип не сохранился — покрытие как было. */
    @Synchronized fun vernut(bylo: LongArray) { nachalo = bylo[0]; konec = bylo[1] }

    /** Сколько секунд назад кончился прошлый клип (-1 — не было). */
    @Synchronized fun sekNazad(now: Long = System.currentTimeMillis()) = if (konec == 0L) -1L else (now - konec) / 1000

    internal fun zanovo() { nachalo = 0L; konec = 0L }
}
