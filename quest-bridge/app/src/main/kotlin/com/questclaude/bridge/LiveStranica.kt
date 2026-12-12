package com.questclaude.bridge

import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Живая картинка эфира по домашней Wi-Fi (2.8.31-tt, ТЕСТ). Только ЧТЕНИЕ и только картинка — ключей и
 * управления тут нет (в отличие от FrameServer, который поэтому слушает лишь localhost). Нужна, чтобы
 * попробовать отдать картинку эфира «ссылкой» в стороннюю программу (например, источник-ссылку в Live Studio)
 * или просто посмотреть эфир в браузере/VLC на ноутбуке.
 *
 *   GET /            и  /live        -> HTML-страница: во весь экран <img> с MJPEG-потоком ниже
 *   GET /live.mjpg                   -> поток кадров (multipart/x-mixed-replace) ~10 к/с, пока открыт
 *   GET /kadr.jpg                    -> один свежий кадр JPEG (для источника-картинки, что сам обновляет)
 *
 * Кадр берётся из буфера плёнки (последний захваченный). Нет эфира — отдаёт 503 (кадра пока нет).
 * Обычная JVM — проверяется на столе (LiveStranicaTest). bind=null — все сети шлема; в тестах — 127.0.0.1.
 */
class LiveStranica(
    private val kadr: () -> ByteArray?,
    private val port: Int = PORT,
    private val bind: InetAddress? = null,
    private val fps: Int = 10,
    private val son: (Long) -> Unit = { Thread.sleep(it) },
) {
    @Volatile private var server: ServerSocket? = null
    @Volatile private var priyom: Thread? = null

    val rabotaet: Boolean get() = server?.isClosed == false

    @Synchronized fun start() {
        if (server != null) return
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(bind, port))
        server = s
        priyom = thread(name = "live-stranica", isDaemon = true) {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: IOException) { break }
                thread(name = "live-otvet", isDaemon = true) { try { c.use { obsluzhit(it) } } catch (e: Exception) { } }
            }
        }
    }

    @Synchronized fun stop() {
        try { server?.close() } catch (e: IOException) { }
        server = null; priyom = null
    }

    private fun obsluzhit(c: Socket) {
        c.soTimeout = 15_000
        val vhod = c.getInputStream().bufferedReader()
        val first = vhod.readLine() ?: return
        val put = first.split(' ').getOrNull(1)?.substringBefore('?') ?: "/"
        val out = c.getOutputStream()
        when (put) {
            "/", "/live" -> text(out, 200, "text/html; charset=utf-8", STRANICA)
            "/kadr.jpg" -> {
                val j = kadr()
                if (j == null) text(out, 503, "text/plain; charset=utf-8", "эфир не идёт — кадра пока нет")
                else { nagolovki(out, 200, "image/jpeg", j.size); out.write(j); out.flush() }
            }
            "/live.mjpg" -> potok(out)
            else -> text(out, 404, "text/plain; charset=utf-8", "нет такой страницы")
        }
    }

    /** Поток MJPEG: шлём свежий кадр ~fps раз в секунду, пока жив сокет. */
    private fun potok(out: OutputStream) {
        val zag = ("HTTP/1.1 200 OK\r\n" +
            "Content-Type: multipart/x-mixed-replace; boundary=$GRANICA\r\n" +
            "Cache-Control: no-cache, no-store\r\nConnection: close\r\nPragma: no-cache\r\n\r\n")
        out.write(zag.toByteArray(Charsets.ISO_8859_1)); out.flush()
        val pauza = (1000L / fps.coerceIn(1, 30))
        var proshlo: ByteArray? = null
        while (true) {
            val j = kadr()
            if (j != null && j !== proshlo) {
                val chast = ("--$GRANICA\r\nContent-Type: image/jpeg\r\nContent-Length: ${j.size}\r\n\r\n")
                out.write(chast.toByteArray(Charsets.ISO_8859_1))
                out.write(j); out.write(KONEC)
                out.flush()
                proshlo = j
            }
            son(pauza)
        }
    }

    private fun nagolovki(out: OutputStream, kod: Int, tip: String, dlina: Int) {
        out.write(("HTTP/1.1 $kod ${if (kod == 200) "OK" else "X"}\r\nContent-Type: $tip\r\n" +
            "Content-Length: $dlina\r\nCache-Control: no-cache, no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
    }

    private fun text(out: OutputStream, kod: Int, tip: String, telo: String) {
        val b = telo.toByteArray(Charsets.UTF_8)
        nagolovki(out, kod, tip, b.size); out.write(b); out.flush()
    }

    companion object {
        const val PORT = 8773
        private const val GRANICA = "kadr"
        private val KONEC = "\r\n".toByteArray(Charsets.ISO_8859_1)
        private val STRANICA = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Эфир</title>
<style>html,body{margin:0;background:#000;height:100%}img{display:block;width:100vw;height:100vh;object-fit:contain}</style>
</head><body><img src="/live.mjpg" alt="эфир"></body></html>""".trimIndent()
    }
}
