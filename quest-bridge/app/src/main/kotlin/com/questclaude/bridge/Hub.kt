package com.questclaude.bridge

/**
 * Общее для служб глаз (CaptureService) и ушей (EarService): последний кадр,
 * уши и один HTTP-сервер на 127.0.0.1:PORT. Сервер живёт, пока работает хоть одна служба.
 */
object Hub {
    const val PORT = 8766   // 1.0 — 8765: обе версии могут стоять рядом

    val ear = Ear()
    @Volatile var frame: FrameServer.Frame? = null
    @Volatile var capturing = false
    @Volatile var stale = false
    /** Кадр по запросу: "big" или "zoom"; ставит служба глаз, пока она жива. */
    @Volatile var variant: (String) -> ByteArray? = { null }
    /** Кадры захвата за полминуты — для плёнки (/plenka.jpg). */
    val plenka = Plenka()
    /** Когда прозвучал последний вызов «плюс плюс» (часы шлема, мс). */
    @Volatile var lastWakeMs = 0L
    /** 2.8.8: кто сейчас звучит через мост — «ved» (соведущая) или null (Плюс). */
    @Volatile var ktoGovorit: String? = null
    /** Плёнка одной картинкой вокруг момента t; ставит служба глаз, пока она жива. */
    @Volatile var plenkaRisunok: (Long, Int) -> ByteArray? = { _, _ -> null }
    /** Голос только в эфир (ответ донатеру): ставит Efir, пока эфир идёт. */
    @Volatile var vstavka: Vstavka? = null
    /** Голос Авы «вслух» прямо в звук эфира (2.3.9, режим «oba»): ставит Efir; вызов «плюс плюс» его чистит. */
    @Volatile var vstavkaGolos: Vstavka? = null
    /** 2.8.44: соведущая одним зрителям — гостям в этот миг звучит перевод (Mikser.shepot). Ставит Efir. */
    @Volatile var vstavkaZritelyam: Vstavka? = null
    /** 2.8.8: звуки оповещений (фоловер, донат, чат) прямо в звук эфира — не через захват шлема. Ставит Efir. */
    @Volatile var vstavkaZvuki: Vstavka? = null
    /** «Тесно / свободно» (2.3.9): новый на каждый эфир, шагает раз в секунду (Nalozhenie), читает /efir. */
    @Volatile var dispetcher = Dispetcher()
    /** Тепловой статус шлема (PowerManager: 0 — норма … 6), ставит служба глаз; -1 — не знаем. */
    @Volatile var teplo = -1
    /** Движение головы (2.8.41) — копит Kompas, читает /telo. */
    val povoroty = Povoroty()
    /** Микрофон ушей для эфира: EarService отдаёт каждый кусок (16 кГц моно), пока эфир идёт. */
    @Volatile var micTap: ((ShortArray, Int) -> Unit)? = null
    /** Ещё слушатели микрофона (2.5.0): гости (их смесь), субтитры (Rech «ya»). Кусок — свой, можно хранить. */
    val micTapy = java.util.concurrent.CopyOnWriteArrayList<(ShortArray, Int) -> Unit>()
    /** 2.8.36: слушатели микрофона как есть, и в «наедине» тоже (напев, запись своего пэда) — не эфир. */
    val micChisto = java.util.concurrent.CopyOnWriteArrayList<(ShortArray, Int) -> Unit>()
    /** 2.8.36: режим «наедине» и голос Плюса вкл/выкл (Naedine); запомненное — из папки приложения (naedineIz). */
    @Volatile var naedine = Naedine()
    /** 2.8.42: соведущая в эфир по-английски, её английский и перевод — кому слышно (EfirYazyk); из папки приложения. */
    @Volatile var yazyk = EfirYazyk()
    /** 2.8.42: кнопки моста для скриптов шлема (/knopki). */
    val knopki = Knopki()
    /** 2.8.37: калибровка клипа по его голосу (KlipKalibrovka); правило — из папки приложения (naedineIz). */
    @Volatile var klipKalibr = KlipKalibrovka()
    private var naedineF: java.io.File? = null
    @Synchronized fun naedineIz(dir: java.io.File) {
        if (naedineF != null) return
        naedineF = java.io.File(dir, "naedine.json")
        naedine = Naedine(naedineF)
        yazyk = EfirYazyk(java.io.File(dir, "efir-yazyk.json"))
        klipKalibr = KlipKalibrovka(java.io.File(dir, "klip-kalibr"))
    }
    /** Гости эфира (/gosti…): ставит служба глаз, пока жива. */
    @Volatile var gosti: FrameServer.GostiUpr? = null
    /** Смесь гостей — эфир кладёт в неё фон и берёт гостей в свой звук (2.5.0); ставит Gosti, пока комната открыта. */
    @Volatile var mikser: Mikser? = null
    /** Гостя слышно в шлеме (за последние 1,2 с): голос гостя из динамиков не должен будить Плюса. */
    @Volatile var gostiZvuchat = false
    /** «Клип клип клип» (2.7.8): сохранить клипы камеры и эфира по 3 минуты; ставит служба глаз. Ответ — JSON. */
    @Volatile var klipKlip: ((Int, Boolean) -> String)? = null   // секунд, целиком (2.8.19: иначе без повторов — KlipPovtor)
    /** 2.8.21: запись DJ-пульта (DjZapis) — одна на мост; нужен Context (ставит первая служба). */
    @Volatile var djZapis: DjZapis? = null
    /** 2.8.23: окно DJ-пульта видно (рисует кадры) — без него деки, что стоят, выгружают звук из памяти. */
    @Volatile var djOknoVidno = false
    @Synchronized fun djZapisDai(): DjZapis? = djZapis ?: app?.let { DjZapis(it).also { z -> djZapis = z
        z.posle = { imya, id, sek -> fon?.zapisGotova(imya, id, sek) } } }           // 2.8.29: запись готова — «на деку»

    /** 2.8.30: страница в эфире (Stranica.upr) — ставит служба глаз; FrameServer зовёт без Android. */
    @Volatile var stranica: ((Map<String, String>) -> String)? = null

    /** 2.8.20 «снимок» (Snimok): кадр эфира целиком в «Изображения/Plus»; ставит служба глаз. Ответ — JSON. */
    @Volatile var snimok: (() -> String)? = null

    /** 2.8.20: после клипа или снимка — страница клипов айфону на 15 минут и значок plus.local:8770/klipy
     *  (KlipNastroyki.aifon; выкл — только по команде «открой клипы»). */
    fun aifonPosle() {
        if (!KlipNastroyki.aifon) return
        val k = klipy ?: return
        try { if (k.otkryt().contains("\"ok\":true")) kamera?.dverKlipov(KlipyStranica.SEK) } catch (e: Exception) { }
    }
    /** Камера получила ключевой кадр — эфиру тоже (2.7.9: клипы на одно время); ставит служба глаз на время эфира. */
    @Volatile var klyuchevoyEfira: (() -> Unit)? = null
    /** Режим клипа шлема (2.7.9): otdelno | efir | vykl; ставит служба глаз. */
    @Volatile var klipUpr: ((Map<String, String>) -> String)? = null
    @Volatile var klipPrimenit: (() -> String)? = null      // 2.8.13: галочки клипов — применить на ходу
    @Volatile var ocenkaEfira: ((Int) -> String)? = null     // 2.8.15 «свой глаз»: замер качества эфира, с
    /** Оповещение в эфире (2.7.8): новый фоловер, подписка, рейд — плашка сверху; ставит служба глаз. */
    @Volatile var opoveshchenie: Opoveshchenie? = null
    /** Строка доната в эфире (2.8.2): /donat. */
    @Volatile var donatStroka: DonatStroka? = null
    /** Счётчики эфира (2.8.2) — и для окна чата: сколько смотрят (2.8.4). */
    @Volatile var schet: Schet? = null
    /** Речь для субтитров по каждому голосу (2.5.0): фразы — демону sinhron (/titry/rech). */
    val rechi = Rechi()
    /** Эфир (/efir…): ставит служба глаз, пока жива. */
    @Volatile var efir: FrameServer.EfirUpr? = null
    /** Камера телефона (/kamera…): ставит служба глаз, пока жива. */
    @Volatile var kamera: FrameServer.KameraUpr? = null
    /** Налёт и плашка (/nalet…): ставит служба глаз, пока жива. */
    @Volatile var nalet: FrameServer.NaletUpr? = null
    /** Субтитры, цель доната, итоги вечера (/titr, /cel…, /itogi…): ставит служба глаз, пока жива. */
    @Volatile var plashki: FrameServer.PlashkiUpr? = null
    /** Голос Авы через приложение (POST /say); ставит первая служба — нужна папка кэша. */
    @Volatile var say: FrameServer.Say? = null
    /** Фоновая музыка (2.5.6, /fon…): ставит первая служба, как голос. */
    @Volatile var fon: Fon? = null
    /** 2.8.14: мост закрывают крестиком — всё гасим, и обрыв захвата не объявлять (это не авария). */
    @Volatile var zakryt = false

    /** Крестик окна или задачу убрали (Александр 25.11: «закрываю — а музыка играет, говорит „захват оборван“»):
     *  музыку и голос — сразу, службы захвата и ушей — стоп (сервер моста гаснет вместе с ними). */
    /** Это задача главного окна моста (а не окна чата и не входа карты). */
    fun glavnoeOkno(i: android.content.Intent?): Boolean = i?.component?.className?.endsWith(".MainActivity") == true

    fun zakrytVsyo(ctx: android.content.Context, kak: String = "крестиком") {
        zakryt = true
        try { djZapis?.stop() } catch (e: Exception) { }        // 2.8.21: запись пульта — дописать файл
        try { fon?.stop() } catch (e: Exception) { }
        try { say?.stop() } catch (e: Exception) { }
        try { ctx.stopService(android.content.Intent(ctx, CaptureService::class.java)) } catch (e: Exception) { }
        try { ctx.stopService(android.content.Intent(ctx, EarService::class.java)) } catch (e: Exception) { }
        try { Shlem.sleepAsUsual(ctx) } catch (e: Exception) { }   // открытие моста выключало сон — вернуть как было
        Pamyat.zapis("мост закрыт $kak — всё выключено")
    }
    /** Звук карты захвата (2.6.0, /karta…): ставит первая служба, как музыку. */
    @Volatile var karta: KartaZvuk? = null

    /** Ручки картинки карты (2.6.2, /karta/kartinka). */
    @Volatile var kartinka: KartaKartinka? = null
    /** Страница клипов для айфона (2.7.0, /klipy…): ставит первая служба (нужен Context для галереи). */
    @Volatile var klipy: KlipyStranica? = null

    /** Приложение — для коротких звуков чата (2.8.6, /zvuk): ставит первая служба. */
    @Volatile var app: android.content.Context? = null

    /** Короткий звук чата Splus (2.8.6): assets/zvuki/chat-ИМЯ.mp3; efir=false — только в шлеме (захват его не берёт). */
    fun zvukChata(imya: String, efir: Boolean): String {
        val c = app ?: return "{\"ok\":false,\"oshibka\":\"служб нет\"}"
        if (imya !in ZVUKI_CHATA) return "{\"ok\":false,\"oshibka\":\"звуки: ${ZVUKI_CHATA.joinToString("|")}\"}"
        Opoveshchenie.zvuk(c, "zvuki/chat-$imya.mp3", efir)
        return "{\"ok\":true}"
    }
    val ZVUKI_CHATA = setOf("soobshchenie", "otvet", "novyy", "vazhno", "narushenie")

    @Synchronized fun kartaZapustit(ctx: android.content.Context, dir: java.io.File) {
        app = ctx.applicationContext
        if (karta == null) karta = try { KartaZvuk(ctx.applicationContext, dir).also { it.start() } } catch (e: Exception) { null }
        if (kartinka == null) kartinka = try { KartaKartinka(ctx.applicationContext, dir).also { it.start() } } catch (e: Exception) { null }
        if (klipy == null) klipy = KlipyStranica(KlipyGalereya(ctx), { Kamera.ip() })   // клипы (2.7.0): порт — только по команде
    }

    /** 2.8.31: эфир по ссылке в Wi-Fi (:8773, /tiktok) — для TikTok LIVE Studio и VLC; живёт, пока жив мост. */
    @Volatile var live: LiveStranica? = null
    /** 2.8.31: откуда зрителям ссылки брать эфир — площадки идущего эфира (ставит служба глаз); нет эфира — null. */
    @Volatile var efirZriteli: LiveStranica.Istochnik? = null

    /** Музыка в звук эфира: ставит Efir, пока эфир идёт (Fon кладёт, эфир берёт). */
    @Volatile var fonLenta: Lenta? = null

    private var server: FrameServer? = null
    private val users = mutableSetOf<String>()

    /** Бросает исключение, если порт занят. */
    @Synchronized fun acquire(who: String) {
        if (server == null) {
            val s = FrameServer(PORT, { frame }, { capturing }, { stale }, { variant(it) }, ear, object : FrameServer.Say {
                override fun play(mp3: ByteArray, mode: String) = say?.play(mp3, mode) ?: "error"
                override fun ryadom(mp3: ByteArray) = say?.ryadom(mp3) ?: "error"
                override fun stop() { say?.stop() }
                override fun stopOsnovnoy() { say?.stopOsnovnoy() }
                override fun stopRyadom() { say?.stopRyadom() }
                override val playing get() = say?.playing ?: false
                override fun rot(sek: Double) { say?.rot(sek) }
                override val govorit get() = say?.govorit ?: false
            }, { t, n -> plenkaRisunok(t, n) }, { lastWakeMs }, { efir }, { n -> Pamyat.hvost(n) }, { kamera }, { nalet },
                { plashki }, { t -> plenka.blizhayshiy(t)?.jpeg }, { gosti }, rechi, { fon }, { karta }, { klipy })
            s.start()
            server = s
        }
        if (live == null) live = try {                            // 2.8.31: эфир по ссылке (все сети шлема, :8773)
            LiveStranica({ plenka.posledniy()?.jpeg }, { efirZriteli }, { imya -> liveFayl(imya) }).also { it.start() }
        } catch (e: Exception) { null }
        users += who
    }

    @Synchronized fun release(who: String) {
        users -= who
        if (users.isEmpty()) {
            server?.stop()
            server = null
            fon?.stop()                  // мост закрыт — очередь музыки не доигрывать (Александр 17.10)
            klipy?.zakrytVse()           // мост закрыт — и страница клипов
            live?.stop(); live = null    // и эфир по ссылке
        }
    }

    /** Файлы страницы эфира по ссылке (assets/live: проигрыватель mpegts.js). */
    private fun liveFayl(imya: String): ByteArray? =
        if (!imya.startsWith("live/") || imya.contains("..")) null
        else try { app?.assets?.open(imya)?.use { it.readBytes() } } catch (e: Exception) { null }
}
