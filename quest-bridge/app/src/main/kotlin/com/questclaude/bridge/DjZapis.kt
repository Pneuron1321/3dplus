package com.questclaude.bridge

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Запись DJ-пульта (2.8.21, Александр 02.12: «записывать аудиофайл через диджейский пульт, сохранять на диске шлема»).
 * Кнопка «ЗАПИСЬ» в окне «Плюс · DJ» (или `dj zapis start` у Плюса) пишет микс: музыку после пульта (фильтр, полосы,
 * эхо, «тише»; громкость 100 %, без приглушения под голосом Плюса), пэды и — если включено «ГОЛОС В ЗАПИСЬ» — голос
 * Александра с микрофона ушей. Файл — AAC 48 кГц стерео 192 кбит/с (~1,4 МБ в минуту) «Загрузки/Plus-miksy/plus-miks-ДАТА-
 * ВРЕМЯ.m4a» (2.8.28, Александр 05.12: «в папках я не вижу папку с миксами» — «Файлы» Quest показывают «Загрузки», а
 * «Музыку» — нет; старые записи остались в «Музыка/Plus», деки и айфон видят обе папки). Своё время: раз в 20 мс берёт из лент музыки,
 * пэдов и голоса, что есть, — тишина тоже пишется. До 4 часов, потом сам закрывает файл. Мост закрыли — файл дописан.
 * Смесь и голос 16 → 48 кГц — обычная JVM ([Miks], DjZapisTest).
 */
class DjZapis(private val ctx: Context) {
    private val muzykaL = Lenta(RATE * 2, RATE * 15 / 100)
    private val padyL = Lenta(RATE * 20, 0)
    private val golosL = Lenta(RATE * 2, RATE / 10)
    /** 2.8.29 (Александр 08.12: «легче записывать общий звук» — всё, что слышно): звук игры, пока его снимает эфир. */
    private val igraL = Lenta(RATE * 2, RATE * 15 / 100)
    /** Писать ли игру (по умолчанию да — «всё, что слышно»). */
    @Volatile var igra = true
    /** 2.8.29: номер сохранённого файла в MediaStore (−1 — нет) и кому сказать, что запись готова (пульт: «на деку»). */
    @Volatile var sohranenId = -1L; private set
    @Volatile var posle: ((String, Long, Long) -> Unit)? = null
    @Volatile var idet = false; private set
    @Volatile var golos = false
    @Volatile var nachaloMs = 0L; private set
    @Volatile var kadrov = 0L; private set
    /** Громкость последних 20 мс, 0…1 (для кнопки). */
    @Volatile var uroven = 0f; private set
    @Volatile var imya = ""; private set
    @Volatile var oshibka: String? = null; private set
    /** Последний сохранённый файл и когда (для «СОХРАНЕНО» на кнопке). */
    @Volatile var sohranen = ""; private set
    @Volatile var sohranenMs = 0L; private set
    @Volatile private var potok: Thread? = null
    private val pred = shortArrayOf(0)
    private val tapGolos: (ShortArray, Int) -> Unit = { c, n -> if (golos && idet) golosL.dobavit(Miks.golos48(c, n, pred), n * 3) }
    private val tapMuzyka: (FloatArray, FloatArray, Int) -> Unit = { l, r, n -> muzyka(l, r, n) }

    val sek: Long get() = kadrov / RATE

    /** Музыка после пульта (FonMiks, ±32768) — пока идёт запись. */
    fun muzyka(l: FloatArray, r: FloatArray, n: Int) {
        if (!idet || n <= 0) return
        muzykaL.dobavit(Miks.stereo(l, r, n), n)
    }

    /** 2.8.29: кусок звука игры (стерео 48 кГц, как в эфире, с громкостью ИГРА) — пока идёт запись. */
    fun igraKusok(b: ShortArray, kadrov: Int) {
        if (!idet || !igra || kadrov <= 0) return
        igraL.dobavit(b, minOf(kadrov, b.size / 2))
    }

    /** Пэд (моно 48 кГц, как Opoveshchenie.pcm). */
    fun pad(pcm: ShortArray) {
        if (!idet) return
        padyL.dobavit(Miks.izMono(pcm), pcm.size)
    }

    @Synchronized fun start(sGolosom: Boolean): String {
        if (idet) return status()
        golos = sGolosom
        oshibka = null
        val ms = System.currentTimeMillis()
        val im = "plus-miks-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(ms)) + ".m4a"
        val r = ctx.contentResolver
        val uri = try {
            r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {   // 2.8.28: «Загрузки» видят «Файлы» Quest
                put(MediaStore.MediaColumns.DISPLAY_NAME, im)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, PAPKA)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })
        } catch (e: Exception) { null } ?: return oshibka("галерея не дала создать файл")
        val fd = try { r.openFileDescriptor(uri, "rw") } catch (e: Exception) { null }
            ?: run { try { r.delete(uri, null, null) } catch (e: Exception) { }; return oshibka("файл не открылся") }
        val enc: MediaCodec
        val mux: MediaMuxer
        try {
            enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            enc.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, KBPS * 1000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, BLOK * 4 * 2)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            mux = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (e: Exception) {
            try { fd.close() } catch (x: Exception) { }
            try { r.delete(uri, null, null) } catch (x: Exception) { }
            return oshibka("кодировщик звука не запустился: ${e.message}")
        }
        muzykaL.ochistit(); padyL.ochistit(); golosL.ochistit(); igraL.ochistit()
        imya = im; nachaloMs = ms; kadrov = 0; idet = true
        Hub.fon?.miks?.zapis = tapMuzyka
        Hub.micTapy += tapGolos
        potok = thread(name = "dj-zapis", isDaemon = true) { pisat(enc, mux, fd, uri) }
        Pamyat.zapis("DJ-запись: начата $im${if (sGolosom) " (с голосом)" else ""}")
        return status()
    }

    @Synchronized fun stop(): String {
        if (!idet) return status()
        idet = false
        potok?.join(5000)
        return status()
    }

    fun status(): String = "{\"idet\":$idet,\"sek\":$sek,\"golos\":$golos,\"igra\":$igra,\"imya\":${FrameServer.json(imya)}," +
        "\"sohranen\":${FrameServer.json(sohranen)},\"papka\":\"$PAPKA\"" +
        (oshibka?.let { ",\"oshibka\":${FrameServer.json(it)}" } ?: "") + "}"

    private fun oshibka(t: String): String { oshibka = t; return status() }

    private fun pisat(enc: MediaCodec, mux: MediaMuxer, fd: android.os.ParcelFileDescriptor, uri: Uri) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        val out = ShortArray(2 * BLOK)
        val bajty = ByteArray(4 * BLOK)
        val info = MediaCodec.BufferInfo()
        var dorozhka = -1
        var konec = false
        var gotovo = false                                    // 20 мс смешаны и ещё не отданы кодировщику
        val t0 = System.nanoTime()
        fun vylit(vse: Boolean) {
            while (true) {
                val i = enc.dequeueOutputBuffer(info, if (vse) 10_000 else 0)
                when {
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { dorozhka = mux.addTrack(enc.outputFormat); mux.start() }
                    i >= 0 -> {
                        val b = enc.getOutputBuffer(i)
                        if (b != null && info.size > 0 && dorozhka >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            b.position(info.offset); b.limit(info.offset + info.size)
                            mux.writeSampleData(dorozhka, b, info)
                        }
                        enc.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    else -> if (!vse) return
                }
            }
        }
        try {
            while (true) {
                val stop = !idet || kadrov >= MAKS_SEK * RATE
                if (!stop && !gotovo) {
                    val nado = (System.nanoTime() - t0) * RATE / 1_000_000_000L
                    if (kadrov + BLOK > nado) { Thread.sleep(4); continue }
                    java.util.Arrays.fill(out, 0)
                    muzykaL.mix(out, BLOK); padyL.mix(out, BLOK); if (golos) golosL.mix(out, BLOK); if (igra) igraL.mix(out, BLOK)
                    uroven = Miks.uroven(out)
                    for (j in out.indices) { bajty[2 * j] = (out[j].toInt() and 0xff).toByte(); bajty[2 * j + 1] = (out[j].toInt() shr 8).toByte() }
                    gotovo = true
                }
                val i = enc.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val b = enc.getInputBuffer(i)!!
                    b.clear()
                    val pts = kadrov * 1_000_000L / RATE
                    if (stop) { enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); konec = true }
                    else { b.put(bajty); enc.queueInputBuffer(i, 0, bajty.size, pts, 0); kadrov += BLOK; gotovo = false }
                }
                vylit(konec)
                if (konec) break
            }
            try { mux.stop() } catch (e: Exception) { }
            mux.release()
            enc.stop(); enc.release()
            fd.close()
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            sohranen = imya; sohranenMs = System.currentTimeMillis()
            sohranenId = try { android.content.ContentUris.parseId(uri) } catch (e: Exception) { -1L }
            Pamyat.zapis("DJ-запись: сохранена $imya, $sek с")
            val im = imya.substringBeforeLast('.'); val id = sohranenId
            if (id >= 0) try { posle?.invoke(im, id, sek) } catch (e: Exception) { }   // 2.8.30: и длина (дека — до 12 мин)      // 2.8.29: пульт предложит «на деку»
        } catch (e: Exception) {
            oshibka = "запись оборвалась: ${e.message ?: e.javaClass.simpleName}"
            Pamyat.zapis("DJ-запись: $oshibka")
            try { enc.release() } catch (x: Exception) { }
            try { mux.release() } catch (x: Exception) { }
            try { fd.close() } catch (x: Exception) { }
            if (kadrov < RATE) try { ctx.contentResolver.delete(uri, null, null) } catch (x: Exception) { }
            else try { ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) } catch (x: Exception) { }
        } finally {
            idet = false
            uroven = 0f
            Hub.micTapy -= tapGolos
            Hub.fon?.miks?.let { if (it.zapis === tapMuzyka) it.zapis = null }
        }
    }

    /** Смесь без Android: в стерео, голос 16 → 48 кГц, громкость. Обычная JVM — DjZapisTest. */
    object Miks {
        fun stereo(l: FloatArray, r: FloatArray, n: Int): ShortArray {
            val s = ShortArray(2 * n)
            for (j in 0 until n) { s[2 * j] = Mikser.myagko(l[j]); s[2 * j + 1] = Mikser.myagko(r[j]) }
            return s
        }

        fun izMono(m: ShortArray): ShortArray {
            val s = ShortArray(2 * m.size)
            for (j in m.indices) { s[2 * j] = m[j]; s[2 * j + 1] = m[j] }
            return s
        }

        /** Голос ушей 16 кГц моно → 48 кГц стерео (прямая между отсчётами), чуть громче (×[GOLOS]); [pred] — прошлый
         *  отсчёт (между кусками без щелчка). */
        fun golos48(c: ShortArray, n: Int, pred: ShortArray): ShortArray {
            val s = ShortArray(6 * n)
            var a = pred[0].toFloat()
            for (j in 0 until n) {
                val b = c[j].toFloat()
                for (k in 1..3) {
                    val v = Mikser.myagko((a + (b - a) * k / 3f) * GOLOS)
                    val i = 3 * j + k - 1
                    s[2 * i] = v; s[2 * i + 1] = v
                }
                a = b
            }
            if (n > 0) pred[0] = c[n - 1]
            return s
        }

        /** Пик 20 мс, 0…1. */
        fun uroven(out: ShortArray): Float {
            var m = 0
            for (v in out) { val a = abs(v.toInt()); if (a > m) m = a }
            return m / 32768f
        }

        /** «02:15» / «1:02:15». */
        fun vremya(sek: Long): String = if (sek >= 3600) "%d:%02d:%02d".format(sek / 3600, sek / 60 % 60, sek % 60)
            else "%02d:%02d".format(sek / 60, sek % 60)
    }

    companion object {
        const val RATE = Vstavka.RATE
        const val BLOK = RATE / 50                   // 20 мс
        const val KBPS = 192
        const val MAKS_SEK = 4 * 3600L
        const val GOLOS = 1.6f
        const val PAPKA = "Download/Plus-miksy"
        /** Где записи лежали до 2.8.28 (деки и айфон их тоже показывают). */
        const val PAPKA_STARAYA = "Music/Plus"
    }
}
