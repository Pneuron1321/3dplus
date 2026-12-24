package com.questclaude.bridge

import java.io.File

/**
 * 2.8.42 (Александр 24.12: «режим, в котором бы она могла говорить в эфир на английском, а я мог выключить ее голос себе в
 * уши и оставить ее только говорящей в эфир. А после каждого ее сказанного … плюс … говорил на русском то, что она сказала в
 * эфир, но это мог бы слышать только я в уши, в эфир бы это не шло, и могли бы это слышать гости»; «нужны кнопки: в эфир
 * по-английски вкл/выкл; этот английский мне в уши вкл/выкл; перевод вкл/выкл; перевод в эфир или … только мне в уши»).
 * Четыре переключателя соведущей. Обычная JVM — EfirYazykTest.
 *
 * 2.8.44 (он 24.12, «одобряю»): русский звучит одновременно с её английской речью, а не после неё. «Только если включено и одно и
 * другое, то … чтобы оно не накладывалось одно на другое»: одновременно — лишь тогда, когда никто не слышит обоих ([srazu]):
 * зрителям — английский, ему и гостям — русский. Её английский у него в ушах или перевод идёт и в эфир — по очереди, как в 2.8.42.
 *
 *  - [angl] — «в эфир по-английски»: язык выбирает скрипт vedushchiy, он читает это из /say/status;
 *  - [anglUho] — «её английский мне в уши»: выкл — английская реплика (kto=ved, yaz=en) идёт только в эфир и гостям (а когда
 *    перевод звучит вместе с ней — одним зрителям);
 *  - [perevod] — её английскую реплику голос Плюса говорит по-русски (kto=perevod): вместе с ней или после неё ([srazu]);
 *  - [perevodEfir] — перевод и в эфир; выкл — только Александру в уши и гостям, зрители его не слышат.
 */
class EfirYazyk(private val fayl: File? = null) {
    @Volatile var angl = false; private set
    @Volatile var anglUho = true; private set
    @Volatile var perevod = true; private set
    @Volatile var perevodEfir = false; private set

    init { zagruzit() }

    /** Русский — одновременно с её речью: её английский слышат только зрители, перевод — только он и гости. */
    val srazu: Boolean get() = perevod && !perevodEfir && !anglUho

    /**
     * Чем играть реплику, которую просят режимом [mode]: kto — «ved» (соведущая) или «perevod» (её слова по-русски голосом
     * Плюса), yaz — язык реплики соведущей (шёпот ему — без yaz). null — не играть совсем.
     * [ryadom] (2.8.44) — голос обещает русский в тот же миг: её английский тогда — одним зрителям, гости слышат перевод.
     */
    fun rezhim(mode: String, kto: String?, yaz: String?, ryadom: Boolean = false): String? = when {
        kto == "perevod" -> if (!perevod) null else if (perevodEfir) "oba" else UHO_GOSTI
        kto == "ved" && yaz == "en" && !anglUho ->
            if (mode == "uho") null                                  // «всё — только в ухо», а её английский туда не нужен
            else if (ryadom && srazu) VED_ZRITELYAM else VED_EFIR
        else -> mode
    }

    /** /say/ved?angl=&angl_uho=&perevod=&perevod_efir= — 1|0|pereklyuchit; чего нет — не трогаем. Ответ — [json]. */
    fun upr(q: Map<String, String>): String {
        fun z(k: String, bylo: Boolean) = when (q[k]) { "1", "vkl", "da" -> true; "0", "vykl", "net" -> false
            "pereklyuchit" -> !bylo; else -> bylo }
        val do0 = json()
        angl = z("angl", angl); anglUho = z("angl_uho", anglUho)
        perevod = z("perevod", perevod); perevodEfir = z("perevod_efir", perevodEfir)
        if (json() != do0) sohranit()
        return json()
    }

    fun json() = "{\"angl\":$angl,\"angl_uho\":$anglUho,\"perevod\":$perevod,\"perevod_efir\":$perevodEfir}"

    private fun zagruzit() {
        val t = try { fayl?.readText() } catch (e: Exception) { null } ?: return
        fun est(k: String, obychno: Boolean) = if (t.contains("\"$k\":true")) true else if (t.contains("\"$k\":false")) false else obychno
        angl = est("angl", angl); anglUho = est("angl_uho", anglUho)
        perevod = est("perevod", perevod); perevodEfir = est("perevod_efir", perevodEfir)
    }

    private fun sohranit() {
        val f = fayl ?: return
        try { f.parentFile?.mkdirs(); f.writeText(json()) } catch (e: Exception) { }
    }

    companion object {
        /** Соведущая только в эфир и гостям (в шлеме тишина); обрывается, как обычный голос. */
        const val VED_EFIR = "ved_efir"
        /** 2.8.44: соведущая одним зрителям — ему и гостям в этот миг звучит перевод. */
        const val VED_ZRITELYAM = "ved_zritelyam"
        /** Только Александру в уши и гостям эфира; зрители не слышат. */
        const val UHO_GOSTI = "uho_gosti"

        fun nadpisAngl(v: Boolean) = if (v) "🗣 СОВЕДУЩАЯ В ЭФИР ПО-АНГЛИЙСКИ: ВКЛ (нажми — снова по-русски)"
            else "🗣 СОВЕДУЩАЯ В ЭФИР ПО-АНГЛИЙСКИ: выкл (нажми — включить)"
        /** [srazu] — перевод звучит вместе с ней: тогда её английский слышат одни зрители. */
        fun nadpisUho(v: Boolean, srazu: Boolean = false) = if (v) "🎧 ЕЁ АНГЛИЙСКИЙ МНЕ В УШИ: ВКЛ (нажми — выключить)"
            else if (srazu) "🎧 ЕЁ АНГЛИЙСКИЙ МНЕ В УШИ: выкл — слышат только зрители (нажми — включить)"
            else "🎧 ЕЁ АНГЛИЙСКИЙ МНЕ В УШИ: выкл — слышат только эфир и гости (нажми — включить)"
        fun nadpisPerevod(v: Boolean, srazu: Boolean = false) = if (!v) "🔁 ПЕРЕВОД НА РУССКИЙ: выкл (нажми — включить)"
            else if (srazu) "🔁 ПЕРЕВОД НА РУССКИЙ: ВКЛ — Плюс говорит сразу, вместе с ней (нажми — выключить)"
            else "🔁 ПЕРЕВОД НА РУССКИЙ: ВКЛ — Плюс говорит после её слов (нажми — выключить)"
        fun nadpisKuda(vEfir: Boolean) = if (vEfir) "📡 ПЕРЕВОД СЛЫШНО: И В ЭФИРЕ (нажми — только мне в уши и гостям)"
            else "📡 ПЕРЕВОД СЛЫШНО: ТОЛЬКО МНЕ В УШИ и гостям (нажми — и в эфир)"
    }
}
