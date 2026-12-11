package com.questclaude.bridge

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * «СОБРАТЬ ПЕТЛЮ» (2.8.22): копия проекта рендерится тем же кодом студии ([Studiya.rendrovat]) в память и кодируется
 * в AAC 192 кбит/с → «Музыка/Plus-treki/plus-studiya-ВРЕМЯ.m4a» — сразу в списке треков дек. Живая студия при этом
 * играет дальше (рендер — в своей копии). Паспорт трека (что из чего сделано, титры) — рядом, в files/studiya/pasporta
 * и в ответе (шлем кладёт к себе: `studiya pasport`). Длина: круг цепочки × столько раз, чтобы вышло ≥ [MIN_SEK]
 * (не больше [MAKS_SEK]); «petlya» — без хвоста (крутить по кругу без шва), иначе — дозвучать 2 с в конце.
 */
object StudiyaSborka {
    const val PAPKA = "Music/Plus-treki"
    const val MIN_SEK = 60
    const val MAKS_SEK = 240
    const val KBPS = 192
    @Volatile var idet = false; private set
    @Volatile var posledniy = ""; private set

    /** Сколько кругов, чтобы трек вышел ≥ MIN_SEK и ≤ MAKS_SEK. */
    fun krugov(krugSek: Double, prosili: Int?): Int {
        val maks = maxOf(1, (MAKS_SEK / krugSek).toInt())
        return (prosili ?: Math.ceil(MIN_SEK / krugSek).toInt()).coerceIn(1, maks)
    }

    @Synchronized fun sobrat(ctx: Context, zhivaya: Studiya, prosili: Int?, petlya: Boolean): String {
        idet = true
        try {
            val p = StudiyaProekt(); p.izJson(zhivaya.proekt.json())
            val s = Studiya(zhivaya.zvuki, p)
            val krugSek = p.shagOtschetov() * StudiyaProekt.SHAGOV * p.cepochka().size / Dsp.RATE
            val k = krugov(krugSek, prosili)
            val st = s.rendrovat(k, true, if (petlya) 0f else 2f)
            val imya = "plus-studiya-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".m4a"
            zapisat(ctx, imya, st)
            val sek = st.size / 2.0 / Dsp.RATE
            val pas = s.pasport(imya, sek, k)
            try { File(ctx.filesDir, "studiya/pasporta").apply { mkdirs() }.resolve(imya.removeSuffix(".m4a") + ".json").writeText(pas) } catch (e: Exception) { }
            posledniy = imya
            Pamyat.zapis("Студия: собран $imya (${String.format(Locale.ROOT, "%.0f", sek)} с, ${p.bpm} BPM, ${p.ladImya()})")
            return "{\"ok\":true,\"imya\":${FrameServer.json(imya)},\"papka\":\"$PAPKA\",\"sek\":${String.format(Locale.ROOT, "%.1f", sek)}," +
                "\"krugov\":$k,\"pasport\":$pas}"
        } catch (e: Exception) {
            return "{\"ok\":false,\"oshibka\":${FrameServer.json("не собрал: ${e.message ?: e.javaClass.simpleName}")}}"
        } finally { idet = false }
    }

    /** Стерео float (L R…) → AAC в MediaStore (Music/Plus-treki). */
    private fun zapisat(ctx: Context, imya: String, st: FloatArray) {
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, imya)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, PAPKA)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw IllegalStateException("галерея не дала создать файл")
        var ok = false
        try {
            r.openFileDescriptor(uri, "rw")!!.use { fd ->
                val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                enc.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Dsp.RATE, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, KBPS * 1000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, KUSOK * 4 * 2)
                }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                enc.start()
                val mux = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val info = MediaCodec.BufferInfo()
                var dorozhka = -1
                val kadrov = st.size / 2
                var o = 0
                var konecPoslan = false
                val bajty = ByteArray(KUSOK * 4)
                while (true) {
                    if (!konecPoslan) {
                        val i = enc.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val b = enc.getInputBuffer(i)!!
                            b.clear()
                            val pts = o * 1_000_000L / Dsp.RATE
                            if (o >= kadrov) { enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); konecPoslan = true }
                            else {
                                val n = minOf(KUSOK, kadrov - o)
                                for (j in 0 until n * 2) {
                                    val v = (st[2 * o + j].coerceIn(-1f, 1f) * 32767f).toInt()
                                    bajty[2 * j] = (v and 0xff).toByte(); bajty[2 * j + 1] = (v shr 8).toByte()
                                }
                                b.put(bajty, 0, n * 4)
                                enc.queueInputBuffer(i, 0, n * 4, pts, 0)
                                o += n
                            }
                        }
                    }
                    val j = enc.dequeueOutputBuffer(info, 10_000)
                    if (j == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { dorozhka = mux.addTrack(enc.outputFormat); mux.start() }
                    else if (j >= 0) {
                        val b = enc.getOutputBuffer(j)
                        if (b != null && info.size > 0 && dorozhka >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            b.position(info.offset); b.limit(info.offset + info.size)
                            mux.writeSampleData(dorozhka, b, info)
                        }
                        enc.releaseOutputBuffer(j, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                try { mux.stop() } catch (e: Exception) { }
                mux.release(); enc.stop(); enc.release()
            }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            ok = true
        } finally {
            if (!ok) try { r.delete(uri, null, null) } catch (e: Exception) { }
        }
    }

    private const val KUSOK = 2048
}
