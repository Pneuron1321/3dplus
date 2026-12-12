package com.questclaude.bridge

import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * 2.8.31-tt (ТЕСТ, Александр 11.12): приём push-адреса TikTok с ноутбука по домашней Wi-Fi.
 *
 * TikTok выдаёт адрес сервера и ключ только своей Live Studio; они лежат в её логах. Ноутбук читает полный адрес
 * «rtmps://push-…tiktokcdn…/app/ИМЯ-ПОТОКА?…» и POST-ит его сюда (http://<шлем>:8779). Мост сохраняет его в закрытую
 * папку приложения (efir-tiktok-url) — дальше эфир шлёт туда картинку шлема как четвёртую площадку. Ключ наружу не
 * отдаётся: GET возвращает только, есть ли адрес, и замаскированный сервер.
 *
 * Это обход правил TikTok (ключ он не выдавал) — только для пробы, отдельная тестовая сборка. Слушает все сети шлема,
 * поэтому принимает ТОЛЬКО адрес с настоящим push-хостом TikTok (Ploshchadki.tiktokRazbor) — чужое не сохранит.
 * Обычная JVM — TikTokPriyomTest.
 */
class TikTokPriyom(
    private val fayl: File,
    private val port: Int = PORT,
    private val bind: java.net.InetAddress? = null,     // null — все сети; в тестах — 127.0.0.1
) {
    @Volatile private var socket: ServerSocket? = null
    @Volatile private var potok: Thread? = null
    /** Последний сохранённый сервер (замаскированный, без ключа) — для статуса. */
    @Volatile var server: String? = null
        private set

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(bind, port))
        socket = s
        obnovit()
        potok = thread(name = "tiktok-priyom", isDaemon = true) {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: IOException) { if (s.isClosed) break else continue }
                thread(name = "tiktok-priyom-1", isDaemon = true) {
                    try { obsluzhit(c) } catch (e: Exception) { } finally { try { c.close() } catch (e: IOException) { } }
                }
            }
        }
    }

    fun stop() {
        socket?.close(); potok?.join(2000); socket = null; potok = null
    }

    private fun obnovit() {
        server = try { Ploshchadki.tiktokRazbor(fayl.readText())?.first } catch (e: Exception) { null }
    }

    /** Разбор HTTP вручную (как в других серверах моста): нужны метод, путь, длина тела. */
    private fun obsluzhit(c: Socket) = c.use {
        c.soTimeout = 5000
        val r = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val first = r.readLine() ?: return
        var length = 0
        while (true) {
            val h = r.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val metod = first.substringBefore(' ')
        val out = c.getOutputStream()
        if (metod == "POST") {
            if (length !in 1..4000) return otvet(out, 413, "{\"ok\":false,\"oshibka\":\"адрес пустой или слишком длинный\"}")
            val ch = CharArray(length); var got = 0
            while (got < length) { val n = r.read(ch, got, length - got); if (n < 0) break; got += n }
            val telo = String(ch, 0, got).trim()
            val raz = Ploshchadki.tiktokRazbor(telo)
            if (raz == null) return otvet(out, 400, "{\"ok\":false,\"oshibka\":\"это не push-адрес TikTok\"}")
            try { fayl.writeText(telo) } catch (e: Exception) { return otvet(out, 500, "{\"ok\":false}") }
            obnovit()
            Pamyat.zapis("TikTok (тест): адрес получен с ноутбука — ${raz.first}")
            otvet(out, 200, "{\"ok\":true,\"server\":${FrameServer.json(raz.first)}}")
        } else {
            otvet(out, 200, "{\"est\":${server != null},\"server\":${server?.let { FrameServer.json(it) } ?: "null"}}")
        }
    }

    private fun otvet(out: java.io.OutputStream, kod: Int, telo: String) {
        val b = telo.toByteArray(Charsets.UTF_8)
        out.write(("HTTP/1.1 $kod OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${b.size}\r\n" +
            "Connection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
        out.write(b); out.flush()
    }

    companion object {
        const val PORT = 8779
    }
}
