package com.questclaude.bridge

import android.annotation.SuppressLint
import android.app.Presentation
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Страница в эфире (2.8.30; что и где — StranicaMesto). Своя страница — WebView на своём невидимом дисплее моста
 * (VirtualDisplay без проекции: приватный, только наш; Presentation на нём), дисплей рисует в поверхность развилки —
 * эфир берёт её как окно камеры. В шлеме страницы не видно, только в эфире; звук страницы (видео) идёт как звук
 * шлема — эфир его слышит. Живёт, пока идёт эфир: эфир кончился — страница закрыта.
 *
 * /stranica: u=АДРЕС или слова (поиск) — открыть; rezhim=ves|ugol; ugol=pv|pn|lv|ln|avto; plus=5–100 (% размера Плюса,
 * пока страница видна; 15 — «меньше на 85 %»); razmer=25–70 (% ширины кадра в углу); masshtab=50–200 (%);
 * k=vniz|vverh|nazad|vpered|obnovit|skryt|pokazat|zakryt; klik=X,Y (% страницы). Без параметров — что сейчас.
 */
object Stranica {
    @Volatile var url = ""; private set
    @Volatile var rezhim = "ugol"; private set
    @Volatile var ugol: String? = null; private set
    @Volatile var plusProc = StranicaMesto.PLUS_PROC; private set
    @Volatile var dolya = StranicaMesto.DOLYA; private set
    @Volatile var masshtab = 1f; private set
    @Volatile var skryta = false; private set
    @Volatile var zagolovok = ""; private set
    @Volatile var zagruzka = 0; private set
    @Volatile var oshibka: String? = null; private set

    @Volatile private var rz: Razvilka? = null
    private val ui = Handler(Looper.getMainLooper())
    private var vd: VirtualDisplay? = null
    private var pres: Presentation? = null
    private var web: WebView? = null

    /** Эфир начался: развилка есть — можно показывать. */
    fun podklyuchit(r: Razvilka) { rz = r }

    /** Эфир кончился: страница закрыта (следующий эфир начнётся без неё), дисплей и WebView — прочь до развилки. */
    fun otklyuchit() {
        url = ""; StranicaMesto.pokaz = null
        naUi { razobrat() }
        rz?.let { try { it.stranicaUbrat() } catch (e: Exception) { } }
        rz = null
    }

    @Synchronized fun upr(q: Map<String, String>): String {
        fun d(k: String) = q[k]?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }?.trim()
        var soob: String? = null
        var nado = false                                   // экран — заново по размеру/режиму
        d("rezhim")?.let { v -> if (v in StranicaMesto.REZHIMY && v != rezhim) { rezhim = v; nado = true } }
        d("ugol")?.let { v -> ugol = if (v == "avto" || v.isEmpty()) null else v.takeIf { it in StranicaMesto.UGLY } ?: ugol }
        d("plus")?.toFloatOrNull()?.let { plusProc = Math.round(it).coerceIn(5, 100) }
        d("razmer")?.toFloatOrNull()?.let { dolya = (it / 100f).coerceIn(StranicaMesto.DOLYA_MIN, StranicaMesto.DOLYA_MAKS) }
        d("masshtab")?.toFloatOrNull()?.let { val m = (it / 100f).coerceIn(0.5f, 2f); if (m != masshtab) { masshtab = m; nado = true } }
        d("u")?.let { slova ->
            val a = StranicaMesto.adres(slova)
            if (a == null) soob = "этот адрес не показываю: только http(s) и не адреса шлема и домашней сети"
            else if (rz == null) soob = "эфира нет — страница показывается только в эфире (начни эфир и скажи снова)"
            else { url = a; skryta = false; oshibka = null; zagolovok = ""; zagruzka = 0; soob = otkryt(a) }
        }
        when (d("k")) {
            "zakryt" -> { url = ""; naUi { razobrat() }; rz?.let { try { it.stranicaUbrat() } catch (e: Exception) { } }; soob = "страница закрыта, Плюс — снова своего размера" }
            "skryt" -> { skryta = true; soob = "страница убрана из кадра (открыта — «pokazat» вернёт)" }
            "pokazat" -> { skryta = false; soob = if (url.isEmpty()) "страницы нет — открой адрес" else "страница снова в кадре" }
            "vniz", "vverh" -> soob = naWeb { w -> w.evaluateJavascript("window.scrollBy({top:${if (q["k"] == "vniz") "" else "-"}innerHeight*0.8,behavior:'smooth'})", null); "листаю" }
            "nazad" -> soob = naWeb { w -> if (w.canGoBack()) { w.goBack(); "назад" } else "назад некуда" }
            "vpered" -> soob = naWeb { w -> if (w.canGoForward()) { w.goForward(); "вперёд" } else "вперёд некуда" }
            "obnovit" -> soob = naWeb { w -> w.reload(); "обновляю" }
        }
        d("klik")?.let { xy ->
            val c = xy.split(',', ' ').mapNotNull { it.replace(',', '.').toFloatOrNull() }
            soob = if (c.size != 2) "klik=X,Y — проценты страницы" else naWeb { w -> klik(w, c[0] / 100f, c[1] / 100f); "нажала" }
        }
        if (nado && web != null) naUi { razmer() }
        obnovitPokaz()
        return status(soob)
    }

    private fun obnovitPokaz() {
        StranicaMesto.pokaz = if (url.isEmpty() || skryta || rz == null) null
            else StranicaMesto.Pokaz(rezhim, ugol, plusProc / 100f, dolya)
    }

    fun status(soob: String? = null): String {
        val r = rz
        return "{\"ok\":${oshibka == null},\"otkryta\":${url.isNotEmpty()},\"v_kadre\":${StranicaMesto.pokaz != null && (r?.stranicaKadrov ?: 0) > 0}," +
            "\"url\":${FrameServer.json(url)},\"zagolovok\":${FrameServer.json(zagolovok)},\"zagruzka\":$zagruzka," +
            "\"rezhim\":\"$rezhim\",\"ugol\":${ugol?.let { "\"$it\"" } ?: "\"avto\""},\"plus\":$plusProc,\"razmer\":${Math.round(dolya * 100)}," +
            "\"masshtab\":${Math.round(masshtab * 100)},\"skryta\":$skryta,\"efir\":${r != null}," +
            "\"oshibka\":${oshibka?.let { FrameServer.json(it) } ?: "null"}" + (soob?.let { ",\"soobshchenie\":${FrameServer.json(it)}" } ?: "") + "}"
    }

    // ---- главный поток: дисплей, Presentation, WebView ----

    private fun otkryt(a: String): String = naUi {
        val w = web
        if (w != null) { w.loadUrl(a); "открываю ${korotko(a)}" }
        else try { sozdat(a); "открываю ${korotko(a)}" } catch (e: Exception) {
            razobrat(); oshibka = "экран страницы не создался: ${e.message ?: e.javaClass.simpleName}"; oshibka!!
        }
    } ?: "мост не ответил"

    @SuppressLint("SetJavaScriptEnabled")
    private fun sozdat(a: String) {
        val r = rz ?: error("эфира нет")
        val ctx = Hub.app ?: error("мост не запущен")
        val (w, h, dpi) = StranicaMesto.ekran(rezhim, masshtab).let { Triple(it[0], it[1], it[2]) }
        val s = r.stranica(w, h)
        val dm = ctx.getSystemService(DisplayManager::class.java)
        val v = dm.createVirtualDisplay("plus-stranica", w, h, dpi, s, 0)        // флаги 0: приватный, только наш
        vd = v
        val p = Presentation(ctx, v.display)
        pres = p
        val wv = WebView(p.context)
        web = wv
        wv.setBackgroundColor(Color.WHITE)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false                              // видео на странице — само
            loadWithOverviewMode = true
            useWideViewPort = true
            userAgentString = userAgentString.replace("; wv", "")                  // часть сайтов не пускает «WebView»
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean =
                !StranicaMesto.mozhno(req.url.toString())                         // intent:, file:, домашняя сеть — нет
            override fun onPageStarted(view: WebView, u: String, f: Bitmap?) { zagruzka = 0; url = u }
            override fun onPageFinished(view: WebView, u: String) { zagruzka = 100; zagolovok = view.title.orEmpty() }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { zagruzka = p }
            override fun onReceivedTitle(view: WebView, t: String?) { zagolovok = t.orEmpty() }
        }
        p.setContentView(wv)
        p.show()
        wv.loadUrl(a)
        Pamyat.zapis("страница в эфире: ${korotko(a)} ($rezhim)")
    }

    /** Режим или масштаб сменились — экран под них (развилка — тот же размер буфера). */
    private fun razmer() {
        val r = rz ?: return
        val v = vd ?: return
        val (w, h, dpi) = StranicaMesto.ekran(rezhim, masshtab).let { Triple(it[0], it[1], it[2]) }
        try { r.stranica(w, h); v.resize(w, h, dpi) } catch (e: Exception) { oshibka = "размер страницы: ${e.message}" }
    }

    private fun razobrat() {
        try { web?.let { it.stopLoading(); it.loadUrl("about:blank"); it.destroy() } } catch (e: Exception) { }
        try { pres?.dismiss() } catch (e: Exception) { }
        try { vd?.release() } catch (e: Exception) { }
        web = null; pres = null; vd = null
        zagolovok = ""; zagruzka = 0
    }

    private fun klik(w: WebView, x: Float, y: Float) {
        val px = x.coerceIn(0f, 1f) * w.width; val py = y.coerceIn(0f, 1f) * w.height
        val t = SystemClock.uptimeMillis()
        for ((dt, a) in listOf(0L to MotionEvent.ACTION_DOWN, 60L to MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(t, t + dt, a, px, py, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            w.dispatchTouchEvent(e)
            e.recycle()
        }
    }

    private fun naWeb(f: (WebView) -> String): String = naUi { web?.let(f) ?: "страницы нет — открой адрес" } ?: "мост не ответил"

    /** Сделать на главном потоке и дождаться (до 5 с); уже на нём — сразу. */
    private fun <T> naUi(f: () -> T): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) return f()
        var r: T? = null
        val l = CountDownLatch(1)
        ui.post { try { r = f() } finally { l.countDown() } }
        return if (l.await(5, TimeUnit.SECONDS)) r else null
    }

    private fun korotko(a: String) = a.removePrefix("https://").removePrefix("http://").take(80).lowercase(Locale.ROOT)
}
