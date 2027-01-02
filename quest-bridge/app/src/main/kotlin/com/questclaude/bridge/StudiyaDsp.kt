package com.questclaude.bridge

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tan

/**
 * Кирпичи звука студии (2.8.22, этап 1 «СТУДИИ», docs/STUDIYA.md): шум, огибающая, фильтр, осцилляторы без алиасинга,
 * ревербератор, срез низа и лимитер. Всё — 48 кГц, отсчёты float ±1. В обработке (каждый отсчёт) ничего не создаём:
 * буферы — заранее, иначе сборщик мусора даёт треск. Рецепты — навык quest-claude `.claude/skills/studiya`.
 * Обычная JVM — StudiyaTest.
 */
object Dsp {
    const val RATE = 48000
    const val F_RATE = 48000f

    /** Коэффициент «за [ms] пройти ~63 % пути» для одной полюсной сглаживалки. */
    fun koef(ms: Float): Float = if (ms <= 0f) 1f else (1.0 - exp(-1.0 / (ms * RATE / 1000.0))).toFloat()

    /** Частота ноты MIDI (69 — ля 440 Гц). */
    fun chastota(nota: Float): Float = (440.0 * Math.pow(2.0, (nota - 69.0) / 12.0)).toFloat()

    /** Поправка PolyBLEP у скачка формы: t — фаза 0…1, dt — шаг фазы. */
    fun polyBlep(t: Float, dt: Float): Float = when {
        t < dt -> { val x = t / dt; x + x - x * x - 1f }
        t > 1f - dt -> { val x = (t - 1f) / dt; x * x + x + x + 1f }
        else -> 0f
    }

    /** Мягкое ограничение: до 0,5 — как есть, дальше плавно к 1 (без хрипа «в потолок»). */
    fun myagko(x: Float): Float {
        val a = abs(x)
        if (a <= 0.5f) return x
        val y = 0.5f + (a - 0.5f) / (1f + ((a - 0.5f) / 0.5f).let { it * it })
        return if (x < 0) -minOf(y, 1f) else minOf(y, 1f)
    }
}

/** Белый шум: свой генератор (xorshift) — одинаковый с одним зерном, рендер повторяется побитно. */
class Shum(zerno: Int = 0x2545F491) {
    private var s = if (zerno == 0) 1 else zerno
    fun dalshe(): Float {
        var x = s
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        s = x
        return (x shr 8) * (1f / 8388608f)
    }
}

/** Огибающая ADSR (экспоненциальная, как у аналоговых): a, d, r — мс, s — уровень 0…1. */
class Adsr(var a: Float = 2f, var d: Float = 200f, var s: Float = 0f, var r: Float = 100f) {
    var v = 0f; private set
    var faza = 0; private set                       // 0 тихо, 1 атака, 2 спад, 3 держит, 4 отпустили
    private var ka = 1f; private var kd = 1f; private var kr = 1f

    fun vkl() { ka = Dsp.koef(a / 2.2f); kd = Dsp.koef(d / 3f); kr = Dsp.koef(r / 3f); faza = 1 }
    fun vykl() { if (faza != 0) { kr = Dsp.koef(r / 3f); faza = 4 } }
    fun sbros() { v = 0f; faza = 0 }
    val zvuchit: Boolean get() = faza != 0

    fun dalshe(): Float {
        when (faza) {
            1 -> { v += (1.2f - v) * ka; if (v >= 1f) { v = 1f; faza = if (s >= 1f) 3 else 2 } }
            2 -> { v += (s - v) * kd; if (s <= 0f && v < 1e-4f) { v = 0f; faza = 0 } }
            4 -> { v -= v * kr; if (v < 1e-4f) { v = 0f; faza = 0 } }
        }
        return v
    }
}

/**
 * Фильтр TPT SVF (Zavalishin / Cytomic): низкие, полоса, высокие сразу; частоту можно двигать каждый отсчёт без щелчков.
 * [rez] 0…1 (у 1 — почти самовозбуждение).
 */
class Svf {
    private var ic1 = 0f; private var ic2 = 0f
    private var a1 = 0f; private var a2 = 0f; private var a3 = 0f; private var k = 2f
    var low = 0f; private set
    var band = 0f; private set
    var high = 0f; private set

    fun nastroit(hz: Float, rez: Float) {
        val f = hz.coerceIn(16f, Dsp.F_RATE * 0.45f)
        val g = tan(PI * f / Dsp.RATE).toFloat()
        k = 2f - 2f * rez.coerceIn(0f, 0.97f)
        a1 = 1f / (1f + g * (g + k)); a2 = g * a1; a3 = g * a2
    }

    fun dalshe(x: Float) {
        val v3 = x - ic2
        val v1 = a1 * ic1 + a2 * v3
        val v2 = ic2 + a2 * ic1 + a3 * v3
        ic1 = 2f * v1 - ic1 + 1e-20f; ic2 = 2f * v2 - ic2 + 1e-20f
        low = v2; band = v1; high = x - k * v1 - v2
    }

    fun sbros() { ic1 = 0f; ic2 = 0f }
}

/**
 * Ревербератор Freeverb (Jezar): 8 гребёнок + 4 всепропускающих на канал, правый сдвинут на 23 отсчёта (ширина).
 * Как «посыл»: на вход — сумма посылов каналов (моно), на выход — только «мокрое» стерео.
 */
class Reverb(komnata: Float = 0.78f, glush: Float = 0.35f) {
    private val greb = Array(16) { i -> Grebenka(((DL[i % 8] + if (i >= 8) RAZNOS else 0) * Dsp.RATE / 44100.0).toInt()) }
    private val vsep = Array(8) { i -> Vsepropusk(((AP[i % 4] + if (i >= 4) RAZNOS else 0) * Dsp.RATE / 44100.0).toInt()) }
    var komnata = komnata
        set(v) { field = v.coerceIn(0f, 1f); for (g in greb) g.obr = field * 0.28f + 0.7f }
    var glush = glush
        set(v) { field = v.coerceIn(0f, 1f); for (g in greb) g.glush = field * 0.4f }
    init { this.komnata = komnata; this.glush = glush }

    /** Добавить «мокрое» в [l]/[r] от входа [vhod] (n отсчётов с [ot]). */
    fun obrabotat(vhod: FloatArray, l: FloatArray, r: FloatArray, ot: Int, n: Int) {
        for (j in ot until ot + n) {
            val x = vhod[j] * 0.015f
            var ol = 0f; var or = 0f
            for (i in 0 until 8) { ol += greb[i].dalshe(x); or += greb[i + 8].dalshe(x) }
            for (i in 0 until 4) { ol = vsep[i].dalshe(ol); or = vsep[i + 4].dalshe(or) }
            l[j] += ol; r[j] += or
        }
    }

    fun sbros() { for (g in greb) g.sbros(); for (a in vsep) a.sbros() }

    private class Grebenka(dl: Int) {
        val buf = FloatArray(dl); var i = 0; var obr = 0.84f; var glush = 0.2f; var hran = 0f
        fun dalshe(x: Float): Float {
            val y = buf[i]
            hran = y * (1f - glush) + hran * glush + 1e-20f
            buf[i] = x + hran * obr
            if (++i >= buf.size) i = 0
            return y
        }
        fun sbros() { buf.fill(0f); hran = 0f }
    }

    private class Vsepropusk(dl: Int) {
        val buf = FloatArray(dl); var i = 0
        fun dalshe(x: Float): Float {
            val b = buf[i]
            buf[i] = x + b * 0.5f + 1e-20f
            if (++i >= buf.size) i = 0
            return b - x
        }
        fun sbros() { buf.fill(0f) }
    }

    companion object {
        private val DL = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val AP = intArrayOf(556, 441, 341, 225)
        private const val RAZNOS = 23
    }
}

/** Срез низа (одна полюсная ВЧ, 30 Гц): гул ниже слуха съедает громкость, а в колонках не слышен. */
class SrezNiza(hz: Float = 30f) {
    private val k = exp(-2.0 * PI * hz / Dsp.RATE).toFloat()
    private var x1 = 0f; private var y1 = 0f
    fun dalshe(x: Float): Float { val y = x - x1 + k * y1 + 1e-20f; x1 = x; y1 = y; return y }
    fun sbros() { x1 = 0f; y1 = 0f }
}

/**
 * Лимитер на выходе студии: смотрит вперёд на [VPERED] отсчётов (звук задержан на столько же), заранее убавляет так,
 * чтобы пик не прошёл выше [potolok] (−1 dBFS), отпускает за ~80 мс. Последняя страховка — мягкое ограничение
 * у самого потолка. Хрипа «в потолок» нет.
 */
class Limiter(var potolok: Float = 0.891f) {
    private val bl = FloatArray(VPERED); private val br = FloatArray(VPERED)
    private var i = 0
    private var ogib = 0f
    private var g = 1f
    private val otpusk = Dsp.koef(80f)
    private val atak = Dsp.koef(0.8f)
    private val spad = (1.0 - 1.0 / (0.08 * Dsp.RATE)).toFloat()
    /** Насколько убавлял в последнем куске (1 — не трогал): для стенда и полоски на экране. */
    var minG = 1f; private set

    fun obrabotat(l: FloatArray, r: FloatArray, ot: Int, n: Int) {
        var mg = 1f
        for (j in ot until ot + n) {
            val pik = maxOf(abs(l[j]), abs(r[j]))
            ogib = maxOf(pik, ogib * spad)
            val cel = if (ogib > potolok) potolok / ogib else 1f
            g += (cel - g) * (if (cel < g) atak else otpusk)
            val dl = bl[i]; val dr = br[i]
            bl[i] = l[j]; br[i] = r[j]
            if (++i >= VPERED) i = 0
            l[j] = ogranichit(dl * g); r[j] = ogranichit(dr * g)
            if (g < mg) mg = g
        }
        minG = mg
    }

    private fun ogranichit(x: Float): Float {
        val p = potolok
        val a = abs(x)
        if (a <= p * 0.9f) return x
        val z = p * 0.9f + (p * 0.1f) * kotan((a - p * 0.9f) / (p * 0.1f))
        return if (x < 0) -z else z
    }

    /** tanh без объекта: 0…∞ → 0…1. */
    private fun kotan(x: Float): Float { val e = exp(-2.0 * x).toFloat(); return (1f - e) / (1f + e) }

    fun sbros() { bl.fill(0f); br.fill(0f); ogib = 0f; g = 1f }

    companion object { const val VPERED = 192 }       // 4 мс
}
