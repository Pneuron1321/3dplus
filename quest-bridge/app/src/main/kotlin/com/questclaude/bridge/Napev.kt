package com.questclaude.bridge

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * «🎤 НАПЕВ» (2.8.35, Александр 16.12: «записать в DJ-пульте свой голос — намычать, настучать, наговорить — Плюс разберёт
 * мелодию и ритм, сыграет такими-то инструментами и добавит на панель трека»). Вкладка пульта: что (МЕЛОДИЯ, РИТМ, ИДЕЯ),
 * чем играть (инструменты палитры), сколько тактов, куда (головка панели или конец трека), музыку на время записи — тише.
 * Запись: один такт отсчёта щелчками в темпе открытого трека → N тактов с микрофона ушей (16 кГц) → `trek` в шлеме
 * (127.0.0.1:8774/api/p/ID/napet) разбирает и кладёт клипы; ответ — строкой на вкладке. Щелчков во время записи нет:
 * микрофон взял бы их за удары. Обычная JVM — проверяется на столе (NapevTest).
 */
class Napev(
    private val adres: String = TrekDver.ADRES,
    /** Щелчок отсчёта в ухо (true — первая доля). */
    private val tik: (Boolean) -> Unit = {},
    /** Музыку тише на время записи (true) и обратно (false). */
    private val tishe: (Boolean) -> Unit = {},
    private val chasy: () -> Long = System::currentTimeMillis,
    private val spat: (Long) -> Unit = { if (it > 0) Thread.sleep(it) },
) {
    enum class Sost { GOTOV, OTSCHET, ZAPIS, RAZBOR, ITOG, OSHIBKA }

    @Volatile var sost = Sost.GOTOV
    @Volatile var tekst = ""
    /** 0 — мелодия, 1 — ритм, 2 — идея. */
    @Volatile var rezhim = 0
    /** Инструмент General MIDI 1–128. */
    @Volatile var instr = 43
    @Volatile var taktov = 4
    @Volatile var naGolovku = true
    @Volatile var muzykaTishe = true
    /** Счёт на экране: отсчёт 4…1, потом доля записи с 1. */
    @Volatile var schet = 0
    @Volatile var dolej = 0
    @Volatile var proekt = ""
    @Volatile var imya = ""
    @Volatile var bpm = 120.0
    @Volatile var poslKlipy: List<String> = emptyList()
    @Volatile private var hvatit = false
    @Volatile private var pishu = false
    private val bufer = ByteArrayOutputStream()

    /** Сюда — звук микрофона ушей (Hub.micTapy): пишется только во время записи. */
    val tap: (ShortArray, Int) -> Unit = { c, n ->
        if (pishu) synchronized(bufer) { for (i in 0 until n) { val v = c[i].toInt(); bufer.write(v and 0xff); bufer.write((v shr 8) and 0xff) } }
    }

    val zanyat: Boolean get() = sost == Sost.OTSCHET || sost == Sost.ZAPIS || sost == Sost.RAZBOR

    /** «● ЗАПИСЬ»: занят — false. */
    fun start(): Boolean {
        if (zanyat) return false
        hvatit = false
        sost = Sost.OTSCHET; tekst = "Узнаю, какой трек открыт…"; schet = 0
        thread(name = "napev", isDaemon = true) { prohod() }
        return true
    }

    /** «■» во время записи — хватит (что напето — разберём). */
    fun hvatit() { if (sost == Sost.ZAPIS || sost == Sost.OTSCHET) hvatit = true }

    /** «↺ ЕЩЁ РАЗ»: убрать прошлый дубль из трека и писать заново. */
    fun eshcheRaz(): Boolean {
        if (zanyat) return false
        val k = poslKlipy
        if (k.isNotEmpty() && proekt.isNotEmpty()) {
            thread(name = "napev-otmena", isDaemon = true) {
                zapros("POST", "api/p/${enc(proekt)}/napet_otmena", "{\"klipy\":[${k.joinToString(",") { FrameServer.json(it) }}]}".toByteArray(), 15_000)
                poslKlipy = emptyList()
                start()
            }
            return true
        }
        return start()
    }

    /** «✓ ОСТАВИТЬ». */
    fun ostavit() { if (!zanyat) { sost = Sost.GOTOV; tekst = ""; poslKlipy = emptyList() } }

    internal fun prohod() {
        try {
            val t = zapros("GET", "api/tekushchij", null, 5000)
            val id = pole(t, "id")
            if (t == null || id.isNullOrEmpty()) { oshibka("Панель трека в шлеме не отвечает — Плюс не запущен?"); return }
            proekt = id; imya = pole(t, "imya") ?: id
            bpm = (chislo(t, "bpm") ?: 120.0).coerceIn(40.0, 240.0)
            val dolyaMs = 60_000.0 / bpm
            dolej = min(taktov * 4, max(1, floor(MAKS_MS / dolyaMs).toInt()))
            if (muzykaTishe) tishe(true)
            try {
                tekst = "Отсчёт: такт щелчками — потом пой (${dolej / 4} т.)"
                val t0 = chasy() + 400
                for (i in 0 until 4) {
                    zhdatDo(t0 + (i * dolyaMs).toLong()); if (hvatit) { sost = Sost.GOTOV; tekst = "Отменил"; return }
                    schet = 4 - i; tik(i == 0)
                }
                zhdatDo(t0 + (4 * dolyaMs).toLong())
                synchronized(bufer) { bufer.reset() }
                pishu = true; sost = Sost.ZAPIS; tekst = "Пиши! ${dolej / 4} т."
                for (b in 0 until dolej) {
                    schet = b + 1
                    zhdatDo(t0 + ((4 + b + 1) * dolyaMs).toLong())
                    if (hvatit) break
                }
                pishu = false
            } finally { pishu = false; if (muzykaTishe) tishe(false) }
            val pcm = synchronized(bufer) { bufer.toByteArray() }
            if (pcm.size < 16_000 * 2 * 3 / 10) { oshibka("Микрофон молчал — включи уши («Начать захват» или «ВСЁ СРАЗУ»)."); return }
            sost = Sost.RAZBOR; tekst = when (rezhim) { 1 -> "Слушаю ритм…"; 2 -> "Отдаю идею Плюсу…"; else -> "Разбираю мелодию…" }
            val q = "rezhim=${REZHIMY[rezhim]}&instr=gm:$instr&na=${if (naGolovku) "golovka" else "konec"}&taktov=${dolej / 4}"
            val o = zapros("POST", "api/p/${enc(proekt)}/napet?$q", pcm, 240_000)
            if (o == null) { oshibka("Шлем не ответил на запись."); return }
            poslKlipy = Regex("\"klipy\"\\s*:\\s*\\[([^\\]]*)]").find(o)?.groupValues?.get(1)
                ?.split(',')?.map { it.trim().trim('"') }?.filter { it.isNotEmpty() } ?: emptyList()
            if (o.contains("\"ok\": true") || o.contains("\"ok\":true")) { sost = Sost.ITOG; tekst = pole(o, "tekst") ?: "Готово" }
            else oshibka(pole(o, "oshibka") ?: "не вышло")
        } catch (e: Exception) {
            oshibka("Напев: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun oshibka(t: String) { sost = Sost.OSHIBKA; tekst = t }

    private fun zhdatDo(t: Long) { val d = t - chasy(); if (d > 0) spat(d) }

    internal fun zapros(metod: String, put: String, telo: ByteArray?, tajmaut: Int): String? = try {
        val c = URL(adres + put).openConnection() as HttpURLConnection
        c.connectTimeout = 2000; c.readTimeout = tajmaut; c.requestMethod = metod
        if (telo != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/octet-stream"); c.outputStream.use { it.write(telo) } }
        try { (if (c.responseCode < 400) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.readText() } finally { c.disconnect() }
    } catch (e: Exception) { null }

    companion object {
        val REZHIMY = listOf("melodiya", "ritm", "ideya")
        /** Не длиннее 30 с (и не больше 8 тактов). */
        const val MAKS_MS = 30_000.0
        /** Инструменты на кнопках (GM 1–128): две страницы по шесть. */
        val INSTR = listOf(1 to "РОЯЛЬ", 43 to "ВИОЛОНЧЕЛЬ", 41 to "СКРИПКА", 74 to "ФЛЕЙТА", 81 to "СИНТ-ЛИД", 34 to "БАС",
            49 to "СТРУННЫЕ", 57 to "ТРУБА", 26 to "ГИТАРА", 17 to "ОРГАН", 53 to "ХОР", 13 to "МАРИМБА")

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** Строковое поле JSON (без org.json — тот на столе заглушка). */
        fun pole(json: String?, k: String): String? {
            val m = Regex("\"$k\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(json ?: return null) ?: return null
            return m.groupValues[1].replace("\\\"", "\"").replace("\\n", " ").replace(Regex("\\\\u([0-9a-fA-F]{4})")) {
                it.groupValues[1].toInt(16).toChar().toString() }.replace("\\\\", "\\")
        }

        fun chislo(json: String?, k: String): Double? {
            if (json == null) return null
            return Regex("\"$k\"\\s*:\\s*(-?[0-9.]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull()
        }
    }
}
