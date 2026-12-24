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

    /** 2.8.24: полоска трека фоновой музыки — (секунда, длина, скорость); null — не играет. 2.8.29: музыка — дека A. */
    fun muzPoz(): Triple<Double, Double, Double>? {
        val a = miks.deki.a
        muzSk = 1.0 + a.temp
        if (a.nazvanie.isEmpty() || a.dlitMs <= 0) return null
        return Triple(a.pozMs / 1000.0, a.dlitMs / 1000.0, muzSk)
    }

    // ---- 2.8.29 «Музыка = дека A» (MuzDeka): шторка «МУЗЫКА», МИКШЕР, ДЕКИ и Плюс — одна дека ----
    /** Плейлист музыки ("" — все треки дек); с каталога muzyka, пока не выбрали свой. */
    @Volatile var muzPleylist: String? = null
    /** Музыка ведёт деку A: доиграл трек — следующий по очереди сам. */
    @Volatile var muzVkl = false
    /** 2.8.30: какой трек на деке A поставила (или пустила ▶) музыка: доиграл он — следующий сам; трек, поставленный
     *  на деку A руками в пульте или Плюсом (`deki postav a`), доигрывает и стоит, как на настоящих деках. */
    @Volatile private var muzTrek = ""
    @Volatile private var muzTreki: List<DekaTreki.T> = emptyList()
    @Volatile private var muzTrekiMs = 0L
    @Volatile private var muzKonec = 0

    private fun pleylistMuzyki(): String = muzPleylist ?: katalog?.aktivnyy.orEmpty()

    /** Треки дек для музыки — «Треки Плюса» (кладёт `deki sinhron`), список не чаще раза в 15 с. */
    private fun trekiMuzyki(svezhie: Boolean = false): List<DekaTreki.T> {
        val t = System.currentTimeMillis()
        if (svezhie || t - muzTrekiMs > 15_000 || muzTreki.isEmpty()) {
            Hub.app?.let { c -> DekaTreki.spisok(c)?.filter { it.papka == DjPult.PAPKA_TREKOV }?.let { muzTreki = it; muzTrekiMs = t } }
        }
        return muzTreki
    }

    fun ocheredMuzyki(): List<String> = MuzDeka.ochered(katalog, pleylistMuzyki(), trekiMuzyki().map { it.imya })

    /** Трек [imya] — на деку A и играть; музыка ведёт деку. Ответ — что вышло. */
    private fun igratMuzyku(imya: String): String {
        val ctx = Hub.app ?: return "мост не запущен"
        val sp = trekiMuzyki(svezhie = true)
        val t = sp.firstOrNull { DekaTreki.norm(it.imya) == DekaTreki.norm(imya) } ?: DekaTreki.nayti(sp, imya) { it.imya }.firstOrNull()
            ?: return "трека «$imya» нет на деках (Плюс: deki sinhron)"
        val a = miks.deki.a
        DekaZagruzka.zagruzit(ctx, DekaTreki.uri(t.id), t.imya, t.id, a, igrat = true)
        muzVkl = true; muzTrek = t.imya
        val av = katalog?.trek(t.imya)?.avtor.orEmpty()
        plashkaTekst = (if (av.isNotEmpty()) "${t.imya} — $av" else t.imya).take(140)
        if (pult.igraetPleer()) pult.stop()                           // старый плеер muzyka — молчать
        budit()
        djSohranit()
        return "играет «${t.imya}» (дека A)"
    }

    /**
     * Команда музыки — шторка «МУЗЫКА», ⏮ ⏯ ⏭ МИКШЕРА, /muzyka для Плюса: vkl [ТРЕК], stop, pusk (переключить), sled, pred,
     * pleylist ИМЯ, vse, poz СЕК|+N|−N, skorost +|−|1|1.2, povtor 1|0, gromkost 0–100, udalit ТРЕК (файл в Ubuntu — плееру
     * muzyka). Ответ — словами.
     */
    fun komandaMuzyki(k: String, arg: String = ""): String {
        val a = miks.deki.a
        val x = arg.trim()
        return when (k) {
            "vkl" -> when {
                x.isNotEmpty() -> igratMuzyku(x)
                a.nazvanie.isNotEmpty() -> { muzVkl = true; muzTrek = a.nazvanie; dekaPusk(0, true); "музыка играет (дека A)" }
                else -> MuzDeka.sleduyushchiy(ocheredMuzyki(), "")?.let { igratMuzyku(it) } ?: "треков нет (Плюс: deki sinhron)"
            }
            "pusk" -> if (a.nazvanie.isEmpty()) komandaMuzyki("vkl") else { muzVkl = true; muzTrek = a.nazvanie; dekaPusk(0); if (a.igraet || a.gruzitsya.get() > 0) "играет" else "пауза" }
            "stop" -> { dekaPusk(0, false); "пауза" }
            "sled" -> (synchronized(muzZakaz) { muzZakaz.removeFirstOrNull() } ?: MuzDeka.sleduyushchiy(ocheredMuzyki(), a.nazvanie))
                ?.let { igratMuzyku(it) } ?: "треков нет"
            "ochered" -> ochered(x)
            "pred" -> if (a.pozMs > 3000) { a.sdvinut(-a.poz); "трек сначала" }
                else MuzDeka.predydushchiy(ocheredMuzyki(), a.nazvanie)?.let { igratMuzyku(it) } ?: "треков нет"
            "pleylist", "vse" -> {
                muzPleylist = if (k == "vse") "" else x
                MuzDeka.sleduyushchiy(ocheredMuzyki(), "")?.let { igratMuzyku(it) } ?: "в плейлисте «$x» нет треков на деках"
            }
            "poz" -> {
                val s = if (x.startsWith("+") || x.startsWith("-")) x.toDoubleOrNull()?.let { a.pozMs / 1000.0 + it } else MuzKatalog.sekundy(x)
                if (s == null || a.vsego <= 0) "перемотать нечего"
                else { if (a.igraet) a.sdvinut(s * DekaZvuk.RATE - a.poz) else a.perejti((s * DekaZvuk.RATE / a.vsego).toFloat()); "с ${MuzKatalog.mmss(s)}" }
            }
            "skorost" -> MuzDeka.skorost(1.0 + a.temp, x)?.let { sk ->
                a.diapazon = MuzDeka.diapazon(sk, a.diapazon); a.temp = (sk - 1).toFloat(); "скорость ${MuzKatalog.skorostStr(sk)}" } ?: "скорость: + | − | 1 | 0.5–2"
            "povtor" -> { a.povtor = x == "1"; if (a.povtor) "по кругу" else "не по кругу" }
            "gromkost" -> x.toFloatOrNull()?.let { miks.deki.kanal[0] = (it / 100f).coerceIn(0f, 1f); "громкость ${Math.round(miks.deki.kanal[0] * 100)} %" } ?: "громкость 0–100"
            "udalit" -> { pult.komanda("udalit", x); "удаляю «$x» (плеер muzyka)" }
            else -> "не знаю «$k»"
        }.also { djSohranit() }
    }

    /** 2.8.29: /muzyka?k=…&a=… — Плюсу (скрипт muzyka с этим мостом не режет треки, а жмёт деку A). */
    override fun muzyka(q: Map<String, String>): String {
        fun d(s: String?) = s?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }.orEmpty()
        val k = d(q["k"])
        val t = if (k.isEmpty()) null else komandaMuzyki(k, d(q["a"]))
        val s = muzykaSostoyanie()
        return s.dropLast(1) + (t?.let { ",\"soobshchenie\":${FrameServer.json(it)}" } ?: "") + ",\"ok\":true}"
    }

    // ---- 2.8.29 запись → «на деку» (Александр 08.12: «чтобы удобно было открывать в пульте, на вторую деку предлагала
    // запустить всегда… автоматом» и «добавь как кнопку, чтобы сама вставала, чтобы мог и включить, выключить») ----
    /** «АВТО НА ДЕКУ»: запись кончилась — сама встаёт на свободную деку и играет. Помнится (DjSostoyanie). */
    override var avtoNaDeku: Boolean
        get() = DjSostoyanie.avtoNaDeku
        set(v) { DjSostoyanie.avtoNaDeku = v; djSohranit() }
    /** Готовая запись ждёт кнопки «▶ НА ДЕКУ X»: имя, номер MediaStore, номер деки. null — не ждёт. */
    @Volatile override var zapisZhdyot: Triple<String, Long, Int>? = null

    /** Свободная дека для записи: B, если стоит; иначе A, C, D — первая, что не играет; все играют — B. */
    fun svobodnayaDeka(): Int = listOf(1, 0, 2, 3).firstOrNull { !miks.deki.deka(it).igraet } ?: 1

    /** Почему последняя запись не встала на деку (длиннее 12 мин) — пульту и Плюсу; "" — встала или записи нет. */
    @Volatile override var zapisNeVlezla = ""

    /**
     * Запись сохранена (DjZapis): «АВТО НА ДЕКУ» — сразу на свободную деку, иначе — предложить кнопкой. 2.8.30: длиннее
     * 12 минут дека не берёт — не предлагать (было: кнопка, «играет», а дека молча с ошибкой).
     */
    fun zapisGotova(imya: String, id: Long, sek: Long = 0L) {
        if (sek > DekaZvuk.MAKS_SEK) {
            zapisZhdyot = null
            zapisNeVlezla = "запись «$imya» — ${sek / 60} мин, на деку влезает до ${DekaZvuk.MAKS_SEK / 60}"
            return
        }
        zapisNeVlezla = ""
        zapisZhdyot = Triple(imya, id, svobodnayaDeka())
        if (avtoNaDeku) zapisNaDeku(avto = true)
    }

    /**
     * «▶ НА ДЕКУ»: ждущая запись — на деку и играть. 2.8.30: «АВТО» сам играет, только если ничего не звучит; играют
     * деки — ставит запись на деку и ждёт её ▶ (не включает вторую музыку поверх эфира). Ответ — словами.
     */
    override fun zapisNaDeku(): String = zapisNaDeku(avto = false)

    fun zapisNaDeku(avto: Boolean): String {
        val (imya, id, n0) = zapisZhdyot ?: return zapisNeVlezla.ifEmpty { "новой записи нет" }
        val ctx = Hub.app ?: return "мост не запущен"
        val n = if (miks.deki.deka(n0).igraet) svobodnayaDeka() else n0
        val d = miks.deki.deka(n)
        val igrat = !avto || !miks.deki.igrayut()
        DekaZagruzka.zagruzit(ctx, DekaTreki.uri(id), imya, id, d, igrat = igrat)
        zapisZhdyot = null
        if (igrat && muzykaIgraet()) pult.stop()
        budit(); djSohranit()
        return if (igrat) "запись «$imya» — гружу на деку ${d.imya}, заиграет сама"
            else "запись «$imya» — на деке ${d.imya}, ждёт ▶ (деки уже играют)"
    }

    /** 2.8.29: заказ «следующим / третьим» — играет раньше очереди плейлиста. */
    private val muzZakaz = ArrayList<String>()

    /** ochered: «» — что дальше; «N|ИМЯ» — поставить N-м (1 — следующим); «sbros»; «ubrat|ИМЯ». */
    private fun ochered(x: String): String = synchronized(muzZakaz) {
        when {
            x.isEmpty() -> "дальше: " + (muzZakaz + MuzDeka.ochered(katalog, pleylistMuzyki(), trekiMuzyki().map { it.imya }).let {
                val tek = miks.deki.a.nazvanie; val o = ArrayList<String>(); var t = tek
                repeat(minOf(5, it.size)) { _ -> MuzDeka.sleduyushchiy(it, t)?.let { s -> o += s; t = s } }; o
            }).take(8).mapIndexed { i, s -> "${i + 1}) $s" }.joinToString(", ")
            x == "sbros" -> { val n = muzZakaz.size; muzZakaz.clear(); "заказ сброшен (было $n)" }
            x.startsWith("ubrat|") -> { val im = x.substringAfter('|'); if (muzZakaz.removeAll { DekaTreki.norm(it) == DekaTreki.norm(im) }) "убрала «$im» из заказа" else "«$im» в заказе не было" }
            '|' in x -> {
                val n = x.substringBefore('|').toIntOrNull()?.coerceAtLeast(1) ?: 1
                val im = x.substringAfter('|').trim()
                val t = trekiMuzyki(svezhie = true).firstOrNull { DekaTreki.norm(it.imya) == DekaTreki.norm(im) }?.imya
                    ?: DekaTreki.nayti(trekiMuzyki(), im) { it.imya }.firstOrNull()?.imya
                    ?: return@synchronized "трека «$im» нет на деках (Плюс: deki sinhron)"
                muzZakaz.removeAll { it == t }
                muzZakaz.add(minOf(n - 1, muzZakaz.size), t)
                val m = muzZakaz.indexOf(t) + 1
                "«$t» — ${if (m == 1) "следующим" else "$m-м"}"
            }
            else -> "очередь: N|ТРЕК, sbros, ubrat|ТРЕК"
        }
    }

    /** Состояние музыки (как присылал плеер muzyka) — шторке, пульту и Плюсу; источник — дека A. */
    fun muzykaSostoyanie(): String {
        val a = miks.deki.a
        val kat = katalog
        val av = kat?.trek(a.nazvanie)?.avtor.orEmpty()
        val o = ocheredMuzyki().take(300)
        return "{\"deka\":true,\"zhiv\":true,\"igraet\":${a.igraet || (a.gruzitsya.get() > 0 && muzVkl)},\"vkl\":${a.nazvanie.isNotEmpty()}," +
            "\"trek\":${FrameServer.json(a.nazvanie)},\"avtor\":${FrameServer.json(av)},\"vol\":${Math.round(miks.deki.kanal[0] * 100)},\"prichina\":\"\"," +
            "\"pleylisty\":${(kat?.pleylisty ?: emptyList()).joinToString(",", "[", "]") { FrameServer.json(it) }},\"aktivnyy\":${FrameServer.json(pleylistMuzyki())}," +
            "\"treki\":${o.joinToString(",", "[", "]") { FrameServer.json(it) }},\"poz_s\":${okr(a.pozMs / 1000.0)},\"dlit_s\":${okr(a.dlitMs / 1000.0)}," +
            "\"skorost\":${okr(1.0 + a.temp)},\"povtor\":${a.povtor},\"muz_vkl\":$muzVkl," +
            "\"zakaz\":${synchronized(muzZakaz) { muzZakaz.joinToString(",", "[", "]") { FrameServer.json(it) } }}}"
    }

    /** Звук: дека A доиграла трек — следующий (музыка ведёт деку; «по кругу» дека крутит сама). */
    private fun muzKonecProverit() {
        val k = miks.deki.a.konchilsya
        if (k == muzKonec) return
        muzKonec = k
        if (MuzDeka.avtoSled(muzVkl, muzTrek, miks.deki.a.nazvanie))
            thread(name = "muz-sled", isDaemon = true) { komandaMuzyki("sled") }
    }
    /** 2.8.26: свои пэды (микрофон, сэмпл деки, файл). */
    val svoiPady = SvoiPady(File(nastroyki.parentFile ?: dir, "pady"))

    /** Пэд [n]: свой звук, если есть (иначе — пусть окно играет свой из assets); ответ — сыграл ли свой. */
    fun padSvoj(n: Int): Boolean {
        val z = svoiPady.dat(n) ?: return false
        miks.pady.igrat(z); budit()
        return true
    }

    override fun pad(q: Map<String, String>, telo: ByteArray?): String {
        val n = (q["n"]?.toIntOrNull() ?: 0) - 1
        if (n !in 0 until SvoiPady.PADOV) return "{\"ok\":false,\"oshibka\":\"пэд — 1…7\",${svoiPady.json().drop(1)}"
        val t: String = when {
            telo != null && telo.size >= 2 -> svoiPady.postavit(n, SvoiPady.izBajt(telo))?.let { "пэд ${n + 1}: свой звук, ${"%.1f".format(Locale.ROOT, it)} с" } ?: "пэд ${n + 1}: тишина — не поставил"
            q["zapis"] == "1" -> if (svoiPady.nachat(n, Hub.micChisto)) "пэд ${n + 1}: пишу с микрофона" else "уже пишу"
            q["zapis"] == "0" -> svoiPady.konchit(Hub.micChisto)?.let { (k, s) -> "пэд ${k + 1}: записан, ${"%.1f".format(Locale.ROOT, s)} с" } ?: "записи нет (тихо)"
            q["sbros"] == "1" -> if (svoiPady.sbros(n)) "пэд ${n + 1}: снова как был" else "пэд ${n + 1}: и так свой не стоял"
            q["deka"] != null -> {
                val d = DekaTreki.nomerDeki(q["deka"]) ?: return "{\"ok\":false,\"oshibka\":\"дека — a, b, c или d\"}"
                val dk = miks.deki.deka(d)
                val z = dk.sempl(q["doli"]?.replace(',', '.')?.toDoubleOrNull() ?: 1.0)
                if (z == null) "на деке ${dk.imya} нечего взять" else svoiPady.postavit(n, z)?.let { "пэд ${n + 1}: сэмпл деки ${dk.imya}, ${"%.1f".format(Locale.ROOT, it)} с" } ?: "сэмпл пустой"
            }
            q["igraj"] == "1" -> if (padSvoj(n)) "пэд ${n + 1}" else "пэд ${n + 1}: свой не стоит (обычный — кнопкой в пульте)"
            else -> ""
        }
        return "{\"ok\":true,\"soobshchenie\":${FrameServer.json(t)},${svoiPady.json().drop(1)}"
    }

    /** 2.8.26: фоновая музыка «по кругу» (тот же трек снова) — из состояния плеера. */
    val muzPovtor: Boolean get() = miks.deki.a.povtor                      // 2.8.29: музыка — дека A

    /** Скорость фоновой музыки (и когда стоит). */
    @Volatile var muzSk = 1.0
        private set

    /** 2.8.23: ручки пульта, деки (без звука) и окно — между закрытиями окна и перезапусками моста (DjSostoyanie). */
    private val djFayl = File(nastroyki.parentFile ?: dir, "dj-sostoyanie.json")
    @Volatile var okno = DjSostoyanie.Okno(DjPult.MIKS, true)

    /** 2.8.28: схемы эффектов (6 ячеек) и «РЕЖИМ» (обход эффектов) — fx-shemy.json, переживают перезапуск. */
    val shemy = FxShemy(File(nastroyki.parentFile ?: dir, "fx-shemy.json"))

    init {
        zagruzit(); studiyaZagruzit(); djZagruzit()
        shemy.prochitat(miks)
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
        val igra = IgraMiks.upr(q) or (q["stik_naoborot"]?.let { DjPult.STIK_NAOBOROT = it == "1"; true } ?: false) or   // 2.8.24 / 2.8.26
            (q["stik_peremotka"]?.replace(',', '.')?.toFloatOrNull()?.takeIf { it.isFinite() }?.let {                  // 2.8.28
                DjPult.STIK_PEREMOTKA_S = it.coerceIn(0.1f, 5f); true } ?: false) or
            (q["stik_sila"]?.replace(',', '.')?.toFloatOrNull()?.takeIf { it.isFinite() }?.let {
                DjPult.STIK_SILA = it.coerceIn(0.2f, 5f); true } ?: false)
        if (miks.dj.upr(q) || igra) djSohranit()
        val sh = shema(q)
        return "{\"dj\":${miks.dj.json()},\"shemy\":${shemy.json(miks)}," + (sh?.let { "\"soobshchenie\":${FrameServer.json(it)}," } ?: "") +
            "\"gromkost\":{\"shlem\":${proc(miks.gromShlem)},\"efir\":${proc(miks.gromEfir)}}," +
            "\"duck\":${okr2(miks.duck)},\"igra\":${IgraMiks.json()},\"stik\":{\"sila\":${okr2(DjPult.STIK_SILA)}," +
            "\"peremotka\":${okr2(DjPult.STIK_PEREMOTKA_S)},\"zhurnal\":[${DjPult.stikZhurnal().joinToString(",") { FrameServer.json(it) }}]}}"
    }

    /**
     * 2.8.28 «РЕЖИМ» и схемы (окно пульта, /dj, Плюс `dj rezhim|shema`): obhod=1|0|perekl — все эффекты в обход / снова;
     * shema=N — загрузить, shema_sohrani=N — сохранить нынешние ручки, shema_vernut=1 — к загруженной. Ответ — словами (null — не про это).
     */
    fun shema(q: Map<String, String>): String? {
        val t = ArrayList<String>()
        q["obhod"]?.let { v -> t += shemy.obhod(miks, if (v == "perekl") !miks.obhod else v == "1") }
        q["shema_sohrani"]?.toIntOrNull()?.let { t += shemy.sohranit(it, miks) }
        q["shema"]?.toIntOrNull()?.let { t += shemy.zagruzit(it, miks) }
        if (q["shema_vernut"] == "1") t += shemy.vernut(miks)
        if (t.isEmpty()) return null
        djSohranit()
        return t.joinToString("; ")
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

    /**
     * 2.8.32: дирижёр по HTTP (`dirizher` в шлеме). /dirizher — команды (Dirizher.upr) и состояние; /dirizher/plan — POST
     * план JSON; /dirizher/zagruzit?studiya=S1&list=1&doroga=1&imya=…&bpm=… — POST дорожка: сырой звук 48 кГц стерео 16 бит
     * (шлем готовит ffmpeg — без MediaStore, без ожидания «увидит ли Android файл»).
     */
    override fun dirizher(put: String, q: Map<String, String>, telo: ByteArray?): String {
        val d = miks.dirizher
        fun dek(v: String?) = v?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }.orEmpty()
        fun otvet(z: List<String>, dop: String = "") = d.json().dropLast(1) + ",\"ok\":${z.isEmpty()},\"zamechaniya\":${StudiyaZvuki.spisokJson(z)}$dop}"
        val r = when (put) {
            "/dirizher" -> otvet(d.upr(q.mapValues { dek(it.value) }))
            "/dirizher/plan" -> if (telo == null) otvet(listOf("план — телом POST (JSON)"))
                else otvet(d.plan(String(telo, Charsets.UTF_8), d.kvantIz(q["kvant"])))
            "/dirizher/zagruzit" -> {
                val s = d.studiyaIz(q["studiya"]); val l = q["list"]?.toIntOrNull()?.minus(1); val k = (q["doroga"]?.toIntOrNull() ?: 1) - 1
                val z = ArrayList<String>()
                when {
                    s == null -> z += "studiya=S1…S3"
                    l == null || l !in 0 until Dirizher.LISTOV -> z += "list=1…${Dirizher.LISTOV}"
                    k !in 0 until 8 -> z += "doroga=1…8"
                    telo == null || telo.size < 4 * 4800 -> z += "тело — сырой звук 48 кГц стерео s16le, не короче 0,1 с"
                    telo.size > Dirizher.MAKS_SEK * 48000L * 4 -> z += "дорожка длиннее ${Dirizher.MAKS_SEK / 60} мин"
                    d.bajt() + telo.size > Dirizher.MAKS_BAJT -> z += "память листов полна (${d.bajt() / 1048576} МБ) — убери лишние: ubrat=S1&list=N"
                }
                if (z.isEmpty()) {
                    val st = ShortArray(telo!!.size / 4 * 2)
                    java.nio.ByteBuffer.wrap(telo).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(st)
                    val doroga = Dirizher.Doroga.iz(dek(q["imya_dorogi"]).ifEmpty { "дорожка ${k + 1}" }, st)
                    val bylo = d.studii[s!!].listy[l!!]
                    val dorogi = ArrayList(if (q["novyj"] == "1" || bylo == null) emptyList() else bylo.dorogi)
                    if (k < dorogi.size) dorogi[k] = doroga else dorogi += doroga
                    val bpm = q["bpm"]?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in Dirizher.BPM_MIN..Dirizher.BPM_MAKS } ?: bylo?.bpm
                    d.polozhit(s, l, Dirizher.List(dek(q["imya"]).ifEmpty { bylo?.imya ?: "лист ${l + 1}" }, dorogi, bpm))
                }
                otvet(z)
            }
            else -> "{\"oshibka\":\"нет такого\"}"
        }
        if (d.zvuchit()) budit()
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
     * spisok=[слова] — треки дек; deka=a|b|c|d с trek=ИМЯ[&igraj=1] — поставить (поиск по имени: точно → начало → все слова),
     * igraj=1|0, cue=1 (как кнопка CUE), sek=95|1:35 (место), temp=−8…8 (%), kanal=0…100, uho=1|0, storona=a|b|mimo (2.8.29); kross=a|b|c|d|0|−1…1.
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
        val nomer = q["deka"]?.let { DekaTreki.nomerDeki(d(it)) ?: return "{\"ok\":false,\"oshibka\":\"дека — a, b, c или d\"}" }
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
                if (igrat) { budit(); if (muzykaIgraet()) pult.stop() }
                izm = true
            } else q["igraj"]?.let { dekaPusk(nomer, it == "1"); izm = true }
            if (q["cue"] == "1") { dd.cueNazhat(); izm = true }
            d(q["sek"])?.let { MuzKatalog.sekundy(it) }?.let { s ->
                if (dd.vsego > 0) { dd.perejti((s * DekaZvuk.RATE / dd.vsego).toFloat()); izm = true }
            }
            // 2.8.31: темп во всём диапазоне −200…+200 % (меньше −100 % — назад; было — всегда ±8 %); шире диапазона — раздвигается
            if (DekaZvuk.tempIzZaprosa(dd, q)) izm = true
            q["kanal"]?.toFloatOrNull()?.let { v ->
                val x = (if (v > 1f) v / 100f else v).coerceIn(0f, 1f)
                dk.kanal[nomer] = x; izm = true
            }
            q["uho"]?.let { v -> dk.uho[nomer] = v == "1"; izm = true }
            q["storona"]?.let { v ->                                         // 2.8.29: сторона кроссфейдера a|b|mimo
                when (v.lowercase(Locale.ROOT)) { "a", "а" -> dk.storona[nomer] = -1; "b", "б" -> dk.storona[nomer] = 1; "mimo", "0" -> dk.storona[nomer] = 0 }
                izm = true
            }
            dekaDop(nomer, q)?.let { t -> dop += ",\"soobshchenie\":${FrameServer.json(t)}"; izm = true }   // 2.8.26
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
            val n = DekaTreki.nomerDeki(v) ?: return "{\"ok\":false,\"oshibka\":\"переход — на a, b, c или d\"}"
            val s = dk.perehod(n, q["sek"]?.toFloatOrNull() ?: 8f, q["ostavit"] == "1")
            dop += ",\"perehod\":{\"ok\":${s.ok},\"tekst\":${FrameServer.json(s.tekst)}}"
            if (s.ok && muzykaIgraet()) pult.stop()
            izm = true
        }
        d(q["kross"])?.let { v ->
            val x = DekaTreki.nomerDeki(v)?.let { dk.storona[it].toFloat() } ?: if (v == "0") 0f else v.toFloatOrNull()
            if (x != null) { dk.krossRukoj(x); izm = true }
        }
        if (izm) {
            djSohranit()
            if (dk.igrayut()) budit()
            if (!Hub.djOknoVidno) DjPanel.vygruzitPozzhe()
        }
        return "{\"ok\":true$dop,\"deki\":${dk.json()},\"muzyka_igraet\":${muzykaIgraet()},\"okno\":${Hub.djOknoVidno}}"
    }

    /**
     * 2.8.26 — деке: povtor=1|0 (по кругу), petlya=1/4…16|0, petlya_x=2|0.5, roll=1/4…|0 (держать/отпустить), metka=1–4
     * [&udalit=1], tormoz=1, gain=дБ, filtr|nizkie|srednie|vysokie=−1…1, ubrat=n|s|v &da=1|0, fx=eho|flanger|reverb|gejt|krash|
     * shum|net, fx_sila=0…1 (или %), fx_dolya=1/4…4, fx_vkl=1|0, diapazon=8|16|50|200, jog=±1, sdvig=±секунд (2.8.28: перемотка,
     * и на стоящей деке). Ответ — что сделано (или null).
     * То же зовёт окно пульта (вкладка FX) и правый стик.
     */
    fun dekaDop(n: Int, q: Map<String, String>): String? {
        val d = miks.deki.deka(n)
        val fx = miks.deki.fx[n]
        val t = ArrayList<String>()
        val igrala = d.igraet                                            // 2.8.28: заиграла ли от этой команды (метка, петля)
        fun dol(s: String?): Double? = s?.trim()?.let { x -> if ('/' in x) x.split('/').let { (a, b) -> (a.toDoubleOrNull() ?: return null) / (b.toDoubleOrNull() ?: return null) } else x.replace(',', '.').toDoubleOrNull() }
        q["povtor"]?.let { d.povtor = it == "1"; t += if (d.povtor) "по кругу" else "не по кругу" }
        q["petlya"]?.let { v -> val x = dol(v) ?: 0.0
            if (x <= 0) { d.petlya = false; t += "петля выкл" } else { d.petlyu(x); if (!d.igraet && d.est) dekaPusk(n, true); t += "петля ${DekaFx.dolyaStr(x)}" } }
        q["petlya_x"]?.let { v -> dol(v)?.let { d.petlyaRaz(it); t += "петля ${DekaFx.dolyaStr(d.petlyaDoli)}" } }
        q["roll"]?.let { v -> val x = dol(v) ?: 0.0; if (x > 0) { d.rollNazhat(x); t += "ролл ${DekaFx.dolyaStr(x)}" } else { d.rollOtpustit(); t += "ролл отпущен" } }
        q["metka"]?.toIntOrNull()?.let { m -> t += d.metka(m - 1, q["udalit"] == "1"); if (d.igraet) budit() }
        if (q["tormoz"] == "1") { d.tormoz(q["sek"]?.toDoubleOrNull() ?: 0.8); t += "тормоз" }
        q["gain"]?.replace(',', '.')?.toFloatOrNull()?.let { d.gainDb = it.coerceIn(-24f, 12f); t += "гейн ${"%+.1f".format(Locale.ROOT, d.gainDb)} дБ" }
        for ((k, f) in listOf<Pair<String, (Float) -> Unit>>("filtr" to { v -> fx.eq.filtr = v }, "nizkie" to { v -> fx.eq.nizkie = v },
                "srednie" to { v -> fx.eq.srednie = v }, "vysokie" to { v -> fx.eq.vysokie = v }))
            q[k]?.replace(',', '.')?.toFloatOrNull()?.let { f(it.coerceIn(-1f, 1f)); t += k }
        q["ubrat"]?.let { b -> val i = "nsv".indexOf(b.take(1)); if (i >= 0) { fx.eq.kill[i] = q["da"] != "0"; t += "убрать ${listOf("низкие", "середину", "верх")[i]}" } }
        q["fx"]?.let { v -> DekaFx.tipIz(v)?.let { fx.tip = it; fx.vkl = it != DekaFx.NET; t += "эффект ${DekaFx.IMENA[it]}" } }
        q["fx_sila"]?.replace(',', '.')?.toFloatOrNull()?.let { fx.sila = (if (it > 1f) it / 100f else it).coerceIn(0f, 1f); t += "сила ${(fx.sila * 100).toInt()} %" }
        q["fx_dolya"]?.let { v -> dol(v)?.let { fx.dolya = it.coerceIn(1.0 / 16, 8.0); t += "доля ${DekaFx.dolyaStr(fx.dolya)}" } }
        q["fx_vkl"]?.let { fx.vkl = it == "1" && fx.tip != DekaFx.NET; t += if (fx.vkl) "эффект вкл" else "эффект выкл" }
        q["diapazon"]?.toIntOrNull()?.let { val p = it.coerceIn(8, 200)                     // 2.8.31: до ±200 %
            d.diapazon = p / 100f; d.temp = DekaZvuk.tempV(d.temp, d.diapazon); t += "темп ±$p %" }
        q["jog"]?.replace(',', '.')?.toFloatOrNull()?.let { d.bend = (d.bend + it * 0.04f).coerceIn(-0.5f, 0.5f) }
        q["sdvig"]?.replace(',', '.')?.toFloatOrNull()?.takeIf { it.isFinite() && it != 0f }?.let {   // 2.8.28: перемотка, ± секунд
            d.sdvinut(it.toDouble() * DekaZvuk.RATE)
            t += "перемотка ${"%+.1f".format(Locale.ROOT, it)} с"
        }
        q["klyuch"]?.let { d.klyuch = it == "1"; t += if (d.klyuch) "KEY LOCK: темп без смены высоты" else "KEY LOCK выкл" }
        if (q["vhod"] == "1") t += d.petlyaVhod()
        if (q["vyhod"] == "1") t += d.petlyaVyhod()
        q["sempl"]?.toIntOrNull()?.let { p ->                                // сэмпл деки — в пэд p
            val z = d.sempl(q["doli"]?.replace(',', '.')?.toDoubleOrNull() ?: 1.0)
            t += if (z == null) "нечего взять" else svoiPady.postavit(p - 1, z)?.let { "сэмпл в пэд $p (${"%.1f".format(Locale.ROOT, it)} с)" } ?: "сэмпл пустой"
        }
        if (t.isEmpty()) return null
        if (!igrala && d.igraet) zaigrala(n)                            // 2.8.28: метка на стоящей деке и т. п.
        if (miks.deki.igrayut()) budit()
        return "${d.imya}: " + t.joinToString(", ")
    }

    /**
     * 2.8.28: дека [n] только что заиграла не кнопкой ▶ (горячая метка, петля): звук выгружен (окно закрывали) — загрузить
     * с того же места, как «▶»; фон (muzyka) — на паузу. Раньше метка на выгруженной деке «играла» молча.
     */
    private fun zaigrala(n: Int) {
        val d = miks.deki.deka(n)
        if (d.igraet && d.nuzhnaZagruzka() && d.gruzitsya.get() == 0) {
            val ctx = Hub.app
            if (ctx != null) DekaZagruzka.zagruzit(ctx, DekaTreki.uri(d.id), d.nazvanie, d.id, d, poz0 = d.poz, cue0 = d.cue, igrat = true)
            else d.igraet = false
        }
        if (muzykaIgraet()) pult.stop()
    }

    /** 2.8.24: «▶» деки (окно и Плюс): [igrat] null — переключить; выгружен звук — загрузить и играть с места; заиграла — фон на паузу. */
    fun dekaPusk(n: Int, igrat: Boolean? = null) {
        val d = miks.deki.deka(n)
        if (!(igrat ?: !d.igraet)) { d.igraet = false; return }
        if (d.igraet) return
        if (d.nuzhnaZagruzka()) {
            if (d.gruzitsya.get() > 0) return                           // 2.8.28: уже грузится по «▶» — заново не начинать
            val ctx = Hub.app ?: return
            DekaZagruzka.zagruzit(ctx, DekaTreki.uri(d.id), d.nazvanie, d.id, d, poz0 = d.poz, cue0 = d.cue, igrat = true)
        } else {
            d.pusk()
            if (!d.igraet) return
            if (d.nuzhnaZagruzka() && d.gruzitsya.get() == 0) {          // 2.8.28: звук выгрузили между проверкой и «▶» — загрузить
                val ctx = Hub.app ?: run { d.igraet = false; return }
                DekaZagruzka.zagruzit(ctx, DekaTreki.uri(d.id), d.nazvanie, d.id, d, poz0 = d.poz, cue0 = d.cue, igrat = true)
            }
        }
        budit()
        if (muzykaIgraet()) pult.stop()                                // деки заиграли — фон (muzyka) на паузу
    }

    /** Фоновая музыка (muzyka) играет — по её последнему состоянию; 2.8.28: и только что нажатый ▶ (плеер ещё не ответил). */
    fun muzykaIgraet(): Boolean = pult.igraetVidno()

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
                // 2.8.42: соведущая только в эфире — в шлеме музыку не приглушаем (её там не слышно)
                val got = miks.vzyat(FonMiks.BLOK, shlem, if (vEfir) efir else null, (g != null && g != EfirYazyk.VED_EFIR) || mic, (g != null && g != "uho") || mic)
                muzKonecProverit()                                     // 2.8.29: дека A доиграла — следующий трек
                if (got > 0) { zvuchalaMs = now; tishina = 0 }
                else {
                    tishina += FonMiks.BLOK * 1000L / Vstavka.RATE
                    if (tishina > TISHINA_MS) {                         // очередь пуста давно — поток прочь (новый кусок поднимет)
                        val konec = synchronized(this) { if (miks.ochered == 0 && !miks.deki.igrayut() && !miks.studiya.zvuchit() && !miks.pady.zvuchat() && !miks.dirizher.zvuchit()) { potok = null; true } else false }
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
