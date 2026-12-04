package com.questclaude.bridge

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Ритм трека на деке (2.8.24, Александр 02.12: «нужна кнопка, которая бы могла сводить звук»): темп (BPM) и где доли.
 * Пока трек раскодируется, дека копит энергию кусков по [HOP] кадров (≈10,7 мс). Здесь — атаки (рост громкости),
 * их повтор через сколько кусков (автокорреляция, 60–200 BPM, середина 80–160 предпочтительнее), уточнение периода
 * и фазы гребёнкой по ~минуте трека (вступление пропускаем). Ответ — BPM и кадр первой доли; ритма не слышно — null.
 * Сведение — [Deki.svesti]. Обычная JVM — RitmTest.
 */
object Ritm {
    const val HOP = 512
    const val FPS = DekaZvuk.RATE.toDouble() / HOP
    const val BPM_MIN = 60.0
    const val BPM_MAKS = 200.0

    class Itog(val bpm: Double, val dolya0: Double, val sila: Double)

    /** [en] — энергия кусков, [n] — сколько кусков есть. */
    fun najti(en: FloatArray, n: Int): Itog? {
        if (n < FPS * 8) return null                                         // меньше 8 с — не угадать
        val on = FloatArray(n)
        // атаки — рост амплитуды (не логарифма: тихий хэт в логарифме весит как бочка — темп выходил вдвое)
        for (i in 1 until n) on[i] = max(0.0, sqrt(en[i].toDouble()) - sqrt(en[i - 1].toDouble())).toFloat()
        // окно: до 60 с, вступление (первая пятая трека) мимо, если трек длинный
        val dl = min(n, (FPS * 60).toInt())
        val s = if (n - dl > FPS * 20) min((n * 0.2).toInt(), n - dl) else 0
        var sr = 0.0
        for (i in s until s + dl) sr += on[i]
        sr /= dl
        val o = FloatArray(dl) { (on[s + it] - sr).toFloat() }
        val lagMin = floor(60 * FPS / BPM_MAKS).toInt()
        val lagMaks = min((60 * FPS / BPM_MIN).toInt() + 1, dl / 3)
        if (lagMaks <= lagMin + 2) return null
        val acN = min(4 * lagMaks + 2, dl / 2)
        val ac = DoubleArray(acN + 1)
        var ac0 = 0.0
        for (i in 0 until dl) ac0 += o[i].toDouble() * o[i]
        ac0 /= dl
        if (ac0 <= 0) return null
        for (lag in 1..acN) {
            var x = 0.0
            for (i in 0 until dl - lag) x += o[i] * o[i + lag]
            ac[lag] = x / (dl - lag) / ac0                                  // нормировано: 1 — точный повтор
        }
        fun acL(l: Double): Double { val a = floor(l).toInt(); val f = l - a; return if (a + 1 > acN) 0.0 else ac[a] * (1 - f) + ac[a + 1] * f }
        // период доли: повтор через 1, 2, 3 и 4 доли (такт) — в среднем; середина 80–160 BPM предпочтительнее
        // (одна доля сама по себе обманывает: у лоу-фая бочка через полторы доли — выходило 60 вместо 90)
        var luchshij = -1.0
        var luchshe = Double.NEGATIVE_INFINITY
        var L = lagMin.toDouble()
        while (L <= lagMaks) {
            var sum = 0.0
            var k = 0
            for (m in 1..4) if (m * L < acN) { sum += acL(m * L); k++ }
            val bpm = 60 * FPS / L
            val ves = exp(-0.5 * (ln(bpm / 120.0) / ln(2.0) / 0.9).let { it * it })
            val ocenka = if (k > 0) sum / k * ves else Double.NEGATIVE_INFINITY
            if (ocenka > luchshe) { luchshe = ocenka; luchshij = L }
            L += 0.1
        }
        if (luchshij < 0 || acL(luchshij) < R_MIN) return null             // повтора нет (шум — ~0,03, бит — 0,2+)
        // уточнение: период с шагом 0,01 куска и фаза — по гребёнке
        var P = luchshij
        var faza = 0.0
        var luchX = Double.NEGATIVE_INFINITY
        var k = -1.0
        while (k <= 1.0001) {
            val p = luchshij + k
            val g = greben(o, p)
            if (g[1] > luchX) { luchX = g[1]; P = p; faza = g[0] }
            k += 0.01
        }
        val sila = acL(luchshij)
        val bpm = 60 * FPS / P
        // первая доля трека — назад от окна на целое число периодов
        var d0 = s + faza
        d0 -= floor(d0 / P) * P
        return Itog(bpm, d0 * HOP, sila)
    }

    /** Повтор атак через долю (нормированная автокорреляция): ниже — ритма не слышно. */
    const val R_MIN = 0.1

    /** Гребёнка периода [p]: [фаза лучшей, её сумма, (лучшая − средняя) / разброс по фазам]. */
    private fun greben(o: FloatArray, p: Double): DoubleArray {
        val faz = max(2, p.toInt())
        var luch = Double.NEGATIVE_INFINITY
        var luchF = 0.0
        var sum = 0.0
        var sum2 = 0.0
        for (f in 0 until faz) {
            var x = 0.0
            var t = f.toDouble()
            var c = 0
            while (t < o.size - 1) {
                val i = t.roundToInt().coerceAtMost(o.size - 1)
                x += max(o[i], max(if (i > 0) o[i - 1] * 0.5f else 0f, if (i + 1 < o.size) o[i + 1] * 0.5f else 0f))
                t += p; c++
            }
            if (c > 0) x /= c
            sum += x; sum2 += x * x
            if (x > luch) { luch = x; luchF = f.toDouble() }
        }
        val sr = sum / faz
        val razbros = kotlin.math.sqrt(max(1e-12, sum2 / faz - sr * sr))
        return doubleArrayOf(luchF, luch, (luch - sr) / razbros)
    }

    fun bpmStr(x: Double): String = if (x <= 0) "—" else String.format(java.util.Locale.ROOT, "%.1f", x).replace('.', ',')
}
