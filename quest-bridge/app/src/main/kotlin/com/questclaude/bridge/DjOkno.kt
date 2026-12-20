package com.questclaude.bridge

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Окно «Плюс · DJ» (2.8.21): DJ-пульт отдельной панелью Quest — кнопка «🎛 DJ-ПУЛЬТ» в шторке «🎵 МУЗЫКА» главного окна
 * (или «Плюс · DJ» в библиотеке приложений). Пальцами напрямую, как клавиатура Quest: касание — сразу, несколько пальцев
 * сразу, наведение руки или луча — золотая кайма, щелчок клавиши — только в ухо. Музыку пульт не играет сам: он ведёт
 * плеер muzyka (через Hub.fon.pult) и звук моста (FonMiks: фильтр, полосы, эхо, «тише», громкости). Пэды — звуки моста
 * без задержки (SoundPool) в шлем и прямо в звук эфира, если эфир идёт. «ЗАПИСЬ» — микс в файл на шлеме (DjZapis):
 * пишет и с закрытым окном, пока не нажмут ещё раз. Закрыть окно — пульт гаснет, мост работает.
 */
class DjOkno : Activity() {
    private var panel: DjPanel? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        panel = DjPanel(this).also { setContentView(it) }
    }

    // 2.8.28: окно живёт, пока его ВИДНО (onStart…onStop), а не пока оно в фокусе: на Quest панель без фокуса
    // получает onPause, но остаётся на экране — раньше пульт тогда замирал (▶ и деки показывали старое), а через минуту
    // стоящие деки выгружались, хотя окно висело перед глазами.
    override fun onStart() { super.onStart(); panel?.zhit(true) }

    override fun onRequestPermissionsResult(kod: Int, r: Array<out String>, otv: IntArray) {
        super.onRequestPermissionsResult(kod, r, otv)
        if (kod == DjPanel.RAZRESHENIE_KOD) panel?.trekiObnovit()                    // 2.8.21: разрешили «Музыку» — список
    }
    override fun onStop() { panel?.zhit(false); super.onStop() }
    override fun onDestroy() { panel?.osvobodit(); super.onDestroy() }
}

/** 2.8.33 (Александр 16.12: «окна Микшер A и Микшер B по бокам пульта — утверждаем»): шторка деки отдельным окном. */
open class MikserOkno(private val n: Int) : Activity() {
    private var panel: DjPanel? = null
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        panel = DjPanel(this, n).also { setContentView(it) }
    }
    override fun onStart() { super.onStart(); panel?.zhit(true) }
    override fun onStop() { panel?.zhit(false); super.onStop() }
    override fun onDestroy() { panel?.osvobodit(); super.onDestroy() }
}
class MikserOknoA : MikserOkno(0)
class MikserOknoB : MikserOkno(1)

class DjPanel(ctx: Context, private val mikser: Int = -1) : View(ctx), DjPult.Deystviya {
    private val pult = DjPult(this, mikser)
    private val ris = DjRisunok(VizorKist.shrift(ctx, Vizor.SHRIFT_ZAGOLOVKOV, 700, Typeface.DEFAULT_BOLD),
        VizorKist.shrift(ctx, Vizor.SHRIFT_TEKSTA, 600, Typeface.DEFAULT))
    private val zvuki = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build()).build()   // в эфир — сами, PCM (как оповещения)
    private var tikId = -1
    @Volatile private var zhivo = false
    private var poslSost = 0L
    /** 2.8.23: что было на экране в прошлый кадр, держим ли экран включённым. */
    private var bylOtpechatok = 0L
    private var ekranDerzhim = true
    /** 2.8.22: звуки в открытом списке строки студии (Trek.id — номер здесь). */
    private var zvukiSpisok: List<StudiyaZvuki.Zvuk> = emptyList()
    private var ehoDo = 0f
    private var duckSohr: Runnable? = null

    init {
        isFocusable = true
        if (mikser >= 0) { pult.stranica = DjPult.DEKI; pult.shtorka[mikser] = true; pult.shtorkaDolya[mikser] = 1f }
        else Hub.fon?.okno?.let { o -> pult.stranica = o.stranica; pult.znach["tik"] = if (o.tik) 1f else 0f; pult.para = o.para   // 2.8.23: как закрыли
            for ((n, da) in listOf(o.shtorkaA, o.shtorkaB).withIndex()) { pult.shtorka[n] = da; pult.shtorkaDolya[n] = if (da) 1f else 0f } }
        try { tikId = zvuki.load(tikFayl(ctx).absolutePath, 1) } catch (e: Exception) { }
        pult.napev = NAPEV                                                    // 2.8.35: напев — один на мост (окна пульта)
        if (mikser < 0) NAPEV_TIK = { silnaya -> if (tikId > 0) zvuki.play(tikId, if (silnaya) 0.9f else 0.6f, if (silnaya) 0.9f else 0.6f, 3, 0, if (silnaya) 1.5f else 1f) }
        thread(name = "dj-pady", isDaemon = true) { DjPult.PADY.forEach { Opoveshchenie.pcm(ctx, it) } }   // для эфира — заранее
    }

    fun zhit(da: Boolean) {
        if (zhivo != da) VIDNO.addAndGet(if (da) 1 else -1)                 // 2.8.33: пульт и окна микшеров — видно хоть одно
        zhivo = da
        Hub.djOknoVidno = VIDNO.get() > 0
        if (da) { bylOtpechatok = 0L; sverit(true); postOnAnimation(kadr) } else {
            if (pult.otpustitVse()) invalidate()
            if (mikser < 0) Hub.fon?.let { f ->                                     // 2.8.33: окно микшера не пишет состояние пульта
                if (f.studiyaIzmenenMs > 0) f.studiyaSohranit()                     // 2.8.22: проект студии — в файл
                f.okno = DjSostoyanie.Okno(pult.stranica, (pult.znach["tik"] ?: 1f) > 0.5f, pult.shtorka[0], pult.shtorka[1], pult.para)
                f.djSohranit()                                                      // 2.8.23: ручки, деки, вкладка
            }
            // 2.8.23: окно закрыто — через минуту деки, что стоят, отдадут память (поток не держим: одна отложенная проверка)
            OTLOZHENO.removeCallbacks(VYGRUZIT); OTLOZHENO.postDelayed(VYGRUZIT, VYGRUZIT_CHEREZ_MS)
        }
    }

    fun osvobodit() { if (zhivo) VIDNO.decrementAndGet(); zhivo = false; try { zvuki.release() } catch (e: Exception) { } }

    /**
     * Пока окно видно: состояние моста → пульт. 2.8.23: что-то идёт (музыка, деки, студия, запись, палец) — 30 раз в
     * секунду, иначе 4 раза; перерисовка — только если на экране что-то поменялось; экран шлема держим включённым, только
     * пока что-то идёт.
     */
    private val kadr = object : Runnable {
        private var posl = 0L
        override fun run() {
            if (!zhivo) return
            val t = System.currentTimeMillis()
            val zhivoe = pult.zhivoe()
            if (t - posl >= (if (zhivoe) 33 else 250)) {
                posl = t
                pult.kadr(t); sverit(false); Hub.fon?.studiyaSohranitEsliNado(t)
                val o = pult.otpechatok()
                if (o != bylOtpechatok) { bylOtpechatok = o; invalidate() }
                ekran(zhivoe)
            }
            postOnAnimation(this)
        }
    }

    private fun ekran(derzhat: Boolean) {
        if (derzhat == ekranDerzhim) return
        ekranDerzhim = derzhat
        val w = (context as? Activity)?.window ?: return
        if (derzhat) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun sverit(vse: Boolean) {
        val fon = Hub.fon
        pult.mostEst = fon != null
        if (fon == null) return
        val m = fon.miks
        m.spektr.copyInto(pult.spektr)
        val d = m.dj
        val eq = if (pult.eqCel >= 0) m.deki.fx[pult.eqCel].eq else d                       // 2.8.26: ВСЁ / A / B
        pult.obshchij = d.opisanie()                                                        // 2.8.28: общий звук — словами
        pult.zapisZhdyot = fon.zapisZhdyot?.let { (im, _, n) -> "${"ABCD"[n]} · $im" } ?: ""   // 2.8.29
        fon.zapisNeVlezla.let { t -> if (t.isNotEmpty() && t != neVlezlaPokazano) { neVlezlaPokazano = t; pult.soobshchit(t[0].uppercase() + t.substring(1)) } }
        pult.avtoNaDeku = fon.avtoNaDeku
        pult.obhod = m.obhod                                                                // 2.8.28 «РЕЖИМ» и схемы
        pult.shemaAkt = fon.shemy.aktivnaya
        for (i in 0 until DjPult.SHEM) pult.shemyZanyaty[i] = fon.shemy.zanyata(i + 1)
        pult.shemaIzmeneno = fon.shemy.izmeneno(m)
        pult.izMosta("filtr", eq.filtr); pult.izMosta("nizkie", eq.nizkie); pult.izMosta("srednie", eq.srednie)
        pult.izMosta("vysokie", eq.vysokie)
        fon.svoiPady.kakie().copyInto(pult.svoiPady)
        if (!pult.derzhit("eho_udar")) pult.izMosta("eho", d.eho)
        for (i in 0..2) pult.izMosta("kill$i", if (eq.kill[i]) 1f else 0f)
        pult.izMosta("shlem", m.gromShlem); pult.izMosta("efir", m.gromEfir)
        pult.izMosta("duck", 1f - m.duck)
        val dk = fon.miks.deki                                           // 2.8.21: деки
        for (n in 0..1) {                                                // 2.8.29: окно — пара A·B или C·D (pult.para)
            val dn = r(n)
            val z = dk.deka(dn); val v = pult.deki[n]
            v.nazvanie = z.nazvanie; v.igraet = z.igraet; v.dolya = z.dolya; v.cue = z.cueDolya
            v.pozMs = z.pozMs; v.dlitMs = z.dlitMs; v.oshibka = z.oshibka
            v.gotovo = if (z.gotov) 1f else if (z.vsego > 0) z.zagruzheno.toFloat() / z.vsego else 0f
            z.obzor.copyInto(v.obzor)
            val s = if (n == 0) "a" else "b"
            v.bpm = if (z.bpm > 0) (z.bpm * abs(1 + z.temp)).toFloat() else 0f   // 2.8.31: назад — тот же BPM по модулю
            // 2.8.26 FX: петли, метки, гейн, полосы, эффект
            val fx = dk.fx[dn]
            v.petlyaDoli = z.petlyaDoli; for (i in 0..3) v.metki[i] = z.metki[i] >= 0
            v.fxTip = fx.tip; v.fxDolya = fx.dolya; v.diapazon = (z.diapazon * 100).toInt(); v.tormozit = z.tormozit
            v.vhod = z.vhodEst; pult.izMosta("klyuch_$s", if (z.klyuch) 1f else 0f)
            pult.izMosta("povtor_$s", if (z.povtor) 1f else 0f); pult.izMosta("petlya_$s", if (z.petlya) 1f else 0f)
            pult.izMosta("fx_vkl_$s", if (fx.vkl) 1f else 0f); pult.izMosta("fx_sila_$s", fx.sila)
            pult.izMosta("gain_$s", pult.gainV(z.gainDb)); pult.izMosta("filtr_$s", fx.eq.filtr)
            pult.izMosta("nizkie_$s", fx.eq.nizkie); pult.izMosta("srednie_$s", fx.eq.srednie); pult.izMosta("vysokie_$s", fx.eq.vysokie)
            for (i in 0..2) pult.izMosta("ubrat${i}_$s", if (fx.eq.kill[i]) 1f else 0f)              // 2.8.27: шторка
            pult.izMosta("temp_$s", z.temp / z.diapazon.coerceAtLeast(0.08f))
            pult.izMosta("kanal_$s", dk.kanal[dn])
            pult.izMosta("uho_$s", if (dk.uho[dn]) 1f else 0f)
            v.storona = dk.storona[dn]
        }
        pult.izMosta("kross", dk.kross)
        pult.izMosta("igra", IgraMiks.gromkost); pult.izMosta("igra_avto", if (IgraMiks.avto) 1f else 0f)
        pult.igraMuz = IgraMiks.muzG()
        studiyaSverit(fon)                                               // 2.8.22: студия
        dirizherSverit(fon)                                              // 2.8.32: дирижёр
        val mp = fon.muzPoz()                                            // 2.8.24: полоска трека, скорость
        pult.muzPoz = mp?.first?.toFloat() ?: -1f; pult.muzDlit = mp?.second?.toFloat() ?: 0f
        if (!pult.skorTyanu) { pult.muzSkorost = fon.muzSk.toFloat(); pult.izMosta("skor", pult.skorV(pult.muzSkorost)) }   // 2.8.26
        pult.izMosta("muz_krug", if (fon.muzPovtor) 1f else 0f)
        Hub.djZapis?.let { z ->                                          // запись
            pult.zapisIdet = z.idet; pult.zapisSek = z.sek; pult.zapisUroven = z.uroven
            pult.zapisSohranenMs = z.sohranenMs; pult.zapisOshibka = z.oshibka
            pult.izMosta("golos", if (z.golos) 1f else 0f)
        }
        val t = System.currentTimeMillis()
        if (!vse && t - poslSost < 500) return
        poslSost = t
        pult.plejerZhiv = true                                           // 2.8.29: музыка — дека A, плеер всегда «жив»
        val j = try { JSONObject(fon.muzykaSostoyanie()) } catch (e: Exception) { return }
        pult.igraet = j.optBoolean("igraet")
        pult.trek = j.optString("trek"); pult.avtor = j.optString("avtor")
        pult.pleylist = j.optString("aktivnyy")
        val pl = j.optJSONArray("pleylisty")
        pult.pleylisty = (0 until (pl?.length() ?: 0)).map { pl!!.optString(it) }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { pult.raskladka(w.toFloat(), h.toFloat()) }

    override fun onDraw(c: Canvas) { ris.narisovat(c, pult, width.toFloat(), height.toFloat()) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        var nado = false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                nado = pult.kasanie(e.getPointerId(i), DjPult.VNIZ, e.getX(i), e.getY(i), e.eventTime)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount)
                nado = pult.kasanie(e.getPointerId(i), DjPult.DVIG, e.getX(i), e.getY(i), e.eventTime) || nado
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                nado = pult.kasanie(e.getPointerId(i), DjPult.VVERH, e.getX(i), e.getY(i), e.eventTime)
            }
            MotionEvent.ACTION_CANCEL -> nado = pult.otpustitVse()
        }
        if (nado) invalidate()
        return true
    }

    /** 2.8.26: правый стик Quest — прокрутка под лучом (AXIS_VSCROLL / AXIS_HSCROLL) двигает то, на что наведён луч. */
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_SCROLL) {
            val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL); val h = e.getAxisValue(MotionEvent.AXIS_HSCROLL)
            if (pult.stik(e.x, e.y, h, v, android.os.SystemClock.uptimeMillis(), e.source)) { invalidate(); return true }
        }
        return super.onGenericMotionEvent(e)
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        val nado = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) pult.navesti(null, null) else pult.navesti(e.x, e.y)
        if (nado) invalidate()
        return true
    }

    /** 2.8.30: о какой длинной записи уже сказали строкой внизу. */
    private var neVlezlaPokazano = ""

    // ---- что делает пульт ----
    /** 2.8.29: ⏮ ⏭, плейлист, скорость, перемотка, «по кругу» музыки — деке A (Fon.komandaMuzyki). */
    override fun komanda(k: String, a: String) {
        val f = Hub.fon ?: return
        val t = f.komandaMuzyki(k, a)
        if (k in setOf("sled", "pred", "pleylist", "vse")) pult.soobshchit("Музыка: $t")
        sverit(true); invalidate()
    }

    /** 2.8.26: держат пэд — запись с микрофона; отпустили — сохранили (строка внизу — что вышло). */
    override fun padZapis(n: Int, da: Boolean) {
        val f = Hub.fon ?: return
        val r = JSONObject(f.pad(mapOf("n" to (n + 1).toString(), "zapis" to if (da) "1" else "0"), null))
        pult.soobshchit(if (da) "● Пэд ${n + 1}: говори — пишу, пока держишь" else r.optString("soobshchenie"))
    }

    override fun ruchka(id: String, v: Float) {
        if (pult.eqCel >= 0 && id in setOf("filtr", "nizkie", "srednie", "vysokie")) {       // 2.8.26: полосы деки A/B
            dekaDopDeke(pult.eqCel, mapOf(id to "%.2f".format(java.util.Locale.ROOT, v)), true); return
        }
        val m = Hub.fon?.miks ?: return
        val d = m.dj
        when (id) {
            "filtr" -> d.filtr = v
            "nizkie" -> d.nizkie = v
            "srednie" -> d.srednie = v
            "vysokie" -> d.vysokie = v
            "eho" -> if (pult.derzhit("eho_udar")) ehoDo = v else d.eho = v
            "duck" -> {
                m.duck = (1f - v).coerceIn(0f, 1f)
                duckSohr?.let { removeCallbacks(it) }
                duckSohr = Runnable { Hub.fon?.duck(mapOf("v" to (1f - v).toString())) }.also { postDelayed(it, 800) }   // в файл — раз
            }
        }
    }

    override fun kill(n: Int, da: Boolean) {
        if (pult.eqCel >= 0) { dekaDopDeke(pult.eqCel, mapOf("ubrat" to "nsv"[n].toString(), "da" to if (da) "1" else "0"), true); return }   // 2.8.26
        Hub.fon?.miks?.dj?.kill?.set(n, da)
    }

    override fun gromkost(id: String, v: Float, konec: Boolean) {
        val f = Hub.fon ?: return
        if (id == "igra") { IgraMiks.gromkost = v; if (konec) f.djSohranit(); return }   // 2.8.24: игра в эфире
        if (konec) f.gromkost(mapOf(id to (v * 100).toString()))      // и в файл
        else if (id == "shlem") f.miks.gromShlem = v else f.miks.gromEfir = v
    }

    /**
     * 2.8.24: пэд звучит через FonMiks (как музыка и деки) — шлем, эфир и запись разом. Раньше — SoundPool окна (на
     * шлеме Александра молчал) и отдельные копии в эфир и запись.
     */
    override fun pad(n: Int) {
        val f = Hub.fon ?: return
        if (f.padSvoj(n)) return                                         // 2.8.26: свой звук пэда
        val put = DjPult.PADY.getOrNull(n) ?: return
        thread(isDaemon = true) { Opoveshchenie.pcm(context, put)?.let { f.miks.pady.igrat(it); f.budit() } }
    }

    override fun derzhat(id: String, da: Boolean) {
        val d = Hub.fon?.miks?.dj ?: return
        when (id) {
            "tishe" -> d.tishe = da
            "eho_udar" -> if (da) { ehoDo = pult.znach["eho"] ?: 0f; d.eho = 1f } else d.eho = ehoDo   // хвост гаснет сам
        }
    }

    /** «СБРОС ЗВУКА»: 2.8.28 — то, что сейчас на ручках: «ПОЛОСЫ: ДЕКА A/B» — фильтр и полосы этой деки, «ВСЁ» — общий звук. */
    override fun sbros() {
        val m = Hub.fon?.miks ?: return
        val n = pult.eqCel
        if (n >= 0) {
            val eq = m.deki.fx[n].eq
            eq.filtr = 0f; eq.nizkie = 0f; eq.srednie = 0f; eq.vysokie = 0f; eq.kill.fill(false)
            pult.soobshchit("Фильтр и полосы деки ${if (n == 0) "A" else "B"} — в ноль (общий звук пульта не трогал)")
        } else m.dj.sbros()
        Hub.fon?.djSohranit()
    }

    override fun tik() { if (tikId > 0) zvuki.play(tikId, 0.35f, 0.35f, 2, 0, 1f) }

    override fun zapis() {
        val z = Hub.djZapisDai() ?: return
        thread(name = "dj-zapis-knopka", isDaemon = true) {               // stop ждёт, пока файл допишется
            if (z.idet) z.stop() else z.start(z.golos || (pult.znach["golos"] ?: 0f) > 0.5f)
            post { sverit(true); invalidate() }
        }
    }

    override fun golosVZapis(da: Boolean) { Hub.djZapisDai()?.golos = da }

    /** 2.8.28 «РЕЖИМ» и схемы эффектов — то же, что /dj (Fon.shema). */
    /** 2.8.29: готовая запись — на деку; «АВТО НА ДЕКУ». */
    override fun zapisNaDeku() { Hub.fon?.let { pult.soobshchit(it.zapisNaDeku()) }; sverit(true); invalidate() }
    override fun avtoNaDeku(da: Boolean) {
        Hub.fon?.avtoNaDeku = da
        pult.soobshchit(if (da) "АВТО НА ДЕКУ: запись встанет на свободную деку сама; деки молчат — заиграет, играют — ждёт её ▶" else "АВТО НА ДЕКУ выключено")
        sverit(true); invalidate()
    }

    override fun shema(k: String, n: Int) {
        val f = Hub.fon ?: return
        val q = when (k) {
            "obhod" -> mapOf("obhod" to "perekl")
            "zagruzit" -> mapOf("shema" to "$n")
            "sohranit" -> mapOf("shema_sohrani" to "$n")
            "vernut" -> mapOf("shema_vernut" to "1")
            else -> return
        }
        f.shema(q)?.let { pult.soobshchit(it) }
        sverit(true); invalidate()
    }

    /** 2.8.28: ▶/⏸ музыки — по намерению (PleerPult.pusk): пока плеер не ответил, второе нажатие — «стоп», а не «vkl» снова. */
    override fun muzykaPusk(igraet: Boolean) {
        val f = Hub.fon ?: return
        f.komandaMuzyki("pusk")                                          // 2.8.29: ▶/⏸ музыки = ▶/⏸ деки A
        sverit(true); invalidate()
    }

    // ---- деки ----
    /** 2.8.29: слот окна (0 — левая, 1 — правая дека пары) → дека моста (A·B — 0, 1; C·D — 2, 3). */
    private fun r(slot: Int) = pult.para * 2 + slot

    override fun deka(slot: Int, k: String, v: Float) {
        val f = Hub.fon ?: return
        val dk = f.miks.deki
        val n = r(slot)
        val d = dk.deka(n)
        when (k) {
            "pusk" -> f.dekaPusk(n)                                             // 2.8.24: общее с Плюсом (/deki)
            "svesti" -> pult.soobshchit(dk.svesti(n).tekst)                     // 2.8.24: темп и доля — под другую деку
            "perehod" -> {                                                     // 2.8.24: кроссфейдер сам, 8 с
                val s = dk.perehod(n, 8f)
                pult.soobshchit(s.tekst)
                if (s.ok) { f.budit(); if (f.muzykaIgraet()) f.pult.stop() }
            }
            "cue" -> d.cueNazhat()
            "uho" -> dk.uho[n] = v > 0.5f
            "storona" -> dk.storona[n] = when (dk.storona[n]) { -1 -> 1; 1 -> 0; else -> -1 }    // 2.8.29: A → B → мимо
            "poz" -> d.perejti(v)
            "temp" -> d.temp = DekaZvuk.tempV(v * d.diapazon, d.diapazon)                                  // 2.8.26: диапазон 8/16/50 %
            "kanal" -> dk.kanal[n] = v
        }
    }

    override fun kross(v: Float) { Hub.fon?.miks?.deki?.krossRukoj(v) }

    override fun igraAvto(da: Boolean) { IgraMiks.avto = da; Hub.fon?.djSohranit() }

    /** 2.8.26: вкладка FX и ролл — то же, что /deki (Fon.dekaDop); ручки — без строки внизу. */
    override fun dekaDop(slot: Int, q: Map<String, String>, tiho: Boolean) = dekaDopDeke(r(slot), q, tiho)

    private fun dekaDopDeke(n: Int, q: Map<String, String>, tiho: Boolean) {
        val f = Hub.fon ?: return
        val t = f.dekaDop(n, q) ?: return
        if (!tiho) pult.soobshchit(t)
        // 2.8.28: музыка на паузу — только когда дека заиграла (это решает Fon.dekaDop), а не от каждой ручки FX:
        // раньше любое касание полосы/эффекта при играющей деке выключало фоновую музыку
        if (f.miks.deki.igrayut()) f.budit()
    }

    // ---- 2.8.22 студия ----
    private fun studiyaSverit(fon: Fon) {
        val s = fon.miks.studiya
        val p = s.proekt
        val v = pult.st
        v.igraet = s.igraet; v.shag = s.shag; v.uzorIgraet = s.uzorIgraet; v.uzor = p.uzor; v.bpm = p.bpm; v.tsep = p.tsep
        v.stupenN = p.uzory[p.uzor].stupen; v.stupen = p.rimskaya(v.stupenN); v.lad = p.ladImya(); v.uroven = s.uroven
        v.sobiraet = StudiyaSborka.idet || v.sobiraet && sobirayu
        for (r in 0 until StudiyaProekt.STROK) {
            for (k in 0 until StudiyaProekt.SHAGOV) v.setka[r][k] = p.kletka(p.uzor, r, k).toByte()
            val z = s.zvukStroki(r)
            v.imena[r] = z?.imya ?: ""; v.vidy[r] = z?.vid ?: ""; v.vykl[r] = p.stroki[r].vykl
            pult.izMosta("mt$r", if (p.stroki[r].vykl) 1f else 0f)
        }
        for (u in 0 until StudiyaProekt.UZOROV) v.pustye[u] = p.uzory[u].pust()
        pult.izMosta("tsep", if (p.tsep) 1f else 0f)
        pult.izMosta("sving", if (p.sving > 50) 1f else 0f)
        pult.izMosta("st_grom", p.grom * 2f - 1f)
    }

    private fun dirizherSverit(fon: Fon) {
        val d = fon.miks.dirizher
        val v = pult.dz
        v.bpm = d.bpm; v.takt = if (d.studii.any { it.igraet >= 0 }) d.taktSeychas() else 0L
        v.ozhidaet = d.ozhidaet.firstOrNull().orEmpty(); v.plan = d.planImya
        for ((i, s) in d.studii.withIndex()) {
            v.igraet[i] = s.igraet
            for (l in 0 until Dirizher.LISTOV) { val x = s.listy[l]; v.imena[i][l] = x?.imya.orEmpty(); v.taktov[i][l] = x?.taktov() ?: 0 }
            pult.izMosta("dz_f$i", s.filtr)
        }
        val sc = d.sceny
        for (n in v.sceny.indices) v.sceny[n] = sc.containsKey(n)
    }

    /** 2.8.33: окно «Микшер A|B» — своей задачей, рядом с пультом (Quest ставит новое окно сбоку). */
    override fun mikserOkno(n: Int): Boolean = try {
        context.startActivity(android.content.Intent(context, if (n == 0) MikserOknoA::class.java else MikserOknoB::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
        true
    } catch (e: Exception) { false }

    override fun trekOkno() {
        try { context.startActivity(android.content.Intent(context, TrekOkno::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { pult.soobshchit("Окно трека не открылось: ${e.message}") }
    }

    override fun dirizher(q: Map<String, String>) {
        val f = Hub.fon ?: return
        val o = try { JSONObject(f.dirizher("/dirizher", q, null)) } catch (e: Exception) { return }
        val z = o.optJSONArray("zamechaniya")
        if (z != null && z.length() > 0) pult.soobshchit(z.optString(0).replaceFirstChar { it.uppercase() })
        sverit(true); invalidate()
    }

    @Volatile private var sobirayu = false

    override fun studiya(k: String, a: Int, b: Int, v: Int) {
        val f = Hub.fon ?: return
        val s = f.miks.studiya
        val p = s.proekt
        when (k) {
            "pusk" -> s.pereklyuchit()
            "proba" -> s.proba(a)
            "sobrat" -> {
                sobirayu = true
                pult.st.soobshchenie = "Собираю петлю в трек…"
                thread(name = "studiya-sborka", isDaemon = true) {
                    f.studiyaSohranit()
                    val r = try { JSONObject(StudiyaSborka.sobrat(context, s, null, false)) } catch (e: Exception) { JSONObject() }
                    post {
                        sobirayu = false; pult.st.sobiraet = false
                        pult.st.soobshchenie = if (r.optBoolean("ok")) "Собрано: ${r.optString("imya")} (${r.optDouble("sek").toInt()} с) — " +
                            "уже в списке треков дек («ТРЕК» → «Треки Плюса»)." else "Не собрал: ${r.optString("oshibka", "ошибка")}"
                        postDelayed({ pult.st.soobshchenie = "" }, 12_000)
                        trekiObnovit()
                    }
                }
                return
            }
            "bpm" -> p.bpm = (p.bpm + a).coerceIn(StudiyaProekt.BPM_MIN, StudiyaProekt.BPM_MAKS)
            "uzor" -> p.uzor = a.coerceIn(0, StudiyaProekt.UZOROV - 1)
            "tsep" -> p.tsep = v == 1
            "stupen" -> p.uzory[p.uzor].stupen = a.coerceIn(1, 7)
            "lad" -> s.upr(mapOf("lad_krug" to "1"))
            "sving" -> p.sving = v.coerceIn(50, 75)
            "ochistit" -> p.uzory[p.uzor].ochistit()
            "kopiya" -> if (a != p.uzor) p.uzory[a.coerceIn(0, 3)].kopiyaIz(p.uzory[p.uzor])
            "grom" -> p.grom = v.coerceIn(0, 100) / 100f
            "kletka" -> p.postavit(p.uzor, a, b, v)
            "vykl" -> p.stroki[a].vykl = v == 1
        }
        f.studiyaIzmenenMs = System.currentTimeMillis()
        if (s.zvuchit()) f.budit()
    }

    override fun spisokZvukov(r: Int) {
        val s = Hub.fon?.miks?.studiya ?: return
        val tek = s.zvukStroki(r)?.vid ?: Presety.VIDY[r]
        val sp = s.zvuki.spisok(s.proekt).sortedBy { if (it.vid == tek) 0 else 1 }
        zvukiSpisok = sp
        pult.treki = sp.mapIndexed { i, z -> DjPult.Trek(i.toLong(), z.imya, z.pak, 0, "${Presety.VIDY_IMENA[z.vid] ?: z.vid} · ${z.licenziya}") }
        pult.spisokPusto = "Звуков нет."
        invalidate()
    }

    override fun spisok(n: Int) {
        pult.spisokDlya = n
        trekiObnovit()
        val a = context as? Activity ?: return
        val nado = listOf(RAZRESHENIE, DekaTreki.RAZRESHENIE_VIDEO).filter { a.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (nado.isNotEmpty()) a.requestPermissions(nado.toTypedArray(), RAZRESHENIE_KOD)      // 2.8.29: и видео шлема
    }

    /** Треки для дек: «Музыка/Plus-treki» (команда шлема deki sinhron) и записи пульта «Музыка/Plus». */
    fun trekiObnovit() {
        thread(name = "dj-treki", isDaemon = true) {
            val kat = Hub.fon?.katalog
            val out = (DekaTreki.spisok(context) ?: emptyList()).map { t ->
                val kt = kat?.trek(t.imya)                                       // 2.8.24: плейлисты-метки и автор из каталога muzyka
                DjPult.Trek(t.id, t.imya, t.papka, t.dlitMs,
                    pometka = listOfNotNull(MuzKatalog.mmss(t.dlitMs / 1000.0), kt?.avtor?.takeIf { it.isNotBlank() }).joinToString(" · "),
                    pl = kt?.pl ?: emptyList(), metki = kat?.nomera(t.imya) ?: emptyList())
            }
            val razr = context.checkSelfPermission(RAZRESHENIE) == PackageManager.PERMISSION_GRANTED
            post {
                pult.spisokPleylisty = kat?.pleylisty ?: emptyList()
                pult.treki = out
                pult.spisokPusto = if (!razr) "Разреши мосту «Музыку» (окно разрешения) — и треки появятся."
                    else "Треков нет. Скажи Плюсу: «залей треки на деки» (deki sinhron)."
                invalidate()
            }
        }
    }

    override fun zagruzit(n: Int, t: DjPult.Trek) {
        if (n >= DjPult.SPISOK_STUDIYA) {                                // 2.8.22: звук в строку студии
            val f = Hub.fon ?: return
            val s = f.miks.studiya
            val z = zvukiSpisok.getOrNull(t.id.toInt()) ?: return
            val r = n - DjPult.SPISOK_STUDIYA
            s.proekt.stroki[r].zvuk = z.id
            s.sverit(); s.proba(r); f.budit()
            f.studiyaIzmenenMs = System.currentTimeMillis()
            return
        }
        val d = Hub.fon?.miks?.deki?.deka(r(n)) ?: return
        DekaZagruzka.zagruzit(context, DekaTreki.uri(t.id), t.nazvanie, t.id, d)
    }

    companion object {
        val RAZRESHENIE: String get() = DekaTreki.RAZRESHENIE
        const val RAZRESHENIE_KOD = 21
        /** 2.8.23: окно закрыто минуту, деки стоят — звук дек из памяти (одна отложенная проверка, без своего потока). */
        const val VYGRUZIT_CHEREZ_MS = 60_000L
        private val OTLOZHENO = android.os.Handler(android.os.Looper.getMainLooper())
        private val VYGRUZIT = Runnable { Hub.fon?.dekiVygruzitEsliProstoj() }

        /** 2.8.24: деки тронул Плюс (/deki) при закрытом окне — та же отложенная выгрузка: постоят минуту — звук из памяти. */
        /** Сколько окон пульта (пульт, «Микшер A», «Микшер B») сейчас видно. */
        val VIDNO = java.util.concurrent.atomic.AtomicInteger()
        /** 2.8.35: напев — щелчки отсчёта из звуков пульта, музыка тише — «ТИШЕ» пульта, микрофон — уши. */
        @Volatile var NAPEV_TIK: ((Boolean) -> Unit)? = null
        val NAPEV: Napev by lazy {
            Napev(tik = { NAPEV_TIK?.invoke(it) }, tishe = { da -> Hub.fon?.miks?.dj?.tishe = da }).also { Hub.micChisto.addIfAbsent(it.tap) }
        }
        fun vygruzitPozzhe() { OTLOZHENO.removeCallbacks(VYGRUZIT); OTLOZHENO.postDelayed(VYGRUZIT, VYGRUZIT_CHEREZ_MS) }

        /** Щелчок клавиши: 12 мс, 2,4 кГц с быстрым спадом (WAV 48 кГц моно, раз на установку). */
        fun tikFayl(ctx: Context): File {
            val f = File(ctx.cacheDir, "dj-tik.wav")
            if (f.exists() && f.length() > 44) return f
            val n = 48_000 * 12 / 1000
            val pcm = ByteArray(n * 2)
            for (i in 0 until n) {
                val v = (sin(2 * PI * 2400 * i / 48_000.0) * exp(-i / (n / 5.0)) * 14_000).toInt()
                pcm[2 * i] = (v and 0xff).toByte(); pcm[2 * i + 1] = (v shr 8 and 0xff).toByte()
            }
            f.writeBytes(Wav.zagolovok(pcm.size, 48_000, 1) + pcm)
            return f
        }
    }
}

/** Заголовок WAV (PCM 16 бит). */
object Wav {
    fun zagolovok(bait: Int, rate: Int, kanalov: Int): ByteArray {
        val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt(36 + bait); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(kanalov.toShort()); b.putInt(rate)
        b.putInt(rate * kanalov * 2); b.putShort((kanalov * 2).toShort()); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(bait)
        return b.array()
    }
}
