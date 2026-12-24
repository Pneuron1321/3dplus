package com.questclaude.bridge

import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Голос Авы через приложение: голос-демон в Termux (shlem/golos) шлёт сюда MP3 кусками
 * (POST /say). Зачем, если play-audio Termux уже играет:
 *  - «uho» — звук помечен «не записывать» (ALLOW_CAPTURE_BY_SYSTEM, назначение ASSISTANT):
 *    захват чужого приложения (стрим BeamXR) его пропускает, Аву слышит только Александр.
 *    Пропустит ли именно BeamXR — гипотеза, проверяется в шлеме;
 *  - «vsluh» — обычный звук (MEDIA), его пишет и стрим;
 *  - вызов «плюс плюс» обрывает голос здесь же, без пути через Termux (stop()).
 * Одна реплика за раз: новая останавливает прежнюю. «Вслух» демон играет и сам (play-audio
 * Termux) — тогда он только говорит сюда, сколько звучит кусок (GET /say/rot), чтобы двигался рот.
 * «efir» (2.2.8) — только в звук трансляции, в шлеме не звучит (ответ донатеру), идёт рядом с
 * обычной речью и вызовом не обрывается.
 * «oba» (2.3.9, план эфира II.4) — «вслух» через приложение: в шлем — как «в ухо», в эфир — прямо в
 * звук трансляции (как ответ донатеру). Голосу-демону не нужен play-audio Termux на каждую порцию;
 * «плюс плюс» обрывает и то и другое сразу. Нашего эфира нет (BeamXR или без эфира) — обычное «вслух».
 * 2.8.42 (EfirYazyk): «ved_efir» — соведущая по-английски только в эфир и гостям, в шлеме тишина (обрывается, как обычный
 * голос); «uho_gosti» — перевод её слов: Александру «в ухо» и в тот же миг гостям (Mikser.shepot), в эфир не идёт.
 * 2.8.44: второй голос ([ryadom]) — перевод звучит, пока она говорит в эфир («ved_zritelyam» — одним зрителям). Друг друга голоса
 * не обрывают; вызов и «тихо» ([stop]) — оба сразу. Проверка на столе — GolosTest (поддельный MediaPlayer).
 */
class Golos(
    private val dir: File,
    /** MP3 → PCM 48 кГц моно; больше 5 с работы — сдаёмся (null). */
    private val dekoder: (File) -> ShortArray? = { f -> Mp3.raskodirovat(f)?.let { Vstavka.v48mono(it.pcm, it.rate, it.kanalov) } },
) : FrameServer.Say {
    private class Call(val player: MediaPlayer?, val file: File) {
        val done = CountDownLatch(1)
        @Volatile var end = "done"
    }

    private val n = AtomicLong()
    @Volatile private var now: Call? = null
    /** 2.8.44: перевод рядом с её речью. */
    @Volatile private var vtoroy: Call? = null

    override val playing: Boolean get() = now != null || vtoroy != null

    /** Как звучит реплика сейчас: "vsluh" (слышит и эфир), "uho" или null — молчит. Для лица Плюса в эфире. */
    @Volatile var rezhimSeychas: String? = null
        private set

    /** До какого времени Ава говорит сама, мимо приложения (голос-демон: play-audio Termux, «вслух»). */
    @Volatile private var rotDoMs = 0L
    /** До какого времени звучит голос только в эфир (ответ донатеру): рот тоже движется — зрители слышат. */
    @Volatile private var efirDoMs = 0L

    override fun rot(sek: Double) {
        rotDoMs = if (sek > 0) System.currentTimeMillis() + (minOf(sek, 120.0) * 1000).toLong() else 0L
    }

    /** Говорит ли Ава сейчас — через приложение или сама: для рта лица в эфире. */
    val govoritSeychas: String?
        get() {
            val now = System.currentTimeMillis()
            return rezhimSeychas ?: if (now < rotDoMs) "vsluh" else if (now < efirDoMs) "efir" else null
        }

    override val govorit: Boolean get() = govoritSeychas != null || vtoroy != null

    /** Слышно ли голос сейчас в шлеме и в эфире — музыка уступает там, где говорят (2.8.44: в эфире — она, в шлеме — перевод). */
    val slyshnoVShleme: Boolean get() = vtoroy != null || govoritSeychas.let { it != null && it != EfirYazyk.VED_EFIR }
    val slyshnoVEfire: Boolean get() = govoritSeychas.let { it != null && it != "uho" }

    override fun play(mp3: ByteArray, mode: String): String = when (mode) {
        "efir" -> efir(mp3)                                 // мимо шлема — то, что звучит в шлеме, не трогаем
        "oba" -> oba(mp3)
        EfirYazyk.VED_EFIR -> tolkoEfir(mp3, Hub.vstavkaGolos)
        EfirYazyk.VED_ZRITELYAM -> tolkoEfir(mp3, Hub.vstavkaZritelyam)
        EfirYazyk.UHO_GOSTI -> uhoGosti(mp3)
        else -> igrat(mp3, mode)
    }

    /** Перевод рядом с её речью: ему «в ухо» и гостям; то, что звучит в эфир, не трогает. */
    override fun ryadom(mp3: ByteArray): String = uhoGosti(mp3, ryadom = true)

    /**
     * «Вслух» в шлем и прямо в эфир. В шлеме — со звуком «не записывать» (иначе захват звука эфира
     * записал бы Аву второй раз), в эфир — PCM в Hub.vstavkaGolos ровно перед стартом. Не вышло
     * раскодировать — обычное «вслух» (его пишет захват, как раньше).
     */
    private fun oba(mp3: ByteArray): String {
        val v = Hub.vstavkaGolos ?: return igrat(mp3, "vsluh")
        val f = File(dir, "oba-${n.incrementAndGet()}.mp3")
        val pcm = try { f.writeBytes(mp3); dekoder(f) } catch (e: Exception) { null } finally { f.delete() }
        if (pcm == null) return igrat(mp3, "vsluh")
        val end = igrat(mp3, "oba") { v.ochistit(); v.dobavit(pcm) }
        if (end != "done") v.ochistit()                    // оборвали или сломалось — и из эфира прочь
        return end
    }

    /** В шлеме — «в ухо», гостям — в их смесь в тот же миг; гостей нет или не раскодировалось — просто «в ухо». */
    private fun uhoGosti(mp3: ByteArray, ryadom: Boolean = false): String {
        val m = Hub.mikser?.takeIf { it.estGosti() } ?: return igrat(mp3, "uho", ryadom)
        val f = File(dir, "gosti-${n.incrementAndGet()}.mp3")
        val pcm = try { f.writeBytes(mp3); dekoder(f) } catch (e: Exception) { null } finally { f.delete() }
        if (pcm == null) return igrat(mp3, "uho", ryadom)
        val end = igrat(mp3, "uho", ryadom) { m.shepot.ochistit(); m.shepot.dobavit(pcm) }
        if (end == "error") m.shepot.ochistit()            // "stopped" — чистит тот, кто оборвал: там может звучать уже следующий
        return end
    }

    /** Только в эфир — со вставкой [v] (vstavkaGolos слышат и гости, vstavkaZritelyam — одни зрители); в шлеме не звучит. Ждёт, пока
     *  прозвучит; stop() обрывает. Эфира нет — слушать некому: "done" сразу (не «сломалось» — иначе голос ушёл бы на play-audio,
     *  прямо ему в уши). */
    private fun tolkoEfir(mp3: ByteArray, v: Vstavka?): String {
        if (v == null) return "done"
        stopOsnovnoy()
        val call = Call(null, File(dir, "ved-${n.incrementAndGet()}.mp3"))
        try {
            call.file.writeBytes(mp3)
            val pcm = dekoder(call.file) ?: return "error"
            synchronized(this) { now = call }
            rezhimSeychas = EfirYazyk.VED_EFIR
            v.ochistit()
            if (!v.dobavit(pcm)) call.end = "error"
            val konec = System.currentTimeMillis() + pcm.size * 1000L / Vstavka.RATE + 2000
            while (call.end == "done" && System.currentTimeMillis() < konec && v.ostalos() > 0)
                if (call.done.await(50, TimeUnit.MILLISECONDS)) break
        } catch (e: Exception) {
            call.end = "error"
        } finally {
            synchronized(this) { if (now === call) { now = null; rezhimSeychas = null } }
            call.file.delete()
        }
        return call.end
    }

    /** Сыграть в шлеме; [pered] — прямо перед стартом (голос в эфир — в тот же миг); [ryadom] — вторым голосом. */
    private fun igrat(mp3: ByteArray, mode: String, ryadom: Boolean = false, pered: () -> Unit = {}): String {
        if (ryadom) stopRyadom() else stopOsnovnoy()
        val f = File(dir, "golos-${n.incrementAndGet()}.mp3")
        val p = MediaPlayer()
        val call = Call(p, f)
        try {
            f.writeBytes(mp3)
            val a = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            if (mode == "uho" || mode == "oba") a.setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_SYSTEM)
            else a.setUsage(AudioAttributes.USAGE_MEDIA).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_ALL)
            p.setAudioAttributes(a.build())
            p.setDataSource(f.path)
            p.setOnCompletionListener { call.done.countDown() }
            p.setOnErrorListener { _, _, _ -> call.end = "error"; call.done.countDown(); true }
            p.prepare()
            synchronized(this) { if (ryadom) vtoroy = call else { now = call; rezhimSeychas = mode } }
            pered()
            p.start()
            call.done.await(10, TimeUnit.MINUTES)
        } catch (e: Exception) {
            if (call.end == "done") call.end = "error"     // оборвали между «готов» и «старт» — это "stopped", а не поломка
        }
        synchronized(this) { if (vtoroy === call) vtoroy = null; if (now === call) { now = null; rezhimSeychas = null } }
        try { p.release() } catch (e: Exception) { }
        f.delete()
        return call.end
    }

    /**
     * Голос только в эфир: MP3 → PCM 48 кГц моно → подмешать в звук трансляции (Hub.vstavka);
     * в шлеме не звучит. Эфира нет — "error" (зрителей тоже нет). Ждёт, пока прозвучит.
     */
    private fun efir(mp3: ByteArray): String {
        val v = Hub.vstavka ?: return "error"
        val f = File(dir, "efir-${n.incrementAndGet()}.mp3")
        return try {
            f.writeBytes(mp3)
            val pcm = dekoder(f) ?: return "error"
            if (!v.dobavit(pcm)) return "error"
            val sek = pcm.size * 1000L / Vstavka.RATE
            efirDoMs = System.currentTimeMillis() + sek
            val konec = System.currentTimeMillis() + sek + 2000
            while (System.currentTimeMillis() < konec && v.ostalos() > 0) Thread.sleep(50)
            "done"
        } catch (e: Exception) {
            "error"
        } finally {
            f.delete()
        }
    }

    override fun stop() { stopOsnovnoy(); stopRyadom() }

    override fun stopOsnovnoy() {
        rotDoMs = 0L                                       // вызов «плюс плюс» — замолчала и в Termux
        Hub.vstavkaGolos?.ochistit()                       // и в эфире («oba») — сразу
        Hub.vstavkaZritelyam?.ochistit()
        if (vtoroy == null) Hub.mikser?.shepot?.ochistit() // и у гостей (перевод соведущей, 2.8.42); рядом звучит — это его слова
        zamolchat(synchronized(this) { now.also { now = null; rezhimSeychas = null } })
    }

    override fun stopRyadom() {
        val c = synchronized(this) { vtoroy.also { vtoroy = null } } ?: return
        Hub.mikser?.shepot?.ochistit()
        zamolchat(c)
    }

    private fun zamolchat(c: Call?) {
        if (c == null) return
        c.end = "stopped"
        try { c.player?.stop() } catch (e: Exception) { }
        c.done.countDown()
    }
}
