package com.questclaude.bridge

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs

/**
 * «Плюс · Терминал» (2.8.33; Александр 05.12: «стик не мотает чат в Termux», 16.12: «терминал утверждаем»): Плюс вживую —
 * тот же tmux-сеанс «plus», что в Termux, — отдельным окном моста. В шлеме ttyd (`plus` запускает его сам, только на lo)
 * показывает сеанс веб-страницей, окно её открывает. Стик (Quest шлёт его прокруткой не от мыши — Termux её не берёт)
 * здесь ловим сами и отдаём странице колесом мыши: tmux с «mouse on» листает вывод (copy-mode), вниз до конца — выходит сам.
 * Кнопки ▲▲ ▲ ▼ ▼▼ ⤓ — то же для пальцев. Печатать можно (клавиатура Quest). Логика без Android — [TerminalProkrutka].
 */
class TerminalOkno : Activity() {
    private var web: WebView? = null
    private var stroka: TextView? = null
    private val prokrutka = TerminalProkrutka()
    private val ruka = Handler(Looper.getMainLooper())
    @Volatile private var otkryt = false
    private val snova = Runnable { if (!otkryt) web?.loadUrl(TerminalProkrutka.ADRES) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val ctx = this
        val ves = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(14, 16, 20)) }
        val ryad = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8, 6, 8, 6) }
        fun knopka(t: String, n: Int) = Button(ctx).apply {
            text = t; textSize = 18f; isAllCaps = false; minWidth = 0; minimumWidth = 0
            setTextColor(Color.rgb(242, 194, 48)); setBackgroundColor(Color.rgb(28, 31, 38))
            setOnClickListener { listat(n) }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(4, 0, 4, 0) }
        }
        ryad.addView(knopka("▲▲", -TerminalProkrutka.STRANICA)); ryad.addView(knopka("▲", -2))
        ryad.addView(knopka("▼", 2)); ryad.addView(knopka("▼▼", TerminalProkrutka.STRANICA)); ryad.addView(knopka("⤓ в конец", TerminalProkrutka.V_KONEC))
        stroka = TextView(ctx).apply { setTextColor(Color.rgb(139, 147, 161)); textSize = 14f; setPadding(16, 0, 0, 0); text = "Плюс · Терминал" }
        ryad.addView(stroka)
        val w = WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            setBackgroundColor(Color.rgb(14, 16, 20))
            isFocusable = true; isFocusableInTouchMode = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String) {
                    if (url.startsWith(TerminalProkrutka.ADRES)) { otkryt = true; stroka?.text = "стик — листать; ⤓ — к последним строкам" }
                }
                override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                    if (!r.isForMainFrame) return
                    otkryt = false
                    v.loadDataWithBaseURL(null, TerminalProkrutka.podskazka(e.description?.toString().orEmpty()), "text/html", "utf-8", null)
                    stroka?.text = "терминал не отвечает — пробую снова через 5 с"
                    ruka.removeCallbacks(snova); ruka.postDelayed(snova, 5000)
                }
            }
            setOnGenericMotionListener { _, e -> stik(e) }
        }
        web = w
        ves.addView(ryad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ves.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(ves)
        w.loadUrl(TerminalProkrutka.ADRES)
    }

    /** Стик Quest — ACTION_SCROLL не от мыши: копим, целые шаги — странице. Мышь (если есть) — тоже сюда. */
    private fun stik(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_SCROLL) return false
        if (e.isFromSource(InputDevice.SOURCE_MOUSE) && otkryt) return false            // настоящую мышь WebView листает сам
        val n = prokrutka.shag(e.getAxisValue(MotionEvent.AXIS_VSCROLL))
        if (n != 0) listat(n)
        return true
    }

    private fun listat(n: Int) {
        if (!otkryt) return
        web?.evaluateJavascript(TerminalProkrutka.js(n), null)
    }

    override fun onDestroy() {
        ruka.removeCallbacks(snova)
        web?.let { try { it.stopLoading(); it.destroy() } catch (e: Exception) { } }
        web = null
        super.onDestroy()
    }
}

/** Прокрутка терминала без Android (стенд — TerminalOknoTest). */
class TerminalProkrutka(private val chuvstvo: Float = 1.6f) {
    private var akk = 0f

    /** Отклонение стика по оси прокрутки (вверх — плюс, как колесо от себя) → шаги колеса (вверх — минус); копится дробное. */
    fun shag(v: Float): Int {
        if (v.isNaN() || abs(v) < 0.05f) return 0
        akk += -v * chuvstvo
        val n = akk.toInt()
        akk -= n
        return n.coerceIn(-12, 12)
    }

    companion object {
        /** ttyd в шлеме — только на lo (127.0.0.1), порт 7681. */
        const val ADRES = "http://127.0.0.1:7681/"
        const val STRANICA = 8
        const val V_KONEC = 400

        /** Колесо мыши над терминалом (xterm.js в ttyd): с «mouse on» tmux листает; n < 0 — вверх. */
        fun js(n: Int): String {
            val k = n.coerceIn(-V_KONEC, V_KONEC)
            return "(function(n){var el=document.querySelector('.xterm-screen')||document.querySelector('.xterm');" +
                "if(!el)return 'нет терминала';var r=el.getBoundingClientRect();" +
                "for(var i=0;i<Math.abs(n);i++){el.dispatchEvent(new WheelEvent('wheel',{deltaY:n>0?100:-100,deltaMode:0," +
                "clientX:r.left+r.width/2,clientY:r.top+r.height/2,bubbles:true,cancelable:true}))}return 'ok'})($k)"
        }

        /** Страница «терминал не отвечает»: что поставить и что сказать. */
        fun podskazka(oshibka: String): String {
            val o = oshibka.replace("&", "&amp;").replace("<", "&lt;").take(120)
            return """<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0;background:#0E1014;color:#EEF2F7;font:20px/1.5 sans-serif;padding:24px}h1{font-size:26px;color:#F2C230;margin:0 0 12px}
code{background:#171A20;border-radius:8px;padding:4px 8px;color:#7BE0A0}p{margin:0 0 14px}small{color:#8B93A1}</style></head><body>
<h1>Терминал Плюса не отвечает</h1>
<p>Нужен ttyd в шлеме (Ubuntu Плюса) — раз: Плюсу <code>! apt install -y ttyd</code>, потом <code>/exit</code> — Плюс запустится и поднимет терминал сам.</p>
<p>Уже стоит — значит, Плюс сейчас не запущен: открой Termux.</p>
<p><small>Пробую снова каждые 5 секунд. ${if (o.isNotEmpty()) "(${o.lowercase(Locale.ROOT)})" else ""}</small></p></body></html>"""
        }
    }
}
