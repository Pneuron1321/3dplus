package com.questclaude.bridge

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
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
    @Volatile var temp = 0f                             // скорость − 1: в диапазоне деки, всего −0,9…+2 (0,1×…3×)
    /** Обзор волны: пики 0…1 по [OBZOR] частям трека. */
    val obzor = FloatArray(OBZOR)
    @Volatile var versiya = 0; private set
    private var pcm: ShortBuffer? = null
    /** 2.8.23: звук выгружен из памяти (окно закрыто, дека стоит) — название, место, CUE, темп и волна остались. */
    @Volatile var vygruzhen = false; private set
    /** 2.8.29: сколько раз трек доиграл до конца (музыка на деке A — следующий трек). */
    @Volatile var konchilsya = 0
    /** 2.8.28: сколько загрузок трека идёт сейчас (DekaZagruzka) — второй «▶», пока грузится, загрузку не начинает заново. */
    val gruzitsya = java.util.concurrent.atomic.AtomicInteger(0)
    /** 2.8.24 «СВЕСТИ»: ритм трека (Ritm) — BPM без темпа деки (0 — не найден) и кадр первой доли. */
    @Volatile var bpm = 0.0
    @Volatile var dolya0 = 0.0
    private var en: FloatArray? = null                  // энергия кусков по Ritm.HOP — пока раскодируется
    private val sdvig = AtomicLong(0L)                  // сдвиг места на ходу (биты Double) — заберёт vzyat
    // ---- 2.8.26 (Александр 02.12: «нет „трек по кругу“, „зациклить“, 1/4 … спецэффектов, гейна, плавного») ----
    /** «ПО КРУГУ»: дошёл до конца — снова с начала. */
    @Volatile var povtor = false
    /** Петля: [petlyaNach, petlyaKon) кадров трека; длина в долях — [petlyaDoli] (0 — по секундам, ритма нет). */
    @Volatile var petlya = false
    @Volatile var petlyaNach = 0.0
    @Volatile var petlyaKon = 0.0
    @Volatile var petlyaDoli = 4.0
    /** «РОЛЛ»: петля, пока держат; отпустили — трек дальше с того места, где был бы (тень идёт рядом). */
    @Volatile var roll = false; private set
    @Volatile private var ten = 0.0
    /** Горячие метки 1–4 (кадр; −1 — пусто). */
    val metki = LongArray(4) { -1L }
    /** Гейн деки, дБ (−24…+12). */
    @Volatile var gainDb = 0f
    /** Диапазон темпа: 0,08 / 0,16 / 0,5 / 2 (2.8.31: до ±200 %; вниз — не ниже 0,1×, см. TEMP_MIN). */
    @Volatile var diapazon = 0.08f
    /** «ТОРМОЗ»: скорость падает к нулю за [tormozKadrov], потом стоп (как винил). */
    @Volatile private var tormozK = 1.0
    @Volatile private var tormozShag = 0.0
    /** Джог: подтолкнуть быстрее/медленнее (±), сам гаснет за ~0,3 с. */
    @Volatile var bend = 0f
    /** KEY LOCK: темп меняется, высота нет (растяжка WSOLA); джог и тормоз — как у винила. */
    @Volatile var klyuch = false
    private val kOkno = FloatArray(K_G) { (0.5 - 0.5 * cos(2 * PI * it / K_G)).toFloat() }
    private val kAccL = FloatArray(K_G); private val kAccR = FloatArray(K_G)
    private val kVyhL = FloatArray(K_G * 2); private val kVyhR = FloatArray(K_G * 2)
    private var kVyh = 0                                     // готовых кадров в kVyh
    private var kPred = -1L                                  // откуда взято прошлое зерно (−1 — стык не ищем)
    private var kPoz = -1.0                                  // где растяжка думает, что мы (чужая перемотка — заново)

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
        cue = cue0.coerceIn(0, vsego); temp = temp0.coerceIn(TEMP_MIN, TEMP_MAX)     // 2.8.31: 0,1×…3×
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

    /**
     * KEY LOCK (2.8.26, Александр: «темп и так далее» — из списка «на потом»): зёрна по [K_G] кадров с окном Ханна внахлёст через
     * [K_HS]; источник идёт на (1 + темп) × [K_HS] за зерно, стык ищется в ±[K_POISK] кадрах по похожести (WSOLA) — без
     * «бурундука» и без щелчков. Петля, по кругу, ролл, сдвиг (СВЕСТИ) — как в обычном пути.
     */
    private fun vzyatKlyuch(b: ShortBuffer, n: Int, l: FloatArray, r: FloatArray, g0: Float, g1: Float, dp: Float, off: Int, vsegoN: Int) {
        val shag = 1.0 + tempV(temp, dp)
        val sd = java.lang.Double.longBitsToDouble(sdvig.getAndSet(0L))
        if (sd != 0.0) poz = (poz + sd).coerceIn(0.0, maxOf(0.0, zagruzheno - 2.0))
        if (abs(poz - kPoz) > 1.0) { kPred = -1L; kVyh = 0; java.util.Arrays.fill(kAccL, 0f); java.util.Arrays.fill(kAccR, 0f) }
        var src = poz
        val z = zagruzheno
        while (kVyh < n) {
            if (petlya && petlyaKon > petlyaNach + K_G && src >= petlyaKon) { src -= (petlyaKon - petlyaNach); kPred = -1L }
            var start = Math.round(src)
            if (start + K_G + K_POISK + 2 >= z) {
                if (gotov && povtor && z > K_G * 4) { src = 0.0; kPred = -1L; if (roll) ten = 0.0; continue }
                if (gotov && kVyh == 0) { igraet = false; poz = 0.0; kPoz = -1.0; return }
                break                                                         // раскодируется — подождём
            }
            if (kPred >= 0) {                                                 // стык: где источник похож на продолжение прошлого
                // 2.8.32 (жалоба «на 97 % рвётся»): похожесть — нормированная (громкий кусок больше не «перетягивает»),
                // грубо через 4 кадра по всему окну, потом точно ±4 кадра — аккорд не «плавает» на стыках
                val nat = kPred + K_HS
                fun pohozh(c: Long, sh: Int): Double {
                    var sum = 0.0; var ee = 1e-9
                    var i = 0
                    while (i < K_SRAV) {
                        val a = (b.get(((nat + i) * 2).toInt()) + b.get(((nat + i) * 2 + 1).toInt())).toDouble()
                        val x = (b.get(((c + i) * 2).toInt()) + b.get(((c + i) * 2 + 1).toInt())).toDouble()
                        sum += a * x; ee += x * x; i += sh
                    }
                    return sum / sqrt(ee)
                }
                var luch = start; var luchS = Double.NEGATIVE_INFINITY
                var d = -K_POISK
                while (d <= K_POISK) {
                    val c = start + d
                    if (c >= 0 && c + K_SRAV < z) { val s = pohozh(c, 2); if (s > luchS) { luchS = s; luch = c } }
                    d += 4
                }
                val grubo = luch; luchS = Double.NEGATIVE_INFINITY
                for (dd in -3..3) {
                    val c = grubo + dd
                    if (c >= 0 && c + K_SRAV < z) { val s = pohozh(c, 1); if (s > luchS) { luchS = s; luch = c } }
                }
                start = luch
            }
            for (i in 0 until K_G) {
                val k = ((start + i) * 2).toInt()
                kAccL[i] += b.get(k) * kOkno[i]; kAccR[i] += b.get(k + 1) * kOkno[i]
            }
            System.arraycopy(kAccL, 0, kVyhL, kVyh, K_HS); System.arraycopy(kAccR, 0, kVyhR, kVyh, K_HS)
            kVyh += K_HS
            System.arraycopy(kAccL, K_HS, kAccL, 0, K_G - K_HS); java.util.Arrays.fill(kAccL, K_G - K_HS, K_G, 0f)
            System.arraycopy(kAccR, K_HS, kAccR, 0, K_G - K_HS); java.util.Arrays.fill(kAccR, K_G - K_HS, K_G, 0f)
            kPred = start
            src += K_HS * shag
            if (roll) ten += K_HS * shag
        }
        val m = minOf(n, kVyh)
        for (j in 0 until m) { val g = g0 + (g1 - g0) * (off + j) / vsegoN; l[off + j] += kVyhL[j] * g; r[off + j] += kVyhR[j] * g }
        System.arraycopy(kVyhL, m, kVyhL, 0, kVyh - m); System.arraycopy(kVyhR, m, kVyhR, 0, kVyh - m)
        kVyh -= m
        poz = src; kPoz = src
    }

    /** Петля на [doli] долей с этого места (ритма нет — доля = 0,5 с); 0 — выключить. Ответ — длина, с. */
    fun petlyu(doli: Double): Double {
        if (doli <= 0) { petlya = false; return 0.0 }
        val per = if (period > 0) period else RATE * 0.5
        val nach = if (period > 0) {                                         // к ближайшей доле назад (квантайз)
            val k = floor((poz - dolya0) / per); dolya0 + k * per
        } else poz
        petlyaNach = nach.coerceAtLeast(0.0); petlyaKon = petlyaNach + doli * per; petlyaDoli = doli
        petlya = true
        return doli * per / RATE
    }

    /** 2.8.26 петля руками: IN — начало здесь (петля ещё не идёт). */
    fun petlyaVhod(): String { petlyaNach = poz; petlya = false; vhodEst = true; return "IN ${mmss(poz)}" }
    @Volatile var vhodEst = false; private set

    /** OUT — конец здесь, петля пошла (не короче 0,05 с; IN не было — с доли назад). */
    fun petlyaVyhod(): String {
        if (!vhodEst || poz <= petlyaNach + RATE * 0.05) { val per = if (period > 0) period else RATE * 0.5; petlyaNach = maxOf(0.0, poz - per) }
        petlyaKon = poz; petlya = true; vhodEst = false
        petlyaDoli = (petlyaKon - petlyaNach) / (if (period > 0) period else RATE * 0.5)
        return "петля ${"%.2f".format(java.util.Locale.ROOT, (petlyaKon - petlyaNach) / RATE)} с"
    }

    /** 2.8.26 сэмплер: кусок трека моно (для пэда): петля, если идёт, иначе [doli] долей с этого места. */
    @Synchronized fun sempl(doli: Double = 1.0): ShortArray? {
        val b = pcm ?: return null
        val per = if (period > 0) period else RATE * 0.5
        val nach = (if (petlya) petlyaNach else poz).toLong().coerceAtLeast(0)
        val kon = (if (petlya) petlyaKon else poz + doli * per).toLong().coerceAtMost(zagruzheno - 1)
        if (kon - nach < RATE / 20) return null
        val n = (kon - nach).toInt().coerceAtMost(RATE * 8)
        return ShortArray(n) { i -> val k = ((nach + i) * 2).toInt(); ((b.get(k) + b.get(k + 1)) / 2).toShort() }
    }

    /** Петля вдвое короче / длиннее (с того же начала). */
    fun petlyaRaz(k: Double) {
        if (!petlya) return
        val nov = (petlyaDoli * k).coerceIn(1.0 / 32, 32.0)
        petlyaDoli = nov
        val per = if (period > 0) period else RATE * 0.5
        petlyaKon = petlyaNach + nov * per
        if (poz >= petlyaKon) poz = petlyaNach + (poz - petlyaNach) % (petlyaKon - petlyaNach)
    }

    /** «РОЛЛ» нажат: петля [doli] с этого места, тень идёт дальше; отпущен — туда, где был бы трек. */
    fun rollNazhat(doli: Double) {
        if (!igraet || roll) return
        ten = poz
        petlyu(doli)
        roll = true
    }

    fun rollOtpustit() {
        if (!roll) return
        roll = false; petlya = false
        sdvinut(ten - poz)
    }

    /** Горячая метка [n]: пустая — поставить здесь; есть — прыгнуть (и играть). [udalit] — стереть. */
    fun metka(n: Int, udalit: Boolean = false): String {
        if (n !in 0..3) return "метки 1–4"
        if (udalit) { metki[n] = -1; return "метка ${n + 1} стёрта" }
        if (metki[n] < 0) { metki[n] = poz.toLong(); return "метка ${n + 1} — ${mmss(poz)}" }
        val k = metki[n].toDouble()
        if (igraet) sdvinut(k - poz) else poz = k
        if (!igraet && est) igraet = true
        return "к метке ${n + 1} (${mmss(k)})"
    }

    /** «ТОРМОЗ»: остановка как у винила за [sek] с. */
    fun tormoz(sek: Double = 0.8) {
        if (!igraet) return
        tormozK = 1.0
        tormozShag = 1.0 / (sek.coerceIn(0.1, 4.0) * RATE)
    }

    val tormozit: Boolean get() = tormozShag > 0

    private fun mmss(kadr: Double): String { val s = (kadr / RATE).toLong(); return "%d:%02d".format(s / 60, s % 60) }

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

    fun pusk() {
        if (!est) return
        if (gotov && poz >= vsego - 1) poz = 0.0
        if (gotov && poz < 1.0 && nazad && vsego > 2) poz = (vsego - 2).toDouble()   // 2.8.31: реверс от начала — играем с конца
        igraet = !igraet
    }

    /** 2.8.31: скорость с темпом меньше нуля — играет задом наперёд. */
    val nazad: Boolean get() = 1.0 + tempV(temp, diapazon.coerceIn(0.08f, DIAP_MAX)) < 0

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
        val dp = diapazon.coerceIn(0.08f, DIAP_MAX)   // 2.8.31: до ±200 % (0,1×…3×)
        // KEY LOCK — только вперёд (назад — как винил: на −200 % тон свой, медленнее — ниже); кусками не длиннее зерна (буфер 2 зерна)
        if (klyuch && tormozShag == 0.0 && abs(bend) < 1e-3f && abs(temp) > 1e-4f && 1.0 + tempV(temp, dp) >= 0.099) {
            var o = 0
            while (o < n && igraet) { val m = minOf(K_G, n - o); vzyatKlyuch(b, m, l, r, g0, g1, dp, o, n); o += m }
            return
        }
        kPred = -1L; kVyh = 0; kPoz = -1.0
        val b0 = bend
        bend = b0 * 0.7f                                                     // джог гаснет сам
        var shag = (1.0 + tempV(temp, dp) + b0.coerceIn(-0.5f, 0.5f)) * tormozK   // 2.8.31: меньше нуля — назад (реверс)
        val sd = java.lang.Double.longBitsToDouble(sdvig.getAndSet(0L))
        var p = if (sd != 0.0) (poz + sd).coerceIn(0.0, maxOf(0.0, zagruzheno - 2.0)) else poz
        val z = zagruzheno
        val pet = petlya && petlyaKon > petlyaNach + 32
        for (j in 0 until n) {
            if (tormozShag > 0) {                                            // ТОРМОЗ: скорость к нулю
                tormozK = maxOf(0.0, tormozK - tormozShag)
                shag = (1.0 + tempV(temp, dp)) * tormozK
                if (tormozK <= 0.0) { tormozShag = 0.0; tormozK = 1.0; igraet = false; break }
            }
            if (pet && p >= petlyaKon) p -= (petlyaKon - petlyaNach)         // петля / РОЛЛ
            if (pet && p < petlyaNach && shag < 0) p += (petlyaKon - petlyaNach)   // назад — по петле с конца
            if (p < 0.0) {                                                   // 2.8.31: назад дошли до начала
                if (gotov && povtor && z > 2) { p = (z - 2).toDouble(); if (roll) ten = 0.0; continue }   // ПО КРУГУ — с конца
                igraet = false; p = 0.0; tormozShag = 0.0; tormozK = 1.0; if (gotov) konchilsya++; break
            }
            val i = floor(p).toLong()
            if (i + 1 >= z) {
                if (gotov && povtor && z > 2) { p = 0.0; if (roll) ten = 0.0; continue }   // ПО КРУГУ
                if (gotov) { igraet = false; p = 0.0; tormozShag = 0.0; tormozK = 1.0; konchilsya++; break }   // конец трека (и ТОРМОЗ — сброшен)
                break                                             // раскодируется — подождём
            }
            if (roll) ten += shag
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
        /** KEY LOCK: зерно 2048 кадров (43 мс), шаг 1024, поиск стыка ±480 (10 мс), сравнение 512. */
        const val K_G = 2048
        const val K_HS = 1024
        const val K_POISK = 480
        const val K_SRAV = 1024
        /** 2.8.31 (Александр 14.12: «темп −200…+200 %»; «меньше −100 % — пусть играет обратно»): temp = скорость − 1, скорость от
         *  −1× до 3×. −100 % — стоит, −150 % — назад вполовину, −200 % — назад как записано. Без KEY LOCK — как винил (тон с
         *  темпом), с ним — тон тот же (только вперёд, от 0,1×). */
        const val TEMP_MIN = -2f
        /** СВЕСТИ — только вперёд и не медленнее 0,1×. */
        const val SVESTI_MIN = -0.9f
        const val TEMP_MAX = 2f
        const val DIAP_MAX = 2f
        /** Кнопка «±%» на ДЕКАХ: 8 → 16 → 50 → 200. */
        val DIAPAZONY = floatArrayOf(0.08f, 0.16f, 0.5f, 2f)
        /** Темп в диапазоне [dp] и в пределах −1×…3×. */
        fun tempV(t: Float, dp: Float): Float = t.coerceIn(maxOf(-dp, TEMP_MIN), minOf(dp, TEMP_MAX))
        /** Самый узкий диапазон кнопки, в который темп [t] влезает (команда темпа шире диапазона — диапазон раздвигается). */
        fun diapazonDlya(t: Float, bylo: Float): Float =
            if (abs(t) <= bylo + 1e-4f) bylo else DIAPAZONY.firstOrNull { abs(t) <= it + 1e-4f } ?: DIAP_MAX
        /** «−30 % (0,70×)», «−150 % (назад 0,50×)». */
        fun tempStr(t: Float): String = if (1 + t < 0) "%+.1f %% (назад %.2f×)".format(java.util.Locale.ROOT, t * 100, -(1 + t))
            else "%+.1f %% (%.2f×)".format(java.util.Locale.ROOT, t * 100, 1 + t).replace("+0.0 %", "0 %")

        /** Команда темпа (/deki): temp=% (−200…+200) или skorost=множитель (−1…3, «0,7x»). Шире диапазона деки — раздвигаем. */
        fun tempIzZaprosa(d: DekaZvuk, q: Map<String, String>): Boolean {
            val t0 = q["temp"]?.replace(',', '.')?.replace("%", "")?.trim()?.toFloatOrNull()?.let { it / 100f }
                ?: q["skorost"]?.replace(',', '.')?.lowercase(java.util.Locale.ROOT)?.removeSuffix("x")?.trim()?.toFloatOrNull()?.let { it - 1f }
                ?: return false
            if (!t0.isFinite()) return false
            val t = t0.coerceIn(TEMP_MIN, TEMP_MAX)
            d.diapazon = diapazonDlya(t, d.diapazon); d.temp = t
            return true
        }
    }
}

/**
 * Деки, каналы, кроссфейдер, «В УХО». 2.8.29 (Александр 09.12: «всего мне надо 4 деки»): четыре — A, B, C, D (C и D — и
 * звук из видео шлема). У каждой — громкость канала, «в ухо», свой звук (DekaFx) и сторона кроссфейдера: A (−1), B (1) или
 * мимо (0), как на настоящих пультах; по умолчанию A и C — слева, B и D — справа.
 */
class Deki {
    val vse = Array(N) { DekaZvuk("ABCD"[it].toString()) }
    val a get() = vse[0]
    val b get() = vse[1]
    /** −1 — только A, 0 — обе, 1 — только B. */
    @Volatile var kross = 0f
    val kanal = FloatArray(N) { 1f }
    val uho = BooleanArray(N)
    /** Сторона кроссфейдера деки: −1 — A, 1 — B, 0 — мимо (кроссфейдер её не трогает). */
    val storona = intArrayOf(-1, 1, -1, 1)
    var kanalA: Float get() = kanal[0]; set(v) { kanal[0] = v }
    var kanalB: Float get() = kanal[1]; set(v) { kanal[1] = v }
    var uhoA: Boolean get() = uho[0]; set(v) { uho[0] = v }
    var uhoB: Boolean get() = uho[1]; set(v) { uho[1] = v }
    private val bylo = FloatArray(N) { -1f }                // множители прошлого шага (плавность)
    /** 2.8.24 «ПЕРЕХОД»: кроссфейдер сам едет к [krossCel] по [krossShag] за кадр; доехал — деки [stopPosle] стоп. */
    @Volatile var krossCel = Float.NaN; private set
    @Volatile private var krossShag = 0f
    @Volatile private var stopPosle: List<Int> = emptyList()

    /** Кроссфейдер рукой (окно, Плюс) — переход, если ехал, отменяется. */
    fun krossRukoj(v: Float) { krossCel = Float.NaN; kross = v.coerceIn(-1f, 1f) }

    /** С кем сводить деку [n]: играющая с ритмом (кроме неё), иначе соседка по паре (A↔B, C↔D). */
    fun master(n: Int): Int = (0 until N).firstOrNull { it != n && vse[it].igraet && vse[it].bpm > 0 } ?: (n xor 1)

    /** Плавный переход на деку [n] за [sek] с: она играет (сведённая, если ритм найден), кроссфейдер едет к её стороне. */
    fun perehod(n: Int, sek: Float, ostavit: Boolean = false): Svedenie {
        val d = deka(n)
        if (!d.est) return Svedenie(false, "на деке ${d.imya} пусто")
        val m = deka(master(n))
        val s = if (m.igraet && d.bpm > 0 && m.bpm > 0) svesti(n) else null
        if (!d.igraet) { if (d.gotov && d.poz >= d.vsego - 1) d.poz = 0.0; d.igraet = true }
        val st = storona[n]
        if (st == 0) return Svedenie(true, "${d.imya} играет (она мимо кроссфейдера)" + (s?.let { if (it.ok) ", ${it.tekst}" else "" } ?: ""))
        val cel = st.toFloat()
        stopPosle = if (ostavit) emptyList() else (0 until N).filter { it != n && storona[it] == -st && vse[it].igraet }
        krossShag = abs(cel - kross) / (sek.coerceIn(0.5f, 60f) * DekaZvuk.RATE)
        krossCel = cel
        if (s != null && s.ok) svesti(n)                                    // доля — уже на ходу
        return Svedenie(true, "переход на ${d.imya} за ${"%.0f".format(java.util.Locale.ROOT, sek)} с" +
            (s?.let { if (it.ok) ", ${it.tekst}" else " (не свёл: ${it.tekst})" } ?: ""))
    }

    class Svedenie(val ok: Boolean, val tekst: String)

    /**
     * «СВЕСТИ»: деку [n] — под другую ([master]): темп (вдвое быстрее/медленнее — тоже; в пределах диапазона) и доля, если
     * обе играют (место сдвигается меньше чем на полдоли). Ответ — что вышло, словами.
     */
    fun svesti(n: Int): Svedenie {
        val d = deka(n)
        val m = deka(master(n))
        if (!d.est) return Svedenie(false, "на деке ${d.imya} пусто")
        if (d.bpm <= 0) return Svedenie(false, "у деки ${d.imya} ритм не найден")
        if (m.bpm <= 0) return Svedenie(false, if (m.est) "у деки ${m.imya} ритм не найден" else "на деке ${m.imya} пусто")
        if (m.nazad) return Svedenie(false, "дека ${m.imya} играет назад — сводить не с чем")
        val cel = m.bpm * (1 + m.temp)                                      // темп другой деки — в её диапазоне
        var luch = 1.0
        var t = cel / d.bpm - 1
        for (r in doubleArrayOf(2.0, 0.5)) { val x = cel * r / d.bpm - 1; if (abs(x) < abs(t)) { t = x; luch = r } }
        val dp = d.diapazon.coerceIn(0.08f, DekaZvuk.DIAP_MAX)                // 2.8.31: и на ±200 %
        if (abs(t) > dp + 0.0001 || t < DekaZvuk.SVESTI_MIN - 0.0001) return Svedenie(false, "далеко: ${Ritm.bpmStr(d.bpm)} и ${Ritm.bpmStr(cel)} BPM — темп только " +
            "±${(dp * 100).toInt()} % (диапазон темпа шире — кнопка ±%)")
        d.temp = DekaZvuk.tempV(t.toFloat(), dp)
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

    fun igrayut() = vse.any { it.igraet }

    /** 2.8.23: стоящие деки — выгрузить звук из памяти. Ответ — сколько выгрузил. */
    fun vygruzitStoyashchie(): Int = vse.count { it.vygruzit() }

    fun deka(n: Int) = vse[n]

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
        if (!igrayut()) { bylo.fill(-1f); krossCel = Float.NaN; return false }
        val kc = krossCel
        if (!kc.isNaN()) {                                                   // «ПЕРЕХОД» едет
            val k = kross
            val nk = if (k < kc) minOf(kc, k + krossShag * n) else maxOf(kc, k - krossShag * n)
            kross = nk
            if (nk == kc) { krossCel = Float.NaN; for (i in stopPosle) vse[i].igraet = false; stopPosle = emptyList() }
        }
        val (ka, kb) = krossG()
        for (d in 0 until N) {
            val dk = vse[d]
            if (!dk.igraet) { bylo[d] = -1f; continue }
            val u = uho[d]
            val st = when (storona[d]) { -1 -> minOf(1f, ka); 1 -> minOf(1f, kb); else -> 1f }
            val g = kanal[d].coerceIn(0f, 1f) * (if (u) 1f else st)
            val g0 = if (bylo[d] < 0) g else bylo[d]
            bylo[d] = g
            val fx = fx[d]
            val gain = Math.pow(10.0, dk.gainDb.coerceIn(-24f, 12f) / 20.0).toFloat()
            if (fx.neytralno() && gain == 1f) {                                // 2.8.26: без своего звука — как раньше, без копий
                if (u) dk.vzyat(n, ul, ur, g0, g) else dk.vzyat(n, l, r, g0, g)
                continue
            }
            if (tl.size < n) { tl = FloatArray(n); tr = FloatArray(n) }
            java.util.Arrays.fill(tl, 0, n, 0f); java.util.Arrays.fill(tr, 0, n, 0f)
            dk.vzyat(n, tl, tr, gain, gain)                                  // гейн — до полос и эффекта
            fx.obrabotat(tl, tr, n, dk.period / (1 + dk.temp))
            val ol = if (u) ul else l; val or = if (u) ur else r
            for (j in 0 until n) { val gg = g0 + (g - g0) * j / n; ol[j] += tl[j] * gg; or[j] += tr[j] * gg }
        }
        return true
    }

    /** 2.8.26: свой звук дек — фильтр, полосы и эффект в такт (DekaFx). */
    val fx = Array(N) { DekaFx() }
    private var tl = FloatArray(FonMiks.BLOK)
    private var tr = FloatArray(FonMiks.BLOK)

    fun json(): String {
        fun d(i: Int): String { val x = vse[i]
            return "{\"trek\":${FrameServer.json(x.nazvanie)},\"igraet\":${x.igraet}," +
            "\"poz_ms\":${x.pozMs},\"dlit_ms\":${x.dlitMs},\"gotov\":${x.gotov},\"temp\":${"%.3f".format(java.util.Locale.ROOT, x.temp)}," +
            "\"kanal\":${"%.2f".format(java.util.Locale.ROOT, kanal[i])},\"uho\":${uho[i]},\"storona\":\"${STORONY[storona[i] + 1]}\",\"cue_ms\":${x.cue * 1000 / RATE_MS}," +
            "\"bpm\":${"%.2f".format(java.util.Locale.ROOT, x.bpm)},\"po_krugu\":${x.povtor},\"petlya\":${if (x.petlya) "\"" + DekaFx.dolyaStr(x.petlyaDoli) + "\"" else "null"}," +
            "\"metki_ms\":[${x.metki.joinToString(",") { if (it < 0) "null" else (it * 1000 / RATE_MS).toString() }}],\"gain_db\":${"%.1f".format(java.util.Locale.ROOT, x.gainDb)}," +
            "\"diapazon\":${(x.diapazon * 100).toInt()},\"klyuch\":${x.klyuch},\"fx\":${fx[i].json()}," +
            // 2.8.24 для Плюса: сколько раскодировано, выгружен ли звук («▶» загрузит снова), ошибка загрузки
            "\"zagruzheno\":${if (x.vsego > 0) (x.zagruzheno * 100 / x.vsego).coerceIn(0, 100) else 0},\"vygruzhen\":${x.vygruzhen}," +
            "\"oshibka\":${x.oshibka?.let { FrameServer.json(it) } ?: "null"}}" }
        return (0 until N).joinToString(",", "{", ",") { "\"${KLYUCHI[it]}\":${d(it)}" } +
            "\"kross\":${"%.2f".format(java.util.Locale.ROOT, kross)},\"perehod\":${!krossCel.isNaN()}}"
    }

    companion object {
        const val N = 4
        val KLYUCHI = listOf("a", "b", "c", "d")
        /** Сторона кроссфейдера словом (индекс storona + 1). */
        val STORONY = listOf("A", "mimo", "B")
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
