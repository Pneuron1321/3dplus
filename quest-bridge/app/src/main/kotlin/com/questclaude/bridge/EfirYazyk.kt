package com.questclaude.bridge

import java.io.File

/**
 * 2.8.42 (Александр 24.12: «режим, в котором бы она могла говорить в эфир на английском, а я мог выключить ее голос себе в
 * уши и оставить ее только говорящей в эфир. А после каждого ее сказанного … плюс … говорил на русском то, что она сказала в
 * эфир, но это мог бы слышать только я в уши, в эфир бы это не шло, и могли бы это слышать гости»; «нужны кнопки: в эфир
 * по-английски вкл/выкл; этот английский мне в уши вкл/выкл; перевод вкл/выкл; перевод в эфир или … только мне в уши»).
 * Четыре переключателя соведущей. Обычная JVM — EfirYazykTest.
 *
 *  - [angl] — «в эфир по-английски»: язык выбирает скрипт vedushchiy, он читает это из /say/status;
 *  - [anglUho] — «её английский мне в уши»: выкл — английская реплика (kto=ved, yaz=en) идёт только в эфир и гостям;
 *  - [perevod] — после каждой её английской реплики голос Плюса говорит то же по-русски (kto=perevod);
 *  - [perevodEfir] — перевод и в эфир; выкл — только Александру в уши и гостям, зрители его не слышат.
 */
class EfirYazyk(private val fayl: File? = null) {
    @Volatile var angl = false; private set
    @Volatile var anglUho = true; private set
    @Volatile var perevod = true; private set
    @Volatile var perevodEfir = false; private set

    init { zagruzit() }

    /**
     * Чем играть реплику, которую просят режимом [mode]: kto — «ved» (соведущая) или «perevod» (её слова по-русски голосом
     * Плюса), yaz — язык реплики соведущей (шёпот ему — без yaz). null — не играть совсем.
     */
    fun rezhim(mode: String, kto: String?, yaz: String?): String? = when {
        kto == "perevod" -> if (!perevod) null else if (perevodEfir) "oba" else UHO_GOSTI
        kto == "ved" && yaz == "en" && !anglUho -> if (mode == "uho") null else VED_EFIR   // «всё — только в ухо», а её английский туда не нужен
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
        /** Только Александру в уши и гостям эфира; зрители не слышат. */
        const val UHO_GOSTI = "uho_gosti"

        fun nadpisAngl(v: Boolean) = if (v) "🗣 СОВЕДУЩАЯ В ЭФИР ПО-АНГЛИЙСКИ: ВКЛ (нажми — снова по-русски)"
            else "🗣 СОВЕДУЩАЯ В ЭФИР ПО-АНГЛИЙСКИ: выкл (нажми — включить)"
        fun nadpisUho(v: Boolean) = if (v) "🎧 ЕЁ АНГЛИЙСКИЙ МНЕ В УШИ: ВКЛ (нажми — выключить)"
            else "🎧 ЕЁ АНГЛИЙСКИЙ МНЕ В УШИ: выкл — слышат только эфир и гости (нажми — включить)"
        fun nadpisPerevod(v: Boolean) = if (v) "🔁 ПЕРЕВОД НА РУССКИЙ: ВКЛ — Плюс говорит после каждой её фразы (нажми — выключить)"
            else "🔁 ПЕРЕВОД НА РУССКИЙ: выкл (нажми — включить)"
        fun nadpisKuda(vEfir: Boolean) = if (vEfir) "📡 ПЕРЕВОД СЛЫШНО: И В ЭФИРЕ (нажми — только мне в уши и гостям)"
            else "📡 ПЕРЕВОД СЛЫШНО: ТОЛЬКО МНЕ В УШИ и гостям (нажми — и в эфир)"
    }
}
