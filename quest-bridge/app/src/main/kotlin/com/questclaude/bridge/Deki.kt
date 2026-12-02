package com.questclaude.bridge

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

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

    /** Новый трек: [kadrov] — ожидаемая длина (по длительности); ответ — номер загрузки для [dopisat]/[zakonchit]. */
    @Synchronized fun nachat(nazv: String, novyjId: Long, kadrov: Long, poz0: Double = 0.0, cue0: Long = 0L, igrat: Boolean = false): Int {
        igraet = false
        val vosst = vygruzhen && novyjId == id                      // 2.8.23: тот же трек после выгрузки — волна та же
        val nado = (kadrov.coerceAtLeast(RATE.toLong()) * 2).toInt()
        val b = pcm
        pcm = if (b != null && b.capacity() >= nado) b else ByteBuffer.allocateDirect(nado * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        nazvanie = nazv; id = novyjId; vsego = kadrov; zagruzheno = 0; gotov = false; oshibka = null
        poz = 0.0; cue = 0L
        if (!vosst) obzor.fill(0f)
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
        pcm = null
        zagruzheno = 0; gotov = false; vygruzhen = true
        versiya++                                                  // идущая загрузка — мимо
        return true
    }

    /** Нужно ли загрузить трек снова (выгружен или восстановлен из файла после перезапуска моста). */
    fun nuzhnaZagruzka() = vygruzhen && id >= 0

    /** 2.8.23: что было на деке до перезапуска моста — без звука (звук — по «▶»). */
    @Synchronized fun vosstanovit(nazv: String, novyjId: Long, kadrov: Long, poz0: Long, cue0: Long, temp0: Float, volna: FloatArray?) {
        igraet = false; pcm = null; zagruzheno = 0; gotov = false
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
        for (j in 0 until n) {
            val l = st[2 * j]; val r = st[2 * j + 1]
            b.put(((z + j) * 2).toInt(), l); b.put(((z + j) * 2 + 1).toInt(), r)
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
        var p = poz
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
        if (!igrayut()) { bylo[0] = -1f; bylo[1] = -1f; return false }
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
            "\"kanal\":${"%.2f".format(java.util.Locale.ROOT, k)},\"uho\":$uho}"
        return "{\"a\":${d(a, uhoA, kanalA)},\"b\":${d(b, uhoB, kanalB)},\"kross\":${"%.2f".format(java.util.Locale.ROOT, kross)}}"
    }

    companion object { private val SQRT2 = Math.sqrt(2.0).toFloat() }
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
