package com.questclaude.bridge

import java.net.URI
import java.net.URLEncoder
import java.util.Locale

/**
 * Страница в эфире (2.8.30, Александр 09.12: «чтобы Плюс по моему запросу мог открыть любую страницу в интернете и показать
 * в эфир на весь экран или в правом углу, там где Плюс, при этом делая его меньше на 85 % от того, какой он по размеру во
 * время запроса»). Здесь — без Android (обычная JVM — StranicaMestoTest): какой адрес можно открыть, где страница в кадре,
 * где и какой Плюс, пока она видна, и размер экрана страницы. Сам экран (WebView на своём дисплее) — Stranica, рисует —
 * Razvilka (по [pokaz]).
 *
 * «ves» — страница вместо игры во весь кадр (окно камеры, чат, субтитры, Плюс — поверх, как обычно); «ugol» — в углу, где
 * Плюс (по его месту в кадре; можно задать угол), поверх игры и плашек, под окном камеры, Плюсом и субтитрами. Плюс, пока
 * страница видна, — [Pokaz.plusK] от своего размера (по умолчанию 15 %: «меньше на 85 %»), в своём же углу; закрыли
 * страницу — снова как был.
 */
object StranicaMesto {
    const val W = 1920f
    const val H = 1080f
    val REZHIMY = setOf("ves", "ugol")
    val UGLY = setOf("pv", "pn", "lv", "ln")
    /** Плюс, пока страница видна, — доля его размера: «меньше на 85 %» → 15 %. */
    const val PLUS_PROC = 15
    /** Страница в углу — доля ширины кадра (16:9). */
    const val DOLYA = 0.42f
    const val DOLYA_MIN = 0.25f
    const val DOLYA_MAKS = 0.70f
    private const val OTSTUP = 12f

    /** Что рисовать развилке (null — страницы в кадре нет). ugol — свой угол или null (где Плюс). */
    class Pokaz(val rezhim: String, val ugol: String?, val plusK: Float, val dolya: Float)

    @Volatile var pokaz: Pokaz? = null

    /**
     * Адрес из слов Плюса: «https://…» / «http://…» — как есть; похоже на сайт («twitch.tv/x», «wikipedia.org») — https://;
     * иначе — поиск (DuckDuckGo). null — нельзя: не http(s) (file:, intent:, javascript:, data:, content:) или адрес самого
     * шлема и домашней сети (localhost, 127.*, 10.*, 192.168.*, 172.16–31.*, *.local): в эфир не уходит то, что видно только
     * дома (терминал, сам мост).
     */
    fun adres(slova: String?): String? {
        val s = slova?.trim().orEmpty()
        if (s.isEmpty()) return null
        val n = s.lowercase(Locale.ROOT)
        val u = when {
            n.startsWith("http://") || n.startsWith("https://") -> s
            Regex("^[a-z][a-z0-9+.-]*:(?!\\s)").containsMatchIn(n) && !Regex("^[^/:]+:\\d+(/|$)").containsMatchIn(n) -> return null
            Regex("^[\\p{L}0-9.-]+:\\d+(/\\S*)?$").matches(s) -> "http://$s"                  // «localhost:8766» — адрес, не поиск
            !s.contains(' ') && Regex("^[\\p{L}0-9-]+(\\.[\\p{L}0-9-]+)+(:\\d+)?(/\\S*)?$").matches(s) -> "https://$s"
            else -> POISK + URLEncoder.encode(s, "UTF-8")
        }
        return u.takeIf { mozhno(it) }
    }

    const val POISK = "https://duckduckgo.com/?q="

    /** Можно ли показать этот адрес (и перейти по ссылке на нём): только http(s) и не домашняя сеть. */
    fun mozhno(url: String): Boolean {
        val uri = try { URI(url) } catch (e: Exception) { return false }
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) return false
        val h = (uri.host ?: return false).lowercase(Locale.ROOT).trim('[', ']')
        if (h.isEmpty() || h == "localhost" || h.endsWith(".local") || h.endsWith(".localhost") || h == "0.0.0.0" || h == "::1") return false
        val ip = h.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull() ?: return true }
        if (ip != null) {
            val (a, b) = ip
            if (a == 127 || a == 10 || a == 0 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 169 && b == 254)) return false
        }
        return true
    }

    /** Угол кадра, ближайший к середине [p] (x, y, ширина, высота; от левого верхнего угла кадра [w]×[h]). */
    fun ugolPlusa(p: FloatArray, w: Float = W, h: Float = H): String =
        (if (p[0] + p[2] / 2f >= w / 2f) "p" else "l") + (if (p[1] + p[3] / 2f < h / 2f) "v" else "n")

    /** Где страница: «ves» — весь кадр; «ugol» — 16:9 шириной [dolya] кадра в углу [ugol] (отступ 12 точек 1080p). */
    fun mesto(rezhim: String, ugol: String, dolya: Float, w: Float = W, h: Float = H): FloatArray {
        if (rezhim == "ves") return floatArrayOf(0f, 0f, w, h)
        val s = h / H
        val sw = w * dolya.coerceIn(DOLYA_MIN, DOLYA_MAKS)
        val sh = sw * 9f / 16f
        val m = OTSTUP * s
        return floatArrayOf(if (ugol.startsWith("p")) w - sw - m else m, if (ugol.endsWith("v")) m else h - sh - m, sw, sh)
    }

    /**
     * Страница в углу не под окном камеры (его лицо в эфире важнее): пересекает [pomeha] (x, y, ш, в) — сдвинуть рядом с
     * окном (по ближней стороне — вбок или вверх/вниз, где сдвиг меньше и страница целиком в кадре); никак — как была.
     */
    fun obojti(r: FloatArray, pomeha: FloatArray?, w: Float = W, h: Float = H): FloatArray {
        val p = pomeha ?: return r
        if (r[0] >= p[0] + p[2] || p[0] >= r[0] + r[2] || r[1] >= p[1] + p[3] || p[1] >= r[1] + r[3]) return r
        val m = OTSTUP * h / H
        val x = if (r[0] + r[2] / 2f < p[0] + p[2] / 2f) p[0] - m - r[2] else p[0] + p[2] + m
        val y = if (r[1] + r[3] / 2f < p[1] + p[3] / 2f) p[1] - m - r[3] else p[1] + p[3] + m
        return listOf(floatArrayOf(x, r[1], r[2], r[3]), floatArrayOf(r[0], y, r[2], r[3]))
            .filter { it[0] >= 0f && it[1] >= 0f && it[0] + it[2] <= w && it[1] + it[3] <= h }
            .minByOrNull { kotlin.math.abs(it[0] - r[0]) + kotlin.math.abs(it[1] - r[1]) } ?: r
    }

    /** Плюс, пока страница видна: [k] от его размера, прижат к тому же углу своего места ([ugol] — угол кадра). */
    fun plusMalo(p: FloatArray, k: Float, ugol: String): FloatArray {
        val kk = k.coerceIn(0.05f, 1f)
        val w = p[2] * kk; val h = p[3] * kk
        return floatArrayOf(if (ugol.startsWith("p")) p[0] + p[2] - w else p[0], if (ugol.endsWith("v")) p[1] else p[1] + p[3] - h, w, h)
    }

    /**
     * Экран страницы (точки, точки, dpi): «ves» — 1920×1080 при 240 dpi (страница как на компьютере, 1280 точек CSS —
     * в кадр 1:1); «ugol» — 1280×720 при 320 dpi (640 точек CSS: крупный шрифт, читается и в уменьшенном окне).
     * [masshtab] — крупнее/мельче (0,5–2).
     */
    fun ekran(rezhim: String, masshtab: Float): IntArray {
        val m = masshtab.coerceIn(0.5f, 2f)
        return if (rezhim == "ves") intArrayOf(1920, 1080, Math.round(240 * m)) else intArrayOf(1280, 720, Math.round(320 * m))
    }
}
