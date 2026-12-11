package com.questclaude.bridge

import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Сведение звука шлема (игра, Мост 3, всё, что эфир берёт захватом Quest) с музыкой и деками (2.8.24, Александр 02.12:
 * «система, которая могла бы сводить звуки, которые в шлеме, со звуками трека в деке или музыки»; зрители 02.12: «звук с
 * GTA перебивает музыку»). Две вещи:
 *  - ИГРА — громкость захваченного звука в эфире, 0–150 % (в шлеме игру не трогаем — её громкость у Quest и у игры);
 *  - АВТО — музыка и деки сами уступают громким местам игры (в шлеме и в эфире) на [glubina] и возвращаются, когда стихло:
 *    взрыв, гонка, диалог — слышно игру; тихо — слышно музыку. Уступают быстро (~0,1 с), возвращаются медленно (~0,8 с).
 * Звук игры мост слышит только в эфире (захват Quest) — без эфира АВТО ничего не делает.
 * Меряет Efir (поток звука эфира), применяет FonMiks; ручки — окно пульта («ДЕКИ»: фейдер ИГРА и «АВТО»), /dj, `dj igra`.
 * Обычная JVM — IgraMiksTest.
 */
object IgraMiks {
    /** Игра в эфире, 0…1,5. */
    @Volatile var gromkost = 1f
    /** Музыка уступает громкой игре. */
    @Volatile var avto = false
    /** Насколько уступает: 0,5 — вдвое тише (−6 дБ), 0,9 — почти молчит. */
    @Volatile var glubina = 0.5f
    /** Огибающая громкости игры (RMS 0…1): быстро вверх, медленно вниз. */
    @Volatile var uroven = 0f
        private set
    @Volatile var urovenMs = 0L
        private set

    /** Игра тише — музыку не трогаем (≈ −34 дБ); громче [POLNO] (≈ −16 дБ) — уступает на всю глубину. */
    const val POROG = 0.02f
    const val POLNO = 0.16f
    private const val VVERH_MS = 30f
    private const val VNIZ_MS = 600f

    /** Кусок захваченного звука (стерео 16 бит, [kadrov] кадров) — до громкости ИГРА: какой уровень игры сейчас. */
    fun izmerit(b: ShortArray, kadrov: Int, now: Long = System.currentTimeMillis()) {
        if (kadrov <= 0) return
        var s = 0.0
        val n = minOf(b.size, 2 * kadrov)
        for (i in 0 until n) { val x = b[i].toDouble(); s += x * x }
        val rms = (sqrt(s / n) / 32768.0).toFloat()
        val ms = kadrov * 1000f / Vstavka.RATE
        val u = uroven
        uroven = if (rms > u) u + (rms - u) * minOf(1f, ms / VVERH_MS) else u + (rms - u) * minOf(1f, ms / VNIZ_MS)
        urovenMs = now
    }

    /** Громкость ИГРА — на кусок захваченного звука, на месте. */
    fun primenit(b: ShortArray, n: Int) {
        val g = gromkost.coerceIn(0f, 1.5f)
        if (g == 1f) return
        for (i in 0 until minOf(n, b.size)) b[i] = (b[i] * g).roundToInt().coerceIn(-32768, 32767).toShort()
    }

    /** Множитель музыки и дек сейчас: АВТО выключено или игры не слышно больше секунды (эфира нет) — 1. */
    fun muzG(now: Long = System.currentTimeMillis()): Float {
        if (!avto || now - urovenMs > 1000) return 1f
        val k = ((uroven - POROG) / (POLNO - POROG)).coerceIn(0f, 1f)
        return 1f - glubina.coerceIn(0f, 0.9f) * k
    }

    /** igra=0…150 (%), igra_avto=1|0, igra_glubina=0…90 (%). Ответ — изменилось ли. */
    fun upr(q: Map<String, String>): Boolean {
        var izm = false
        q["igra"]?.replace(',', '.')?.toFloatOrNull()?.let { gromkost = (if (it > 1.5f) it / 100f else it).coerceIn(0f, 1.5f); izm = true }
        q["igra_avto"]?.let { avto = it == "1"; izm = true }
        q["igra_glubina"]?.replace(',', '.')?.toFloatOrNull()?.let { glubina = (if (it > 1f) it / 100f else it).coerceIn(0f, 0.9f); izm = true }
        return izm
    }

    fun json(now: Long = System.currentTimeMillis()): String =
        "{\"gromkost\":${(gromkost * 100).roundToInt()},\"avto\":$avto,\"glubina\":${(glubina * 100).roundToInt()}," +
            "\"slyshno\":${now - urovenMs < 1000},\"uroven_db\":${if (uroven > 1e-5f) String.format(Locale.ROOT, "%.0f", 20 * kotlin.math.log10(uroven)) else "null"}," +
            "\"muzyka\":${(muzG(now) * 100).roundToInt()}}"
}
