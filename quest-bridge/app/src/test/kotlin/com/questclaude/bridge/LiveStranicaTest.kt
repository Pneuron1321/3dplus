package com.questclaude.bridge

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Эфир по ссылке (2.8.31): страница /tiktok, проигрыватель, поток /live.flv. Сквозная проверка — настоящим ffmpeg:
 * ffmpeg вместо кодировщика шлема (через приём RTMP: те же SPS/PPS, кадры Annex-B и AAC, что дают кодировщики Android)
 * → площадки эфира → ссылка → ffmpeg-зритель декодирует. Нет ffmpeg — сквозная пропускается.
 */
class LiveStranicaTest {
    private val lo: InetAddress = InetAddress.getByName("127.0.0.1")

    private fun freePort() = ServerSocket(0).use { it.localPort }

    private fun zhdat(t: Long = 5000, u: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + t
        while (System.currentTimeMillis() < end) { if (u()) return true; Thread.sleep(20) }
        return u()
    }

    private fun has(p: String) = try {
        ProcessBuilder(p, "-version").redirectErrorStream(true).start().run { inputStream.readBytes(); waitFor() == 0 }
    } catch (e: IOException) { false }

    private fun assets(): File = (System.getProperty("assets")?.let { File(it) }
        ?: listOf("src/main/assets", "../app/src/main/assets").map { File(it) }.first { it.exists() })

    private fun fayl(imya: String): ByteArray? = File(assets(), imya).takeIf { it.isFile }?.readBytes()

    /** Сырой HTTP-запрос по сокету: первые ~[limit] байт ответа. */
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

    /** Подделка эфира: кто подключён и сколько раз просили ключевой. */
    private class Ist : LiveStranica.Istochnik {
        val zriteli = java.util.concurrent.CopyOnWriteArrayList<Otpravka>()
        @Volatile var prosili = 0
        override fun dobavit(o: Otpravka) { zriteli += o }
        override fun ubrat(o: Otpravka) { zriteli -= o }
        override fun klyuchevoy() { prosili++ }
    }

    @Test fun stranicaProigryvatelKadr() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val port = freePort()
        val ls = LiveStranica({ jpeg }, fayl = { fayl(it) }, port = port, bind = lo, son = { })
        ls.start()
        try {
            for (put in listOf("/tiktok", "/", "/live", "/tiktok?diag")) {
                val s = zapros(port, put)
                assertTrue("$put 200", s.startsWith("HTTP/1.1 200"))
                assertTrue("$put — поток FLV", s.contains("/live.flv"))
                assertTrue("$put — свой проигрыватель", s.contains("/mpegts.js"))
            }
            val j = zapros(port, "/mpegts.js", 400_000)
            assertTrue("проигрыватель 200", j.startsWith("HTTP/1.1 200"))
            assertTrue("проигрыватель — JS", j.contains("application/javascript"))
            assertTrue("проигрыватель целиком", j.length > 200_000 && j.contains("mpegts"))
            val k = zapros(port, "/kadr.jpg")
            assertTrue("kadr 200", k.startsWith("HTTP/1.1 200") && k.contains("image/jpeg"))
            val m = zapros(port, "/live.mjpg")
            assertTrue("mjpeg", m.contains("multipart/x-mixed-replace") && m.contains("--kadr"))
            assertTrue("404", zapros(port, "/нет").startsWith("HTTP/1.1 404"))
        } finally { ls.stop() }
    }

    @Test fun netEfira503INetProigryvatelya404() {
        val port = freePort()
        val ls = LiveStranica({ null }, port = port, bind = lo, son = { })
        ls.start()
        try {
            assertTrue("нет эфира — поток 503", zapros(port, "/live.flv").startsWith("HTTP/1.1 503"))
            assertTrue("нет кадра — 503", zapros(port, "/kadr.jpg").startsWith("HTTP/1.1 503"))
            assertTrue("нет файла проигрывателя — 404", zapros(port, "/mpegts.js").startsWith("HTTP/1.1 404"))
        } finally { ls.stop() }
    }

    @Test fun startStop() {
        val port = freePort()
        val ls = LiveStranica({ null }, port = port, bind = lo, son = { })
        ls.start(); assertTrue("запущен", ls.rabotaet)
        ls.stop(); assertEquals("остановлен", false, ls.rabotaet)
        ls.start(); assertTrue("снова запущен", ls.rabotaet)   // мост закрыли и открыли
        ls.stop()
    }

    @Test fun ssylki() {
        assertEquals("http://192.168.1.50:8773/tiktok", Ssylki.tiktok("192.168.1.50"))
        assertEquals("http://192.168.1.50:8770/klipy", Ssylki.klipy("192.168.1.50"))
        assertEquals(null, Ssylki.tiktok(null))
        assertEquals(null, Ssylki.klipy(null))
        assertTrue(Ssylki.podpisTiktok(false, 0).contains("Эфир не идёт"))
        assertTrue(Ssylki.podpisTiktok(true, 1).contains("смотрят по ссылке: 1"))
        assertTrue(Ssylki.podpisKlipy(true).contains("работает"))
        assertTrue(Ssylki.podpisKlipy(false).contains("КЛИПЫ"))
    }

    /** Тег FLV: тип, длина, время (с 4-м байтом), тело, хвост «длина тега». */
    @Test fun flvTegi() {
        val b = ByteArrayOutputStream()
        val k = FlvKanal(b)
        k.video(byteArrayOf(0x17, 0, 0, 0, 0, 9, 9), 0x01020304)
        k.audio(byteArrayOf(0xAF.toByte(), 1, 7), 5)
        val a = b.toByteArray()
        assertEquals("FLV", String(a, 0, 3))
        assertEquals("есть звук и видео", 5, a[4].toInt())
        var i = 13
        assertEquals(9, a[i].toInt())
        assertEquals(7, (a[i + 1].toInt() shl 16) or (a[i + 2].toInt() shl 8) or a[i + 3].toInt())
        assertEquals("время: 3 младших байта + старший", listOf(2, 3, 4, 1), (4..7).map { a[i + it].toInt() })
        i += 11 + 7
        assertEquals("хвост — длина тега", 18, DataInputStream(a.inputStream(i, 4)).readInt())
        i += 4
        assertEquals(8, a[i].toInt())
        assertEquals(a.size, i + 11 + 3 + 4)
        assertEquals(a.size.toLong(), k.sent)
    }

    /** Зритель ушёл — отправщик убран; эфир кончился (источник другой) — зритель отключён; застрявший не тормозит. */
    @Test fun zritelUshelIEfirKonchilsya() {
        val ist = Ist()
        val est = AtomicReference<LiveStranica.Istochnik?>(ist)
        val port = freePort()
        val ls = LiveStranica({ null }, { est.get() }, port = port, bind = lo)
        ls.start()
        try {
            val s = Socket("127.0.0.1", port)
            s.getOutputStream().write("GET /live.flv HTTP/1.1\r\n\r\n".toByteArray())
            assertTrue("зритель подключён", zhdat { ist.zriteli.size == 1 && ls.smotryat == 1 })
            assertTrue("просил ключевой кадр", zhdat { ist.prosili >= 1 })
            val o = ist.zriteli[0]
            o.videoConfig = Flv.video(byteArrayOf(1, 0x42, 0, 0x1f), key = true, config = true)
            assertTrue("отправщик подключился", zhdat { o.state == "efir" })
            o.video(byteArrayOf(0x17, 1, 0, 0, 0, 1, 2, 3), 1_000_000, true)
            s.soTimeout = 3000
            val inp = s.getInputStream()
            val zag = ByteArrayOutputStream()
            while (!zag.toString("ISO-8859-1").contains("\r\n\r\n")) zag.write(inp.read())
            assertTrue(zag.toString("ISO-8859-1").contains("video/x-flv"))
            val flv = ByteArray(13 + 11 + 5); DataInputStream(inp).readFully(flv)
            assertEquals("FLV", String(flv, 0, 3))
            assertEquals("первый тег — заголовок видео", 9, flv[13].toInt())
            // эфир кончился (служба глаз сняла источник) — соединение закрыто, отправщик убран
            est.set(null)
            assertTrue("зритель отключён", zhdat { ist.zriteli.isEmpty() && ls.smotryat == 0 })
            var konec = false
            try { while (true) { if (inp.read() < 0) { konec = true; break } } } catch (e: IOException) { konec = true }
            assertTrue("сокет закрыт", konec)
            s.close()

            // зритель, который не читает: кадры в его очередь не задерживают эфир
            est.set(ist)
            val z = Socket()
            z.receiveBufferSize = 4096
            z.connect(java.net.InetSocketAddress("127.0.0.1", port))
            z.getOutputStream().write("GET /live.flv HTTP/1.1\r\n\r\n".toByteArray())
            assertTrue(zhdat { ist.zriteli.size == 1 })
            val o2 = ist.zriteli[0]
            o2.videoConfig = Flv.video(byteArrayOf(1, 0x42, 0, 0x1f), key = true, config = true)
            assertTrue(zhdat { o2.state == "efir" })
            val bolshoy = ByteArray(60_000)
            val t0 = System.nanoTime()
            for (n in 0 until 2000) o2.video(bolshoy, n * 16_000L, n % 60 == 0)
            val ms = (System.nanoTime() - t0) / 1_000_000
            assertTrue("2000 кадров в очередь застрявшего — быстро ($ms мс)", ms < 1500)
            assertTrue("застрявший теряет, а не копит", o2.drops > 0)
            z.close()                                            // ушёл — отправщик убран
            assertTrue("ушедший убран", zhdat(8000) { ist.zriteli.isEmpty() && ls.smotryat == 0 })
        } finally { ls.stop() }
    }

    /**
     * Сквозная: ffmpeg вместо кодировщика шлема → площадки эфира (без площадок, только зрители) → /live.flv →
     * ffmpeg-зритель пишет 3 с и декодирует: H.264 320×240 и AAC. LIVE_DERZHAT_SEK — держать эфир (проба страницы в Chromium).
     */
    @Test fun ffmpegKodirovshchikIZritel() {
        assumeTrue("нет ffmpeg/ffprobe", has("ffmpeg") && has("ffprobe"))
        val derzhat = System.getenv("LIVE_DERZHAT_SEK")?.toIntOrNull() ?: 0
        val p = Ploshchadki({ _, _, _ -> throw IOException("площадок нет") })
        p.start(emptyList())
        val lov = object : RtmpPriyom.Priyomnik {
            override fun nachalo(sps: ByteArray, pps: ByteArray, w: Int, h: Int) {
                p.videoConfig = Flv.video(Flv.avcConfig(sps, pps), key = true, config = true)
            }
            override fun kadr(annexB: ByteArray, ptsUs: Long, key: Boolean) = p.video(Flv.video(Flv.avcc(annexB), key), ptsUs, key)
            override fun konec() {}
            override fun zvukNachalo(asc: ByteArray) { p.audioConfig = Flv.audio(asc, config = true) }
            override fun zvuk(aac: ByteArray, ptsUs: Long) = p.audio(Flv.audio(aac), ptsUs)
        }
        val klyuch = "k7m2x9p4qa"
        val rport = freePort()
        val priyom = RtmpPriyom(rport, { klyuch }, lov, lo).also { it.start() }
        val lport = freePort()
        val ls = LiveStranica({ null }, { p }, { fayl(it) }, lport, lo)
        ls.start()
        val dir = File(System.getProperty("java.io.tmpdir"), "live-test-${System.nanoTime()}").apply { mkdirs() }
        val kodirovshchik = ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-re",
            "-f", "lavfi", "-i", "testsrc=size=320x240:rate=30", "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
            "-t", (10 + derzhat).toString(), "-c:v", "libx264", "-preset", "veryfast", "-g", "60", "-bf", "0", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-ac", "2", "-f", "flv", "rtmp://127.0.0.1:$rport/kamera/$klyuch")
            .redirectErrorStream(true).redirectOutput(File(dir, "kodirovshchik.log")).start()
        try {
            assertTrue("кодировщик пошёл", zhdat(8000) { p.videoConfig != null && p.audioConfig != null })
            if (derzhat > 0) {
                File(System.getProperty("java.io.tmpdir"), "live-test-port").writeText(lport.toString())
                println("LIVE: http://127.0.0.1:$lport/tiktok — держу $derzhat с")
                Thread.sleep(derzhat * 1000L)
            }
            val zapis = File(dir, "zritel.flv")
            val zritel = ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-i", "http://127.0.0.1:$lport/live.flv",
                "-t", "3", "-c", "copy", "-y", zapis.path).redirectErrorStream(true).start()
            assertTrue("зритель подключён", zhdat(5000) { ls.smotryat >= 1 && p.zriteley >= 1 })
            val vyvod = String(zritel.inputStream.readBytes())
            assertTrue("зритель кончил запись", zritel.waitFor(20, TimeUnit.SECONDS))
            assertEquals("зритель без ошибок: $vyvod", 0, zritel.exitValue())
            assertTrue("зритель ушёл — убран", zhdat(5000) { ls.smotryat == 0 && p.zriteley == 0 })
            val probe = ProcessBuilder("ffprobe", "-v", "error", "-count_frames", "-show_entries",
                "stream=codec_name,width,height,nb_read_frames", "-of", "csv=p=0", zapis.path).redirectErrorStream(true).start()
            val pr = String(probe.inputStream.readBytes()).trim().lines()
            probe.waitFor(20, TimeUnit.SECONDS)
            val video = pr.firstOrNull { it.startsWith("h264") } ?: ""
            val audio = pr.firstOrNull { it.startsWith("aac") } ?: ""
            assertTrue("видео H.264 320×240: $pr", video.startsWith("h264,320,240,"))
            val kadrov = video.substringAfterLast(',').toInt()
            assertTrue("≈3 с видео при 30 к/с: $kadrov кадров", kadrov in 75..100)
            assertTrue("звук AAC: $pr", audio.isNotEmpty() && audio.substringAfterLast(',').toInt() > 100)
            val dekod = ProcessBuilder("ffmpeg", "-v", "error", "-i", zapis.path, "-f", "null", "-").redirectErrorStream(true).start()
            val oshibki = String(dekod.inputStream.readBytes()).trim()
            assertTrue(dekod.waitFor(20, TimeUnit.SECONDS))
            assertEquals("декодируется без ошибок", "", oshibki)
            assertFalse("площадкам не «тесно» от зрителя", p.tesnoSet)
        } finally {
            kodirovshchik.destroy(); kodirovshchik.waitFor(5, TimeUnit.SECONDS)
            ls.stop(); priyom.close(); p.stop()
            dir.deleteRecursively()
        }
    }

    /**
     * Проба страницы в браузере (только с LIVE_PROBA=1, иначе пропуск): эфир 25 с → эфира нет 8 с → новый эфир (новые
     * площадки, как после «закончить / начать») 25 с. Порт — в файл tmpdir/live-test-port. Скрипт Playwright смотрит
     * страницу /tiktok: играет, после конца эфира ждёт, новый эфир подхватывает сама.
     */
    @Test fun probaStranicyVBrauzere() {
        assumeTrue("только по LIVE_PROBA=1", System.getenv("LIVE_PROBA") == "1" && has("ffmpeg"))
        val est = AtomicReference<Ploshchadki?>(null)
        val klyuch = "k7m2x9p4qa"
        fun lovushka(p: Ploshchadki) = object : RtmpPriyom.Priyomnik {
            override fun nachalo(sps: ByteArray, pps: ByteArray, w: Int, h: Int) {
                p.videoConfig = Flv.video(Flv.avcConfig(sps, pps), key = true, config = true)
            }
            override fun kadr(annexB: ByteArray, ptsUs: Long, key: Boolean) = p.video(Flv.video(Flv.avcc(annexB), key), ptsUs, key)
            override fun konec() {}
            override fun zvukNachalo(asc: ByteArray) { p.audioConfig = Flv.audio(asc, config = true) }
            override fun zvuk(aac: ByteArray, ptsUs: Long) = p.audio(Flv.audio(aac), ptsUs)
        }
        val lport = freePort()
        val ls = LiveStranica({ null }, { est.get() }, { fayl(it) }, lport, lo)
        ls.start()
        File(System.getProperty("java.io.tmpdir"), "live-test-port").writeText(lport.toString())
        fun efir(cvet: String, sek: Int) {
            val p = Ploshchadki({ _, _, _ -> throw IOException("площадок нет") }).also { it.start(emptyList()) }
            val rport = freePort()
            val priyom = RtmpPriyom(rport, { klyuch }, lovushka(p), lo).also { it.start() }
            val f = ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-re",
                "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30,drawbox=c=$cvet:t=40", "-f", "lavfi",
                "-i", "sine=frequency=440:sample_rate=48000", "-t", sek.toString(), "-c:v", "libx264", "-preset", "ultrafast",
                "-g", "60", "-bf", "0", "-pix_fmt", "yuv420p", "-c:a", "aac", "-ac", "2", "-f", "flv",
                "rtmp://127.0.0.1:$rport/kamera/$klyuch").redirectErrorStream(true).start()
            assertTrue(zhdat(8000) { p.videoConfig != null })
            est.set(p)                                           // эфир начался
            f.inputStream.readBytes(); f.waitFor(sek + 20L, TimeUnit.SECONDS)
            est.set(null)                                        // эфир закончен
            priyom.close(); p.stop()
        }
        try {
            efir("red", 25)
            Thread.sleep(8000)
            efir("blue", 25)
        } finally { ls.stop() }
    }
}
