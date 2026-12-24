package com.questclaude.bridge

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.util.Locale

/**
 * Тело шлема (2.8.41): батарея, напряжение, ток, градусы, тепло, движение головы. Только чтение — GET /telo.
 * 24.12, Александр о соведущей: «подарит ей попытку понять энергию её существования». Она живёт в шлеме и питается той же
 * батареей, что и игра, — здесь настоящие вольты и ватты, а не выдуманная шкала. Чего шлем не отдаёт — null, а не ноль.
 */
object Telo {
    /** Батарея Quest 3 — 19,44 Вт·ч (5060 мА·ч): процент заряда — в ватт-часы. */
    const val VATT_CHAS = 19.44

    private fun ch(x: Double?, f: String = "%.2f"): String = if (x == null) "null" else String.format(Locale.ROOT, f, x)

    /**
     * Ответ из сырых чисел Android (проверяется на столе). mV — милливольты; tok — микроамперы, но часть устройств отдаёт
     * миллиамперы; знак у производителей разный, поэтому направление берём от провода и статуса, а не от знака.
     */
    fun json(procent: Int?, mV: Int?, tok: Int?, desGradusov: Int?, provod: Boolean?, zaryazhaetsya: Boolean?, teplo: Int,
             povorot: Int? = null, zamer: Int? = null): String {
        val v = mV?.takeIf { it in 2500..20000 }?.let { it / 1000.0 }
        val a = tok?.takeIf { it != Int.MIN_VALUE && it != 0 }?.let { val x = Math.abs(it.toLong()); (if (x < 20_000) x * 1000 else x) / 1e6 }
        val w = if (v != null && a != null) v * a else null
        val p = procent?.takeIf { it in 0..100 }
        val g = desGradusov?.takeIf { it in 1..1000 }?.let { it / 10.0 }
        return "{\"procent\":${p ?: "null"},\"vattchas\":${ch(p?.let { it * VATT_CHAS / 100 }, "%.1f")},\"volt\":${ch(v)},\"amper\":${ch(a)}," +
            "\"vatt\":${ch(w, "%.1f")},\"gradus\":${ch(g, "%.1f")},\"provod\":${provod ?: "null"},\"zaryazhaetsya\":${zaryazhaetsya ?: "null"},\"teplo\":$teplo," +
            "\"povorot\":${povorot ?: "null"},\"zamer\":${zamer ?: "null"}}"
    }

    fun seychas(ctx: Context?): String {
        val now = System.currentTimeMillis()
        val povorot = Hub.povoroty.zaMinutu(now); val zamer = Hub.povoroty.zamer(now)
        if (ctx == null) return json(null, null, null, null, null, null, Hub.teplo, povorot, zamer)
        return try {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            fun e(k: String): Int? = i?.getIntExtra(k, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }
            val shkala = e(BatteryManager.EXTRA_SCALE)?.takeIf { it > 0 } ?: 100
            val tok = try {
                ctx.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            } catch (x: Exception) { null }
            json(e(BatteryManager.EXTRA_LEVEL)?.let { it * 100 / shkala }, e(BatteryManager.EXTRA_VOLTAGE), tok, e(BatteryManager.EXTRA_TEMPERATURE),
                e(BatteryManager.EXTRA_PLUGGED)?.let { it != 0 },
                e(BatteryManager.EXTRA_STATUS)?.let { it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL }, Hub.teplo, povorot, zamer)
        } catch (x: Exception) {
            json(null, null, null, null, null, null, Hub.teplo, povorot, zamer)
        }
    }
}
