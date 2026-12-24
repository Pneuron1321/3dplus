package com.questclaude.bridge

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Bundle
import android.view.Surface
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Эфир прямо из приложения, одновременно с глазами Плюса. Картинка — тот же захват экрана:
 * развилка (Razvilka) отдаёт кадр аппаратному кодировщику H.264; звук — звук игры (захват
 * воспроизведения на той же проекции) и микрофон ушей (EarService), AAC; отправка — свой
 * RTMP (Rtmp) через очередь с переподключением (Otpravka). Termux для эфира не нужен:
 * Quest убивает Termux по Meta в игре — эфир это переживает.
 *
 * 2.5.0: гости — в звук эфира (Mikser.vEfir); игра — в смесь гостей (Mikser.fon), а Ава и голос
 * донатеру — отдельно (Mikser.golos, 2.5.3: «Только голоса» гасит гостю игру, но не Плюса);
 * звук игры — в субтитры (Rech «igra», 16 кГц).
 *
 * 2.7.0: мульти-эфир — кодировщик один, площадок до трёх (Ploshchadki: Twitch, Kick, YouTube), у каждой
 * своя отправка; набор меняется на ходу (ploshchadki).
 */
class Efir(
    private val projection: MediaProjection,
    private val razvilka: Razvilka,
    private val o: Opts,
    nastroyki: List<Ploshchadki.Nastroyka>,
    /** Круг клипа шлема (2.7.8, «клип клип клип»): сюда — звук эфира как есть; видео кладёт KlipShlem (2.7.9: со слоями
     *  эфира, но без окна камеры — своим кодировщиком) или, в режиме «efir klip efir», сам эфир (klipVideo). */
    private val klip: KlipZapis? = null,
) {
    class Opts(val url: String, val w: Int, val h: Int, val fps: Int, val kbps: Int, val akbps: Int = 160,
               val mic: Float = MIC, val bkadry: Boolean = false) {
        companion object {
            const val TWITCH = Ploshchadki.TWITCH
            /** Голос в эфире по умолчанию — втрое громче записи ушей. */
            const val MIC = 3f

            /** Частота эфира по умолчанию и что можно выбрать (2.6.9, Александр: «нужны 50 и 60 кадров»). */
            const val FPS = 30
            val FPS_MOZHNO = listOf(30, 50, 60)
            const val KBPS = 6000
            /** Поток: до 12 Мбит/с (Александр 22.10: «9–12 мегабит»; Twitch советует до 6–8 — выше на свой риск). */
            const val KBPS_MAKS = 12000
            /** Ниже этого сама сеть поток не опускает (2.7.7): 1080p ещё смотрится. */
            const val KBPS_SET_MIN = 2500
            /** Тесно шлему — эфир сам на столько кадров. */
            const val FPS_TESNO = 30

            fun fps(v: Int?) = v?.let { f -> FPS_MOZHNO.minByOrNull { kotlin.math.abs(it - f) } }
            fun kbps(v: Int?) = v?.coerceIn(1000, KBPS_MAKS)

            /** Из запроса /efir/start: size=720|1080, fps (30|50|60), kbps, url (только Twitch или свой шлем);
             *  чего нет в запросе — из запомненного (fps0, kbps0). */
            fun iz(q: Map<String, String>, mic: Float = MIC, fps0: Int = FPS, kbps0: Int = KBPS, bkadry0: Boolean = false): Opts {
                val url = q["url"]?.let { java.net.URLDecoder.decode(it, "UTF-8") } ?: TWITCH
                require(razreshyon(url)) { "адрес эфира — только Twitch (ключ не уходит чужим)" }
                val p = if (q["size"] == "720") 1280 to 720 else 1920 to 1080
                return Opts(url, p.first, p.second, fps(q["fps"]?.toIntOrNull()) ?: fps0,
                    kbps(q["kbps"]?.toIntOrNull()) ?: kbps0,
                    mic = q["mic"]?.toFloatOrNull()?.let { glush(it) } ?: mic,
                    bkadry = q["bkadry"]?.let { it == "1" } ?: bkadry0)
            }

            fun glush(g: Float) = g.coerceIn(0.5f, 8f)

            fun razreshyon(url: String) = Ploshchadki.razreshyon("twitch", url)
        }
    }

    /** Громкость голоса в эфире — меняется на ходу (`efir mic 4`). */
    @Volatile var mikrofon = o.mic

    /** Клип шлема — сам эфир (режим «efir klip efir»: ноль лишней нагрузки, но с окном камеры). */
    @Volatile var klipVideo = false
    @Volatile private var golovaKlipa: Pair<ByteArray, ByteArray>? = null

    /** 2.8.13: клип шлема на ходу переключили на «сам эфир» — дать кругу заголовок эфира (круг начнётся заново) и
     *  ключевой кадр, чтобы клип не ждал до 2 с. */
    fun klipIzEfira(da: Boolean) {
        klipVideo = da
        if (!da) return
        golovaKlipa?.let { (sps, pps) -> try { klip?.golova(sps, pps, o.w, o.h) } catch (e: Exception) { } }
        klyuchevoyKlipa()
    }

    /** Частота и поток, которые выбрал Александр (меняются на ходу: `efir 60`, `efir potok 10`). */
    @Volatile var celFps = o.fps
        private set
    @Volatile var celKbps = o.kbps
        private set
    /** Сколько кадров идёт сейчас: тесно шлему — FPS_TESNO, потом снова celFps. */
    @Volatile var fpsSeychas = o.fps
        private set
    @Volatile private var spokojnoS = 0L
    @Volatile private var tesnoS = 0L
    /** Поток сейчас (2.7.7): сеть не тянет — кодировщик сам ниже celKbps, спокойно — обратно. */
    @Volatile var kbpsSeychas = o.kbps
        private set
    @Volatile private var setSpokojnoS = 0L
    @Volatile private var snizilMs = 0L
    /** 2.8.15 (план К1): сколько раз сеть заставила снизить поток и сколько секунд он был ниже выбранного. */
    @Volatile var snizheniy = 0; private set
    @Volatile private var nizheMs = 0L
    @Volatile private var podstrMs = 0L
    /** 2.8.15 «свой глаз»: копия каждого кадра кодировщика (Annex-B, время, ключевой) — для замера качества. */
    @Volatile var nablyudatel: ((ByteArray, Long, Boolean) -> Unit)? = null
    /** 2.8.15 (К3): порядок кадров для RTMP при B-кадрах; null — B-кадров не просили, всё как раньше. */
    @Volatile private var poryadok: Poryadok? = null
    /** Что с B-кадрами: vykl — не просили; vkl — кодировщик правда их делает; net — просили, а он не делает. */
    val bkadry: String get() = poryadok?.let { if (it.estB) "vkl" else if (kadrov > 300) "net" else "zhdu" } ?: "vykl"
    val golova: Pair<ByteArray, ByteArray>? get() = golovaKlipa
    val vhod: Surface? get() = vsurf
    val shirina: Int get() = o.w
    val vysota: Int get() = o.h
    fun klyuchevoySeychas() = klyuchevoy()

    private var venc: MediaCodec? = null
    private var vsurf: Surface? = null
    private var aenc: MediaCodec? = null
    private var rec: AudioRecord? = null
    @Volatile private var running = false
    private val threads = mutableListOf<Thread>()
    private val mic = Mikrofon()
    private val vstavka = Vstavka()                      // голос только в эфир (ответ донатеру)
    private val vstavkaGolos = Vstavka()                 // Ава «вслух» прямо в эфир (2.3.9, «oba»)
    private val vstavkaZritelyam = Vstavka()             // 2.8.44: соведущая одним зрителям (гостям в этот миг — перевод)
    private val vstavkaZvuki = Vstavka(30)               // 2.8.8: звуки оповещений прямо в эфир
    private val fonLenta = Lenta()                       // фоновая музыка (2.5.6, Fon)
    private val otpravka = Ploshchadki({ _, url, key ->
        val r = Rtmp(url, key)
        r.connect()
        r.meta(o.w, o.h, o.fps, o.kbps, o.akbps, RATE)
        r
    }, { klyuchevoy() })
    private val nachalnye = nastroyki

    /** 2.8.31: зрители по ссылке (LiveStranica /live.flv) берут те же пакеты, что площадки. */
    val zriteli: LiveStranica.Istochnik get() = otpravka

    /** Адрес Twitch этого эфира (из запроса или обычный) — для смены набора площадок на ходу. */
    val twitchUrl: String get() = o.url

    @Volatile var zvuk = "нет"
        private set
    /** Начало этого эфира — для налёта («за эфир»). */
    val nachaloMs = System.currentTimeMillis()
    /** Хоть одна площадка приняла поток (не подключаемся и не в обрыве) — налёт капает. */
    val vEfire: Boolean get() = otpravka.state == "efir"
    @Volatile private var kadrov = 0L
    /** Потерянные кадры эфира всего (по всем площадкам) — диспетчеру «тесно». */
    val drops: Long get() = otpravka.drops
    /** Эфир сам на 30 к/с, потому что тесно игре (автооткат). */
    val avto30: Boolean get() = tesnoS != 0L

    /** Сеть не успевает (площадка теряет кадры или очередь полна) — картинка гостям ждёт (2.7.6). */
    val tesnoSet: Boolean get() = otpravka.tesnoSet
    private var lastSent = 0L
    private var lastT = System.currentTimeMillis()

    fun start() {
        running = true
        startVideo()
        startAudio()
        otpravka.start(nachalnye)
        threads += thread(name = "efir-avto", isDaemon = true) { avtoCikl() }
    }

    /** Набор площадок на ходу: «добавь ютуб», «оставь твич» — кодировщик и остальные площадки не прерываются. */
    fun ploshchadki(n: List<Ploshchadki.Nastroyka>) = otpravka.ustanovit(n)

    /** Какие площадки в этом эфире. */
    val vybor: List<String> get() = otpravka.spisok.map { it.pl }

    /**
     * Частота и поток на ходу. fps — 30|50|60 (ближайшее), kbps — до KBPS_MAKS. Частота — в развилке (кодировщик
     * просто получает реже кадры), поток — параметром кодировщика без перезапуска.
     */
    fun nastroit(fps: Int?, kbps: Int?) {
        Opts.fps(fps)?.let { celFps = it; if (tesnoS == 0L) postavitFps(it) }
        Opts.kbps(kbps)?.let { k ->
            celKbps = k
            postavitKbps(k)
        }
    }

    private fun postavitKbps(k: Int) {
        kbpsSeychas = k
        try { venc?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, k * 1000) }) } catch (e: Exception) { }
    }

    /**
     * Сеть (2.7.7, эфир 25.10 через раздачу айфона: Twitch терял по ~400 кадров разом — очередь отправки
     * переполнялась и сбрасывалась). Новые потери или очередь больше половины — поток на четверть ниже (не чаще
     * раза в 5 с, не ниже KBPS_SET_MIN); спокойно 30 с — на 15 % выше, пока не вернётся к выбранному.
     */
    private fun podstroitPotok(now: Long, tesno: Boolean) {
        if (podstrMs != 0L && kbpsSeychas < celKbps) nizheMs += now - podstrMs
        podstrMs = now
        if (tesno) {
            setSpokojnoS = 0
            if (now - snizilMs >= 5_000 && kbpsSeychas > Opts.KBPS_SET_MIN) {
                snizilMs = now
                snizheniy++
                postavitKbps(maxOf(Opts.KBPS_SET_MIN, kbpsSeychas * 3 / 4))
            }
        } else if (kbpsSeychas < celKbps) {
            if (setSpokojnoS == 0L) setSpokojnoS = now
            if (now - setSpokojnoS >= 30_000) {
                setSpokojnoS = now
                postavitKbps(minOf(celKbps, kbpsSeychas * 115 / 100))
            }
        }
    }

    private fun postavitFps(f: Int) {
        if (f == fpsSeychas) return
        fpsSeychas = f
        vsurf?.let { try { razvilka.fps(it, f) } catch (e: Exception) { } }
    }

    /**
     * Автооткат (Александр 22.10): тесно самой игре (кадры экрана просели или шлем греется — Dispetcher.igre) три
     * секунды подряд — эфир на 30 кадров; спокойно минуту — снова выбранная частота.
     */
    private fun avtoCikl() {
        var podryad = 0
        var dropsBylo = -1L
        while (running) {
            try { Thread.sleep(1000) } catch (e: InterruptedException) { break }
            val now = System.currentTimeMillis()
            otpravka.tik(now)                                // скорость и теснота сети по площадкам
            val poteri = otpravka.drops
            podstroitPotok(now, (dropsBylo >= 0 && poteri > dropsBylo) || otpravka.ocheredPolna)
            dropsBylo = poteri
            val d = Hub.dispetcher
            if (d.igre) {
                podryad++
                if (podryad >= 3 && celFps > Opts.FPS_TESNO && tesnoS == 0L) { tesnoS = now; postavitFps(Opts.FPS_TESNO) }
                spokojnoS = 0
            } else {
                podryad = 0
                if (tesnoS != 0L) {
                    if (spokojnoS == 0L) spokojnoS = now
                    if (now - spokojnoS >= 60_000) { tesnoS = 0; spokojnoS = 0; postavitFps(celFps) }
                }
            }
        }
    }

    fun stop() {
        running = false
        try { klip?.konec() } catch (e: Exception) { }         // круг клипа эфира остаётся: клип можно сохранить и после
        Hub.micTap = null
        if (Hub.vstavka === vstavka) Hub.vstavka = null
        if (Hub.vstavkaGolos === vstavkaGolos) Hub.vstavkaGolos = null
        if (Hub.vstavkaZritelyam === vstavkaZritelyam) Hub.vstavkaZritelyam = null
        if (Hub.vstavkaZvuki === vstavkaZvuki) Hub.vstavkaZvuki = null
        vstavkaZvuki.ochistit()
        if (Hub.fonLenta === fonLenta) Hub.fonLenta = null
        fonLenta.ochistit()
        vstavka.ochistit()
        vstavkaGolos.ochistit()
        vstavkaZritelyam.ochistit()
        otpravka.stop()
        vsurf?.let { try { razvilka.remove(it) } catch (e: Exception) { } }
        try { rec?.stop() } catch (e: Exception) { }
        threads.forEach { it.join(1500) }
        for (c in listOf(venc, aenc)) try { c?.stop() } catch (e: Exception) { }
        for (c in listOf(venc, aenc)) try { c?.release() } catch (e: Exception) { }
        rec?.release()
        vsurf?.release()
        venc = null; aenc = null; rec = null; vsurf = null
    }

    /** Состояние для /efir и экрана приложения; kluchi — есть ли ключ у площадки (только да/нет). */
    fun status(kluchi: String? = null): String {
        val now = System.currentTimeMillis()
        val sent = otpravka.sent
        val kbps = if (now > lastT) maxOf(0L, (sent - lastSent) * 8 / (now - lastT)).toInt() else 0   // площадку убрали — не в минус
        lastSent = sent; lastT = now
        val s = otpravka.state
        val sek = if (s == "efir") (now - otpravka.efirS) / 1000 else 0
        return "{\"state\":\"$s\",\"sec\":$sek,\"kbps\":$kbps,\"kadrov\":$kadrov,\"drops\":${otpravka.drops}," +
            "\"podklyucheniy\":${otpravka.podklyucheniy},\"zvuk\":${FrameServer.json(zvuk)}," +
            "\"razmer\":\"${o.w}x${o.h}@$fpsSeychas\",\"tsel_kbps\":$celKbps,\"kbps_seychas\":$kbpsSeychas,\"mic\":$mikrofon," +
            "\"fps\":$fpsSeychas,\"fps_vybor\":$celFps,\"avto30\":${tesnoS != 0L}," +
            "\"snizheniy\":$snizheniy,\"nizhe_sek\":${nizheMs / 1000},\"bkadry\":\"$bkadry\"," +
            "\"mic_propuski\":${mic.propuski},\"mic_sbrosy\":${mic.sbrosy}," +
            // 2.3.9: игра или эфир — кадры экрана (то, что видит игрок), загрузки плашек, глаза Плюса
            "\"ekran_fps\":${String.format(java.util.Locale.ROOT, "%.1f", razvilka.ekranFps)}," +
            "\"plashki_ms\":${String.format(java.util.Locale.ROOT, "%.1f", razvilka.plashkiMsSek)}," +
            "\"zagruzok\":${razvilka.zagruzokSek},\"glaza_fps\":${razvilka.glazaFps}," +
            "\"tesno\":${Hub.dispetcher.tesno},\"tesno_pochemu\":${FrameServer.json(Hub.dispetcher.pochemu)}," +
            "\"teplo\":${Hub.teplo}," +
            "\"oshibka\":${otpravka.oshibka?.let { FrameServer.json(it) } ?: "null"}," +
            (kluchi?.let { "\"kluchi\":$it," } ?: "") + otpravka.json(now) + "}"
    }

    /** Коротко — для уведомления и экрана: «ЭФИР 12 мин · Twitch идёт · Kick обрыв · звук: …». */
    fun kratko(): String {
        val pl = otpravka.spisok
        val po = if (pl.size > 1) " · " + pl.joinToString(" · ") { p ->
            Ploshchadki.NAZVANIE[p.pl] + " " + when (p.sostoyanie) {
                "idyot" -> "идёт"; "obryv" -> "обрыв"; "net_klyucha" -> "нет ключа"; else -> "подключаюсь"
            }
        } else ""
        return when (otpravka.state) {
            "efir" -> "ЭФИР ${(System.currentTimeMillis() - otpravka.efirS) / 60000} мин$po · звук: $zvuk"
            "obryv" -> "ЭФИР: обрыв, переподключаюсь…$po ${otpravka.oshibka.orEmpty()}"
            "podklyuchayus" -> "ЭФИР: подключаюсь…$po ${otpravka.oshibka.orEmpty()}"
            else -> "эфир выключен"
        }
    }

    // ---------- видео ----------

    private fun startVideo() {
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        fun format(high: Boolean, cbr: Boolean) = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, o.w, o.h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, o.kbps * 1000)
            setInteger(MediaFormat.KEY_FRAME_RATE, o.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)                  // Twitch: ключевой раз в 2 с
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000)    // экран стоит — кадр повторяется
            // 2.8.15 (К3): B-кадры — только с High; время декодирования считает Poryadok. Выкл — как было (pts = dts)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, if (o.bkadry && high) Poryadok.B_KADROV else 0)
            if (cbr) setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            if (high) {
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
                setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel42)   // 1080p60 (4.1 — до 1080p30)
            }
        }
        var ok = false
        for ((high, cbr) in listOf(true to true, false to true, false to false)) {
            try {
                c.configure(format(high, cbr), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                ok = true
                break
            } catch (e: Exception) {
                c.reset()
            }
        }
        check(ok) { "кодировщик H.264 не принял настройки" }
        val s = c.createInputSurface()
        c.start()
        venc = c
        vsurf = s
        poryadok = if (o.bkadry) Poryadok() else null
        razvilka.add(s, o.fps, stamp = true, ow = o.w, oh = o.h, sloi = true)   // поверх — окно камеры
        threads += thread(name = "efir-video", isDaemon = true) { videoLoop(c) }
    }

    /**
     * Ключевой кадр эфира в то же мгновение, что у камеры (2.7.9, KlipSinhron): зовёт камера на каждом своём ключевом;
     * не чаще раза в 1,9 с — ритм эфира остаётся «раз в 2 с», как советует Twitch.
     */
    fun klyuchevoyKlipa() {
        val now = System.nanoTime()
        if (now - klipKlyuchNs < 1_900_000_000L) return
        klipKlyuchNs = now
        klyuchevoy()
    }
    @Volatile private var klipKlyuchNs = 0L

    private fun klyuchevoy() {
        try { venc?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } catch (e: Exception) { }
    }

    private fun videoLoop(c: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (running) {
            val i = try { c.dequeueOutputBuffer(info, 50_000) } catch (e: IllegalStateException) { break }
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = c.outputFormat
                val csd = listOfNotNull(f.getByteBuffer("csd-0"), f.getByteBuffer("csd-1"))
                    .fold(ByteArray(0)) { acc, b -> acc + ByteArray(b.remaining()).also { b.duplicate().get(it) } }
                zagolovok(csd)
            } else if (i >= 0) {
                val b = c.getOutputBuffer(i)
                val a = ByteArray(info.size)
                if (b != null) { b.position(info.offset); b.get(a) }
                c.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) zagolovok(a)
                else if (a.isNotEmpty()) {
                    val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    kadrov++
                    val por = poryadok
                    if (por == null) otpravka.video(Flv.video(Flv.avcc(a), key), info.presentationTimeUs, key)
                    else for (g in por.polozhit(a, info.presentationTimeUs, key))   // B-кадры: dts и сдвиг показа
                        otpravka.video(Flv.video(Flv.avcc(g.data), g.key, ctsMs = ((g.ctsUs + 500) / 1000).toInt()), g.dtsUs, g.key)
                    if (klipVideo) try { klip?.video(a, info.presentationTimeUs, key) } catch (e: Exception) { }
                    nablyudatel?.let { n -> try { n(a, info.presentationTimeUs, key) } catch (e: Exception) { } }
                }
            }
        }
    }

    private fun zagolovok(annexB: ByteArray) {
        val (sps, pps) = Flv.spsPps(annexB)
        if (sps != null && pps != null) {
            otpravka.videoConfig = Flv.video(Flv.avcConfig(sps, pps), key = true, config = true)
            golovaKlipa = sps to pps
            if (klipVideo) try { klip?.golova(sps, pps, o.w, o.h) } catch (e: Exception) { }
        }
    }

    // ---------- звук ----------

    private fun startAudio() {
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        c.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, o.akbps * 1000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 4)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
        aenc = c
        // Звук игры: захват воспроизведения на той же проекции (игра может запретить — тогда без него).
        rec = try {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(cfg)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
                .setBufferSizeInBytes(CHUNK * 4 * 8)
                .build().also { r ->
                    r.startRecording()
                    if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); throw IllegalStateException("не пишет") }
                }
        } catch (e: Exception) {
            zvukOshibka = e.message ?: e.javaClass.simpleName
            null
        }
        Hub.micTap = { b, n -> mic.add(b, n) }
        Hub.vstavka = vstavka
        Hub.vstavkaGolos = vstavkaGolos
        Hub.vstavkaZritelyam = vstavkaZritelyam
        Hub.vstavkaZvuki = vstavkaZvuki
        Hub.fonLenta = fonLenta
        zvuk = (if (rec != null) "игра + микрофон" else "микрофон (звук игры не дали: $zvukOshibka)")
        threads += thread(name = "efir-zvuk", isDaemon = true) { audioLoop(c) }
    }

    private var zvukOshibka = ""
    private var fon = ShortArray(CHUNK)
    private var vst = ShortArray(CHUNK * 2)                  // вставки эфира (Ава, ответ донатеру) — отдельно, для гостей
    private val igra16 = ShortArray(CHUNK / 3 + 2)
    private var igraOst = 0                                  // сумма и счёт недобранной тройки (48 → 16 кГц)
    private var igraOstN = 0

    /** Стерео 48 кГц игры → моно 16 кГц (среднее по три) → Rech «igra»; не слушают — сразу мимо. */
    private fun igraVRech(b: ShortArray, fr: Int) {
        val r = Hub.rechi
        if (!r.efir || !r.igra || !r.demonZhiv) return
        var n = 0
        for (j in 0 until fr) {
            igraOst += (b[2 * j] + b[2 * j + 1]) / 2
            if (++igraOstN == 3) { igra16[n++] = (igraOst / 3).toShort(); igraOst = 0; igraOstN = 0 }
        }
        if (n > 0) r.podat("igra", igra16, n)
    }

    private fun audioLoop(c: MediaCodec) {
        // Звук эфира — впереди распознавания речи и кодировщиков: иначе в тяжёлые моменты рвётся.
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        val buf = ShortArray(CHUNK * 2)
        val info = MediaCodec.BufferInfo()
        var frames = 0L
        var base = System.nanoTime() / 1000
        while (running) {
            val r = rec
            val got: Int
            if (r != null) {
                got = r.read(buf, 0, buf.size)
                if (got <= 0) { Thread.sleep(5); continue }
            } else {                                         // без звука игры — часы сами
                val due = base + frames * 1_000_000L / RATE
                val wait = due - System.nanoTime() / 1000
                if (wait > 0) Thread.sleep(wait / 1000, ((wait % 1000) * 1000).toInt())
                buf.fill(0)
                got = buf.size
            }
            val fr = got / 2
            if (r != null) {
                igraVRech(buf, fr)                           // звук игры — в субтитры (если демон слушает)
                IgraMiks.izmerit(buf, fr)                    // 2.8.24: сколько игры — музыке «уступать» (АВТО)
                IgraMiks.primenit(buf, 2 * fr)               // громкость ИГРА в эфире
                Hub.djZapis?.igraKusok(buf, fr)              // 2.8.29: запись пульта — «всё, что слышно», и игра
            }
            fonLenta.mix(buf, fr)                            // музыка — после субтитров игры; гостям — вместе с игрой
            vstavkaZvuki.mix(buf, fr)                        // 2.8.8: фоловер, донат, звуки чата — как музыка, гостям тоже
            val m = Hub.mikser
            if (m != null) {                                 // гостям — игра отдельно от голоса Плюса (2.5.3: «🔇 Только голоса»)
                if (fon.size < fr) fon = ShortArray(fr)
                for (j in 0 until fr) fon[j] = ((buf[2 * j] + buf[2 * j + 1]) / 2).toShort()
                m.fon(fon, fr)
                if (vst.size < 2 * fr) vst = ShortArray(2 * fr) else java.util.Arrays.fill(vst, 0, 2 * fr, 0)
                vstavka.mix(vst, fr)
                vstavkaGolos.mix(vst, fr)
                for (j in 0 until fr) fon[j] = ((vst[2 * j] + vst[2 * j + 1]) / 2).toShort()
                m.golos(fon, fr)                             // Ава и ответ донатеру — и тишина, чтобы шли в ногу с игрой
                for (i in 0 until 2 * fr) buf[i] = (buf[i] + vst[i]).coerceIn(-32768, 32767).toShort()
            } else {
                vstavka.mix(buf, fr)
                vstavkaGolos.mix(buf, fr)
            }
            vstavkaZritelyam.mix(buf, fr)                    // 2.8.44: мимо смеси гостей — им в этот миг звучит перевод
            mic.mix(buf, fr, mikrofon * (m?.micVEfir ?: 1f))   // 2.8.42: гость «только в ухо» не просочится через микрофон
            Hub.mikser?.vEfir(buf, fr)                       // гости — в эфир
            var pts = base + frames * 1_000_000L / RATE
            val real = System.nanoTime() / 1000 - fr * 1_000_000L / RATE
            if (abs(real - pts) > 80_000) { base += real - pts; pts = real }   // часы звука уплыли
            frames += fr
            try {
                val i = c.dequeueInputBuffer(20_000)
                if (i >= 0) {
                    val ib = c.getInputBuffer(i)!!
                    ib.clear()
                    ib.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(buf, 0, got)
                    c.queueInputBuffer(i, 0, got * 2, pts, 0)
                }
                while (true) {
                    val o = c.dequeueOutputBuffer(info, 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        c.outputFormat.getByteBuffer("csd-0")?.let { b ->
                            val asc = ByteArray(b.remaining()).also { b.duplicate().get(it) }
                            otpravka.audioConfig = Flv.audio(asc, config = true)
                            klip?.zvukGolova(asc)
                        }
                    } else if (o >= 0) {
                        val b = c.getOutputBuffer(o)
                        val a = ByteArray(info.size)
                        if (b != null) { b.position(info.offset); b.get(a) }
                        c.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) { otpravka.audioConfig = Flv.audio(a, config = true); klip?.zvukGolova(a) }
                        else if (a.isNotEmpty()) {
                            otpravka.audio(Flv.audio(a), info.presentationTimeUs)
                            try { klip?.zvuk(a, info.presentationTimeUs) } catch (e: Exception) { }
                        }
                    } else break
                }
            } catch (e: IllegalStateException) {
                break
            }
        }
    }

    companion object {
        const val RATE = 48000
        const val CHUNK = 1024          // кадров звука за раз (21 мс)
    }
}
