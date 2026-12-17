package com.questclaude.bridge

import com.questclaude.bridge.Json.int
import com.questclaude.bridge.Json.num
import com.questclaude.bridge.Json.obj
import com.questclaude.bridge.Json.str
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * ДИРИЖЁР (2.8.32; Александр 14.12: «три студии, как деки, и дирижёр над ними», docs/MUZYKA-PLAN.md — «Узел»).
 * Три студии S1–S3. В каждой — 4 листа; лист — несколько дорожек (стемы одной части: ударные, бас, гармония…), они
 * играют вместе и по кругу, кратно тактам. Звук листов считает Плюс заранее (свой код, студия, razbor) — мост только
 * играет: в эфире шлем не синтезирует, нагрузка — как у дек.
 *
 * Общий такт: всё стоит на одной сетке ([bpm], такт — 4 доли). Любая команда ждёт границы такта или фразы (квант) и
 * исполняется с точностью до отсчёта — поэтому части больше не «съедаются» (в студии 2.8.22 вызов шёл 0,4–0,5 с).
 * Переходы: kross, filtr, obryv, eho, udarnye, sloy. Сцены — что где звучит; план — сцены и переходы по тактам.
 * Всё звучание — в звуковом потоке FonMiks ([dat]); команды — из любого потока через очередь. Обычная JVM — DirizherTest.
 */
class Dirizher {
    /** Дорожка листа: стерео 48 кГц, вне кучи (как трек деки). */
    class Doroga(val imya: String, val pcm: ShortBuffer, val kadrov: Int) {
        @Volatile var vykl = false
        companion object {
            fun iz(imya: String, st: ShortArray): Doroga {
                val b = ByteBuffer.allocateDirect(st.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
                b.put(st); b.rewind()
                return Doroga(imya, b, st.size / 2)
            }
        }
    }

    /** Лист: дорожки и темп, под который их считали (null — под общий). */
    class List(val imya: String, val dorogi: kotlin.collections.List<Doroga>, val bpm: Double?) {
        val kadrov: Int = dorogi.maxOfOrNull { it.kadrov } ?: 0
        /** Тактов в листе (по его темпу), не меньше 1. */
        fun taktov(): Int { val t = Dsp.RATE * 240.0 / (bpm ?: 120.0); return maxOf(1, Math.round(kadrov / t).toInt()) }
    }

    internal class Ogib(val ot: Long, val do_: Long, val a: Float, val b: Float, val vid: Int) {
        fun v(t: Long): Float {
            if (t <= ot) return a
            if (t >= do_) return b
            val x = (t - ot).toFloat() / (do_ - ot)
            return when (vid) {
                VID_VVERH -> a + (b - a) * sin(x * PI.toFloat() / 2)                 // равная мощность: вход
                VID_VNIZ -> b + (a - b) * cos(x * PI.toFloat() / 2)                 // и выход
                VID_EXP -> a * (b / a).pow(x)                                       // частота фильтра
                else -> a + (b - a) * x
            }
        }
    }

    /** Студия: что играет, где, громкость и фильтр. Меняет только звуковой поток (через задания). */
    inner class Studiya(val n: Int) {
        val listy = arrayOfNulls<List>(LISTOV)
        @Volatile var igraet = -1; internal set
        @Volatile var grom = 1f
        /** Фильтр студии −1…1: меньше нуля — срез верха, больше — низа (как фильтр пульта). */
        @Volatile var filtr = 0f
        internal var poz = 0.0
        internal var gromOgib: Ogib? = null
        internal var lpOgib: Ogib? = null
        internal var hpOgib: Ogib? = null
        internal var stopV = Long.MAX_VALUE
        internal var tolkoPervayaDo = -1L
        internal var fl = 0                                        // какие фильтры включены: 1 — срез верха, 2 — низа
        internal val lpL = Svf(); internal val lpR = Svf(); internal val hpL = Svf(); internal val hpR = Svf()
        val imya get() = "S${n + 1}"

        internal fun nachat(l: Int, t: Long) {
            igraet = l; poz = 0.0; gromOgib = null; lpOgib = null; hpOgib = null; stopV = Long.MAX_VALUE; tolkoPervayaDo = -1L
            lpL.sbros(); lpR.sbros(); hpL.sbros(); hpR.sbros()
        }
        internal fun ostanovit() { igraet = -1; gromOgib = null; lpOgib = null; hpOgib = null; stopV = Long.MAX_VALUE; tolkoPervayaDo = -1L }
    }

    val studii = Array(STUDIJ) { Studiya(it) }
    @Volatile var bpm = 120.0; private set
    /** Громкость дирижёра (после студий), 0…1,5. */
    @Volatile var grom = 1f
    /** Сцены: номер → студия → лист (−1 — молчит). Студии, которых в сцене нет, молчат. */
    @Volatile var sceny: Map<Int, IntArray> = emptyMap()
    /** Часы: отсчётов с пуска; сетка тактов — от [nachalo] через [takt]. */
    @Volatile var chas = 0L; private set
    private var nachalo = 0L
    private var takt = Dsp.RATE * 240.0 / bpm

    private class Zadanie(val kvant: Int, val abs: Long, val chto: String, val d: (Long) -> Unit)
    private class Zhdyot(val t: Long, val chto: String, val d: (Long) -> Unit)
    private val vhod = ConcurrentLinkedQueue<Zadanie>()
    private val zhdut = ArrayList<Zhdyot>()                     // только звуковой поток
    /** Что ждёт исполнения: «такт N — что» (для статуса и пульта). */
    @Volatile var ozhidaet: kotlin.collections.List<String> = emptyList(); private set
    @Volatile var planImya = ""; private set

    // эхо-хвост (переход eho): кольцо всегда пишет выход, при переходе повторяет его с затуханием
    private val ehoL = FloatArray(EHO_KADROV); private val ehoR = FloatArray(EHO_KADROV)
    private var ehoW = 0
    private var ehoOgib: Ogib? = null
    private var ehoGlush = false

    private val bL = FloatArray(BLOK_MAKS); private val bR = FloatArray(BLOK_MAKS)
    private var molchit = true

    /** Звучит ли (или ждёт задания) — FonMiks зовёт [dat] только тогда. */
    fun zvuchit(): Boolean = studii.any { it.igraet >= 0 } || vhod.isNotEmpty() || ehoOgib != null || synchronized(zhdut) { zhdut.isNotEmpty() }

    fun taktSeychas(): Long = floor((chas - nachalo) / takt).toLong() + 1

    // ---------------- команды (любой поток) ----------------

    /** Положить лист (из загрузчика). Играющий лист заменяется на лету с той же позиции. */
    fun polozhit(s: Int, l: Int, list: List?) { studii[s].listy[l] = list }

    fun igraj(s: Int, l: Int, kvant: Int = KV_TAKT) =
        zadanie(kvant, "${studii[s].imya} лист ${l + 1}") { t -> if (studii[s].listy[l] != null) studii[s].nachat(l, t) }

    fun stop(s: Int?, kvant: Int = KV_TAKT) = zadanie(kvant, if (s == null) "стоп всё" else "${studii[s].imya} стоп") { _ ->
        if (s == null) studii.forEach { it.ostanovit() } else studii[s].ostanovit()
    }

    fun ustBpm(b: Double, kvant: Int = KV_TAKT) {
        if (!zvuchit()) { bpm = b.coerceIn(BPM_MIN, BPM_MAKS); nachalo = chas; takt = Dsp.RATE * 240.0 / bpm; return }   // молчит — сразу
        zadanie(kvant, "темп %.1f".format(Locale.ROOT, b)) { t -> bpm = b.coerceIn(BPM_MIN, BPM_MAKS); nachalo = t; takt = Dsp.RATE * 240.0 / bpm }
    }

    /**
     * Переход на студию [cel] (лист [l], по умолчанию — её выбранный/первый) за [taktov] тактов, вид [vid];
     * остальные играющие студии уходят и в конце молчат.
     */
    fun perehod(cel: Int, l: Int?, taktov: Int, vid: String, kvant: Int = KV_TAKT) =
        zadanie(kvant, "переход на ${studii[cel].imya} ($vid, $taktov т.)") { t -> sdelatPerehod(cel, l, taktov, vid, t) }

    fun scena(nomer: Int, kvant: Int = KV_TAKT): Boolean {
        val sc = sceny[nomer] ?: return false
        zadanie(kvant, "сцена $nomer") { t -> postavitScenu(sc, t) }
        return true
    }

    /** Убрать всё, что ждёт (план тоже). */
    fun otmena() { vhod.clear(); synchronized(zhdut) { zhdut.clear() }; ozhidaet = emptyList(); planImya = "" }

    private fun zadanie(kvant: Int, chto: String, d: (Long) -> Unit) { vhod.add(Zadanie(kvant, -1L, chto, d)) }

    // ---------------- исполнение (звуковой поток) ----------------

    private fun sdelatPerehod(cel: Int, l0: Int?, taktov: Int, vid: String, t: Long) {
        val c = studii[cel]
        val l = l0 ?: (if (c.igraet >= 0) c.igraet else (0 until LISTOV).firstOrNull { c.listy[it] != null }) ?: return
        if (c.listy[l] == null) return
        val dl = (maxOf(1, taktov) * takt).roundToLong()
        val konec = t + dl
        val drugie = studii.filter { it !== c && it.igraet >= 0 }
        val bylaCel = c.igraet == l
        if (!bylaCel) c.nachat(l, t)
        when (vid) {
            "kross" -> {
                if (!bylaCel) c.gromOgib = Ogib(t, konec, 0f, 1f, VID_VVERH)
                for (d in drugie) { d.gromOgib = Ogib(t, konec, 1f, 0f, VID_VNIZ); d.stopV = konec }
            }
            "filtr" -> {
                if (!bylaCel) { c.hpOgib = Ogib(t, konec, 2000f, 20f, VID_EXP); c.gromOgib = Ogib(t, t + dl / 4, 0f, 1f, VID_VVERH) }
                for (d in drugie) { d.lpOgib = Ogib(t, konec, 20000f, 120f, VID_EXP); d.gromOgib = Ogib(konec - dl / 4, konec, 1f, 0f, VID_VNIZ); d.stopV = konec }
            }
            "eho" -> {
                for (d in drugie) d.ostanovit()
                ehoOgib = Ogib(t, konec, 1f, 0f, VID_LIN); ehoGlush = true
            }
            "udarnye" -> {
                if (!bylaCel) c.tolkoPervayaDo = konec
                val odin = (takt).roundToLong()
                for (d in drugie) { d.gromOgib = Ogib(t, t + odin, 1f, 0f, VID_VNIZ); d.stopV = t + odin }
            }
            "sloy" -> for (d in drugie) d.stopV = konec
            else -> for (d in drugie) d.ostanovit()                         // obryv
        }
    }

    private fun postavitScenu(sc: IntArray, t: Long) {
        for (s in 0 until STUDIJ) {
            val l = sc.getOrElse(s) { -1 }
            val st = studii[s]
            if (l < 0 || st.listy[l] == null) st.ostanovit()
            else if (st.igraet != l) st.nachat(l, t)
            else { st.gromOgib = null; st.stopV = Long.MAX_VALUE }      // тот же лист — играет дальше, без сбоя
        }
    }

    /** Граница кванта после [t]: 0 — сразу, k — через k тактов сетки (такт, фраза 4, 8). */
    private fun granica(t: Long, kvant: Int): Long {
        if (kvant <= 0) return t
        val shag = takt * kvant
        val k = ceil((t - nachalo) / shag - 1e-9)
        return nachalo + (k * shag).roundToLong()
    }

    private fun prinyat() {
        var z = vhod.poll()
        if (z == null) return
        synchronized(zhdut) {
            while (z != null) {
                val pust = studii.none { it.igraet >= 0 } && ehoOgib == null
                // всё молчит — сетка начинается сейчас: первая команда звучит сразу, без ожидания такта
                if (pust && zhdut.isEmpty()) { nachalo = chas }
                val t = if (z.abs >= 0) z.abs else if (pust && zhdut.isEmpty()) chas else granica(chas, z.kvant)
                zhdut += Zhdyot(t, z.chto, z.d)
                z = vhod.poll()
            }
            zhdut.sortBy { it.t }
            obnovitOzhidaet()
        }
    }

    private fun obnovitOzhidaet() {
        ozhidaet = zhdut.take(8).map { "такт ${floor((it.t - nachalo) / takt).toLong() + 1} — ${it.chto}" }
    }

    /** Добавить [n] отсчётов дирижёра в [l]/[r] (масштаб — как у дек: ±32768). */
    fun dat(l: FloatArray, r: FloatArray, n: Int) {
        prinyat()
        var o = 0
        while (o < n) {
            var m = minOf(n - o, BLOK_MAKS)
            synchronized(zhdut) {
                while (zhdut.isNotEmpty() && zhdut[0].t <= chas) {
                    val z = zhdut.removeAt(0)
                    z.d(maxOf(z.t, chas))
                    if (zhdut.isEmpty()) planImya = ""
                    obnovitOzhidaet()
                }
                if (zhdut.isNotEmpty()) m = minOf(m, (zhdut[0].t - chas).toInt().coerceAtLeast(1))
            }
            for (s in studii) if (s.stopV in chas until chas + m) m = maxOf(1, (s.stopV - chas).toInt())
            kusok(l, r, o, m)
            o += m
        }
    }

    private fun kusok(l: FloatArray, r: FloatArray, o: Int, m: Int) {
        java.util.Arrays.fill(bL, 0, m, 0f); java.util.Arrays.fill(bR, 0, m, 0f)
        for (s in studii) {
            if (s.igraet >= 0 && chas >= s.stopV) s.ostanovit()
            if (s.igraet < 0) continue
            val list = s.listy[s.igraet] ?: run { s.ostanovit(); null } ?: continue
            studiya(s, list, m)
        }
        val g = grom
        val eo = ehoOgib
        val zad = ((60.0 / bpm) * 0.75 * Dsp.RATE).toInt().coerceIn(1, EHO_KADROV - 1)   // 3/16 — «эхо-хвост» в такт
        for (j in 0 until m) {
            val x = bL[j]; val y = bR[j]
            var vl = x; var vr = y
            val ri = (ehoW - zad + EHO_KADROV) % EHO_KADROV
            if (eo != null) {
                val w = eo.v(chas + j)
                val el = ehoL[ri]; val er = ehoR[ri]
                vl += el * w; vr += er * w
                ehoL[ehoW] = (if (ehoGlush) 0f else x) + el * EHO_OS; ehoR[ehoW] = (if (ehoGlush) 0f else y) + er * EHO_OS
            } else { ehoL[ehoW] = x; ehoR[ehoW] = y }
            ehoW = (ehoW + 1) % EHO_KADROV
            l[o + j] += vl * g; r[o + j] += vr * g
        }
        if (eo != null && chas + m >= eo.do_) { ehoOgib = null; ehoGlush = false }
        chas += m
    }

    private fun studiya(s: Studiya, list: List, m: Int) {
        val shag = bpm / (list.bpm ?: bpm)                     // лист считан под другой темп — играем быстрее/медленнее (как винил)
        val dlinaIst = (list.taktov() * Dsp.RATE * 240.0 / (list.bpm ?: bpm))
        val dorogi = list.dorogi
        val tolko1 = s.tolkoPervayaDo
        val ruchka = s.filtr
        val lpRuchka = if (ruchka < -0.02f) 20000f * (120f / 20000f).pow(-ruchka) else 20000f
        val hpRuchka = if (ruchka > 0.02f) 20f * (2000f / 20f).pow(ruchka) else 20f
        val go = s.gromOgib; val lo = s.lpOgib; val ho = s.hpOgib
        val g0 = s.grom
        var p = s.poz
        for (j in 0 until m) {
            val t = chas + j
            if (p >= dlinaIst) p -= dlinaIst
            val i = p.toInt(); val f = (p - i).toFloat()
            var sl = 0f; var sr = 0f
            for ((k, d) in dorogi.withIndex()) {
                if (d.vykl || (k > 0 && tolko1 > t)) continue
                if (i + 1 >= d.kadrov) continue
                val b = d.pcm
                val a0 = b.get(i * 2).toFloat(); val a1 = b.get(i * 2 + 1).toFloat()
                if (f == 0f) { sl += a0; sr += a1 } else {
                    sl += a0 + (b.get(i * 2 + 2) - a0) * f; sr += a1 + (b.get(i * 2 + 3) - a1) * f
                }
            }
            if ((j and 31) == 0) {                                          // частоты фильтров — раз в 32 отсчёта
                val lp = minOf(lpRuchka, lo?.v(t) ?: 20000f)
                val hp = maxOf(hpRuchka, ho?.v(t) ?: 20f)
                s.lpL.nastroit(lp, 0.1f); s.lpR.nastroit(lp, 0.1f); s.hpL.nastroit(hp, 0.1f); s.hpR.nastroit(hp, 0.1f)
                s.fl = (if (lp < 19000f) 1 else 0) or (if (hp > 25f) 2 else 0)
            }
            if (s.fl != 0) {
                if ((s.fl and 1) != 0) { s.lpL.dalshe(sl); s.lpR.dalshe(sr); sl = s.lpL.low; sr = s.lpR.low }
                if ((s.fl and 2) != 0) { s.hpL.dalshe(sl); s.hpR.dalshe(sr); sl = s.hpL.high; sr = s.hpR.high }
            }
            val g = g0 * (go?.v(t) ?: 1f)
            bL[j] += sl * g; bR[j] += sr * g
            p += shag
        }
        s.poz = p
        if (go != null && chas + m >= go.do_ && go.b >= 1f) s.gromOgib = null
    }

    // ---------------- HTTP: команды Плюса (`dirizher` в шлеме) ----------------

    /** Студия из «S2», «2», «s2»; null — нет такой. */
    fun studiyaIz(v: String?): Int? = v?.trim()?.lowercase(Locale.ROOT)?.removePrefix("s")?.toIntOrNull()?.minus(1)?.takeIf { it in 0 until STUDIJ }

    fun kvantIz(v: String?): Int = when (v?.trim()?.lowercase(Locale.ROOT)) {
        null, "", "takt", "такт", "1" -> KV_TAKT
        "srazu", "сразу", "0" -> 0
        "fraza", "фраза", "4" -> 4
        "8", "fraza8" -> 8
        "2" -> 2
        "16" -> 16
        else -> KV_TAKT
    }

    /** Команды без загрузки файлов (её делает Fon). Ответ — замечания (пусто — всё принято). */
    fun upr(q: Map<String, String>): kotlin.collections.List<String> {
        val z = ArrayList<String>()
        val kv = kvantIz(q["kvant"])
        q["bpm"]?.replace(',', '.')?.toDoubleOrNull()?.let { if (it in BPM_MIN..BPM_MAKS) ustBpm(it, if (studii.any { s -> s.igraet >= 0 }) kv else 0) else z += "bpm $it — вне ${BPM_MIN.toInt()}…${BPM_MAKS.toInt()}" }
        q["grom"]?.let { v ->
            val x = q["v"]?.replace(',', '.')?.toFloatOrNull()
            val s = studiyaIz(v)
            if (x == null) z += "grom: нужно v=0…1.5"
            else if (s == null) grom = x.coerceIn(0f, 1.5f) else studii[s].grom = x.coerceIn(0f, 1.5f)
        }
        q["filtr"]?.let { v -> val s = studiyaIz(v); val x = q["v"]?.replace(',', '.')?.toFloatOrNull()
            if (s == null || x == null) z += "filtr=S1&v=-1…1" else studii[s].filtr = x.coerceIn(-1f, 1f) }
        q["doroga"]?.let { v ->
            val s = studiyaIz(v); val l = q["list"]?.toIntOrNull()?.minus(1); val k = q["n"]?.toIntOrNull()?.minus(1)
            val d = if (s != null && l != null && l in 0 until LISTOV && k != null) studii[s].listy[l]?.dorogi?.getOrNull(k) else null
            if (d == null) z += "doroga=S1&list=1&n=2&vykl=1|0 — нет такой дорожки" else d.vykl = q["vykl"] == "1"
        }
        q["igraj"]?.let { v ->
            val s = studiyaIz(v); val l = (q["list"]?.toIntOrNull() ?: 1) - 1
            when {
                s == null -> z += "igraj: студия S1…S3"
                l !in 0 until LISTOV -> z += "list 1…$LISTOV"
                studii[s].listy[l] == null -> z += "${studii[s].imya} лист ${l + 1} пуст — сначала zagruzit"
                else -> igraj(s, l, kv)
            }
        }
        q["stop"]?.let { v -> if (v == "vse" || v == "1" || v.isBlank()) stop(null, kv) else studiyaIz(v)?.let { stop(it, kv) } ?: run { z += "stop: S1…S3 или vse" } }
        q["perehod"]?.let { v ->
            val s = studiyaIz(v)
            val vid = q["vid"]?.lowercase(Locale.ROOT) ?: "kross"
            if (s == null) z += "perehod: студия S1…S3"
            else if (vid !in VIDY) z += "вид перехода: ${VIDY.joinToString()}"
            else perehod(s, q["list"]?.toIntOrNull()?.minus(1)?.takeIf { it in 0 until LISTOV }, q["taktov"]?.toIntOrNull()?.coerceIn(1, 64) ?: 4, vid, kv)
        }
        q["scena"]?.toIntOrNull()?.let { if (!scena(it, kv)) z += "сцены $it нет (есть: ${sceny.keys.sorted().joinToString().ifEmpty { "никаких — их задаёт план" }})" }
        if (q["otmena"] == "1") otmena()
        q["ubrat"]?.let { v -> val s = studiyaIz(v); val l = q["list"]?.toIntOrNull()?.minus(1)
            if (s != null && l != null && l in 0 until LISTOV) { if (studii[s].igraet == l) stop(s, 0); polozhit(s, l, null) } else z += "ubrat=S1&list=2" }
        return z
    }

    /**
     * План (JSON): {"imya":"трек 01","bpm":130,"sceny":{"1":{"S1":1,"S2":0},…},"shagi":[{"takt":1,"scena":1},
     * {"takt":9,"perehod":"S2","taktov":4,"vid":"filtr","list":1},{"takt":17,"igraj":"S3","list":2},{"takt":33,"stop":"vse"}]}.
     * Такты — с 1; такт 1 — граница кванта после команды (или сразу, если всё молчит). Шаги ставятся сразу все —
     * точно по отсчётам, без опозданий. Ответ — замечания.
     */
    fun plan(t: String, kvant: Int = KV_TAKT): kotlin.collections.List<String> {
        val z = ArrayList<String>()
        val o = Json.obekt(t) ?: return listOf("план — не JSON-объект")
        val noveSceny = HashMap(sceny)
        o.obj("sceny")?.forEach { (k, v) ->
            val n = k.toIntOrNull() ?: run { z += "сцена «$k» — номер?"; return@forEach }
            @Suppress("UNCHECKED_CAST") val m = v as? Map<String, Any?> ?: run { z += "сцена $n — объект {\"S1\":1,…}"; return@forEach }
            noveSceny[n] = IntArray(STUDIJ) { s -> ((m["S${s + 1}"] ?: m["s${s + 1}"]) as? Number)?.toInt()?.minus(1) ?: -1 }
        }
        sceny = noveSceny
        val b = o.num("bpm")
        @Suppress("UNCHECKED_CAST") val shagi = (o["shagi"] as? kotlin.collections.List<Any?>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
        if (shagi.isEmpty()) { if (z.isEmpty() && o["sceny"] == null) z += "в плане нет shagi"; return z }
        for (sh in shagi) {
            val tk = sh.int("takt")
            if (tk == null || tk < 1) z += "шаг без «takt» (с 1): $sh"
            sh.str("perehod")?.let { if (studiyaIz(it) == null) z += "perehod «$it» — S1…S3" }
            sh.str("vid")?.let { if (it !in VIDY) z += "вид «$it» — ${VIDY.joinToString()}" }
            sh.int("scena")?.let { if (it !in noveSceny) z += "сцены ${it} нет в плане" }
        }
        if (z.isNotEmpty()) return z
        val imya = o.str("imya") ?: "план"
        planImya = imya
        if (b != null && b in BPM_MIN..BPM_MAKS) ustBpm(b, if (studii.any { it.igraet >= 0 }) kvant else 0)
        vhod.add(Zadanie(kvant, -1L, "$PLAN «$imya»") { t0 ->
            val tk = Dsp.RATE * 240.0 / bpm
            synchronized(zhdut) {
                for (sh in shagi) {
                    val at = t0 + ((sh.int("takt")!! - 1) * tk).roundToLong()
                    val d = shagIz(sh) ?: continue
                    zhdut += Zhdyot(at, d.first, d.second)
                }
                zhdut.sortBy { it.t }
                obnovitOzhidaet()
            }
        })
        return z
    }

    private fun shagIz(sh: Map<String, Any?>): Pair<String, (Long) -> Unit>? {
        sh.int("scena")?.let { n -> val sc = sceny[n] ?: return null; return "сцена $n" to { t -> postavitScenu(sc, t) } }
        sh.str("perehod")?.let { v ->
            val s = studiyaIz(v) ?: return null
            val vid = sh.str("vid") ?: "kross"; val tk = sh.int("taktov") ?: 4; val l = sh.int("list")?.minus(1)
            return "переход на ${studii[s].imya} ($vid)" to { t -> sdelatPerehod(s, l, tk, vid, t) }
        }
        sh.str("igraj")?.let { v ->
            val s = studiyaIz(v) ?: return null; val l = (sh.int("list") ?: 1) - 1
            return "${studii[s].imya} лист ${l + 1}" to { t -> if (studii[s].listy.getOrNull(l) != null) studii[s].nachat(l, t) }
        }
        sh.str("stop")?.let { v ->
            val s = studiyaIz(v)
            return (if (s == null) "стоп всё" else "${studii[s].imya} стоп") to { _ -> if (s == null) studii.forEach { it.ostanovit() } else studii[s].ostanovit() }
        }
        sh.num("grom")?.let { g -> val s = studiyaIz(sh.str("studiya")); return "громкость" to { _ -> if (s == null) grom = g.toFloat() else studii[s].grom = g.toFloat() } }
        sh.num("filtr")?.let { f -> val s = studiyaIz(sh.str("studiya")) ?: return null; return "фильтр ${studii[s].imya}" to { _ -> studii[s].filtr = f.toFloat().coerceIn(-1f, 1f) } }
        return null
    }

    fun json(): String = buildString {
        append("{\"bpm\":").append(String.format(Locale.ROOT, "%.1f", bpm))
        append(",\"takt\":").append(if (studii.any { it.igraet >= 0 }) taktSeychas() else 0)
        append(",\"grom\":").append(String.format(Locale.ROOT, "%.2f", grom))
        append(",\"plan\":").append(kav(planImya))
        append(",\"ozhidaet\":[").append(ozhidaet.joinToString(",") { kav(it) }).append(']')
        append(",\"sceny\":[").append(sceny.keys.sorted().joinToString(",")).append(']')
        append(",\"studii\":[")
        for ((i, s) in studii.withIndex()) {
            if (i > 0) append(',')
            append("{\"imya\":\"").append(s.imya).append("\",\"igraet\":").append(s.igraet + 1)
            append(",\"grom\":").append(String.format(Locale.ROOT, "%.2f", s.grom)).append(",\"filtr\":").append(String.format(Locale.ROOT, "%.2f", s.filtr))
            append(",\"listy\":[")
            for (l in 0 until LISTOV) {
                if (l > 0) append(',')
                val x = s.listy[l]
                if (x == null) append("null") else {
                    append("{\"imya\":").append(kav(x.imya)).append(",\"taktov\":").append(x.taktov())
                    append(",\"bpm\":").append(x.bpm?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "null")
                    append(",\"dorogi\":[").append(x.dorogi.joinToString(",") { "{\"imya\":${kav(it.imya)},\"vykl\":${it.vykl}}" }).append("]}")
                }
            }
            append("]}")
        }
        append("]}")
    }

    companion object {
        const val STUDIJ = 3
        const val LISTOV = 4
        const val KV_TAKT = 1
        const val BPM_MIN = 40.0
        const val BPM_MAKS = 220.0
        val VIDY = listOf("kross", "filtr", "obryv", "eho", "udarnye", "sloy")
        /** Подписи видов для пульта. */
        val VIDY_RU = mapOf("kross" to "КРОСС", "filtr" to "ФИЛЬТР", "obryv" to "ОБРЫВ", "eho" to "ЭХО", "udarnye" to "СНАЧАЛА УДАРНЫЕ", "sloy" to "СЛОЕМ")
        private const val PLAN = "план"
        private const val BLOK_MAKS = 2048
        private const val EHO_KADROV = 96000
        private const val EHO_OS = 0.55f
        private const val VID_LIN = 0
        private const val VID_VVERH = 1
        private const val VID_VNIZ = 2
        private const val VID_EXP = 3
        /** Сколько памяти держат листы (дорожки вне кучи): больше — новый лист не грузим. */
        const val MAKS_BAJT = 320L * 1024 * 1024
        /** Дорожка листа не длиннее (с): 3 минуты. */
        const val MAKS_SEK = 180
    }

    private fun kav(t: String) = buildString {
        append('"')
        for (c in t) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", c.code))
            else -> append(c)
        }
        append('"')
    }

    /** Сколько байт занимают все листы. */
    fun bajt(): Long = studii.sumOf { s -> s.listy.sumOf { l -> l?.dorogi?.sumOf { it.kadrov * 4L } ?: 0L } }
}
