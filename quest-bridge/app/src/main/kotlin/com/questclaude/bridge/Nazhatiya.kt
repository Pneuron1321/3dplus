package com.questclaude.bridge

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.Window

/**
 * 2.8.40 (Александр 22.12: «если 90 секунд ничего не нажимаю по нашим окнам моста и Termux — фокус сам на Мост 3»): когда он
 * последний раз нажимал в окнах моста (пульт, терминал, чат…). Мост 3 спрашивает через дверь Струн (KOD_NAZHATIE) и сам решает,
 * что отдавать эфиру; набор в Termux сообщают уши. Чужие окна (браузер) не слушаем — его решение: не нужно.
 */
object Nazhatiya {
    @Volatile var ms = 0L; private set
    fun nazhal(now: Long = System.currentTimeMillis()) { ms = now }
}

/** Окна моста: любое нажатие, клавиша или стик в них — «снаружи Моста 3». */
class Prilozhenie : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) {
                val w = a.window ?: return
                val bylo = w.callback ?: return
                if (bylo !is Slushatel) w.callback = Slushatel(bylo)
            }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private class Slushatel(private val k: Window.Callback) : Window.Callback by k {
        override fun dispatchTouchEvent(e: MotionEvent?): Boolean {
            if (e?.actionMasked == MotionEvent.ACTION_DOWN) Nazhatiya.nazhal()
            return k.dispatchTouchEvent(e)
        }
        override fun dispatchKeyEvent(e: KeyEvent?): Boolean {
            if (e?.action == KeyEvent.ACTION_DOWN) Nazhatiya.nazhal()
            return k.dispatchKeyEvent(e)
        }
        // методы с телом по умолчанию Kotlin сам не передаёт
        override fun onProvideKeyboardShortcuts(d: MutableList<KeyboardShortcutGroup>?, m: Menu?, id: Int) =
            k.onProvideKeyboardShortcuts(d, m, id)
        override fun onPointerCaptureChanged(est: Boolean) = k.onPointerCaptureChanged(est)
    }
}
