package com.questclaude.bridge

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Галерея «Фильмы/Plus» для страницы клипов (2.7.0) — через MediaStore, только чтение.
 * Свои клипы (камера, KlipMp4) мост видит без разрешений; клипы Моста 3 — чужие файлы: Android 13+
 * показывает их только с «Видео» (READ_MEDIA_VIDEO; до 13 — READ_EXTERNAL_STORAGE). Без разрешения
 * страница покажет клипы камеры и скажет, как открыть игру. Путь к файлу не нужен: файл открывается
 * по номеру (content://…/video/<id>), а номер — только из списка этой папки.
 * 2.8.20: и снимки моста (Snimok) из «Изображения/Plus» — свои файлы, разрешений не нужно; номера MediaStore общие на
 * видео и картинки, путаницы нет.
 */
class KlipyGalereya(ctx: Context) : KlipyStranica.Galereya {
    private val ctx = ctx.applicationContext
    private val dlitKesh = ConcurrentHashMap<Long, Long>()

    override val vidnoVse: Boolean get() = ctx.checkSelfPermission(RAZRESHENIE) == PackageManager.PERMISSION_GRANTED

    override fun spisok(): List<KlipyStranica.Klip> {
        val m = MediaStore.Video.Media._ID
        val kolonki = arrayOf(m, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.Video.VideoColumns.DURATION, MediaStore.MediaColumns.SIZE)
        // RELATIVE_PATH хранится со слешем на конце; вложенные папки — не наши
        val gde = "(${MediaStore.MediaColumns.RELATIVE_PATH}=? OR ${MediaStore.MediaColumns.RELATIVE_PATH}=?) AND " +
            "${MediaStore.MediaColumns.IS_PENDING}=0"
        val out = ArrayList<KlipyStranica.Klip>()
        ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, kolonki, gde,
            arrayOf(KlipMp4.PAPKA + "/", KlipMp4.PAPKA), "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val imya = c.getString(1) ?: "klip.mp4"
                val dlit = c.getLong(3).takeIf { it > 0 } ?: dlitKesh.getOrPut(id) { dlitelnost(id) }
                out += KlipyStranica.Klip(id, imya, c.getLong(2) * 1000L, dlit, c.getLong(4))
            }
        }
        try {                                                   // 2.8.20: снимки — свои картинки, разрешений не нужно
            ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE), gde,
                arrayOf(Snimok.PAPKA + "/", Snimok.PAPKA), "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) out += KlipyStranica.Klip(c.getLong(0), c.getString(1) ?: "snimok.jpg",
                    c.getLong(2) * 1000L, 0L, c.getLong(3), foto = true)
            }
        } catch (e: Exception) { }
        // 2.8.21: записи DJ-пульта — свои файлы; 2.8.28: новые в «Загрузки/Plus-miksy», старые — «Музыка/Plus»
        val miksyBylo = HashSet<String>()                        // копия старой записи в новой папке — одна
        for (papka in listOf(DjZapis.PAPKA, DjZapis.PAPKA_STARAYA)) try {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
                MediaStore.Audio.AudioColumns.DURATION), gde,
                arrayOf("$papka/", papka), "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) if (miksyBylo.add(c.getString(1) ?: "")) out += KlipyStranica.Klip(c.getLong(0),
                    c.getString(1) ?: "miks.m4a", c.getLong(2) * 1000L, c.getLong(4), c.getLong(3), audio = true)
            }
        } catch (e: Exception) { }
        // 2.8.32 (Александр 15.12: «чтобы треки тоже были в клипах — быстро скачать на телефон»): свои треки Плюса из
        // «Музыка/Plus-treki» — plus-… (собрал сам, студия, дирижёр); чужие стемы (plus-stem-…) и свободные треки — нет
        try {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
                MediaStore.Audio.AudioColumns.DURATION), "$gde AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE 'plus-%' AND " +
                    "${MediaStore.MediaColumns.DISPLAY_NAME} NOT LIKE 'plus-stem-%'",
                arrayOf(DekaTreki.PAPKA + "/", DekaTreki.PAPKA), "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) out += KlipyStranica.Klip(c.getLong(0), c.getString(1) ?: "plus-trek.mp3",
                    c.getLong(2) * 1000L, c.getLong(4), c.getLong(3), audio = true)
            }
        } catch (e: Exception) { }
        return out
    }

    private fun uri(id: Long, foto: Boolean = false, audio: Boolean = false) = ContentUris.withAppendedId(when {
        foto -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        audio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI }, id)

    override fun otkryt(k: KlipyStranica.Klip): KlipyStranica.Fayl? {
        val pfd = ctx.contentResolver.openFileDescriptor(uri(k.id, k.foto, k.audio), "r") ?: return null
        return object : KlipyStranica.Fayl {
            override val dlina: Long = pfd.statSize.takeIf { it >= 0 } ?: k.bait
            override fun s(ot: Long): InputStream {
                // свой поток на каждый ответ, общий дескриптор закрывается вместе с Fayl
                val f = ParcelFileDescriptor.AutoCloseInputStream(pfd.dup())
                f.channel.position(ot)
                return f
            }
            override fun close() { try { pfd.close() } catch (e: Exception) { } }
        }
    }

    /** Кадр: миниатюра MediaStore (Android сам её кэширует), нет — кадр на 1-й секунде; JPEG 480 px. */
    override fun prevyu(k: KlipyStranica.Klip): ByteArray? {
        if (k.audio) return null                                // у записи кадра нет — на странице «♪»
        val bmp = try {
            ctx.contentResolver.loadThumbnail(uri(k.id, k.foto), Size(480, 270), null)
        } catch (e: Exception) {
            if (k.foto) return null                             // снимок без миниатюры — страница покажет пустой кадр
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uri(k.id))
                r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { b ->
                    if (b.width <= 480) b else Bitmap.createScaledBitmap(b, 480, maxOf(1, b.height * 480 / b.width), true).also { b.recycle() }
                }
            } catch (x: Exception) { null } finally { try { r.release() } catch (x: Exception) { } }
        } ?: return null
        return ByteArrayOutputStream().use { o ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 80, o)
            bmp.recycle()
            o.toByteArray()
        }
    }

    /** Длительность из самого файла — если галерея ещё не знает (0). */
    private fun dlitelnost(id: Long): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri(id))
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) { 0L } finally { try { r.release() } catch (e: Exception) { } }
    }

    companion object {
        /** Чтение чужих видео в галерее: Android 13+ — «Видео», раньше — «Файлы». */
        val RAZRESHENIE: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
            else Manifest.permission.READ_EXTERNAL_STORAGE
    }
}
