package com.questclaude.bridge

import java.io.File

/**
 * 2.8.37 (Александр 20.12: «клип сохраняется очень часто, случайно, когда я говорю. Я один раз запишу, как хочу
 * говорить, — пусть это будет калибровкой»). Обычная JVM — KlipKalibrovkaTest.
 *
 * Калибровка: [nachat] — до 60 с уши не сохраняют клипы и ждут, пока он ОДИН раз скажет фразу клипа; как услышали —
 * [zakonchit] сама: правило по тому, как уши её услышали —
 *  - сколько слов клипа (на одно меньше можно, если их 3+);
 *  - порог уверенности — его уверенность минус [ZAPAS];
 *  - «отдельно»: в его образцах вокруг фразы почти нет других слов и [unk] (обычная речь — сплошь [unk]) — значит
 *    и потом клип только так; посреди речи — нет. Именно этим ложные клипы отсекаются.
 * После калибровки клип зовёт только [sovpadaet]; старые правила («кс-кс-кс», «клип клип», «все варианты») молчат.
 * [sbrosit] — вернуть как было. Каждый клип запоминает слова, на которые сработал ([zhurnal]) — ложные видно.
 */
class KlipKalibrovka(private val fajl: File? = null) {
    class Obrazec(val slov: Int, val minConf: Double, val chuzhih: Int, val dlitMs: Long)
    class Pravilo(val minSlov: Int, val porog: Double, val otdelno: Boolean, val chuzhihMaks: Int, val oknoMs: Long)

    @Volatile var doMs = 0L
        private set
    private val sobrano = mutableListOf<Obrazec>()
    @Volatile var pravilo: Pravilo? = null
        private set
    private val zhurnal = ArrayDeque<String>()

    init { zagruzit() }

    fun idyot(now: Long = System.currentTimeMillis()) = now < doMs

    @Synchronized fun nachat(now: Long = System.currentTimeMillis(), sek: Int = SEK) {
        sobrano.clear()
        doMs = now + sek * 1000L
    }

    @Synchronized fun skolko() = sobrano.size

    /**
     * Итог грамматики во время калибровки. true — взят образцом (сигнал «принял»). Набралось NADO — калибровка
     * кончается сама ([gotovo] = true).
     */
    @Synchronized fun primer(words: List<Triggers.Word>, svoi: Set<String>, now: Long = System.currentTimeMillis()): Boolean {
        if (!idyot(now) || sobrano.size >= NADO) return false
        val moi = words.filter { it.word in svoi }
        if (moi.isEmpty()) return false
        val chuzhih = words.count { it.word !in svoi }
        val dlit = ((moi.last().end - moi.first().start) * 1000).toLong().coerceAtLeast(0)
        sobrano += Obrazec(moi.size, moi.minOf { it.conf }, chuzhih, dlit)
        return true
    }

    /** Зовут уши каждый кусок: набралось [NADO] или вышло время — итог словами (один раз), иначе null. */
    @Synchronized fun proverit(now: Long = System.currentTimeMillis()): String? =
        if (doMs != 0L && (now >= doMs || sobrano.size >= NADO)) zakonchit() else null

    val gotovo: Boolean get() = pravilo != null && !idyot()

    /** Конец калибровки: из 3+ образцов — правило (и в файл); меньше — как было. Ответ — что вышло, словами. */
    @Synchronized fun zakonchit(): String {
        doMs = 0L
        if (sobrano.size < MIN_OBRAZCOV) return "Калибровка клипа: фразы клипа не услышал — оставил как было."
        // 20.12 Александр: «один раз сказал фразу — и это триггер». По одному образцу — запас на живую разницу:
        // слов клипа может быть на одно меньше (если их 3+), уверенность — на ZAPAS ниже его
        val slov = sobrano.minOf { it.slov }
        val minSlov = if (slov >= 3) slov - 1 else slov
        val porog = (sobrano.minOf { it.minConf } - ZAPAS).coerceIn(0.4, 0.95)
        val chuzhihMaks = sobrano.maxOf { it.chuzhih }
        val otdelno = chuzhihMaks <= 1
        val okno = (sobrano.maxOf { it.dlitMs } * 3 / 2 + 400).coerceIn(800, 6000)
        pravilo = Pravilo(minSlov, porog, otdelno, if (otdelno) 1 else chuzhihMaks + 2, okno)
        zapisat()
        return "Калибровка клипа: запомнил твою фразу — теперь клип на $minSlov+ слова клипа, уверенность от ${"%.2f".format(java.util.Locale.ROOT, porog)}" +
            (if (otdelno) ", сказанные отдельно (посреди речи — нет)." else ".")
    }

    /** По правилу калибровки — это его фраза клипа? null — калибровки нет (действуют старые правила). */
    fun sovpadaet(words: List<Triggers.Word>, svoi: Set<String>): Boolean? {
        val p = pravilo ?: return null
        val moi = words.filter { it.word in svoi && it.conf >= p.porog }
        if (moi.size < p.minSlov) return false
        val chuzhih = words.count { it.word !in svoi } + words.count { it.word in svoi && it.conf < p.porog }
        if (chuzhih > p.chuzhihMaks) return false
        // слова клипа — подряд, не разбросаны по длинной речи
        for (i in 0..moi.size - p.minSlov) {
            if (((moi[i + p.minSlov - 1].end - moi[i].start) * 1000) <= p.oknoMs) return true
        }
        return false
    }

    @Synchronized fun sbrosit() {
        pravilo = null; doMs = 0L; sobrano.clear()
        fajl?.delete()
    }

    /** Клип сработал на эти слова — в журнал (последние 20): видно ложные. */
    @Synchronized fun zapomnitKlip(chto: String, now: Long = System.currentTimeMillis()) {
        zhurnal.addLast(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(now)) + " " + chto)
        while (zhurnal.size > 20) zhurnal.removeFirst()
    }

    @Synchronized fun json(now: Long = System.currentTimeMillis()): String {
        val p = pravilo
        val pr = if (p == null) "null" else "{\"min_slov\":${p.minSlov},\"porog\":${p.porog},\"otdelno\":${p.otdelno}," +
            "\"chuzhih_maks\":${p.chuzhihMaks},\"okno_ms\":${p.oknoMs}}"
        return "{\"idyot\":${idyot(now)},\"sobrano\":${sobrano.size},\"nado\":$NADO,\"pravilo\":$pr," +
            "\"poslednie_klipy\":[${zhurnal.joinToString(",") { FrameServer.json(it) }}]}"
    }

    private fun zapisat() {
        val p = pravilo ?: return
        try { fajl?.writeText("${p.minSlov} ${p.porog} ${p.otdelno} ${p.chuzhihMaks} ${p.oknoMs}") } catch (e: Exception) { }
    }

    private fun zagruzit() {
        val t = try { fajl?.takeIf { it.exists() }?.readText()?.trim()?.split(' ') } catch (e: Exception) { null } ?: return
        try { pravilo = Pravilo(t[0].toInt(), t[1].toDouble(), t[2].toBoolean(), t[3].toInt(), t[4].toLong()) } catch (e: Exception) { }
    }

    companion object {
        const val NADO = 1                  // Александр 20.12: один раз сказал — и это триггер
        const val MIN_OBRAZCOV = 1
        const val SEK = 60
        const val ZAPAS = 0.10
    }
}
