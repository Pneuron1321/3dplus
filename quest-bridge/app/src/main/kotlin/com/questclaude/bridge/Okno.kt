package com.questclaude.bridge

import kotlin.math.roundToInt

/**
 * Где окно камеры в кадре эфира — чистая арифметика (проверяется на столе). Начало координат —
 * внизу слева, как в GL. Отступ снизу/сверху — 3 % высоты кадра (или вплотную); сбоку — свой,
 * в процентах ширины (2.3.8, Александр 11.10: «камеру на пару сантиметров от правого края, а по
 * низу вплотную» — 4 % ширины, 77 точек в 1080p, около 2 см на мониторе); окно не выше 90 % кадра.
 *
 * Поворот (2.3.3, Александр 11.10: «снимаю на айфон вертикально — поверни картинку на 90° по
 * часовой, до угла и на 15 % больше»): картинка камеры поворачивается в окне на 90/180/270° по
 * часовой; размер — по длинной стороне окна, так что повёрнутое окно той же величины, только стоя.
 */
object Okno {
    /** rezhim: ugol — в углу, krupno — камера во весь кадр (с полями), skryt — нет окна.
     *  gde: первая буква p/l — справа/слева, вторая n/v — внизу/вверху. dolya — длинная сторона
     *  окна в долях ширины кадра. povorot — 0/90/180/270° по часовой. vplotnuyu — без отступа снизу
     *  (сверху). sboku — отступ от бокового края, % ширины кадра (0 — вплотную). */
    class Vid(val rezhim: String = "ugol", val gde: String = "pn", val dolya: Float = 0.25f,
              val povorot: Int = 0, val vplotnuyu: Boolean = false, val sboku: Float = SBOKU,
              val ramka: FloatArray = floatArrayOf(70f, 70f, 96f, 100f), val bylo: String = "ugol", prizh: Int = -1) {
        /** ramka — окно «svoe» (2.8.1): левый, верхний, правый, нижний край в % кадра от левого верхнего угла; 2.8.42 —
         *  может выходить за кадр на срезанное (видимая картинка — всегда в кадре).
         *  bylo — каким окно было до «скрыть камеру» (2.8.42): «показать» вернёт его же.
         *  prizh — к каким краям кадра прижата видимая картинка (биты Л 1, В 2, П 4, Н 8): срезали или вернули край — у
         *  этих краёв она остаётся вплотную. Не задано — по касанию рамки. */
        val prizh: Int = if (prizh >= 0) prizh else kasaniya(ramka)

        override fun toString() = "$rezhim $gde $dolya $povorot ${if (vplotnuyu) 0 else 1} $sboku " +
            ramka.joinToString(",") { "%.2f".format(java.util.Locale.ROOT, it) } + " $bylo $prizh"

        /** То же окно с другим видом и рамкой. */
        fun s(rezhim: String = this.rezhim, ramka: FloatArray = this.ramka, bylo: String = this.bylo,
              prizh: Int = if (ramka === this.ramka) this.prizh else -1) =
            Vid(rezhim, gde, dolya, povorot, vplotnuyu, sboku, ramka, bylo, prizh)

        companion object {
            val REZHIMY = setOf("ugol", "krupno", "skryt", "svoe")
            /** Окно «svoe» не меньше стольких % кадра по каждой стороне. */
            const val SVOE_MIN = 5f
            val UGLY = setOf("pn", "ln", "pv", "lv")
            val POVOROTY = setOf(0, 90, 180, 270)
            const val MIN = 0.1f
            const val MAX = 0.5f
            /** Каких краёв кадра касается прямоугольник (Л, В, П, Н в %): биты Л 1, В 2, П 4, Н 8. */
            fun kasaniya(r: FloatArray, u: Float = 0.06f) = (if (kotlin.math.abs(r[0]) <= u) 1 else 0) or
                (if (kotlin.math.abs(r[1]) <= u) 2 else 0) or (if (kotlin.math.abs(r[2] - 100f) <= u) 4 else 0) or
                (if (kotlin.math.abs(r[3] - 100f) <= u) 8 else 0)
            /** Отступ сбоку по умолчанию (% ширины) и наибольший. */
            const val SBOKU = 4f
            const val SBOKU_MAX = 20f

            /** Из запроса /kamera/vid (v, gde, r, pov, kray=0|1, bok — % ширины, ramka=Л,В,П,Н — % кадра, окно «svoe»)
             *  поверх прежнего; чужое — прежнее. */
            fun iz(q: Map<String, String>, b: Vid): Vid {
                val rm = q["ramka"]?.let { Titry.dekod(it) }?.split(',', ';', ' ')?.mapNotNull { it.trim().replace(',', '.').toFloatOrNull() }
                    ?.takeIf { it.size == 4 && it.none { x -> x.isNaN() } }?.let { popravit(it.toFloatArray()) }
                val v = pokaz(vid0(q, b), b, q["pokaz"])
                return if (rm != null) v.s(rezhim = if (q["v"] == null) "svoe" else v.rezhim, ramka = rm) else v
            }

            /** 2.8.42 (Александр 24.12: «кнопки, которые могут скрыть, показать камеру»): pokaz=0 — скрыть и запомнить, каким
             *  было окно; pokaz=1 — вернуть его же (`v=skryt` запоминает так же). */
            private fun pokaz(v: Vid, b: Vid, p: String?): Vid = when {
                p == "0" && v.rezhim != "skryt" -> v.s(rezhim = "skryt", bylo = v.rezhim)
                p == "1" && v.rezhim == "skryt" -> v.s(rezhim = v.bylo)
                v.rezhim == "skryt" && b.rezhim != "skryt" -> v.s(bylo = b.rezhim)
                else -> v
            }

            private fun vid0(q: Map<String, String>, b: Vid): Vid = Vid(
                q["v"]?.takeIf { it in REZHIMY } ?: b.rezhim,
                q["gde"]?.takeIf { it in UGLY } ?: b.gde,
                q["r"]?.replace(',', '.')?.toFloatOrNull()?.coerceIn(MIN, MAX) ?: b.dolya,
                q["pov"]?.toIntOrNull()?.takeIf { it in POVOROTY } ?: b.povorot,
                when (q["kray"]) { "0" -> true; "1" -> false; else -> b.vplotnuyu },
                q["bok"]?.replace(',', '.')?.toFloatOrNull()?.takeIf { !it.isNaN() }?.coerceIn(0f, SBOKU_MAX) ?: b.sboku,
                b.ramka, b.bylo, b.prizh)

            /** Края в пределах кадра, окно не меньше [SVOE_MIN] %; перепутанные края — местами. */
            fun popravit(r: FloatArray): FloatArray {
                var (l, t, p, n) = listOf(minOf(r[0], r[2]), minOf(r[1], r[3]), maxOf(r[0], r[2]), maxOf(r[1], r[3]))
                l = l.coerceIn(0f, 100f - SVOE_MIN); t = t.coerceIn(0f, 100f - SVOE_MIN)
                p = p.coerceIn(l + SVOE_MIN, 100f); n = n.coerceIn(t + SVOE_MIN, 100f)
                return floatArrayOf(l, t, p, n)
            }

            /** Рамка с диска: края по порядку, не меньше [SVOE_MIN]; за кадр — на срезанное (2.8.42). */
            private fun ramkaIzFayla(r: FloatArray): FloatArray {
                val l = minOf(r[0], r[2]).coerceIn(-PREDEL, PREDEL); val t = minOf(r[1], r[3]).coerceIn(-PREDEL, PREDEL)
                return floatArrayOf(l, t, maxOf(r[0], r[2]).coerceIn(l + SVOE_MIN, 2 * PREDEL), maxOf(r[1], r[3]).coerceIn(t + SVOE_MIN, 2 * PREDEL))
            }
            private const val PREDEL = 1000f

            /** Из строки файла «ugol pn 0.25 90 1 4.0 70,70,96,100 ugol» (старые — без поворота, края, отступа сбоку, рамки
             *  и «каким было до скрытия»). */
            fun izStroki(s: String): Vid {
                val p = s.trim().split(' ')
                val v = iz(listOf("v", "gde", "r", "pov", "kray", "bok").mapIndexed { i, k -> k to p.getOrElse(i) { "" } }.toMap(), Vid())
                val rm = p.getOrNull(6)?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 4 && it.none { x -> x.isNaN() } }
                return v.s(ramka = rm?.let { ramkaIzFayla(it.toFloatArray()) } ?: v.ramka,
                    bylo = p.getOrNull(7)?.takeIf { it in REZHIMY && it != "skryt" } ?: "ugol",
                    prizh = p.getOrNull(8)?.toIntOrNull()?.takeIf { it in 0..15 } ?: -1)
            }
        }
    }

    /** x, y, ширина, высота окна в кадре w×h; ar — ширина/высота картинки камеры (уже повёрнутой). */
    fun mesto(w: Int, h: Int, ar: Float, v: Vid): IntArray {
        if (v.rezhim == "svoe") {                             // 2.8.1: края в % кадра (сверху вниз), GL — от низа
            val r = v.ramka
            val x = (w * r[0] / 100f).roundToInt()
            val cw = (w * r[2] / 100f).roundToInt() - x
            val verh = (h * r[1] / 100f).roundToInt()
            val ch = (h * r[3] / 100f).roundToInt() - verh
            return intArrayOf(x, h - verh - ch, cw, ch)
        }
        if (v.rezhim == "krupno") {
            var cw = w
            var ch = (w / ar).toInt()
            if (ch > h) { ch = h; cw = (h * ar).toInt() }
            return intArrayOf((w - cw) / 2, (h - ch) / 2, cw, ch)
        }
        val m = if (v.vplotnuyu) 0 else h * 3 / 100            // снизу / сверху
        val mx = (w * v.sboku / 100f).roundToInt()            // сбоку
        val dlina = (w * v.dolya).toInt()                     // длинная сторона окна
        var cw = if (ar >= 1f) dlina else (dlina * ar).toInt()
        var ch = if (ar >= 1f) (dlina / ar).toInt() else dlina
        val maxH = h * 9 / 10 - 2 * m
        if (ch > maxH) { ch = maxH; cw = (ch * ar).toInt() }
        cw = minOf(cw, w - mx)
        val x = if (v.gde.startsWith("l")) mx else w - cw - mx
        val y = if (v.gde.endsWith("n")) m else h - ch - m
        return intArrayOf(x, y, cw, ch)
    }

    /**
     * 2.8.13 (Александр 24.11: «окно камеры не вплотную к левому нижнему углу, а Плюс думает, что вплотную»): при
     * вырезанном фоне края окна срезаются (Oformlenie.fonObrez, доли окна Л, В, П, Н) — срезанное прозрачно, и видимая
     * картинка отходит от края кадра. Окно сдвигается за край на срезанное: у угла «ugol» — к своему углу (отступы
     * vplotnuyu/sboku считаются от видимого края), у «svoe» — у тех краёв, которых окно касается. r — [x, y от низа, w, h].
     * 2.8.42: рамка своего окна может стоять и за краем кадра (на срезанное); видимая картинка из кадра не уходит — срез
     * вернули, и окно само отодвинулось внутрь.
     */
    fun sdvigObrezki(r: IntArray, w: Int, h: Int, v: Vid, z0: FloatArray?): IntArray {
        val z = z0 ?: FloatArray(4)
        if (v.rezhim == "krupno" || v.rezhim != "svoe" && z.all { it <= 0f }) return r
        val zl = (r[2] * z[0]).roundToInt(); val zp = (r[2] * z[2]).roundToInt()
        val zv = (r[3] * z[1]).roundToInt(); val zn = (r[3] * z[3]).roundToInt()
        var x = r[0]; var y = r[1]
        if (v.rezhim == "svoe") {
            val pr = v.prizh
            x = os(r[0].toFloat(), r[2].toFloat(), zl.toFloat(), zp.toFloat(), w.toFloat(), pr and 1 != 0, pr and 4 != 0).roundToInt()
            y = os(r[1].toFloat(), r[3].toFloat(), zn.toFloat(), zv.toFloat(), h.toFloat(), pr and 8 != 0, pr and 2 != 0).roundToInt()
        } else {
            x += if (v.gde.startsWith("l")) -zl else zp
            y += if (v.gde.endsWith("n")) -zn else zv
        }
        return intArrayOf(x, y, r[2], r[3])
    }

    /**
     * 2.8.16 (Александр 25.11: «просил вернуть — обрезал не с той стороны; говорит, это уже полная картинка, а она явно не
     * полная»): сколько картинки камеры НЕ видно с каждой стороны, % картинки (Л, В, П, Н — как видят зрители; зеркало
     * и поворот этого не меняют: срез — в координатах окна, заполнение — поровну с двух сторон). Режут ДВЕ вещи:
     * срез краёв z (кнопки, `vid fon obrez`; доли окна) и форма своего окна — «svoe» другой формы, чем картинка, картинка
     * заполняет окно, лишнее по краям уходит (obrezka). Плюс видел только первую. Ответ — [Л, В, П, Н, и заполнение
     * Л, В, П, Н].
     */
    fun kartinka(v: Vid, ar: Float, z: FloatArray?, w: Int = 1920, h: Int = 1080): FloatArray {
        var sx = 1f; var sy = 1f
        if (v.rezhim == "svoe") {
            val m = mesto(w, h, ar, v)
            if (m[3] > 0 && ar > 0f) {
                val ok = m[2].toFloat() / m[3]
                if (ok > ar * (1 + TOCHNOST_FORMY)) sy = ar / ok else if (ok < ar * (1 - TOCHNOST_FORMY)) sx = ok / ar
            }
        }
        val zz = z ?: FloatArray(4)
        val zx = (1 - sx) / 2 * 100; val zy = (1 - sy) / 2 * 100
        return floatArrayOf(zx + zz[0] * sx * 100, zy + zz[1] * sy * 100, zx + zz[2] * sx * 100, zy + zz[3] * sy * 100,
            zx, zy, zx, zy)
    }

    /** Форма окна и картинки «одна и та же», если разница меньше 0,5 % (края окна — в целых точках). */
    const val TOCHNOST_FORMY = 0.005f

    /**
     * 2.8.16 «ПОЛНЫЙ КАДР» для формы окна: своему окну — форму картинки в том же масштабе картинки: срезанное
     * заполнением возвращается, окно растёт по той стороне, где резало. Прижато к краям кадра, которых касалось, иначе —
     * от середины; не влезает в кадр — уменьшается целиком. Остальные виды — как есть (там картинка и так целиком).
     */
    fun polnyj(v: Vid, ar: Float, z0: FloatArray? = null, w: Int = 1920, h: Int = 1080): Vid {
        if ((if (v.rezhim == "skryt") v.bylo else v.rezhim) != "svoe" || ar <= 0f) return v
        val z = z0 ?: FloatArray(4)
        val r = oknoSeychas(v, ar, z, w, h)                    // 2.8.42: где окно стоит (срезанное бывает за кадром)
        val vi = vidnaya(r, z)                                 // края кадра касается видимая картинка
        var cw = (r[2] - r[0]) * w / 100f; var ch = (r[3] - r[1]) * h / 100f
        if (cw <= 0f || ch <= 0f) return v
        val ok = cw / ch
        val taZhe = ok <= ar * (1 + TOCHNOST_FORMY) && ok >= ar * (1 - TOCHNOST_FORMY)
        if (taZhe && r[0] >= -0.05f && r[1] >= -0.05f && r[2] <= 100.05f && r[3] <= 100.05f) return v
        if (!taZhe) { if (ok > ar) ch = cw / ar else cw = ch * ar }
        val k = minOf(1f, w / cw, h / ch); cw *= k; ch *= k
        fun vdol(a: Float, b: Float, va: Float, vb: Float, nov: Float, ves: Float): Pair<Float, Float> {
            val u = ves * 0.002f
            var (n0, n1) = when {
                va <= u && vb < ves - u -> 0f to nov                     // касалось начала — от него
                vb >= ves - u && va > u -> ves - nov to ves              // касалось конца — от него
                else -> ((a + b) - nov) / 2 to ((a + b) + nov) / 2       // иначе — от середины
            }
            if (n0 < 0f) { n1 -= n0; n0 = 0f }
            if (n1 > ves) { n0 -= n1 - ves; n1 = ves }
            return n0 to n1
        }
        val (l, p) = vdol(r[0] * w / 100f, r[2] * w / 100f, vi[0] * w / 100f, vi[2] * w / 100f, cw, w.toFloat())
        val (t, b) = vdol(r[1] * h / 100f, r[3] * h / 100f, vi[1] * h / 100f, vi[3] * h / 100f, ch, h.toFloat())
        return v.s(ramka = Vid.popravit(floatArrayOf(l * 100f / w, t * 100f / h, p * 100f / w, b * 100f / h)))
    }

    /**
     * Одна ось своего окна: откуда начать. a — начало, d — длина, z0 и z1 — срезано с начала и с конца, ves — кадр; nach и
     * kon — к какому краю кадра прижата видимая картинка (2.8.13: срезали край — она всё равно вплотную). Видимая часть
     * оказалась за кадром (срез вернули) — окно отходит внутрь (2.8.42).
     */
    private fun os(a: Float, d: Float, z0: Float, z1: Float, ves: Float, nach: Boolean, kon: Boolean): Float {
        var x = if (nach && !kon) -z0 else if (kon && !nach) ves - d + z1 else a
        val v0 = x + z0; val v1 = x + d - z1
        if (v1 - v0 <= ves * 1.001f) { if (v0 < 0f) x -= v0 else if (v1 > ves) x -= v1 - ves }
        return x
    }

    /** Окно целиком (со срезанными краями) там, где оно стоит на самом деле: Л, В, П, Н в % кадра; скрытое — каким вернётся. */
    fun oknoSeychas(v: Vid, ar: Float, z0: FloatArray?, w: Int = 1920, h: Int = 1080): FloatArray {
        val z = z0 ?: FloatArray(4)
        val t = if (v.rezhim == "skryt") v.s(rezhim = v.bylo) else v
        if (t.rezhim == "svoe") {                              // без округления до точек: «сдвинь» туда и обратно — то же место
            val r = t.ramka; val dx = r[2] - r[0]; val dy = r[3] - r[1]
            val pr = t.prizh
            val x = os(r[0], dx, dx * z[0], dx * z[2], 100f, pr and 1 != 0, pr and 4 != 0)
            val y = os(r[1], dy, dy * z[1], dy * z[3], 100f, pr and 2 != 0, pr and 8 != 0)
            return floatArrayOf(x, y, x + dx, y + dy)
        }
        val m = sdvigObrezki(mesto(w, h, ar, t), w, h, t, z)
        return floatArrayOf(m[0] * 100f / w, (h - m[1] - m[3]) * 100f / h, (m[0] + m[2]) * 100f / w, (h - m[1]) * 100f / h)
    }

    /** Видимая часть окна [r] (Л, В, П, Н в %) без срезанных краёв. */
    private fun vidnaya(r: FloatArray, z: FloatArray): FloatArray {
        val dx = r[2] - r[0]; val dy = r[3] - r[1]
        return floatArrayOf(r[0] + dx * z[0], r[1] + dy * z[1], r[2] - dx * z[2], r[3] - dy * z[3])
    }

    /** Окно, у которого видимая часть — [vi], а края срезаны на [z] (доли окна). */
    private fun oknoPo(vi: FloatArray, z: FloatArray): FloatArray {
        val dx = (vi[2] - vi[0]) / maxOf(0.05f, 1f - z[0] - z[2]); val dy = (vi[3] - vi[1]) / maxOf(0.05f, 1f - z[1] - z[3])
        val l = vi[0] - dx * z[0]; val t = vi[1] - dy * z[1]
        return floatArrayOf(l, t, l + dx, t + dy)
    }

    /**
     * 2.8.42 (Александр 24.12: «обрезать можно, а вернуть назад нельзя»): срезать или вернуть край картинки. i — сторона
     * (0 Л, 1 В, 2 П, 3 Н), n — сколько: больше нуля — срезать (% окна), меньше — вернуть. Возврат находит всё, что режет:
     * сначала срез края; его нет, а картинку режет форма своего окна (она режет с двух сторон поровну) — форма становится
     * обычным срезом (на экране ничего не меняется), и с этой стороны возвращается своё. Ответ — вид и срез (доли).
     */
    fun srez(v: Vid, ar: Float, z0: FloatArray, i: Int, n: Float, maks: Float = 0.45f): Pair<Vid, FloatArray> {
        val z = z0.copyOf()
        if (i !in 0..3 || n == 0f || n.isNaN()) return v to z
        val okno = if (v.rezhim == "skryt") v.s(rezhim = v.bylo) else v
        val svoe = okno.rezhim == "svoe" && ar > 0f
        val r = if (svoe) oknoSeychas(okno, ar, z) else v.ramka
        val vi = if (svoe) vidnaya(r, z) else r
        if (n > 0 || z[i] > 0.0005f) {
            z[i] = (z[i] + n / 100f).coerceIn(0f, maks)
            return (if (svoe) vmestit(v.s(ramka = r, prizh = Vid.kasaniya(vi)), z) else v) to z
        }
        if (!svoe) return v to z
        val k = kartinka(okno, ar, z)
        if (k[i] < 0.5f) return v to z                          // с этой стороны картинка уже вся
        val cw = (r[2] - r[0]) * 1920f / 100f; val ch = (r[3] - r[1]) * 1080f / 100f
        val w = if (cw / ch > ar) cw else ch * ar               // картинка целиком в нынешнем масштабе, точки 1080p
        val dx = w * 100f / 1920f; val dy = w / ar * 100f / 1080f
        val sx = (r[0] + r[2]) / 2; val sy = (r[1] + r[3]) / 2
        val nz = FloatArray(4) { (k[it] / 100f).coerceIn(0f, maks) }
        nz[i] = (nz[i] + n / 100f).coerceAtLeast(0f)
        return vmestit(v.s(ramka = floatArrayOf(sx - dx / 2, sy - dy / 2, sx + dx / 2, sy + dy / 2), prizh = Vid.kasaniya(vi)), nz) to nz
    }

    /** Своё окно, видимая часть которого больше кадра (вернули край у окна во весь кадр), — меньше целиком, чтобы влезла. */
    private fun vmestit(v: Vid, z: FloatArray): Vid {
        val r = v.ramka; val vi = vidnaya(r, z)
        val k = minOf(1f, 100f / (vi[2] - vi[0]), 100f / (vi[3] - vi[1]))
        if (k > 0.9995f) return v
        val cx = (vi[0] + vi[2]) / 2; val cy = (vi[1] + vi[3]) / 2
        return v.s(ramka = floatArrayOf(cx + (r[0] - cx) * k, cy + (r[1] - cy) * k, cx + (r[2] - cx) * k, cy + (r[3] - cy) * k), prizh = v.prizh)
    }

    /**
     * 2.8.42: картинку повернули на четверть — своё окно поворачивается вместе с ней (та же длинная сторона, та же
     * середина, у края — вплотную), а не режет её с двух сторон. z — срез (остаётся как был).
     */
    fun povernut(v: Vid, ar0: Float, z: FloatArray): Vid {
        val okno = if (v.rezhim == "skryt") v.s(rezhim = v.bylo) else v
        if (okno.rezhim != "svoe" || ar0 <= 0f) return v
        val r = oknoSeychas(okno, ar0, z)
        val k = 1920f / 1080f
        var dx = (r[3] - r[1]) / k; var dy = (r[2] - r[0]) * k
        val m = minOf(1f, 100f / dx, 100f / dy); dx *= m; dy *= m
        val cx = (r[0] + r[2]) / 2; val cy = (r[1] + r[3]) / 2
        val vi = vidnaya(r, z)
        return v.s(ramka = floatArrayOf(cx - dx / 2, cy - dy / 2, cx + dx / 2, cy + dy / 2), prizh = Vid.kasaniya(vi))
    }

    /** Видимая часть окна (без срезанных краёв), [x, y от низа, w, h]. */
    fun vidimoe(r: IntArray, z: FloatArray?): IntArray {
        if (z == null || z.all { it <= 0f }) return r
        val zl = (r[2] * z[0]).roundToInt(); val zp = (r[2] * z[2]).roundToInt()
        val zv = (r[3] * z[1]).roundToInt(); val zn = (r[3] * z[3]).roundToInt()
        return intArrayOf(r[0] + zl, r[1] + zn, maxOf(1, r[2] - zl - zp), maxOf(1, r[3] - zv - zn))
    }

    /** Пропорции окна для картинки камеры kw×kh, повёрнутой на [povorot]. */
    fun proporcii(kw: Int, kh: Int, povorot: Int): Float =
        if (povorot == 90 || povorot == 270) kh.toFloat() / kw else kw.toFloat() / kh

    /**
     * Матрица текстурных координат (по столбцам, как у GL): точка окна (u, v) → точка картинки
     * камеры, повёрнутой на [povorot]° по часовой. Умножается справа на матрицу SurfaceTexture.
     * 90°: верх картинки — у правого края окна: берём (1 − v, u).
     */
    fun povorot(povorot: Int): FloatArray = when (povorot) {
        90 -> floatArrayOf(0f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f)
        180 -> floatArrayOf(-1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
        270 -> floatArrayOf(0f, -1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        else -> floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    }

    /** Края окна сейчас, в % кадра (Л, В, П, Н сверху вниз) — для «растяни / сдвинь» из любого вида (2.8.1). */
    fun ramkaSeychas(v: Vid, ar: Float, w: Int = 1920, h: Int = 1080): FloatArray = oknoSeychas(v, ar, null, w, h)

    /**
     * Голосом (2.8.1, Александр 30.10: «растяни влево настолько-то, вниз, вправо… в процентах»):
     * rastyani=vlevo:10 — левый край на 10 % ширины кадра левее (минус — правее, «сожми»); vpravo/vverh/vniz — так же;
     * sdvin=vniz:5 — всё окно на 5 % высоты вниз; masshtab=1.15 — больше на 15 %. Результат — окно «svoe».
     * 2.8.42: тянем и двигаем ВИДИМУЮ картинку (со срезанными краями окно при первом «сдвинь» прыгало на срезанное);
     * «больше» форму не меняет — раньше у края кадра окно упиралось, меняло форму, и картинку резало с двух сторон, а
     * «меньше» её уже не возвращало; стояло вплотную к краю — вплотную и остаётся. Скрытое остаётся скрытым.
     */
    fun izmenit(v: Vid, q: Map<String, String>, ar: Float, z0: FloatArray? = null): Vid {
        val ops = listOf("rastyani", "sdvin", "masshtab").filter { q[it] != null }
        if (ops.isEmpty()) return v
        val z = z0 ?: FloatArray(4)
        var r = vidnaya(oknoSeychas(v, ar, z), z)
        fun vPredelah(x: Float, a: Float, b: Float) = if (a > b) (a + b) / 2 else x.coerceIn(a, b)
        for (op in ops) {
            val arg = Titry.dekod(q[op] ?: "")
            if (op == "masshtab") {
                val k0 = arg.replace(',', '.').toFloatOrNull()?.takeIf { it > 0f && !it.isNaN() } ?: continue
                val pw = r[2] - r[0]; val ph = r[3] - r[1]
                val k = minOf(k0, 100f / pw, 100f / ph).let { if (it < 1f) maxOf(it, minOf(1f, Vid.SVOE_MIN / minOf(pw, ph))) else it }
                fun vdol(a: Float, b: Float): Pair<Float, Float> {
                    val d = (b - a) * k
                    val n0 = if (a <= 0.2f && b < 99.8f) a else if (b >= 99.8f && a > 0.2f) b - d else (a + b - d) / 2
                    val s = vPredelah(n0, 0f, 100f - d)
                    return s to s + d
                }
                val (l, p) = vdol(r[0], r[2]); val (t, n) = vdol(r[1], r[3])
                r = floatArrayOf(l, t, p, n)
                continue
            }
            val chasti = arg.split(':', limit = 2)
            val kuda = chasti[0]
            val skolko = chasti.getOrNull(1)?.replace(',', '.')?.toFloatOrNull()
            if (skolko == null || skolko.isNaN()) continue
            if (op == "rastyani") {
                when (kuda) {                                    // сжать сильнее, чем можно, — до [SVOE_MIN], не насквозь
                    "vlevo" -> r[0] = minOf(r[0] - skolko, r[2] - Vid.SVOE_MIN)
                    "vpravo" -> r[2] = maxOf(r[2] + skolko, r[0] + Vid.SVOE_MIN)
                    "vverh" -> r[1] = minOf(r[1] - skolko, r[3] - Vid.SVOE_MIN)
                    "vniz" -> r[3] = maxOf(r[3] + skolko, r[1] + Vid.SVOE_MIN)
                }
                r = Vid.popravit(r)
            } else {
                val (dx, dy) = when (kuda) { "vlevo" -> -skolko to 0f; "vpravo" -> skolko to 0f
                    "vverh" -> 0f to -skolko; "vniz" -> 0f to skolko; else -> 0f to 0f }
                val sx = vPredelah(dx, -r[0], 100f - r[2]); val sy = vPredelah(dy, -r[1], 100f - r[3])   // не за кадр
                r[0] += sx; r[2] += sx; r[1] += sy; r[3] += sy
            }
        }
        val ramka = oknoPo(r, z); val pr = Vid.kasaniya(r)
        return if (v.rezhim == "skryt") v.s(ramka = ramka, bylo = "svoe", prizh = pr) else v.s(rezhim = "svoe", ramka = ramka, prizh = pr)
    }

    /**
     * Окно «svoe» других пропорций, чем картинка: картинка заполняет окно целиком, лишнее по краям срезается
     * (без искажения). Матрица (по столбцам) — для координат окна (u, v), до поворота; ok — ширина/высота окна.
     */
    fun obrezka(ok: Float, ar: Float): FloatArray {
        var sx = 1f; var sy = 1f
        if (ok > ar) sy = ar / ok else if (ok < ar) sx = ok / ar
        return floatArrayOf(sx, 0f, 0f, 0f, 0f, sy, 0f, 0f, 0f, 0f, 1f, 0f, (1f - sx) / 2, (1f - sy) / 2, 0f, 1f)
    }
}
