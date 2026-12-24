package com.questclaude.bridge

/**
 * Движение головы (2.8.41): сколько градусов он повернул за последнюю минуту и сколько секунд почти неподвижен. Считает по датчику компаса —
 * соведущая чувствует, что он замер или резко обернулся, раньше, чем это видно на картинке. Направления наружу не отдаёт — только сколько.
 */
class Povoroty {
    private val sek = LongArray(60)
    private val grad = FloatArray(60)
    private var bylo: Float? = null
    private var dvinulsya = 0L
    private var nakopleno = 0f
    private var pervyy = 0L

    /** Новый азимут (0–360). Дрожь датчика мельче DROZH не считаем; медленный поворот копится и не теряется. */
    @Synchronized fun azimut(nowMs: Long, a: Float) {
        val b = bylo
        if (b == null) { bylo = a; dvinulsya = nowMs; pervyy = nowMs; return }
        val d = Math.abs(Radar.raznica(b, a))
        if (d < DROZH) return
        bylo = a
        val s = nowMs / 1000
        val i = (s % 60).toInt()
        if (sek[i] != s) { sek[i] = s; grad[i] = 0f }
        grad[i] += d
        nakopleno += d
        if (nakopleno >= ZAMETNO) { dvinulsya = nowMs; nakopleno = 0f }
    }

    /** Градусов за последнюю минуту; null — датчик молчит. */
    @Synchronized fun zaMinutu(nowMs: Long): Int? {
        if (bylo == null) return null
        val s = nowMs / 1000
        var x = 0f
        for (i in 0 until 60) if (s - sek[i] in 0..59) x += grad[i]
        return Math.round(x)
    }

    /** Сколько секунд голова почти неподвижна; null — датчик молчит. */
    @Synchronized fun zamer(nowMs: Long): Int? = if (bylo == null) null else ((nowMs - dvinulsya) / 1000).toInt()

    @Synchronized fun sbrosit() { bylo = null; nakopleno = 0f; sek.fill(0); grad.fill(0f) }

    companion object {
        const val DROZH = 0.6f          // градусов: мельче — дрожь датчика
        const val ZAMETNO = 6f          // столько набралось — уже движение
    }
}
