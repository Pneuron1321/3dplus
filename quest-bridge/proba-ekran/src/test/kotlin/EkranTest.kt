import android.app.Activity
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import com.questclaude.bridge.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EkranTest {
    private val out = File(System.getProperty("ekran.out")).apply { mkdirs() }

    private fun vse(v: View, f: (View) -> Unit) { f(v); if (v is ViewGroup) for (i in 0 until v.childCount) vse(v.getChildAt(i), f) }

    /** Кнопки, которые не видны целиком по ширине окна: надпись и сколько процентов ширины видно. */
    private fun obrezannye(koren: View): List<String> {
        val l = ArrayList<String>()
        vse(koren) { v ->
            var listaetsya = false; var q = v.parent
            while (q is View) { if (q is android.widget.HorizontalScrollView) listaetsya = true; q = q.parent }
            if (v is Button && v.isShown && !listaetsya) {
                // видимая часть по всем предкам (только по ширине)
                var x0 = 0; var x1 = v.width; var x = 0; var p: View = v
                while (p.parent is View) {
                    val r = p.parent as ViewGroup
                    x0 += p.left - r.scrollX; x1 += p.left - r.scrollX
                    val pl = if (r.clipToPadding) r.paddingLeft else 0; val pr = if (r.clipToPadding) r.paddingRight else 0
                    x0 = maxOf(x0, pl); x1 = minOf(x1, r.width - pr); p = r
                }
                val dolya = if (v.width == 0) 0 else maxOf(0, x1 - x0) * 100 / v.width
                if (dolya < 100) l += "«${v.text.toString().replace("\n", " ")}» видно $dolya %"
            }
        }
        return l
    }

    private fun okno(w: Int, h: Int, dpi: Int): Pair<org.robolectric.android.controller.ActivityController<MainActivity>, ViewGroup> {
        RuntimeEnvironment.setQualifiers("w${w * 160 / dpi}dp-h${h * 160 / dpi}dp-${dpi}dpi")
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, MainActivity::class.java))
        val c = Robolectric.buildActivity(MainActivity::class.java)
        c.get().setTheme(android.R.style.Theme_DeviceDefault)
        c.create().start().resume().visible()
        return c to c.get().findViewById<ViewGroup>(android.R.id.content)
    }

    private fun razlozhit(koren: ViewGroup, w: Int, h: Int) {
        val ws = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY); val hs = View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        repeat(2) { koren.measure(ws, hs); koren.layout(0, 0, w, h) }
    }

    private fun knopka(koren: View, nachalo: String): Button {
        var b: Button? = null
        vse(koren) { v -> if (v is Button && v.isShown && v.text.contains(nachalo)) b = b ?: v }
        return b ?: error("нет кнопки «$nachalo»")
    }

    private fun kartinka(koren: ViewGroup, imya: String) {
        val vnutri = (koren.getChildAt(0) as ViewGroup).getChildAt(0)
        val b = Bitmap.createBitmap(vnutri.width, vnutri.height, Bitmap.Config.ARGB_8888)
        val k = Canvas(b); k.drawColor(0xFF202124.toInt()); vnutri.draw(k)
        File(out, "$imya.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Экран целиком при ширине [w]: все шторки открыты, ни одна кнопка не уехала за край. */
    private fun snyat(imya: String, w: Int, h: Int, dpi: Int) {
        val (c, koren) = okno(w, h, dpi)
        val otkryty = ArrayList<Button>()
        vse(koren) { v -> if (v is Button && v.isShown && v.text.endsWith("▸")) otkryty += v }
        otkryty.forEach { it.performClick() }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        razlozhit(koren, w, h)
        val o = obrezannye(koren)
        val vnutri = (koren.getChildAt(0) as ViewGroup).getChildAt(0)
        println("ЭКРАН $imya $w×$h dpi $dpi: столбец ${vnutri.width}×${vnutri.height}; шторок ${otkryty.size}; обрезаны: $o")
        kartinka(koren, imya)
        c.pause().stop().destroy()
        org.junit.Assert.assertTrue("$imya: за краем $o", o.isEmpty())
    }

    @Test fun shirokoe() = snyat("shirokoe", 1024, 640, 160)
    @Test fun srednee() = snyat("srednee", 700, 640, 160)
    @Test fun uzkoe() = snyat("uzkoe", 500, 640, 160)
    @Test fun ochenUzkoe() = snyat("ochen-uzkoe", 380, 640, 160)
    @Test fun plotnoe() = snyat("plotnoe", 1000, 1300, 320)

    /** Нажимаем новые кнопки по-настоящему: камера, вход и впуск гостей, четыре переключателя языка. */
    @Test fun nazhatiya() {
        val dir = RuntimeEnvironment.getApplication().filesDir
        val (c, koren) = okno(1024, 640, 160)
        fun est(t: String) = org.junit.Assert.assertTrue("нет «$t»", run { var d = false; vse(koren) { v -> if (v is TextView && v.isShown && v.text.contains(t)) d = true }; d })
        fun tik() = org.robolectric.shadows.ShadowLooper.idleMainLooper(1100, java.util.concurrent.TimeUnit.MILLISECONDS)
        // камера до захвата — запоминается в файле
        knopka(koren, "СКРЫТЬ КАМЕРУ").performClick(); est("КАМЕРА СКРЫТА")
        org.junit.Assert.assertEquals("skryt", com.questclaude.bridge.Kamera.vidZaranee(dir).rezhim)
        razlozhit(koren, 1024, 640); kartinka(koren, "kamera-skryta")
        knopka(koren, "ПОКАЗАТЬ КАМЕРУ").performClick(); est("СКРЫТЬ КАМЕРУ")
        org.junit.Assert.assertEquals("ugol", com.questclaude.bridge.Kamera.vidZaranee(dir).rezhim)
        // гости: захвата нет → сказать; есть захват, Плюс не запущен → сказать; всё есть → событие скрипту
        knopka(koren, "ОТКРЫТЬ ВХОД").performClick(); tik(); est("сначала «ВСЁ СРАЗУ»")
        val g = com.questclaude.bridge.Gosti(dir) { null }
        com.questclaude.bridge.Hub.gosti = g
        knopka(koren, "ОТКРЫТЬ ВХОД").performClick(); tik(); est("Плюс не запущен")
        com.questclaude.bridge.Hub.knopki.otvet(-1, 0)                       // уши спросили кнопки — на связи
        val n = com.questclaude.bridge.Hub.knopki.poslednee
        knopka(koren, "ОТКРЫТЬ ВХОД").performClick(); est("ОТКРЫВАЮ ВХОД")
        org.junit.Assert.assertTrue(com.questclaude.bridge.Hub.knopki.otvet(n, 0).contains("gosti_start"))
        g.start(); g.adres("https://proverka-stenda.example.com"); tik(); est("ВХОД ДЛЯ ГОСТЕЙ ОТКРЫТ"); est("#k=••••")
        val svyaz = object : com.questclaude.bridge.Komnata.Svyaz { override fun tekst(json: String) {}; override fun zakryt(prichina: String) {} }
        val gk = g.ssylkaGostya()!!.substringAfter("#k=")
        fun prishel(imya: String) { org.junit.Assert.assertNotNull(g.komnata.vhod(svyaz, gk, imya, false, true)) }
        prishel("Макс"); prishel("Лена"); tik()
        est("ВПУСТИТЬ ГОСТЕЙ: Макс, Лена — ждут")
        razlozhit(koren, 1024, 640); kartinka(koren, "gosti-zhdut")
        knopka(koren, "ВПУСТИТЬ ГОСТЕЙ").performClick(); tik(); est("Гости: вошли Макс, Лена")
        org.junit.Assert.assertEquals(2, g.komnata.vnutri().size)
        // голос каждого гостя: в эфир / только мне в ухо / выключен — у каждого свой ряд
        est("Голос гостя Макс: в эфире"); est("Голос гостя Лена: в эфире")
        val maks = g.komnata.vnutri().first { it.imya == "Макс" }; val lena = g.komnata.vnutri().first { it.imya == "Лена" }
        knopka(koren, "ТОЛЬКО МНЕ В УХО").performClick(); est("Голос гостя Макс: слышишь только ты")
        org.junit.Assert.assertEquals("uho", maks.golosKuda); org.junit.Assert.assertEquals("efir", lena.golosKuda)
        val vykl = ArrayList<Button>(); vse(koren) { v -> if (v is Button && v.isShown && v.text == "🔇 ВЫКЛ") vykl += v }
        org.junit.Assert.assertEquals(2, vykl.size); vykl[1].performClick(); est("Голос гостя Лена: выключен")
        razlozhit(koren, 1024, 640); kartinka(koren, "golosa-gostej")
        razlozhit(koren, 420, 640); org.junit.Assert.assertEquals(emptyList<String>(), obrezannye(koren)); razlozhit(koren, 1024, 640)
        knopka(koren, "В ЭФИР").performClick(); org.junit.Assert.assertEquals("efir", maks.golosKuda)
        g.komnata.uhod(lena); tik(); org.junit.Assert.assertFalse(run { var d = false; vse(koren) { v -> if (v is TextView && v.text.contains("Лена:")) d = true }; d })
        // язык: четыре переключателя
        knopka(koren, "СОВЕДУЩАЯ В ЭФИР ПО-АНГЛИЙСКИ: выкл").performClick(); est("ПО-АНГЛИЙСКИ: ВКЛ")
        est("ПЕРЕВОД НА РУССКИЙ: ВКЛ — Плюс говорит после её слов")                       // её английский у него в ушах — по очереди
        knopka(koren, "ЕЁ АНГЛИЙСКИЙ МНЕ В УШИ: ВКЛ").performClick()                          // 2.8.44: никто не слышит обоих — вместе
        est("МНЕ В УШИ: выкл — слышат только зрители"); est("ПЕРЕВОД НА РУССКИЙ: ВКЛ — Плюс говорит сразу, вместе с ней")
        knopka(koren, "ТОЛЬКО МНЕ В УШИ").performClick(); est("И В ЭФИРЕ"); est("Плюс говорит после её слов"); est("слышат только эфир и гости")
        knopka(koren, "И В ЭФИРЕ").performClick(); est("ТОЛЬКО МНЕ В УШИ"); est("сразу, вместе с ней")
        knopka(koren, "ПЕРЕВОД НА РУССКИЙ: ВКЛ").performClick(); est("ПЕРЕВОД НА РУССКИЙ: выкл"); est("слышат только эфир и гости")
        knopka(koren, "ПЕРЕВОД НА РУССКИЙ: выкл").performClick(); est("сразу, вместе с ней")
        org.junit.Assert.assertEquals("{\"angl\":true,\"angl_uho\":false,\"perevod\":true,\"perevod_efir\":false}", com.questclaude.bridge.Hub.yazyk.json())
        razlozhit(koren, 1024, 640); kartinka(koren, "angliyskiy")
        // закрыть вход — держать
        knopka(koren, "ВХОД ДЛЯ ГОСТЕЙ ОТКРЫТ").performLongClick(); Thread.sleep(300); tik(); est("ОТКРЫТЬ ВХОД ДЛЯ ГОСТЕЙ"); est("вход закрыт")
        org.junit.Assert.assertTrue(com.questclaude.bridge.Hub.knopki.otvet(n, 0).contains("gosti_stop"))
        com.questclaude.bridge.Hub.gosti = null
        c.pause().stop().destroy()
    }
}
