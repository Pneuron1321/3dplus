package com.questclaude.bridge

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

/**
 * Пульт. «Всё сразу» — шлем не спит, уши, глаза (одно нажатие «Разрешить»),
 * Плюс в Termux. Остальные кнопки — по отдельности.
 * Открытие приложения само выключает сон шлема: после перезагрузки сюда и так
 * заходят — захват каждый раз требует согласия.
 * Без androidx: меньше APK и сборка без лишних зависимостей.
 */
class MainActivity : Activity() {

    private val requestCapture = 1
    private val requestPerms = 2
    private val requestKlipy = 3
    private var allInOne = false
    private var noEyes = false        // «без захвата»: идёт стрим, свой захват оборвал бы BeamXR
    private var sleepStatus = ""
    private var plusStatus = ""
    @Volatile private var efirStatus = ""
    @Volatile private var kameraStatus = ""
    @Volatile private var gostiStatus = ""
    private var kameraDo = 0L                  // адрес с ключом на экране — до этого времени
    @Volatile private var klipyStatus = ""
    private var klipyPokazDo = 0L              // клипы во время эфира: адрес с ключом показан до этого времени
    private lateinit var efirShtorka: EfirShtorka
    private lateinit var oknoShtorka: OknoShtorka
    private lateinit var klipShtorka: KlipShtorka
    private val ssylki = mutableListOf<Ssylka>()          // 2.8.31: полные ссылки с кнопкой «КОПИРОВАТЬ»
    private val nadpisi = mutableListOf<() -> Unit>()     // 2.8.36: кнопки, которые Плюс может переключить сам
    private val vhod = VhodGostej()                        // 2.8.42: «открыть вход для гостей», «впустить гостей»
    private lateinit var status: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            // ключ камеры — только без эфира: экран приложения попадает в кадр
            if (kameraStatus.startsWith("КАМЕРА ТЕЛЕФОНА") && System.currentTimeMillis() > kameraDo) kameraStatus = ""
            status.text = listOf(klipyEkran(), kameraStatus, gostiStatus, vhod.soobshchenie, efirStatus, Hub.karta?.kratko().orEmpty(), CaptureService.status, EarService.status, sleepStatus, plusStatus, Shlem.termuxReply)
                .filter { it.isNotEmpty() }.joinToString("\n\n")
            efirShtorka.obnovit()
            oknoShtorka.narisovat()                       // закрыта — ничего не считает
            klipShtorka.narisovat()
            ssylki.forEach { it.obnovit() }
            nadpisi.forEach { it() }
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Hub.zakryt = false                               // 2.8.14: открыли снова — снова всё как обычно
        Hub.naedineIz(filesDir)                          // 2.8.36: кнопки «наедине» и «голос Плюса» — с запомненным
        noSleep()
        status = TextView(this).apply { textSize = 20f }
        fun button(text: String, action: () -> Unit) = Button(this).apply {
            this.text = text
            setOnClickListener { action() }
        }
        // Кнопок больше, чем помещается в окно шлема (2.2.9) — окно листается.
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
            addView(status)
            addView(button("ВСЁ СРАЗУ: глаза, уши, Плюс") { allInOne = true; noEyes = false; askPermissions() })
            // 2.8.42 (Александр 24.12): «кнопки, которые могут скрыть, показать камеру, и кнопка, которая открывает вход для
            // гостей, открывает ссылку для гостей, и кнопка, которая впускает гостей» — всё рядом, наверху
            fun ryad(vararg k: Button) = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                k.forEach { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)) }
            }
            fun kameraPokaz(da: Boolean) {
                val km = Hub.kamera
                if (km != null) km.vid(mapOf("pokaz" to if (da) "1" else "0")) else Kamera.pokazZaranee(filesDir, da)
                nadpisi.forEach { it() }
            }
            val skrK = button("") { kameraPokaz(false) }
            val pokK = button("") { kameraPokaz(true) }
            nadpisi += {
                val st = Hub.kamera?.status()
                val (skryta, idyot) = if (st != null) st.contains("\"vid\":\"skryt\"") to st.contains("\"state\":\"idyot\"")
                    else (Kamera.vidZaranee(filesDir).rezhim == "skryt") to false
                val n = KnopkiKamery.nadpisi(skryta, idyot)
                if (skrK.text != n.first) skrK.text = n.first
                if (pokK.text != n.second) pokK.text = n.second
                skrK.alpha = if (skryta) 0.5f else 1f; pokK.alpha = if (skryta) 1f else 0.5f
            }
            addView(ryad(skrK, pokK))
            fun komnata() = (Hub.gosti as? Gosti)?.dlyaKnopok() ?: VhodGostej.Komnata(false, false, false, emptyList(), 0, false)
            val vhK = button("") {
                gostiStatus = ""
                if (vhod.nazhali(komnata(), Hub.knopki.slushayut())) Hub.knopki.nazhat("gosti_start")
                nadpisi.forEach { it() }
            }.apply { setOnLongClickListener {
                val g = Hub.gosti
                if (g != null && komnata().otkryta) {
                    vhod.zakryli(); Hub.knopki.nazhat("gosti_stop"); gostiStatus = "Гости: вход закрыт, ссылка больше не работает."
                    thread(isDaemon = true) { g.stop() }
                }
                true
            } }
            addView(vhK)
            // 2.8.31 (Александр 14.12): пригласить гостя прямо отсюда — ссылка с ключом копируется, на экране ключ скрыт
            ssylki += Ssylka(this@MainActivity, "ССЫЛКА ДЛЯ ГОСТЯ (пригласить в эфир):", { Ssylki.gost((Hub.gosti as? Gosti)?.ssylkaGostya()) },
                { Ssylki.podpisGost((Hub.gosti as? Gosti)?.ssylkaGostya() != null, (Hub.gosti as? Gosti)?.vpuskAvto == true) },
                net = "вход закрыт", pokaz = Ssylki::bezKlyucha).also { it.vstavit(this) }
            val vpK = button("") {
                val g = Hub.gosti as? Gosti
                gostiStatus = if (g == null || !komnata().otkryta) "Гости: сначала открой вход." else g.vpustitVseh()
                nadpisi.forEach { it() }
            }.apply { setOnLongClickListener {                    // держать — «входят сами» и обратно
                val g = Hub.gosti as? Gosti
                if (g != null && komnata().otkryta) {
                    g.upr(mapOf("chto" to "vpusk", "dop" to if (g.vpuskAvto) "ruchnoy" else "avto"))
                    gostiStatus = if (g.vpuskAvto) "Гости: теперь входят сами, как откроют ссылку." else "Гости: теперь ждут, пока впустишь."
                }
                true
            } }
            addView(vpK)
            // 2.8.42 (Александр 24.12: «кнопка, которая включает-выключает голос каждого из гостей на стрим, в эфир, или только
            // мне в ухо переключает. Или вообще выключает») — у каждого гостя внутри свой ряд из трёх кнопок
            val golosa = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(golosa)
            var kto = emptyList<Int>()
            val ryady = HashMap<Int, Pair<TextView, List<Button>>>()
            nadpisi += {
                val lyudi = (Hub.gosti as? Gosti)?.dlyaOkna().orEmpty()
                if (lyudi.map { it.id } != kto) {
                    kto = lyudi.map { it.id }
                    golosa.removeAllViews(); ryady.clear()
                    for (u in lyudi) {
                        val podpis = TextView(this@MainActivity).apply { textSize = 16f }
                        val k = GolosGostya.KNOPKI.map { (kuda, t) ->
                            button(t) { (Hub.gosti as? Gosti)?.golos(u.id, kuda); nadpisi.forEach { it() } } }
                        golosa.addView(podpis); golosa.addView(ryad(*k.toTypedArray()))
                        ryady[u.id] = podpis to k
                    }
                }
                for (u in lyudi) ryady[u.id]?.let { (podpis, k) ->
                    podpis.text = GolosGostya.podpis(u.imya, u.golosKuda, u.mikrofon)
                    GolosGostya.KNOPKI.forEachIndexed { i, (kuda, _) -> k[i].setTextColor(if (kuda == u.golosKuda) ZELYONYJ else BELYJ) }
                }
            }
            nadpisi += {
                val k = komnata(); val a = vhod.nadpisVhod(k); val b = vhod.nadpisVpustit(k)
                if (vhK.text != a) vhK.text = a
                if (vpK.text != b) vpK.text = b
                vpK.alpha = if (k.zhdut.isEmpty()) 0.6f else 1f
            }
            // 2.8.36 (Александр 19.12): «плюс плюс» — тебя нет в эфире до «копи-копи», ответ Плюса — только в ухо
            val ndK = button(Naedine.nadpisNaedine(Hub.naedine.vkl)) { Hub.naedine.upr("pereklyuchit", null) }
            // 2.8.42: включённый переключатель — зелёным: видно, что сейчас действует
            fun cvet(k: Button, vkl: Boolean) = k.setTextColor(if (vkl) ZELYONYJ else BELYJ)
            nadpisi += { Naedine.nadpisNaedine(Hub.naedine.vkl).let { if (ndK.text != it) ndK.text = it }; cvet(ndK, Hub.naedine.vkl) }
            addView(ndK)
            // 2.8.36: голос Плюса — в любом режиме (и «наедине»); телефон и соведущая — свои
            val gK = button(Naedine.nadpisGolos(Hub.naedine.golosPlusa)) {
                Hub.naedine.upr(null, "pereklyuchit")
                if (!Hub.naedine.golosPlusa) Hub.say?.stop()
            }
            nadpisi += { Naedine.nadpisGolos(Hub.naedine.golosPlusa).let { if (gK.text != it) gK.text = it }; cvet(gK, Hub.naedine.golosPlusa) }
            addView(gK)
            // 2.8.42 (Александр 24.12): соведущая в эфир по-английски, ему и гостям — по-русски в уши; четыре переключателя.
            // Последние три действуют, пока она говорит по-английски, — тогда яркие; настроить можно и заранее
            fun pereklyuchatel(klyuch: String, est: () -> Boolean, nadpis: (Boolean) -> String, vsegda: Boolean = false) {
                val k = button(nadpis(est())) { Hub.yazyk.upr(mapOf(klyuch to "pereklyuchit")); nadpisi.forEach { it() } }
                nadpisi += { nadpis(est()).let { if (k.text != it) k.text = it }; cvet(k, est()); k.alpha = if (vsegda || Hub.yazyk.angl) 1f else 0.6f }
                addView(k)
            }
            pereklyuchatel("angl", { Hub.yazyk.angl }, EfirYazyk::nadpisAngl, vsegda = true)
            pereklyuchatel("angl_uho", { Hub.yazyk.anglUho }, { EfirYazyk.nadpisUho(it, Hub.yazyk.srazu) })
            pereklyuchatel("perevod", { Hub.yazyk.perevod }, { EfirYazyk.nadpisPerevod(it, Hub.yazyk.srazu) })
            pereklyuchatel("perevod_efir", { Hub.yazyk.perevodEfir }, EfirYazyk::nadpisKuda)
            // 2.8.37 (Александр 20.12: «клип сохраняется случайно, когда я говорю — один раз запишу, как говорю»)
            fun kkNadpis(): String { val k = Hub.klipKalibr; return when {
                k.idyot() -> "🎬 КАЛИБРОВКА КЛИПА: слушаю — скажи фразу клипа один раз (нажми — отменить)"
                k.pravilo != null -> "🎬 КЛИП ОТКАЛИБРОВАН под твой голос (нажми — заново, держи — снять)"
                else -> "🎬 КАЛИБРОВКА КЛИПА: нажми и скажи фразу клипа один раз" } }
            val kkK = button(kkNadpis()) {
                val k = Hub.klipKalibr
                if (k.idyot()) { efirStatus = k.zakonchit() } else { k.nachat(); efirStatus = "Калибровка клипа: скажи фразу клипа один раз, как обычно." }
            }.apply { setOnLongClickListener { Hub.klipKalibr.sbrosit(); efirStatus = "Калибровка клипа снята — клип по прежним правилам."; true } }
            nadpisi += { kkNadpis().let { if (kkK.text != it) kkK.text = it } }
            addView(kkK)
            // 2.8.0: шторка эфира — галочки Twitch, Kick, YouTube и «начать / закончить»
            efirShtorka = EfirShtorka(this@MainActivity) { t -> efirStatus = t }.also { it.vstavit(this) }
            // 2.8.31: ссылка для TikTok LIVE Studio (источник «Ссылка») — полная, по IP, с кнопкой «КОПИРОВАТЬ»
            ssylki += Ssylka(this@MainActivity, "ССЫЛКА ДЛЯ TIKTOK LIVE STUDIO (тот же эфир, со звуком):", { Ssylki.tiktok(Kamera.ip()) },
                { Ssylki.podpisTiktok(Hub.efirZriteli != null, Hub.live?.smotryat ?: 0) }).also { it.vstavit(this) }
            // 2.8.1: отдельное окно чата (Twitch, Kick, YouTube) — поставить в поле зрения рядом с игрой
            addView(button("💬 ОКНО ЧАТА: открыть отдельным окном") {
                startActivity(Intent(this@MainActivity, ChatOkno::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            // 2.8.31 (Александр 14.12): камера гостя — отдельным небольшим окном, как чат
            addView(button("📷 ОКНО ГОСТЯ: камера гостя отдельным окном") {
                startActivity(Intent(this@MainActivity, GostOkno::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            // 2.8.33 (Александр 16.12): Плюс вживую отдельным окном — стик листает (в Termux не листал)
            addView(button("🖥 ТЕРМИНАЛ ПЛЮСА: отдельным окном, стик листает") {
                startActivity(Intent(this@MainActivity, TerminalOkno::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            // 16.12 (Александр): трек Плюса целиком — дорожки и звуки на шкале, правка руками, с телефона тоже
            addView(button("🎚 ТРЕК ПЛЮСА: панель трека отдельным окном") {
                startActivity(Intent(this@MainActivity, TrekOkno::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            addView(button("ИТОГИ ВЕЧЕРА: показать / убрать (тёмный экран в эфире)") { itogiKnopka() })
            Pleer(this@MainActivity).vstavit(this)                // мини-плеер (2.5.7): шторка под кнопкой
            addView(button("КАМЕРА ТЕЛЕФОНА: подключить айфон") { kameraKnopka() }.apply {
                setOnLongClickListener { kameraNovyKlyuch(); true }
            })
            // 2.8.8 (Александр 13.11: «добавь кнопку на включение и выключение фона»): одно нажатие — следующий режим
            lateinit var fonK: Button
            fun fonNadpis() = "ФОН КАМЕРЫ: " + when (Oformlenie.fon) { "zel" -> "зелёный вырезан"; "sin" -> "синий вырезан"; else -> "как есть" } +
                " (нажми — " + when (Oformlenie.fon) { "net" -> "вырезать зелёный"; "zel" -> "вырезать синий"; else -> "вернуть фон" } + ")"
            if (Oformlenie.fon == "net") Oformlenie.zagruzit(filesDir)          // захват ещё не включён — взять запомненное
            fonK = button(fonNadpis()) {
                Oformlenie.fonUpr(mapOf("v" to when (Oformlenie.fon) { "net" -> "zel"; "zel" -> "sin"; else -> "net" }))
                fonK.text = fonNadpis()
            }
            addView(fonK)
            // 2.8.27 (Александр 03.12: «отсвечивает в некоторых местах — вырежи эти кусочки»): блики на фоне — найти и
            // вырезать одним нажатием; есть зоны — нажатие их убирает
            lateinit var blK: Button
            fun blNadpis(t: String? = null) = t ?: if (Oformlenie.bliki.isEmpty()) "БЛИКИ НА ФОНЕ: НАЙТИ И ВЫРЕЗАТЬ"
                else "БЛИКИ НА ФОНЕ: ВЫРЕЗАНО ${Oformlenie.bliki.size} (нажми — вернуть)"
            blK = button(blNadpis()) {
                if (Oformlenie.bliki.isNotEmpty()) { Oformlenie.fonUpr(mapOf("blik" to "vykl")); blK.text = blNadpis(); return@button }
                blK.text = "БЛИКИ НА ФОНЕ: ИЩУ…"
                thread(name = "bliki", isDaemon = true) {
                    val o = Oformlenie.blikUpr("iskat")
                    runOnUiThread { blK.text = blNadpis(o?.let { "БЛИКИ: ${it.uppercase()}" }
                        ?: if (Oformlenie.bliki.isEmpty()) "БЛИКИ НА ФОНЕ: НЕ НАШЁЛ (нажми — ещё раз)" else null) }
                }
            }
            addView(blK)
            // 2.8.12 (Александр 23.11): камера зеркально — одним нажатием
            lateinit var zk: Button
            fun zNadpis() = "ЗЕРКАЛО КАМЕРЫ: " + (if (Oformlenie.zerkalo) "вкл" else "выкл") + " (нажми — " + (if (Oformlenie.zerkalo) "выключить" else "включить") + ")"
            zk = button(zNadpis()) { Oformlenie.zerkaloUpr("pereklyuchit"); zk.text = zNadpis() }
            addView(zk)
            // 2.8.13 (Александр 24.11, скетч): вместо четырёх кнопок «КРАЙ ОКНА» — шторка: края срезать и вернуть
            // стрелками внутрь/наружу, всё окно двигать ◀ ▲ ▼ ▶
            oknoShtorka = OknoShtorka(this@MainActivity) { t -> kameraStatus = t }.also { it.vstavit(this) }
            // 2.8.13 (Александр 24.11): что сохраняет «клип клип клип» — галочками
            KlipNastroyki.zagruzit(filesDir)
            KlipSlovo.zagruzit(filesDir)                 // 2.8.17: слово клипа
            klipShtorka = KlipShtorka(this@MainActivity) { t -> klipyStatus = t }.also { it.vstavit(this) }
            addView(button("КЛИП КАМЕРЫ: сохранить последние 2 минуты") { klipKnopka() })
            addView(button("КЛИПЫ: открыть на айфоне (15 минут)") { klipyKnopka() }.apply {
                setOnLongClickListener { Hub.klipy?.zakrytVse(); klipyStatus = "Клипы: страница закрыта, ключ больше не работает."; true }
            })
            // 2.8.31: постоянная ссылка клипов (без ключа) — скопировать и переслать на айфон
            ssylki += Ssylka(this@MainActivity, "ССЫЛКА НА КЛИПЫ ДЛЯ АЙФОНА:", { Ssylki.klipy(Kamera.ip()) },
                { Ssylki.podpisKlipy(Hub.klipy?.otkryta == true) }).also { it.vstavit(this) }
            addView(button("Уши и Плюс, без захвата (идёт стрим)") { allInOne = true; noEyes = true; askPermissions() })
            addView(button("Начать захват") { askCapture() })
            addView(button("Остановить захват") { stopService(Intent(this@MainActivity, CaptureService::class.java)) })
            addView(button("Включить уши («плюс плюс»)") { allInOne = false; askPermissions() })
            addView(button("Выключить уши") { stopService(Intent(this@MainActivity, EarService::class.java)) })
            addView(button("Запустить Плюса в Termux") { startPlus() })
            addView(button("Шлем засыпает как обычно") {
                Shlem.sleepAsUsual(this@MainActivity)
                sleepStatus = "Сон: как обычно (снял шлем — уснёт)."
            })
        }) })
    }

    private companion object {
        const val ZELYONYJ = 0xFF9BE7A0.toInt()
        const val BELYJ = 0xFFFFFFFF.toInt()
    }

    private fun efirIdyot() = Hub.efir?.status()?.contains("\"state\":\"off\"") == false

    /** Итоги вечера — тёмный экран во весь кадр эфира (то же, что `itogi` у Плюса). */
    private fun itogiKnopka() {
        val p = Hub.plashki
        if (p == null) { efirStatus = "Итоги: сначала «Начать захват» (или «ВСЁ СРАЗУ»)."; return }
        val vidny = try { org.json.JSONObject(p.itogi(null)).optBoolean("vidny") } catch (e: Exception) { false }
        p.itogi(mapOf("pokaz" to if (vidny) "0" else "1"))
        efirStatus = when {
            vidny -> "Итоги убраны — в эфире снова игра."
            efirIdyot() -> "Итоги вечера — в эфире. Убрать — та же кнопка."
            else -> "Итоги включены — появятся в эфире, когда он начнётся."
        }
    }

    /**
     * Подключить айфон: на 2 минуты открывается страница http://plus.local:8770 — в Safari кнопки
     * «Добавить в Moblin» и «Добавить в Larix». Ключ камеры живёт только на этой странице (на экране шлема — нет: он в кадре).
     * Долгое нажатие — новый ключ (если старый засветился).
     */
    private fun kameraKnopka() {
        val k = CaptureService.kamera
        if (k == null) { kameraStatus = "Камера: сначала «Начать захват» (или «ВСЁ СРАЗУ»)."; return }
        kameraStatus = "Камера: открываю страницу…"
        thread(isDaemon = true) {
            kameraStatus = k.stranicaTekst()
            kameraDo = System.currentTimeMillis() + 120_000
        }
    }

    /** Клип камеры (2.5.9): последние 2 минуты видео телефона как пришли — в «Фильмы/Plus». */
    private fun klipKnopka() {
        val k = CaptureService.kamera
        if (k == null) { kameraStatus = "Клип: сначала «Начать захват» (или «ВСЁ СРАЗУ»)."; return }
        kameraStatus = "Клип: сохраняю…"
        thread(isDaemon = true) {
            val j = k.klip(emptyMap())
            kameraStatus = Regex("\"put\":\"([^\"]+)\".*\"sek\":(\\d+).*\"mb\":(\\d+)").find(j)?.let {
                "Клип сохранён: ${it.groupValues[1]} (${it.groupValues[2]} с, ${it.groupValues[3]} МБ)."
            } ?: ("Клип: " + (Regex("\"oshibka\":\"([^\"]+)").find(j)?.groupValues?.get(1) ?: j))
            kameraDo = System.currentTimeMillis() + 120_000
        }
    }

    /**
     * Клипы (2.7.0): страница со списком клипов «Фильмы/Plus» на 15 минут — то же, что `klipy` у Плюса.
     * Адрес с одноразовым ключом — только здесь; во время эфира экран в кадре — адрес скрыт, кнопка ещё раз
     * показывает его на 20 секунд. Долгое нажатие — закрыть. Чтобы видеть и клипы игры (Мост 3), нужно «Видео».
     */
    private fun klipyKnopka() {
        val k = Hub.klipy
        if (k == null) { klipyStatus = "Клипы: сначала «ВСЁ СРАЗУ» (или уши)."; return }
        if (k.otkryta && efirIdyot()) { klipyPokazDo = System.currentTimeMillis() + 20_000; return }
        if (checkSelfPermission(KlipyGalereya.RAZRESHENIE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(KlipyGalereya.RAZRESHENIE), requestKlipy)   // ответ — клипы откроются всё равно
            return
        }
        klipyOtkryt(k)
    }

    private fun klipyOtkryt(k: KlipyStranica) {
        klipyStatus = "Клипы: открываю…"
        thread(isDaemon = true) {
            val j = k.otkryt()
            klipyStatus = Regex("\"oshibka\":\"([^\"]+)").find(j)?.let { "Клипы: ${it.groupValues[1]}" } ?: ""
        }
    }

    /** Строка клипов для экрана: адрес с ключом — только без эфира (или 20 с по кнопке). */
    private fun klipyEkran(): String {
        val k = Hub.klipy
        if (k == null || !k.otkryta) return klipyStatus
        val s = k.ostalos
        val vremya = "ещё %d:%02d".format(s / 60, s % 60)
        val skryt = efirIdyot() && System.currentTimeMillis() > klipyPokazDo
        val a = (if (skryt) k.adresSkryt() else k.adres())?.removePrefix("http://") ?: return "Клипы: шлем не в Wi-Fi."
        val igra = if (!k.igraVidna) "\nКлипы игры не видны — нажми «КЛИПЫ» и «Разрешить» (доступ к видео)." else ""
        return if (skryt) "КЛИПЫ открыты ($vremya), но идёт эфир — экран в кадре, ключ скрыт:\n$a\n" +
            "Показать на 20 секунд — нажми «КЛИПЫ» ещё раз (убедись, что зрители не видят)."
        else "КЛИПЫ — на айфоне в Safari открой:\n$a\n($vremya; адрес с ключом — не показывай и не пересылай. " +
            "Закрыть — долгое нажатие «КЛИПЫ».)$igra"
    }

    private fun kameraNovyKlyuch() {
        val k = CaptureService.kamera ?: return
        k.novyKlyuch()
        kameraStatus = "Камера: новый ключ. Старое подключение больше не пускает — нажми кнопку и добавь в Moblin заново."
    }

    private fun noSleep() {
        sleepStatus = try {
            Shlem.noSleep(this)
            "Сон: выключен до перезагрузки — снятый шлем не гаснет."
        } catch (e: Exception) {
            "Сон: не вышло (${e.message})."
        }
    }

    private fun askPermissions() {
        val need = listOf(Manifest.permission.RECORD_AUDIO, Shlem.RUN_COMMAND, Manifest.permission.CAMERA, KartaKartinka.USB_KAMERA)   // карта (2.6.4/2.6.6)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) afterPermissions() else requestPermissions(need.toTypedArray(), requestPerms)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestPerms) afterPermissions()
        if (requestCode == requestKlipy) Hub.klipy?.let { klipyOtkryt(it) }
    }

    private fun afterPermissions() {
        val fresh = if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startEar()
            else { EarService.status = "Уши: микрофон не разрешён."; false }
        // уши только что включились — дать ushi секунду отметиться (идёт ли стрим)
        if (allInOne) ui.postDelayed({ eyesThenPlus() }, if (fresh) 1500L else 0L)
    }

    /**
     * Quest даёт захват экрана одному приложению: наш захват обрывает стрим BeamXR (04.10).
     * Идёт стрим через ретранслятор — Плюс смотрит кадры из него, захват не включаем.
     */
    private fun eyesThenPlus() {
        when {
            noEyes -> { CaptureService.status = "Глаза: захват не включаю (идёт стрим)."; startPlus() }
            Hub.ear.strimLive() && !CaptureService.running -> {
                CaptureService.status = "Глаза: идёт стрим через ретранслятор — Плюс смотрит кадры из него. " +
                    "Захват не включаю, чтобы не оборвать BeamXR."
                startPlus()
            }
            else -> askCapture()              // Плюс — после согласия на захват
        }
    }

    /** Служба микрофона стартует, только пока приложение на экране (правило Android 14). true — включилась сейчас. */
    private fun startEar(): Boolean {
        if (EarService.running) return false
        startForegroundService(Intent(this, EarService::class.java))
        return true
    }

    private fun askCapture() {
        if (CaptureService.running) {
            if (allInOne) startPlus()
            return
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), requestCapture)
    }

    private fun startPlus() {
        allInOne = false
        if (checkSelfPermission(Shlem.RUN_COMMAND) != PackageManager.PERMISSION_GRANTED) {
            plusStatus = "Плюс: нужно разрешение «Termux: выполнять команды» — нажми кнопку ещё раз."
            requestPermissions(arrayOf(Shlem.RUN_COMMAND), requestPerms)
            return
        }
        if (Hub.ear.plusAlive()) {
            // Плюс уже идёт (уши видят его tmux): новый запуск только мелькал окном Termux
            Shlem.showTermux(this)
            plusStatus = "Плюс уже работает — открываю Termux."
            return
        }
        plusStatus = try {
            Shlem.startPlus(this)
            // Termux из фона своё окно не поднимает (Android не даёт) — поднимаем мы,
            // пока сами на экране: через секунду открываем Termux на новой сессии.
            ui.postDelayed({ Shlem.showTermux(this) }, 1500)
            "Плюс: Termux открывает Плюса."
        } catch (e: Exception) {
            "Плюс: Termux не запустил (${e.message}). В Termux один раз: allow-external-apps=true."
        }
    }

    @Deprecated("startActivityForResult — без androidx это прямой путь")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != requestCapture) return
        if (resultCode != RESULT_OK || data == null) {
            CaptureService.status = "Разрешение на захват не дано."
            allInOne = false
            return
        }
        // Токен согласия одноразовый: сразу отдаём его службе.
        startForegroundService(
            Intent(this, CaptureService::class.java)
                .putExtra(CaptureService.EXTRA_CODE, resultCode)
                .putExtra(CaptureService.EXTRA_DATA, data)
        )
        if (allInOne) startPlus()
    }

    override fun onResume() {
        super.onResume()
        ui.post(refresh)
    }

    override fun onPause() {
        ui.removeCallbacks(refresh)
        super.onPause()
    }

    /** 2.8.14 (Александр 25.11: «нажимаю крестик — приложение должно закрываться со всем, что из-за него работает»). */
    override fun onDestroy() {
        if (isFinishing) Hub.zakrytVsyo(this, "закрытием окна (не задачи)")
        super.onDestroy()
    }

    /**
     * 2.8.20 (01.12: «мост упал» дважды, в журнале — «закрыт крестиком»): «назад» на контроллере закрывал окно, а с ним
     * весь мост — захват, уши, эфир. Теперь «назад» только прячет окно (мост работает дальше); закрыть всё — крестик.
     */
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        Pamyat.zapis("«назад» в окне моста — окно спрятано, мост работает")
        moveTaskToBack(true)
    }

}
