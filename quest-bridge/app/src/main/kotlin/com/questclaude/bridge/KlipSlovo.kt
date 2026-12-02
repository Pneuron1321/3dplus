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
 * 2.8.20 (01.12: калибровка «кс-кс-кс» — клипы сохранялись прямо во время записи): проба — на N минут уши ловят команду
 * клипа как обычно, но вместо клипа — сигнал «услышал бы» (KLIP_PROBA) и счёт; сама кончается, файл не пишется.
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
    /** 2.8.20: проба до этого мига (мс, часы шлема); сколько раз уши услышали бы клип за последнюю пробу. */
    @Volatile var probaDoMs = 0L; private set
    @Volatile var probaSchet = 0; private set

    /**
     * 2.8.26 (файл Плюса 02.12: «кс-кс-кс» ловится ~50 % — «скс» 0,56, «кс» 0,53, «кс кс» 0,75/0,66; Александр: считать
     * ВСЕ варианты, что уши услышали): [porog] — уверенность слов клипа (−1 — как у ушей, 0,75); [vse] — любые 2+ слова
     * «кс»/«скс» от порога за 6 с (и в разных итогах), одно «скс» от порога — тоже; одно «кс» — нет. По умолчанию — как
     * было (правило 30.11: похожее на команду — только после проверки его живым голосом: `efir klip proba`).
     */
    @Volatile var porog = -1.0; private set
    @Volatile var vse = false; private set
    private val nakop = java.util.ArrayDeque<LongArray>()

    fun porogIli(umolch: Double) = if (porog > 0) porog else umolch

    /** Слова клипа из разных итогов: [k] уверенных сейчас; набралось 2 за [NAKOP_MS] — клип (и счёт заново). */
    @Synchronized fun nakopit(k: Int, now: Long): Boolean {
        while (nakop.isNotEmpty() && now - nakop.first()[0] > NAKOP_MS) nakop.removeFirst()
        nakop.addLast(longArrayOf(now, k.toLong()))
        if (nakop.sumOf { it[1] } >= 2) { nakop.clear(); return true }
        return false
    }

    /** porog=0.5 | net (как у ушей); varianty=vse|strogo. true — поменялось. */
    fun postavitPorog(p: String?, v: String?): Boolean {
        var izm = false
        p?.trim()?.lowercase()?.let { x ->
            val n = if (x in setOf("net", "umolch", "0", "-1")) -1.0 else x.replace(',', '.').toDoubleOrNull()?.coerceIn(0.3, 0.95) ?: return@let
            if (n != porog) { porog = n; izm = true }
        }
        v?.trim()?.lowercase()?.let { x ->
            val n = when (x) { "vse", "все", "1" -> true; "strogo", "строго", "0" -> false; else -> return@let }
            if (n != vse) { vse = n; izm = true }
        }
        if (izm) zapisat()
        return izm
    }

    const val NAKOP_MS = 6000L

    fun zagruzit(d: File) {
        dir = d
        val p = try { File(d, FAJL).readText().trim().split(' ') } catch (e: Exception) { emptyList() }
        p.getOrNull(0)?.takeIf { it in PO_KRUGU }?.let { slovo = it }
        primanki = p.getOrNull(1) != "0"
        p.firstOrNull { it.startsWith("p=") }?.removePrefix("p=")?.toDoubleOrNull()?.let { porog = it }
        vse = p.any { it == "v=vse" }
        versiya++
    }

    private fun zapisat() {
        versiya++
        dir?.let { try { File(it, FAJL).writeText(slovo + (if (primanki) "" else " 0") +
            (if (porog > 0) " p=$porog" else "") + (if (vse) " v=vse" else "")) } catch (e: Exception) { } }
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

    /** Проба идёт? */
    fun proba(now: Long = System.currentTimeMillis()) = now < probaDoMs

    /** Проба на min минут (1–60); 0 или меньше — кончить сейчас. true — поменялось. Новая проба — счёт с нуля. */
    fun postavitProbu(min: Double?, now: Long = System.currentTimeMillis()): Boolean {
        if (min == null || min.isNaN()) return false
        if (min <= 0) { val b = proba(now); probaDoMs = 0; return b }
        if (!proba(now)) probaSchet = 0
        probaDoMs = now + (min.coerceIn(1.0, 60.0) * 60_000).toLong()
        return true
    }

    /** Уши услышали бы клип во время пробы. */
    fun probaUslyshal() { probaSchet++ }

    fun json(now: Long = System.currentTimeMillis()): String {
        val p = if (proba(now) || probaSchet > 0)
            ",\"proba\":{\"sek\":${if (proba(now)) (probaDoMs - now + 999) / 1000 else 0},\"slyshal\":$probaSchet}" else ""
        return "{\"slovo\":\"$slovo\",\"fraza\":\"${fraza()}\",\"primanki\":$primanki,\"porog\":${if (porog > 0) porog.toString() else "null"}," +
            "\"varianty\":\"${if (vse) "vse" else "strogo"}\"$p}"
    }

    /** Для тестов: как при первом запуске. */
    internal fun zanovo() { slovo = OBA; primanki = true; dir = null; probaDoMs = 0; probaSchet = 0; porog = -1.0; vse = false; nakop.clear(); versiya++ }
}
