package com.questclaude.bridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * 16.12 «Плюс · Трек»: дверь для айфона (plus.local:8770/trek) уводит на панель с ключом только пока открыта; ключ — из
 * `trek server` по 127.0.0.1; микрофон — только своей панели. Сама панель проверена в Chromium (shlem/proverka/trek_test.py
 * и стенд Playwright: компьютер и iPhone).
 */
class TrekOknoTest {
    private var srv: ServerSocket? = null

    @After fun stop() { srv?.close(); TrekDver.otkrytaDo = 0 }

    @Test fun kluchIzOtveta() {
        assertEquals("abcDEF0123456789_-xyzABCD", TrekDver.kluch("{\"kluch\": \"abcDEF0123456789_-xyzABCD\", \"port\": 8774}"))
        assertNull(TrekDver.kluch("{\"kluch\": \"<script>\"}"))
        assertNull(TrekDver.kluch("{\"kluch\": \"short\"}"))
        assertNull(TrekDver.kluch(null))
    }

    @Test fun dverOtkrytaIZakryta() {
        val k = "K".repeat(32)
        TrekDver.otkrytaDo = 0
        val z = TrekDver.stranica("192.168.1.5", k)
        assertTrue(z.contains("Дверь закрыта")); assertFalse(z.contains(k))
        TrekDver.otkrytaDo = System.currentTimeMillis() + 60_000
        val o = TrekDver.stranica("192.168.1.5", k)
        assertTrue(o.contains("http://192.168.1.5:8774/k/$k/"))
        assertTrue(o.contains("location.replace(") && o.contains("no-referrer"))
        assertTrue(TrekDver.stranica(null, k).contains("не в Wi-Fi"))
        assertTrue(TrekDver.stranica("192.168.1.5", null).contains("не отвечает"))
        assertFalse(TrekDver.otkryta(TrekDver.otkrytaDo + 1))
    }

    @Test fun kluchSoShlema() {
        val s = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")); srv = s             // простой сокет: в тестах Android нет HttpServer
        thread(isDaemon = true) {
            try {
                s.accept().use { c ->
                    val r = c.getInputStream().bufferedReader()
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break }
                    val b = "{\"kluch\": \"${"Z".repeat(32)}\", \"port\": 8774}".toByteArray()
                    c.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                }
            } catch (e: Exception) { }
        }
        assertEquals("Z".repeat(32), TrekDver.kluchIzShlema("http://127.0.0.1:${s.localPort}/"))
        assertNull(TrekDver.kluchIzShlema("http://127.0.0.1:1/"))                  // никто не слушает — null, не падаем
    }

    @Test fun dverBezSrokaPomnitsya() {
        val d = java.nio.file.Files.createTempDirectory("trek-dver").toFile()
        assertFalse(TrekDver.navsegda(d))
        TrekDver.zapomnit(d, true); assertTrue(TrekDver.navsegda(d))
        TrekDver.zapomnit(d, false); assertFalse(TrekDver.navsegda(d))
        TrekDver.otkrytaDo = System.currentTimeMillis() + TrekDver.NAVSEGDA_SEK * 1000L
        assertTrue(TrekDver.otkryta(System.currentTimeMillis() + 300L * 24 * 3600 * 1000))       // и через 300 дней — открыта
        d.deleteRecursively()
    }

    @Test fun mikrofonTolkoSvoej() {
        assertTrue(TrekDver.svoj("http://127.0.0.1:8774/"))
        assertTrue(TrekDver.svoj("http://127.0.0.1:8774"))
        assertFalse(TrekDver.svoj("http://127.0.0.1:7681/"))
        assertFalse(TrekDver.svoj("http://evil.example:8774/"))
        assertFalse(TrekDver.svoj(null))
        assertEquals("http://127.0.0.1:8774/", TrekDver.ADRES)
        assertTrue(TrekDver.podskazka("net::ERR_CONNECTION_REFUSED <x>").contains("&lt;x>"))
    }
}
