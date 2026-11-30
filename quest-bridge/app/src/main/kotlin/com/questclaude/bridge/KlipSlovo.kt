package com.questclaude.bridge

import java.io.File

/**
 * Каким словом звать клип (2.8.17, Александр 26.11: кнопка переключения слова клипа; 2.8.19, 30.11: «клип по двум
 * командам — в сам мост»):
 *  - oba (по умолчанию, 2.8.19) — и «кс-кс-кс» (правило Triggers.seriya), и «клип клип» (Triggers.povtor);
 *  - sks — только «кс-кс-кс»;  - klip — только «клип клип клип» (слов «кс-кс-кс» и их приманок нет в грамматике).
 * Клип слышен и внутри фразы после «плюс плюс» (EarService).
 * primanki — приманки правила «кс-кс-кс» («скажи», «скорее»…): без них «скс» дают обычные слова. 29.11 его «кс-кс-кс»
 * уши слышали как «сикс сокс» — эти две приманки (и «сакс», «скай») убраны в 2.8.19. Если оставшиеся начнут перебивать —
 * выключить без сборки (/ear/klip?primanki=0, `efir klip primanki vykl`).
 * versiya растёт при каждой перемене — уши сами пересобирают грамматику.
 * Кнопка — в шторке «🎬 КЛИПЫ», /ear/klip?slovo=oba|sks|klip, у Плюса `efir klip slovo oba|sks|klip`.
 * Файл klip-slovo-2: «oba|sks|klip», вторым словом «0» — приманки выключены (2.8.17–2.8.18 писали klip-slovo — его не
 * читаем: там «sks 0» значило только «кс-кс-кс» и выключенные старые приманки). Обычная JVM — KlipSlovoTest.
 */
object KlipSlovo {
    const val OBA = "oba"
    const val SKS = "sks"
    const val KLIP = "klip"
    const val FAJL = "klip-slovo-2"
    private val PO_KRUGU = listOf(OBA, SKS, KLIP)
    @Volatile var slovo = OBA; private set
    @Volatile var primanki = true; private set
    @Volatile var versiya = 0; private set
    @Volatile private var dir: File? = null

    fun zagruzit(d: File) {
        dir = d
        val p = try { File(d, FAJL).readText().trim().split(' ') } catch (e: Exception) { emptyList() }
        p.getOrNull(0)?.takeIf { it in PO_KRUGU }?.let { slovo = it }
        primanki = p.getOrNull(1) != "0"
        versiya++
    }

    private fun zapisat() {
        versiya++
        dir?.let { try { File(it, FAJL).writeText(slovo + if (primanki) "" else " 0") } catch (e: Exception) { } }
    }

    /** oba | sks | klip (и «оба», «кс-кс-кс», «клип»); true — поменялось. */
    fun postavit(s: String?): Boolean {
        val n = when (s?.trim()?.lowercase()) {
            "oba", "оба", "obe", "обе" -> OBA
            "sks", "скскс", "кс-кс-кс", "кс" -> SKS
            "klip", "клип" -> KLIP
            else -> return false
        }
        if (n == slovo) return false
        slovo = n
        zapisat()
        return true
    }

    /** Приманки правила «кс-кс-кс»: 1|0|vkl|vykl; true — поменялось. */
    fun postavitPrimanki(v: String?): Boolean {
        val n = when (v?.trim()?.lowercase()) { "1", "vkl", "da", "true" -> true; "0", "vykl", "net", "false" -> false; else -> return false }
        if (n == primanki) return false
        primanki = n
        zapisat()
        return true
    }

    /** Кнопка: оба → только «кс-кс-кс» → только «клип клип клип» → оба. */
    fun pereklyuchit() = postavit(sleduyushchee())

    fun sleduyushchee(s: String = slovo) = PO_KRUGU[(PO_KRUGU.indexOf(s) + 1) % PO_KRUGU.size]

    /** «кс-кс-кс» слушаем? */
    fun ks(s: String = slovo) = s != KLIP

    /** «клип клип» слушаем? */
    fun klip(s: String = slovo) = s != SKS

    /** Что сказать, чтобы сохранить клип. */
    fun fraza(s: String = slovo) = when (s) { SKS -> "кс-кс-кс"; KLIP -> "клип клип клип"; else -> "кс-кс-кс или клип клип" }

    /** Коротко — для кнопок. */
    fun korotko(s: String = slovo) = when (s) { SKS -> "«кс-кс-кс»"; KLIP -> "«клип» ×3"; else -> "«кс-кс-кс» + «клип»" }

    /** Это действие ушей сейчас — клип? «клип клип» — без режима sks, «кс-кс-кс» — без режима klip. */
    fun beret(action: String) = when (action) {
        "klip" -> klip()
        Triggers.SKS -> ks()
        else -> true
    }

    fun json() = "{\"slovo\":\"$slovo\",\"fraza\":\"${fraza()}\",\"primanki\":$primanki}"

    /** Для тестов: как при первом запуске. */
    internal fun zanovo() { slovo = OBA; primanki = true; dir = null; versiya++ }
}
