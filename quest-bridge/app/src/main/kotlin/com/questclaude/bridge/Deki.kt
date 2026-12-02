package com.questclaude.bridge

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import java.util.concurrent.atomic.AtomicLong

/**
 * Две деки DJ-пульта (2.8.21, Александр 02.12: «сделать 2 деки, на которых можно запускать звук и смешивать треки»).
 * Трек на деке раскодирован целиком (DekaZagruzka) — 48 кГц стерео 16 бит в памяти вне кучи (до 12 минут ≈ 138 МБ):
 * переход в любое место сразу, CUE, темп ±8 % (как у винила — и высота). Играть можно, пока трек ещё раскодируется
 * (дека ждёт раскодированное). Деки смешивает [Deki]: каналы A и B, кроссфейдер (равная мощность), «В УХО» — дека
 * слышна только в шлеме, зрителям нет (готовить следующий трек). Сумма идёт в FonMiks вместе с фоновой музыкой —
 * через пульт (фильтр, полосы, эхо), запись, приглушение под голосом и громкости шлема и эфира. Обычная JVM — DekiTest.
 */
class DekaZvuk(val imya: String) {
    @Volatile var nazvanie = ""; private set
    @Volatile var id = -1L; private set
    @Volatile var vsego = 0L; private set              // кадров в треке (по длительности; точно — когда раскодирован)
    @Volatile var zagruzheno = 0L; private set         // раскодировано кадров
    @Volatile var gotov = false; private set
    @Volatile var oshibka: String? = null
    @Volatile var igraet = false
    @Volatile var poz = 0.0                             // где играет, кадр (дробный — темп)
    @Volatile var cue = 0L
    @Volatile var temp = 0f                             // −0,08…0,08
    /** Обзор волны: пики 0…1 по [OBZOR] частям трека. */
    val obzor = FloatArray(OBZOR)
    @Volatile var versiya = 0; private set
    private var pcm: ShortBuffer? = null
    /** 2.8.23: звук выгружен из памяти (окно закрыто, дека стоит) — название, место, CUE, темп и волна остались. */
    @Volatile var vygruzhen = false; private set
    /** 2.8.24 «СВЕСТИ»: ритм трека (Ritm) — BPM без темпа деки (0 — не найден) и кадр первой доли. */
    @Volatile var bpm = 0.0
    @Volatile var dolya0 = 0.0
    private var en: FloatArray? = null                  // энергия кусков по Ritm.HOP — пока раскодируется
    private val sdvig = AtomicLong(0L)                  // сдвиг места на ходу (биты Double) — заберёт vzyat

    /** Новый трек: [kadrov] — ожидаемая длина (по длительности); ответ — номер загрузки для [dopisat]/[zakonchit]. */
    @Synchronized fun nachat(nazv: String, novyjId: Long, kadrov: Long, poz0: Double = 0.0, cue0: Long = 0L, igrat: Boolean = false): Int {
        igraet = false
        val vosst = vygruzhen && novyjId == id                      // 2.8.23: тот же трек после выгрузки — волна та же
        val nado = (kadrov.coerceAtLeast(RATE.toLong()) * 2).toInt()
        val b = pcm
        pcm = if (b != null && b.capacity() >= nado) b else ByteBuffer.allocateDirect(nado * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        nazvanie = nazv; id = novyjId; vsego = kadrov; zagruzheno = 0; gotov = false; oshibka = null
        poz = 0.0; cue = 0L
        if (!vosst) { obzor.fill(0f); bpm = 0.0; dolya0 = 0.0 }
        en = FloatArray(nado / 2 / Ritm.HOP + 2)
        sdvig.set(0L)
        vygruzhen = false
        poz = poz0.coerceAtLeast(0.0); cue = cue0.coerceAtLeast(0L)
        igraet = igrat
        return ++versiya
    }

    /**
     * 2.8.23: выгрузить звук из памяти (до 138 МБ на деку), если дека стоит: остаются название, место, CUE, темп и волна —
     * «▶» загрузит трек снова и продолжит с того же места. Ответ — выгрузил ли.
     */
    @Synchronized fun vygruzit(): Boolean {
        if (igraet || pcm == null || zagruzheno == 0L) return false
        pcm = null; en = null
        zagruzheno = 0; gotov = false; vygruzhen = true
        versiya++                                                  // идущая загрузка — мимо
        return true
    }

    /** Нужно ли загрузить трек снова (выгружен или восстановлен из файла после перезапуска моста). */
    fun nuzhnaZagruzka() = vygruzhen && id >= 0

    /** 2.8.23: что было на деке до перезапуска моста — без звука (звук — по «▶»). */
    @Synchronized fun vosstanovit(nazv: String, novyjId: Long, kadrov: Long, poz0: Long, cue0: Long, temp0: Float, volna: FloatArray?,
                                  bpm0: Double = 0.0, d0: Double = 0.0) {
        igraet = false; pcm = null; en = null; zagruzheno = 0; gotov = false
        bpm = bpm0.takeIf { it in Ritm.BPM_MIN..Ritm.BPM_MAKS } ?: 0.0; dolya0 = d0.coerceAtLeast(0.0)
        nazvanie = nazv; id = novyjId; vsego = kadrov.coerceAtLeast(0); poz = poz0.coerceIn(0, vsego).toDouble()
        cue = cue0.coerceIn(0, vsego); temp = temp0.coerceIn(-0.08f, 0.08f)
        obzor.fill(0f); volna?.let { for (i in 0 until minOf(OBZOR, it.size)) obzor[i] = it[i] }
        vygruzhen = novyjId >= 0
        versiya++
    }

    /** Раскодированные кадры (стерео 48 кГц) — в конец; чужая (старая) загрузка — мимо. */
    @Synchronized fun dopisat(v: Int, st: ShortArray, kadrov: Int): Boolean {
        val b = pcm ?: return false
        if (v != versiya) return false
        val mesto = b.capacity() / 2 - zagruzheno
        val n = minOf(kadrov.toLong(), mesto).toInt()
        if (n <= 0) return false
        val z = zagruzheno
        val e = en
        for (j in 0 until n) {
            val l = st[2 * j]; val r = st[2 * j + 1]
            b.put(((z + j) * 2).toInt(), l); b.put(((z + j) * 2 + 1).toInt(), r)
            if (e != null) {
                val h = ((z + j) / Ritm.HOP).toInt()
                if (h < e.size) e[h] += (l.toFloat() * l + r.toFloat() * r) * 1e-9f
            }
            val i = ((z + j) * OBZOR / maxOf(vsego, 1L)).toInt().coerceIn(0, OBZOR - 1)
            val p = maxOf(abs(l.toInt()), abs(r.toInt())) / 32768f
            if (p > obzor[i]) obzor[i] = p
        }
        zagruzheno = z + n
        if (zagruzheno > vsego) vsego = zagruzheno
        return n == kadrov
    }

    @Synchronized fun zakonchit(v: Int) {
        if (v != versiya) return
        vsego = zagruzheno; gotov = true
    }

    /** 2.8.24: ритм раскодированного трека (зовёт загрузка после [zakonchit]; ~десятки мс, в её потоке). */
    fun ritm(v: Int) {
        val e = en ?: return
        if (v != versiya || !gotov) return
        val it = Ritm.najti(e, minOf(e.size, (zagruzheno / Ritm.HOP).toInt()))
        if (v != versiya) return
        bpm = it?.bpm ?: 0.0; dolya0 = it?.dolya0 ?: 0.0
    }

    /** Период доли в кадрах трека (0 — ритма нет). */
    val period: Double get() = if (bpm > 0) 60.0 * RATE / bpm else 0.0

    /** Где сейчас внутри доли, 0…1 (по сетке долей трека). */
    fun faza(): Double { val p = period; return if (p <= 0) 0.0 else ((poz - dolya0) / p).let { it - floor(it) } }

    /** Сдвинуть место на [kadrov]: играет — заберёт звук на следующем шаге (без гонки с ним), стоит — сразу. */
    fun sdvinut(kadrov: Double) {
        if (igraet) sdvig.updateAndGet { java.lang.Double.doubleToRawLongBits(java.lang.Double.longBitsToDouble(it) + kadrov) }
        else poz = (poz + kadrov).coerceIn(0.0, maxOf(0.0, (if (vygruzhen) vsego else zagruzheno) - 1.0))
    }

    val est: Boolean get() = zagruzheno > 0 || vygruzhen
    val dolya: Float get() = if (vsego > 0) (poz / vsego).toFloat().coerceIn(0f, 1f) else 0f
    val pozMs: Long get() = (poz * 1000 / RATE).toLong()
    val dlitMs: Long get() = vsego * 1000 / RATE
    val cueDolya: Float get() = if (vsego > 0) (cue.toFloat() / vsego).coerceIn(0f, 1f) else 0f

    fun pusk() { if (est) { if (gotov && poz >= vsego - 1) poz = 0.0; igraet = !igraet } }

    /** Выгружена — место по доле трека; загружена — не дальше раскодированного. */

    /** CUE: играет — назад к точке и стоп; стоит — точка здесь. */
    fun cueNazhat() { if (igraet) { igraet = false; poz = cue.toDouble() } else cue = poz.toLong() }

    /** Перейти в долю трека (не дальше раскодированного). */
    fun perejti(d: Float) {
        poz = if (vygruzhen) (d.coerceIn(0f, 1f) * vsego).toDouble()
            else (d.coerceIn(0f, 1f) * vsego).toDouble().coerceAtMost((zagruzheno - 1).coerceAtLeast(0).toDouble())
    }

    /**
     * Добавить [n] кадров деки в [l]/[r] с множителем от [g0] до [g1] (плавно). Темп — шаг (1 + temp) с прямой между
     * кадрами. Дошли до раскодированного края — ждём (тишина, место то же); до конца трека — стоп.
     */
    fun vzyat(n: Int, l: FloatArray, r: FloatArray, g0: Float, g1: Float) {
        if (!igraet) return
        val b = pcm ?: return
        val shag = 1.0 + temp.coerceIn(-0.08f, 0.08f)
        val sd = java.lang.Double.longBitsToDouble(sdvig.getAndSet(0L))
        var p = if (sd != 0.0) (poz + sd).coerceIn(0.0, maxOf(0.0, zagruzheno - 2.0)) else poz
        val z = zagruzheno
        for (j in 0 until n) {
            val i = floor(p).toLong()
            if (i + 1 >= z) {
                if (gotov) { igraet = false; p = 0.0; break }      // конец трека
                break                                             // раскодируется — подождём
            }
            val f = (p - i).toFloat()
            val g = g0 + (g1 - g0) * j / n
            val k = (i * 2).toInt()
            l[j] += (b.get(k) + (b.get(k + 2) - b.get(k)) * f) * g
            r[j] += (b.get(k + 1) + (b.get(k + 3) - b.get(k + 1)) * f) * g
            p += shag
        }
        poz = p
    }

    companion object {
        const val RATE = Vstavka.RATE
        const val OBZOR = 400
        /** Длиннее — не грузим (память): 12 минут. */
        const val MAKS_SEK = 720
    }
}

/** Обе деки, каналы, кроссфейдер, «В УХО». */
class Deki {
    val a = DekaZvuk("A")
    val b = DekaZvuk("B")
    /** −1 — только A, 0 — обе, 1 — только B. */
    @Volatile var kross = 0f
    @Volatile var kanalA = 1f
    @Volatile var kanalB = 1f
    @Volatile var uhoA = false
    @Volatile var uhoB = false
    private val bylo = floatArrayOf(-1f, -1f)               // множители прошлого шага (плавность)
    /** 2.8.24 «ПЕРЕХОД»: кроссфейдер сам едет к [krossCel] по [krossShag] за кадр; доехал — дека [stopPosle] стоп. */
    @Volatile var krossCel = Float.NaN; private set
    @Volatile private var krossShag = 0f
    @Volatile private var stopPosle = -1

    /** Кроссфейдер рукой (окно, Плюс) — переход, если ехал, отменяется. */
    fun krossRukoj(v: Float) { krossCel = Float.NaN; kross = v.coerceIn(-1f, 1f) }

    /** Плавный переход на деку [n] за [sek] с: она играет (сведённая, если ритм найден), кроссфейдер едет к ней. */
    fun perehod(n: Int, sek: Float, ostavit: Boolean = false): Svedenie {
        val d = deka(n)
        if (!d.est) return Svedenie(false, "на деке ${d.imya} пусто")
        val s = if (deka(1 - n).igraet && d.bpm > 0 && deka(1 - n).bpm > 0) svesti(n) else null
        if (!d.igraet) { if (d.gotov && d.poz >= d.vsego - 1) d.poz = 0.0; d.igraet = true }
        val cel = if (n == 0) -1f else 1f
        stopPosle = if (ostavit || !deka(1 - n).igraet) -1 else 1 - n
        krossShag = abs(cel - kross) / (sek.coerceIn(0.5f, 60f) * DekaZvuk.RATE)
        krossCel = cel
        if (s != null && s.ok) svesti(n)                                    // доля — уже на ходу
        return Svedenie(true, "переход на ${d.imya} за ${"%.0f".format(java.util.Locale.ROOT, sek)} с" +
            (s?.let { if (it.ok) ", ${it.tekst}" else " (не свёл: ${it.tekst})" } ?: ""))
    }

    class Svedenie(val ok: Boolean, val tekst: String)

    /**
     * «СВЕСТИ»: деку [n] — под другую: темп (вдвое быстрее/медленнее — тоже; в пределах ±8 %) и доля, если обе играют
     * (место сдвигается меньше чем на полдоли). Ответ — что вышло, словами.
     */
    fun svesti(n: Int): Svedenie {
        val d = deka(n)
        val m = deka(1 - n)
        if (!d.est) return Svedenie(false, "на деке ${d.imya} пусто")
        if (d.bpm <= 0) return Svedenie(false, "у деки ${d.imya} ритм не найден")
        if (m.bpm <= 0) return Svedenie(false, if (m.est) "у деки ${m.imya} ритм не найден" else "на деке ${m.imya} пусто")
        val cel = m.bpm * (1 + m.temp)
        var luch = 1.0
        var t = cel / d.bpm - 1
        for (r in doubleArrayOf(2.0, 0.5)) { val x = cel * r / d.bpm - 1; if (abs(x) < abs(t)) { t = x; luch = r } }
        if (abs(t) > 0.0801) return Svedenie(false, "далеко: ${Ritm.bpmStr(d.bpm)} и ${Ritm.bpmStr(cel)} BPM — темп только ±8 %")
        d.temp = t.toFloat().coerceIn(-0.08f, 0.08f)
        var faza = ""
        if (m.igraet && d.igraet) {
            val pm = m.faza() * luch                                         // где мастер в долях этой деки
            val vars = if (luch < 1) doubleArrayOf(pm, pm + 0.5) else doubleArrayOf(pm)
            val pd = d.faza()
            var sd = Double.MAX_VALUE
            for (v in vars) { var x = (v - floor(v)) - pd; x -= Math.rint(x); if (abs(x) < abs(sd)) sd = x }
            d.sdvinut(sd * d.period)
            faza = ", доли вместе"
        }
        return Svedenie(true, "${d.imya} под ${m.imya}: ${Ritm.bpmStr(cel)} BPM (темп ${"%+.1f".format(java.util.Locale.ROOT, t * 100).replace('.', ',')} %)$faza")
    }

    fun igrayut() = a.igraet || b.igraet

    /** 2.8.23: обе стоят — выгрузить звук из памяти. Ответ — сколько выгрузил. */
    fun vygruzitStoyashchie(): Int = (if (a.vygruzit()) 1 else 0) + (if (b.vygruzit()) 1 else 0)

    fun deka(n: Int) = if (n == 0) a else b

    /** Кроссфейдер с равной мощностью: множители A и B. */
    fun krossG(k: Float = kross): Pair<Float, Float> {
        val t = ((k.coerceIn(-1f, 1f) + 1f) / 2f) * (PI / 2)
        return cos(t).toFloat() * SQRT2 to sin(t).toFloat() * SQRT2   // в середине — по 1, у краёв — 1,41 и 0
    }

    /**
     * Смешать [n] кадров: в [l]/[r] — в эфир и шлем (через пульт), в [ul]/[ur] — только шлем («В УХО», мимо
     * кроссфейдера, по громкости канала). Ответ — играет ли хоть одна дека.
     */
    fun smeshat(n: Int, l: FloatArray, r: FloatArray, ul: FloatArray, ur: FloatArray): Boolean {
        if (!igrayut()) { bylo[0] = -1f; bylo[1] = -1f; krossCel = Float.NaN; return false }
        val kc = krossCel
        if (!kc.isNaN()) {                                                   // «ПЕРЕХОД» едет
            val k = kross
            val nk = if (k < kc) minOf(kc, k + krossShag * n) else maxOf(kc, k - krossShag * n)
            kross = nk
            if (nk == kc) { krossCel = Float.NaN; if (stopPosle >= 0) deka(stopPosle).igraet = false; stopPosle = -1 }
        }
        val (ka, kb) = krossG()
        for (d in 0..1) {
            val dk = deka(d)
            val uho = if (d == 0) uhoA else uhoB
            val g = (if (d == 0) kanalA else kanalB).coerceIn(0f, 1f) * (if (uho) 1f else minOf(1f, if (d == 0) ka else kb))
            val g0 = if (bylo[d] < 0) g else bylo[d]
            bylo[d] = g
            if (uho) dk.vzyat(n, ul, ur, g0, g) else dk.vzyat(n, l, r, g0, g)
        }
        return true
    }

    fun json(): String {
        fun d(x: DekaZvuk, uho: Boolean, k: Float) = "{\"trek\":${FrameServer.json(x.nazvanie)},\"igraet\":${x.igraet}," +
            "\"poz_ms\":${x.pozMs},\"dlit_ms\":${x.dlitMs},\"gotov\":${x.gotov},\"temp\":${"%.3f".format(java.util.Locale.ROOT, x.temp)}," +
            "\"kanal\":${"%.2f".format(java.util.Locale.ROOT, k)},\"uho\":$uho,\"cue_ms\":${x.cue * 1000 / RATE_MS}," +
            "\"bpm\":${"%.2f".format(java.util.Locale.ROOT, x.bpm)}," +
            // 2.8.24 для Плюса: сколько раскодировано, выгружен ли звук («▶» загрузит снова), ошибка загрузки
            "\"zagruzheno\":${if (x.vsego > 0) (x.zagruzheno * 100 / x.vsego).coerceIn(0, 100) else 0},\"vygruzhen\":${x.vygruzhen}," +
            "\"oshibka\":${x.oshibka?.let { FrameServer.json(it) } ?: "null"}}"
        return "{\"a\":${d(a, uhoA, kanalA)},\"b\":${d(b, uhoB, kanalB)},\"kross\":${"%.2f".format(java.util.Locale.ROOT, kross)}," +
            "\"perehod\":${!krossCel.isNaN()}}"
    }

    companion object {
        private val SQRT2 = Math.sqrt(2.0).toFloat()
        private const val RATE_MS = DekaZvuk.RATE.toLong()
    }
}

/** Пересчёт в 48 кГц стерео (прямая между отсчётами) кусками подряд, без щелчков на стыках. Обычная JVM — DekiTest. */
class Peresampl(private val vhod: Int, private val kanalov: Int) {
    private val shag = vhod.toDouble() / DekaZvuk.RATE
    private var t = 0.0
    private var predL = 0f
    private var predR = 0f
    private var est = false

    /** [pcm] — [kadrov] кадров по [kanalov] каналов; ответ — стерео 48 кГц. */
    fun obrabotat(pcm: ShortArray, kadrov: Int): ShortArray {
        fun L(i: Int) = pcm[i * kanalov].toFloat()
        fun R(i: Int) = if (kanalov > 1) pcm[i * kanalov + 1].toFloat() else L(i)
        if (kadrov <= 0) return ShortArray(0)
        if (vhod == DekaZvuk.RATE && kanalov == 2) return pcm.copyOf(kadrov * 2)
        if (!est) { predL = L(0); predR = R(0); est = true; t = 1.0 }       // первый кусок — с первого отсчёта
        val out = ShortArray(((kadrov - t) / shag + 2).toInt().coerceAtLeast(0) * 2)
        var o = 0
        while (t < kadrov && 2 * o + 1 < out.size) {                         // s[0] — прошлый, s[1..kadrov] — этот кусок
            val i = floor(t).toInt()
            val f = (t - i).toFloat()
            val al = if (i == 0) predL else L(i - 1); val ar = if (i == 0) predR else R(i - 1)
            val bl = L(i); val br = R(i)
            out[2 * o] = (al + (bl - al) * f).toInt().toShort(); out[2 * o + 1] = (ar + (br - ar) * f).toInt().toShort()
            o++; t += shag
        }
        t -= kadrov
        predL = L(kadrov - 1); predR = R(kadrov - 1)
        return out.copyOf(2 * o)
    }
}
