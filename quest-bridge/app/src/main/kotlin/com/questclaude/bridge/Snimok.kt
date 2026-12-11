package com.questclaude.bridge

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * «Снимок» (2.8.20, Александр 01.12: «скриншот кадра эфира по голосовой команде, а на телефоне — нажать скачать»):
 * один кадр эфира целиком — то, что видят зрители (игра, окно камеры, все плашки), в размере эфира (1920×1080) —
 * JPEG в «Изображения/Plus» (Pictures/Plus). Развилка читает кадр прямо перед кодировщиком эфира
 * (Razvilka.zakazatSnimok); без эфира — вид шлема из захвата глаз (без плашек). Слово — «снимок» целой фразой
 * (уши, Triggers.match: каждое слово уверенно), без приманок: правило 30.11 — похожие слова не ставим, пока его живой
 * голос их не проверил. После снимка (и клипа) по голосу страница клипов для айфона открывается сама на 15 минут
 * (KlipNastroyki.aifon): значок на айфоне — http://plus.local:8770/klipy (KlipyStranica.dverHtml).
 * Здесь — обычная JVM: переворот строк glReadPixels и имя файла (SnimokTest).
 */
object Snimok {
    const val PAPKA = "Pictures/Plus"
    const val NACHALO = "plus-snimok"
    const val KACHESTVO = 92
    /** Один зов — один снимок: второй итог того же «снимок» (другая модель, кусок позже) — мимо. */
    const val ODIN_ZOV_MS = 2000L
    /** Сколько ждать кадр от развилки (эфир 30 к/с — кадр через 33 мс; заминка видеокарты — до секунды). */
    const val ZHDAT_MS = 2000L

    /**
     * RGBA из glReadPixels (строки снизу вверх) → сверху вниз и непрозрачно: альфа у краёв плашек бывает меньше 255
     * (смешение пишет и её), а Bitmap считает её умноженной — JPEG без этого темнел бы по краям плашек.
     */
    fun perevernut(rgba: ByteArray, w: Int, h: Int): ByteArray {
        require(w > 0 && h > 0 && rgba.size >= w * h * 4) { "кадр ${w}×$h не сходится с ${rgba.size} байт" }
        val str = w * 4
        val out = ByteArray(w * h * 4)
        for (y in 0 until h) System.arraycopy(rgba, (h - 1 - y) * str, out, y * str, str)
        var i = 3
        while (i < out.size) { out[i] = -1; i += 4 }
        return out
    }

    /** plus-snimok-20261201-213005.jpg — по часам шлема. */
    fun imya(ms: Long, zona: TimeZone = TimeZone.getDefault()): String =
        "$NACHALO-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply { timeZone = zona }.format(Date(ms)) + ".jpg"

    /** Ответ JSON удачного снимка. */
    fun json(imya: String, w: Int, h: Int, bait: Int, otkuda: String): String =
        "{\"ok\":true,\"put\":${FrameServer.json("$PAPKA/$imya")},\"w\":$w,\"h\":$h,\"kb\":${(bait + 512) / 1024}," +
            "\"otkuda\":\"$otkuda\"}"
}
