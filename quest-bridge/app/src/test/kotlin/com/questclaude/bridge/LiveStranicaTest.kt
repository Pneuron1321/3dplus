package com.questclaude.bridge

import java.net.InetAddress
import java.net.Socket
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class LiveStranicaTest {
    private val lo: InetAddress = InetAddress.getByName("127.0.0.1")

    /** Сырой HTTP-запрос по сокету: вернуть первые ~[limit] байт ответа как строку. */
    private fun zapros(port: Int, put: String, limit: Int = 4096): String {
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 3000
            s.getOutputStream().write("GET $put HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            s.getOutputStream().flush()
            val buf = ByteArray(limit); var n = 0
            val inp = s.getInputStream()
            try { while (n < limit) { val r = inp.read(buf, n, limit - n); if (r < 0) break; n += r; if (put == "/live.mjpg" && n > 200) break } } catch (e: Exception) { }
            return String(buf, 0, n, Charsets.ISO_8859_1)
        }
    }

    @Test fun kadrIStranicaIPotok() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val ls = LiveStranica({ jpeg }, port = 18773, bind = lo, son = { })
        ls.start()
        try {
            // один кадр
            val k = zapros(18773, "/kadr.jpg")
            assertTrue("kadr 200", k.startsWith("HTTP/1.1 200"))
            assertTrue("kadr тип", k.contains("image/jpeg"))
            // страница
            val s = zapros(18773, "/live")
            assertTrue("страница 200", s.startsWith("HTTP/1.1 200"))
            assertTrue("страница ссылается на поток", s.contains("/live.mjpg"))
            // поток MJPEG — заголовок с границей и первая часть
            val m = zapros(18773, "/live.mjpg")
            assertTrue("mjpeg тип", m.contains("multipart/x-mixed-replace"))
            assertTrue("mjpeg граница", m.contains("--kadr"))
            // 404
            assertTrue("404", zapros(18773, "/нет").startsWith("HTTP/1.1 404"))
        } finally { ls.stop() }
    }

    @Test fun netEfira503() {
        val ls = LiveStranica({ null }, port = 18774, bind = lo, son = { })
        ls.start()
        try {
            val k = zapros(18774, "/kadr.jpg")
            assertTrue("нет кадра — 503", k.startsWith("HTTP/1.1 503"))
        } finally { ls.stop() }
    }

    @Test fun startStop() {
        val ls = LiveStranica({ null }, port = 18775, bind = lo, son = { })
        ls.start(); assertTrue("запущен", ls.rabotaet)
        ls.stop(); assertEquals("остановлен", false, ls.rabotaet)
    }
}
