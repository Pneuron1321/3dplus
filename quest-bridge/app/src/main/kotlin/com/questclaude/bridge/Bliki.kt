package com.questclaude.bridge

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Блики на фоне камеры (2.8.27, Александр 03.12: «у меня отсвечивает в некоторых местах на экране камеры — вырежи эти
 * кусочки»). Лампа отсвечивает в зелёной ткани: пятно почти белое (в эфире ~246,246,218), зелёного в нём нет — вырез
 * фона его оставляет.
 *
 * Поиск: мост снимает кадр камеры (240 точек по длинной стороне) и ищет светлые серые пятна (не кожа), которые со всех
 * сторон окружены фоном — так лицо, шлем, кепка и одежда не попадают (вокруг них — Александр, а не фон). Найденное —
 * места («зоны») в долях картинки камеры: x, y — левый нижний угол (как у GL), w, h. В зонах шейдер развилки вырезает
 * светлое серое, кроме кожи (тот же [blik], что здесь). Картинка камеры, а не окно: двигай и меняй окно — зоны на месте.
 * Сдвинул штатив или лампу — найти заново. Обычная JVM — BlikiTest.
 */
object Bliki {
    const val MAKS = 6
    /** Запас вокруг пятна, доля картинки. */
    const val ZAPAS = 0.012f
    /** Пятно больше этой доли кадра — не блик (стена, человек в белом). */
    const val MAKS_DOLYA = 0.06f
    /** Сколько каймы пятна должно быть фоном. */
    const val KAJMA_FON = 0.6f

    /** «Насколько это фон» — как в шейдере развилки (fonnost). [sin] — синий фон. */
    fun fonnost(r: Float, g: Float, b: Float, sin: Boolean): Float {
        val f = if (sin) b else g
        val o = if (sin) g else b
        val n = max(f, 0.12f)
        val t = ((f - r) / n - 0.5f) / 0.2f
        val s = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        val sosed = 0.75f + (0.55f - 0.75f) * s
        return (f - max(r, o * sosed)) / n
    }

    private fun gladko(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Похоже на блик: светлое, серое (мало цвета), не кожа (у кожи красного заметно больше зелёного). 0…1, как в шейдере. */
    fun blik(r: Float, g: Float, b: Float): Float {
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val svet = gladko(0.45f, 0.6f, mx)
        val seryj = 1f - gladko(0.3f, 0.45f, (mx - mn) / max(mx, 0.01f))
        val kozha = gladko(0.05f, 0.1f, r - g)
        return svet * seryj * (1f - kozha)
    }

    /**
     * Найти блики в кадре [rgba] [w]×[h] (строки снизу вверх, как отдаёт glReadPixels). [porog] — порог фона
     * (Oformlenie.fonPorog). Ответ — зоны (x, y, w, h) в долях картинки, крупные первыми, не больше [MAKS].
     */
    fun nayti(rgba: ByteArray, w: Int, h: Int, sin: Boolean, porog: Float): List<FloatArray> {
        if (w <= 0 || h <= 0 || rgba.size < w * h * 4) return emptyList()
        val n = w * h
        val fon = BooleanArray(n)
        val kand = BooleanArray(n)
        for (i in 0 until n) {
            val r = (rgba[4 * i].toInt() and 0xff) / 255f
            val g = (rgba[4 * i + 1].toInt() and 0xff) / 255f
            val b = (rgba[4 * i + 2].toInt() and 0xff) / 255f
            fon[i] = fonnost(r, g, b, sin) > porog + 0.05f
            kand[i] = !fon[i] && blik(r, g, b) > 0.5f
        }
        val metka = IntArray(n)
        val ochered = IntArray(n)
        val zony = ArrayList<FloatArray>()
        var id = 0
        for (s in 0 until n) {
            if (!kand[s] || metka[s] != 0) continue
            id++
            var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
            var nach = 0; var kon = 0
            ochered[kon++] = s; metka[s] = id
            while (nach < kon) {
                val i = ochered[nach++]
                val x = i % w; val y = i / w
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                if (x > 0 && kand[i - 1] && metka[i - 1] == 0) { metka[i - 1] = id; ochered[kon++] = i - 1 }
                if (x < w - 1 && kand[i + 1] && metka[i + 1] == 0) { metka[i + 1] = id; ochered[kon++] = i + 1 }
                if (y > 0 && kand[i - w] && metka[i - w] == 0) { metka[i - w] = id; ochered[kon++] = i - w }
                if (y < h - 1 && kand[i + w] && metka[i + w] == 0) { metka[i + w] = id; ochered[kon++] = i + w }
            }
            val ploshchad = kon
            if (ploshchad < 2 || ploshchad > MAKS_DOLYA * n) continue
            // кайма: точки в 2 от пятна, не само пятно — сколько из них фон
            var kajma = 0; var kajmaFon = 0
            for (y in max(0, y0 - 2)..min(h - 1, y1 + 2)) for (x in max(0, x0 - 2)..min(w - 1, x1 + 2)) {
                val i = y * w + x
                if (metka[i] == id) continue
                var ryadom = false
                loop@ for (dy in -2..2) for (dx in -2..2) {
                    val xx = x + dx; val yy = y + dy
                    if (xx in 0 until w && yy in 0 until h && metka[yy * w + xx] == id) { ryadom = true; break@loop }
                }
                if (!ryadom) continue
                kajma++
                if (fon[i]) kajmaFon++
            }
            if (kajma == 0 || kajmaFon < KAJMA_FON * kajma) continue
            zony += floatArrayOf((x0 - 1).toFloat() / w - ZAPAS, (y0 - 1).toFloat() / h - ZAPAS,
                (x1 - x0 + 3).toFloat() / w + 2 * ZAPAS, (y1 - y0 + 3).toFloat() / h + 2 * ZAPAS).let { prizhat(it) }
        }
        return slit(zony)
    }

    /** Зона — в пределах картинки. */
    fun prizhat(z: FloatArray): FloatArray {
        val x = z[0].coerceIn(0f, 1f); val y = z[1].coerceIn(0f, 1f)
        return floatArrayOf(x, y, (z[0] + z[2]).coerceIn(0f, 1f) - x, (z[1] + z[3]).coerceIn(0f, 1f) - y)
    }

    /** Наложенные зоны — одной; крупные первыми, не больше [MAKS]. */
    fun slit(vh: List<FloatArray>): List<FloatArray> {
        val l = vh.map { it.copyOf() }.toMutableList()
        var bylo = true
        while (bylo) {
            bylo = false
            loop@ for (i in l.indices) for (j in i + 1 until l.size) {
                val a = l[i]; val b = l[j]
                if (a[0] <= b[0] + b[2] && b[0] <= a[0] + a[2] && a[1] <= b[1] + b[3] && b[1] <= a[1] + a[3]) {
                    val x0 = min(a[0], b[0]); val y0 = min(a[1], b[1])
                    l[i] = floatArrayOf(x0, y0, max(a[0] + a[2], b[0] + b[2]) - x0, max(a[1] + a[3], b[1] + b[3]) - y0)
                    l.removeAt(j); bylo = true; break@loop
                }
            }
        }
        return l.sortedByDescending { it[2] * it[3] }.take(MAKS)
    }

    /** Зона картинки → прямоугольник в координатах текстуры камеры (x0, y0, x1, y1) через матрицу SurfaceTexture [m]. */
    fun vTeksture(z: FloatArray, m: FloatArray): FloatArray {
        fun tx(x: Float, y: Float) = m[0] * x + m[4] * y + m[12]
        fun ty(x: Float, y: Float) = m[1] * x + m[5] * y + m[13]
        val xs = floatArrayOf(tx(z[0], z[1]), tx(z[0] + z[2], z[1] + z[3]), tx(z[0], z[1] + z[3]), tx(z[0] + z[2], z[1]))
        val ys = floatArrayOf(ty(z[0], z[1]), ty(z[0] + z[2], z[1] + z[3]), ty(z[0], z[1] + z[3]), ty(z[0] + z[2], z[1]))
        return floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
    }

    /** Для людей и Плюса: % картинки от левого и ВЕРХНЕГО края, ширина, высота. */
    fun json(zony: List<FloatArray>): String = zony.joinToString(",", "[", "]") { z ->
        String.format(Locale.ROOT, "{\"sleva\":%.1f,\"sverhu\":%.1f,\"shirina\":%.1f,\"vysota\":%.1f}",
            z[0] * 100, (1 - z[1] - z[3]) * 100, z[2] * 100, z[3] * 100)
    }

    /** Строка «x y w h;…» (файл) ↔ зоны. */
    fun vStroku(zony: List<FloatArray>): String = zony.joinToString(";") { z -> z.joinToString(" ") { String.format(Locale.ROOT, "%.4f", it) } }
    fun izStroki(s: String): List<FloatArray> = s.split(';').mapNotNull { p ->
        p.trim().split(' ').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 4 && it.none { v -> v.isNaN() } }
            ?.toFloatArray()?.let { prizhat(it) }?.takeIf { it[2] > 0f && it[3] > 0f }
    }.take(MAKS)
}
