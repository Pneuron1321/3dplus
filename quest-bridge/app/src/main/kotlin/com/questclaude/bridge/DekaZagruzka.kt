package com.questclaude.bridge

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlin.concurrent.thread

/**
 * Трек на деку (2.8.21): файл из «Музыка/Plus-treki» (или запись пульта) раскодирует встроенный декодер (mp3, ogg,
 * m4a, flac, wav, opus) — сразу в 48 кГц стерео (Peresampl) и по кускам на деку: играть можно уже с первых секунд.
 * Длиннее 12 минут — не грузим (память). Один трек на деку за раз: новый обрывает прошлую загрузку.
 */
object DekaZagruzka {
    /** Загрузить [uri] на [deka] в фоне; [gotovo] — когда кончили (null — удачно, иначе почему нет). */
    fun zagruzit(ctx: Context, uri: Uri, nazvanie: String, id: Long, deka: DekaZvuk, gotovo: (String?) -> Unit = {},
                 poz0: Double = 0.0, cue0: Long = 0L, igrat: Boolean = false) {
        deka.gruzitsya.incrementAndGet()                                   // 2.8.28: повторный «▶» во время загрузки — не заново
        thread(name = "deka-${deka.imya}", isDaemon = true) {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                val o = try { raskodirovat(ctx, uri, nazvanie, id, deka, poz0, cue0, igrat) } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
                if (o != null) { deka.oshibka = o; Pamyat.zapis("дека ${deka.imya}: «$nazvanie» не загрузилась — $o") }
                gotovo(o)
            } finally { deka.gruzitsya.decrementAndGet() }
        }
    }

    private fun raskodirovat(ctx: Context, uri: Uri, nazvanie: String, id: Long, deka: DekaZvuk, poz0: Double, cue0: Long, igrat: Boolean): String? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            val tr = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return "в файле нет звука"
            ex.selectTrack(tr)
            val f = ex.getTrackFormat(tr)
            val dlitUs = if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) else 0L
            if (dlitUs > DekaZvuk.MAKS_SEK * 1_000_000L) return "длиннее ${DekaZvuk.MAKS_SEK / 60} минут — на деку не помещаю"
            val v = deka.nachat(nazvanie, id, (if (dlitUs > 0) dlitUs * DekaZvuk.RATE / 1_000_000 else DekaZvuk.RATE * 300L) + DekaZvuk.RATE,
                poz0, cue0, igrat)
            val dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            try {
                dec.configure(f, null, null, 0)
                dec.start()
                var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var kan = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var ps = Peresampl(rate, kan)
                var flt = false
                val info = MediaCodec.BufferInfo()
                var vhodKonec = false
                while (true) {
                    if (deka.versiya != v) return null                   // на деку уже грузят другой — бросаем молча
                    if (!vhodKonec) {
                        val i = dec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val b = dec.getInputBuffer(i)!!
                            val n = ex.readSampleData(b, 0)
                            if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); vhodKonec = true }
                            else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = dec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val nf = dec.outputFormat
                        rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE); kan = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        flt = nf.containsKey(MediaFormat.KEY_PCM_ENCODING) && nf.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        ps = Peresampl(rate, kan)
                    } else if (o >= 0) {
                        val b = dec.getOutputBuffer(o)
                        if (b != null && info.size > 0) {
                            b.position(info.offset); b.limit(info.offset + info.size)
                            val pcm = if (flt) {
                                val fb = b.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
                                ShortArray(fb.remaining()) { (fb.get(it) * 32767f).coerceIn(-32768f, 32767f).toInt().toShort() }
                            } else {
                                val sb = b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                                ShortArray(sb.remaining()).also { sb.get(it) }
                            }
                            val st = ps.obrabotat(pcm, pcm.size / kan)
                            if (st.isNotEmpty() && !deka.dopisat(v, st, st.size / 2)) {
                                dec.releaseOutputBuffer(o, false)
                                deka.zakonchit(v)                          // не влез (длиннее, чем обещал файл) — сколько есть
                                deka.ritm(v)
                                return null
                            }
                        }
                        dec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                deka.zakonchit(v)
                deka.ritm(v)                                               // 2.8.24: темп и доли — для «СВЕСТИ»
                return null
            } finally {
                try { dec.stop() } catch (e: Exception) { }
                dec.release()
            }
        } finally { ex.release() }
    }
}
