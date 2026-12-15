package com.questclaude.bridge

import com.questclaude.bridge.Json.bool
import com.questclaude.bridge.Json.int
import com.questclaude.bridge.Json.str
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Звуки студии (2.8.22): встроенный «Синтез Плюса» (Presety) + звукопаки. Новые ЗВУКИ — без сборки: пак присылает шлем
 * (`zvukoteka`) прямо мосту — POST /studiya/pak (pack.json) и /studiya/pak/fayl (WAV) — мост хранит у себя
 * (files/studiya/paki/ПАК/). Страж лицензий — здесь последний: CC0, CC BY, CC BY-SA, MIT и «своё» — да; NC, ND,
 * Sampling+ и неизвестное — нет (docs/STUDIYA.md «Страж лицензий»). У каждого звука — паспорт (автор, лицензия,
 * ссылка) → паспорт трека и титры собираются сами. Обычная JVM — StudiyaTest.
 */
class StudiyaZvuki(@Volatile var papka: File? = null) {

    /** Звук для списка и паспорта. */
    class Zvuk(val id: String, val imya: String, val vid: String, val pak: String, val avtor: String, val licenziya: String,
               val ssylka: String, val nota: Int = 60, val derzhat: Boolean = false, val teg: String = "")

    /** Что поставить в канал: инструмент, вид, нота удара, посыл в ревер, описание. */
    class Istochnik(val instr: Instrument, val vid: String, val nota: Int, val rev: Float, val zvuk: Zvuk)

    private val keshPcm = HashMap<String, FloatArray>()
    @Volatile private var keshPakov: List<Pair<String, List<Zvuk>>>? = null

    fun izPreseta(p: Preset, svoj: Boolean = false) = Zvuk(p.id, p.imya, p.vid, if (svoj) "Свой пресет" else SINTEZ, AVTOR_NASH, "своё", "")

    /** Паки на диске: (имя пака, звуки). */
    @Synchronized fun paki(): List<Pair<String, List<Zvuk>>> {
        keshPakov?.let { return it }
        val d = papka ?: return emptyList()
        val sp = (d.listFiles() ?: emptyArray()).filter { it.isDirectory }.sortedBy { it.name }.mapNotNull { p ->
            val m = try { File(p, "pack.json").readText() } catch (e: Exception) { return@mapNotNull null }
            val r = razobratManifest(p.name, m)
            p.name to r.first.filter { File(p, it.id.substringAfter('/')).isFile }
        }
        keshPakov = sp
        return sp
    }

    /** Все звуки: синтез, свои пресеты проекта, паки. */
    fun spisok(pr: StudiyaProekt? = null): List<Zvuk> =
        Presety.vse.map { izPreseta(it) } + (pr?.presety ?: emptyList()).map { izPreseta(it, true) } + paki().flatMap { it.second }

    fun opisanie(id: String, pr: StudiyaProekt? = null): Zvuk? {
        pr?.presety?.firstOrNull { it.id == id }?.let { return izPreseta(it, true) }
        Presety.najti(id)?.let { return izPreseta(it) }
        if (id.startsWith("pak:")) return paki().firstOrNull { it.first == id.removePrefix("pak:").substringBefore('/') }
            ?.second?.firstOrNull { it.id == id }
        return null
    }

    /** Инструмент для звука [id]; неизвестный — null. */
    fun sozdat(id: String, pr: StudiyaProekt? = null): Istochnik? {
        (pr?.presety?.firstOrNull { it.id == id } ?: Presety.najti(id))?.let { p ->
            return Istochnik(p.sozdat(), p.vid, 60, p.revSend, izPreseta(p, id.startsWith("moy:")))
        }
        val z = opisanie(id, pr) ?: return null
        val pcm = pcm(id) ?: return null
        val rev = when (z.vid) { "malyj", "hlopok" -> 0.12f; "akkord", "atmo", "golos" -> 0.2f; "bochka", "bas" -> 0f; else -> 0.06f }
        return Istochnik(Sempler(pcm, z.nota, z.derzhat), z.vid, z.nota, rev, z)
    }

    @Synchronized fun pcm(id: String): FloatArray? {
        keshPcm[id]?.let { return it }
        val d = papka ?: return null
        val f = File(File(d, id.removePrefix("pak:").substringBefore('/')), id.substringAfter('/'))
        val pcm = try { StudiyaWav.razobrat(f.readBytes()) } catch (e: Exception) { null } ?: return null
        if (keshPcm.size > 64) keshPcm.clear()
        keshPcm[id] = pcm
        return pcm
    }

    // ---- приём паков от шлема ----

    /** Принять pack.json пака [imya]: страж лицензий по каждому звуку. Ответ — JSON (принято, отказано с причиной). */
    @Synchronized fun prinyatManifest(imya: String, json: String): String {
        val im = chistoeImya(imya) ?: return "{\"ok\":false,\"oshibka\":\"имя пака: латиница, цифры, - _ (до 48)\"}"
        val d = papka ?: return "{\"ok\":false,\"oshibka\":\"мост не запущен\"}"
        val (zvuki, otkaz) = razobratManifest(im, json)
        if (zvuki.isEmpty()) return "{\"ok\":false,\"oshibka\":\"ни одного звука не принято\",\"otkaz\":${spisokJson(otkaz)}}"
        val p = File(d, im); p.mkdirs()
        File(p, "pack.json").writeText(json)
        sbrosKesha()
        return "{\"ok\":true,\"pak\":\"$im\",\"prinyato\":${zvuki.size},\"otkaz\":${spisokJson(otkaz)}}"
    }

    /** Принять WAV [fayl] пака [pak] (он должен быть в pack.json и пройти стража). */
    @Synchronized fun prinyatFayl(pak: String, fayl: String, bayty: ByteArray): String {
        val im = chistoeImya(pak) ?: return "{\"ok\":false,\"oshibka\":\"имя пака\"}"
        val f = chistoeImya(fayl, 80) ?: return "{\"ok\":false,\"oshibka\":\"имя файла: латиница, цифры, - _ .\"}"
        val d = papka ?: return "{\"ok\":false,\"oshibka\":\"мост не запущен\"}"
        val m = try { File(File(d, im), "pack.json").readText() } catch (e: Exception) { return "{\"ok\":false,\"oshibka\":\"сначала pack.json\"}" }
        if (razobratManifest(im, m).first.none { it.id == "pak:$im/$f" }) return "{\"ok\":false,\"oshibka\":\"$f нет в pack.json или не прошёл стража\"}"
        val pcm = try { StudiyaWav.razobrat(bayty) } catch (e: Exception) { null }
            ?: return "{\"ok\":false,\"oshibka\":\"не WAV (нужен PCM 16/24/32 бит или float, до ${StudiyaWav.MAKS_SEK} с)\"}"
        File(File(d, im), f).writeBytes(bayty)
        sbrosKesha()
        return "{\"ok\":true,\"fayl\":\"$f\",\"sek\":${String.format(Locale.ROOT, "%.2f", pcm.size / 2.0 / Dsp.RATE)}}"
    }

    @Synchronized fun udalitPak(pak: String): Boolean {
        val im = chistoeImya(pak) ?: return false
        val d = papka ?: return false
        val ok = File(d, im).deleteRecursively()
        sbrosKesha()
        return ok
    }

    @Synchronized fun sbrosKesha() { keshPakov = null; keshPcm.clear() }

    fun pakiJson(): String = paki().joinToString(",", "[", "]") { (im, z) ->
        "{\"imya\":${FrameServer.json(im)},\"zvukov\":${z.size},\"vidy\":${spisokJson(z.map { it.vid }.distinct())}}"
    }

    companion object {
        const val SINTEZ = "Синтез Плюса"
        const val AVTOR_NASH = "3xsks_fu_gun · Плюс"
        val VIDY_PAKA = setOf("bochka", "malyj", "het", "otkr", "hlopok", "perk", "bas", "akkord", "fx", "golos", "atmo", "petlya")

        fun chistoeImya(s: String, maks: Int = 48): String? = s.trim().takeIf { it.isNotEmpty() && it.length <= maks && it.all { c ->
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' } && !it.startsWith(".") }

        /**
         * Страж лицензий: «CC0», «CC-BY», «CC-BY-SA», «MIT», «своё» — или null (нельзя). Понимает названия и ссылки
         * Creative Commons («http://creativecommons.org/publicdomain/zero/1.0/», «Attribution NonCommercial»…).
         */
        fun licenziya(s: String?): String? {
            val t = (s ?: return null).trim().lowercase(Locale.ROOT)
            if (t.isEmpty()) return null
            if (Regex("(^|[^a-z])(nc|nd)([^a-z]|$)").containsMatchIn(t.replace("-", " ").replace("/", " ")) ||
                "noncommercial" in t || "non-commercial" in t || "non commercial" in t || "noderiv" in t || "no deriv" in t ||
                "sampling" in t) return null
            return when {
                "publicdomain/zero" in t || t == "cc0" || "cc0" in t || "creative commons 0" in t || t == "public domain" -> "CC0"
                "by-sa" in t || "sharealike" in t || "share alike" in t || "share-alike" in t -> "CC-BY-SA"
                "/by/" in t || t == "cc-by" || t == "cc by" || t.startsWith("cc-by ") || t.startsWith("cc by ") || t.startsWith("attribution") ||
                    t == "by" || t.startsWith("cc-by-4") || t.startsWith("cc-by-3") -> "CC-BY"
                t == "mit" -> "MIT"
                t == "своё" || t == "свое" || t == "svoe" || t == "own" -> "своё"
                // 2.8.32 (Александр 15.12): «кирпичик» — один удар или нота ≤ 2 с, вынутые разбором из трека (не фраза, не петля);
                // произведение — трек, а не его звук-удар. Паспорт хранит, из какого трека
                t == "кирпичик" || t == "kirpich" -> "кирпичик"
                // 15.12: склад Sonniss GDC — коммерция без автора, сами файлы не выкладываем (звучат в треке и эфире — можно)
                t == "роялти-фри" || t == "royalty-free" || t == "royalty free" -> "роялти-фри"
                else -> null
            }
        }

        /** pack.json → (принятые звуки, отказы с причиной). */
        fun razobratManifest(pak: String, json: String): Pair<List<Zvuk>, List<String>> {
            val o = Json.obekt(json) ?: return emptyList<Zvuk>() to listOf("pack.json — не JSON-объект")
            val licPaka = o.str("licenziya")
            val avtorPaka = o.str("avtor").orEmpty()
            val ist = o.str("istochnik").orEmpty()
            val ok = ArrayList<Zvuk>(); val net = ArrayList<String>()
            @Suppress("UNCHECKED_CAST")
            val sp = o["zvuki"] as? List<Any?> ?: return emptyList<Zvuk>() to listOf("нет «zvuki»")
            for (x in sp.take(500)) {
                @Suppress("UNCHECKED_CAST")
                val m = x as? Map<String, Any?> ?: continue
                val f = m.str("fayl")?.let { chistoeImya(it, 80) }
                if (f == null || !f.lowercase(Locale.ROOT).endsWith(".wav")) { net += "${m.str("fayl")}: имя файла (латиница, .wav)"; continue }
                val lic = licenziya(m.str("licenziya") ?: licPaka)
                if (lic == null) { net += "$f: лицензия «${m.str("licenziya") ?: licPaka}» — нельзя (берём CC0, CC BY, CC BY-SA, MIT, своё)"; continue }
                val avtor = m.str("avtor") ?: avtorPaka
                if (lic != "CC0" && lic != "своё" && avtor.isBlank()) { net += "$f: $lic без автора — некого указать в титрах"; continue }
                val vid = m.str("vid")?.takeIf { it in VIDY_PAKA } ?: "fx"
                ok += Zvuk("pak:$pak/$f", m.str("imya") ?: f.removeSuffix(".wav"), vid, pak, avtor, lic,
                    m.str("ssylka").orEmpty().ifEmpty { ist }, (m.int("nota") ?: 60).coerceIn(0, 127), m.bool("derzhat") ?: false,
                    ((m["teg"] as? List<*>)?.joinToString(" ") ?: m.str("teg").orEmpty()).take(80))
            }
            return ok to net
        }

        fun spisokJson(l: List<String>) = l.joinToString(",", "[", "]") { FrameServer.json(it) }
    }
}

/**
 * WAV студии: чтение в 48 кГц стерео float (L R L R…) — PCM 8/16/24/32 бит и float 32, моно/стерео (больше каналов —
 * первые два), любая частота 8–192 кГц (пересчёт по прямой); и запись 16-бит (демо, стенд). Обычная JVM — StudiyaTest.
 */
object StudiyaWav {
    const val MAKS_SEK = 30

    fun razobrat(b: ByteArray): FloatArray? {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (b.size < 44 || String(b, 0, 4, Charsets.US_ASCII) != "RIFF" || String(b, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var i = 12
        var fmt = -1; var kan = 0; var rate = 0; var bit = 0
        var dannye = -1; var dlina = 0
        while (i + 8 <= b.size) {
            val id = String(b, i, 4, Charsets.US_ASCII)
            val sz = bb.getInt(i + 4)
            if (sz < 0) return null
            if (id == "fmt " && i + 24 <= b.size) {
                fmt = bb.getShort(i + 8).toInt() and 0xFFFF; kan = bb.getShort(i + 10).toInt(); rate = bb.getInt(i + 12)
                bit = bb.getShort(i + 22).toInt()
                if (fmt == 0xFFFE && sz >= 40 && i + 8 + 26 <= b.size) fmt = bb.getShort(i + 8 + 24).toInt() and 0xFFFF
            } else if (id == "data") { dannye = i + 8; dlina = minOf(sz, b.size - dannye); break }
            i += 8 + sz + (sz and 1)
        }
        if (dannye < 0 || kan !in 1..8 || rate !in 8000..192000) return null
        val bayt = bit / 8
        if (!((fmt == 1 && bit in intArrayOf(8, 16, 24, 32)) || (fmt == 3 && bit == 32))) return null
        val kadrov = dlina / (bayt * kan)
        if (kadrov < 1 || kadrov.toLong() * 48000 / rate > MAKS_SEK * 48000L) return null
        fun otschet(k: Int, c: Int): Float {
            val p = dannye + (k * kan + c) * bayt
            return when {
                fmt == 3 -> bb.getFloat(p)
                bit == 8 -> ((b[p].toInt() and 0xFF) - 128) / 128f
                bit == 16 -> bb.getShort(p) / 32768f
                bit == 24 -> ((b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p + 2].toInt() shl 16)) / 8388608f
                else -> bb.getInt(p) / 2147483648f
            }
        }
        val vyh = (kadrov.toLong() * 48000 / rate).toInt().coerceAtLeast(1)
        val out = FloatArray(vyh * 2)
        val shag = rate / 48000.0
        for (j in 0 until vyh) {
            val t = j * shag
            val k = t.toInt().coerceAtMost(kadrov - 1)
            val k2 = (k + 1).coerceAtMost(kadrov - 1)
            val f = (t - k).toFloat()
            for (c in 0..1) {
                val cc = if (kan == 1) 0 else c
                val a = otschet(k, cc); val bv = otschet(k2, cc)
                out[2 * j + c] = (a + (bv - a) * f).let { if (it.isNaN()) 0f else it.coerceIn(-1f, 1f) }
            }
        }
        return out
    }

    /** Стерео float (L R…) → WAV 16 бит 48 кГц. */
    fun zapisat(st: FloatArray): ByteArray {
        val kadrov = st.size / 2
        val bb = ByteBuffer.allocate(44 + kadrov * 4).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + kadrov * 4); bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1); bb.putShort(2); bb.putInt(48000); bb.putInt(48000 * 4)
        bb.putShort(4); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(kadrov * 4)
        for (x in st) bb.putShort((x.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        return bb.array()
    }
}
