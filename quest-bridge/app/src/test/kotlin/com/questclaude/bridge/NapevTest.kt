package com.questclaude.bridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * 2.8.35 «НАПЕВ»: такт отсчёта (4 щелчка, первый — сильный) в темпе открытого трека, запись ровно N тактов с микрофона,
 * музыка тише на время записи и обратно, тело — s16le 16 кГц в /api/p/ID/napet с выбором (что, чем, куда), итог и «ещё раз»
 * (убрать прошлый дубль). Время — поддельное, шлем — простой сокет (в Android-тестах нет HttpServer).
 */
class NapevTest {
    private var srv: ServerSocket? = null
    private val zaprosy = CopyOnWriteArrayList<Pair<String, Int>>()

    @After fun stop() { srv?.close() }

    private fun shlem(otvet: (String) -> String): String {
        val s = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1")); srv = s
        thread(isDaemon = true) {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: Exception) { break }
                c.use {
                    val inp = c.getInputStream()
                    val zag = StringBuilder()
                    while (!zag.endsWith("\r\n\r\n")) { val b = inp.read(); if (b < 0) break; zag.append(b.toChar()) }
                    val n = Regex("(?i)content-length: (\\d+)").find(zag)?.groupValues?.get(1)?.toInt() ?: 0
                    var prochitano = 0; val buf = ByteArray(8192)
                    while (prochitano < n) { val k = inp.read(buf, 0, minOf(buf.size, n - prochitano)); if (k < 0) break; prochitano += k }
                    val put = zag.lineSequence().first().split(' ')[1]
                    zaprosy += put to prochitano
                    val b = otvet(put).toByteArray(Charsets.UTF_8)
                    c.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                }
            }
        }
        return "http://127.0.0.1:${s.localPort}/"
    }

    @Test fun otschetZapisOtpravka() {
        val adres = shlem { put ->
            when {
                put.startsWith("/api/tekushchij") -> "{\"id\": \"Ночной-тест\", \"imya\": \"Ночной тест\", \"bpm\": 120.0, \"gol\": 9.5}"
                put.contains("/napet_otmena") -> "{\"ok\": true, \"versiya\": 9}"
                put.contains("/napet?") -> "{\"ok\": true, \"tekst\": \"Мелодия → 8 нот, «Cello», такты 3–4, A minor\", \"klipy\": [\"k7\", \"k8\"], \"proekt\": \"Ночной-тест\"}"
                else -> "{}"
            }
        }
        var t = 0L
        val tiki = mutableListOf<Pair<Long, Boolean>>(); val tishe = mutableListOf<Boolean>()
        lateinit var n: Napev
        n = Napev(adres, tik = { tiki += t to it }, tishe = { tishe += it }, chasy = { t },
            spat = { ms -> if (n.sost == Napev.Sost.ZAPIS) { val k = (ms * 16).toInt(); n.tap(ShortArray(k) { 1000 }, k) }; t += ms })
        n.rezhim = 0; n.instr = 43; n.taktov = 2; n.naGolovku = true
        n.prohod()
        assertEquals(n.tekst, Napev.Sost.ITOG, n.sost)
        assertEquals(listOf(true, false, false, false), tiki.map { it.second })                       // такт отсчёта, первый — сильный
        assertEquals(listOf(400L, 900L, 1400L, 1900L), tiki.map { it.first })                          // 120 BPM — доля 500 мс
        assertEquals(listOf(true, false), tishe)
        val z = zaprosy.first { it.first.contains("/napet?") }
        assertTrue(z.first, z.first.contains("rezhim=melodiya") && z.first.contains("instr=gm:43") && z.first.contains("na=golovka") && z.first.contains("taktov=2"))
        assertTrue(z.first.contains("/api/p/%D0%9D%D0%BE%D1%87%D0%BD%D0%BE%D0%B9-%D1%82%D0%B5%D1%81%D1%82/napet"))
        assertEquals(2 * 4 * 500 * 16 * 2, z.second)                                                  // ровно 2 такта, 16 кГц, 16 бит
        assertEquals("Мелодия → 8 нот, «Cello», такты 3–4, A minor", n.tekst)
        assertEquals(listOf("k7", "k8"), n.poslKlipy)
        // «ещё раз»: убрать прошлый дубль и писать заново
        assertTrue(n.eshcheRaz())
        val konec = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < konec && zaprosy.count { it.first.contains("/napet?") } < 2) Thread.sleep(20)
        assertTrue(zaprosy.any { it.first.contains("/napet_otmena") })
        assertEquals(2, zaprosy.count { it.first.contains("/napet?") })
    }

    @Test fun tishinaIShlemMolchit() {
        var t = 0L
        val n = Napev("http://127.0.0.1:1/", chasy = { t }, spat = { t += it })
        n.prohod()
        assertEquals(Napev.Sost.OSHIBKA, n.sost)
        assertTrue(n.tekst, n.tekst.contains("не отвечает"))
        val adres = shlem { "{\"id\": \"a\", \"imya\": \"a\", \"bpm\": 90}" }
        val m = Napev(adres, chasy = { t }, spat = { t += it })                                        // микрофон не дал ни звука
        m.prohod()
        assertEquals(Napev.Sost.OSHIBKA, m.sost)
        assertTrue(m.tekst, m.tekst.contains("Микрофон молчал"))
        assertFalse(zaprosy.any { it.first.contains("/napet?") })
    }

    @Test fun neDlinnee30Sekund() {
        var t = 0L
        val adres = shlem { put -> if (put.startsWith("/api/tekushchij")) "{\"id\": \"a\", \"bpm\": 40}" else "{\"ok\": true, \"tekst\": \"ok\", \"klipy\": []}" }
        lateinit var n: Napev
        n = Napev(adres, chasy = { t }, spat = { ms -> if (n.sost == Napev.Sost.ZAPIS) { val k = (ms * 16).toInt(); n.tap(ShortArray(k), k) }; t += ms })
        n.taktov = 8
        n.prohod()
        assertEquals(20, n.dolej)                                                                       // 40 BPM: 8 тактов = 48 с → 20 долей = 30 с
        assertEquals("ok", n.tekst)
    }

    @Test fun poleJson() {
        assertEquals("Ночной \"тест\"", Napev.pole("{\"imya\": \"Ночной \\\"тест\\\"\"}", "imya"))
        assertEquals("Ä", Napev.pole("{\"t\": \"\\u00c4\"}", "t"))
        assertEquals(128.5, Napev.chislo("{\"bpm\": 128.5}", "bpm")!!, 1e-9)
    }
}
