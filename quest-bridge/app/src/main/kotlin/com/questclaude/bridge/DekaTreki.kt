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
        return out
    }

    fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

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
        else -> null
    }
}
