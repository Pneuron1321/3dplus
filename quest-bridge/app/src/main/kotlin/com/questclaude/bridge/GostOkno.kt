package com.questclaude.bridge

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Окно «Плюс · Гость» (2.8.31, Александр 14.12: «небольшое окно, в котором я видел бы камеру гостя; не в мосте 2, а
 * отдельным окном, как чат, поставить где угодно; чтобы не нагружало шлем, минимально»).
 * Нагрузка: свой аппаратный декодер гостя рисует прямо в поверхность окна (SurfaceView) — без GL, без копий кадров и
 * без перекодирования; работает, только пока поверхность есть (окно видно). Закрыл или свернул — декодер отпущен.
 * И без эфира. Гостей несколько — «▶» листает (имя и номер сверху; говорит — имя зелёное). Оформления — минимум.
 */
class GostOkno : Activity(), SurfaceHolder.Callback {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var koren: FrameLayout
    private lateinit var video: SurfaceView
    private lateinit var imya: TextView
    private lateinit var sled: Button
    private lateinit var status: TextView
    private var poverhnost: Surface? = null
    private var kogo = -1
    private var vw = 0
    private var vh = 0
    private var pokazanoBylo = -1L
    private var tishinaTikov = 0

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        koren = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        video = SurfaceView(this).also { it.holder.addCallback(this) }
        koren.addView(video, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.CENTER))
        status = TextView(this).apply {
            textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(24, 16, 24, 16)
            setBackgroundColor(0x99000000.toInt())
        }
        koren.addView(status, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER))
        imya = TextView(this).apply {
            textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }
        sled = Button(this).apply {
            text = "▶"; textSize = 16f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setPadding(22, 4, 22, 4)
            setOnClickListener { listat() }
        }
        val verh = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(16, 8, 8, 0)
            addView(imya, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(sled)
        }
        koren.addView(verh, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP))
        koren.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> vpisat() }
        setContentView(koren)
    }

    override fun onStart() {
        super.onStart()
        ui.post(tik)
    }

    override fun onStop() {
        ui.removeCallbacks(tik)
        gosti()?.okno(null, -1)                                             // скрыли — декодер прочь
        super.onStop()
    }

    // ---------- поверхность ----------

    override fun surfaceCreated(h: SurfaceHolder) { poverhnost = h.surface; pokazanoBylo = -1L; podklyuchit() }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) {
        poverhnost = null
        gosti()?.okno(null, -1)
    }

    private fun gosti(): Gosti? = Hub.gosti as? Gosti

    private fun podklyuchit() {
        val s = poverhnost?.takeIf { it.isValid }
        gosti()?.okno(s, if (s != null) kogo else -1) { w, h -> ui.post { vw = w; vh = h; vpisat() } }
    }

    /** Картинка гостя целиком, с полями, по центру окна (телефон гостя бывает и стоя, и лёжа). */
    private fun vpisat() {
        val W = koren.width; val H = koren.height
        val lp = video.layoutParams as FrameLayout.LayoutParams
        val (w, h) = if (vw <= 0 || vh <= 0 || W <= 0 || H <= 0) FrameLayout.LayoutParams.MATCH_PARENT to FrameLayout.LayoutParams.MATCH_PARENT
            else GostOknoRamka.vpisat(vw, vh, W, H)
        if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; video.layoutParams = lp }
    }

    private fun listat() {
        val sp = gosti()?.dlyaOkna().orEmpty()
        if (sp.size < 2) return
        val i = sp.indexOfFirst { it.id == kogo }
        kogo = sp[(i + 1) % sp.size].id
        vw = 0; vh = 0; vpisat(); pokazanoBylo = -1L
        podklyuchit()
        narisovat()
    }

    private val tik = object : Runnable {
        override fun run() {
            narisovat()
            ui.postDelayed(this, 1000)
        }
    }

    private fun narisovat() {
        val g = gosti()
        val sp = g?.dlyaOkna().orEmpty()
        if (sp.none { it.id == kogo }) {                                   // ушёл / ещё никого — первый по приходу
            kogo = sp.firstOrNull()?.id ?: -1
            vw = 0; vh = 0; vpisat(); pokazanoBylo = -1L
        }
        podklyuchit()
        val u = sp.firstOrNull { it.id == kogo }
        imya.text = if (u == null) "" else u.imya + if (sp.size > 1) "  ${sp.indexOf(u) + 1}/${sp.size}" else ""
        imya.setTextColor(if (u?.govorit == true) 0xFF53FC18.toInt() else Color.WHITE)
        sled.visibility = if (sp.size > 1) View.VISIBLE else View.GONE
        val pok = g?.oknoPokazano ?: 0L
        tishinaTikov = if (pok != pokazanoBylo) 0 else tishinaTikov + 1
        pokazanoBylo = pok
        val t = GostOknoRamka.status(g != null, u?.imya, u?.kamera ?: false, u?.kameraZapret ?: false, pok > 0, tishinaTikov)
        status.text = t
        status.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
    }
}

/** Простые решения окна «Плюс · Гость» — на обычной JVM (GostOknoTest). */
object GostOknoRamka {
    /** Размер картинки [w]×[h], вписанной в [W]×[H] целиком. */
    fun vpisat(w: Int, h: Int, W: Int, H: Int): Pair<Int, Int> {
        val m = minOf(W.toFloat() / w, H.toFloat() / h)
        return maxOf(1, (w * m).toInt()) to maxOf(1, (h * m).toInt())
    }

    /** Надпись поверх картинки («» — картинка идёт). [tishina] — секунд подряд без новых кадров. */
    fun status(komnata: Boolean, imya: String?, kamera: Boolean, zapret: Boolean, bylKadr: Boolean, tishina: Int): String = when {
        !komnata -> "Гости закрыты — мост не запущен"
        imya == null -> "Гостей пока нет"
        zapret -> "$imya: камера выключена модератором"
        !kamera -> "$imya: камера выключена"
        !bylKadr -> "$imya: жду картинку…"
        tishina >= 3 -> "$imya: картинка не идёт (связь?)"
        else -> ""
    }
}
