package com.questclaude.bridge

import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * Студия (2.8.22, этап 1, docs/STUDIYA.md): 8 каналов — по строке сетки. Канал: инструмент → громкость, панорама,
 * посыл в ревербератор → шина (срез низа 30 Гц) + ревер → лимитер (−1 dBFS) → громкость студии → в FonMiks рядом с
 * деками (дальше — пульт, запись, эфир). Такт — по отсчётам: шаг (шестнадцатая) = 48000·60/BPM/4, свинг сдвигает
 * чётные шестнадцатые. Бас и аккорд играют ступень узора в ладу проекта; нота держится до следующего удара строки.
 * Пальцы и HTTP меняют проект на лету; инструмент меняется без щелчка (старый доигрывает хвост). Тот же код рендерит
 * в файл ([rendrovat]) — «СОБРАТЬ ПЕТЛЮ». Обычная JVM — StudiyaTest.
 */
class Studiya(val zvuki: StudiyaZvuki, proekt: StudiyaProekt = StudiyaProekt()) {
    @Volatile var proekt = proekt
        private set

    private class Kanal {
        var ist: StudiyaZvuki.Istochnik? = null
        var ukhodit: Instrument? = null
        var ukhoditOtsch = 0
        @Volatile var novyj: StudiyaZvuki.Istochnik? = null
        var zvukId = ""
        val noty = IntArray(3) { -1 }
        var derzhitShagov = 0
        var probaOtsch = 0
        var gl = 1f; var gr = 1f
        val l = FloatArray(BLOK); val r = FloatArray(BLOK)
    }
    private val kanaly = Array(StudiyaProekt.STROK) { Kanal() }
    private val reverb = Reverb()
    private val srezL = SrezNiza(); private val srezR = SrezNiza()
    private val srezL2 = SrezNiza(); private val srezR2 = SrezNiza()   // два подряд — 12 dB/окт ниже 30 Гц
    private val limiter = Limiter()
    private val bl = FloatArray(BLOK); private val br = FloatArray(BLOK); private val posyl = FloatArray(BLOK)
    private val komandy = ConcurrentLinkedQueue<Int>()

    @Volatile var igraet = false; private set
    /** Какой шаг (0…15) и узор звучат — для бегунка на экране. */
    @Volatile var shag = 0; private set
    @Volatile var uzorIgraet = 0; private set
    /** Насколько лимитер убавлял (1 — не трогал) и пик выхода — для полоски. */
    @Volatile var uroven = 0f; private set
    private var poz = 0.0                 // отсчётов от «▶»
    private var osnova = 0.0              // где ровный (без свинга) шаг
    private var sledSobytie = 0.0
    private var hvost = HVOST_BLOKOV
    /** 2.8.23: инструменты собраны (лениво — при первом «▶» или пробе; до того студия не занимает ни памяти, ни времени). */
    @Volatile var gotova = false
        private set

    // ---- команды (из пальцев/HTTP; звук применяет в начале куска) ----
    fun pusk() { if (!gotova) sverit(); komandy.add(PUSK) }
    fun stop() { komandy.add(STOP) }
    fun pereklyuchit() { if (!gotova) sverit(); komandy.add(if (igraet) STOP else PUSK) }
    /** Послушать строку [r] (касание клетки, выбор звука). */
    fun proba(r: Int) { if (!gotova) sverit(); if (r in 0 until StudiyaProekt.STROK) komandy.add(PROBA + r) }

    /** Новый проект целиком (JSON уже разобран) — каналы подтянут звуки. */
    fun zamenitProekt(p: StudiyaProekt) { proekt = p; if (gotova) sverit() }

    /**
     * Сверить звуки каналов с проектом: где поменялся — собрать инструмент (не в потоке звука) и отдать каналу.
     * Ответ — замечания (неизвестный звук → звук строки по умолчанию).
     */
    fun sverit(): List<String> {
        val z = ArrayList<String>()
        val p = proekt
        for (r in 0 until StudiyaProekt.STROK) {
            val k = kanaly[r]
            val id = p.stroki[r].zvuk
            if (id == k.zvukId && (k.ist != null || k.novyj != null)) continue
            var ist = zvuki.sozdat(id, p)
            if (ist == null) {
                z += "строка ${r + 1}: звука «$id» нет — оставил «${Presety.PO_UMOLCHANIYU[r]}»"
                p.stroki[r].zvuk = Presety.PO_UMOLCHANIYU[r]
                ist = zvuki.sozdat(Presety.PO_UMOLCHANIYU[r], p)
            }
            k.zvukId = p.stroki[r].zvuk
            k.novyj = ist
        }
        gotova = true
        return z
    }

    /** Описание звука строки (для экрана и паспорта). */
    fun zvukStroki(r: Int): StudiyaZvuki.Zvuk? = (kanaly[r].novyj ?: kanaly[r].ist)?.zvuk ?: zvuki.opisanie(proekt.stroki[r].zvuk, proekt)

    fun zvuchit(): Boolean = igraet || komandy.isNotEmpty() || hvost < HVOST_BLOKOV

    /**
     * Добавить [n] (≤ [BLOK]) отсчётов студии в [l]/[r] с множителем [mnozh] (FonMiks — шкала 16 бит: 32768 × громкость).
     * Ответ — звучало ли.
     */
    fun dat(l: FloatArray, r: FloatArray, n: Int, mnozh: Float): Boolean {
        sdelat(n)
        val g = proekt.grom * mnozh
        for (j in 0 until n) { l[j] += bl[j] * g; r[j] += br[j] * g }
        return hvost < HVOST_BLOKOV
    }

    /** Следующие [n] отсчётов студии (после лимитера, без громкости студии) — в [bl]/[br]. */
    private fun sdelat(n: Int) {
        require(n in 1..BLOK)
        primenit()
        java.util.Arrays.fill(bl, 0, n, 0f); java.util.Arrays.fill(br, 0, n, 0f); java.util.Arrays.fill(posyl, 0, n, 0f)
        for (k in kanaly) { java.util.Arrays.fill(k.l, 0, n, 0f); java.util.Arrays.fill(k.r, 0, n, 0f) }
        var j = 0
        while (j < n) {
            var konec = n
            if (igraet) {
                val doS = ceil(sledSobytie - poz).toInt()
                if (doS <= 0) { naShage(); continue }
                konec = minOf(n, j + doS)
            }
            for (k in kanaly) {
                k.ist?.instr?.dat(k.l, k.r, j, konec - j)
                k.ukhodit?.dat(k.l, k.r, j, konec - j)
            }
            poz += konec - j
            j = konec
        }
        val p = proekt
        var pik = 0f
        for ((i, k) in kanaly.withIndex()) {
            k.ukhodit?.let { k.ukhoditOtsch -= n; if (k.ukhoditOtsch <= 0 || !it.zvuchit()) k.ukhodit = null }
            if (k.probaOtsch > 0) { k.probaOtsch -= n; if (k.probaOtsch <= 0) otpustit(k) }
            val s = p.stroki[i]
            val g = if (s.vykl) 0f else s.grom
            val ugol = (s.pan.coerceIn(-1f, 1f) + 1f) * (PI / 4)
            val gl0 = k.gl; val gr0 = k.gr
            val gl1 = (cos(ugol) * 1.4142).toFloat() * g * PRED; val gr1 = (sin(ugol) * 1.4142).toFloat() * g * PRED
            k.gl = gl1; k.gr = gr1
            val rev = k.ist?.rev ?: 0f
            for (x in 0 until n) {
                val t = x.toFloat() / n
                val a = k.l[x] * (gl0 + (gl1 - gl0) * t); val b = k.r[x] * (gr0 + (gr1 - gr0) * t)
                bl[x] += a; br[x] += b
                if (rev > 0f) posyl[x] += (a + b) * 0.5f * rev
            }
        }
        for (x in 0 until n) { bl[x] = srezL2.dalshe(srezL.dalshe(bl[x])); br[x] = srezR2.dalshe(srezR.dalshe(br[x])) }
        reverb.obrabotat(posyl, bl, br, 0, n)
        limiter.obrabotat(bl, br, 0, n)
        for (x in 0 until n) { val a = maxOf(abs(bl[x]), abs(br[x])); if (a > pik) pik = a }
        uroven = pik
        hvost = if (pik > 1e-4f || igraet) 0 else minOf(hvost + 1, HVOST_BLOKOV)
    }

    private fun primenit() {
        for (k in kanaly) k.novyj?.let { nov ->
            k.novyj = null
            k.ist?.instr?.let { st -> st.vsyoVykl(); k.ukhodit = st; k.ukhoditOtsch = Dsp.RATE }
            k.ist = nov
            k.noty.fill(-1); k.derzhitShagov = 0
        }
        while (true) {
            val c = komandy.poll() ?: break
            when {
                c == PUSK -> if (!igraet) {
                    igraet = true; poz = 0.0; osnova = 0.0; sledSobytie = 0.0; shag = 0
                    uzorIgraet = proekt.cepochka().first()
                }
                c == STOP -> if (igraet) { igraet = false; for (k in kanaly) otpustit(k) }
                c >= PROBA -> {
                    val r = c - PROBA
                    val k = kanaly[r]
                    udarit(r, k, if (igraet) uzorIgraet else proekt.uzor, 0.85f)
                    k.probaOtsch = (proekt.shagOtschetov() * 2).toInt()
                }
            }
        }
    }

    private fun otpustit(k: Kanal) {
        val ins = k.ist?.instr ?: return
        for (i in 0 until 3) if (k.noty[i] >= 0) { ins.notaVykl(k.noty[i]); k.noty[i] = -1 }
        k.derzhitShagov = 0
    }

    private fun udarit(r: Int, k: Kanal, u: Int, sila: Float) {
        val ist = k.ist ?: return
        val p = proekt
        otpustit(k)
        when (ist.vid) {
            "bas" -> { val n = p.notaBasa(p.uzory[u].stupen); k.noty[0] = n; ist.instr.notaVkl(n, sila) }
            "akkord" -> { val a = p.akkord(p.uzory[u].stupen); for (i in 0 until 3) { k.noty[i] = a[i]; ist.instr.notaVkl(a[i], sila * 0.8f) } }
            else -> {
                if (ist.vid == "het") for (x in kanaly) if (x !== k && x.ist?.vid == "otkr") x.ist?.instr?.let { (it as? BarabanSintez)?.zaglushit() }
                k.noty[0] = ist.nota; ist.instr.notaVkl(ist.nota, sila)
            }
        }
    }

    /** Шаг сетки: отпустить отзвучавшее, ударить отмеченное, следующий шаг (свинг — чётные шестнадцатые позже). */
    private fun naShage() {
        val p = proekt
        val u = uzorIgraet
        val s = shag
        for (r in 0 until StudiyaProekt.STROK) {
            val k = kanaly[r]
            if (k.derzhitShagov > 0 && --k.derzhitShagov == 0) otpustit(k)
            val v = p.kletka(u, r, s)
            if (v > 0 && !p.stroki[r].vykl) {
                udarit(r, k, u, if (v == 2) 1f else 0.78f)
                var dal = s + 1
                while (dal < StudiyaProekt.SHAGOV && p.kletka(u, r, dal) == 0) dal++
                k.derzhitShagov = dal - s
            }
        }
        val dlina = p.shagOtschetov()
        osnova += dlina
        var sled = s + 1
        if (sled >= StudiyaProekt.SHAGOV) {
            sled = 0
            val c = p.cepochka()
            uzorIgraet = if (p.tsep) c[(c.indexOf(u) + 1).let { if (it <= 0 || it >= c.size) 0 else it }] else p.uzor
        }
        shag = sled
        sledSobytie = osnova + if (sled % 2 == 1) (p.sving - 50) / 50.0 * dlina else 0.0
    }

    /**
     * Рендер в память (тот же звук, что живьём): [razogrev] — сначала один круг вхолостую (хвосты ревера и нот уже
     * звучат — петля без шва), потом [krugov] кругов цепочки, потом [hvostSek] — дозвучать после остановки.
     * Ответ — стерео float L R L R, громкость — полная (лимитер −1 dBFS), без «громкости студии».
     */
    fun rendrovat(krugov: Int, razogrev: Boolean, hvostSek: Float): FloatArray {
        val p = proekt
        val krug = Math.round(p.shagOtschetov() * StudiyaProekt.SHAGOV * p.cepochka().size).toInt()
        val vsego = krug * krugov + (hvostSek * Dsp.RATE).toInt()
        val out = FloatArray(vsego * 2)
        pusk()
        if (razogrev) { var x = 0; while (x < krug) { val n = minOf(BLOK, krug - x); sdelat(n); x += n } }
        var o = 0
        while (o < vsego) {
            if (o >= krug * krugov && igraet) stop()
            val n = minOf(BLOK, vsego - o, if (o < krug * krugov) krug * krugov - o else BLOK)
            sdelat(n)
            for (x in 0 until n) { out[2 * (o + x)] = bl[x]; out[2 * (o + x) + 1] = br[x] }
            o += n
        }
        return out
    }

    /**
     * Команды (HTTP /studiya, Плюс, Продюсер; окно — то же через прямые вызовы): pusk=1, stop=1, bpm=N|+2|-2, uzor=A…D,
     * tsep=1|0, stupen=N (u=узор), tonika=A|ля, lad=minor…, lad_krug=1, sving=50…75, grom=0…100, ochistit=1|A,
     * kopiya=B (текущий → B), kletka=Строка,Шаг,0|1|2 (с 1; u=узор), stroka=N c zvuk=ID | vykl=1|0 | sgrom=0…100 |
     * pan=−100…100, proba=N. Ответ — замечания (пусто — всё принято).
     */
    fun upr(q: Map<String, String>): List<String> {
        val z = ArrayList<String>()
        val p = proekt
        fun dek(s: String?) = s?.let { try { java.net.URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }?.trim()
        val u = dek(q["u"])?.let { StudiyaProekt.uzorIz(it) } ?: p.uzor
        q["bpm"]?.let { v ->
            val n = if (v.startsWith("+") || v.startsWith("-") || v.startsWith("%2B")) p.bpm + (dek(v)?.toIntOrNull() ?: 0) else v.toIntOrNull()
            if (n == null || n !in StudiyaProekt.BPM_MIN..StudiyaProekt.BPM_MAKS) z += "bpm — ${StudiyaProekt.BPM_MIN}…${StudiyaProekt.BPM_MAKS}" else p.bpm = n
        }
        dek(q["uzor"])?.let { v -> StudiyaProekt.uzorIz(v)?.let { p.uzor = it } ?: run { z += "узор — A…D" } }
        q["tsep"]?.let { p.tsep = it == "1" }
        q["stupen"]?.toIntOrNull()?.let { if (it in 1..7) p.uzory[u].stupen = it else z += "ступень — 1…7" }
        dek(q["tonika"])?.let { v -> StudiyaProekt.tonikaIz(v)?.let { p.tonika = it } ?: run { z += "тоника «$v» — не знаю" } }
        dek(q["lad"])?.let { v -> if (v in StudiyaProekt.LADY) p.lad = v else z += "лад — ${StudiyaProekt.LADY.keys.joinToString()}" }
        if (q["lad_krug"] == "1") {
            val k = StudiyaProekt.LAD_KRUG
            val i = k.indexOfFirst { it.first == p.tonika && it.second == p.lad }
            val (t, l) = k[(i + 1) % k.size]; p.tonika = t; p.lad = l
        }
        q["sving"]?.toIntOrNull()?.let { p.sving = it.coerceIn(50, 75) }
        q["grom"]?.toIntOrNull()?.let { p.grom = it.coerceIn(0, 100) / 100f }
        q["ochistit"]?.let { v -> (if (v == "1") p.uzor else StudiyaProekt.uzorIz(v))?.let { p.uzory[it].ochistit() } }
        q["kopiya"]?.let { v -> StudiyaProekt.uzorIz(v)?.let { if (it != u) p.uzory[it].kopiyaIz(p.uzory[u]) } ?: run { z += "копия — в A…D" } }
        dek(q["kletka"])?.let { v ->
            val c = v.split(',').mapNotNull { it.trim().toIntOrNull() }
            if (c.size == 3 && c[0] in 1..StudiyaProekt.STROK && c[1] in 1..StudiyaProekt.SHAGOV && c[2] in 0..2) p.postavit(u, c[0] - 1, c[1] - 1, c[2])
            else z += "клетка — строка 1…8, шаг 1…16, 0|1|2"
        }
        q["stroka"]?.toIntOrNull()?.let { n ->
            if (n !in 1..StudiyaProekt.STROK) { z += "строка — 1…8"; return@let }
            val s = p.stroki[n - 1]
            dek(q["zvuk"])?.let { id -> if (zvuki.opisanie(id, p) != null) { s.zvuk = id; z += sverit() } else z += "звука «$id» нет (список — /studiya/zvuki)" }
            q["vykl"]?.let { s.vykl = it == "1" }
            q["sgrom"]?.toIntOrNull()?.let { s.grom = it.coerceIn(0, 100) / 100f }
            q["pan"]?.toIntOrNull()?.let { s.pan = it.coerceIn(-100, 100) / 100f }
        }
        q["proba"]?.toIntOrNull()?.let { if (it in 1..StudiyaProekt.STROK) proba(it - 1) }
        if (q["stop"] == "1") stop()
        if (q["pusk"] == "1") pusk()
        return z
    }

    /** Звуки для списка (JSON). */
    fun zvukiJson(): String = zvuki.spisok(proekt).joinToString(",", "[", "]") { z ->
        "{\"id\":${FrameServer.json(z.id)},\"imya\":${FrameServer.json(z.imya)},\"vid\":\"${z.vid}\",\"pak\":${FrameServer.json(z.pak)}," +
            "\"licenziya\":${FrameServer.json(z.licenziya)},\"avtor\":${FrameServer.json(z.avtor)}}"
    }

    /** Состояние для окна и Плюса. */
    fun json(): String {
        val p = proekt
        val sb = StringBuilder(512)
        sb.append("{\"igraet\":").append(igraet).append(",\"shag\":").append(shag).append(",\"uzor_igraet\":\"").append('A' + uzorIgraet)
            .append("\",\"uroven\":").append(String.format(Locale.ROOT, "%.2f", uroven)).append(",\"zvuki\":[")
        for (r in 0 until StudiyaProekt.STROK) {
            if (r > 0) sb.append(',')
            val z = zvukStroki(r)
            sb.append("{\"id\":").append(FrameServer.json(p.stroki[r].zvuk)).append(",\"imya\":").append(FrameServer.json(z?.imya ?: "?"))
                .append(",\"vid\":\"").append(z?.vid ?: "").append("\"}")
        }
        sb.append("],\"proekt\":").append(p.json()).append('}')
        return sb.toString()
    }

    /** Паспорт трека: что из чего сделано (звучащие строки цепочки) и титры для CC BY / MIT. */
    fun pasport(imya: String, sek: Double, krugov: Int): String {
        val p = proekt
        val c = p.cepochka()
        val zvuchat = (0 until StudiyaProekt.STROK).filter { r -> !p.stroki[r].vykl && c.any { u -> (0 until StudiyaProekt.SHAGOV).any { p.kletka(u, r, it) > 0 } } }
        val opis = zvuchat.mapNotNull { r -> zvukStroki(r)?.let { r to it } }
        val titry = opis.map { it.second }.filter { it.licenziya != "своё" && it.licenziya != "CC0" }.distinctBy { it.id }
            .map { "Звук «${it.imya}» — ${it.avtor} (${it.licenziya})${if (it.ssylka.isNotEmpty()) " " + it.ssylka else ""}" }
        val vsyoNashe = opis.all { it.second.licenziya == "своё" }
        val sb = StringBuilder()
        sb.append("{\"imya\":").append(FrameServer.json(imya)).append(",\"programma\":\"Студия Плюса (мост $VERSIYA)\"")
            .append(",\"bpm\":").append(p.bpm).append(",\"lad\":").append(FrameServer.json(p.ladImya()))
            .append(",\"uzory\":\"").append(c.joinToString("") { ('A' + it).toString() }).append("\",\"krugov\":").append(krugov)
            .append(",\"sek\":").append(String.format(Locale.ROOT, "%.1f", sek))
            .append(",\"chistota\":").append(FrameServer.json(if (vsyoNashe) "100 % своё: синтез моста" else "своё + звуки паков (лицензии ниже)"))
            .append(",\"zvuki\":[")
        opis.forEachIndexed { i, (r, z) ->
            if (i > 0) sb.append(',')
            sb.append("{\"stroka\":").append(FrameServer.json(Presety.VIDY_IMENA[Presety.VIDY[r]] ?: "")).append(",\"id\":").append(FrameServer.json(z.id))
                .append(",\"imya\":").append(FrameServer.json(z.imya)).append(",\"istochnik\":").append(FrameServer.json(z.pak))
                .append(",\"avtor\":").append(FrameServer.json(z.avtor)).append(",\"licenziya\":").append(FrameServer.json(z.licenziya))
                .append(",\"ssylka\":").append(FrameServer.json(z.ssylka)).append('}')
        }
        sb.append("],\"titry\":").append(StudiyaZvuki.spisokJson(titry)).append(",\"proekt\":").append(p.json()).append('}')
        return sb.toString()
    }

    companion object {
        const val BLOK = FonMiks.BLOK
        const val VERSIYA = "2.8.23"
        /** Перед шиной: 8 каналов вместе не должны сразу упираться в лимитер. */
        const val PRED = 0.72f
        private const val HVOST_BLOKOV = 120           // ~2,5 с тишины после звука — поток музыки можно гасить
        private const val PUSK = 1
        private const val STOP = 2
        private const val PROBA = 100
    }
}
