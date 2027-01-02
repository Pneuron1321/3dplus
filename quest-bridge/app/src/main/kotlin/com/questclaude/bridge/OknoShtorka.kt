package com.questclaude.bridge

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * Шторка окна камеры (2.8.13, Александр 24.11, скетч от руки: у каждого края по паре стрелок — внутрь и наружу).
 * «◀▶ ОКНО КАМЕРЫ» — открывает и закрывает. Внутри два одинаковых креста из кнопок одного размера:
 *  1) «Обрезать края» — как крест «сдвинуть», только у каждого края пара стрелок (2.8.16, Александр 25.11: «стрелочка не
 *     одинарная, а 2»): сверху ▲ над ▼, снизу ▲ над ▼, слева ◀ ▶, справа ◀ ▶. Стрелка — куда сдвинется этот край:
 *     внутрь окна — срезать 5 %, наружу — вернуть 5 % (Kamera.vid srez, до 45 %). В середине — «ПОЛНЫЙ КАДР»:
 *     все края назад. Срез работает и без вырезанного фона; окно у края кадра само уходит за край на срезанное
 *     (Okno.sdvigObrezki) — видимая картинка остаётся вплотную. Сколько срезано — строкой под крестом (в 2.8.13 эта
 *     строка стояла в середине креста и разносила стрелки — «белиберда»);
 *  2) «Сдвинуть всё окно» — ◀ ▲ ▼ ▶ на 2 % кадра (как `kamera sdvin`, окно становится «своим»), ⟲ — на место
 *     (угол справа внизу).
 * 2.8.42 (Александр 24.12: «можно уменьшить ширину с обеих сторон, обрезать можно, а вернуть назад нельзя»): крест был
 * из клеток постоянного размера, и в узком окне моста за край уезжали ровно две крайние стрелки — «вернуть слева» и
 * «вернуть справа» (проверено настоящей разметкой Android: в окне 500 точек от них видно 3 %). Клетка теперь — по ширине
 * окна. Стрелка «вернуть» возвращает и то, что режет форма окна; яркая — есть что вернуть, бледная — с этой стороны
 * картинка уже вся.
 */
class OknoShtorka(private val ctx: Context, private val soobshchit: (String) -> Unit) {
    private var otkryta = false
    private val zagolovok = Button(ctx).apply { textSize = 20f; setOnClickListener { otkryt(!otkryta) } }
    private val kraya = TextView(ctx).apply { textSize = 14f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(0, 6, 0, 0) }

    /** Кнопка-стрелка: квадратная, крупная. */
    private fun strelka(t: String, d: () -> Unit) = Button(ctx).apply {
        text = t; textSize = 24f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(0, 0, 0, 0)
        setOnClickListener { d() }
    }

    /** Кнопка в середине креста: слова в две строки, без полей, чтобы влезли в ту же клетку. */
    private fun seredina(t: String, d: () -> Unit) = Button(ctx).apply {
        text = t; textSize = 12f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(2, 2, 2, 2); maxLines = 2
        setOnClickListener { d() }
    }

    /** Крест из клеток одного размера: ряды сверху вниз, null — пустая клетка. Клетка — по ширине окна (2.8.42). */
    private fun krest(vararg ryady: List<View?>): LinearLayout {
        val vRyadu = ryady.maxOf { it.size }
        val kletki = ArrayList<View>()
        val krest = object : LinearLayout(ctx) {
            private var tek = 0
            override fun onMeasure(ws: Int, hs: Int) {
                val k = KrestRazmer.kletka(MeasureSpec.getSize(ws) - paddingLeft - paddingRight, vRyadu)
                if (k != tek) {
                    tek = k
                    for (v in kletki) {
                        v.layoutParams = LayoutParams(k, k).apply { setMargins(ZAZOR, ZAZOR, ZAZOR, ZAZOR) }
                        if (v is Button) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, if (v.maxLines == 2) KrestRazmer.slovo(k) else KrestRazmer.znak(k))
                    }
                }
                super.onMeasure(ws, hs)
            }
        }
        krest.orientation = LinearLayout.VERTICAL; krest.gravity = Gravity.CENTER_HORIZONTAL
        for (r in ryady) krest.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            for (v in r) (v ?: View(ctx)).let { kletki += it; addView(it, LinearLayout.LayoutParams(1, 1)) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return krest
    }

    private fun zagolovokKresta(t: String, sverhu: Int) = TextView(ctx).apply {
        text = t; textSize = 15f; gravity = Gravity.CENTER; setPadding(0, sverhu, 0, 4)
    }

    /** Сторона i (0 Л, 1 В, 2 П, 3 Н): +5 — срезать, −5 — вернуть. */
    private fun kray(i: Int, shag: Int) {
        val k = Hub.kamera
        if (k != null) k.vid(mapOf("srez" to "${"lvpn"[i]}:$shag"))
        else {                                                     // захвата ещё нет — только срез
            val stalo = (Math.round(Oformlenie.fonObrez[i] * 100) + shag).coerceIn(0, Math.round(Oformlenie.OBREZ_MAKS * 100))
            Oformlenie.fonUpr(mapOf("lvpn"[i].toString() to stalo.toString()))
        }
        narisovat()
    }

    /** Середина креста краёв: вся картинка камеры — срез краёв 0 и своему окну форма картинки (Kamera.vid polnyj). */
    private fun polnyj() {
        val k = Hub.kamera
        if (k != null) k.vid(mapOf("polnyj" to "1")) else Oformlenie.fonUpr(mapOf("obrez" to "0,0,0,0"))
        narisovat()
    }

    private fun sdvin(kuda: String) {
        val k = Hub.kamera ?: return soobshchit("Окно камеры: сначала «Начать захват» (или «ВСЁ СРАЗУ»).")
        k.vid(mapOf("sdvin" to "$kuda:$SHAG_SDVIGA"))
        narisovat()
    }

    private fun domoy() {
        val k = Hub.kamera ?: return soobshchit("Окно камеры: сначала «Начать захват» (или «ВСЁ СРАЗУ»).")
        k.vid(mapOf("v" to "ugol", "gde" to "pn"))
        narisovat()
    }

    private val vernut = arrayOf(strelka("◀") { kray(0, -5) }, strelka("▲") { kray(1, -5) },
        strelka("▶") { kray(2, -5) }, strelka("▼") { kray(3, -5) })
    private val srezat = arrayOf(strelka("▶") { kray(0, +5) }, strelka("▼") { kray(1, +5) },
        strelka("◀") { kray(2, +5) }, strelka("▲") { kray(3, +5) })

    private val panel = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(10, 10, 10, 20)
        setBackgroundColor(0x33FFFFFF)
        // как на скетче: крест, у каждого края пара стрелок; стрелка — куда сдвинется край (внутрь — срезать)
        addView(zagolovokKresta("ОБРЕЗАТЬ КРАЯ — стрелка двигает свой край на 5 %: внутрь — срезать, наружу — вернуть", 0))
        addView(krest(
            listOf(null, null, vernut[1], null, null),
            listOf(null, null, srezat[1], null, null),
            listOf(vernut[0], srezat[0], seredina("ПОЛНЫЙ\nКАДР") { polnyj() }, srezat[2], vernut[2]),
            listOf(null, null, srezat[3], null, null),
            listOf(null, null, vernut[3], null, null)))
        addView(kraya)
        addView(zagolovokKresta("СДВИНУТЬ ВСЁ ОКНО — на $SHAG_SDVIGA % кадра, ⟲ — на место", 24))
        addView(krest(
            listOf(null, strelka("▲") { sdvin("vverh") }, null),
            listOf(strelka("◀") { sdvin("vlevo") }, strelka("⟲") { domoy() }, strelka("▶") { sdvin("vpravo") }),
            listOf(null, strelka("▼") { sdvin("vniz") }, null)))
    }

    fun vstavit(kuda: LinearLayout) {
        kuda.addView(zagolovok)
        kuda.addView(panel)
        narisovat()
    }

    private fun otkryt(da: Boolean) {
        otkryta = da
        panel.visibility = if (da) View.VISIBLE else View.GONE
        narisovat()
    }

    fun narisovat() {
        val z = Oformlenie.fonObrez
        fun p(i: Int) = Math.round(z[i] * 100)
        zagolovok.text = "◀▶ ОКНО КАМЕРЫ: края и место" + (if (otkryta) " ▾" else " ▸")
        if (!otkryta) return
        val st = try { Hub.kamera?.status()?.let { JSONObject(it) } } catch (e: Exception) { null }
        val gde = st?.optJSONObject("kraya")
        val kart = st?.optJSONObject("kartinka")
        // 2.8.42: стрелка «вернуть» яркая, пока с этой стороны есть что вернуть
        val skryto = kart?.let { k -> listOf("sleva", "sverhu", "sprava", "snizu").map { k.optDouble(it) } } ?: z.map { it * 100.0 }
        for (i in 0..3) {
            vernut[i].alpha = if (skryto[i] >= 0.5) 1f else 0.35f
            srezat[i].alpha = if (z[i] >= Oformlenie.OBREZ_MAKS - 0.001f) 0.35f else 1f
        }
        // 2.8.16: сколько картинки не видно — с формой окна (её раньше не было видно ни тут, ни Плюсу)
        fun r(x: Double) = Math.round(x).toString()
        kraya.text = (if (st?.optString("vid") == "skryt") "камера скрыта — зрители её не видят\n" else "") + (when {
            kart == null -> if (z.all { it == 0f }) "края не срезаны" else "срезано: слева ${p(0)} %, сверху ${p(1)} %, справа ${p(2)} %, снизу ${p(3)} %"
            kart.optBoolean("celikom") -> "картинка камеры видна целиком"
            else -> "не видно картинки: слева ${r(skryto[0])} %, сверху ${r(skryto[1])} %, справа ${r(skryto[2])} %, снизу ${r(skryto[3])} %"
        }) + (gde?.let { "\nот краёв кадра: слева ${it.optDouble("sleva")} %, снизу ${it.optDouble("snizu")} %" } ?: "")
    }

    companion object {
        const val SHAG_SDVIGA = 2
        private const val ZAZOR = KrestRazmer.ZAZOR
    }
}

/** Размеры креста из кнопок — обычная JVM (KrestRazmerTest). */
object KrestRazmer {
    /** Клетка креста, точки: не больше этой. */
    const val KLETKA = 120
    /** Поле вокруг клетки с каждой стороны. */
    const val ZAZOR = 4

    /** Сторона клетки, чтобы [vRyadu] клеток влезли в [shirina] точек целиком. */
    fun kletka(shirina: Int, vRyadu: Int): Int = (shirina / maxOf(1, vRyadu) - 2 * ZAZOR).coerceIn(24, KLETKA)

    /** Размер стрелки и слов в клетке, точки. */
    fun znak(kletka: Int): Float = kletka * 0.3f
    fun slovo(kletka: Int): Float = kletka * 0.165f
}
