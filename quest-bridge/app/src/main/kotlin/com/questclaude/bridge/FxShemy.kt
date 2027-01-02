package com.questclaude.bridge

import com.questclaude.bridge.Json.bool
import com.questclaude.bridge.Json.num
import com.questclaude.bridge.Json.obj
import java.io.File
import java.util.Locale

/**
 * Схемы эффектов (2.8.28, Александр 08.12: «ячейки 5–6, чтобы по дизайну логически понятно»; 09.12: «да, отлично,
 * начинай»): схема — все ручки звука разом: общие (фильтр, полосы, «убрать», эхо) и обеих дек (фильтр, полосы, «убрать»,
 * эффект, сила, доля, вкл). Громкости, гейн, темп, кроссфейдер — не эффекты, в схему не идут. [KOLVO] ячеек: сохранить
 * в N, загрузить N, «вернуть» — к загруженной (подвинул ручки — откатить). Здесь же «РЕЖИМ» (обход всех эффектов) — чтобы
 * и он, и ячейки пережили перезапуск моста (файл fx-shemy.json). Обычная JVM — FxShemyTest.
 */
class FxShemy(private val fayl: File?) {
    private val yachejki = arrayOfNulls<String>(KOLVO)
    /** Какая ячейка загружена или сохранена последней (1…KOLVO; 0 — никакая). */
    @Volatile var aktivnaya = 0
        private set

    fun zanyata(n: Int): Boolean = n in 1..KOLVO && yachejki[n - 1] != null

    /** Ручки эффектов сейчас — строкой (одинаковые ручки — одинаковая строка: так видно «изменено»). */
    fun snyat(m: FonMiks): String {
        val d = m.dj
        fun eq(z: DjZvuk) = "\"filtr\":${f(z.filtr)},\"nizkie\":${f(z.nizkie)},\"srednie\":${f(z.srednie)},\"vysokie\":${f(z.vysokie)}," +
            "\"kill\":[${z.kill.joinToString(",")}]"
        fun deka(x: DekaFx) = "{${eq(x.eq)},\"fx\":${x.tip},\"sila\":${f(x.sila)},\"dolya\":${f(x.dolya.toFloat())},\"vkl\":${x.vkl}}"
        return "{\"dj\":{${eq(d)},\"eho\":${f(d.eho)},\"eho_ms\":${d.ehoMs}}," +
            Deki.KLYUCHI.withIndex().joinToString(",") { (i, k) -> "\"$k\":${deka(m.deki.fx[i])}" } + "}"
    }

    /** Поставить ручки из строки [snyat]; false — строка битая (ничего не тронуто). */
    fun postavit(m: FonMiks, s: String): Boolean {
        val o = Json.obekt(s) ?: return false
        val dj = o.obj("dj") ?: return false
        fun eq(z: DjZvuk, x: Map<String, Any?>) {
            z.filtr = (x.num("filtr") ?: 0.0).toFloat().coerceIn(-1f, 1f)
            z.nizkie = (x.num("nizkie") ?: 0.0).toFloat().coerceIn(-1f, 1f)
            z.srednie = (x.num("srednie") ?: 0.0).toFloat().coerceIn(-1f, 1f)
            z.vysokie = (x.num("vysokie") ?: 0.0).toFloat().coerceIn(-1f, 1f)
            val k = x["kill"] as? List<*>
            for (i in 0..2) z.kill[i] = k?.getOrNull(i) == true
        }
        eq(m.dj, dj)
        m.dj.eho = (dj.num("eho") ?: 0.0).toFloat().coerceIn(0f, 1f)
        dj.num("eho_ms")?.let { m.dj.ehoMs = it.toInt().coerceIn(60, 990) }
        for ((i, k) in Deki.KLYUCHI.withIndex()) {
            val x = o.obj(k) ?: continue
            val fx = m.deki.fx[i]
            eq(fx.eq, x)
            fx.tip = (x.num("fx") ?: 0.0).toInt().coerceIn(0, DekaFx.IMENA.size - 1)
            fx.sila = (x.num("sila") ?: 0.5).toFloat().coerceIn(0f, 1f)
            fx.dolya = (x.num("dolya") ?: 0.5).coerceIn(1.0 / 16, 8.0)
            fx.vkl = (x.bool("vkl") ?: false) && fx.tip != DekaFx.NET
        }
        return true
    }

    /** Загрузить ячейку [n]: ручки как в ней. Ответ — словами. */
    fun zagruzit(n: Int, m: FonMiks): String {
        if (n !in 1..KOLVO) return "схемы 1–$KOLVO"
        val s = yachejki[n - 1] ?: return "схема $n пустая — сначала «СОХРАНИТЬ В» и $n"
        if (!postavit(m, s)) return "схема $n не прочиталась"
        aktivnaya = n
        zapisat(m)
        return "схема $n" + if (m.obhod) " (РЕЖИМ: эффекты сейчас выключены)" else ""
    }

    /** Сохранить нынешние ручки в ячейку [n]. */
    fun sohranit(n: Int, m: FonMiks): String {
        if (n !in 1..KOLVO) return "схемы 1–$KOLVO"
        yachejki[n - 1] = snyat(m)
        aktivnaya = n
        zapisat(m)
        return "сохранил в схему $n"
    }

    /** «↶ ВЕРНУТЬ»: ручки — как в загруженной схеме (подвигал после загрузки). */
    fun vernut(m: FonMiks): String {
        val n = aktivnaya
        if (n == 0) return "схема не загружена — вернуть не к чему"
        return zagruzit(n, m).let { if (it.startsWith("схема $n")) "вернул схему $n" else it }
    }

    /** Ручки сдвинуты после загрузки/сохранения схемы. */
    fun izmeneno(m: FonMiks): Boolean { val n = aktivnaya; return n > 0 && yachejki[n - 1] != snyat(m) }

    /** «РЕЖИМ»: обход всех эффектов (и в файл — переживёт перезапуск). */
    fun obhod(m: FonMiks, da: Boolean): String {
        m.obhod = da
        zapisat(m)
        return if (da) "РЕЖИМ: эффекты выключены — трек звучит как есть, ручки на местах" else "эффекты снова включены"
    }

    fun json(m: FonMiks): String = "{\"obhod\":${m.obhod},\"aktivnaya\":$aktivnaya,\"izmeneno\":${izmeneno(m)}," +
        "\"zanyaty\":[${(1..KOLVO).joinToString(",") { zanyata(it).toString() }}]}"

    /** Из файла: ячейки, загруженная, «РЕЖИМ». Нет файла / битый — всё пусто, эффекты включены. */
    fun prochitat(m: FonMiks) {
        val o = try { fayl?.readText()?.let { Json.obekt(it) } } catch (e: Exception) { null } ?: return
        (o["yachejki"] as? List<*>)?.forEachIndexed { i, v -> if (i < KOLVO) yachejki[i] = (v as? String)?.takeIf { Json.obekt(it) != null } }
        aktivnaya = (o.num("aktivnaya") ?: 0.0).toInt().takeIf { zanyata(it) } ?: 0
        m.obhod = o.bool("obhod") ?: false
    }

    private fun zapisat(m: FonMiks) {
        val f = fayl ?: return
        val t = "{\"obhod\":${m.obhod},\"aktivnaya\":$aktivnaya,\"yachejki\":[" +
            yachejki.joinToString(",") { it?.let { s -> FrameServer.json(s) } ?: "null" } + "]}"
        try {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(t)
            if (!tmp.renameTo(f)) { f.writeText(t); tmp.delete() }
        } catch (e: Exception) { }
    }

    companion object {
        const val KOLVO = 6
        private fun f(v: Float) = String.format(Locale.ROOT, "%.3f", v)
    }
}
