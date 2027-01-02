package com.questclaude.bridge

/**
 * Кодовые фразы ушей (assets/triggers.json): какая фраза — какое действие.
 * Обычная JVM, без Android — правила проверяются тестами на столе, а та же таблица
 * с тем же порогом уверенности — живыми голосами на GitHub (ears/proverka.py).
 *
 *   wake         «плюс плюс» / «plus plus» — сигнал, потом фраза для Плюса
 *   zoom:x2      «зум зум» — взгляд вдвое крупнее обычного (≈900 токенов)
 *   zoom:x4      «зум зум зум» — вчетверо (≈1800 токенов)
 *   zoom:centr   «зум зум центр» — центр вида в полном разрешении (≈700 токенов)
 *   tiho         «плюс тихо» / «plus quiet» — Ава замолкает
 *   temp         «плюс темп» — этот ответ Плюса пропустить, звучит следующий (2.8.5)
 *   pauza        «плюс пауза» — голос на паузу, ещё раз — дальше с того же места (2.8.5)
 *   stop         «копи копи» в конце фразы после вызова — фраза уходит сразу (StopWord)
 *   rezhim:uho   «плюс плюс в ухо» — голос Авы слышит только Александр; rezhim:vsluh — и стрим
 *   plenka:7     «чек чек» — плёнка 7 кадров (±1,5 с), plenka:13 «зум чек» — 13 (±3 с)
 *   wake:chek    «чек чек плюс» — плёнка 7 кадров и 1,5 с речи после команды (CHEK_MS)
 *   wake:joy     «плюс джой» — как «плюс плюс», но фраза — Джою (2.8.14)
 *   wake:ved     «кул ту кул» (cool to cool) — вызов смешной соведущей, минуя Плюса (2.8.39): фраза уходит ей (how "ved");
 *                порог мягче ([porogi]): 73 из 84 голосов, ложных 0 из 240 его фраз. «кул кул» рядом — хуже, оба не ставить
 *   klip         «клип клип клип» — клип (если слово клипа — «клип», KlipSlovo)
 *   klip:sks     «кс-кс-кс» — клип (2.8.17–2.8.19): правило, не фраза (Seriya); «клип клип» — тоже klip (Povtor)
 *
 * commands — короткие команды в начале фразы после вызова («в ухо», «компакт»): ранний вызов
 * будит на «плюс плюс» + следующее слово, и команда уже часть фразы — исполняем её сразу,
 * без паузы тишины. earlyChunks — сколько кусков по 0,1 с ждать ранний вызов (0 — выключен).
 * bareWaitChunks — сколько кусков голый «плюс плюс» ждёт точную команду от другой модели.
 */
class Triggers(
    val minConf: Double,
    val phrases: Map<String, Map<String, String>>,
    val decoys: Map<String, List<String>> = emptyMap(),
    val phraseBonus: Map<String, Double> = emptyMap(),
    val stop: Map<String, Set<String>> = emptyMap(),
    val stopOne: Map<String, Set<String>> = emptyMap(),
    val commands: Map<String, Map<String, String>> = emptyMap(),
    val earlyChunks: Int = 3,
    val bareWaitChunks: Int = 5,
    val seriya: Map<String, Seriya> = emptyMap(),
    val povtory: Map<String, List<Povtor>> = emptyMap(),
    /** 2.8.39: свой порог уверенности у действия (нет — minConf). */
    val porogi: Map<String, Double> = emptyMap(),
    /** 2.8.39: одно слово на весь итог — тоже фраза: язык → слово → (действие, порог). */
    val odno: Map<String, Map<String, Pair<String, Double>>> = emptyMap(),
) {

    fun porog(action: String) = porogi[action] ?: minConf

    /**
     * Клип словом «кс-кс-кс» (2.8.17–2.8.19). Таких слов нет в словаре модели ушей (Vosk small-ru); его живой голос она
     * слышит так: 26.11 — «скс» 0,79, «скс кс» 1,00 0,67, «скс» 1,00; 29.11 — «скс клик скс» (2.8.18 не взял: «клик»),
     * «скс» трижды подряд; с приманками «сикс», «сокс» — «сикс сокс» (их больше нет). Правило [seriya]: в итоге ищем
     * отрезки подряд из [slova] и [vstavki] («клик»: так ему слышится середина) — отрезок клип, если в нём уверенное
     * слово из [glavnoe] («скс») и ещё одно уверенное из [slova], либо весь итог — этот отрезок со средней уверенностью
     * от minConf (одно «скс» само по себе). Отдельное «кс» — нет: так модель слышит английские «six», «sucks», «next».
     * Работает и посреди фразы (после «плюс плюс»): там нужно два уверенных слова.
     * [primanki] — приманки только для этого правила: без них «скс» давали «скажи», «скорее», «сколько» (пробы
     * голосами 26.11: ложных 27 из 252, с приманками — 3). Выключаются без сборки (KlipSlovo.primanki).
     */
    class Seriya(val slova: Set<String>, val glavnoe: Set<String>, val primanki: List<String>, val action: String,
                 val vstavki: Set<String> = emptySet())

    /** Итог грамматики [words] — «кс-кс-кс»? Hit (уверенность — средняя по словам отрезка); иначе null. */
    fun seriya(lang: String, words: List<Word>, porog: Double = minConf, vse: Boolean = false): Hit? {
        val s = seriya[lang] ?: return null
        val minConf = porog                                                    // 2.8.26: порог — настройкой (KlipSlovo)
        val w = words.filter { it.word != "[unk]" }
        fun svoe(x: Word) = x.word in s.slova || x.word in s.vstavki
        var i = 0
        while (i < w.size) {
            if (!svoe(w[i])) { i++; continue }
            var j = i
            while (j < w.size && svoe(w[j])) j++
            val sl = w.subList(i, j).filter { it.word in s.slova }
            val sr = if (sl.isEmpty()) 0.0 else sl.sumOf { it.conf } / sl.size
            val glav = sl.any { it.word in s.glavnoe && it.conf >= minConf }
            if (glav && (sl.count { it.conf >= minConf } >= 2 || (j - i == w.size && sr >= minConf))) return Hit(s.action, lang, sr)
            if (vse && (sl.count { it.conf >= minConf } >= 2 || glav)) return Hit(s.action, lang, sr)   // 2.8.26: «все варианты»
            i = j
        }
        return null
    }

    /**
     * Клип повтором слова (2.8.19, Александр 29.11: «двойной вызов — по любой фразе должен сохраняться клип»): [skolko]
     * уверенных [slovo] подряд где угодно в итоге — «клип клип», «клип клип клип», и посреди фразы.
     */
    class Povtor(val slovo: String, val skolko: Int, val action: String)

    /** Повтор слова подряд (уверенно, [unk] между — не мешает); action — только правила этого действия (2.8.20: клип
     *  и снимок — разные). */
    fun povtor(lang: String, words: List<Word>, action: String? = null): Hit? {
        for (p in povtory[lang].orEmpty()) {
            if (action != null && p.action != action) continue
            var n = 0
            for (x in words) {
                if (x.word == "[unk]") continue
                n = if (x.word == p.slovo && x.conf >= minConf) n + 1 else 0
                if (n >= p.skolko) return Hit(p.action, lang, x.conf)
            }
        }
        return null
    }

    /**
     * 2.8.24 (Александр 02.12: «команды „плюс тихо“, когда я говорю по „плюс плюс“, не воспринимаются»): посреди фразы
     * «плюс тихо / замолчи / хватит» — tiho, «плюс мимо / темп / пропусти» — temp; оба слова подряд и уверенно.
     */
    fun voFraze(lang: String, words: List<Word>): Hit? {
        val w = words.filter { it.word != "[unk]" }
        for (i in 0 until w.size - 1) {
            if (w[i].word != "плюс" || w[i].conf < minConf || w[i + 1].conf < minConf) continue
            val a = VO_FRAZE[w[i + 1].word] ?: continue
            return Hit(a, lang, minOf(w[i].conf, w[i + 1].conf))
        }
        return null
    }

    /** 2.8.26: сколько уверенных (от [porog]) слов клипа в итоге — для счёта по разным итогам (KlipSlovo.nakopit). */
    fun slovKlipa(lang: String, words: List<Word>, porog: Double): Int {
        val s = seriya[lang] ?: return 0
        return words.count { it.word in s.slova && it.conf >= porog }
    }

    fun seriyaAction(lang: String): String? = seriya[lang]?.action

    /** 2.8.37: все слова клипа языка — «кс-кс-кс» (seriya) и «клип» (povtor клипа): для калибровки по его голосу. */
    fun slovaKlipa(lang: String): Set<String> =
        seriya[lang]?.slova.orEmpty() + povtory[lang].orEmpty().filter { it.action == "klip" }.map { it.slovo }

    class Hit(val action: String, val lang: String, val conf: Double)

    companion object {
        /** «Чек чек плюс»: вызов, но фраза — ровно CHEK_MS после команды, без «копи копи». */
        const val CHEK = "wake:chek"
        /** 2.8.14 (Александр 25.11): «плюс джой» — вызов Джоя, творческого режима Плюса: фраза уходит ему (how "joy"). */
        const val JOY = "wake:joy"
        /** 2.8.39 (Александр 22.12: «обращаться к ней и включать не через Плюса, а отдельно, по „кул кул“… „А cool to cool?“»). */
        const val VED = "wake:ved"
        /** Вызовы, после которых слушаем фразу. */
        fun vyzov(a: String) = a == "wake" || a == CHEK || a == JOY || a == VED
        /** 2.8.17: «кс-кс-кс» — клип (KlipSlovo решает, какое слово клипа сейчас). */
        const val SKS = "klip:sks"
        const val CHEK_MS = 1500L
        /** Команды посреди фразы: второе слово после «плюс» → действие. */
        val VO_FRAZE = mapOf("тихо" to "tiho", "замолчи" to "tiho", "хватит" to "tiho",
            "мимо" to "temp", "темп" to "temp", "пропусти" to "temp")
    }

    /** Слово Vosk со временем: start/end — секунды от последнего reset() распознавателя. */
    class Word(val word: String, val start: Double, val end: Double, val conf: Double = 1.0)

    /**
     * «Плюс плюс» в начале итога грамматики, а за ним уже звучат ещё слова — Александр
     * сказал вызов и сразу фразу. Каждое слово вызова уверено не меньше minConf
     * (needConf=false — для промежуточного текста, у него уверенности нет).
     * Вернёт конец слов вызова, с, или null. Точные фразы («плюс плюс компакт»)
     * раньше ловит match().
     */
    fun wakeAtStart(lang: String, words: List<Word>, needConf: Boolean = true, action: String = "wake"): Double? {
        for (p in phrases[lang].orEmpty().filterValues { it == action }.keys) {
            val w = p.split(' ')
            if (words.size > w.size && words.take(w.size).map { it.word } == w &&
                (!needConf || words.take(w.size).all { it.conf >= porog(action) })) return words[w.size - 1].end
        }
        return null
    }

    /**
     * Ранний вызов по промежуточному тексту грамматики: «плюс плюс» и уже следующее
     * слово [chunks] кусков по 0,1 с подряд — сигнал и пауза Авы сразу, не после фразы.
     * Уверенности у промежуточного текста нет, поэтому ждём продолжения и повторения:
     * мимолётная догадка распознавателя не будит. chunks = 0 — выключено.
     */
    class EarlyWake(private val t: Triggers, private val chunks: Int = 3) {
        private val seen = HashMap<String, Int>()

        fun reset() = seen.clear()

        /** Конец слов вызова (с), когда пора будить; иначе null. */
        fun check(lang: String, words: List<Word>): Double? {
            if (chunks <= 0) return null
            val end = t.wakeAtStart(lang, words, needConf = false)
            val n = if (end != null) (seen[lang] ?: 0) + 1 else 0
            seen[lang] = n
            return if (n >= chunks) end else null
        }
    }

    /**
     * Грамматика Vosk: наши фразы, слова-приманки и [unk]. Грамматика Vosk — набор
     * слов в любом порядке, поэтому без приманок «плюс минус» становилось «плюс плюс»,
     * а «please stop» — «plus stop» (проверка голосами на GitHub, 04.10).
     */
    /** [sSeriej] — слова «кс-кс-кс» в грамматике (слово клипа sks), [sPrimankami] — и их приманки. */
    fun grammar(lang: String, sSeriej: Boolean = true, sPrimankami: Boolean = true): String =
        (phrases[lang].orEmpty().keys + odno[lang].orEmpty().keys + commands[lang].orEmpty().keys +
            (if (sSeriej) seriya[lang]?.slova.orEmpty().plus(seriya[lang]?.vstavki.orEmpty()) else emptySet()) +
            (if (sSeriej && sPrimankami) seriya[lang]?.primanki.orEmpty() else emptyList()) +
            decoys[lang].orEmpty() + "[unk]").distinct()
            .joinToString(",", "[", "]") { FrameServer.json(it) }

    /**
     * Фраза засчитывается, только если распознана целиком и каждое её слово
     * уверено не меньше minConf: «зум» не станет «зум зум», а «плюс один» — вызовом.
     */
    fun match(lang: String, text: String, confs: List<Double>): Hit? {
        odno[lang]?.get(text.trim())?.let { (a, p) -> return if (confs.size == 1 && confs[0] >= p) Hit(a, lang, confs[0]) else null }
        val action = phrases[lang]?.get(text.trim()) ?: return null
        val words = text.trim().split(' ').size
        if (confs.size != words) return null
        val worst = confs.minOrNull() ?: return null
        return if (worst >= porog(action)) Hit(action, lang, worst) else null
    }

    /** Короткая команда целиком в первой части фразы, каждое слово уверено. */
    fun command(lang: String, text: String, confs: List<Double>): Hit? {
        val action = commands[lang]?.get(text.trim()) ?: return null
        if (confs.size != text.trim().split(' ').size) return null
        val worst = confs.minOrNull() ?: return null
        return if (worst >= minConf) Hit(action, lang, worst) else null
    }

    /**
     * Фраза после «плюс плюс»: её слушают обе модели; берём ту, что уверенней в среднем
     * на слово, плюс перевес основному языку (phraseBonus): украинскую фразу английская
     * модель иногда «слышит» бессмыслицей уверенней русской.
     */
    class Heard(val lang: String, val text: String, val confs: List<Double>)

    /**
     * Итог грамматики во время фразы: перед «копи копи» — [unk] и приманки, поэтому
     * смотрим конец текста, и каждое слово «копи копи» уверено не меньше minConf.
     */
    fun endsWithStop(lang: String, text: String, confs: List<Double>): Boolean {
        val words = text.trim().split(' ').filter { it.isNotEmpty() }
        if (words.size != confs.size) return false
        return phrases[lang].orEmpty().filterValues { it == "stop" }.keys.any { p ->
            val k = p.split(' ').size
            words.size >= k && words.takeLast(k).joinToString(" ") == p && confs.takeLast(k).all { it >= minConf }
        }
    }

    fun bestPhrase(heard: List<Heard>): Heard? =
        heard.filter { it.text.isNotBlank() && it.confs.isNotEmpty() }
            .maxByOrNull { it.confs.average() + (phraseBonus[it.lang] ?: 0.0) }

    /** Две модели слышат одно и то же: берём самую уверенную, повтор того же действия за 1,5 с — отбрасываем. */
    class Chooser(private val windowMs: Long = 1500) {
        private var lastAction = ""
        private var lastMs = Long.MIN_VALUE / 2

        fun pick(hits: List<Hit>, nowMs: Long): Hit? {
            val best = hits.maxByOrNull { it.conf } ?: return null
            if (best.action == lastAction && nowMs - lastMs < windowMs) return null
            lastAction = best.action
            lastMs = nowMs
            return best
        }
    }

    /**
     * «Копи копи» в конце фразы — отправить сразу, не ждать тишины (как «приём» в рации).
     * Два стоп-слова подряд ([count]): одно «копи» бывает в речи, два подряд — нет.
     * Срабатывает, когда они последние в промежуточном тексте Vosk [chunks] кусков
     * по 0,1 с подряд: мимолётная догадка распознавателя фразу не обрывает.
     */
    class StopWord(
        private val words: Map<String, Set<String>>,
        private val chunks: Int = 2,
        private val count: Int = 2,
        private val one: Map<String, Set<String>> = emptyMap(),   // быстрое «копи копи» одним словом
    ) {
        private val seen = HashMap<String, Int>()

        fun reset() = seen.clear()

        fun check(lang: String, partial: String): Boolean {
            val n = if (before(lang, partial) != null) (seen[lang] ?: 0) + 1 else 0
            seen[lang] = n
            return n >= chunks
        }

        /** Текст без стоп-слов в конце. */
        fun strip(lang: String, text: String): String = before(lang, text) ?: text.trim()

        /** Текст до стоп-слов, если фраза ими кончается, иначе null. */
        private fun before(lang: String, s: String): String? {
            val w = s.trim().split(' ').filter { it.isNotEmpty() }
            if (w.isNotEmpty() && w.last().lowercase() in one[lang].orEmpty()) return w.dropLast(1).joinToString(" ")
            if (w.size < count) return null
            val stops = words[lang].orEmpty()
            return if (w.takeLast(count).all { it.lowercase() in stops }) w.dropLast(count).joinToString(" ") else null
        }
    }
}
