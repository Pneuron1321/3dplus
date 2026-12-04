package com.questclaude.bridge

import java.io.File

/**
 * Что сохраняет «клип клип клип» (2.8.13, Александр 24.11: «клипы намного качественнее… с кнопками вкл/выкл, чтобы
 * одним нажатием вернуться к тому, что было, и обратно; по умолчанию 1 и 2 включены, камера нужна реже»):
 *  - kachestvo — клип шлема своей записью в высоком качестве: тот же кадр, что в эфире (оформление, окно камеры,
 *    Плюс), 1080p 60 к/с, H.264 High 20 Мбит/с (эфир — 6 Мбит/с, 30 к/с, и проседает с сетью). Выкл — как было:
 *    клип = копия эфира;
 *  - most3 — вместе с ним чистая игра из Моста 3 (его круг: 16 Мбит/с, 60 к/с, без оформления);
 *  - kamera — клип камеры телефона (как пришёл), по умолчанию выкл.
 * 2.8.19 (Александр 30.11): sek — длина клипа по голосу (по умолчанию 150 с; 60–300), tiho — голос не говорит, что клип
 * сохранён (сигнал остаётся, об ошибке скажет).
 * 2.8.20 (Александр 01.12: «ссылку сохранения на телефон — чтобы на телефоне нажать скачать»): aifon — после клипа или
 * снимка по голосу страница клипов для айфона открывается сама на 15 минут (значок plus.local:8770/klipy); выкл — только
 * по команде, как было. snimokOdno — снимок по одному «снимок» (по умолчанию — «снимок снимок»: одно слово уши слышат в
 * «сними маску», «с ними», «снизу» — 90 ложных из 240 в пробах голосами 01.12).
 * Файл klip-nastroyki: «kachestvo most3 kamera sek tiho aifon odno» (старые — из 3, 5, 6). Обычная JVM — KlipNastroykiTest.
 */
object KlipNastroyki {
    @Volatile var kachestvo = true; private set
    @Volatile var most3 = true; private set
    @Volatile var kamera = false; private set
    @Volatile var sek = SEK; private set
    @Volatile var tiho = false; private set
    @Volatile var aifon = true; private set
    @Volatile var snimokOdno = false; private set
    const val SEK = 150
    const val SEK_MIN = 30
    const val SEK_MAKS = 300
    /** Длины для кнопки «⏱»: 1, 2,5, 3,5, 5 мин. */
    val DLINY = listOf(60, 150, 210, 300)
    @Volatile private var dir: File? = null
    const val FAJL = "klip-nastroyki"

    fun zagruzit(d: File) {
        dir = d
        val p = try { File(d, FAJL).readText().trim().split(' ') } catch (e: Exception) { emptyList() }
        if (p.size >= 3) { kachestvo = p[0] == "1"; most3 = p[1] == "1"; kamera = p[2] == "1" }
        if (p.size >= 5) { sek = p[3].toIntOrNull()?.coerceIn(SEK_MIN, SEK_MAKS) ?: SEK; tiho = p[4] == "1" }
        if (p.size >= 6) aifon = p[5] != "0"
        if (p.size >= 7) snimokOdno = p[6] == "1"
    }

    private fun zapisat() { dir?.let { try { File(it, FAJL).writeText(stroka()) } catch (e: Exception) { } } }

    /** 2.8.19: sek= (секунды) или min= (минуты, «2.5»/«2,5»), tiho= (1|0|vkl|vykl); 2.8.20: aifon= (1|0), snimok=odno|dva. true —
     *  поменялось. Применять к записи ничего не надо: длину берёт следующий клип, тишину — следующий ответ ушей. */
    fun uprDop(q: Map<String, String>): Boolean {
        val b = listOf(sek, tiho, aifon, snimokOdno)
        val s = q["sek"]?.toIntOrNull() ?: q["min"]?.replace(',', '.')?.toDoubleOrNull()?.let { (it * 60).toInt() }
        if (s != null) sek = s.coerceIn(SEK_MIN, SEK_MAKS)
        da(q["tiho"])?.let { tiho = it }
        da(q["aifon"])?.let { aifon = it }
        when (q["snimok"]?.lowercase()) { "odno", "1", "одно" -> snimokOdno = true; "dva", "2", "два" -> snimokOdno = false }
        val izm = b != listOf(sek, tiho, aifon, snimokOdno)
        if (izm) zapisat()
        return izm
    }

    /** Кнопка «⏱»: следующая длина из DLINY. */
    fun dalsheDlina(): Int { val i = DLINY.indexOfFirst { it > sek }; uprDop(mapOf("sek" to DLINY[if (i < 0) 0 else i].toString())); return sek }

    /** Длина по-человечески: «2,5 мин», «1 мин». */
    fun dlinaSlovami(s: Int = sek) = (if (s % 60 == 0) "${s / 60}" else "%.1f".format(java.util.Locale.ROOT, s / 60.0).replace('.', ',')) + " мин"

    private fun da(v: String?): Boolean? = when (v?.lowercase()) {
        "1", "vkl", "da", "true", "on" -> true; "0", "vykl", "net", "false", "off" -> false; else -> null }

    /** kachestvo= most3= kamera= (1|0|vkl|vykl); true — что-то поменялось. */
    fun upr(q: Map<String, String>): Boolean {
        val b = listOf(kachestvo, most3, kamera)
        da(q["kachestvo"])?.let { kachestvo = it }
        da(q["most3"])?.let { most3 = it }
        da(q["kamera"])?.let { kamera = it }
        val izm = b != listOf(kachestvo, most3, kamera)
        if (izm) zapisat()
        return izm
    }

    fun postavit(kachestvo: Boolean? = null, most3: Boolean? = null, kamera: Boolean? = null): Boolean =
        upr(listOfNotNull(kachestvo?.let { "kachestvo" to (if (it) "1" else "0") }, most3?.let { "most3" to (if (it) "1" else "0") },
            kamera?.let { "kamera" to (if (it) "1" else "0") }).toMap())

    fun stroka() = listOf(kachestvo, most3, kamera).joinToString(" ") { if (it) "1" else "0" } + " $sek " + (if (tiho) "1" else "0") +
        " " + (if (aifon) "1" else "0") + " " + (if (snimokOdno) "1" else "0")

    fun json() = "\"kachestvo\":$kachestvo,\"most3\":$most3,\"kamera\":$kamera,\"sek\":$sek,\"tiho\":$tiho,\"aifon\":$aifon," +
        "\"snimok\":\"${if (snimokOdno) "odno" else "dva"}\""

    /** Для тестов: как при первом запуске. */
    internal fun zanovo() { kachestvo = true; most3 = true; kamera = false; sek = SEK; tiho = false; aifon = true; snimokOdno = false; dir = null }
}
