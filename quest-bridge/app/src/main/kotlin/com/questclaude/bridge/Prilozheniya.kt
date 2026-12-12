package com.questclaude.bridge

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Приложения через мост (2.8.29, Александр 08.12: «сделай так, чтобы ты мог поставить себе в мосту… открыть такие
 * приложения»; повод — CSVR 1.0.6 в «Загрузках», Плюс сам поставить не мог). Плюс (`prilozhenie …` в шлеме) присылает
 * APK телом запроса (мост сам «Загрузки» читать не может) — мост кладёт его в свою папку и открывает системный
 * установщик Quest: ставит только Александр кнопкой «Установить». Открыть, список, удалить (через окно Quest — тоже только
 * по его кнопке). Всё — только с этого шлема: FrameServer слушает 127.0.0.1. Обычная JVM — ZapisPrilozheniyaTest, FrameServerTest.
 */
object Prilozheniya {
    const val MAKS_BAJT = 1_500_000_000L
    const val AVTORITET = "com.questclaude.bridge2.tt.apk"

    /** Имя файла APK — безопасное (буквы, цифры, «.-_»), с «.apk»; null — не годится. */
    fun imyaApk(s: String?): String? {
        val t = (s ?: "").substringAfterLast('/').trim().replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        if (t.isEmpty() || t.startsWith(".")) return null
        return if (t.lowercase().endsWith(".apk")) t else null
    }

    /** 2.8.30: перед новым APK — прежние прочь (было: каждый оставался в кэше моста, до 1,5 ГБ штука). Ответ — сколько убрал. */
    fun ochistit(papka: File, krome: String): Int =
        (papka.listFiles() ?: emptyArray()).count { it.isFile && it.name != krome && it.name.lowercase().endsWith(".apk") && it.delete() }

    /** Папка APK моста (кэш: Android сам чистит, если места мало). */
    fun papka(ctx: Context) = File(ctx.cacheDir, "apk").apply { mkdirs() }

    /** APK лёг в папку — показать системный установщик. Ответ — JSON. */
    fun postavit(ctx: Context, f: File): String {
        val pm = ctx.packageManager
        val info = try { pm.getPackageArchiveInfo(f.path, 0) } catch (e: Exception) { null }
            ?: return oshibka("это не APK (Android не прочитал пакет) — ничего не ставлю")
        val paket = info.packageName
        val versiya = info.versionName.orEmpty()
        val bylo = try { pm.getPackageInfo(paket, 0).versionName.orEmpty() } catch (e: Exception) { null }
        if (android.os.Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls())
            Pamyat.zapis("приложения: мосту ещё не разрешена установка — Quest спросит сам")
        val uri = Uri.parse("content://$AVTORITET/${f.name}")
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(i)
            Pamyat.zapis("приложения: установщик открыт для ${f.name} ($paket $versiya)")
            "{\"ok\":true,\"paket\":${FrameServer.json(paket)},\"versiya\":${FrameServer.json(versiya)}," +
                "\"bylo\":${bylo?.let { FrameServer.json(it) } ?: "null"},\"mb\":${f.length() / 1_048_576}," +
                "\"soobshchenie\":${FrameServer.json("окно установки открыто — нажми «Установить»" +
                    (if (bylo != null) " (сейчас стоит $bylo — обновится)" else ""))}}"
        } catch (e: Exception) { oshibka("установщик не открылся: ${e.message}") }
    }

    /** Что можно запустить: имя, пакет, версия (2D и VR, без системного мусора без значка). */
    fun spisok(ctx: Context): String {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN)
        val vse = try { pm.queryIntentActivities(i, 0) } catch (e: Exception) { emptyList() }
        val bylo = HashSet<String>()
        val out = ArrayList<String>()
        for (r in vse) {
            val p = r.activityInfo?.packageName ?: continue
            if (!bylo.add(p) || pm.getLaunchIntentForPackage(p) == null) continue
            val imya = try { r.loadLabel(pm).toString() } catch (e: Exception) { p }
            val v = try { pm.getPackageInfo(p, 0).versionName.orEmpty() } catch (e: Exception) { "" }
            out += "{\"imya\":${FrameServer.json(imya)},\"paket\":${FrameServer.json(p)},\"versiya\":${FrameServer.json(v)}}"
        }
        return "{\"ok\":true,\"vsego\":${out.size},\"prilozheniya\":[${out.sortedBy { it.lowercase() }.joinToString(",")}]}"
    }

    /** Открыть по пакету или по имени (как в списке). */
    fun otkryt(ctx: Context, chto: String): String {
        val p = najti(ctx, chto) ?: return oshibka("не нашёл приложение «$chto» (список — prilozhenie spisok)")
        val i = ctx.packageManager.getLaunchIntentForPackage(p) ?: return oshibka("у «$p» нет окна для запуска")
        return try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "{\"ok\":true,\"paket\":${FrameServer.json(p)},\"soobshchenie\":\"открываю\"}" }
            catch (e: Exception) { oshibka("не открылось: ${e.message}") }
    }

    /** Удалить — только системным окном Quest (Александр жмёт «ОК»). */
    fun udalit(ctx: Context, chto: String): String {
        val p = najti(ctx, chto) ?: return oshibka("не нашёл приложение «$chto»")
        if (p == ctx.packageName) return oshibka("сам себя мост не удаляет")
        return try {
            ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$p")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "{\"ok\":true,\"paket\":${FrameServer.json(p)},\"soobshchenie\":\"окно удаления открыто — решает Александр\"}"
        } catch (e: Exception) { oshibka("окно удаления не открылось: ${e.message}") }
    }

    private fun najti(ctx: Context, chto: String): String? {
        val pm = ctx.packageManager
        if (chto.contains('.') && try { pm.getPackageInfo(chto, 0); true } catch (e: Exception) { false }) return chto
        val vse = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN), 0)
        val kand = vse.mapNotNull { r -> r.activityInfo?.packageName?.let { it to (try { r.loadLabel(pm).toString() } catch (e: Exception) { it }) } }.distinct()
        return DekaTreki.nayti(kand, chto) { it.second }.firstOrNull()?.first
            ?: DekaTreki.nayti(kand, chto) { it.first }.firstOrNull()?.first
    }

    fun oshibka(t: String) = "{\"ok\":false,\"oshibka\":${FrameServer.json(t)}}"
}

/** Отдаёт системному установщику APK из папки моста — только чтение, только по разовому разрешению (grantUriPermissions). */
class ApkProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/vnd.android.package-archive"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val imya = Prilozheniya.imyaApk(uri.lastPathSegment) ?: throw java.io.FileNotFoundException("не APK")
        val f = File(Prilozheniya.papka(ctx), imya)
        if (!f.isFile) throw java.io.FileNotFoundException(imya)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
