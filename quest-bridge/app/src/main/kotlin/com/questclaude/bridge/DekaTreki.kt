package com.questclaude.bridge

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import java.util.Locale

/**
 * Треки для дек (2.8.24): «Музыка/Plus-treki» (кладёт `deki sinhron`, там же петли студии) и записи пульта «Музыка/Plus».
 * Окно пульта показывает их списком; Плюс (Александр 02.12: «ты поставь, не я — на деку Б») ставит трек по имени
 * через /deki?deka=b&trek=… Поиск по имени — [nayti] (обычная JVM — DekaTrekiTest).
 */
object DekaTreki {
    class T(val id: Long, val imya: String, val papka: String, val dlitMs: Long)

    /** Все треки дек по имени; null — мосту не разрешена «Музыка» (разрешение спрашивает окно пульта). */
    fun spisok(ctx: Context): List<T>? {
        if (ctx.checkSelfPermission(RAZRESHENIE) != PackageManager.PERMISSION_GRANTED) return null
        val out = ArrayList<T>()
        try {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.Audio.AudioColumns.DURATION),
                "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?,?,?) AND ${MediaStore.MediaColumns.IS_PENDING}=0",   // 2.8.28: + «Загрузки/Plus-miksy»
                arrayOf(PAPKA + "/", DjZapis.PAPKA + "/", DjZapis.PAPKA_STARAYA + "/"), "${MediaStore.MediaColumns.DISPLAY_NAME} COLLATE NOCASE")?.use { c ->
                val zapisiBylo = HashSet<String>()                  // 2.8.28: запись и её копия в «Загрузках» — одной строкой
                while (c.moveToNext()) {
                    val imya = (c.getString(1) ?: continue).substringBeforeLast('.')
                    val papka = if ((c.getString(2) ?: "").startsWith(PAPKA)) DjPult.PAPKA_TREKOV else ZAPISI
                    if (papka == ZAPISI && !zapisiBylo.add(imya)) continue
                    out += T(c.getLong(0), imya, papka, c.getLong(3))
                }
            }
        } catch (e: Exception) { }
        out += video(ctx)
        return out
    }

    /**
     * 2.8.29 (Александр 09.12: «видео на деки — пока только звук, в микс, как остальные деки; из папок, куда сохраняются
     * видео со шлема — и наши, и если в шлеме нажимаю записать»): клипы моста и Моста 3 («Фильмы/Plus») и записи Quest
     * («Oculus/VideoShots»), новые сверху. Деке — только звук из файла (MediaExtractor берёт звуковую дорожку). Без
     * разрешения «Видео» — только наши клипы (свои файлы мост видит и так).
     */
    fun video(ctx: Context): List<T> {
        val out = ArrayList<T>()
        try {
            ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.Video.VideoColumns.DURATION),
                "(${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?) AND ${MediaStore.MediaColumns.IS_PENDING}=0",
                arrayOf("$VIDEO_PLUS/%", "$VIDEO_QUEST/%"), "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < VIDEO_MAKS) {
                    val imya = (c.getString(1) ?: continue).substringBeforeLast('.')
                    val dl = c.getLong(3)
                    if (dl > DekaZvuk.MAKS_SEK * 1000L) continue                 // длиннее 12 мин — на деку не помещаю
                    out += T(c.getLong(0) + VIDEO, imya, VIDEO_PAPKA, dl)
                }
            }
        } catch (e: Exception) { }
        return out
    }

    /** Трек деки: звук — Audio, видео (id + [VIDEO]) — Video (деке нужен только его звук). */
    fun uri(id: Long): Uri = if (id >= VIDEO) ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id - VIDEO)
        else ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    /** 2.8.29: метка видео в номере трека (id MediaStore много меньше). */
    const val VIDEO = 1L shl 40
    const val VIDEO_PAPKA = "Видео шлема"
    const val VIDEO_PLUS = "Movies/Plus"
    const val VIDEO_QUEST = "Oculus/VideoShots"
    const val VIDEO_MAKS = 200
    val RAZRESHENIE_VIDEO: String get() = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_VIDEO
        else android.Manifest.permission.READ_EXTERNAL_STORAGE

    const val ZAPISI = "Записи пульта"
    /** Где треки для дек (кладёт `deki sinhron` из /root/muzyka) и разрешение их читать (файлы Termux — чужие). */
    const val PAPKA = "Music/Plus-treki"
    val RAZRESHENIE: String get() = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
        else android.Manifest.permission.READ_EXTERNAL_STORAGE

    /**
     * Трек по словам Плюса: точное имя → начало имени → все слова внутри имени (без регистра, «_-.» = пробел).
     * Ответ — лучшие по первому сработавшему правилу (один — ставим; несколько — Плюс уточнит; ноль — нет такого).
     */
    fun <X> nayti(sp: List<X>, slova: String, imya: (X) -> String): List<X> {
        val q = norm(slova)
        if (q.isEmpty()) return emptyList()
        sp.filter { norm(imya(it)) == q }.let { if (it.isNotEmpty()) return it }
        sp.filter { norm(imya(it)).startsWith(q) }.let { if (it.isNotEmpty()) return it }
        val sl = q.split(' ').filter { it.isNotEmpty() }
        return sp.filter { x -> val n = norm(imya(x)); sl.all { n.contains(it) } }
    }

    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace('ё', 'е').replace(Regex("[_\\-.,!?'\"«»()\\[\\]]+"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /** Дека по слову: a/а/1-я — A; b/б/в/би/бэ/2-я — B (распознавание путает «б» и «в»); null — не дека. */
    fun nomerDeki(s: String?): Int? = when (s?.trim()?.lowercase(Locale.ROOT)) {
        "a", "а", "1", "эй" -> 0
        "b", "б", "в", "би", "бэ", "2" -> 1
        "c", "с", "си", "це", "3" -> 2                                       // 2.8.29: четыре деки
        "d", "д", "ди", "дэ", "4" -> 3
        else -> null
    }
}
