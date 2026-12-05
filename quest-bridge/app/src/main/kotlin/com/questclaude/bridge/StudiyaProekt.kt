package com.questclaude.bridge

import com.questclaude.bridge.Json.int
import com.questclaude.bridge.Json.num
import com.questclaude.bridge.Json.obj
import com.questclaude.bridge.Json.str
import com.questclaude.bridge.Json.bool
import java.util.Locale

/**
 * Проект студии (2.8.22): всё, что нужно, чтобы музыка зазвучала так же завтра, — данные (JSON). Его правят пальцы
 * (сетка), Плюс («бит 90, лоу-фай») и Продюсер (совет → «да»). Узор — 8 строк × 16 шагов (шаг — шестнадцатая):
 * «.» — пусто, «x» — удар, «X» — с акцентом; у узора — ступень лада (бас и аккорд играют её). Четыре узора A–D;
 * «цепь» — играть A→B→C→D подряд (пустые — мимо): одна петля на 4 такта с ходом аккордов.
 * Пример: {"bpm":90,"sving":54,"tonika":"A","lad":"minor","uzor":"A","tsep":true,
 *   "stroki":[{"zvuk":"sint:bochka-panch","grom":0.9},…], "uzory":{"A":{"stupen":1,"kletki":["x.......x.......",…]}}}
 * Обычная JVM — StudiyaTest.
 */
class StudiyaProekt {
    class Stroka(@Volatile var zvuk: String, @Volatile var grom: Float = 0.8f, @Volatile var pan: Float = 0f,
                 @Volatile var vykl: Boolean = false)

    class Uzor(@Volatile var stupen: Int = 1) {
        val kletki = Array(STROK) { ByteArray(SHAGOV) }
        fun pust() = kletki.all { r -> r.all { it.toInt() == 0 } }
        fun ochistit() { for (r in kletki) r.fill(0) }
        fun kopiyaIz(u: Uzor) { stupen = u.stupen; for (i in 0 until STROK) u.kletki[i].copyInto(kletki[i]) }
    }

    @Volatile var bpm = 90
    /** Свинг, %: 50 — ровно, 58–62 — «качает», 75 — тройками. */
    @Volatile var sving = 50
    @Volatile var tonika = 9
    @Volatile var lad = "minor"
    /** Громкость студии 0…1 (после лимитера). */
    @Volatile var grom = 0.8f
    @Volatile var uzor = 0
    @Volatile var tsep = false
    val stroki = Array(STROK) { Stroka(Presety.PO_UMOLCHANIYU[it], GROM_UMOLCH[it]) }
    val uzory = Array(UZOROV) { Uzor(STUPENI_UMOLCH[it]) }
    /** Свои пресеты проекта (id «moy:…»): данные, а не код. */
    @Volatile var presety: List<Preset> = emptyList()

    /** Шаг [s] строки [r] узора [u]: 0 пусто, 1 удар, 2 акцент. */
    fun kletka(u: Int, r: Int, s: Int): Int = uzory[u].kletki[r][s].toInt()

    fun postavit(u: Int, r: Int, s: Int, v: Int) { uzory[u].kletki[r][s] = v.coerceIn(0, 2).toByte() }

    /** Какие узоры играет цепь: непустые по порядку (все пустые — текущий). */
    fun cepochka(): List<Int> = if (!tsep) listOf(uzor) else (0 until UZOROV).filter { !uzory[it].pust() }.ifEmpty { listOf(uzor) }

    /** Отсчётов на шаг (шестнадцатую). */
    fun shagOtschetov(): Double = Dsp.RATE * 60.0 / bpm / 4.0

    // ---- лад и ноты ----
    fun intervaly(): IntArray = LADY[lad] ?: LADY.getValue("minor")

    /** Полутона ступени [d] (1…, выше 7 — следующая октава) от тоники. */
    fun polutona(d: Int): Int { val iv = intervaly(); val i = d - 1; return iv[((i % 7) + 7) % 7] + 12 * Math.floorDiv(i, 7) }

    /** Нота баса для ступени: октава до-2…си-2 (A2 = 110 Гц). */
    fun notaBasa(st: Int): Int { var n = 36 + tonika + polutona(st); while (n > 47) n -= 12; while (n < 36) n += 12; return n }

    /** Трезвучие ступени — около середины клавиатуры (корень соль-3…фа♯-4). */
    fun akkord(st: Int): IntArray {
        var k = 48 + tonika + polutona(st)
        while (k < 55) k += 12
        while (k > 66) k -= 12
        val p0 = polutona(st)
        return intArrayOf(k, k + polutona(st + 2) - p0, k + polutona(st + 4) - p0)
    }

    /** «i», «VI», «ii°» — ступень с видом аккорда (малые — минор, «°» — уменьшённый). */
    fun rimskaya(st: Int): String {
        val r = RIM[(st - 1).coerceIn(0, 6)]
        val t = polutona(st + 2) - polutona(st)
        val q = polutona(st + 4) - polutona(st)
        return when { t == 3 && q == 6 -> r.lowercase(Locale.ROOT) + "°"; t == 3 -> r.lowercase(Locale.ROOT); else -> r }
    }

    fun ladImya(): String = "${TONIKI_RU[tonika]} ${LADY_RU[lad] ?: lad}"

    // ---- JSON ----
    fun json(): String {
        val sb = StringBuilder(2048)
        sb.append("{\"bpm\":").append(bpm).append(",\"sving\":").append(sving)
            .append(",\"tonika\":\"").append(TONIKI[tonika]).append("\",\"lad\":\"").append(lad).append('"')
            .append(",\"lad_imya\":").append(FrameServer.json(ladImya()))
            .append(",\"grom\":").append(okr(grom)).append(",\"uzor\":\"").append('A' + uzor).append('"')
            .append(",\"tsep\":").append(tsep)
        sb.append(",\"stroki\":[")
        for (i in 0 until STROK) {
            val s = stroki[i]
            if (i > 0) sb.append(',')
            sb.append("{\"zvuk\":").append(FrameServer.json(s.zvuk)).append(",\"grom\":").append(okr(s.grom))
                .append(",\"pan\":").append(okr(s.pan)).append(",\"vykl\":").append(s.vykl).append('}')
        }
        sb.append("],\"uzory\":{")
        for (u in 0 until UZOROV) {
            if (u > 0) sb.append(',')
            sb.append('"').append('A' + u).append("\":{\"stupen\":").append(uzory[u].stupen)
                .append(",\"akkord\":\"").append(rimskaya(uzory[u].stupen)).append("\",\"kletki\":[")
            for (r in 0 until STROK) {
                if (r > 0) sb.append(',')
                sb.append('"')
                for (s in 0 until SHAGOV) sb.append(when (kletka(u, r, s)) { 1 -> 'x'; 2 -> 'X'; else -> '.' })
                sb.append('"')
            }
            sb.append("]}")
        }
        sb.append('}')
        if (presety.isNotEmpty()) {
            sb.append(",\"presety\":[")
            presety.forEachIndexed { i, p ->
                if (i > 0) sb.append(',')
                sb.append("{\"id\":").append(FrameServer.json(p.id)).append(",\"imya\":").append(FrameServer.json(p.imya))
                    .append(",\"vid\":\"").append(p.vid).append("\",\"klass\":\"").append(p.klass).append("\",\"rev\":").append(okr(p.revSend))
                    .append(",\"p\":{")
                p.p.entries.forEachIndexed { j, (k, v) -> if (j > 0) sb.append(','); sb.append(FrameServer.json(k)).append(':').append(okr(v)) }
                sb.append("}}")
            }
            sb.append(']')
        }
        sb.append('}')
        return sb.toString()
    }

    /**
     * Взять из JSON всё, что в нём есть (чего нет — как было). Неверное — мимо, с причиной в ответе.
     * Ответ — список замечаний (пусто — всё принято).
     */
    fun izJson(t: String): List<String> {
        val z = ArrayList<String>()
        val o = Json.obekt(t) ?: return listOf("не JSON-объект")
        o.int("bpm")?.let { if (it in BPM_MIN..BPM_MAKS) bpm = it else z += "bpm $it — вне $BPM_MIN…$BPM_MAKS" }
        o.int("sving")?.let { sving = it.coerceIn(50, 75) }
        o.str("tonika")?.let { n -> tonikaIz(n)?.let { tonika = it } ?: run { z += "тоника «$n» — не знаю" } }
        o.str("lad")?.let { if (it in LADY) lad = it else z += "лад «$it» — есть: ${LADY.keys.joinToString()}" }
        o.num("grom")?.let { grom = it.toFloat().coerceIn(0f, 1f) }
        o.str("uzor")?.let { uzorIz(it)?.let { u -> uzor = u } }
        o.bool("tsep")?.let { tsep = it }
        @Suppress("UNCHECKED_CAST")
        (o["presety"] as? List<Any?>)?.let { sp ->
            val novye = ArrayList<Preset>()
            for (x in sp) {
                val m = x as? Map<String, Any?> ?: continue
                val id = m.str("id") ?: continue
                if (!id.startsWith("moy:")) { z += "свой пресет — id с «moy:» ($id)"; continue }
                val klass = m.str("klass") ?: "sint"
                if (klass != "sint" && klass != "baraban") { z += "класс «$klass» — есть sint, baraban"; continue }
                val p = HashMap<String, Float>()
                m.obj("p")?.forEach { (k, v) -> (v as? Number)?.let { p[k] = it.toFloat() } }
                novye += Preset(id, m.str("imya") ?: id.removePrefix("moy:"), m.str("vid") ?: "perk", klass, p, (m.num("rev") ?: 0.0).toFloat())
            }
            presety = novye.take(32)
        }
        @Suppress("UNCHECKED_CAST")
        (o["stroki"] as? List<Any?>)?.forEachIndexed { i, x ->
            if (i >= STROK) return@forEachIndexed
            val m = x as? Map<String, Any?> ?: return@forEachIndexed
            m.str("zvuk")?.let { stroki[i].zvuk = it }
            m.num("grom")?.let { stroki[i].grom = it.toFloat().coerceIn(0f, 1f) }
            m.num("pan")?.let { stroki[i].pan = it.toFloat().coerceIn(-1f, 1f) }
            m.bool("vykl")?.let { stroki[i].vykl = it }
        }
        o.obj("uzory")?.forEach { (k, v) ->
            val u = uzorIz(k) ?: run { z += "узор «$k» — есть A–D"; return@forEach }
            @Suppress("UNCHECKED_CAST")
            val m = v as? Map<String, Any?> ?: return@forEach
            m.int("stupen")?.let { uzory[u].stupen = it.coerceIn(1, 7) }
            @Suppress("UNCHECKED_CAST")
            (m["kletki"] as? List<Any?>)?.forEachIndexed { r, s ->
                if (r >= STROK || s !is String) return@forEachIndexed
                for (i in 0 until SHAGOV) postavit(u, r, i, when (s.getOrNull(i)) { 'x' -> 1; 'X' -> 2; else -> 0 })
            }
        }
        return z
    }

    companion object {
        const val STROK = 8
        const val SHAGOV = 16
        const val UZOROV = 4
        const val BPM_MIN = 60
        const val BPM_MAKS = 200
        val STUPENI_UMOLCH = intArrayOf(1, 6, 4, 5)
        /** Громкость строк по умолчанию: бочка, малый, хэт, откр. хэт, хлопок, перкуссия, бас, аккорд. */
        val GROM_UMOLCH = floatArrayOf(0.9f, 0.8f, 0.6f, 0.55f, 0.7f, 0.7f, 0.75f, 0.85f)
        val LADY = linkedMapOf(
            "minor" to intArrayOf(0, 2, 3, 5, 7, 8, 10), "major" to intArrayOf(0, 2, 4, 5, 7, 9, 11),
            "dorian" to intArrayOf(0, 2, 3, 5, 7, 9, 10), "mixolydian" to intArrayOf(0, 2, 4, 5, 7, 9, 10),
            "harm" to intArrayOf(0, 2, 3, 5, 7, 8, 11), "phrygian" to intArrayOf(0, 1, 3, 5, 7, 8, 10))
        val LADY_RU = mapOf("minor" to "минор", "major" to "мажор", "dorian" to "дорийский", "mixolydian" to "миксолидийский",
            "harm" to "гарм. минор", "phrygian" to "фригийский")
        val TONIKI = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val TONIKI_RU = listOf("до", "до♯", "ре", "ми♭", "ми", "фа", "фа♯", "соль", "ля♭", "ля", "си♭", "си")
        private val RIM = listOf("I", "II", "III", "IV", "V", "VI", "VII")
        /** «ЛАД» на экране — по кругу. */
        val LAD_KRUG = listOf(9 to "minor", 4 to "minor", 2 to "minor", 0 to "minor", 0 to "major", 7 to "major", 5 to "major", 2 to "dorian")

        fun tonikaIz(n: String): Int? {
            val t = n.trim()
            TONIKI.indexOfFirst { it.equals(t, true) }.takeIf { it >= 0 }?.let { return it }
            TONIKI_RU.indexOfFirst { it.equals(t, true) }.takeIf { it >= 0 }?.let { return it }
            val bemol = mapOf("DB" to 1, "EB" to 3, "GB" to 6, "AB" to 8, "BB" to 10)
            return bemol[t.uppercase(Locale.ROOT)]
        }

        fun uzorIz(k: String): Int? = k.trim().uppercase(Locale.ROOT).singleOrNull()?.let { it - 'A' }?.takeIf { it in 0 until UZOROV }

        private fun okr(v: Float) = String.format(Locale.ROOT, "%.2f", v)
    }
}
