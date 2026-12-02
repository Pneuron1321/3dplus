package com.questclaude.bridge

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Фоновая музыка (2.5.6, задания Плюса 17.10, п. 1–3): второй канал рядом с голосом — играет вместе
 * с Авой, в шлем и в эфир. Плеер muzyka (Ubuntu) шлёт MP3 кусками в POST /fon; приглушение под
 * голосом, громкости и очередь — FonMiks. В шлем — звуком «не записывать» (как «oba»: захват эфира
 * его не пишет второй раз), в эфир — прямо (Efir берёт из Hub.fonLenta), гостям — вместе со звуком
 * игры: «🔇 Только голоса» её глушит. Голос, рот лица и соведущую музыка не трогает: /say о ней не
 * знает. Нашего эфира нет (BeamXR или без эфира) — обычным звуком, его пишет чужой захват.
 * Полоска «сейчас играет» — [plashkaVidna]: просили показать (/fon/plashka) и музыка звучит.
 */
class Fon(private val dir: File, private val nastroyki: File) : FrameServer.FonUpr {
    val miks = FonMiks()
    /** Мини-плеер (2.5.7): состояние muzyka и команды из шторки приложения. */
    val pult = PleerPult()
    private val n = AtomicLong()
    @Volatile private var rezhim = "oba"
    private var potok: Thread? = null
    @Volatile private var zvuchalaMs = 0L
    @Volatile private var plashkaPokaz = false
    @Volatile var plashkaTekst = ""
        private set
    private val micTap: (ShortArray, Int) -> Unit = { c, k -> miks.mic(c, k, System.currentTimeMillis()) }

    /** 2.8.22 студия: проект и паки — рядом с настройками (files). */
    private val studiyaPapka = File(nastroyki.parentFile ?: dir, "studiya")
    @Volatile var studiyaIzmenenMs = 0L
    /** 2.8.24: каталог треков muzyka (список «как файлы» с метками плейлистов) — и в файле, чтобы был сразу после запуска. */
    @Volatile var katalog: MuzKatalog? = null
        private set
    private val katalogFayl = File(nastroyki.parentFile ?: dir, "muzyka-katalog.json")

    override fun katalog(json: String?): String {
        if (json == null) return try { katalogFayl.readText() } catch (e: Exception) { "{}" }
        val k = MuzKatalog.izJson(json) ?: return "{\"ok\":false,\"oshibka\":\"не JSON\"}"
        katalog = k
        try { katalogFayl.writeText(json) } catch (e: Exception) { }
        return "{\"ok\":true,\"trekov\":${k.treki.size},\"pleylistov\":${k.pleylisty.size}}"
    }

    /** 2.8.24: полоска трека фоновой музыки — (секунда, длина, скорость); null — не играет. */
    fun muzPoz(): Triple<Double, Double, Double>? {
        val s = pult.sostoyanie
        if (s !== muzSost) { muzSost = s; muzRazobr = MuzKatalog.razobratPoz(s); muzSk = MuzKatalog.skorost(s) }   // разбор — раз на состояние
        val (konec, dlit, sk) = muzRazobr ?: return null
        return Triple((konec - miks.ochered.toDouble() / Vstavka.RATE * sk).coerceIn(0.0, dlit), dlit, sk)
    }
    @Volatile private var muzSost: String? = null
    @Volatile private var muzRazobr: Triple<Double, Double, Double>? = null
    /** Скорость фоновой музыки (и когда стоит). */
    @Volatile var muzSk = 1.0
        private set

    /** 2.8.23: ручки пульта, деки (без звука) и окно — между закрытиями окна и перезапусками моста (DjSostoyanie). */
    private val djFayl = File(nastroyki.parentFile ?: dir, "dj-sostoyanie.json")
    @Volatile var okno = DjSostoyanie.Okno(DjPult.MIKS, true)

    init {
        zagruzit(); studiyaZagruzit(); djZagruzit()
        try { katalog = MuzKatalog.izJson(katalogFayl.readText()) } catch (e: Exception) { }
    }

    private fun djZagruzit() {
        try { DjSostoyanie.primenit(djFayl.readText(), miks)?.let { okno = it } } catch (e: Exception) { }
    }

    /** Состояние пульта — в файл (окно закрылось, ручку повернули по HTTP, поток музыки затих). */
    fun djSohranit() {
        try {
            val t = File(djFayl.path + ".tmp")
            t.writeText(DjSostoyanie.json(miks, okno))
            t.renameTo(djFayl)
        } catch (e: Exception) { }
    }

    /** 2.8.23: окна пульта нет и ничего не играет — звук дек из памяти прочь (место, CUE, волна остаются). */
    fun dekiVygruzitEsliProstoj() {
        if (Hub.djOknoVidno) return
        if (miks.deki.vygruzitStoyashchie() > 0) djSohranit()
    }

    /** Полоска «сейчас играет» в кадре: просили показать и музыка звучит (или звучала меньше 3 с назад). */
    fun plashkaVidna(now: Long = System.currentTimeMillis()): Boolean =
        plashkaPokaz && plashkaTekst.isNotBlank() && now - zvuchalaMs < 3000

    override fun kusok(mp3: ByteArray, mode: String): String {
        rezhim = mode
        val metka = miks.zhdatMesta(180_000)                      // впереди много — ждём, MP3 пока не раскодируем
        if (metka < 0) return "{\"ok\":false,\"stop\":true}"
        val f = File(dir, "fon-${n.incrementAndGet()}.mp3")
        val pcm = try { f.writeBytes(mp3); Mp3.raskodirovat(f, 20_000) } catch (e: Exception) { null } finally { f.delete() }
        val st = pcm?.let { Vstavka.v48stereo(it.pcm, it.rate, it.kanalov) }
        if (st == null || st.isEmpty()) return "{\"ok\":false,\"oshibka\":\"не раскодировал\"}"
        val ok = miks.dobavit(st, metka)
        if (ok) zapustit()
        return "{\"ok\":$ok,\"sek\":${okr(st.size / 2.0 / Vstavka.RATE)},\"ochered_s\":${okr(miks.ochered.toDouble() / Vstavka.RATE)}}"
    }

    override fun pleer(json: String?): String = if (json != null) pult.zapisat(json) else
        (pult.sostoyanie.ifEmpty { "{}" }.let { if (it.trimEnd().endsWith("}") && it.length > 2) it.trimEnd().dropLast(1) + ",\"zhiv\":${pult.zhiv()}}" else "{\"zhiv\":false}" })

    override fun komanda(q: Map<String, String>): String {
        fun d(s: String?) = s?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }.orEmpty()
        return "{\"ok\":${pult.komanda(d(q["k"]), d(q["a"]))}}"
    }

    override fun zhdatKomandu(ms: Long): String = pult.zhdat(ms)

    /** 2.8.21 DJ-пульт: ручки звука (DjZvuk.upr) и что сейчас. */
    override fun dj(q: Map<String, String>): String {
        val igra = IgraMiks.upr(q)                                          // 2.8.24: сведение со звуком шлема
        if (miks.dj.upr(q) || igra) djSohranit()
        return "{\"dj\":${miks.dj.json()},\"gromkost\":{\"shlem\":${proc(miks.gromShlem)},\"efir\":${proc(miks.gromEfir)}}," +
            "\"duck\":${okr2(miks.duck)},\"igra\":${IgraMiks.json()}}"
    }

    private fun studiyaZagruzit() {
        miks.studiya.zvuki.papka = File(studiyaPapka, "paki")
        try { miks.studiya.proekt.izJson(File(studiyaPapka, "proekt.json").readText()) } catch (e: Exception) { }
        // 2.8.23: инструменты студии — не здесь, а при первом «▶» или пробе (пока студией не пользуются — ни памяти, ни работы)
    }

    /** Проект студии — в файл (окно зовёт после правок пальцами, не чаще раза в секунду). */
    fun studiyaSohranit() {
        studiyaIzmenenMs = 0L
        try {
            studiyaPapka.mkdirs()
            val t = File(studiyaPapka, "proekt.json.tmp")
            t.writeText(miks.studiya.proekt.json())
            t.renameTo(File(studiyaPapka, "proekt.json"))
        } catch (e: Exception) { }
    }

    fun studiyaSohranitEsliNado(now: Long = System.currentTimeMillis()) {
        val t = studiyaIzmenenMs
        if (t > 0 && now - t > 1000) studiyaSohranit()
    }

    /** 2.8.22: студия по HTTP (Плюс, Продюсер, `studiya` в шлеме). */
    override fun studiya(put: String, q: Map<String, String>, telo: ByteArray?): String {
        val s = miks.studiya
        fun otvet(z: List<String>) = s.json().dropLast(1) + ",\"zamechaniya\":${StudiyaZvuki.spisokJson(z)}}"
        fun dek(v: String?) = v?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }.orEmpty()
        val r = when (put) {
            "/studiya" -> { val z = s.upr(q); if (q.isNotEmpty()) studiyaSohranit(); otvet(z) }
            "/studiya/proekt" -> if (telo == null) s.proekt.json() else {
                val p = if (q["novyj"] == "1") StudiyaProekt() else s.proekt
                val z = p.izJson(String(telo, Charsets.UTF_8))
                if (p !== s.proekt) s.zamenitProekt(p)
                val z2 = s.sverit()
                studiyaSohranit()
                otvet(z + z2)
            }
            "/studiya/zvuki" -> s.zvukiJson()
            "/studiya/paki" -> s.zvuki.pakiJson()
            "/studiya/pak" -> when {
                q["udalit"] == "1" -> "{\"ok\":${s.zvuki.udalitPak(dek(q["imya"]))}}"
                telo == null -> "{\"ok\":false,\"oshibka\":\"тело — pack.json\"}"
                else -> s.zvuki.prinyatManifest(dek(q["imya"]), String(telo, Charsets.UTF_8))
            }
            "/studiya/pak/fayl" -> if (telo == null) "{\"ok\":false,\"oshibka\":\"тело — WAV\"}"
                else s.zvuki.prinyatFayl(dek(q["pak"]), dek(q["imya"]), telo)
            "/studiya/sobrat" -> {
                val ctx = Hub.app ?: return "{\"ok\":false,\"oshibka\":\"служб нет\"}"
                StudiyaSborka.sobrat(ctx, s, q["krugov"]?.toIntOrNull(), q["petlya"] == "1")
            }
            else -> "{\"oshibka\":\"нет такого\"}"
        }
        if (s.zvuchit()) budit()
        return r
    }

    override fun stop(): String {
        miks.stop()
        Hub.fonLenta?.ochistit()
        return status()
    }

    override fun status(): String {
        val now = System.currentTimeMillis()
        return "{\"igraet\":${now - zvuchalaMs < 1000},\"ochered_s\":${okr(miks.ochered.toDouble() / Vstavka.RATE)}," +
            "\"rezhim\":\"$rezhim\",\"v_efir\":${Hub.fonLenta != null}," +
            "\"gromkost\":{\"shlem\":${proc(miks.gromShlem)},\"efir\":${proc(miks.gromEfir)}},\"duck\":${okr2(miks.duck)}," +
            "\"seychas\":{\"shlem\":${okr2(miks.gShlem)},\"efir\":${okr2(miks.gEfir)}},\"mikrofon\":${miks.micGovorit(now)}," +
            "\"plashka\":{\"pokaz\":$plashkaPokaz,\"vidna\":${plashkaVidna(now)},\"tekst\":${FrameServer.json(plashkaTekst)}}}"
    }

    /** v — в шлем и в эфир сразу; shlem, efir — по отдельности. Проценты 0–150 (100 — как прислали). */
    override fun gromkost(q: Map<String, String>): String {
        fun p(k: String) = q[k]?.replace(',', '.')?.toFloatOrNull()?.coerceIn(0f, 150f)?.div(100f)
        p("v")?.let { miks.gromShlem = it; miks.gromEfir = it }
        p("shlem")?.let { miks.gromShlem = it }
        p("efir")?.let { miks.gromEfir = it }
        sohranit()
        return status()
    }

    /** До какой доли стихает музыка под голосом: v=0.33 (0 — замолкает, 1 — не стихает). */
    override fun duck(q: Map<String, String>): String {
        q["v"]?.replace(',', '.')?.toFloatOrNull()?.let { miks.duck = it.coerceIn(0f, 1f); sohranit() }
        return status()
    }

    /** pokaz=1|0; tekst — «трек — автор» (автор обязателен: CC BY 4.0); avtor — можно отдельно. */
    override fun plashka(q: Map<String, String>): String {
        fun d(s: String?) = s?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }?.trim()
        d(q["tekst"])?.let { t ->
            val a = d(q["avtor"]).orEmpty()
            plashkaTekst = (if (a.isNotEmpty() && !t.contains(a)) "$t — $a" else t).take(140)
        }
        q["pokaz"]?.let { plashkaPokaz = it == "1" }
        return status()
    }

    /**
     * 2.8.24: деки — Плюсу (Александр 02.12: «ты поставь, не я — на деку Б»). Без параметров — что на деках;
     * spisok=[слова] — треки дек; deka=a|b с trek=ИМЯ[&igraj=1] — поставить (поиск по имени: точно → начало → все слова),
     * igraj=1|0, cue=1 (как кнопка CUE), sek=95|1:35 (место), temp=−8…8 (%), kanal=0…100, uho=1|0; kross=a|b|0|−1…1.
     * Окно пульта рисует то же (читает деки сами), состояние сохраняется (djSohranit).
     */
    override fun deki(q: Map<String, String>): String {
        fun d(s: String?) = s?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }?.trim()
        fun imena(x: List<DekaTreki.T>) = x.take(12).joinToString(",", "[", "]") { FrameServer.json(it.imya) }
        val dk = miks.deki
        val ctx = Hub.app
        if (q.containsKey("spisok")) {
            ctx ?: return "{\"ok\":false,\"oshibka\":\"мост не запущен\"}"
            val sp = DekaTreki.spisok(ctx) ?: return NET_MUZYKI
            val slova = d(q["spisok"]).orEmpty()
            val v = if (slova.isEmpty() || slova == "1") sp else DekaTreki.nayti(sp, slova) { it.imya }
            return "{\"ok\":true,\"vsego\":${sp.size},\"treki\":" + v.take(300).joinToString(",", "[", "]") {
                "{\"imya\":${FrameServer.json(it.imya)},\"papka\":${FrameServer.json(it.papka)},\"dlit_s\":${it.dlitMs / 1000}}" } + "}"
        }
        var izm = false
        var dop = ""
        val nomer = q["deka"]?.let { DekaTreki.nomerDeki(d(it)) ?: return "{\"ok\":false,\"oshibka\":\"дека — a или b\"}" }
        if (nomer != null) {
            val dd = dk.deka(nomer)
            val slova = d(q["trek"]).orEmpty()
            if (slova.isNotEmpty()) {
                ctx ?: return "{\"ok\":false,\"oshibka\":\"мост не запущен\"}"
                val sp = DekaTreki.spisok(ctx) ?: return NET_MUZYKI
                val nashli = DekaTreki.nayti(sp, slova) { it.imya }.distinctBy { DekaTreki.norm(it.imya) }   // тот же трек в двух папках — один
                if (nashli.isEmpty()) return "{\"ok\":false,\"oshibka\":${FrameServer.json("на деках нет трека «$slova»")},\"vsego\":${sp.size}," +
                    "\"est\":${imena(sp)}}"
                if (nashli.size > 1) return "{\"ok\":false,\"oshibka\":\"подходят несколько — скажи точнее\",\"podhodyat\":${imena(nashli)}}"
                val t = nashli[0]
                val igrat = q["igraj"] == "1"
                dop = ",\"postavil\":${FrameServer.json(t.imya)},\"deka\":\"${dd.imya}\"" +
                    (if (dd.igraet && dd.nazvanie.isNotEmpty()) ",\"bylo\":${FrameServer.json(dd.nazvanie)}" else "")
                DekaZagruzka.zagruzit(ctx, DekaTreki.uri(t.id), t.imya, t.id, dd, igrat = igrat)
                if (igrat) { budit(); if (muzykaIgraet()) pult.komanda("stop") }
                izm = true
            } else q["igraj"]?.let { dekaPusk(nomer, it == "1"); izm = true }
            if (q["cue"] == "1") { dd.cueNazhat(); izm = true }
            d(q["sek"])?.let { MuzKatalog.sekundy(it) }?.let { s ->
                if (dd.vsego > 0) { dd.perejti((s * DekaZvuk.RATE / dd.vsego).toFloat()); izm = true }
            }
            q["temp"]?.toFloatOrNull()?.let { dd.temp = (it / 100f).coerceIn(-0.08f, 0.08f); izm = true }
            q["kanal"]?.toFloatOrNull()?.let { v ->
                val x = (if (v > 1f) v / 100f else v).coerceIn(0f, 1f)
                if (nomer == 0) dk.kanalA = x else dk.kanalB = x; izm = true
            }
            q["uho"]?.let { v -> if (nomer == 0) dk.uhoA = v == "1" else dk.uhoB = v == "1"; izm = true }
            q["dolya"]?.replace(',', '.')?.toDoubleOrNull()?.let { x ->          // 2.8.24: подвинуть на долю (±0,5 — полдоли)
                if (dd.period > 0) { dd.sdvinut(x.coerceIn(-4.0, 4.0) * dd.period); izm = true }
            }
            if (q["svesti"] == "1") {                                       // 2.8.24 «СВЕСТИ»: темп и доля — под другую деку
                val s = dk.svesti(nomer)
                dop += ",\"svesti\":{\"ok\":${s.ok},\"tekst\":${FrameServer.json(s.tekst)}}"
                izm = true
            }
        }
        d(q["perehod"])?.let { v ->                                         // 2.8.24 «ПЕРЕХОД»: сам кроссфейдер, сведя доли
            val n = DekaTreki.nomerDeki(v) ?: return "{\"ok\":false,\"oshibka\":\"переход — на a или b\"}"
            val s = dk.perehod(n, q["sek"]?.toFloatOrNull() ?: 8f, q["ostavit"] == "1")
            dop += ",\"perehod\":{\"ok\":${s.ok},\"tekst\":${FrameServer.json(s.tekst)}}"
            if (s.ok && muzykaIgraet()) pult.komanda("stop")
            izm = true
        }
        d(q["kross"])?.let { v ->
            val x = DekaTreki.nomerDeki(v)?.let { if (it == 0) -1f else 1f } ?: if (v == "0") 0f else v.toFloatOrNull()
            if (x != null) { dk.krossRukoj(x); izm = true }
        }
        if (izm) {
            djSohranit()
            if (dk.igrayut()) budit()
            if (!Hub.djOknoVidno) DjPanel.vygruzitPozzhe()
        }
        return "{\"ok\":true$dop,\"deki\":${dk.json()},\"muzyka_igraet\":${muzykaIgraet()},\"okno\":${Hub.djOknoVidno}}"
    }

    /** 2.8.24: «▶» деки (окно и Плюс): [igrat] null — переключить; выгружен звук — загрузить и играть с места; заиграла — фон на паузу. */
    fun dekaPusk(n: Int, igrat: Boolean? = null) {
        val d = miks.deki.deka(n)
        if (!(igrat ?: !d.igraet)) { d.igraet = false; return }
        if (d.igraet) return
        if (d.nuzhnaZagruzka()) {
            val ctx = Hub.app ?: return
            DekaZagruzka.zagruzit(ctx, DekaTreki.uri(d.id), d.nazvanie, d.id, d, poz0 = d.poz, cue0 = d.cue, igrat = true)
        } else {
            d.pusk()
            if (!d.igraet) return
        }
        budit()
        if (muzykaIgraet()) pult.komanda("stop")                       // деки заиграли — фон (muzyka) на паузу
    }

    /** Фоновая музыка (muzyka) играет — по её последнему состоянию. */
    fun muzykaIgraet(): Boolean = pult.zhiv() && Json.obekt(pult.sostoyanie)?.get("igraet") == true

    /** 2.8.21: деки пульта заиграли — поток музыки нужен, даже если фоновой очереди нет. */
    fun budit() = zapustit()

    @Synchronized private fun zapustit() {
        if (potok != null) return
        Hub.micTapy += micTap
        potok = thread(name = "fon", isDaemon = true) { igrat() }
    }

    private fun igrat() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        var track: AudioTrack? = null
        var dlyaEfira = false
        val shlem = ShortArray(2 * FonMiks.BLOK)
        val efir = ShortArray(2 * FonMiks.BLOK)
        var tishina = 0L
        try {
            while (true) {
                val lenta = Hub.fonLenta                               // наш эфир идёт — Efir поставил ленту
                val nash = lenta != null
                if (track == null || dlyaEfira != nash) {
                    track?.let { try { it.stop() } catch (e: Exception) { }; it.release() }
                    track = sozdat(nash); dlyaEfira = nash
                }
                val now = System.currentTimeMillis()
                val g = (Hub.say as? Golos)?.govoritSeychas
                val mic = miks.micGovorit(now)
                val vEfir = nash && rezhim != "uho"
                val got = miks.vzyat(FonMiks.BLOK, shlem, if (vEfir) efir else null, g != null || mic, (g != null && g != "uho") || mic)
                if (got > 0) { zvuchalaMs = now; tishina = 0 }
                else {
                    tishina += FonMiks.BLOK * 1000L / Vstavka.RATE
                    if (tishina > TISHINA_MS) {                         // очередь пуста давно — поток прочь (новый кусок поднимет)
                        val konec = synchronized(this) { if (miks.ochered == 0 && !miks.deki.igrayut() && !miks.studiya.zvuchit() && !miks.pady.zvuchat()) { potok = null; true } else false }
                        if (konec) { djSohranit(); dekiVygruzitEsliProstoj(); break }   // 2.8.23: затихло — сохранить, память дек
                        tishina = 0
                    }
                }
                if (vEfir && got > 0) lenta!!.dobavit(efir, got)
                if (rezhim == "efir") java.util.Arrays.fill(shlem, 0)
                track!!.write(shlem, 0, shlem.size)                     // ждёт места — шаг в такт звуку шлема
            }
        } catch (e: Exception) {
        } finally {
            track?.let { try { it.stop() } catch (e: Exception) { }; it.release() }
            Hub.micTapy -= micTap
            synchronized(this) { if (potok === Thread.currentThread()) potok = null }
        }
    }

    private fun sozdat(nash: Boolean): AudioTrack {
        val a = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        if (nash) a.setUsage(AudioAttributes.USAGE_ASSISTANT).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_SYSTEM)
        else a.setUsage(AudioAttributes.USAGE_MEDIA).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_ALL)
        val min = AudioTrack.getMinBufferSize(Vstavka.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(a.build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(Vstavka.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(min, FonMiks.BLOK * 4 * 3))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().also { it.play() }
    }

    private fun zagruzit() {
        val c = try { nastroyki.readText().trim().split(' ').mapNotNull { it.toFloatOrNull() } } catch (e: Exception) { emptyList() }
        if (c.size >= 3) {
            miks.gromShlem = c[0].coerceIn(0f, 1.5f); miks.gromEfir = c[1].coerceIn(0f, 1.5f); miks.duck = c[2].coerceIn(0f, 1f)
        }
    }

    private fun sohranit() {
        try { nastroyki.writeText("${miks.gromShlem} ${miks.gromEfir} ${miks.duck}") } catch (e: Exception) { }
    }

    companion object {
        const val TISHINA_MS = 5000L
        private const val NET_MUZYKI = "{\"ok\":false,\"oshibka\":\"мосту не разрешена «Музыка»: открой пульт → ДЕКИ → ТРЕК → «Разрешить» (один раз)\"}"
        private fun okr(v: Double) = String.format(Locale.ROOT, "%.1f", v)
        private fun okr2(v: Float) = String.format(Locale.ROOT, "%.2f", v)
        private fun proc(v: Float) = Math.round(v * 100)
    }
}
