package com.questclaude.bridge

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * «Плюс · Трек» (Александр 16.12: «открыть трек Плюса и видеть его целиком — каждый инструмент на своём месте; убирать и
 * добавлять руками, как профессионалы; продолжать с телефона»). Панель — веб-страница `trek server` в шлеме (127.0.0.1:8774,
 * `plus` поднимает сам); окно её открывает: шкала тактов, дорожки, клипы, звук, правка, «Плюсу». Звук из файлов шлема —
 * выбор файла; запись голоса — микрофон шлема (127.0.0.1 — защищённый адрес, страница может писать).
 * «📱 НА ТЕЛЕФОН» — дверь plus.local:8770/trek без срока (16.12), рядом «КОПИРОВАТЬ»: айфон открывает её и сам уходит на
 * панель с ключом (ключ на экране шлема не показываем — он в кадре эфира). Логика без Android — [TrekDver].
 */
class TrekOkno : Activity() {
    private var web: WebView? = null
    private var stroka: TextView? = null
    private val ruka = Handler(Looper.getMainLooper())
    @Volatile private var otkryt = false
    private var fayly: ValueCallback<Array<Uri>>? = null
    private var zhdyotMik: PermissionRequest? = null
    private val snova = Runnable { if (!otkryt) web?.loadUrl(TrekDver.ADRES) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val ctx = this
        val ves = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(14, 15, 18)) }
        val ryad = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8, 4, 8, 4) }
        val tel = Button(ctx).apply {
            text = "📱 НА ТЕЛЕФОН"; textSize = 15f; isAllCaps = false
            setTextColor(Color.rgb(242, 194, 48)); setBackgroundColor(Color.rgb(29, 32, 39))
            setOnClickListener { naTelefon() }
        }
        ryad.addView(tel)
        // 16.12: ссылка двери (без ключа) и «КОПИРОВАТЬ» рядом; «✕» — закрыть дверь
        ssylka = TextView(ctx).apply { setTextColor(Color.rgb(233, 230, 221)); textSize = 16f; setPadding(16, 0, 8, 0); setTextIsSelectable(true) }
        kop = Button(ctx).apply {
            text = Ssylka.KOPIROVAT; textSize = 14f; setTextColor(Color.rgb(20, 20, 20)); setBackgroundColor(Color.rgb(242, 194, 48))
            setOnClickListener { kopirovat() }
        }
        zakr = Button(ctx).apply {
            text = "✕"; textSize = 15f; minWidth = 0; minimumWidth = 0; setTextColor(Color.rgb(154, 160, 172)); setBackgroundColor(Color.rgb(29, 32, 39))
            setOnClickListener { zakrytDver() }
        }
        ryad.addView(ssylka); ryad.addView(kop); ryad.addView(zakr)
        stroka = TextView(ctx).apply { setTextColor(Color.rgb(154, 160, 172)); textSize = 14f; setPadding(16, 0, 0, 0); text = "Плюс · Трек" }
        ryad.addView(stroka)
        pokazatSsylku()
        val w = WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(Color.rgb(14, 15, 18))
            isFocusable = true; isFocusableInTouchMode = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String) {
                    if (url.startsWith(TrekDver.ADRES)) { otkryt = true; stroka?.text = "Плюс · Трек — правь руками; «Плюсу» — сказать ему" }
                }
                override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                    if (!r.isForMainFrame) return
                    otkryt = false
                    v.loadDataWithBaseURL(null, TrekDver.podskazka(e.description?.toString().orEmpty()), "text/html", "utf-8", null)
                    stroka?.text = "панель трека не отвечает — пробую снова через 5 с"
                    ruka.removeCallbacks(snova); ruka.postDelayed(snova, 5000)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                    fayly?.onReceiveValue(null)
                    fayly = cb
                    val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*")).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    return try { startActivityForResult(Intent.createChooser(i, "Звук на панель"), FAYL); true }
                    catch (e: Exception) { fayly = null; false }
                }
                override fun onPermissionRequest(r: PermissionRequest) {
                    // только своя панель (127.0.0.1) и только микрофон
                    if (!TrekDver.svoj(r.origin?.toString()) || !r.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) { r.deny(); return }
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                        r.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                    else { zhdyotMik = r; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MIK) }
                }
            }
        }
        web = w
        ves.addView(ryad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ves.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(ves)
        w.loadUrl(TrekDver.ADRES)
    }

    private var ssylka: TextView? = null
    private var kop: Button? = null
    private var zakr: Button? = null

    private fun naTelefon() {
        val k = CaptureService.kamera
        if (k == null) { stroka?.text = "Телефон: сначала «Начать захват» (или «ВСЁ СРАЗУ») в главном окне."; return }
        stroka?.text = "Открываю дверь для телефона…"
        thread(isDaemon = true) {
            val t = k.dverTreka()
            ruka.post { stroka?.text = t; pokazatSsylku() }
        }
    }

    private fun zakrytDver() {
        val k = CaptureService.kamera ?: return
        thread(isDaemon = true) { val t = k.zakrytDverTreka(); ruka.post { stroka?.text = t; pokazatSsylku() } }
    }

    /** Ссылка видна, только когда дверь открыта; ключа в ней нет — можно и в кадре. */
    private fun pokazatSsylku() {
        val s = CaptureService.kamera?.ssylkaTreka()
        val v = if (s != null) android.view.View.VISIBLE else android.view.View.GONE
        ssylka?.text = s.orEmpty(); ssylka?.visibility = v; kop?.visibility = v; zakr?.visibility = v
    }

    private fun kopirovat() {
        val s = CaptureService.kamera?.ssylkaTreka() ?: return
        try {
            getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("ссылка", s))
            kop?.text = "СКОПИРОВАНО ✓"
        } catch (e: Exception) { kop?.text = "НЕ ВЫШЛО" }
        ruka.postDelayed({ kop?.text = Ssylka.KOPIROVAT }, 2500)
    }

    @Deprecated("Activity API")
    override fun onActivityResult(kod: Int, rez: Int, data: Intent?) {
        if (kod == FAYL) {
            val cb = fayly; fayly = null
            val u: Array<Uri>? = if (rez != RESULT_OK || data == null) null else data.clipData?.let { c -> Array(c.itemCount) { c.getItemAt(it).uri } }
                ?: data.data?.let { arrayOf(it) }
            cb?.onReceiveValue(u)
            return
        }
        @Suppress("DEPRECATION") super.onActivityResult(kod, rez, data)
    }

    override fun onRequestPermissionsResult(kod: Int, p: Array<out String>, rez: IntArray) {
        if (kod == MIK) {
            val r = zhdyotMik; zhdyotMik = null
            if (rez.firstOrNull() == PackageManager.PERMISSION_GRANTED) r?.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else r?.deny()
            return
        }
        super.onRequestPermissionsResult(kod, p, rez)
    }

    override fun onDestroy() {
        ruka.removeCallbacks(snova)
        fayly?.onReceiveValue(null); fayly = null
        web?.let { try { it.stopLoading(); it.destroy() } catch (e: Exception) { } }
        web = null
        super.onDestroy()
    }

    private companion object { const val FAYL = 41; const val MIK = 42 }
}

/** Дверь панели трека для телефона и страницы окна — без Android (стенд — TrekOknoTest). */
object TrekDver {
    /** `trek server` в шлеме: панель для окна — 127.0.0.1 без ключа; домашняя сеть — /k/КЛЮЧ/. */
    const val PORT = 8774
    const val ADRES = "http://127.0.0.1:$PORT/"
    /** Дверь plus.local:8770/trek — без срока (16.12): «навсегда» = 10 лет, помнится файлом в папке камеры. */
    const val NAVSEGDA_SEK = 315_360_000
    const val FAYL = "trek-dver"
    @Volatile var otkrytaDo = 0L

    fun navsegda(dir: java.io.File): Boolean = java.io.File(dir, FAYL).exists()
    fun zapomnit(dir: java.io.File, da: Boolean) {
        try { val f = java.io.File(dir, FAYL); if (da) f.writeText("1") else f.delete() } catch (e: Exception) { }
    }

    fun otkryta(t: Long = System.currentTimeMillis()): Boolean = t < otkrytaDo

    /** Своя ли страница просит микрофон (только панель на 127.0.0.1:8774). */
    fun svoj(origin: String?): Boolean = origin != null && (origin.trimEnd('/') == "http://127.0.0.1:$PORT")

    /** Ключ из ответа /api/kluch ({"kluch": "…", "port": 8774}); иначе null. */
    fun kluch(json: String?): String? {
        val m = Regex("\"kluch\"\\s*:\\s*\"([A-Za-z0-9_-]{16,64})\"").find(json ?: return null) ?: return null
        return m.groupValues[1]
    }

    /** Ключ у `trek server` (он отдаёт его только 127.0.0.1 — мосту). */
    fun kluchIzShlema(adres: String = ADRES): String? = try {
        val c = URL(adres + "api/kluch").openConnection() as HttpURLConnection
        c.connectTimeout = 1500; c.readTimeout = 2500
        try { if (c.responseCode == 200) kluch(c.inputStream.bufferedReader().readText()) else null } finally { c.disconnect() }
    } catch (e: Exception) { null }

    /** Панель для телефона: http://IP:8774/k/КЛЮЧ/ */
    fun ssylka(ip: String, kluch: String): String = "http://$ip:$PORT/k/$kluch/"

    /** Страница двери: сразу уводит на панель с ключом (её и сохранять на экран «Домой»); закрыта или шлем молчит — говорит. */
    fun stranica(ip: String?, kluch: String?, t: Long = System.currentTimeMillis()): String {
        if (!otkryta(t)) return zakryto("Дверь закрыта: в шлеме в окне «Плюс · Трек» нажми «📱 НА ТЕЛЕФОН».")
        if (ip == null) return zakryto("Шлем не в Wi-Fi.")
        if (kluch == null) return zakryto("Панель трека в шлеме не отвечает: Плюс не запущен? Открой Termux в шлеме.")
        val s = ssylka(ip, kluch)
        return """<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer"><meta http-equiv="refresh" content="0;url=$s"><title>Плюс · Трек</title>
<style>body{margin:0;background:#0E0F12;color:#E9E6DD;font:18px/1.5 -apple-system,system-ui,sans-serif;padding:28px}a{color:#F2C230}</style></head><body>
<p>Открываю панель трека…</p><p><a href="$s">Открыть панель</a></p>
<p style="color:#9AA0AC;font-size:15px">На панели: Поделиться → «На экран Домой» — дальше открывай оттуда, дверь больше не нужна.</p>
<script>location.replace(${FrameServer.json(s)})</script></body></html>"""
    }

    private fun zakryto(t: String) = """<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Плюс · Трек</title><style>body{margin:0;background:#0E0F12;color:#E9E6DD;font:18px/1.5 -apple-system,system-ui,sans-serif;padding:28px}</style></head>
<body><p>$t</p></body></html>"""

    /** Окно: панель не отвечает — что сделать. */
    fun podskazka(oshibka: String): String {
        val o = oshibka.replace("&", "&amp;").replace("<", "&lt;").take(120)
        return """<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0;background:#0E0F12;color:#EEF2F7;font:20px/1.5 sans-serif;padding:24px}h1{font-size:26px;color:#F2C230;margin:0 0 12px}
code{background:#171A20;border-radius:8px;padding:4px 8px;color:#7BE0A0}p{margin:0 0 14px}small{color:#8B93A1}</style></head><body>
<h1>Панель трека не отвечает</h1>
<p>Её поднимает Плюс (<code>trek server</code>) при запуске. Плюс не запущен — открой Termux.</p>
<p>Плюс работает, а панели нет — скажи ему: «подними панель трека».</p>
<p><small>Пробую снова каждые 5 секунд. ${if (o.isNotEmpty()) "($o)" else ""}</small></p></body></html>"""
    }
}
