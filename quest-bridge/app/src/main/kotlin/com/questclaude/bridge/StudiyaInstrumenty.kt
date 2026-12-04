package com.questclaude.bridge

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Инструменты студии (2.8.22, этап 1): всё звучащее — [Instrument] («нота вкл/выкл», «дай звук»), поэтому новый вид
 * звука — новый класс, а сетка, клавиши и пульт о нём не знают. Ручки инструмента — словарь «имя → число»: пресет —
 * это данные (JSON), их правит и Продюсер. Виды этапа 1: [BarabanSintez] (ударные формулами), [Sint] (вычитающий и
 * FM-синтезатор), [Sempler] (любой звук из пака). Голоса — заранее, в [dat] ничего не создаётся. Обычная JVM —
 * StudiyaTest.
 */
interface Instrument {
    fun notaVkl(nota: Int, sila: Float)
    fun notaVykl(nota: Int)
    fun vsyoVykl()
    /** Добавить [n] отсчётов звука в [l]/[r] с позиции [ot]. */
    fun dat(l: FloatArray, r: FloatArray, ot: Int, n: Int)
    fun zvuchit(): Boolean
}

private fun Map<String, Float>.v(k: String, d: Float) = this[k] ?: d

/**
 * Ударные формулами. Из чего звук (каждая часть со своим спадом, всё — ручки):
 * тон (синус/треугольник, частота падает ton_f0 → ton_f1 за ton_pspad мс, громкость спадает за ton_spad мс, перегруз
 * drive), шум через фильтр (shum: уровень, спад, фильтр 0 низ/1 полоса/2 верх, частота, резонанс), «металл» — 6
 * квадратов на частотах TR-808 (metal, metal_spad, metal_vch), щелчок в начале (klik), повторы-всплески (хлопок:
 * vspl штук через vspl_ms). [nota] двигает высоту (60 — как задано): томы, перкуссия по ладу.
 */
class BarabanSintez(private val p: Map<String, Float>, golosov: Int = 4) : Instrument {
    private inner class Golos {
        var zhiv = false; var t = 0; var sila = 0f; var mnozh = 1f
        var faza = 0.0; var faza2 = 0.0; val f = Svf(); val mf = Svf(); val mf2 = Svf(); val shum = Shum(0x1234567 + golosa.size * 7919)
        val metFaz = FloatArray(6)
        var tonG = 0f; var shumG = 0f; var metG = 0f; var tonF = 0f
        var glush = false
    }
    private val golosa = ArrayList<Golos>(golosov)
    init { repeat(golosov) { golosa.add(Golos()) } }

    private val tonF0 = p.v("ton_f0", 160f); private val tonF1 = p.v("ton_f1", 50f)
    private val tonPk = exp(-1.0 / (p.v("ton_pspad", 40f) * Dsp.RATE / 1000.0)).toFloat()
    private val tonK = exp(-1.0 / (p.v("ton_spad", 350f) * Dsp.RATE / 1000.0)).toFloat()
    private val ton = p.v("ton", 1f); private val tonVolna = p.v("ton_volna", 0f).toInt()
    private val ton2 = p.v("ton2", 0f); private val ton2F = p.v("ton2_f", 1.5f)
    private val drive = p.v("drive", 1f)
    private val shumU = p.v("shum", 0f)
    private val shumK = exp(-1.0 / (p.v("shum_spad", 120f) * Dsp.RATE / 1000.0)).toFloat()
    private val shumFtip = p.v("shum_f", 2f).toInt(); private val shumHz = p.v("shum_hz", 2000f); private val shumRez = p.v("shum_rez", 0.2f)
    private val metal = p.v("metal", 0f)
    private val metK = exp(-1.0 / (p.v("metal_spad", 60f) * Dsp.RATE / 1000.0)).toFloat()
    private val metVch = p.v("metal_vch", 7000f)
    private val klik = p.v("klik", 0f)
    private val vspl = p.v("vspl", 1f).toInt().coerceIn(1, 5)
    private val vsplOtst = (p.v("vspl_ms", 10f) * Dsp.RATE / 1000f).toInt()
    private val gromk = p.v("grom", 0.8f)
    private val metChast = floatArrayOf(205.3f, 304.4f, 369.6f, 522.7f, 540f, 800f)
    /** Тише −70 dB — голос свободен. */
    private val KONEC = 3e-4f

    override fun notaVkl(nota: Int, sila: Float) {
        val g = golosa.firstOrNull { !it.zhiv } ?: golosa.maxByOrNull { it.t }!!
        g.zhiv = true; g.t = 0; g.sila = sila; g.mnozh = Math.pow(2.0, (nota - 60) / 12.0).toFloat()
        g.faza = 0.0; g.faza2 = 0.0; g.tonG = 1f; g.shumG = 1f; g.metG = 1f; g.tonF = tonF0 * g.mnozh
        g.f.sbros(); g.mf.sbros(); g.mf2.sbros()
        g.f.nastroit(shumHz * g.mnozh.coerceIn(0.5f, 2f), shumRez)
        g.mf.nastroit(metVch, 0.3f); g.mf2.nastroit(metVch * 1.4f, 0.2f)
        g.metFaz.fill(0f); g.glush = false
    }

    /** Заглушить звучащее за ~3 мс (закрытый хэт глушит открытый — как у живой тарелки). */
    fun zaglushit() { for (g in golosa) if (g.zhiv) g.glush = true }

    private fun volnaTona(t: Float, dt: Float): Float = when (tonVolna) {
        1 -> 4f * abs(t - 0.5f) - 1f
        2 -> { var q = if (t < 0.5f) 1f else -1f; q += Dsp.polyBlep(t, dt); var t2 = t + 0.5f; if (t2 >= 1f) t2 -= 1f; q - Dsp.polyBlep(t2, dt) }
        else -> sin(2.0 * PI * t).toFloat()
    }

    override fun notaVykl(nota: Int) {}
    override fun vsyoVykl() {}
    override fun zvuchit() = golosa.any { it.zhiv }

    override fun dat(l: FloatArray, r: FloatArray, ot: Int, n: Int) {
        for (g in golosa) {
            if (!g.zhiv) continue
            val cel = tonF1 * g.mnozh
            for (j in ot until ot + n) {
                var s = 0f
                if (ton > 0f) {
                    g.tonF = cel + (g.tonF - cel) * tonPk
                    g.faza += g.tonF / Dsp.F_RATE
                    if (g.faza >= 1.0) g.faza -= 1.0
                    var w = volnaTona(g.faza.toFloat(), g.tonF / Dsp.F_RATE)
                    if (ton2 > 0f) {
                        g.faza2 += g.tonF * ton2F / Dsp.F_RATE
                        if (g.faza2 >= 1.0) g.faza2 -= 1.0
                        w += volnaTona(g.faza2.toFloat(), g.tonF * ton2F / Dsp.F_RATE) * ton2
                    }
                    var t = w * g.tonG * ton
                    if (drive > 1f) t = Dsp.myagko(t * drive)
                    s += t
                    g.tonG *= tonK
                }
                if (shumU > 0f) {
                    var e = g.shumG
                    if (vspl > 1) {                                   // хлопок: всплески через vspl_ms, последний — хвост
                        val k = g.t / maxOf(vsplOtst, 1)
                        e = if (k < vspl - 1) exp(-(g.t - k * vsplOtst) / (0.004f * Dsp.F_RATE)) else g.shumG
                    }
                    g.f.dalshe(g.shum.dalshe())
                    val x = when (shumFtip) { 0 -> g.f.low; 1 -> g.f.band * 2f; else -> g.f.high }
                    s += x * e * shumU
                    if (vspl <= 1 || g.t / maxOf(vsplOtst, 1) >= vspl - 1) g.shumG *= shumK
                }
                if (metal > 0f) {
                    var m = 0f
                    for (i in 0 until 6) {
                        var f = g.metFaz[i] + metChast[i] * g.mnozh * 1.7f / Dsp.F_RATE
                        if (f >= 1f) f -= 1f
                        g.metFaz[i] = f
                        m += if (f < 0.5f) 1f else -1f
                    }
                    g.mf.dalshe(m / 6f); g.mf2.dalshe(g.mf.band)
                    s += g.mf2.high * g.metG * metal
                    g.metG *= metK
                }
                if (klik > 0f && g.t < 96) s += (if (g.t < 48) 1f else -0.6f) * klik * (1f - g.t / 96f)
                if (g.glush) { g.tonG *= 0.993f; g.shumG *= 0.993f; g.metG *= 0.993f; g.sila *= 0.993f }
                val v = s * g.sila * gromk
                l[j] += v; r[j] += v
                g.t++
                if ((ton <= 0f || g.tonG < KONEC) && (shumU <= 0f || g.shumG < KONEC) && (metal <= 0f || g.metG < KONEC) && g.t > 200) { g.zhiv = false; break }
            }
        }
    }
}

/**
 * Синтезатор: на голос — осциллятор (0 пила, 1 квадрат, 2 треугольник, 3 синус; без алиасинга — PolyBLEP), второй
 * с расстройкой (detune — центы, osc2 — уровень), «тело» — чистый синус на той же ноте (sub), шум (shum); или FM (fm — индекс > 0:
 * синус-несущая, модулятор × fm_ratio, индекс спадает за fm_spad мс — колокольчики, электропиано, металлический бас).
 * Фильтр SVF низких частот: cutoff Гц, rez, огибающая фильтра f_env (октавы) с f_a/f_d/f_s/f_r; громкость — a/d/s/r.
 * Голосов: poly (1 — моно с глиссандо glide мс). Ширина стерео — pan_razbros для разных голосов. octava — сдвиг.
 */
class Sint(private val p: Map<String, Float>) : Instrument {
    private val poly = p.v("poly", 6f).toInt().coerceIn(1, 8)
    private val volna = p.v("volna", 0f).toInt()
    private val osc2 = p.v("osc2", 0f); private val detune = p.v("detune", 7f)
    private val sub = p.v("sub", 0f); private val shumU = p.v("shum", 0f)
    private val fm = p.v("fm", 0f); private val fmRatio = p.v("fm_ratio", 1f)
    private val fmK = exp(-1.0 / (p.v("fm_spad", 400f) * Dsp.RATE / 1000.0)).toFloat()
    private val cutoff = p.v("cutoff", 2000f); private val rez = p.v("rez", 0.2f); private val fEnv = p.v("f_env", 2f)
    private val glide = p.v("glide", 0f)
    private val gromk = p.v("grom", 0.5f)
    private val octava = p.v("octava", 0f).toInt()
    private val razbros = p.v("pan_razbros", 0.3f)
    private val detuneMnozh = Math.pow(2.0, detune / 1200.0).toFloat()

    private inner class Golos(i: Int) {
        var nota = -1; var sila = 0f; var t = 0L
        var f = 0f; var fCel = 0f
        var f1 = 0f; var f2 = 0f; var fs = 0f; var fmF = 0f
        var fmI = 0f
        val amp = Adsr(p.v("a", 3f), p.v("d", 300f), p.v("s", 0.6f), p.v("r", 200f))
        val fe = Adsr(p.v("f_a", 2f), p.v("f_d", 250f), p.v("f_s", 0.2f), p.v("f_r", 200f))
        val filtr = Svf()
        val shum = Shum(0x9E3779B1.toInt() + i * 104729)
        val pan = if (poly == 1) 0f else ((i % 3) - 1) * razbros
        var schet = 0
    }
    private val golosa = Array(poly) { Golos(it) }
    private var vremya = 0L
    private val glideK = if (glide > 0f) Dsp.koef(glide) else 1f

    override fun notaVkl(nota: Int, sila: Float) {
        val n = nota + 12 * octava
        val g = if (poly == 1) golosa[0] else golosa.firstOrNull { it.nota == n } ?: golosa.firstOrNull { !it.amp.zvuchit }
            ?: golosa.minByOrNull { it.t }!!
        val cel = Dsp.chastota(n.toFloat())
        val legato = poly == 1 && g.amp.zvuchit && g.amp.faza != 4
        g.nota = n; g.sila = sila; g.t = ++vremya; g.fCel = cel
        if (!legato || glideK >= 1f) g.f = cel
        if (!legato) { g.f1 = 0f; g.f2 = 0.5f; g.fs = 0f; g.fmF = 0f; g.filtr.sbros(); g.schet = 0 }
        g.fmI = fm
        g.amp.vkl(); g.fe.vkl()
    }

    override fun notaVykl(nota: Int) {
        val n = nota + 12 * octava
        for (g in golosa) if (g.nota == n) { g.amp.vykl(); g.fe.vykl() }
    }

    override fun vsyoVykl() { for (g in golosa) { g.amp.vykl(); g.fe.vykl() } }
    override fun zvuchit() = golosa.any { it.amp.zvuchit }

    override fun dat(l: FloatArray, r: FloatArray, ot: Int, n: Int) {
        for (g in golosa) {
            if (!g.amp.zvuchit) continue
            val gl = (1f - g.pan) * 0.5f * 1.41f; val gr = (1f + g.pan) * 0.5f * 1.41f
            for (j in ot until ot + n) {
                if (g.f != g.fCel) g.f += (g.fCel - g.f) * glideK
                val dt = g.f / Dsp.F_RATE
                var s: Float
                if (fm > 0f) {
                    g.fmF += dt * fmRatio; if (g.fmF >= 1f) g.fmF -= 1f
                    val mod = sin(2.0 * PI * g.fmF).toFloat() * g.fmI
                    g.fmI *= fmK
                    g.f1 += dt; if (g.f1 >= 1f) g.f1 -= 1f
                    s = sin(2.0 * PI * g.f1 + mod).toFloat()
                } else {
                    g.f1 += dt; if (g.f1 >= 1f) g.f1 -= 1f
                    s = volna(g.f1, dt)
                    if (osc2 > 0f) {
                        val dt2 = dt * detuneMnozh
                        g.f2 += dt2; if (g.f2 >= 1f) g.f2 -= 1f
                        s += volna(g.f2, dt2) * osc2
                    }
                }
                if (sub > 0f) { g.fs += dt; if (g.fs >= 1f) g.fs -= 1f; s += sin(2.0 * PI * g.fs).toFloat() * sub }
                if (shumU > 0f) s += g.shum.dalshe() * shumU
                val e = g.fe.dalshe()
                if (g.schet-- <= 0) {
                    g.schet = 8
                    g.filtr.nastroit(cutoff * Math.pow(2.0, (fEnv * e).toDouble()).toFloat() * (0.7f + 0.3f * g.sila), rez)
                }
                g.filtr.dalshe(s)
                val v = g.filtr.low * g.amp.dalshe() * g.sila * gromk
                l[j] += v * gl; r[j] += v * gr
                if (!g.amp.zvuchit) break
            }
        }
    }

    private fun volna(t: Float, dt: Float): Float = when (volna) {
        1 -> { var q = if (t < 0.5f) 1f else -1f; q += Dsp.polyBlep(t, dt); var t2 = t + 0.5f; if (t2 >= 1f) t2 -= 1f; q - Dsp.polyBlep(t2, dt) }
        2 -> 4f * abs(t - 0.5f) - 1f
        3 -> sin(2.0 * PI * t).toFloat()
        else -> 2f * t - 1f - Dsp.polyBlep(t, dt)
    }

}

/**
 * Сэмплер: звук из пака (48 кГц, стерео подряд L R L R) как инструмент. [koren] — нота, на которой звук как записан;
 * выше/ниже — быстрее/медленнее (прямая между отсчётами). Удар — играет до конца ([derzhat] = false), «держать» —
 * пока держат ноту, потом спад 60 мс. Начало — плавно 1 мс, без щелчка.
 */
class Sempler(private val pcm: FloatArray, private val koren: Int = 60, private val derzhat: Boolean = false,
              private val gromk: Float = 0.8f, golosov: Int = 6) : Instrument {
    private val kadrov = pcm.size / 2
    private inner class Golos { var zhiv = false; var poz = 0.0; var shag = 1.0; var sila = 0f; var nota = -1; var otp = 1f; var otpusk = false; var t = 0L }
    private val golosa = Array(golosov) { Golos() }
    private var vremya = 0L
    private val otpK = Dsp.koef(20f)

    override fun notaVkl(nota: Int, sila: Float) {
        if (kadrov < 2) return
        val g = golosa.firstOrNull { !it.zhiv } ?: golosa.minByOrNull { it.t }!!
        g.zhiv = true; g.poz = 0.0; g.shag = Math.pow(2.0, (nota - koren) / 12.0); g.sila = sila; g.nota = nota
        g.otp = 1f; g.otpusk = false; g.t = ++vremya
    }

    override fun notaVykl(nota: Int) { if (derzhat) for (g in golosa) if (g.nota == nota) g.otpusk = true }
    override fun vsyoVykl() { if (derzhat) for (g in golosa) g.otpusk = true }
    override fun zvuchit() = golosa.any { it.zhiv }

    override fun dat(l: FloatArray, r: FloatArray, ot: Int, n: Int) {
        for (g in golosa) {
            if (!g.zhiv) continue
            for (j in ot until ot + n) {
                val i = g.poz.toInt()
                if (i + 1 >= kadrov) { g.zhiv = false; break }
                val f = (g.poz - i).toFloat()
                val k = i * 2
                var a = g.sila * gromk * (if (g.poz < 48) (g.poz / 48).toFloat() else 1f)
                if (g.otpusk) { g.otp -= g.otp * otpK; a *= g.otp; if (g.otp < 1e-4f) { g.zhiv = false; break } }
                l[j] += (pcm[k] + (pcm[k + 2] - pcm[k]) * f) * a
                r[j] += (pcm[k + 1] + (pcm[k + 3] - pcm[k + 1]) * f) * a
                g.poz += g.shag
            }
        }
    }
}

/**
 * Пресет — данные: id, имя, вид (строка сетки: bochka, malyj, het, otkr, hlopok, perk, bas, akkord), класс инструмента
 * (baraban | sint), ручки, посыл в ревербератор, громкость строки по умолчанию. Свой пресет приходит JSON-ом в проекте.
 */
class Preset(val id: String, val imya: String, val vid: String, val klass: String, val p: Map<String, Float>,
             val revSend: Float = 0f) {
    fun sozdat(): Instrument = when (klass) {
        "sint" -> Sint(p)
        else -> BarabanSintez(p)
    }
}

/** Встроенные пресеты «Синтез Плюса» — 100 % наш звук (паспорт: синтез моста). */
object Presety {
    private fun b(id: String, imya: String, vid: String, rev: Float, vararg r: Pair<String, Float>) = Preset("sint:$id", imya, vid, "baraban", mapOf(*r), rev)
    private fun s(id: String, imya: String, vid: String, rev: Float, vararg r: Pair<String, Float>) = Preset("sint:$id", imya, vid, "sint", mapOf(*r), rev)

    val vse: List<Preset> = listOf(
        // бочки
        b("bochka-panch", "Бочка «Панч»", "bochka", 0f, "ton_f0" to 170f, "ton_f1" to 52f, "ton_pspad" to 35f, "ton_spad" to 330f, "drive" to 1.6f, "klik" to 0.25f, "grom" to 0.95f),
        b("bochka-808", "Бочка «808»", "bochka", 0f, "ton_f0" to 120f, "ton_f1" to 46f, "ton_pspad" to 60f, "ton_spad" to 480f, "drive" to 1.2f, "klik" to 0.1f, "grom" to 0.9f),
        b("bochka-myagkaya", "Бочка «Мягкая»", "bochka", 0.05f, "ton_f0" to 110f, "ton_f1" to 55f, "ton_pspad" to 45f, "ton_spad" to 260f, "grom" to 0.85f),
        b("bochka-tehno", "Бочка «Техно»", "bochka", 0f, "ton_f0" to 230f, "ton_f1" to 50f, "ton_pspad" to 28f, "ton_spad" to 420f, "drive" to 2.6f, "klik" to 0.4f, "grom" to 0.85f),
        // малые
        b("malyj-klassika", "Малый «Классика»", "malyj", 0.12f, "ton_f0" to 240f, "ton_f1" to 185f, "ton_pspad" to 20f, "ton_spad" to 90f, "ton" to 0.55f, "shum" to 0.85f, "shum_spad" to 170f, "shum_f" to 2f, "shum_hz" to 1400f, "grom" to 0.65f),
        b("malyj-loufai", "Малый «Лоу-фай»", "malyj", 0.15f, "ton_f0" to 210f, "ton_f1" to 180f, "ton_pspad" to 15f, "ton_spad" to 70f, "ton" to 0.4f, "shum" to 0.8f, "shum_spad" to 130f, "shum_f" to 1f, "shum_hz" to 2500f, "shum_rez" to 0.1f, "grom" to 0.7f),
        b("malyj-rim", "Рим-шот", "malyj", 0.08f, "ton_f0" to 480f, "ton_f1" to 420f, "ton_pspad" to 10f, "ton_spad" to 35f, "ton" to 0.7f, "ton_volna" to 1f, "shum" to 0.5f, "shum_spad" to 25f, "shum_f" to 2f, "shum_hz" to 3000f, "klik" to 0.3f, "grom" to 0.55f),
        // хэты
        b("het-zakrytyj", "Хэт закрытый", "het", 0.03f, "ton" to 0f, "shum" to 0.45f, "shum_spad" to 45f, "shum_f" to 2f, "shum_hz" to 8000f, "metal" to 0.6f, "metal_spad" to 40f, "grom" to 0.55f),
        b("het-metall", "Хэт «Металл 808»", "het", 0.03f, "ton" to 0f, "metal" to 1f, "metal_spad" to 55f, "metal_vch" to 6500f, "grom" to 0.55f),
        b("het-sheyker", "Шейкер", "het", 0.05f, "ton" to 0f, "shum" to 0.6f, "shum_spad" to 70f, "shum_f" to 1f, "shum_hz" to 6000f, "shum_rez" to 0.3f, "grom" to 0.45f),
        b("otkr-het", "Хэт открытый", "otkr", 0.06f, "ton" to 0f, "shum" to 0.4f, "shum_spad" to 380f, "shum_f" to 2f, "shum_hz" to 7500f, "metal" to 0.7f, "metal_spad" to 420f, "grom" to 0.5f),
        b("otkr-tarelka", "Тарелка", "otkr", 0.12f, "ton" to 0f, "shum" to 0.55f, "shum_spad" to 700f, "shum_f" to 2f, "shum_hz" to 5000f, "metal" to 0.5f, "metal_spad" to 650f, "metal_vch" to 5000f, "grom" to 0.45f),
        // хлопки
        b("hlopok", "Хлопок", "hlopok", 0.2f, "ton" to 0f, "shum" to 1f, "shum_spad" to 160f, "shum_f" to 1f, "shum_hz" to 1100f, "shum_rez" to 0.25f, "vspl" to 4f, "vspl_ms" to 9f, "grom" to 0.75f),
        b("shchelchok", "Щелчок пальцами", "hlopok", 0.15f, "ton_f0" to 1800f, "ton_f1" to 1500f, "ton_pspad" to 5f, "ton_spad" to 18f, "ton" to 0.4f, "shum" to 0.7f, "shum_spad" to 45f, "shum_f" to 1f, "shum_hz" to 2600f, "shum_rez" to 0.4f, "grom" to 0.7f),
        // перкуссия
        b("tom-nizkij", "Том низкий", "perk", 0.1f, "ton_f0" to 150f, "ton_f1" to 95f, "ton_pspad" to 60f, "ton_spad" to 320f, "shum" to 0.08f, "shum_spad" to 40f, "grom" to 0.8f),
        b("tom-vysokij", "Том высокий", "perk", 0.1f, "ton_f0" to 260f, "ton_f1" to 180f, "ton_pspad" to 50f, "ton_spad" to 240f, "shum" to 0.08f, "shum_spad" to 40f, "grom" to 0.75f),
        b("kovbell", "Ковбелл", "perk", 0.08f, "ton_f0" to 560f, "ton_f1" to 560f, "ton_volna" to 2f, "ton2" to 0.8f, "ton2_f" to 1.48f, "ton_spad" to 260f, "ton" to 0.45f, "grom" to 0.5f),
        b("klave", "Клаве", "perk", 0.08f, "ton_f0" to 2500f, "ton_f1" to 2400f, "ton_pspad" to 5f, "ton_spad" to 45f, "ton_volna" to 1f, "grom" to 0.55f),
        b("konga", "Конга", "perk", 0.1f, "ton_f0" to 380f, "ton_f1" to 330f, "ton_pspad" to 25f, "ton_spad" to 190f, "klik" to 0.15f, "grom" to 0.7f),
        // басы
        s("bas-sab", "Бас «Саб»", "bas", 0f, "poly" to 1f, "volna" to 3f, "sub" to 0.3f, "cutoff" to 400f, "f_env" to 0.5f, "a" to 3f, "d" to 300f, "s" to 0.85f, "r" to 80f, "glide" to 30f, "grom" to 0.75f),
        s("bas-pila", "Бас «Пила»", "bas", 0f, "poly" to 1f, "volna" to 0f, "osc2" to 0.5f, "detune" to 8f, "sub" to 0.5f, "cutoff" to 380f, "rez" to 0.25f, "f_env" to 2.2f, "f_d" to 220f, "f_s" to 0.15f, "a" to 3f, "d" to 400f, "s" to 0.8f, "r" to 90f, "grom" to 0.5f),
        s("bas-akid", "Бас «Акид»", "bas", 0.03f, "poly" to 1f, "volna" to 0f, "cutoff" to 260f, "rez" to 0.82f, "f_env" to 3.5f, "f_d" to 180f, "f_s" to 0.05f, "a" to 2f, "d" to 250f, "s" to 0.7f, "r" to 60f, "glide" to 60f, "grom" to 0.45f),
        s("bas-fm", "Бас «FM»", "bas", 0f, "poly" to 1f, "fm" to 2.5f, "fm_ratio" to 1f, "fm_spad" to 180f, "cutoff" to 1800f, "f_env" to 0.5f, "sub" to 0.3f, "a" to 2f, "d" to 300f, "s" to 0.7f, "r" to 80f, "grom" to 0.6f),
        // аккорды
        s("akkord-podushka", "Подушка", "akkord", 0.35f, "volna" to 0f, "osc2" to 0.8f, "detune" to 12f, "cutoff" to 1100f, "rez" to 0.1f, "f_env" to 0.8f, "f_a" to 400f, "f_d" to 900f, "f_s" to 0.4f, "a" to 350f, "d" to 800f, "s" to 0.75f, "r" to 700f, "grom" to 0.22f, "pan_razbros" to 0.5f),
        s("akkord-shchipok", "Щипок", "akkord", 0.25f, "volna" to 1f, "osc2" to 0.4f, "detune" to 6f, "cutoff" to 1400f, "rez" to 0.2f, "f_env" to 2.5f, "f_d" to 160f, "f_s" to 0f, "a" to 2f, "d" to 420f, "s" to 0f, "r" to 200f, "grom" to 0.38f, "pan_razbros" to 0.4f),
        s("akkord-organ", "Орган", "akkord", 0.2f, "volna" to 3f, "sub" to 0.6f, "osc2" to 0f, "cutoff" to 3000f, "f_env" to 0f, "a" to 8f, "d" to 100f, "s" to 1f, "r" to 120f, "grom" to 0.22f, "pan_razbros" to 0.3f),
        s("akkord-kolokol", "Колокол", "akkord", 0.3f, "fm" to 4f, "fm_ratio" to 3.5f, "fm_spad" to 900f, "cutoff" to 6000f, "f_env" to 0f, "a" to 2f, "d" to 1600f, "s" to 0f, "r" to 900f, "grom" to 0.25f, "pan_razbros" to 0.4f),
        s("akkord-epiano", "Электропиано", "akkord", 0.2f, "fm" to 1.6f, "fm_ratio" to 1f, "fm_spad" to 350f, "cutoff" to 4000f, "f_env" to 0f, "a" to 3f, "d" to 1200f, "s" to 0.25f, "r" to 350f, "grom" to 0.28f, "pan_razbros" to 0.3f),
    )
    private val poId = vse.associateBy { it.id }
    fun najti(id: String): Preset? = poId[id]

    /** Строки сетки по умолчанию: вид и звук. */
    val VIDY = listOf("bochka", "malyj", "het", "otkr", "hlopok", "perk", "bas", "akkord")
    val VIDY_IMENA = mapOf("bochka" to "БОЧКА", "malyj" to "МАЛЫЙ", "het" to "ХЭТ", "otkr" to "ОТКР. ХЭТ", "hlopok" to "ХЛОПОК",
        "perk" to "ПЕРКУССИЯ", "bas" to "БАС", "akkord" to "АККОРД", "fx" to "FX", "golos" to "ГОЛОС", "atmo" to "АТМОСФЕРА", "petlya" to "ПЕТЛЯ")
    val PO_UMOLCHANIYU = listOf("sint:bochka-panch", "sint:malyj-klassika", "sint:het-zakrytyj", "sint:otkr-het", "sint:hlopok",
        "sint:tom-nizkij", "sint:bas-pila", "sint:akkord-shchipok")
}
