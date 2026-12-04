package com.questclaude.bridge

import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * Свои пэды (2.8.26, Александр 02.12: «доделай всё, что было на потом»): любой из 7 пэдов можно заменить своим звуком —
 *  - с микрофона: держи пэд дольше секунды — пишет, пока держишь (до [MAKS_SEK] с), отпустил — сохранил;
 *  - сэмплом деки: петля деки (или доля с места) — в пэд (вкладка FX «→ ПЭД», `deki sempl a 3`);
 *  - из файла: шлем присылает звук (`dj pad 3 fayl ПУТЬ` — ffmpeg в 48 кГц моно, POST /dj/pad?n=3).
 * Звук — моно 48 кГц 16 бит, тишина по краям обрезана, пик ~0,9. Файлы — files/pady/padN.pcm (переживают перезапуск).
 * Сброс — свой звук прочь, пэд снова как был. Обычная JVM — SvoiPadyTest.
 */
class SvoiPady(private val papka: File) {
    private val zvuki = arrayOfNulls<ShortArray>(PADOV)

    init {
        for (n in 0 until PADOV) zvuki[n] = try { izBajt(File(papka, "pad$n.pcm").readBytes()).takeIf { it.isNotEmpty() } } catch (e: Exception) { null }
    }

    fun est(n: Int) = zvuki.getOrNull(n) != null
    fun dat(n: Int): ShortArray? = zvuki.getOrNull(n)
    fun kakie(): BooleanArray = BooleanArray(PADOV) { est(it) }

    /** Поставить звук (48 кГц моно) в пэд [n]: края обрезаны, громкость выровнена; ответ — длина, с (или null — пусто). */
    fun postavit(n: Int, s: ShortArray): Double? {
        if (n !in 0 until PADOV) return null
        val z = vyrovnyat(obrezat(s))
        if (z.size < RATE / 20) return null
        zvuki[n] = z
        try {
            papka.mkdirs()
            val t = File(papka, "pad$n.pcm.tmp"); t.writeBytes(vBajt(z)); t.renameTo(File(papka, "pad$n.pcm"))
        } catch (e: Exception) { }
        return z.size.toDouble() / RATE
    }

    fun sbros(n: Int): Boolean {
        if (n !in 0 until PADOV || zvuki[n] == null) return false
        zvuki[n] = null
        File(papka, "pad$n.pcm").delete()
        return true
    }

    // ---- запись с микрофона (16 кГц моно — уши моста) ----
    @Volatile var pishet = -1; private set
    private var buf = ShortArray(RATE_MIC * 2)
    private var dlina = 0
    private val tap: (ShortArray, Int) -> Unit = { c, k -> dopisat(c, k) }

    @Synchronized private fun dopisat(c: ShortArray, k: Int) {
        if (pishet < 0) return
        val m = minOf(k, RATE_MIC * MAKS_SEK - dlina)
        if (m <= 0) return
        if (dlina + m > buf.size) buf = buf.copyOf(minOf(RATE_MIC * MAKS_SEK, max(buf.size * 2, dlina + m)))
        System.arraycopy(c, 0, buf, dlina, m)
        dlina += m
    }

    /** Начать запись в пэд [n] с микрофона ([tapy] — куда подписаться: Hub.micTapy). */
    @Synchronized fun nachat(n: Int, tapy: MutableList<(ShortArray, Int) -> Unit>): Boolean {
        if (pishet >= 0 || n !in 0 until PADOV) return false
        pishet = n; dlina = 0
        tapy += tap
        return true
    }

    /** Кончить запись: ответ — (пэд, длина с) или null (не писали / пусто). */
    fun konchit(tapy: MutableList<(ShortArray, Int) -> Unit>): Pair<Int, Double>? {
        tapy -= tap
        val (n, z) = synchronized(this) { val n = pishet; pishet = -1; n to buf.copyOf(dlina) }
        if (n < 0) return null
        return postavit(n, iz16k(z))?.let { n to it }
    }

    fun json(): String = "{\"svoi\":[${kakie().joinToString(",")}],\"pishet\":$pishet," +
        "\"dlit_s\":[${(0 until PADOV).joinToString(",") { zvuki[it]?.let { z -> String.format(java.util.Locale.ROOT, "%.2f", z.size.toDouble() / RATE) } ?: "null" }}]}"

    companion object {
        const val PADOV = 7
        const val RATE = Vstavka.RATE
        const val RATE_MIC = 16000
        const val MAKS_SEK = 8

        /** 16 кГц → 48 кГц (прямая между отсчётами). */
        fun iz16k(s: ShortArray): ShortArray {
            if (s.isEmpty()) return s
            return ShortArray(s.size * 3) { i -> val k = i / 3; val f = (i % 3) / 3f; val a = s[k]; val b = s[minOf(k + 1, s.size - 1)]
                (a + (b - a) * f).toInt().toShort() }
        }

        /** Тишина по краям прочь (порог −40 дБ от пика), по 10 мс запаса. */
        fun obrezat(s: ShortArray): ShortArray {
            val pik = s.maxOfOrNull { abs(it.toInt()) } ?: return s
            if (pik < 300) return ShortArray(0)
            val por = pik / 100
            val a = s.indexOfFirst { abs(it.toInt()) > por }.coerceAtLeast(0)
            val b = s.indexOfLast { abs(it.toInt()) > por }.coerceAtLeast(a)
            val zap = RATE / 100
            return s.copyOfRange(maxOf(0, a - zap), minOf(s.size, b + zap + 1))
        }

        /** Пик к ~0,9 полной шкалы. */
        fun vyrovnyat(s: ShortArray): ShortArray {
            val pik = s.maxOfOrNull { abs(it.toInt()) } ?: return s
            if (pik <= 0) return s
            val k = 29_500f / pik
            return ShortArray(s.size) { (s[it] * k).toInt().coerceIn(-32768, 32767).toShort() }
        }

        fun izBajt(b: ByteArray): ShortArray = ShortArray(b.size / 2) { ((b[2 * it].toInt() and 0xff) or (b[2 * it + 1].toInt() shl 8)).toShort() }
        fun vBajt(s: ShortArray): ByteArray { val b = ByteArray(s.size * 2); for (i in s.indices) { b[2 * i] = s[i].toByte(); b[2 * i + 1] = (s[i].toInt() shr 8).toByte() }; return b }
    }
}
