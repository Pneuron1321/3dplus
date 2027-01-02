package com.questclaude.bridge

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Развилка кадра через видеокарту. Захват экрана (VirtualDisplay) рисует в одну поверхность —
 * [input], а развилка раздаёт каждый кадр нескольким выходам: кодировщику эфира (до 30 к/с, со
 * временем кадра) и ImageReader глаз Плюса (несколько кадров в секунду). Второй VirtualDisplay
 * на ту же проекцию Android 14 не даёт — раздваиваем сами. Всё GL — на своём потоке.
 * Поверх кадра эфира (выходы со sloi) — окно камеры телефона (Kamera): своя текстура, её
 * кадры приходят от декодера; и плашки (Nalozhenie) — картинки с прозрачностью по углам:
 * лицо Плюса и налёт справа вверху, радар слева внизу. Глаза Плюса ни окна, ни плашек не видят.
 *
 * 2.3.9 (план эфира III.1–III.2): плашки — через почтовый ящик (Yashchik): sloy() кладёт копию и
 * сразу возвращается, поток развилки забирает в начале кадра экрана не больше одной, только новое.
 * Счётчики для /efir и чёрного ящика: кадры экрана в секунду, время загрузок плашек, частота глаз.
 *
 * 2.5.0 (гости эфира): плитки гостей слева посередине (Raskladka) — видео гостя (свой декодер H.264
 * рисует в свою поверхность, как камера) или картинка JPEG; квадрат со скруглёнными углами,
 * поверх — плашка "lg" (рамка, имя, свечение, когда говорит), справа — "lb" (пузыри субтитров).
 * Нижние субтитры "nc" — по центру между розой и окном камеры. Картинка эфира гостям — ещё один
 * выход (маленький кодировщик Prevyu) со всеми слоями.
 *
 * 2.7.0 (оформление «Визор», Oformlenie.viz): места слоёв — по раскладке Vizor; скобы и линия ("vv", "vn") — под
 * всеми, сцена ("sc") — поверх всего; окно камеры — в золотых скобах вместо белой рамки (четыре угла заливкой).
 *
 * 2.6.7 (Струны, этап 1): основа кадра эфира — игра с карты из Моста 3 ([igra]: он рисует в эту поверхность
 * 1080p, уже с картинкой и суперсэмплингом), а не вид шлема. Только для выходов со слоями (эфир, превью гостям);
 * глаза Плюса по-прежнему смотрят захват экрана. Игра молчит дольше секунды — эфир сам снова на виде шлема.
 */
class Razvilka(private val w: Int, private val h: Int) {
    private val thread = HandlerThread("razvilka").apply { start() }
    private val handler = Handler(thread.looper)
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuf: EGLSurface = EGL14.EGL_NO_SURFACE
    private var tex = 0
    private var program = 0
    /** 2.8.25: световой переход игра ↔ вид шлема (SvetPerehod); 0 — шейдер не собрался, переходы без света. */
    private var svetProg = 0
    private var svetT = -1; private var svetVid = -1; private var svetAspekt = -1
    private var svetAPos = 0; private var svetATex = 0; private var svetUMtx = 0
    private val perehod = SvetPerehod.Tajmer()
    private var bazaIgra: Boolean? = null
    private var perehodIzIgry = false
    private var aPos = 0
    private var aTex = 0
    private var uMtx = 0
    private lateinit var st: SurfaceTexture
    lateinit var input: Surface
        private set
    private val mtx = FloatArray(16)
    private val quad: FloatBuffer = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)
        .let { ByteBuffer.allocateDirect(it.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(it).apply { position(0) } }

    /** Выход: своя поверхность EGL и размер; кадр не чаще раза в gapNs; stamp — ставить время кадра (кодировщику);
     *  sloi — рисовать поверх окно камеры (эфир). */
    private class Out(val surface: Surface, val egl: EGLSurface, var gapNs: Long, val stamp: Boolean, val w: Int, val h: Int,
                      val sloi: Boolean, val bezKamery: Boolean = false) {
        var next = 0L
        var lastTs = 0L
    }

    /** Окно камеры: где и как (Okno.Vid); меняется на ходу. */
    @Volatile var vid = Okno.Vid()
    /** Сколько места под чат справа (точки кадра 1080p): плашка рисует только влезающие сообщения. */
    @Volatile var chatMesto = Nalozhenie.CH
    /** 2.8.7: высота нарисованных сообщений (1080p) — ставим их посередине просвета. */
    @Volatile var chatVysota = 0f
    /** 2.8.8: ширина плашки ника внизу слева (1080p) — субтитры начинаются правее. */
    @Volatile var nkShirina = 0f

    private var ktex = 0
    private var kst: SurfaceTexture? = null
    private var ksurf: Surface? = null
    private val kmtx = FloatArray(16)
    private val kmtxPov = FloatArray(16)                     // kmtx × поворот окна (Okno.povorot)
    private val kmtxTmp = FloatArray(16)                     // 2.8.1: × обрезка своего окна (Okno.obrezka)
    @Volatile private var kameraNs = 0L
    @Volatile private var kw = 0
    @Volatile private var kh = 0
    private var lastScreenNs = 0L
    // Струны: кадр игры от Моста 3 — основа эфира, пока идёт
    private var itex = 0
    private var ist: SurfaceTexture? = null
    private var isurf: Surface? = null
    private val imtx = FloatArray(16)
    @Volatile private var igraNs = 0L
    /** Кадров игры от Моста 3 — для статуса. */
    @Volatile var igraKadrov = 0L
        private set
    // 2.8.30: страница в эфире (Stranica): кадры её дисплея
    private var stex = 0
    private var sst: SurfaceTexture? = null
    private var ssurf: Surface? = null
    private val smtx = FloatArray(16)
    /** Кадров страницы с её открытия (0 — ещё не пришёл ни один: в кадр не ставим). */
    @Volatile var stranicaKadrov = 0L
        private set
    private var programUmen = 0                               // 2.8.30: уменьшенный слой (Плюс 15 %) — 9 выборок, без ряби
    private var aPosU = 0; private var aTexU = 0; private var uMtxU = 0; private var uShagU = 0
    private var program2 = 0
    private var aPos2 = 0
    private var aTex2 = 0
    private var uMtx2 = 0
    /**
     * Плашки поверх эфира: "pv" — правый верх (лицо и налёт; в визоре — только налёт), "pl" — левый низ (визор, 2.7.9:
     * Плюс во весь рост на месте розы ветров; розы больше нет),
     * "lv" — левый верх (топ-донатор и табло соведущего), "nc" — низ по центру (субтитры), "pc" — чат справа,
     * "vse" — весь кадр (итоги); визор (2.7.0): "mz" — «сейчас играет», "vv", "vn" — скобы и линия, "sc" — сцена.
     */
    private class Sloy(val tex: Int) { var w = 0; var h = 0 }
    private val sloi = linkedMapOf<String, Sloy>()
    private val outs = mutableListOf<Out>()

    /** Плитка гостя: видео (OES от декодера) или картинка (JPEG, 2D) — своя текстура на участника. */
    private class Gost {
        var oes = 0
        var st: SurfaceTexture? = null
        var surf: Surface? = null
        val mtx = FloatArray(16)
        val mtxKrop = FloatArray(16)
        @Volatile var vw = 0
        @Volatile var vh = 0
        @Volatile var kadrNs = 0L
        var tex2d = 0
        var kw = 0
        var kh = 0
    }
    private val gosti = java.util.concurrent.ConcurrentHashMap<Int, Gost>()
    /** Плитки гостей в кадре: id участника и место (Raskladka, точки 1080p); ставит Gosti по составу комнаты. */
    @Volatile var plitki: List<Pair<Int, Raskladka.Plitka>> = emptyList()
    /** Гости с выключенной камерой (кнопка у гостя): плитка — сразу круг с буквой, последний кадр не висит. */
    @Volatile var bezKamery: Set<Int> = emptySet()
    private var shOes = Sh(0, 0, 0, 0, 0, 0)                  // программы плиток: видео (OES) и картинка (2D)
    private var sh2d = Sh(0, 0, 0, 0, 0, 0)
    private var shKamera = Sh(0, 0, 0, 0, 0, 0)               // окно камеры: уменьшение в 4 выборки (0 — не собралась)
    private var uShag = 0
    private var uFon = 0
    private var uObrez = 0
    private val uBlik = IntArray(Bliki.MAKS)                  // 2.8.27: зоны бликов (x0, y0, x1, y1 в текстуре)
    private val blikT = FloatArray(4)
    private var blikFbo = 0
    private var blikTex = 0
    private var blikW = 0
    private var blikH = 0
    private var released = false

    /** Кадров от захвата — для статуса. */
    @Volatile var frames = 0L
        private set

    private val yashchik = Yashchik<Bitmap>()
    private val chernoviki = HashMap<String, Bitmap>()          // буферы писателя (Nalozhenie), по углу
    @Volatile private var zhdetRisovaniya = false
    /** Всего на загрузки плашек в видеокарту (нс) и сколько их было. */
    @Volatile var plashkiNs = 0L
        private set
    @Volatile var zagruzok = 0L
        private set
    /** За последнюю секунду: кадров экрана (то, что видит игрок), мс загрузок плашек, загрузок. */
    @Volatile private var ekranFpsS = 0f
    @Volatile var plashkiMsSek = 0f
        private set
    @Volatile var zagruzokSek = 0
        private set
    /** Сколько кадров в секунду отдаём глазам Плюса (ставит CaptureService). */
    @Volatile var glazaFps = 0
        private set
    private var okno0 = 0L
    private var oknoKadrov = 0L
    private var oknoNs = 0L
    private var oknoZagruzok = 0L

    /** Кадров экрана в секунду; экран стоит дольше секунды — 0. */
    val ekranFps: Float get() = if (System.nanoTime() - lastScreenNs > 1_000_000_000L) 0f else ekranFpsS

    init {
        sync { setup() }
    }

    /** Добавить выход: fps — сколько кадров в секунду ему отдавать; ow×oh — его размер (масштаб — видеокарта). */
    fun add(surface: Surface, fps: Int, stamp: Boolean, ow: Int = w, oh: Int = h, sloi: Boolean = false,
            bezKamery: Boolean = false) = sync {
        val egl = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(egl != EGL14.EGL_NO_SURFACE) { "EGL: поверхность выхода не создана (0x${Integer.toHexString(EGL14.eglGetError())})" }
        outs += Out(surface, egl, 1_000_000_000L / fps.coerceIn(1, 120), stamp, ow, oh, sloi, bezKamery)
    }

    /**
     * 2.8.15 «свой глаз» (OcenkaEfira): у выхода [surface] не чаще раза в [kazhdyeNs] центральный кусок w×h кадра
     * читается прямо перед отправкой кодировщику; [vzyat] получает время кадра (то же, что у кодировщика) и RGBA
     * (строки снизу вверх, как отдаёт glReadPixels). Нет замера — null, ничего не читается.
     */
    class Etalon(val surface: Surface, val kazhdyeNs: Long, val w: Int, val h: Int, val vzyat: (Long, ByteArray) -> Unit) {
        var posl = 0L
        val buf: java.nio.ByteBuffer = java.nio.ByteBuffer.allocateDirect(w * h * 4)
    }
    @Volatile var etalon: Etalon? = null

    /** 2.8.20 «снимок» (Snimok): заказ одного кадра эфира целиком; берёт поток развилки, зовёт vzyat(w, h, rgba). */
    private val snimokZakaz = java.util.concurrent.atomic.AtomicReference<((Int, Int, ByteArray) -> Unit)?>(null)

    /**
     * Заказать снимок: следующий кадр выхода эфира (со слоями и окном камеры, самый большой; нет его — клип шлема)
     * читается целиком прямо перед кодировщиком. [vzyat] получает размер и RGBA (строки снизу вверх) на потоке развилки —
     * пусть только отдаст байты дальше. false — выхода со слоями нет (эфир не идёт).
     */
    fun zakazatSnimok(vzyat: (Int, Int, ByteArray) -> Unit): Boolean {
        if (!sync { outs.any { it.sloi } }) return false
        snimokZakaz.set(vzyat)
        return true
    }

    /** Не дождались — заказ снять (иначе он сработал бы в следующем эфире). */
    fun otmenitSnimok() = snimokZakaz.set(null)

    private fun celSnimka(): Out? = outs.filter { it.sloi && !it.bezKamery }.maxByOrNull { it.w * it.h }
        ?: outs.filter { it.sloi }.maxByOrNull { it.w * it.h }

    /** Поверхность для декодера камеры (одна; повторный вызов — та же). */
    fun kamera(): Surface = sync {
        ksurf ?: run {
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            ktex = oesTexture()
            val k = SurfaceTexture(ktex)
            k.setOnFrameAvailableListener({ kadrKamery() }, handler)
            kst = k
            Surface(k).also { ksurf = it }
        }
    }

    /** Поверхность для Моста 3 (Струны): кадр игры 1920×1080 — основа эфира. Повторный вызов — та же. */
    fun igra(): Surface = sync {
        check(!released) { "эфир кончился" }
        isurf ?: run {
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            itex = oesTexture()
            val k = SurfaceTexture(itex)
            k.setDefaultBufferSize(w, h)
            k.setOnFrameAvailableListener({ kadrIgry() }, handler)
            ist = k
            Surface(k).also { isurf = it }
        }
    }

    /** 2.8.30: поверхность для экрана страницы (Stranica) размером [sw]×[sh]; повторный вызов — та же, с новым размером. */
    fun stranica(sw: Int, sh: Int): Surface = sync {
        check(!released) { "эфир кончился" }
        sst?.setDefaultBufferSize(sw, sh)
        ssurf ?: run {
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            stex = oesTexture()
            val k = SurfaceTexture(stex)
            k.setDefaultBufferSize(sw, sh)
            k.setOnFrameAvailableListener({ kadrStranicy() }, handler)
            sst = k
            Surface(k).also { ssurf = it }
        }
    }

    /** Страницу закрыли: поверхность и текстуру — прочь. */
    fun stranicaUbrat() = sync {
        if (released) return@sync
        osvoboditStranicu()
    }

    private fun osvoboditStranicu() {
        stranicaKadrov = 0
        sst?.setOnFrameAvailableListener(null)
        ssurf?.release()
        sst?.release()
        if (stex != 0) {
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            GLES20.glDeleteTextures(1, intArrayOf(stex), 0)
        }
        stex = 0; sst = null; ssurf = null
        Oformlenie.vidno.remove("stranica")
    }

    /** Страница в кадре сейчас: открыта, не скрыта и уже нарисовала хоть кадр. */
    private fun stranicaPokaz(): StranicaMesto.Pokaz? = StranicaMesto.pokaz?.takeIf { sst != null && stranicaKadrov > 0 }

    /** Игра в основе эфира сейчас (кадры не старше секунды). */
    fun igraIdyot() = ist != null && System.nanoTime() - igraNs < 1_000_000_000L

    /** Мост 3 больше не нужен (основа — снова вид шлема): поверхность прочь. */
    fun igraUbrat() = sync {
        if (released) return@sync
        igraNs = 0
        osvoboditIgru()
    }

    private fun osvoboditIgru() {
        ist?.setOnFrameAvailableListener(null)
        isurf?.release()
        ist?.release()
        if (itex != 0) {
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            GLES20.glDeleteTextures(1, intArrayOf(itex), 0)
        }
        itex = 0; ist = null; isurf = null
    }

    /** Когда основа эфира рисовала в последний раз: игра, если идёт, иначе захват экрана. */
    private fun osnovaNs() = if (igraIdyot()) igraNs else lastScreenNs

    /** Размер кадра камеры (от декодера) — для пропорций окна. */
    fun kameraRazmer(w: Int, h: Int) {
        if (w > 0 && h > 0) { kw = w; kh = h }
    }

    /** Плашка в правом верхнем углу (лицо и налёт). */
    fun plashka(b: Bitmap?) = sloy("pv", b)

    /** Частота выхода (глаза Плюса: меньше во время разговора — 2.3.9); поменяется со следующего кадра. */
    fun fps(surface: Surface, fps: Int) {
        if (surface === glazaSurface) glazaFps = fps
        handler.post { outs.firstOrNull { it.surface === surface }?.gapNs = 1_000_000_000L / fps.coerceIn(1, 120) }
    }

    /** Какой выход — глаза Плюса (для glazaFps). */
    @Volatile var glazaSurface: Surface? = null
        set(v) { field = v; glazaFps = 0 }

    /**
     * Плашка в кадре эфира: "pv", "ln", "lv", "nc", "pc", "vse" (см. Sloy; размер задан для 1080p,
     * в 720p — меньше). null — убрать. Кладёт копию в почтовый ящик и сразу возвращается (2.3.9):
     * картинку можно менять сразу после вызова; в видеокарту её отнесёт поток развилки.
     */
    fun sloy(ugol: String, b: Bitmap?) {
        if (released) return
        if (b == null) {
            yashchik.polozhit(ugol, null)?.let { it.recycle() }
            synchronized(chernoviki) { chernoviki.remove(ugol) }?.recycle()
        } else {
            val ch = synchronized(chernoviki) { chernoviki.remove(ugol) }
                ?.takeIf { !it.isRecycled && it.width == b.width && it.height == b.height }
                ?: Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
            Canvas(ch).drawBitmap(b, 0f, 0f, KOPIYA)
            yashchik.polozhit(ugol, ch)?.let { staroe ->
                val lishnee = synchronized(chernoviki) { chernoviki.put(ugol, staroe) }
                if (lishnee != null && lishnee !== staroe) lishnee.recycle()
            }
        }
        // экран стоит — без кадров захвата новая плашка не попала бы в эфир: развилка заберёт сама
        if (System.nanoTime() - osnovaNs() > 50_000_000L && !zhdetRisovaniya) {
            zhdetRisovaniya = true
            handler.post {
                zhdetRisovaniya = false
                if (!released && System.nanoTime() - osnovaNs() > 50_000_000L) {
                    EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
                    var n = 0
                    while (n < 8 && zabrat()) n++                    // экран стоит — забрать всё сразу
                    schet(System.nanoTime())
                    risovat(System.nanoTime(), tolkoSloi = true)
                }
            }
        }
    }

    /** Из ящика — одну плашку в видеокарту (самую давнюю из новых). Поток развилки. false — нового нет. */
    private fun zabrat(): Boolean = yashchik.zabrat { ugol, b ->
        val t0 = System.nanoTime()
        if (b == null || b.isRecycled) sloi[ugol]?.let { it.w = 0; it.h = 0 }
        else zagruzit(ugol, b)
        plashkiNs += System.nanoTime() - t0
        zagruzok++
    }

    /** Счётчики за секунду: кадры экрана, время и число загрузок плашек. */
    private fun schet(now: Long) {
        if (okno0 == 0L) { okno0 = now; oknoKadrov = frames; oknoNs = plashkiNs; oknoZagruzok = zagruzok; return }
        val dt = now - okno0
        if (dt < 1_000_000_000L) return
        ekranFpsS = (frames - oknoKadrov) * 1e9f / dt
        plashkiMsSek = (plashkiNs - oknoNs) / 1e6f * (1e9f / dt)
        zagruzokSek = ((zagruzok - oknoZagruzok) * 1_000_000_000L / dt).toInt()
        okno0 = now; oknoKadrov = frames; oknoNs = plashkiNs; oknoZagruzok = zagruzok
    }

    /** Картинку угла — в текстуру (поток развилки, контекст уже текущий). */
    private fun zagruzit(ugol: String, b: Bitmap) {
        val sl = sloi.getOrPut(ugol) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            Sloy(t[0])
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sl.tex)
        if (b.width == sl.w && b.height == sl.h) GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, b)
        else GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        sl.w = b.width; sl.h = b.height
    }

    /** Камеры больше нет: окно прочь, текстуру — освободить (после остановки декодера). */
    fun kameraUbrat() = sync {
        if (released) return@sync
        kameraNs = 0
        kst?.setOnFrameAvailableListener(null)
        ksurf?.release()
        kst?.release()
        if (ktex != 0) {
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            GLES20.glDeleteTextures(1, intArrayOf(ktex), 0)
        }
        ktex = 0; kst = null; ksurf = null
    }

    /** Убрать выход (до release поверхности у её хозяина). */
    fun remove(surface: Surface) = sync {
        val o = outs.firstOrNull { it.surface === surface } ?: return@sync
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
        EGL14.eglDestroySurface(display, o.egl)
        outs -= o
    }

    fun release() {
        sync {
            released = true
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            for (o in outs) EGL14.eglDestroySurface(display, o.egl)
            outs.clear()
            st.setOnFrameAvailableListener(null)
            input.release()
            st.release()
            kst?.setOnFrameAvailableListener(null)
            ksurf?.release()
            kst?.release()
            if (ktex != 0) GLES20.glDeleteTextures(1, intArrayOf(ktex), 0)
            osvoboditIgru()
            osvoboditStranicu()
            if (programUmen != 0) GLES20.glDeleteProgram(programUmen)
            for (g in gosti.values) gostOsvobodit(g)
            gosti.clear()
            for (sl in sloi.values) GLES20.glDeleteTextures(1, intArrayOf(sl.tex), 0)
            sloi.clear()
            for (b in yashchik.vse()) b.recycle()
            synchronized(chernoviki) { chernoviki.values.forEach { it.recycle() }; chernoviki.clear() }
            if (program2 != 0) GLES20.glDeleteProgram(program2)
            if (shOes.p != 0) GLES20.glDeleteProgram(shOes.p)
            if (sh2d.p != 0) GLES20.glDeleteProgram(sh2d.p)
            if (shKamera.p != 0) GLES20.glDeleteProgram(shKamera.p)
            if (program != 0) GLES20.glDeleteProgram(program)
            GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, pbuf)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }
        thread.quitSafely()
    }

    private fun setup() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL не запустился" }
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL_RECORDABLE_ANDROID, 1,                 // поверхность кодировщика
            EGL14.EGL_NONE)
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, attrs, 0, cfgs, 0, 1, n, 0) && n[0] > 0) { "EGL: нет подходящего формата" }
        config = cfgs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "EGL: контекст не создан" }
        pbuf = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)

        program = program(VERTEX, FRAGMENT)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aTex = GLES20.glGetAttribLocation(program, "aTex")
        uMtx = GLES20.glGetUniformLocation(program, "uMtx")
        program2 = program(VERTEX, FRAGMENT_2D)
        aPos2 = GLES20.glGetAttribLocation(program2, "aPos")
        aTex2 = GLES20.glGetAttribLocation(program2, "aTex")
        uMtx2 = GLES20.glGetUniformLocation(program2, "uMtx")
        fun sh(p: Int) = Sh(p, GLES20.glGetAttribLocation(p, "aPos"), GLES20.glGetAttribLocation(p, "aTex"),
            GLES20.glGetUniformLocation(p, "uMtx"), GLES20.glGetUniformLocation(p, "uRazmer"), GLES20.glGetUniformLocation(p, "uR"),
            GLES20.glGetUniformLocation(p, "uA"))
        shOes = sh(program(VERTEX_PLITKA, FRAGMENT_PLITKA))
        sh2d = sh(program(VERTEX_PLITKA, FRAGMENT_PLITKA_2D))
        try {                                         // не собралась — окно камеры рисуем как раньше
            shKamera = sh(program(VERTEX_KAMERA, FRAGMENT_KAMERA))
            uShag = GLES20.glGetUniformLocation(shKamera.p, "uShag")
            uFon = GLES20.glGetUniformLocation(shKamera.p, "uFon")
            uObrez = GLES20.glGetUniformLocation(shKamera.p, "uObrez")
            for (i in 0 until Bliki.MAKS) uBlik[i] = GLES20.glGetUniformLocation(shKamera.p, "uB$i")
        } catch (e: Exception) { shKamera = Sh(0, 0, 0, 0, 0, 0) }
        try {                                         // 2.8.30: уменьшенный слой; не собралась — как обычный
            programUmen = program(VERTEX, FRAGMENT_2D_UMEN)
            aPosU = GLES20.glGetAttribLocation(programUmen, "aPos"); aTexU = GLES20.glGetAttribLocation(programUmen, "aTex")
            uMtxU = GLES20.glGetUniformLocation(programUmen, "uMtx"); uShagU = GLES20.glGetUniformLocation(programUmen, "uShag")
        } catch (e: Exception) { programUmen = 0 }
        try {                                         // 2.8.25: свет — не собрался, переходы как раньше (рывком)
            svetProg = program(VERTEX_PLITKA, FRAGMENT_SVET)
            svetAPos = GLES20.glGetAttribLocation(svetProg, "aPos"); svetATex = GLES20.glGetAttribLocation(svetProg, "aTex")
            svetUMtx = GLES20.glGetUniformLocation(svetProg, "uMtx"); svetT = GLES20.glGetUniformLocation(svetProg, "uT")
            svetVid = GLES20.glGetUniformLocation(svetProg, "uVid"); svetAspekt = GLES20.glGetUniformLocation(svetProg, "uAspekt")
        } catch (e: Exception) { svetProg = 0 }
        tex = oesTexture()
        st = SurfaceTexture(tex)
        st.setDefaultBufferSize(w, h)
        st.setOnFrameAvailableListener({ draw() }, handler)
        input = Surface(st)
    }

    private fun oesTexture(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun draw() {
        if (released) return
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
        st.updateTexImage()
        st.getTransformMatrix(mtx)
        val ts = st.timestamp.takeIf { it > 0 } ?: System.nanoTime()
        frames++
        lastScreenNs = System.nanoTime()
        zabrat()                                     // не больше одной плашки за кадр экрана
        schet(lastScreenNs)
        risovat(ts, tolkoSloi = false, bezSloev = igraIdyot())     // эфир рисует кадр игры, не экран
    }

    /** Кадр игры от Моста 3: рисуем выходы эфира (со слоями) — у них теперь своя основа. */
    private fun kadrIgry() {
        val k = ist ?: return
        if (released) return
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
        try { k.updateTexImage() } catch (e: Exception) { return }
        k.getTransformMatrix(imtx)
        val ts = k.timestamp.takeIf { it > 0 } ?: System.nanoTime()
        igraNs = System.nanoTime()
        igraKadrov++
        risovat(ts, tolkoSloi = true)
    }

    /** 2.8.30: новый кадр страницы. Экран и камера стоят — рисуем выход эфира сами (как кадр камеры). */
    private fun kadrStranicy() {
        val k = sst ?: return
        if (released) return
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
        try { k.updateTexImage() } catch (e: Exception) { return }
        k.getTransformMatrix(smtx)
        stranicaKadrov++
        val t = System.nanoTime()
        if (StranicaMesto.pokaz != null && t - osnovaNs() > 50_000_000L && t - kameraNs > 50_000_000L) {
            zabrat(); schet(t)
            risovat(t, tolkoSloi = true)
        }
    }

    /** Новый кадр камеры. Экран стоит (захват молчит) — рисуем выход эфира сами, иначе окно застыло бы. */
    private fun kadrKamery() {
        val k = kst ?: return
        if (released) return
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
        k.updateTexImage()
        k.getTransformMatrix(kmtx)
        kameraNs = System.nanoTime()
        Oformlenie.blikZakaz.getAndSet(null)?.let { kadrDlyaBlikov(it) }
        if (kameraNs - osnovaNs() > 50_000_000L) {
            zabrat()                                 // экран стоит — плашки забирает кадр камеры
            schet(kameraNs)
            risovat(kameraNs, tolkoSloi = true)
        }
    }

    /**
     * 2.8.27: кадр камеры как есть (без окна, поворота и зеркала) — маленький, 240 точек по длинной стороне — для поиска
     * бликов на фоне (Bliki). Строки — снизу вверх; доли этого кадра — «картинка камеры», в ней и зоны.
     */
    private fun kadrDlyaBlikov(vzyat: (Int, Int, ByteArray) -> Unit) {
        val dl = 240
        val w = if (kw >= kh) dl else maxOf(16, dl * kw / maxOf(1, kh))
        val h = if (kw >= kh) maxOf(16, dl * kh / maxOf(1, kw)) else dl
        try {
            if (blikFbo == 0 || blikW != w || blikH != h) {
                if (blikFbo != 0) { GLES20.glDeleteFramebuffers(1, intArrayOf(blikFbo), 0); GLES20.glDeleteTextures(1, intArrayOf(blikTex), 0) }
                val t = IntArray(1); GLES20.glGenTextures(1, t, 0); blikTex = t[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blikTex)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                val f = IntArray(1); GLES20.glGenFramebuffers(1, f, 0); blikFbo = f[0]
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blikFbo)
                GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, blikTex, 0)
                blikW = w; blikH = h
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blikFbo)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glDisable(GLES20.GL_BLEND)
            kvadrat(ktex, kmtx)
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            val b = ByteArray(w * h * 4); buf.rewind(); buf.get(b)
            vzyat(w, h, b)
        } catch (x: Throwable) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            vzyat(0, 0, ByteArray(0))
        }
    }

    private fun risovat(ts0: Long, tolkoSloi: Boolean, bezSloev: Boolean = false) {
        val igra = igraIdyot()
        val seychasMs = System.currentTimeMillis()
        val bylo = bazaIgra
        if (bylo != null && bylo != igra && EfirPerehod.vkl && svetProg != 0) { perehod.start(seychasMs, SvetPerehod.VHOD); perehodIzIgry = bylo }
        if (EfirPerehod.proba && svetProg != 0) { EfirPerehod.proba = false; perehod.start(seychasMs, SvetPerehod.VHOD); perehodIzIgry = igra }
        bazaIgra = igra
        val pt = perehod.t(seychasMs)
        val snimokDlya = if (snimokZakaz.get() != null) celSnimka() else null
        for (o in outs) {
            if (tolkoSloi && !o.sloi) continue
            if (bezSloev && o.sloi) continue
            if (ts0 < o.next) continue
            // ровно fps в среднем: следующий слот — через gap; отстали больше чем на слот — с этого кадра
            o.next = if (ts0 - o.next > o.gapNs) ts0 + o.gapNs else o.next + o.gapNs
            val ts = if (ts0 <= o.lastTs) o.lastTs + 1_000_000 else ts0     // время кадра кодировщику — только вперёд
            o.lastTs = ts
            if (!EGL14.eglMakeCurrent(display, o.egl, o.egl, context)) continue
            GLES20.glViewport(0, 0, o.w, o.h)
            val sp = if (o.sloi) stranicaPokaz() else null                  // 2.8.30: страница в эфире
            if (o.sloi && sp == null) Oformlenie.vidno.remove("stranica")
            if (o.sloi && !o.bezKamery && vid.rezhim == "krupno" && kameraVidna()) {
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            } else if (sp?.rezhim == "ves") {
                kvadrat(stex, smtx)                                          // страница — вместо игры, остальное поверх
                Oformlenie.vidno["stranica"] = floatArrayOf(0f, 0f, StranicaMesto.W, StranicaMesto.H)
            } else {
                if (o.sloi && igra) kvadrat(itex, imtx) else kvadrat(tex, mtx)
                if (o.sloi && pt != null) svetNa(o, pt, if (perehodIzIgry) itex else tex, if (perehodIzIgry) imtx else mtx)
            }
            if (o.sloi) {
                for (u in RAMKA) sloi[u]?.let { plashkaNa(o, u, it) }      // скобы визора — под всем
                val vUglu = sp?.rezhim == "ugol"                             // 2.8.30: страница в углу — поверх игры и плашек,
                if (!vUglu) {                                                //   под окном камеры, гостями, Плюсом и субтитрами
                    if (!o.bezKamery) okno(o)                                // клип шлема (2.7.9) — без окна камеры
                    plitkiNa(o)
                }
                for ((ugol, sl) in sloi) if (ugol !in POZZHE && !(vUglu && ugol in NAD_STRANICEJ)) plashkaNa(o, ugol, sl)
                if (vUglu && sp != null) {
                    stranicaNa(o, sp)
                    if (!o.bezKamery) okno(o)
                    plitkiNa(o)
                    for (u in NAD_STRANICEJ) sloi[u]?.let { plashkaNa(o, u, it) }
                }
                sloi["vse"]?.let { plashkaNa(o, "vse", it) }               // итоги вечера — поверх всего
                sloi["sc"]?.let { plashkaNa(o, "sc", it) }                 // сцена визора — и поверх итогов
                sloi["sp"]?.let { plashkaNa(o, "sp", it) }                 // 2.8.5: живой Плюс — поверх сцены и итогов
            }
            if (o === snimokDlya) snimokZakaz.getAndSet(null)?.let { vzyat ->    // 2.8.20: снимок — кадр как уйдёт в эфир
                try {
                    val buf = ByteBuffer.allocateDirect(o.w * o.h * 4).order(ByteOrder.nativeOrder())
                    GLES20.glReadPixels(0, 0, o.w, o.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
                    val b = ByteArray(o.w * o.h * 4); buf.rewind(); buf.get(b)
                    vzyat(o.w, o.h, b)
                } catch (x: Throwable) { }
            }
            etalon?.let { e -> if (o.surface === e.surface && ts - e.posl >= e.kazhdyeNs) {
                e.posl = ts
                e.buf.clear()
                GLES20.glReadPixels((o.w - e.w) / 2, (o.h - e.h) / 2, e.w, e.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, e.buf)
                val b = ByteArray(e.w * e.h * 4); e.buf.rewind(); e.buf.get(b)
                try { e.vzyat(ts, b) } catch (x: Exception) { }
            } }
            if (o.stamp) EGLExt.eglPresentationTimeANDROID(display, o.egl, ts)
            EGL14.eglSwapBuffers(display, o.egl)
        }
    }

    /** 2.8.25: портал света — старая основа [t] снаружи кольца, новая (уже нарисована) — внутри, свет — поверх. */
    private fun svetNa(o: Out, t01: Float, t: Int, m: FloatArray) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(svetProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t)
        GLES20.glUniformMatrix4fv(svetUMtx, 1, false, m, 0)
        GLES20.glUniform1f(svetT, t01); GLES20.glUniform1f(svetVid, perehod.vid.toFloat())
        GLES20.glUniform1f(svetAspekt, o.w.toFloat() / maxOf(1, o.h))
        quad.position(0)
        GLES20.glVertexAttribPointer(svetAPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(svetAPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(svetATex, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(svetATex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun kvadrat(t: Int, m: FloatArray) {
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t)
        GLES20.glUniformMatrix4fv(uMtx, 1, false, m, 0)
        quad.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /**
     * Плашка в своём углу — в самом углу, отступ 1 % высоты (Александр 08.10: налёт «в самом верху
     * правого угла», компас «в самом углу левом»); "nc" — внизу по центру (субтитры, 5 % от низа);
     * "pc" — чат справа между плашкой Плюса и окном камеры; "vse" — во весь кадр (итоги вечера);
     * "mz" — «сейчас играет» (2.5.6): справа над окном камеры, чат — над ней.
     * Начало координат GL — внизу слева.
     */
    private fun plashkaNa(o: Out, ugol: String, sl: Sloy) {
        if (sl.w == 0) return
        val s = o.h / 1080f
        var w = (sl.w * s).toInt()
        var h = (sl.h * s).toInt()
        val m = o.h / 100
        var x = if (ugol.startsWith("l")) m else o.w - w - m
        var y = if (ugol.endsWith("n")) m else o.h - h - m
        if (ugol == "nk" && Oformlenie.viz) {                           // 2.8.8: пульс плашки ссылок — от левого нижнего угла
            val k = Vizor.nkPuls(Vizor.nkPulsT(System.currentTimeMillis()))
            if (k != 1f) { w = (w * k).toInt(); h = (h * k).toInt() }
        }
        if (ugol == "nc" && Oformlenie.viz && Oformlenie.mestoSloya("nc") == null) {   // 2.8.10: не влезли меж плашкой и камерой — меньше
            val k = titryLevo(o)[1]
            if (k < 1f) { w = (w * k).toInt(); h = (h * k).toInt() }
        }
        if (ugol == "sc") { x = 0; y = 0; w = o.w; h = o.h }
        else if (Oformlenie.viz) {
            if (!mestoViz(o, ugol, sl, w, h)) { Oformlenie.vidno.remove(ugol); return }
            val k = 1080f / o.h                                // 2.8.12: где слой на самом деле — Плюсу (/efir/mesto)
            val sp = if (ugol == "pl") stranicaPokaz() else null
            if (sp != null && sp.plusK < 0.999f) {             // 2.8.30: страница видна — Плюс меньше, в своём же углу
                val p = floatArrayOf(x0Viz.toFloat(), (o.h - y0Viz - h).toFloat(), w.toFloat(), h.toFloat())
                val m = StranicaMesto.plusMalo(p, sp.plusK, StranicaMesto.ugolPlusa(p, o.w.toFloat(), o.h.toFloat()))
                val mw = maxOf(1, m[2].toInt()); val mh = maxOf(1, m[3].toInt())
                Oformlenie.vidno[ugol] = floatArrayOf(m[0] * k, m[1] * k, mw * k, mh * k)
                return risovatSloy(m[0].toInt(), o.h - m[1].toInt() - mh, mw, mh, sl, umen = true)
            }
            Oformlenie.vidno[ugol] = floatArrayOf(x0Viz * k, (o.h - y0Viz - h) * k, w * k, h * k)
            return risovatSloy(x0Viz, y0Viz, w, h, sl)
        }
        when (ugol) {
            "nc" -> { x = nizCentr(o, w) - w / 2; y = o.h * 5 / 100 }
            "lg", "lb" -> { x = 0; y = o.h - ((Raskladka.SLOY_Y + sl.h) * s).toInt() }   // слои гостей: от точки (0; SLOY_Y) 1080p
            "vse" -> { x = 0; y = 0; w = o.w; h = o.h }
            "al" -> { x = (o.w - w) / 2; y = o.h - (Opoveshchenie.VERH * s).toInt() - h }   // 2.7.8: оповещение — сверху по центру
            "dn" -> { x = m; y = o.h - (Raskladka.VERH * s).toInt() - h }                    // 2.8.2: строка доната — слева под табло
            "mz" -> {                         // музыка: справа над окном камеры (без камеры — над субтитрами)
                val zazor = (8 * s).toInt()
                y = kameraVerh(o)?.let { it + zazor } ?: (o.h * 5 / 100 + (Nalozhenie.TH * s).toInt() + zazor)
            }
            "pc" -> {                         // чат: справа, между плашкой Плюса и окном камеры (и музыкой)
                val zazor = (8 * s).toInt()
                val pv = sloi["pv"]?.takeIf { it.w > 0 }
                val verh = o.h - m - (pv?.let { (it.h * s).toInt() } ?: 0) - zazor
                val mz = sloi["mz"]?.takeIf { it.w > 0 }?.let { (it.h * s).toInt() + zazor } ?: 0
                val niz = (kameraVerh(o)?.let { it + zazor }
                    ?: (o.h * 5 / 100 + (Nalozhenie.TH * s).toInt() + zazor)) + mz    // без камеры — над субтитрами
                chatMesto = ((verh - niz) / s).toInt().coerceIn(0, Nalozhenie.CH)
                if (verh - niz < (60 * s).toInt()) return
                y = niz                       // новые сообщения — внизу картинки; лишнее срежет сверху
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
                GLES20.glScissor(x, niz, w, verh - niz)
            }
        }
        risovatSloy(x, y, w, h, sl)
    }

    private var x0Viz = 0
    private var y0Viz = 0

    /**
     * Место слоя в стиле «Визор» (Vizor, точки 1080p от верха → GL от низа): в x0Viz, y0Viz. false — не рисовать
     * (чату нет места). Чат — правый столбец между налётом и окном камеры; «сейчас играет» — наверху по центру.
     */
    private fun mestoViz(o: Out, ugol: String, sl: Sloy, w: Int, h: Int): Boolean {
        val s = o.h / 1080f
        fun gl(verh: Float) = o.h - (verh * s).toInt() - h            // верх слоя (1080p) → низ в GL
        var x = (Vizor.STOLB_X * s).toInt()
        var y: Int
        // 2.8.12: своё место слоя (голосом через Плюса) — левый верхний угол из настроек, вместо обычного
        Oformlenie.mestoSloya(ugol)?.let { m ->
            // 2.8.45: слой субтитров стал выше (верх пуст) — карточка остаётся там, где он её поставил
            val verh = if (ugol == "nc") m[1] - (Vizor.TH_SLOY - Vizor.TH) else m[1]
            x = (m[0] * s).toInt().coerceIn(0, maxOf(0, o.w - w)); y = gl(verh).coerceIn(0, maxOf(0, o.h - h))
            if (ugol == "pc") chatMesto = Vizor.CH                     // чат на своём месте — без поиска просвета
            x0Viz = x; y0Viz = y
            return true
        }
        when (ugol) {
            "vv" -> { x = 0; y = gl(0f) }
            "vn" -> { x = 0; y = 0 }
            "pv" -> { x = (Vizor.PV.l * s).toInt(); y = gl(Vizor.PV.t) }
            "lv" -> { x = (Vizor.LV.l * s).toInt(); y = gl(Vizor.LV.t) }
            "pl" -> {                                                                       // Плюс дома стоит на плашке —
                val p = plusMesto()                                                         // в её пульс поднимается с ней
                val pod = if (Oformlenie.plusMesto == null && sloi["nk"]?.let { it.w > 0 } == true)
                    Vizor.NK_H * (Vizor.nkPuls(Vizor.nkPulsT(System.currentTimeMillis())) - 1f) else 0f
                x = (p[0] * s).toInt(); y = gl(p[1] - pod)
            }          // 2.7.9: место розы; 2.8.7: любое
            "nc" -> {                                                                       // 2.8.10: не влезли — меньше, низ на месте
                val t = titryLevo(o)
                x = (t[0] * s).toInt(); y = gl(Vizor.TITRY_VERH_SLOYA + Vizor.TH_SLOY * (1f - t[1]))
            }
            "lg", "lb" -> { x = 0; y = o.h - ((Raskladka.SLOY_Y + sl.h) * s).toInt() }
            "vse" -> { x = 0; y = 0 }
            "al" -> { x = (o.w - w) / 2; y = gl(Opoveshchenie.VERH) }                      // 2.7.8: оповещение — сверху по центру
            "sp" -> { x = (Vizor.spX * s).toInt(); y = gl(Vizor.spY) }                    // 2.8.5: живой Плюс сцены
            "sv" -> y = gl(Vizor.SCHET_VERH)                                                 // 2.8.2: счётчики — под налётом
            "nk" -> { x = (Vizor.NK_X * s).toInt(); y = gl(Vizor.NK_VERH) }   // 2.8.8: ник — в нижнем левом углу, под Плюсом
            "dn" -> {                                                                        // строка доната — под карточкой топа
                x = ((Vizor.LEVO - 4f) * s).toInt()
                y = gl(if (sloi["lv"]?.let { it.w > 0 } == true) Vizor.DN_VERH else Vizor.VERH)
            }
            "mz" -> { x = (Vizor.MUZ.l * s).toInt(); y = gl(Vizor.MUZ.t) }   // наверху по центру (2.7.9)
            "pc" -> {
                // 2.8.2: под счётчиками, если они есть. 2.8.7 (Александр 12.11: окно камеры меньше, сдвинуто, «своё» —
                // чат падал вниз, под окно): просвет столбца ищем по всем помехам — окно камеры в любом виде и Плюс,
                // если его поставили в столбец; сообщения — посередине самого большого просвета.
                val sv = sloi["sv"]?.takeIf { it.w > 0 }?.let { (it.h + Vizor.ZAZOR) * s } ?: 0f
                val verh = o.h - ((Vizor.CHAT_VERH + sv) * s).toInt()
                val (niz, vrh) = Razmetka.prosvet(niz = o.h - (Vizor.NIZ * s).toInt(), verh = verh, x0 = x, x1 = o.w,
                    pomehi = pomehiStolba(o), zazor = (Vizor.ZAZOR * s).toInt())
                chatMesto = ((vrh - niz) / s).toInt().coerceIn(0, Vizor.CH)
                if (vrh - niz < (60 * s).toInt()) return false
                y = niz + Razmetka.poSeredine(vrh - niz, (chatVysota * s).toInt())
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
                GLES20.glScissor(x, niz, w, vrh - niz)
            }
            else -> { x = if (ugol.startsWith("l")) o.h / 100 else o.w - w - o.h / 100; y = if (ugol.endsWith("n")) o.h / 100 else o.h - h - o.h / 100 }
        }
        x0Viz = x; y0Viz = y
        return true
    }

    /** 2.8.30: страница в углу — где Плюс (или в заданном углу), в рамке: золотой в визоре, светлой в старом стиле. */
    private fun stranicaNa(o: Out, sp: StranicaMesto.Pokaz) {
        val s = o.h / 1080f
        val p = plusMesto()
        val ugol = sp.ugol ?: if (Oformlenie.viz) StranicaMesto.ugolPlusa(floatArrayOf(p[0], p[1], Vizor.PL_W.toFloat(), Vizor.PL_H.toFloat())) else "pv"
        val kam = if (!o.bezKamery && kameraVidna() && vid.rezhim != "krupno")      // окно камеры — обойти
            vidnoOkna(o).let { v -> val k = 1080f / o.h; floatArrayOf(v[0] * k, (o.h - v[1] - v[3]) * k, v[2] * k, v[3] * k) } else null
        val r = StranicaMesto.obojti(StranicaMesto.mesto("ugol", ugol, sp.dolya), kam)    // точки 1080p от верха
        val x = (r[0] * s).toInt(); val w = (r[2] * s).toInt(); val h = (r[3] * s).toInt()
        val y = o.h - (r[1] * s).toInt() - h
        val b = maxOf(2, o.h / 360)
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(x - b, y - b, w + 2 * b, h + 2 * b)
        if (Oformlenie.viz) GLES20.glClearColor(0xF2 / 255f, 0xC2 / 255f, 0x30 / 255f, 1f) else GLES20.glClearColor(0.93f, 0.93f, 0.93f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glViewport(x, y, w, h)
        kvadrat(stex, smtx)
        Oformlenie.vidno["stranica"] = r
    }

    /** Субтитры визора (1080p): [левый край, масштаб] — между Плюсом с плашкой и окном камеры внизу справа. */
    private fun titryLevo(o: Out): FloatArray {
        val v = vid
        val k = 1080f / o.h
        var pravo = Vizor.PRAVO
        if (kameraVidna() && v.rezhim != "krupno") {      // 2.8.8: окно в любом виде, если доходит до полосы субтитров
            val r = vidnoOkna(o)
            if (r[1] * k < Vizor.TH + 4f && r[0] * k > Vizor.W / 2f) pravo = minOf(pravo, r[0] * k)
        }
        // слева — плашка ника под Плюсом и сам Плюс, если он внизу слева. 2.8.10 (Александр 16.11): в пульс плашки
        // субтитры стоят на месте — не ездят за ней и не наезжают на окно камеры
        var levo = maxOf(Vizor.PL.r, if (Oformlenie.mestoSloya("nk") == null) Vizor.NK_X + nkShirina else 0f)   // 2.8.12: плашку унесли — не мешает
        val p = plusMesto()
        if (sloi["pl"]?.let { it.w > 0 } == true && p[1] + Vizor.PL_H > Vizor.TITRY_VERH && p[0] < Vizor.W / 2f)
            levo = maxOf(levo, p[0] + Vizor.PL_W)
        return Vizor.titryMesto(pravo, levo)
    }

    private fun risovatSloy(x: Int, y: Int, w: Int, h: Int, sl: Sloy, umen: Boolean = false) {
        GLES20.glViewport(x, y, w, h)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)   // Bitmap — с умноженной альфой
        val u = umen && programUmen != 0                    // 2.8.30: сильно меньше картинки — 9 выборок на точку
        val ap = if (u) aPosU else aPos2; val at = if (u) aTexU else aTex2
        GLES20.glUseProgram(if (u) programUmen else program2)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sl.tex)
        GLES20.glUniformMatrix4fv(if (u) uMtxU else uMtx2, 1, false, PEREVOROT, 0)
        if (u) GLES20.glUniform2f(uShagU, 1f / (3f * maxOf(1, w)), 1f / (3f * maxOf(1, h)))
        quad.position(0)
        GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(ap)
        quad.position(2)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    /**
     * Центр нижних субтитров (2.5.0; старый стиль): от левого края (розы с 2.7.9 нет) до окна камеры внизу справа (или
     * слева) — длинная строка не уходит под окно.
     */
    private fun nizCentr(o: Out, shir: Int): Int {
        val s = o.h / 1080f
        val m = o.h / 100
        var levo = sloi["ln"]?.takeIf { it.w > 0 }?.let { m + (it.w * s).toInt() } ?: m
        var pravo = o.w - m
        val v = vid
        if (kameraVidna() && v.rezhim == "ugol" && v.gde.endsWith("n")) {
            val r = vidnoOkna(o)
            if (v.gde.startsWith("p")) pravo = minOf(pravo, r[0] - m) else levo = maxOf(levo, r[0] + r[2] + m)
        }
        return Raskladka.centrNiza(o.w, levo, pravo, shir)
    }

    // ---------- гости (2.5.0) ----------

    /** Поверхность для декодера видео гостя [id] (одна на гостя; повторный вызов — та же). */
    fun gostPoverhnost(id: Int): Surface = sync {
        val g = gosti.getOrPut(id) { Gost() }
        g.surf ?: run {
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            g.oes = oesTexture()
            val t = SurfaceTexture(g.oes)
            t.setOnFrameAvailableListener({ kadrGostya(g) }, handler)
            g.st = t
            Surface(t).also { g.surf = it }
        }
    }

    /** Размер видео гостя (от декодера) — для обрезки в квадрат. */
    fun gostRazmer(id: Int, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        handler.post { gosti[id]?.let { it.vw = w; it.vh = h } }
    }

    /** Кадр-картинка гостя (JPEG, без WebCodecs у браузера): в текстуру на потоке развилки, потом recycle. */
    fun gostKartinka(id: Int, b: Bitmap) {
        if (released) { b.recycle(); return }
        handler.post {
            if (released) { b.recycle(); return@post }
            EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
            val g = gosti.getOrPut(id) { Gost() }
            if (g.tex2d == 0) {
                val t = IntArray(1)
                GLES20.glGenTextures(1, t, 0)
                g.tex2d = t[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, g.tex2d)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, g.tex2d)
            if (b.width == g.kw && b.height == g.kh) GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, b)
            else GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
            g.kw = b.width; g.kh = b.height
            g.kadrNs = System.nanoTime()
            b.recycle()
            if (g.kadrNs - osnovaNs() > 50_000_000L) { zabrat(); schet(g.kadrNs); risovat(g.kadrNs, tolkoSloi = true) }
        }
    }

    /** Гостя нет (вышел): декодер уже остановлен — текстуры прочь. */
    fun gostUbrat(id: Int) = sync {
        if (released) return@sync
        val g = gosti.remove(id) ?: return@sync
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
        gostOsvobodit(g)
    }

    /** Видно ли видео гостя (кадр за последние 2 с) — иначе плашка рисует круг с буквой. */
    fun gostVidno(id: Int): Boolean {
        if (id in bezKamery) return false
        val g = gosti[id] ?: return false
        return g.kadrNs != 0L && System.nanoTime() - g.kadrNs < 2_000_000_000L
    }

    private fun gostOsvobodit(g: Gost) {
        g.st?.setOnFrameAvailableListener(null)
        g.surf?.release()
        g.st?.release()
        if (g.oes != 0) GLES20.glDeleteTextures(1, intArrayOf(g.oes), 0)
        if (g.tex2d != 0) GLES20.glDeleteTextures(1, intArrayOf(g.tex2d), 0)
        g.oes = 0; g.tex2d = 0; g.st = null; g.surf = null
    }

    private fun kadrGostya(g: Gost) {
        val t = g.st ?: return
        if (released) return
        EGL14.eglMakeCurrent(display, pbuf, pbuf, context)
        t.updateTexImage()
        t.getTransformMatrix(g.mtx)
        g.kadrNs = System.nanoTime()
        g.kw = 0                                                     // видео сильнее картинки
        if (g.kadrNs - osnovaNs() > 50_000_000L && g.kadrNs - kameraNs > 50_000_000L) {
            zabrat(); schet(g.kadrNs); risovat(g.kadrNs, tolkoSloi = true)
        }
    }

    /** Плитки гостей поверх кадра эфира: квадрат со скруглёнными углами, видео обрезано по центру. */
    private fun plitkiNa(o: Out) {
        val ps = plitki
        if (ps.isEmpty()) return
        val s = o.h / 1080f
        val now = System.nanoTime()
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        for ((id, p) in ps) {
            val g = gosti[id] ?: continue
            if (g.kadrNs == 0L || now - g.kadrNs > 2_000_000_000L || id in bezKamery) continue   // нет видео — круг с буквой (плашка)
            val st = (p.s * s).toInt()
            val x = (p.x * s).toInt()
            val y = o.h - ((p.y + p.s) * s).toInt()
            GLES20.glViewport(x, y, st, st)
            val video = g.st != null && g.kw == 0
            val sh = if (video) shOes else sh2d
            GLES20.glUseProgram(sh.p)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            if (video) {
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, g.oes)
                android.opengl.Matrix.multiplyMM(g.mtxKrop, 0, g.mtx, 0, krop(g.vw, g.vh), 0)
            } else {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, g.tex2d)
                android.opengl.Matrix.multiplyMM(g.mtxKrop, 0, PEREVOROT, 0, krop(g.kw, g.kh), 0)
            }
            GLES20.glUniformMatrix4fv(sh.uMtx, 1, false, g.mtxKrop, 0)
            GLES20.glUniform2f(sh.uRazmer, st.toFloat(), st.toFloat())
            GLES20.glUniform1f(sh.uR, Raskladka.RADIUS * s)
            if (sh.uA >= 0) GLES20.glUniform1f(sh.uA, p.a)              // 2.7.9: прозрачность плитки — gosti prozrachnost
            quad.position(0)
            GLES20.glVertexAttribPointer(sh.aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(sh.aPos)
            quad.position(2)
            GLES20.glVertexAttribPointer(sh.aTex, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(sh.aTex)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private class Sh(val p: Int, val aPos: Int, val aTex: Int, val uMtx: Int, val uRazmer: Int, val uR: Int, val uA: Int = -1)

    /** Верх окна камеры (GL — от низа кадра, с рамкой), если окно справа внизу и видно; иначе null. */
    /** Левый верхний угол Плюса (1080p): своё место или куда поставили (/efir/plus). */
    private fun plusMesto(): FloatArray = Oformlenie.plusMesto ?: Vizor.plusDomoy()

    /** Помехи чату в правом столбце (GL, от низа): окно камеры в любом виде и Плюс. [x, y, w, h]. */
    private fun pomehiStolba(o: Out): List<IntArray> {
        val s = o.h / 1080f
        val L = ArrayList<IntArray>()
        if (kameraVidna()) L += vidnoOkna(o)
        if (sloi["pl"]?.let { it.w > 0 } == true) {
            val p = plusMesto()
            val ph = (Vizor.PL_H * s).toInt()
            L += intArrayOf((p[0] * s).toInt(), o.h - (p[1] * s).toInt() - ph, (Vizor.PL_W * s).toInt(), ph)
        }
        return L
    }

    private fun kameraVerh(o: Out): Int? {
        val v = vid
        if (!kameraVidna() || v.rezhim != "ugol" || v.gde != "pn") return null
        val r = vidnoOkna(o)
        return r[1] + r[3] + maxOf(2, o.h / 360)
    }

    /** 2.8.13: срезанные края окна (с вырезанным фоном и без), доли окна; null — нет (или шейдер камеры не собран). */
    private fun obrezOkna(): FloatArray? =
        if (shKamera.p != 0) Oformlenie.fonObrez.takeIf { z -> z.any { it > 0f } } else null

    /** Где рисуется окно камеры (GL, от низа) — со сдвигом за край на срезанное (Okno.sdvigObrezki). */
    private fun mestoOkna(o: Out): IntArray {
        val v = vid
        return Okno.sdvigObrezki(Okno.mesto(o.w, o.h, Okno.proporcii(kw, kh, v.povorot), v), o.w, o.h, v, obrezOkna())
    }

    /** Видимая часть окна камеры (GL, от низа): то, что видят зрители. */
    private fun vidnoOkna(o: Out): IntArray = Okno.vidimoe(mestoOkna(o), obrezOkna())

    /** Камера шлёт кадры (не молчит дольше секунды) и окно не скрыто. */
    private fun kameraVidna() = kst != null && kw > 0 && vid.rezhim != "skryt" &&
        System.nanoTime() - kameraNs < 1_000_000_000L

    /** Окно камеры поверх кадра эфира (начало координат GL — внизу слева). */
    private fun okno(o: Out) {
        if (!kameraVidna()) { Oformlenie.vidno.remove("kamera"); return }
        val v = vid
        val ar = Okno.proporcii(kw, kh, v.povorot)
        val r = mestoOkna(o)                              // 2.8.13: со срезанными краями — сдвинуто за край кадра
        val fon = if (shKamera.p == 0) "net" else Oformlenie.fon      // 2.8.7: вырезанный фон — без скоб и рамки
        val z = obrezOkna()
        val vi = Okno.vidimoe(r, z)                          // 2.8.13: скобы и рамка — вокруг видимой части
        if (fon != "net") Unit
        else if (v.rezhim != "krupno" && Oformlenie.viz) {        // визор: золотые скобы по углам окна
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            GLES20.glClearColor(0xF2 / 255f, 0xC2 / 255f, 0x30 / 255f, 1f)
            for (p in Vizor.skobyKamery(vi[0], vi[1], vi[2], vi[3], o.h / 1080f)) {
                GLES20.glScissor(p[0], p[1], p[2], p[3])
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            }
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        } else if (v.rezhim != "krupno") {
            val b = maxOf(2, o.h / 360)                     // рамка
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            GLES20.glScissor(vi[0] - b, vi[1] - b, vi[2] + 2 * b, vi[3] + 2 * b)
            GLES20.glClearColor(0.93f, 0.93f, 0.93f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        }
        GLES20.glViewport(r[0], r[1], r[2], r[3])
        android.opengl.Matrix.multiplyMM(kmtxPov, 0, kmtx, 0, Okno.povorot(v.povorot), 0)
        if (v.rezhim == "svoe" && r[3] > 0) {                // 2.8.1: своё окно — картинка заполняет, края срезаны
            System.arraycopy(kmtxPov, 0, kmtxTmp, 0, 16)
            android.opengl.Matrix.multiplyMM(kmtxPov, 0, kmtxTmp, 0, Okno.obrezka(r[2].toFloat() / r[3], ar), 0)
        }
        if (Oformlenie.zerkalo) {                            // 2.8.12: зеркально — x окна → 1 − x
            System.arraycopy(kmtxPov, 0, kmtxTmp, 0, 16)
            android.opengl.Matrix.multiplyMM(kmtxPov, 0, kmtxTmp, 0, ZERKALO, 0)
        }
        val kk = 1080f / o.h                                 // 2.8.12: где окно камеры на самом деле — Плюсу
        Oformlenie.vidno["kamera"] = floatArrayOf(vi[0] * kk, (o.h - vi[1] - vi[3]) * kk, vi[2] * kk, vi[3] * kk)
        if (shKamera.p == 0) return kvadrat(ktex, kmtxPov)
        val umen = maxOf(r[2], r[3]) < maxOf(kw, kh)      // кадр телефона больше окна — уменьшаем
        val smes = fon != "net" || z != null              // 2.8.13: срезанные края прозрачны и без вырезанного фона
        if (smes) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA) }
        GLES20.glUseProgram(shKamera.p)
        GLES20.glUniform2f(uFon, if (fon == "zel") 1f else if (fon == "sin") 2f else 0f, Oformlenie.fonPorog())
        if (z != null) GLES20.glUniform4f(uObrez, z[0], z[1], z[2], z[3]) else GLES20.glUniform4f(uObrez, 0f, 0f, 0f, 0f)
        val bl = if (fon != "net") Oformlenie.bliki else emptyList()       // 2.8.27: зоны бликов — в координаты текстуры
        for (i in 0 until Bliki.MAKS) {
            val t = bl.getOrNull(i)?.let { Bliki.vTeksture(it, kmtx) }
            if (t != null) GLES20.glUniform4f(uBlik[i], t[0], t[1], t[2], t[3]) else GLES20.glUniform4f(uBlik[i], 2f, 2f, 2f, 2f)
        }
        val shag = umen || fon != "net"                   // 2.8.9: вырезу фона нужны соседи и без уменьшения
        kvadratKamery(kmtxPov, if (shag) 0.25f / r[2] else 0f, if (shag) 0.25f / r[3] else 0f)
        if (smes) GLES20.glDisable(GLES20.GL_BLEND)
    }

    /**
     * Окно камеры. Одна выборка на точку при уменьшении (1080p телефона в окно ~500 точек) теряет
     * мелочь и даёт «лесенку» и мерцание шума — 4 выборки по четвертям точки окна (2.5.5, Александр
     * 17.10: «картинка с камеры слабовата»). sx, sy — четверть точки окна в долях окна (0 — одна выборка).
     */
    private fun kvadratKamery(m: FloatArray, sx: Float, sy: Float) {
        val k = shKamera
        GLES20.glUseProgram(k.p)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ktex)
        GLES20.glUniformMatrix4fv(k.uMtx, 1, false, m, 0)
        GLES20.glUniform2f(uShag, sx, sy)
        quad.position(0)
        GLES20.glVertexAttribPointer(k.aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(k.aPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(k.aTex, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(k.aTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "шейдер: " + GLES20.glGetShaderInfoLog(s) }
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "программа GL: " + GLES20.glGetProgramInfoLog(p) }
        return p
    }

    /** Выполнить на потоке развилки и дождаться; исключение — наружу. */
    private fun <T> sync(block: () -> T): T {
        if (Looper.myLooper() == thread.looper) return block()
        var result: Result<T>? = null
        val done = CountDownLatch(1)
        handler.post {
            result = runCatching(block)
            done.countDown()
        }
        check(done.await(3, TimeUnit.SECONDS)) { "развилка не ответила" }
        return result!!.getOrThrow()
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        /** Слои скоб визора — рисуются первыми; POZZHE — не в общем проходе (свой черёд). */
        private val RAMKA = listOf("vv", "vn")
        private val POZZHE = setOf("vv", "vn", "vse", "sc", "sp")
        /** 2.8.30: страница в углу — эти слои поверх неё (Плюс, субтитры, оповещение, строка доната). */
        private val NAD_STRANICEJ = listOf("pl", "nc", "al", "dn")
        /** Копия картинки как есть (с умноженной альфой) — в буфер ящика. */
        private val KOPIYA = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        private val VERTEX = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uMtx;
            varying vec2 vTex;
            void main() { gl_Position = aPos; vTex = (uMtx * aTex).xy; }
        """.trimIndent()
        /** Bitmap в текстуре — строкой 0 вниз: переворачиваем t → 1 − t. */
        private val PEREVOROT = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        private val FRAGMENT_2D = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D sTex;
            void main() { gl_FragColor = texture2D(sTex, vTex); }
        """.trimIndent()
        /** 2.8.30: слой, сильно уменьшенный (Плюс 15 %): среднее 3×3 выборок по точке выхода — без ряби и «лесенки». */
        private val FRAGMENT_2D_UMEN = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D sTex;
            uniform vec2 uShag;
            void main() {
                vec4 c = vec4(0.0);
                for (int i = -1; i <= 1; i++) {
                    for (int j = -1; j <= 1; j++) { c += texture2D(sTex, vTex + vec2(float(i), float(j)) * uShag); }
                }
                gl_FragColor = c / 9.0;
            }
        """.trimIndent()
        /** Плитка гостя: vUv — точка плитки 0…1 (для скруглённых углов). */
        private val VERTEX_PLITKA = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uMtx;
            varying vec2 vTex;
            varying vec2 vUv;
            void main() { gl_Position = aPos; vTex = (uMtx * aTex).xy; vUv = aPos.xy * 0.5 + 0.5; }
        """.trimIndent()
        /** Скругление: расстояние до прямоугольника со скруглёнными углами; край — 1 точка сглаживания. */
        private const val MASKA = """
            uniform vec2 uRazmer;
            uniform float uR;
            float maska() {
                vec2 p = (vUv - 0.5) * uRazmer;
                vec2 q = abs(p) - (uRazmer * 0.5 - uR);
                float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uR;
                return clamp(0.5 - d, 0.0, 1.0);
            }
        """
        /** 2.8.25: световой переход (SvetPerehod.GLSL): старое снаружи кольца, свет поверх; смешение ONE, ONE_MINUS_SRC_ALPHA. */
        private val FRAGMENT_SVET = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            varying vec2 vUv;
            uniform samplerExternalOES sTex;
            uniform float uT;
            uniform float uVid;
            uniform float uAspekt;
        """.trimIndent() + "\n" + SvetPerehod.GLSL + """
            void main() { vec4 s = svet(vUv, uAspekt, uT, uVid); gl_FragColor = vec4(texture2D(sTex, vTex).rgb * s.a + s.rgb, s.a); }
        """.trimIndent()
        private val FRAGMENT_PLITKA = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            varying vec2 vUv;
            uniform samplerExternalOES sTex;
            $MASKA
            uniform float uA;
            void main() { float a = maska() * uA; gl_FragColor = vec4(texture2D(sTex, vTex).rgb * a, a); }
        """.trimIndent()
        private val FRAGMENT_PLITKA_2D = """
            precision mediump float;
            varying vec2 vTex;
            varying vec2 vUv;
            uniform sampler2D sTex;
            $MASKA
            uniform float uA;
            void main() { float a = maska() * uA; gl_FragColor = vec4(texture2D(sTex, vTex).rgb * a, a); }
        """.trimIndent()

        /** Квадрат из середины кадра w×h: матрица текстурных координат (по столбцам), умножается справа. */
        fun krop(w: Int, h: Int): FloatArray {
            if (w <= 0 || h <= 0 || w == h) return floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
            return if (w > h) { val k = h.toFloat() / w; floatArrayOf(k, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, (1 - k) / 2, 0f, 0f, 1f) }
            else { val k = w.toFloat() / h; floatArrayOf(1f, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f, 0f, 0f, (1 - k) / 2, 0f, 1f) }
        }

        /**
         * Окно камеры: шаг на четверть точки окна, переведённый в координаты текстуры той же матрицей
         * (с поворотом окна), — 4 выборки вокруг середины точки (каждая ещё и сглаженная, LINEAR).
         */
        /** 2.8.12: зеркало окна камеры — координата текстуры окна x → 1 − x (по столбцам). */
        private val ZERKALO = floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f)

        private val VERTEX_KAMERA = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uMtx;
            uniform vec2 uShag;
            varying vec2 vTex;
            varying vec2 vDx;
            varying vec2 vDy;
            varying vec2 vOkno;
            void main() {
                gl_Position = aPos;
                vOkno = aPos.xy * 0.5 + 0.5;                 // место в окне: (0;0) — левый низ, (1;1) — правый верх
                vTex = (uMtx * aTex).xy;
                vDx = (uMtx * vec4(uShag.x, 0.0, 0.0, 0.0)).xy;
                vDy = (uMtx * vec4(0.0, uShag.y, 0.0, 0.0)).xy;
            }
        """.trimIndent()
        /** Координаты — highp: в mediump сдвиг на четверть точки 1080p-кадра тонет в округлении. */
        private val FRAGMENT_KAMERA = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTex;
            varying vec2 vDx;
            varying vec2 vDy;
            uniform samplerExternalOES sTex;
            varying vec2 vOkno;
            uniform vec2 uFon;      // 2.8.7: x — 0 нет, 1 зелёный, 2 синий фон прочь; y — порог «фонности» (меньше — смелее)
            uniform vec4 uObrez;    // 2.8.11: края окна прочь — доли слева, сверху, справа, снизу
            // 2.8.27 блики на фоне (Bliki): зоны в координатах текстуры (x0, y0, x1, y1); пустая — (2, 2, 2, 2)
            uniform vec4 uB0; uniform vec4 uB1; uniform vec4 uB2; uniform vec4 uB3; uniform vec4 uB4; uniform vec4 uB5;
            float vZone(vec4 z) { return step(z.x, vTex.x) * step(vTex.x, z.z) * step(z.y, vTex.y) * step(vTex.y, z.w); }
            float blik(vec3 c) {                    // светлое, серое, не кожа — как Bliki.blik
                float mx = max(c.r, max(c.g, c.b)); float mn = min(c.r, min(c.g, c.b));
                return smoothstep(0.45, 0.6, mx) * (1.0 - smoothstep(0.3, 0.45, (mx - mn) / max(mx, 0.01)))
                    * (1.0 - smoothstep(0.05, 0.1, c.r - c.g));
            }
            // 2.8.10 (Александр 16.11: «зелёный разных оттенков, неровный»): «насколько это фон» — доля от яркости
            // (тень складки и пятно света одинаково). 2.8.11 (его снимок: бирюзовое пятно ткани под холодным светом,
            // тёмная кайма по краям, зеленца на волосах): бирюза — фон, только когда красного почти нет (голубая одежда
            // остаётся); край поджат на ~1 точку; прозрачность — по точке и восьми соседям; зелёный отсвет на
            // волосах и плечах гасится к среднему красного и синего.
            float fonnost(vec3 c) {
                float f = uFon.x < 1.5 ? c.g : c.b;
                float o = uFon.x < 1.5 ? c.b : c.g;
                float n = max(f, 0.12);
                float sosed = mix(0.75, 0.55, smoothstep(0.5, 0.7, (f - c.r) / n));
                return (f - max(c.r, o * sosed)) / n;
            }
            float alfa(vec2 p) { return 1.0 - smoothstep(uFon.y, uFon.y + 0.15, fonnost(texture2D(sTex, p).rgb)); }
            void main() {
                vec4 c = 0.25 * (texture2D(sTex, vTex - vDx - vDy) + texture2D(sTex, vTex + vDx - vDy)
                    + texture2D(sTex, vTex - vDx + vDy) + texture2D(sTex, vTex + vDx + vDy));
                if (uFon.x > 0.5) {
                    vec2 sx = vDx * 6.0, sy = vDy * 6.0;
                    float a = 0.28 * (1.0 - smoothstep(uFon.y, uFon.y + 0.15, fonnost(c.rgb)))
                        + 0.09 * (alfa(vTex + sx) + alfa(vTex - sx) + alfa(vTex + sy) + alfa(vTex - sy)
                        + alfa(vTex + sx + sy) + alfa(vTex - sx + sy) + alfa(vTex + sx - sy) + alfa(vTex - sx - sy));
                    a = smoothstep(0.4, 0.95, a);                                           // край поджат: тёмной каймы нет
                    float z = max(max(max(vZone(uB0), vZone(uB1)), max(vZone(uB2), vZone(uB3))), max(vZone(uB4), vZone(uB5)));
                    a *= 1.0 - z * blik(c.rgb);                                             // 2.8.27: блик фона прочь
                    if (uFon.x < 1.5) c.g = min(c.g, 0.5 * max(c.r, c.b) + 0.25 * (c.r + c.b) + 0.02);   // отсвет фона прочь
                    else c.b = min(c.b, 0.5 * max(c.r, c.g) + 0.25 * (c.r + c.g) + 0.02);
                    c = vec4(c.rgb * a, a);                                                 // с умноженной альфой
                }
                // 2.8.13: края окна прочь — и с вырезанным фоном, и без (альфа умножена: смешение ONE, 1 − альфа)
                c *= step(uObrez.x, vOkno.x) * step(uObrez.z, 1.0 - vOkno.x) * step(uObrez.w, vOkno.y) * step(uObrez.y, 1.0 - vOkno.y);
                gl_FragColor = c;
            }
        """.trimIndent()

        private val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            uniform samplerExternalOES sTex;
            void main() { gl_FragColor = texture2D(sTex, vTex); }
        """.trimIndent()
    }
}
