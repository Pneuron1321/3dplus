package com.questclaude.bridge

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Звук DJ-пульта (2.8.21, Александр 01.12: «продуманный, продвинутый диджейский пульт в мосте 2, пальцами — как
 * клавиатура Quest»). Музыка в мосте одна (плеер muzyka шлёт её кусками, FonMiks сводит) — пульт обрабатывает её
 * прямо перед громкостями, в шлем и в эфир одинаково:
 *  - [filtr] −1…1 — одна ручка, как на пультах: влево — срез высоких (low-pass 20 кГц → 150 Гц), вправо — срез низких
 *    (high-pass 20 Гц → 4 кГц), середина — без фильтра; к краям чуть «поёт» (резонанс);
 *  - [nizkie], [srednie], [vysokie] −1…1 — три полосы, как у DJ-эквалайзера (низкие — полка 200 Гц, середина — пик
 *    1 кГц, высокие — полка 2,5 кГц): −1 — убрать (−40 дБ), 0 — как есть (фильтр полосы выключен), +1 — +6 дБ;
 *    [kill] — убрать полосу кнопкой, не трогая ручку;
 *  - [eho] 0…1 — эхо (задержка [ehoMs], отзвук гаснет сам и после того, как ручку убрали);
 *  - [tishe] — «говорю поверх»: пока держат кнопку, музыка тише в [TISHE] раз.
 * Все ручки — плавно (без щелчков); всё в нуле — обработки нет вовсе. Обычная JVM — DjZvukTest.
 */
class DjZvuk(private val rate: Int = Vstavka.RATE) {
    @Volatile var filtr = 0f
    @Volatile var nizkie = 0f
    @Volatile var srednie = 0f
    @Volatile var vysokie = 0f
    /** Убрать полосу кнопкой: 0 — низкие, 1 — середина, 2 — высокие. */
    val kill = BooleanArray(3)
    @Volatile var eho = 0f
    @Volatile var ehoMs = EHO_MS
    @Volatile var tishe = false
    /**
     * 2.8.28 «РЕЖИМ» (Александр 09.12: «включить-выключить всё, что меняется в эффектах — чтобы трек играл по умолчанию,
     * без высоких и т. п.»): обход — фильтр, полосы, «убрать» и эхо молчат, ручки стоят; выключили — звучит как было.
     * Плавно (тот же ход ручек ~60 мс), «тише» — не эффект, работает.
     */
    @Volatile var obhod = false

    // плавные (то, что звучит сейчас)
    private var f = 0f
    private val gDb = floatArrayOf(0f, 0f, 0f)               // полосы сейчас, дБ
    private var gT = 1f
    private var e = 0f
    // фильтр: биквад, по каналу
    private val bq = Array(2) { FloatArray(4) }              // x1, x2, y1, y2
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f; private var a1 = 0f; private var a2 = 0f
    private var bqTip = 0                                    // 0 — нет, −1 — low-pass, 1 — high-pass
    // полосы: три биквада по каналу (полка низких, пик середины, полка высоких), x1 x2 y1 y2; коэффициенты b0 b1 b2 a1 a2
    private val eqS = Array(2) { Array(3) { FloatArray(4) } }
    private val eqK = Array(3) { floatArrayOf(1f, 0f, 0f, 0f, 0f) }
    // эхо
    private val ehoBuf = Array(2) { FloatArray(rate) }      // до 1 с
    private var ehoW = 0
    private var hvost = 0                                    // кадров отзвука после того, как эхо убрали

    /** Всё в нуле и ничего не звучит из прошлого — обработка не нужна. */
    fun neytralno(): Boolean = (obhod || abs(filtr) < 0.02f && nizkie == 0f && srednie == 0f && vysokie == 0f &&
        !kill[0] && !kill[1] && !kill[2] && eho == 0f) && abs(f) < 0.02f && gDb.all { abs(it) < 0.01f } && e < 1e-4f && hvost <= 0 &&
        !tishe && abs(gT - 1f) < 1e-3f

    /** Сбросить все ручки (кнопка «СБРОС»): звук возвращается плавно. */
    fun sbros() {
        filtr = 0f; nizkie = 0f; srednie = 0f; vysokie = 0f; eho = 0f; tishe = false
        kill.fill(false)
    }

    /** Обработать [n] кадров стерео на месте ([l], [r] — как в FonMiks, ±32768). */
    fun obrabotat(l: FloatArray, r: FloatArray, n: Int) {
        if (n <= 0) return
        val blokMs = n * 1000f / rate
        // ручки — плавно, за ~60 мс (тишина — 80 мс вниз, 400 мс вверх)
        val sh = (blokMs / 60f).coerceAtMost(1f)
        val f0 = f
        val ob = obhod
        f += ((if (ob) 0f else filtr.coerceIn(-1f, 1f)) - f) * sh
        val cel = if (ob) floatArrayOf(0f, 0f, 0f) else floatArrayOf(polosaDb(nizkie, kill[0]), polosaDb(srednie, kill[1]), polosaDb(vysokie, kill[2]))
        val eqVkl = BooleanArray(3)
        for (i in 0..2) {
            gDb[i] += (cel[i] - gDb[i]) * sh
            if (abs(gDb[i] - cel[i]) < 0.01f) gDb[i] = cel[i]
            eqVkl[i] = abs(gDb[i]) >= 0.01f
            if (eqVkl[i]) koefPolosy(i, gDb[i]) else eqS[0][i].fill(0f).also { eqS[1][i].fill(0f) }
        }
        val gT0 = gT
        val tCel = if (tishe) TISHE else 1f
        gT += (tCel - gT) * (blokMs / if (tCel < gT) 80f else 400f).coerceAtMost(1f)
        val e0 = e
        val ehoCel = if (ob) 0f else eho.coerceIn(0f, 1f)
        e += (ehoCel - e) * sh
        if (ehoCel > 0f) hvost = 3 * rate else hvost -= n

        val filtrNado = abs(f) >= 0.02f || abs(f0) >= 0.02f
        if (filtrNado) koefFiltra(f) else if (bqTip != 0) { bqTip = 0; bq.forEach { it.fill(0f) } }
        val ehoNado = e > 1e-4f || e0 > 1e-4f || hvost > 0
        val d = (ehoMs.coerceIn(60, 990) * rate / 1000)
        val fb = 0.35f + 0.3f * maxOf(e, e0)
        for (k in 0 until n) {
            val t = k.toFloat() / n
            for (c in 0..1) {
                val x0 = if (c == 0) l[k] else r[k]
                var x = x0
                for (b in 0..2) if (eqVkl[b]) {
                    val s = eqS[c][b]; val q = eqK[b]
                    val y = q[0] * x + q[1] * s[0] + q[2] * s[1] - q[3] * s[2] - q[4] * s[3]
                    s[1] = s[0]; s[0] = x; s[3] = s[2]; s[2] = if (abs(y) < 1e-20f) 0f else y
                    x = y
                }
                if (bqTip != 0) {
                    val s = bq[c]
                    val y = b0 * x + b1 * s[0] + b2 * s[1] - a1 * s[2] - a2 * s[3]
                    s[1] = s[0]; s[0] = x; s[3] = s[2]; s[2] = if (abs(y) < 1e-20f) 0f else y
                    x = y
                }
                if (ehoNado) {
                    val buf = ehoBuf[c]
                    val i = (ehoW - d + buf.size) % buf.size
                    val zap = buf[i]
                    val we = e0 + (e - e0) * t
                    buf[ehoW] = x * we + zap * fb
                    x += zap * 0.8f
                }
                x *= gT0 + (gT - gT0) * t
                if (c == 0) l[k] = x else r[k] = x
            }
            if (ehoNado) ehoW = (ehoW + 1) % ehoBuf[0].size
        }
        if (!ehoNado && hvost <= 0) { ehoBuf.forEach { it.fill(0f) }; ehoW = 0 }
    }

    /** Ручка полосы → дБ: −1 — убрана (−40), до −0,98 — до −26, 0 — 0, +1 — +6; kill — −40. */
    private fun polosaDb(v: Float, ubrana: Boolean): Float = when {
        ubrana || v <= -0.98f -> UBRAT_DB
        v < 0f -> v * 26f
        else -> v.coerceAtMost(1f) * 6f
    }

    /** Коэффициенты полосы (RBJ): 0 — полка низких 200 Гц, 1 — пик 1 кГц (Q 0,6), 2 — полка высоких 2,5 кГц. */
    private fun koefPolosy(b: Int, db: Float) {
        val A = 10.0.pow(db / 40.0)
        val f0 = when (b) { 0 -> 200.0; 1 -> 1000.0; else -> 2500.0 }
        val w0 = 2.0 * PI * f0 / rate
        val c = cos(w0); val sn = sin(w0)
        val k = eqK[b]
        if (b == 1) {
            val al = sn / (2 * 0.6)
            val a0 = 1 + al / A
            k[0] = ((1 + al * A) / a0).toFloat(); k[1] = (-2 * c / a0).toFloat(); k[2] = ((1 - al * A) / a0).toFloat()
            k[3] = (-2 * c / a0).toFloat(); k[4] = ((1 - al / A) / a0).toFloat()
            return
        }
        val al = sn / kotlin.math.sqrt(2.0)                  // наклон полки S = 1
        val sa = 2 * kotlin.math.sqrt(A) * al
        if (b == 0) {
            val a0 = (A + 1) + (A - 1) * c + sa
            k[0] = (A * ((A + 1) - (A - 1) * c + sa) / a0).toFloat(); k[1] = (2 * A * ((A - 1) - (A + 1) * c) / a0).toFloat()
            k[2] = (A * ((A + 1) - (A - 1) * c - sa) / a0).toFloat()
            k[3] = (-2 * ((A - 1) + (A + 1) * c) / a0).toFloat(); k[4] = (((A + 1) + (A - 1) * c - sa) / a0).toFloat()
        } else {
            val a0 = (A + 1) - (A - 1) * c + sa
            k[0] = (A * ((A + 1) + (A - 1) * c + sa) / a0).toFloat(); k[1] = (-2 * A * ((A - 1) + (A + 1) * c) / a0).toFloat()
            k[2] = (A * ((A + 1) + (A - 1) * c - sa) / a0).toFloat()
            k[3] = (2 * ((A - 1) - (A + 1) * c) / a0).toFloat(); k[4] = (((A + 1) - (A - 1) * c - sa) / a0).toFloat()
        }
    }

    /** Коэффициенты биквада (RBJ) для ручки v: −1 — low-pass 150 Гц, +1 — high-pass 4 кГц. */
    private fun koefFiltra(v: Float) {
        val a = abs(v).coerceIn(0f, 1f)
        val tip = if (v < 0) -1 else 1
        val fc = if (tip < 0) 20000f * (150f / 20000f).pow(a) else 20f * (4000f / 20f).pow(a)
        val q = 0.75f + 0.65f * a
        val w0 = 2.0 * PI * minOf(fc, rate * 0.45f) / rate
        val cw = cos(w0).toFloat()
        val al = (sin(w0) / (2 * q)).toFloat()
        val a0 = 1f + al
        if (tip < 0) { b0 = (1f - cw) / 2f / a0; b1 = (1f - cw) / a0; b2 = b0 }
        else { b0 = (1f + cw) / 2f / a0; b1 = -(1f + cw) / a0; b2 = b0 }
        a1 = -2f * cw / a0; a2 = (1f - al) / a0
        if (tip != bqTip) { bqTip = tip; bq.forEach { it.fill(0f) } }
    }


    /**
     * 2.8.28 (Александр 08.12: «микшеры и деки между собой не работают»): что общий пульт сейчас меняет — словами (пусто —
     * ничего). Он стоит после дек: фильтр 92 % на МИКШЕРЕ глушит и деки, а на ДЕКАХ и FX его ручек не видно — пишем там.
     */
    fun opisanie(): String {
        if (obhod) return ""                                        // «РЕЖИМ»: эффекты выключены — ничего не меняет
        val t = ArrayList<String>()
        if (abs(filtr) >= 0.02f) t += (if (filtr < 0) "фильтр: срез высоких " else "фильтр: срез низких ") + "${Math.round(abs(filtr) * 100)} %"
        val imena = listOf("низкие", "середина", "верх")
        val ubrany = listOf("низкие убраны", "середина убрана", "верх убран")
        listOf(nizkie, srednie, vysokie).forEachIndexed { i, v ->
            if (kill[i] || v <= -0.98f) t += ubrany[i]
            else if (abs(v) >= 0.01f) t += "${imena[i]} ${String.format(java.util.Locale.ROOT, "%+.0f", polosaDb(v, false)).replace('-', '−')} дБ"
        }
        if (eho > 0.005f) t += "эхо ${Math.round(eho * 100)} %"
        if (tishe) t += "«тише»"
        return t.joinToString(" · ")
    }

    /** Для /dj и окна пульта. */
    fun json(): String = "{\"filtr\":${r2(filtr)},\"nizkie\":${r2(nizkie)},\"srednie\":${r2(srednie)},\"vysokie\":${r2(vysokie)}," +
        "\"kill\":[${kill.joinToString(",")}],\"eho\":${r2(eho)},\"eho_ms\":$ehoMs,\"tishe\":$tishe}"

    /** Ручки по имени (для /dj): filtr, nizkie, srednie, vysokie −1…1; eho 0…1; eho_ms 60–990; kill_n|kill_s|kill_v, tishe 1|0;
     *  sbros=1. true — что-то поменялось. */
    fun upr(q: Map<String, String>): Boolean {
        val b = json()
        if (q["sbros"] == "1") sbros()
        fun ch(k: String) = q[k]?.replace(',', '.')?.toFloatOrNull()
        ch("filtr")?.let { filtr = it.coerceIn(-1f, 1f) }
        ch("nizkie")?.let { nizkie = it.coerceIn(-1f, 1f) }
        ch("srednie")?.let { srednie = it.coerceIn(-1f, 1f) }
        ch("vysokie")?.let { vysokie = it.coerceIn(-1f, 1f) }
        ch("eho")?.let { eho = it.coerceIn(0f, 1f) }
        q["eho_ms"]?.toIntOrNull()?.let { ehoMs = it.coerceIn(60, 990) }
        listOf("kill_n", "kill_s", "kill_v").forEachIndexed { i, k -> q[k]?.let { kill[i] = it == "1" } }
        q["tishe"]?.let { tishe = it == "1" }
        return b != json()
    }

    companion object {
        const val EHO_MS = 375
        const val TISHE = 0.3f
        const val UBRAT_DB = -40f
        private fun r2(v: Float) = String.format(java.util.Locale.ROOT, "%.2f", v)
    }
}
