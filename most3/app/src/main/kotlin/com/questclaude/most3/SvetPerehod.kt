package com.questclaude.most3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Световая прослойка (мост 2.8.25 и Мост 3 3.3.3, Александр 02.12: «переход от моста к Мосту 3 — светом, чтобы
 * использовать пространственность VR Quest 3 для перехода в картинку из Моста 3; построй такую прослойку»).
 * Одна формула света на оба приложения (этот файл — близнец quest-bridge/…/SvetPerehod.kt, менять оба):
 *  - ПОРТАЛ (vhod): из середины кадра растёт кольцо света — внутри уже новая картинка, снаружи ещё старая (в шлеме —
 *    темнота); кольцо золотое с белой сердцевиной, в начале — мягкая вспышка в центре, по краям окна загорается кайма
 *    («свет выходит из окна в комнату» — в шлеме окно само становится источником света рядом с другими окнами);
 *  - ДЫХАНИЕ (fokus): короткий свет по краям и лёгкий подъём яркости — когда вернулся взглядом в окно Моста 3.
 * Эфир (Razvilka): игра ↔ вид шлема меняются не рывком, а порталом. Шлем (Мост 3, Pokaz): картинка игры зажигается
 * порталом при первом кадре и дыханием — при возврате в окно. GLSL — [GLSL] (та же математика, что [piksel]);
 * [piksel] — на CPU: проверка на столе и кадры-превью. Обычная JVM — SvetPerehodTest.
 */
object SvetPerehod {
    const val VHOD = 0
    const val FOKUS = 1
    const val VHOD_MS = 900L
    const val FOKUS_MS = 650L
    /** Золото «Визора» и белая сердцевина. */
    val ZOLOTO = floatArrayOf(1.0f, 0.80f, 0.40f)

    fun dlitMs(vid: Int) = if (vid == FOKUS) FOKUS_MS else VHOD_MS

    /** Плавно туда и обратно (кубическая): 0 → 1. */
    fun plavno(t: Float): Float { val x = t.coerceIn(0f, 1f); return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f }

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    /**
     * Свет в точке: [u], [v] — 0…1 в кадре (v — вверх), [aspekt] — ширина/высота, [t] — 0…1 перехода, [vid].
     * В [out]: r, g, b (добавочный свет) и покрытие 0…1 (сколько ещё видно старого: 1 — старое, 0 — новое).
     * Итог: цвет = новое · (1 − покрытие) + старое · покрытие + свет.
     */
    fun piksel(u: Float, v: Float, aspekt: Float, t: Float, vid: Int, out: FloatArray) {
        val tt = t.coerceIn(0f, 1f)
        val dx = (u - 0.5f) * aspekt; val dy = v - 0.5f
        val d = sqrt(dx * dx + dy * dy) / sqrt(0.25f * aspekt * aspekt + 0.25f)          // углы — 1
        val kraj = max(abs(u - 0.5f), abs(v - 0.5f)) * 2f                                  // у края окна — 1
        val sinT = sin((PI * tt).toFloat())
        var svet: Float; var pokr: Float; var bel: Float
        if (vid == FOKUS) {
            svet = exp(-(1f - kraj) / 0.025f) * sinT * 0.55f + 0.06f * sinT
            pokr = 0f
            bel = 0f
        } else {
            val e = plavno(tt)
            val r = e * 1.15f
            val q = d - r
            val gasnet = 1f - tt * tt * tt
            val liniya = exp(-(q / (0.012f + 0.02f * (1f - e))).let { it * it }) * 0.8f * gasnet     // тонкая яркая линия
            val oreol = exp(-(q / 0.08f).let { it * it }) * 0.25f * gasnet                           // мягкий ореол вокруг
            val serd = 0.2f * exp(-d * d * 40f) * sin((PI * minOf(1f, tt * 1.8f)).toFloat())
            val kajma = exp(-(1f - kraj) / 0.02f) * sinT * 0.3f                                       // окно светится по краю
            pokr = smooth(r - 0.04f, r + 0.04f, d) * (1f - smooth(0.85f, 1f, tt))
            svet = liniya + oreol + serd + kajma
            bel = liniya * liniya * liniya
        }
        out[0] = svet * (ZOLOTO[0] + (1f - ZOLOTO[0]) * bel)
        out[1] = svet * (ZOLOTO[1] + (1f - ZOLOTO[1]) * bel)
        out[2] = svet * (ZOLOTO[2] + (1f - ZOLOTO[2]) * bel)
        out[3] = pokr
    }

    /**
     * GLSL ES 2/3 (без версии и точности — их ставит программа): функция svet(uv, aspekt, t, vid) → vec4(свет, покрытие).
     * Смешение: glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA) и на выход vec4(старое · покрытие + свет, покрытие).
     */
    val GLSL = """
        const vec3 SV_ZOLOTO = vec3(1.0, 0.80, 0.40);
        float svPlavno(float t) { float x = clamp(t, 0.0, 1.0); float y = -2.0 * x + 2.0;
            return x < 0.5 ? 4.0 * x * x * x : 1.0 - y * y * y / 2.0; }
        vec4 svet(vec2 uv, float aspekt, float t, float vid) {
            float tt = clamp(t, 0.0, 1.0);
            vec2 dd = vec2((uv.x - 0.5) * aspekt, uv.y - 0.5);
            float d = length(dd) / sqrt(0.25 * aspekt * aspekt + 0.25);
            float kraj = max(abs(uv.x - 0.5), abs(uv.y - 0.5)) * 2.0;
            float sinT = sin(3.14159265 * tt);
            float sv; float pokr; float bel;
            if (vid > 0.5) {
                sv = exp(-(1.0 - kraj) / 0.025) * sinT * 0.55 + 0.06 * sinT; pokr = 0.0; bel = 0.0;
            } else {
                float e = svPlavno(tt);
                float r = e * 1.15;
                float q = d - r;
                float gasnet = 1.0 - tt * tt * tt;
                float w1 = 0.012 + 0.02 * (1.0 - e);
                float liniya = exp(-(q / w1) * (q / w1)) * 0.8 * gasnet;
                float oreol = exp(-(q / 0.08) * (q / 0.08)) * 0.25 * gasnet;
                float serd = 0.2 * exp(-d * d * 40.0) * sin(3.14159265 * min(1.0, tt * 1.8));
                float kajma = exp(-(1.0 - kraj) / 0.02) * sinT * 0.3;
                pokr = smoothstep(r - 0.04, r + 0.04, d) * (1.0 - smoothstep(0.85, 1.0, tt));
                sv = liniya + oreol + serd + kajma;
                bel = liniya * liniya * liniya;
            }
            return vec4(sv * mix(SV_ZOLOTO, vec3(1.0), bel), pokr);
        }
    """.trimIndent() + "\n"

    /** Когда идёт переход: старт, вид. Без потоков — время спрашивают при каждом кадре. */
    class Tajmer {
        @Volatile private var nachalo = -1L
        @Volatile var vid = VHOD; private set
        fun start(nowMs: Long, v: Int) { vid = v; nachalo = nowMs }
        fun stop() { nachalo = -1L }
        /** 0…1 — идёт; null — не идёт (и сам гаснет по окончании). */
        fun t(nowMs: Long): Float? {
            val n = nachalo
            if (n < 0) return null
            val x = (nowMs - n).toFloat() / dlitMs(vid)
            if (x >= 1f) { nachalo = -1L; return null }
            return x.coerceAtLeast(0f)
        }
        val idet: Boolean get() = nachalo >= 0
    }
}
