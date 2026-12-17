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
    /** 2.8.29 «АВТО НА ДЕКУ» (Fon берёт отсюда после загрузки и кладёт сюда при смене). */
    @Volatile var avtoNaDeku = false

    /** Окно пульта как закрыли: вкладка, щелчок, открытые шторки микшера дек (2.8.27). */
    class Okno(val stranica: String, val tik: Boolean, val shtorkaA: Boolean = false, val shtorkaB: Boolean = false, val para: Int = 0)

    fun json(m: FonMiks, okno: Okno): String {
        val d = m.deki
        fun deka(x: DekaZvuk) = "{\"id\":${x.id},\"trek\":${FrameServer.json(x.nazvanie)},\"vsego\":${x.vsego},\"poz\":${x.poz.toLong()}," +
            "\"cue\":${x.cue},\"temp\":${f(x.temp)},\"volna\":\"${volna(x.obzor)}\",\"bpm\":${f(x.bpm.toFloat())},\"dolya0\":${x.dolya0.toLong()}}"
        val k = Deki.KLYUCHI
        return "{\"dj\":${m.dj.json()},\"deki\":{" + (0 until Deki.N).joinToString(",") { i ->   // 2.8.29: четыре деки
            "\"${k[i]}\":${deka(d.deka(i))},\"kanal_${k[i]}\":${f(d.kanal[i])},\"uho_${k[i]}\":${d.uho[i]},\"storona_${k[i]}\":${d.storona[i]}" } +
            ",\"kross\":${f(d.kross)}}," +
            "\"igra\":{\"gromkost\":${f(IgraMiks.gromkost)},\"avto\":${IgraMiks.avto},\"glubina\":${f(IgraMiks.glubina)}}," +
            "\"avto_na_deku\":$avtoNaDeku,\"stik_naoborot\":${DjPult.STIK_NAOBOROT},\"stik_peremotka\":${f(DjPult.STIK_PEREMOTKA_S)},\"stik_sila\":${f(DjPult.STIK_SILA)},\"dop\":[${(0 until Deki.N).joinToString(",") { dop(m, it) }}]," +
            "\"okno\":{\"stranica\":${FrameServer.json(okno.stranica)}," +
            "\"tik\":${okno.tik},\"shtorka_a\":${okno.shtorkaA},\"shtorka_b\":${okno.shtorkaB},\"para\":${okno.para}}}"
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
            for ((i, k) in Deki.KLYUCHI.withIndex()) {
                val x = m.deki.deka(i)
                val s = dk.obj(k) ?: continue
                val id = s.num("id")?.toLong() ?: -1L
                if (id < 0 || x.igraet || x.est) continue
                x.vosstanovit(s.str("trek").orEmpty(), id, s.num("vsego")?.toLong() ?: 0L, s.num("poz")?.toLong() ?: 0L,
                    s.num("cue")?.toLong() ?: 0L, s.num("temp")?.toFloat() ?: 0f, s.str("volna")?.let { izVolny(it) },
                    s.num("bpm") ?: 0.0, s.num("dolya0") ?: 0.0)                 // 2.8.24: ритм — без пересчёта
            }
            dk.num("kross")?.let { m.deki.kross = it.toFloat().coerceIn(-1f, 1f) }
            for ((i, k) in Deki.KLYUCHI.withIndex()) {
                dk.num("kanal_$k")?.let { m.deki.kanal[i] = it.toFloat().coerceIn(0f, 1f) }
                dk.bool("uho_$k")?.let { m.deki.uho[i] = it }
                dk.num("storona_$k")?.let { m.deki.storona[i] = it.toInt().coerceIn(-1, 1) }
            }
        }
        o.obj("igra")?.let { g ->                                           // 2.8.24: сведение со звуком шлема
            g.num("gromkost")?.let { IgraMiks.gromkost = it.toFloat().coerceIn(0f, 1.5f) }
            g.bool("avto")?.let { IgraMiks.avto = it }
            g.num("glubina")?.let { IgraMiks.glubina = it.toFloat().coerceIn(0f, 0.9f) }
        }
        DjPult.STIK_NAOBOROT = o.bool("stik_naoborot") ?: false
        DjPult.STIK_PEREMOTKA_S = o.num("stik_peremotka")?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(0.1f, 5f) ?: 0.5f   // 2.8.28
        DjPult.STIK_SILA = o.num("stik_sila")?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(0.2f, 5f) ?: 1f
        avtoNaDeku = o.bool("avto_na_deku") ?: false                        // 2.8.29
        (o["dop"] as? List<*>)?.forEachIndexed { i, x -> @Suppress("UNCHECKED_CAST") (x as? Map<String, Any?>)?.let { if (i < Deki.N) dopPrimenit(it, m, i) } }
        val ok = o.obj("okno")
        return Okno(ok?.str("stranica")?.takeIf { it in setOf(DjPult.MIKS, DjPult.DEKI, DjPult.FX, DjPult.STUDIYA) } ?: DjPult.MIKS, ok?.bool("tik") ?: true,
            ok?.bool("shtorka_a") ?: false, ok?.bool("shtorka_b") ?: false, (ok?.num("para") ?: 0.0).toInt().coerceIn(0, Deki.N / 2 - 1))
    }

    /** 2.8.26: своё деки — по кругу, метки, гейн, диапазон темпа, полосы, фильтр, эффект (без «вкл» — после перезапуска тихо). */
    private fun dop(m: FonMiks, n: Int): String {
        val d = m.deki.deka(n); val x = m.deki.fx[n]
        return "{\"povtor\":${d.povtor},\"klyuch\":${d.klyuch},\"metki\":[${d.metki.joinToString(",")}],\"gain\":${f(d.gainDb)},\"diapazon\":${f(d.diapazon)}," +
            "\"filtr\":${f(x.eq.filtr)},\"nizkie\":${f(x.eq.nizkie)},\"srednie\":${f(x.eq.srednie)},\"vysokie\":${f(x.eq.vysokie)}," +
            "\"kill\":[${x.eq.kill.joinToString(",")}],\"fx\":${x.tip},\"sila\":${f(x.sila)},\"dolya\":${x.dolya}}"
    }

    private fun dopPrimenit(o: Map<String, Any?>, m: FonMiks, n: Int) {
        val d = m.deki.deka(n); val x = m.deki.fx[n]
        o.bool("povtor")?.let { d.povtor = it }
        o.bool("klyuch")?.let { d.klyuch = it }
        (o["metki"] as? List<*>)?.forEachIndexed { i, v -> if (i < 4) d.metki[i] = (v as? Number)?.toLong() ?: -1L }
        o.num("gain")?.let { d.gainDb = it.toFloat().coerceIn(-24f, 12f) }
        o.num("diapazon")?.let { d.diapazon = it.toFloat().coerceIn(0.08f, DekaZvuk.DIAP_MAX) }
        o.num("filtr")?.let { x.eq.filtr = it.toFloat() }; o.num("nizkie")?.let { x.eq.nizkie = it.toFloat() }
        o.num("srednie")?.let { x.eq.srednie = it.toFloat() }; o.num("vysokie")?.let { x.eq.vysokie = it.toFloat() }
        (o["kill"] as? List<*>)?.forEachIndexed { i, v -> if (i < 3) x.eq.kill[i] = v == true }
        o.num("fx")?.let { x.tip = it.toInt().coerceIn(0, DekaFx.IMENA.size - 1) }
        o.num("sila")?.let { x.sila = it.toFloat().coerceIn(0f, 1f) }
        o.num("dolya")?.let { x.dolya = it.coerceIn(1.0 / 16, 8.0) }
    }

    /** Волна 0…1 → строка цифр 0–9 (400 знаков). */
    fun volna(v: FloatArray): String = buildString(v.size) { for (x in v) append('0' + (x.coerceIn(0f, 1f) * 9f + 0.5f).toInt()) }

    fun izVolny(s: String): FloatArray = FloatArray(minOf(s.length, DekaZvuk.OBZOR)) { ((s[it] - '0').coerceIn(0, 9)) / 9f }

    private fun f(v: Float) = String.format(Locale.ROOT, "%.3f", v)
}
