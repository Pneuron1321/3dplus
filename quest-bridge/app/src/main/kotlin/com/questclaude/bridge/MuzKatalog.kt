package com.questclaude.bridge

import com.questclaude.bridge.Json.num
import com.questclaude.bridge.Json.str
import java.util.Locale

/**
 * Список треков «как файлы» (2.8.24, Александр 02.12: «список треков, как файловый, с названиями и важной
 * информацией, плейлистами, папками и отметками; без папок — отметки, как в математике степень над цифрой»).
 * Каталог шлёт muzyka (POST /fon/katalog): все треки /root/muzyka — длина, автор и лицензия, в каких плейлистах.
 * Плейлист получает номер (по порядку) и цвет; у трека — метки-степени: «Vice City¹³» — в плейлистах 1 и 3.
 * Здесь же — полоска трека: слышимая секунда = где кончается очередь моста − очередь × скорость.
 * Обычная JVM — MuzKatalogTest. Шторка (Pleer) и пульт (DjPult) рисуют одно и то же.
 */
class MuzKatalog(val pleylisty: List<String>, val treki: List<Trek>, val aktivnyy: String = "") {
    class Trek(val imya: String, val dlitS: Double, val avtor: String, val pl: List<String>)

    private val poImeni = treki.associateBy { it.imya.lowercase(Locale.ROOT) }

    fun trek(imya: String): Trek? = poImeni[imya.lowercase(Locale.ROOT)]

    /** Номер плейлиста (с 1) — им и метка. */
    fun nomer(pl: String): Int = pleylisty.indexOf(pl) + 1

    /** Номера плейлистов трека по порядку. */
    fun nomera(imya: String): List<Int> = trek(imya)?.pl?.map { nomer(it) }?.filter { it > 0 }?.sorted() ?: emptyList()

    /** Метки трека степенями: «¹³». */
    fun metki(imya: String): String = nomera(imya).joinToString("") { stepen(it) }

    /** «3:45 · Kevin MacLeod (CC BY 4.0)». */
    fun info(imya: String): String {
        val t = trek(imya) ?: return ""
        return listOfNotNull(t.dlitS.takeIf { it > 0 }?.let { mmss(it) }, t.avtor.takeIf { it.isNotBlank() }).joinToString(" · ")
    }

    /** Треки папки (плейлиста); "" — все; [BEZ] — без плейлиста. */
    fun vPapke(p: String): List<Trek> = when (p) {
        "" -> treki
        BEZ -> treki.filter { it.pl.isEmpty() }
        else -> treki.filter { p in it.pl }
    }

    companion object {
        const val BEZ = "\u0000bez"
        private val STEPENI = charArrayOf('⁰', '¹', '²', '³', '⁴', '⁵', '⁶', '⁷', '⁸', '⁹')
        /** Цвета меток по номеру плейлиста (по кругу): золото, бирюза, сирень, коралл, лайм, небо, роза, песок. */
        val CVETA = intArrayOf(0xFFF2C230.toInt(), 0xFF4FD1C5.toInt(), 0xFFB9A6FF.toInt(), 0xFFFF8A65.toInt(),
            0xFFA3E635.toInt(), 0xFF60A5FA.toInt(), 0xFFF472B6.toInt(), 0xFFE7C58B.toInt())

        fun cvet(nomer: Int): Int = CVETA[(nomer - 1).mod(CVETA.size)]

        fun stepen(n: Int): String = n.toString().map { STEPENI[it - '0'] }.joinToString("")

        /** «95», «1:35», «95.5» → секунды; null — не время. */
        fun sekundy(s: String): Double? {
            val t = s.trim()
            if (':' in t) {
                val (m, c) = t.split(':', limit = 2)
                val mm = m.toIntOrNull() ?: return null; val cc = c.toDoubleOrNull() ?: return null
                return if (mm < 0 || cc < 0 || cc >= 60) null else mm * 60 + cc
            }
            return t.toDoubleOrNull()?.takeIf { it >= 0 }
        }

        fun mmss(s: Double): String { val x = s.toLong().coerceAtLeast(0); return "%d:%02d".format(x / 60, x % 60) }

        fun izJson(t: String): MuzKatalog? {
            val o = Json.obekt(t) ?: return null
            val pl = (o["pleylisty"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            val tr = (o["treki"] as? List<*>)?.mapNotNull { x ->
                @Suppress("UNCHECKED_CAST") val m = x as? Map<String, Any?> ?: return@mapNotNull null
                val im = m.str("imya") ?: return@mapNotNull null
                Trek(im, m.num("dlit") ?: 0.0, m.str("avtor").orEmpty(), (m["pl"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList())
            } ?: emptyList()
            return MuzKatalog(pl, tr, o.str("aktivnyy").orEmpty())
        }

        /**
         * Полоска трека из состояния плеера (muzyka → /fon/pleer) и очереди моста: (слышимая секунда, длина, скорость);
         * null — не играет или старый плеер (нет длины).
         */
        fun poz(sostoyanie: String, ocheredS: Double): Triple<Double, Double, Double>? =
            razobratPoz(sostoyanie)?.let { (konec, dlit, sk) -> Triple((konec - ocheredS * sk).coerceIn(0.0, dlit), dlit, sk) }

        /** (где кончается очередь, длина, скорость) из состояния; null — не играет или старый плеер. */
        fun razobratPoz(sostoyanie: String): Triple<Double, Double, Double>? {
            val o = Json.obekt(sostoyanie) ?: return null
            if (o["igraet"] != true) return null
            val dlit = o.num("dlit_s") ?: return null
            if (dlit <= 0) return null
            val sk = (o.num("skorost") ?: 1.0).coerceIn(0.5, 2.0)
            val konec = o.num("poz_konec") ?: return null
            return Triple(konec, dlit, sk)
        }

        /** Скорость из состояния (по умолчанию 1). */
        fun skorost(sostoyanie: String): Double = (Json.obekt(sostoyanie)?.num("skorost") ?: 1.0).coerceIn(0.5, 2.0)

        fun skorostStr(x: Double): String = String.format(Locale.ROOT, "%.2f", x).trimEnd('0').trimEnd('.') + "×"
    }
}
