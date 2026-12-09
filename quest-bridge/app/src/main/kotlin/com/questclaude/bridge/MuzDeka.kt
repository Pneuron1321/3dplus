package com.questclaude.bridge

/**
 * «Музыка = дека A» (2.8.29, Александр 08.12, 02:00: «в музыке есть кнопка „Играть“ — она не связана с тем, что
 * проигрывается в диджейском пульте. Хочу, чтобы было связано: play означает play на первой деке»; 09.12: «одобряю»).
 * Раньше фоновую музыку играл отдельный плеер muzyka в Ubuntu (резал треки ffmpeg и слал мосту) — два плеера спорили, а
 * ▶/⏸ ждал ответа плеера секундами. Теперь музыка — это дека A: шторка «МУЗЫКА», МИКШЕР, ДЕКИ и Плюс (`muzyka …`) жмут
 * одно и то же. Здесь — очередь (плейлист каталога muzyka → треки на деках по имени), следующий/предыдущий, скорость.
 * Звук, загрузка и плашка — Fon. Обычная JVM — MuzDekaTest.
 */
object MuzDeka {
    /** Очередь: треки плейлиста [pl] по каталогу (его порядок), какие есть на деках; "" или нет каталога — все треки дек. */
    fun ochered(kat: MuzKatalog?, pl: String, naDekah: List<String>): List<String> {
        if (pl.isEmpty() || kat == null || pl !in kat.pleylisty) return naDekah
        val est = naDekah.associateBy { DekaTreki.norm(it) }
        return kat.vPapke(pl).mapNotNull { est[DekaTreki.norm(it.imya)] }.distinct()
    }

    private fun gde(o: List<String>, tek: String): Int { val n = DekaTreki.norm(tek); return o.indexOfFirst { DekaTreki.norm(it) == n } }

    /** Следующий после [tek] по кругу; [tek] не в очереди — первый; очередь пуста — null. */
    fun sleduyushchiy(o: List<String>, tek: String): String? = if (o.isEmpty()) null else o[(gde(o, tek) + 1).mod(o.size)]

    /** Предыдущий перед [tek] по кругу; [tek] не в очереди — первый. */
    fun predydushchiy(o: List<String>, tek: String): String? {
        if (o.isEmpty()) return null
        val i = gde(o, tek)
        return if (i < 0) o[0] else o[(i - 1).mod(o.size)]
    }

    /** Скорость музыки: «+» / «−» — на 5 %, «1» — обычная, число — так; 0,5–2× (как было у muzyka). null — не понял. */
    fun skorost(sejchas: Double, a: String): Double? = when (a.trim()) {
        "+" -> sejchas + 0.05
        "-", "−" -> sejchas - 0.05
        else -> a.trim().replace(',', '.').removeSuffix("x").removeSuffix("×").toDoubleOrNull()
    }?.coerceIn(SK_MIN, SK_MAKS)

    const val SK_MIN = 0.5
    const val SK_MAKS = 2.0
}
