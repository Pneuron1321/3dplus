package com.questclaude.bridge

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Свой звук каждой деки (2.8.26, Александр 02.12: «нет спецэффектов… гейн, чтобы плавно, как фильтры, только ещё
 * продвинутее»): фильтр и три полосы с «убрать» (тот же DjZvuk, что у общего пульта, без эха) и один эффект в такт —
 *  - ЭХО: повтор через долю × [dolya] с затуханием;
 *  - ФЛЭНДЖЕР: «реактивный» свист — задержка 1–7 мс качается за 4 доли;
 *  - РЕВЕРБ: зал (4 гребёнки + 2 всепропускающих, Шрёдер);
 *  - ГЕЙТ: звук рубится в такт (доля × [dolya]), край мягкий;
 *  - КРАШ: грубее — меньше разрядов и частоты (8-бит);
 *  - ШУМ: белый шум взлетает фильтром — нагнетание перед дропом.
 * [sila] 0…1 — плавная ручка эффекта (смесь и глубина вместе); [vkl] — включён. Включение и выключение — плавно, без щелчка.
 * Обычная JVM — DekaFxTest.
 */
class DekaFx(private val rate: Int = Vstavka.RATE) {
    val eq = DjZvuk(rate)
    @Volatile var tip = NET
    @Volatile var sila = 0.5f
    @Volatile var dolya = 0.5                     // доли: 1/8 … 4
    @Volatile var vkl = false
    /** 2.8.28 «РЕЖИМ»: обход — полосы, фильтр и эффект деки молчат, ручки стоят (FonMiks.obhod ставит всем сразу). */
    @Volatile var obhod = false
        set(v) { field = v; eq.obhod = v }

    private var mix = 0f                          // плавное включение
    // эхо
    private val eho = Array(2) { FloatArray(rate * 2) }
    private var ehoW = 0
    // флэнджер
    private val fl = Array(2) { FloatArray(1024) }
    private var flW = 0
    private var lfo = 0.0
    // реверб
    private val combD = intArrayOf(1557, 1617, 1491, 1422)
    private val comb = Array(2) { c -> Array(4) { FloatArray(combD[it] + c * 23) } }
    private val combI = Array(2) { IntArray(4) }
    private val combLp = Array(2) { FloatArray(4) }
    private val apD = intArrayOf(556, 441)
    private val ap = Array(2) { c -> Array(2) { FloatArray(apD[it] + c * 23) } }
    private val apI = Array(2) { IntArray(2) }
    // гейт, краш, шум
    private var faza = 0.0
    private val derzh = FloatArray(2)
    private var derzhN = 0
    private val rnd = java.util.Random(7)
    private val shumS = Array(2) { FloatArray(2) }

    fun neytralno(): Boolean = eq.neytralno() && (!vkl || obhod) && mix < 1e-4f

    fun sbros() { eq.sbros(); vkl = false; tip = NET; sila = 0.5f; dolya = 0.5 }

    /** Обработать кусок деки на месте; [periodKadrov] — доля трека с темпом (0 — ритма нет: доля 0,5 с). */
    fun obrabotat(l: FloatArray, r: FloatArray, n: Int, periodKadrov: Double) {
        if (!eq.neytralno()) eq.obrabotat(l, r, n)
        val cel = if (vkl && tip != NET && !obhod) 1f else 0f
        if (cel == 0f && mix < 1e-4f) { mix = 0f; return }
        val per = if (periodKadrov > 0) periodKadrov else rate * 0.5
        val s = sila.coerceIn(0f, 1f)
        val shagMix = n / (rate * 0.03f)                                    // 30 мс — без щелчка
        val m0 = mix
        mix = if (cel > mix) min(cel, mix + shagMix) else max(cel, mix - shagMix)
        for (j in 0 until n) {
            val m = m0 + (mix - m0) * j / n
            val x0 = l[j]; val x1 = r[j]
            val y = effekt(x0, x1, s, per)
            l[j] = x0 + (y[0] - x0) * m
            r[j] = x1 + (y[1] - x1) * m
        }
    }

    private val vyh = FloatArray(2)

    private fun effekt(xl: Float, xr: Float, s: Float, per: Double): FloatArray {
        when (tip) {
            EHO -> {
                val d = (per * dolya).toInt().coerceIn(64, eho[0].size - 1)
                val fb = 0.25f + 0.55f * s
                for (c in 0..1) {
                    val x = if (c == 0) xl else xr
                    val b = eho[c]
                    val z = b[(ehoW - d + b.size) % b.size]
                    b[ehoW] = x + z * fb
                    vyh[c] = x + z * (0.35f + 0.5f * s)
                }
                ehoW = (ehoW + 1) % eho[0].size
            }
            FLANGER -> {
                lfo += 1.0 / (per * 4)
                if (lfo >= 1) lfo -= 1.0
                val zad = (0.001 + 0.006 * (0.5 + 0.5 * sin(2 * PI * lfo))) * rate
                val fb = 0.3f + 0.55f * s
                for (c in 0..1) {
                    val x = if (c == 0) xl else xr
                    val b = fl[c]
                    val pos = flW - zad
                    val i0 = floor(pos).toInt(); val f = (pos - i0).toFloat()
                    val a = b[(i0 + b.size * 4) % b.size]; val a1 = b[(i0 + 1 + b.size * 4) % b.size]
                    val z = a + (a1 - a) * f
                    b[flW] = x + z * fb
                    vyh[c] = (x + z) * 0.7f
                }
                flW = (flW + 1) % fl[0].size
            }
            REVERB -> {
                val kom = 0.78f + 0.18f * s                                  // длина хвоста
                for (c in 0..1) {
                    val x = (if (c == 0) xl else xr) * 0.25f
                    var sum = 0f
                    for (k in 0..3) {
                        val b = comb[c][k]; val i = combI[c][k]
                        val o = b[i]
                        combLp[c][k] = o * 0.75f + combLp[c][k] * 0.25f
                        b[i] = x + combLp[c][k] * kom
                        combI[c][k] = (i + 1) % b.size
                        sum += o
                    }
                    for (k in 0..1) {
                        val b = ap[c][k]; val i = apI[c][k]
                        val o = b[i]
                        b[i] = sum + o * 0.5f
                        sum = o - sum * 0.5f
                        apI[c][k] = (i + 1) % b.size
                    }
                    val dry = if (c == 0) xl else xr
                    vyh[c] = dry * (1f - 0.4f * s) + sum * (0.6f + 0.8f * s)
                }
            }
            GEJT -> {
                faza += 1.0 / (per * dolya)
                if (faza >= 1) faza -= floor(faza)
                val otkryto = faza < 0.5
                val kray = min(faza, abs(faza - 0.5)) * per * dolya          // кадров до края — мягко 2 мс
                val g0 = if (otkryto) 1f else 1f - s
                val g = if (kray < rate * 0.002) (1f - s * 0.5f).coerceAtLeast(g0.coerceAtMost(1f)) else g0
                vyh[0] = xl * g; vyh[1] = xr * g
            }
            KRASH -> {
                val shagN = (1 + (s * 15).toInt())                            // частота ÷ 1…16
                if (derzhN <= 0) {
                    val bit = (16 - (s * 11).toInt()).coerceAtLeast(4)
                    val q = (1 shl (16 - bit)).toFloat()
                    derzh[0] = floor(xl / q) * q; derzh[1] = floor(xr / q) * q
                    derzhN = shagN
                }
                derzhN--
                vyh[0] = derzh[0]; vyh[1] = derzh[1]
            }
            SHUM -> {
                val f = (0.02 + 0.6 * s * s).toFloat()                       // частота среза растёт с силой
                for (c in 0..1) {
                    val w = (rnd.nextFloat() * 2f - 1f) * 9000f * s
                    val st = shumS[c]
                    st[0] += f * (w - st[0])                                  // НЧ → вычитаем: верх растёт
                    val hp = w - st[0]
                    vyh[c] = (if (c == 0) xl else xr) + hp * 0.6f
                }
            }
            else -> { vyh[0] = xl; vyh[1] = xr }
        }
        return vyh
    }

    fun json(): String = "{\"tip\":\"${IMENA_ID[tip]}\",\"sila\":${String.format(Locale.ROOT, "%.2f", sila)},\"dolya\":$dolya,\"vkl\":$vkl," +
        "\"filtr\":${f(eq.filtr)},\"nizkie\":${f(eq.nizkie)},\"srednie\":${f(eq.srednie)},\"vysokie\":${f(eq.vysokie)}," +
        "\"kill\":[${eq.kill.joinToString(",")}]}"

    private fun f(v: Float) = String.format(Locale.ROOT, "%.2f", v)

    companion object {
        const val NET = 0; const val EHO = 1; const val FLANGER = 2; const val REVERB = 3; const val GEJT = 4; const val KRASH = 5; const val SHUM = 6
        val IMENA = listOf("—", "ЭХО", "ФЛЭНДЖЕР", "РЕВЕРБ", "ГЕЙТ", "КРАШ", "ШУМ")
        val IMENA_ID = listOf("net", "eho", "flanger", "reverb", "gejt", "krash", "shum")
        /** Доли эффекта и петли — по кругу кнопкой ‹ ›. */
        val DOLI = doubleArrayOf(0.125, 0.25, 0.5, 1.0, 2.0, 4.0)
        fun dolyaStr(d: Double): String = when {
            d >= 1 -> d.toInt().toString()
            else -> "1/${(1 / d).toInt()}"
        }
        fun tipIz(s: String?): Int? = IMENA_ID.indexOf(s?.lowercase(Locale.ROOT)).takeIf { it >= 0 }
    }
}
