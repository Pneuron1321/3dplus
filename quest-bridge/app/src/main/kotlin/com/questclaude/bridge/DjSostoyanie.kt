package com.questclaude.bridge

import com.questclaude.bridge.Json.bool
import com.questclaude.bridge.Json.num
import com.questclaude.bridge.Json.obj
import com.questclaude.bridge.Json.str
import java.util.Locale

/**
 * Состояние DJ-пульта между закрытиями окна и перезапусками моста (2.8.23, Александр 02.12: «если я выключаю пульт —
 * всё сохранялось, настройки и всё остальное текущего состояния»): ручки звука (фильтр, полосы, «убрать», эхо), деки
 * (трек, место, CUE, темп, волна, каналы, кроссфейдер, «в ухо») и окно (вкладка, щелчок). Звук дек в файл не идёт —
 * только где он: «▶» загрузит трек снова и продолжит с того же места. Удерживаемое («ТИШЕ», «ЭХО-УДАР») не сохраняется —
 * после перезапуска не держит никто. Студия хранит себя сама (files/studiya/proekt.json). Обычная JVM — DjSostoyanieTest.
 */
object DjSostoyanie {
    class Okno(val stranica: String, val tik: Boolean)

    fun json(m: FonMiks, okno: Okno): String {
        val d = m.deki
        fun deka(x: DekaZvuk) = "{\"id\":${x.id},\"trek\":${FrameServer.json(x.nazvanie)},\"vsego\":${x.vsego},\"poz\":${x.poz.toLong()}," +
            "\"cue\":${x.cue},\"temp\":${f(x.temp)},\"volna\":\"${volna(x.obzor)}\",\"bpm\":${f(x.bpm.toFloat())},\"dolya0\":${x.dolya0.toLong()}}"
        return "{\"dj\":${m.dj.json()},\"deki\":{\"a\":${deka(d.a)},\"b\":${deka(d.b)},\"kross\":${f(d.kross)},\"kanal_a\":${f(d.kanalA)}," +
            "\"kanal_b\":${f(d.kanalB)},\"uho_a\":${d.uhoA},\"uho_b\":${d.uhoB}}," +
            "\"igra\":{\"gromkost\":${f(IgraMiks.gromkost)},\"avto\":${IgraMiks.avto},\"glubina\":${f(IgraMiks.glubina)}}," +
            "\"okno\":{\"stranica\":${FrameServer.json(okno.stranica)}," +
            "\"tik\":${okno.tik}}}"
    }

    /** Применить сохранённое к миксеру (ручки, деки без звука); ответ — окно (или null, если файла нет/битый). */
    fun primenit(t: String, m: FonMiks): Okno? {
        val o = Json.obekt(t) ?: return null
        o.obj("dj")?.let { dj ->
            val q = HashMap<String, String>()
            for (k in listOf("filtr", "nizkie", "srednie", "vysokie", "eho")) dj.num(k)?.let { q[k] = it.toString() }
            dj.num("eho_ms")?.let { q["eho_ms"] = it.toInt().toString() }
            (dj["kill"] as? List<*>)?.forEachIndexed { i, v -> if (i < 3) q[listOf("kill_n", "kill_s", "kill_v")[i]] = if (v == true) "1" else "0" }
            q["tishe"] = "0"
            m.dj.upr(q)
        }
        o.obj("deki")?.let { dk ->
            for ((k, x) in listOf("a" to m.deki.a, "b" to m.deki.b)) {
                val s = dk.obj(k) ?: continue
                val id = s.num("id")?.toLong() ?: -1L
                if (id < 0 || x.igraet || x.est) continue
                x.vosstanovit(s.str("trek").orEmpty(), id, s.num("vsego")?.toLong() ?: 0L, s.num("poz")?.toLong() ?: 0L,
                    s.num("cue")?.toLong() ?: 0L, s.num("temp")?.toFloat() ?: 0f, s.str("volna")?.let { izVolny(it) },
                    s.num("bpm") ?: 0.0, s.num("dolya0") ?: 0.0)                 // 2.8.24: ритм — без пересчёта
            }
            dk.num("kross")?.let { m.deki.kross = it.toFloat().coerceIn(-1f, 1f) }
            dk.num("kanal_a")?.let { m.deki.kanalA = it.toFloat().coerceIn(0f, 1f) }
            dk.num("kanal_b")?.let { m.deki.kanalB = it.toFloat().coerceIn(0f, 1f) }
            dk.bool("uho_a")?.let { m.deki.uhoA = it }
            dk.bool("uho_b")?.let { m.deki.uhoB = it }
        }
        o.obj("igra")?.let { g ->                                           // 2.8.24: сведение со звуком шлема
            g.num("gromkost")?.let { IgraMiks.gromkost = it.toFloat().coerceIn(0f, 1.5f) }
            g.bool("avto")?.let { IgraMiks.avto = it }
            g.num("glubina")?.let { IgraMiks.glubina = it.toFloat().coerceIn(0f, 0.9f) }
        }
        val ok = o.obj("okno")
        return Okno(ok?.str("stranica")?.takeIf { it in setOf(DjPult.MIKS, DjPult.DEKI, DjPult.STUDIYA) } ?: DjPult.MIKS, ok?.bool("tik") ?: true)
    }

    /** Волна 0…1 → строка цифр 0–9 (400 знаков). */
    fun volna(v: FloatArray): String = buildString(v.size) { for (x in v) append('0' + (x.coerceIn(0f, 1f) * 9f + 0.5f).toInt()) }

    fun izVolny(s: String): FloatArray = FloatArray(minOf(s.length, DekaZvuk.OBZOR)) { ((s[it] - '0').coerceIn(0, 9)) / 9f }

    private fun f(v: Float) = String.format(Locale.ROOT, "%.3f", v)
}
