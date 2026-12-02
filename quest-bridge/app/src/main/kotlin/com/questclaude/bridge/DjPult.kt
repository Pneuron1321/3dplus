package com.questclaude.bridge

import kotlin.math.abs
import kotlin.math.min

/**
 * DJ-пульт (2.8.21, Александр 01.12: «минималистичный, элегантный, продуманный, продвинутый диджейский пульт в мосте 2 —
 * отдельным окном по кнопке в шторке; работать пальцами, как на клавиатуре Meta Quest 3»). Здесь — без Android: где что
 * лежит (раскладка), как отвечает на пальцы и что делает; рисует DjRisunok, окно — DjOkno. Обычная JVM — DjPultTest.
 *
 * Раскладка — сетка 1600×900, вписывается в окно любого размера (поля по краям). Цели — не меньше 84 точек сетки
 * (в окне 1280×720 — 67 точек): палец попадает и в шлеме. Касания — несколькими пальцами сразу (две руки — два фейдера):
 * палец «берёт» элемент при касании и ведёт его, пока не отпустит, даже если ушёл с него.
 *  - ручка: вверх — больше, вниз — меньше (весь ход — 1,6 своего размера), двойное касание — в середину (0);
 *  - фейдер: тянуть за любое место, без скачка (относительно);
 *  - кнопка (⏮ ⏯ ⏭, ‹ ›, СБРОС) — срабатывает, когда отпустили на ней (случайно задел — увёл палец, не сработала);
 *  - переключатель (УБРАТЬ полосу), пэд — сразу при касании (как клавиша); держать (ТИШЕ, ЭХО-УДАР) — пока держат.
 * Каждое касание кнопки, пэда, переключателя — короткий щелчок в ухо (как клавиатура Quest), выключается в углу.
 * 2.8.21 (02.12, «2 деки, запускать звук и смешивать треки»): две страницы — «МИКШЕР» (всё выше) и «ДЕКИ»: деки A и B
 * (обзор волны — коснись, чтобы перейти; ▶, CUE, «В УХО», «ТРЕК» — список треков; темп ±8 %), каналы и кроссфейдер.
 * Горизонтальный фейдер (темп, кроссфейдер) — тянуть вбок, двойное касание — в середину. Список треков — листать
 * пальцем вверх-вниз, касание строки — трек на деку.
 * 2.8.22 (02.12, этап 1 «СТУДИИ», docs/STUDIYA.md): третья страница «СТУДИЯ» — сетка 8 строк × 16 шагов (касание клетки —
 * удар, провёл пальцем по строке — закрасил/стёр подряд; стоит — звук строки слышно сразу), слева — звук строки (касание —
 * список звуков) и «ТИХО», справа — ▶/■, темп −/+ (держишь — бежит), узоры A–D, ЦЕПЬ, аккорд узора, громкость,
 * «СОБРАТЬ ПЕТЛЮ»; сверху — лад, свинг, очистить, копия в следующий узор.
 */
class DjPult(private val d: Deystviya) {

    /** Что пульт делает — окно (DjOkno) или подделка в тестах. */
    interface Deystviya {
        /** Плееру muzyka: vkl, stop, sled, pred, pleylist ИМЯ, vse. */
        fun komanda(k: String, a: String = "")
        /** Ручки звука: filtr, nizkie, srednie, vysokie (−1…1), eho (0…1), duck (0…1 — насколько тише под голосом). */
        fun ruchka(id: String, v: Float)
        /** Убрать полосу (0 низкие, 1 середина, 2 высокие). */
        fun kill(n: Int, da: Boolean)
        /** Громкость музыки: shlem | efir, 0…1,5; konec — отпустили (сохранить). */
        fun gromkost(id: String, v: Float, konec: Boolean)
        /** Пэд со звуком n (0…6) нажат. */
        fun pad(n: Int)
        /** Держат «ТИШЕ» / «ЭХО-УДАР». */
        fun derzhat(id: String, da: Boolean)
        /** Сбросить звук пульта в ноль. */
        fun sbros()
        /** Щелчок клавиши в ухо. */
        fun tik()
        /** 2.8.21 запись: начать или кончить (кнопка «ЗАПИСЬ»). */
        fun zapis()
        /** Голос с микрофона — в запись. */
        fun golosVZapis(da: Boolean)
        /** Дека [n] (0 — A, 1 — B): pusk, cue, uho (v 1|0), poz (доля 0…1), temp (−1…1 → ±8 %), kanal (0…1). */
        fun deka(n: Int, k: String, v: Float = 0f)
        /** Кроссфейдер −1 (A) … 1 (B). */
        fun kross(v: Float)
        /** 2.8.24: «АВТО» — музыка и деки уступают громкой игре (IgraMiks). */
        fun igraAvto(da: Boolean) {}
        /** Открыть список треков для деки [n] (окно положит [treki] и откроет). */
        fun spisok(n: Int)
        /** Трек — на деку [n]; n ≥ [SPISOK_STUDIYA] — звук в строку студии n − 10. */
        fun zagruzit(n: Int, t: Trek)
        /** 2.8.22 студия: pusk, bpm (a — на сколько), uzor (a), tsep (v), stupen (a), lad, sving (v), ochistit, kopiya (a — куда),
         *  grom (v 0…100), kletka (a строка, b шаг, v 0|1|2), vykl (a, v), proba (a), sobrat. */
        fun studiya(k: String, a: Int = 0, b: Int = 0, v: Int = 0)
        /** Открыть список звуков для строки [r] (окно положит [treki] — звуки). */
        fun spisokZvukov(r: Int)
    }

    /** Трек для деки: номер в MediaStore, название, папка («Plus-treki», «Plus» — записи), длительность. */
    class Trek(val id: Long, val nazvanie: String, val papka: String, val dlitMs: Long, val pometka: String = "",
               val pl: List<String> = emptyList(), val metki: List<Int> = emptyList())

    enum class Tip { RUCHKA, RUCHKA0, FADER, KNOPKA, PEREKL, PAD, DERZHAT, VKLADKA, POLOSA, GORIZ }

    /** Прямоугольник в точках окна. */
    class Pr(var x: Float = 0f, var y: Float = 0f, var w: Float = 0f, var h: Float = 0f) {
        fun v(px: Float, py: Float) = px >= x && px <= x + w && py >= y && py <= y + h
        val cx get() = x + w / 2
        val cy get() = y + h / 2
    }

    /** Элемент: id, вид, надпись, где в сетке 1600×900 (x, y, w, h), на какой странице ("" — на обеих), предел
     *  фейдера. RUCHKA и GORIZ — −1…1 (середина 0), RUCHKA0 — 0…1. */
    class El(val id: String, val tip: Tip, val nadpis: String, val sx: Float, val sy: Float, val sw: Float, val sh: Float,
             val str: String = MIKS, val maks: Float = MAKS_GROMKOST) {
        val r = Pr()
    }

    val elementy: List<El> = listOf(
        // верх: плейлист ‹ › и звук клавиш
        El("pl_pred", Tip.KNOPKA, "‹", 1196f, 28f, 88f, 88f, ""),
        El("pl_sled", Tip.KNOPKA, "›", 1480f, 28f, 88f, 88f, ""),
        El("tik", Tip.PEREKL, "ЩЕЛЧОК", 1004f, 36f, 168f, 72f, ""),
        El("tab_miks", Tip.VKLADKA, "МИКШЕР", 248f, 36f, 160f, 72f, ""),
        El("tab_deki", Tip.VKLADKA, "ДЕКИ", 420f, 36f, 120f, 72f, ""),
        El("tab_studiya", Tip.VKLADKA, "СТУДИЯ", 552f, 36f, 160f, 72f, ""),
        // транспорт и голос
        El("pred", Tip.KNOPKA, "⏮", 40f, 236f, 112f, 112f),
        El("pusk", Tip.KNOPKA, "⏯", 168f, 220f, 144f, 144f),
        El("sled", Tip.KNOPKA, "⏭", 328f, 236f, 112f, 112f),
        // 2.8.24: полоска трека фоновой музыки (тяни — перемотка) и скорость «− 1× +»
        El("muz_poz", Tip.POLOSA, "", 40f, 376f, 400f, 72f),
        El("skor_m", Tip.KNOPKA, "−", 40f, 460f, 96f, 72f),
        El("skor_p", Tip.KNOPKA, "+", 344f, 460f, 96f, 72f),
        El("tishe", Tip.DERZHAT, "ТИШЕ", 40f, 548f, 248f, 104f),
        El("zapis", Tip.KNOPKA, "ЗАПИСЬ", 304f, 548f, 136f, 104f),
        El("duck", Tip.RUCHKA0, "ПОД ГОЛОС", 56f, 664f, 136f, 136f),
        El("sbros", Tip.KNOPKA, "СБРОС ЗВУКА", 224f, 664f, 216f, 72f),
        El("golos", Tip.PEREKL, "ГОЛОС В ЗАПИСЬ", 224f, 744f, 216f, 72f),
        // звук: фильтр, эхо, три полосы и «убрать»
        El("filtr", Tip.RUCHKA, "ФИЛЬТР", 488f, 214f, 250f, 250f),
        El("eho", Tip.RUCHKA0, "ЭХО", 790f, 254f, 170f, 170f),
        El("nizkie", Tip.RUCHKA, "НИЗКИЕ", 476f, 512f, 150f, 150f),
        El("srednie", Tip.RUCHKA, "СЕРЕДИНА", 650f, 512f, 150f, 150f),
        El("vysokie", Tip.RUCHKA, "ВЫСОКИЕ", 824f, 512f, 150f, 150f),
        El("kill0", Tip.PEREKL, "УБРАТЬ", 476f, 716f, 150f, 84f),
        El("kill1", Tip.PEREKL, "УБРАТЬ", 650f, 716f, 150f, 84f),
        El("kill2", Tip.PEREKL, "УБРАТЬ", 824f, 716f, 150f, 84f),
        // громкость музыки
        El("shlem", Tip.FADER, "ШЛЕМ", 1010f, 214f, 96f, 526f),
        El("efir", Tip.FADER, "ЭФИР", 1122f, 214f, 96f, 526f),
        // пэды 2×4
        El("pad0", Tip.PAD, "О, ЛОРД!", 1254f, 214f, 154f, 132f),
        El("pad1", Tip.PAD, "ФОЛЛОВЕР", 1420f, 214f, 154f, 132f),
        El("pad2", Tip.PAD, "СООБЩЕНИЕ", 1254f, 360f, 154f, 132f),
        El("pad3", Tip.PAD, "ОТВЕТ", 1420f, 360f, 154f, 132f),
        El("pad4", Tip.PAD, "НОВЫЙ", 1254f, 506f, 154f, 132f),
        El("pad5", Tip.PAD, "ВАЖНО", 1420f, 506f, 154f, 132f),
        El("pad6", Tip.PAD, "НАРУШЕНИЕ", 1254f, 652f, 154f, 132f),
        El("eho_udar", Tip.DERZHAT, "ЭХО-УДАР", 1420f, 652f, 154f, 132f),
    ) + deka(0, 24f) + deka(1, 960f) + listOf(
        El("kanal_a", Tip.FADER, "A", 668f, 214f, 80f, 340f, DEKI, 1f),
        El("kanal_b", Tip.FADER, "B", 760f, 214f, 80f, 340f, DEKI, 1f),
        // 2.8.24 сведение со звуком шлема: ИГРА — громкость игры в эфире, АВТО — музыка и деки уступают громкой игре
        El("igra", Tip.FADER, "ИГРА", 852f, 214f, 80f, 340f, DEKI),
        El("igra_avto", Tip.PEREKL, "АВТО: УСТУПАТЬ ИГРЕ", 668f, 612f, 264f, 76f, DEKI),
        El("kross", Tip.GORIZ, "КРОССФЕЙДЕР", 668f, 704f, 264f, 92f, DEKI),
    ) + studiyaEl()

    /** Страница «СТУДИЯ»: строка инструментов сверху, звуки строк слева, управление справа (сетка — не элементы). */
    private fun studiyaEl(): List<El> {
        val l = ArrayList<El>()
        l += El("lad", Tip.KNOPKA, "ЛАД", SET_X0, 124f, 300f, 72f, STUDIYA)
        l += El("sving", Tip.PEREKL, "СВИНГ", 592f, 124f, 170f, 72f, STUDIYA)
        l += El("ochistit", Tip.KNOPKA, "ОЧИСТИТЬ", 774f, 124f, 200f, 72f, STUDIYA)
        l += El("kopiya", Tip.KNOPKA, "КОПИЯ", 986f, 124f, 240f, 72f, STUDIYA)
        l += El("stupen", Tip.KNOPKA, "АККОРД", 1238f, 124f, 338f, 72f, STUDIYA)
        for (r in 0 until 8) {
            l += El("zv$r", Tip.KNOPKA, "", 24f, SET_Y0 + r * STR_SHAG, 160f, KL_H, STUDIYA)
            l += El("mt$r", Tip.PEREKL, "ТИХО", 192f, SET_Y0 + r * STR_SHAG, 72f, KL_H, STUDIYA)
        }
        l += El("st_pusk", Tip.KNOPKA, "", 1328f, 204f, 248f, 96f, STUDIYA)
        l += El("bpm_m", Tip.DERZHAT, "−", 1328f, 312f, 72f, 80f, STUDIYA)
        l += El("bpm_p", Tip.DERZHAT, "+", 1504f, 312f, 72f, 80f, STUDIYA)
        for (i in 0 until 4) l += El("uz$i", Tip.KNOPKA, "${'A' + i}", 1328f + (i % 2) * 128f, 404f + (i / 2) * 80f, 120f, 72f, STUDIYA)
        l += El("tsep", Tip.PEREKL, "ЦЕПЬ A→D", 1328f, 568f, 248f, 72f, STUDIYA)
        l += El("st_grom", Tip.GORIZ, "ГРОМКОСТЬ", 1328f, 652f, 248f, 72f, STUDIYA)
        l += El("sobrat", Tip.KNOPKA, "СОБРАТЬ ПЕТЛЮ", 1328f, 736f, 248f, 72f, STUDIYA)
        return l
    }

    /** Элементы деки [n] в карточке с левым краем [x0] (ширина 616). */
    private fun deka(n: Int, x0: Float): List<El> {
        val s = if (n == 0) "a" else "b"
        return listOf(
            El("obzor_$s", Tip.POLOSA, "", x0 + 16f, 288f, 584f, 104f, DEKI),
            El("pusk_$s", Tip.KNOPKA, "▶", x0 + 16f, 412f, 128f, 128f, DEKI),
            El("cue_$s", Tip.KNOPKA, "CUE", x0 + 160f, 424f, 120f, 104f, DEKI),
            El("uho_$s", Tip.PEREKL, "В УХО", x0 + 296f, 424f, 140f, 104f, DEKI),
            El("trek_$s", Tip.KNOPKA, "ТРЕК", x0 + 452f, 424f, 148f, 104f, DEKI),
            El("temp_$s", Tip.GORIZ, "ТЕМП", x0 + 16f, 584f, 584f, 92f, DEKI),
            // 2.8.24 (Александр 02.12: «нужна кнопка, которая бы могла сводить звук»): темп и доля — под другую деку;
            // переход — кроссфейдер сам к этой деке за 8 с (сведя доли), другая — стоп
            El("svesti_$s", Tip.KNOPKA, "СВЕСТИ", x0 + 16f, 704f, 284f, 88f, DEKI),
            El("perehod_$s", Tip.KNOPKA, "ПЕРЕХОД СЮДА", x0 + 316f, 704f, 284f, 88f, DEKI),
        )
    }
    private val poId = elementy.associateBy { it.id }
    fun el(id: String): El = poId.getValue(id)

    /** Значения: ручки −1…1 (eho 0…1), фейдеры 0…1,5, переключатели 0|1. */
    val znach = HashMap<String, Float>().apply {
        for (e in elementy) when (e.tip) { Tip.FADER -> put(e.id, 1f); Tip.PEREKL, Tip.GORIZ, Tip.RUCHKA, Tip.RUCHKA0 -> put(e.id, 0f); else -> {} }
        put("tik", 1f)
        put("duck", 1f - FonMiks.DUCK)
    }
    /** Что сейчас нажато (пальцем) и над чем палец/луч (наведение). */
    val nazhato = HashSet<String>()
    var navedeno: String? = null
        private set
    /** Масштаб сетки → окно и сдвиг (поля). */
    var masshtab = 1f; private set
    var sdvigX = 0f; private set
    var sdvigY = 0f; private set

    private class Palec(val el: El, val x0: Float, val y0: Float, val v0: Float, var na: Boolean)
    private val paltsy = HashMap<Int, Palec>()
    private val poslKasanie = HashMap<String, Long>()

    /** Разложить по окну w×h. */
    fun raskladka(w: Float, h: Float) {
        masshtab = min(w / SHIR, h / VYS)
        sdvigX = (w - SHIR * masshtab) / 2; sdvigY = (h - VYS * masshtab) / 2
        for (e in elementy) { e.r.x = sdvigX + e.sx * masshtab; e.r.y = sdvigY + e.sy * masshtab; e.r.w = e.sw * masshtab; e.r.h = e.sh * masshtab }
    }

    /** Точка сетки → окно (для рисунка). */
    fun x(sx: Float) = sdvigX + sx * masshtab
    fun y(sy: Float) = sdvigY + sy * masshtab

    /** Какая страница: MIKS или DEKI. */
    @Volatile var stranica = MIKS

    /** Видно ли элемент на этой странице. */
    fun vidno(e: El) = e.str.isEmpty() || e.str == stranica

    /** Элемент под точкой (ручки и фейдеры — с запасом вокруг: палец не обязан попасть в рисунок). */
    fun pod(px: Float, py: Float): El? = elementy.firstOrNull { vidno(it) && it.r.v(px, py) } ?: elementy.firstOrNull { e -> vidno(e) &&
        (e.tip == Tip.RUCHKA || e.tip == Tip.RUCHKA0 || e.tip == Tip.FADER) && abs(px - e.r.cx) <= e.r.w / 2 + 24 * masshtab &&
            abs(py - e.r.cy) <= e.r.h / 2 + 24 * masshtab
    }

    /** Наведение (рука или луч рядом с окном): подсветить. true — надо перерисовать. */
    fun navesti(px: Float?, py: Float?): Boolean {
        val n = if (px == null || py == null || spisokDlya >= 0) null else pod(px, py)?.id
        if (n == navedeno) return false
        navedeno = n
        return true
    }

    /**
     * Касание: [palec] — номер пальца (MotionEvent pointer id), [chto] — VNIZ / DVIG / VVERH / OTMENA, [t] — мс.
     * true — надо перерисовать.
     */
    fun kasanie(palec: Int, chto: Int, px: Float, py: Float, t: Long): Boolean {
        if (spisokDlya >= 0) return spisokKasanie(palec, chto, px, py)
        if (stranica == STUDIYA && (chto != VNIZ || setkaPod(px, py) != null) && (palec in setkaPaltsy || chto == VNIZ)) {
            if (setkaKasanie(palec, chto, px, py)) return true
            if (chto == VNIZ) return false
        }
        when (chto) {
            VNIZ -> {
                val e = pod(px, py) ?: return false
                if (e.tip == Tip.RUCHKA || e.tip == Tip.RUCHKA0 || e.tip == Tip.GORIZ) {
                    val b = poslKasanie[e.id]
                    if (b != null && t - b < DVOINOE_MS) postavit(e, 0f)           // двойное касание — в середину
                    poslKasanie[e.id] = t
                }
                paltsy[palec] = Palec(e, px, py, znach[e.id] ?: 0f, true)
                nazhato += e.id
                when (e.tip) {
                    Tip.PEREKL -> {
                        val v = if ((znach[e.id] ?: 0f) > 0.5f) 0f else 1f
                        znach[e.id] = v
                        when {
                            e.id == "tik" -> if (v > 0.5f) d.tik()
                            e.id == "golos" -> { tik(); d.golosVZapis(v > 0.5f) }
                            e.id.startsWith("uho_") -> { tik(); d.deka(nomer(e), "uho", v) }
                            e.id == "igra_avto" -> { tik(); d.igraAvto(v > 0.5f) }
                            e.id == "tsep" -> { tik(); st.tsep = v > 0.5f; d.studiya("tsep", v = v.toInt()) }
                            e.id == "sving" -> { tik(); d.studiya("sving", v = if (v > 0.5f) SVING_VKL else 50) }
                            e.id.startsWith("mt") -> { tik(); val r = e.id.last() - '0'; st.vykl[r] = v > 0.5f; d.studiya("vykl", r, 0, v.toInt()) }
                            else -> { tik(); d.kill(e.id.last() - '0', v > 0.5f) }
                        }
                    }
                    Tip.VKLADKA -> { if (stranica != e.str2()) { tik(); stranica = e.str2() } }
                    Tip.POLOSA -> if (e.id == "muz_poz") { if (muzDlit > 0f) muzPozTyanu = ((px - e.r.x) / e.r.w).coerceIn(0f, 1f) }
                        else d.deka(nomer(e), "poz", ((px - e.r.x) / e.r.w).coerceIn(0f, 1f))
                    Tip.PAD -> { tik(); d.pad(e.id.last() - '0') }
                    Tip.DERZHAT -> if (e.id.startsWith("bpm_")) { tik(); bpmShag(e.id); povtorOt = t + POVTOR_POSLE_MS } else { tik(); d.derzhat(e.id, true) }
                    Tip.KNOPKA -> tik()
                    else -> {}
                }
                return true
            }
            DVIG -> {
                val p = paltsy[palec] ?: return false
                val e = p.el
                when (e.tip) {
                    Tip.RUCHKA, Tip.RUCHKA0 -> {
                        val hod = e.r.h * 1.6f
                        val v = p.v0 + (p.y0 - py) / hod * (if (e.tip == Tip.RUCHKA) 2f else 1f)
                        postavit(e, v)
                        return true
                    }
                    Tip.FADER -> {
                        val v = p.v0 + (p.y0 - py) / (e.r.h * 0.86f) * e.maks
                        val n = v.coerceIn(0f, e.maks)
                        if (n != znach[e.id]) {
                            znach[e.id] = n
                            if (e.id.startsWith("kanal_")) d.deka(nomer(e), "kanal", n) else d.gromkost(e.id, n, false)
                        }
                        return true
                    }
                    Tip.GORIZ -> {
                        postavit(e, p.v0 + (px - p.x0) / (e.r.w * 0.9f) * 2f)
                        return true
                    }
                    Tip.POLOSA -> {
                        if (e.id == "muz_poz") { if (muzDlit > 0f) muzPozTyanu = ((px - e.r.x) / e.r.w).coerceIn(0f, 1f) }
                        else d.deka(nomer(e), "poz", ((px - e.r.x) / e.r.w).coerceIn(0f, 1f))
                        return true
                    }
                    Tip.KNOPKA -> {
                        val na = e.r.v(px, py)
                        if (na != p.na) { p.na = na; if (na) nazhato += e.id else nazhato -= e.id; return true }
                    }
                    else -> {}
                }
                return false
            }
            VVERH, OTMENA -> {
                val p = paltsy.remove(palec) ?: return false
                val e = p.el
                if (paltsy.values.none { it.el === e }) nazhato -= e.id
                when (e.tip) {
                    Tip.KNOPKA -> if (chto == VVERH && e.r.v(px, py)) nazhat(e.id)
                    Tip.DERZHAT -> if (paltsy.values.none { it.el === e } && !e.id.startsWith("bpm_")) d.derzhat(e.id, false)
                    Tip.FADER -> if (!e.id.startsWith("kanal_")) d.gromkost(e.id, znach[e.id] ?: 1f, true)
                    Tip.POLOSA -> if (e.id == "muz_poz") muzPozTyanu?.let { f ->                 // 2.8.24: отпустил — перемотка
                        muzPozTyanu = null
                        if (chto == VVERH && muzDlit > 0f) { tik(); muzPoz = f * muzDlit; d.komanda("poz", (f * muzDlit).toInt().toString()) }
                    }
                    else -> {}
                }
                return true
            }
        }
        return false
    }

    /** Все пальцы ушли (окно потеряло касание) — отпустить удерживаемое. */
    fun otpustitVse(): Boolean {
        if (paltsy.isEmpty()) return false
        for ((id, p) in paltsy.entries.toList()) kasanie(id, OTMENA, p.el.r.cx, p.el.r.cy, 0)
        return true
    }

    /** Палец держит элемент (тогда окно не перезаписывает его значение тем, что прислал мост). */
    fun derzhit(id: String) = paltsy.values.any { it.el.id == id }

    private fun tik() { if ((znach["tik"] ?: 1f) > 0.5f) d.tik() }

    private fun postavit(e: El, v0: Float) {
        val dvuh = e.tip == Tip.RUCHKA || e.tip == Tip.GORIZ
        val v = if (dvuh) v0.coerceIn(-1f, 1f) else v0.coerceIn(0f, 1f)
        val v1 = if (dvuh && abs(v) < 0.04f) 0f else v                          // у середины — щелчок в 0
        if (v1 == znach[e.id]) return
        znach[e.id] = v1
        when {
            e.id == "st_grom" -> d.studiya("grom", v = ((v1 + 1f) / 2f * 100f).toInt())
            e.id == "kross" -> d.kross(v1)
            e.id.startsWith("temp_") -> d.deka(nomer(e), "temp", v1)
            else -> d.ruchka(e.id, v1)
        }
    }

    private fun nomer(e: El) = if (e.id.endsWith("_b")) 1 else 0
    private fun El.str2() = when (id) { "tab_deki" -> DEKI; "tab_studiya" -> STUDIYA; else -> MIKS }

    private fun nazhat(id: String) {
        when (id) {
            "pusk" -> d.komanda(if (igraet) "stop" else "vkl")
            "pred", "sled" -> d.komanda(id)
            "pl_pred", "pl_sled" -> {
                if (pleylisty.isEmpty()) return
                val i = pleylisty.indexOf(pleylist)
                val n = (i + (if (id == "pl_sled") 1 else -1) + pleylisty.size + 2) % (pleylisty.size + 1) - 1   // −1 — «все»
                if (n < 0) d.komanda("vse") else d.komanda("pleylist", pleylisty[n])
            }
            "zapis" -> d.zapis()
            "skor_m" -> d.komanda("skorost", "-")                     // 2.8.24: скорость фоновой музыки
            "skor_p" -> d.komanda("skorost", "+")
            "pusk_a", "pusk_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "pusk")
            "cue_a", "cue_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "cue")
            "svesti_a", "svesti_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "svesti")
            "perehod_a", "perehod_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "perehod")
            "trek_a", "trek_b" -> { val n = if (id.endsWith("b")) 1 else 0; spisokPapka = ""; spisokSdvig = 0f; d.spisok(n) }
            "st_pusk" -> { st.igraet = !st.igraet; d.studiya("pusk") }
            "uz0", "uz1", "uz2", "uz3" -> { st.uzor = id.last() - '0'; d.studiya("uzor", st.uzor) }
            "stupen" -> d.studiya("stupen", st.stupenN % 7 + 1)
            "lad" -> d.studiya("lad")
            "ochistit" -> { for (r in st.setka) r.fill(0); d.studiya("ochistit") }
            "kopiya" -> d.studiya("kopiya", (st.uzor + 1) % 4)
            "sobrat" -> if (!st.sobiraet) { st.sobiraet = true; d.studiya("sobrat") }
            "zv0", "zv1", "zv2", "zv3", "zv4", "zv5", "zv6", "zv7" -> {
                val r = id.last() - '0'
                spisokPapka = ""; spisokSdvig = 0f; treki = emptyList(); spisokDlya = SPISOK_STUDIYA + r; d.spisokZvukov(r)
            }
            "sbros" -> {
                for (e in elementy) if (e.id != "duck" && (e.tip == Tip.RUCHKA || e.tip == Tip.RUCHKA0 || (e.tip == Tip.PEREKL && e.id.startsWith("kill")))) znach[e.id] = 0f
                d.sbros()
            }
        }
    }

    // ---- что прислал мост (окно обновляет, пока палец не держит) ----
    /** 2.8.24: фоновая музыка — слышимая секунда (−1 — не известна), длина, скорость; тянут полоску — доля 0…1. */
    @Volatile var muzPoz = -1f
    @Volatile var muzDlit = 0f
    @Volatile var muzSkorost = 1f
    @Volatile var muzPozTyanu: Float? = null
    /** 2.8.24: плейлисты из каталога muzyka — папки списка треков (номер = метка-степень). */
    @Volatile var spisokPleylisty: List<String> = emptyList()
    @Volatile var igraet = false
    @Volatile var trek = ""
    @Volatile var avtor = ""
    @Volatile var pleylist = ""
    @Volatile var pleylisty: List<String> = emptyList()
    @Volatile var plejerZhiv = false
    @Volatile var mostEst = true
    /** Запись (DjZapis): идёт ли, секунд, громкость 0…1, когда сохранён последний файл (мс), ошибка. */
    @Volatile var zapisIdet = false
    @Volatile var zapisSek = 0L
    @Volatile var zapisUroven = 0f
    @Volatile var zapisSohranenMs = 0L
    @Volatile var zapisOshibka: String? = null
    /** Полосы звука 0…1 (FonMiks.spektr). */
    val spektr = FloatArray(FonMiks.POLOS)

    /** Деки (что прислал мост): название, играет, где (доля), CUE, время, сколько раскодировано, обзор волны, ошибка. */
    class DekaVid {
        @Volatile var nazvanie = ""
        @Volatile var igraet = false
        @Volatile var dolya = 0f
        @Volatile var cue = 0f
        @Volatile var pozMs = 0L
        @Volatile var dlitMs = 0L
        @Volatile var gotovo = 0f
        @Volatile var oshibka: String? = null
        @Volatile var bpm = 0f                       // 2.8.24: темп трека с темпом деки (0 — ритм не найден)
        val obzor = FloatArray(DekaZvuk.OBZOR)
    }

    /** 2.8.24: сколько музыки сейчас из-за громкой игры (АВТО), 1 — не уступает. */
    @Volatile var igraMuz = 1f

    /** 2.8.24: строка внизу окна — что вышло («СВЕСТИ», «ПЕРЕХОД»); гаснет через [SOOBSHCHENIE_MS]. */
    @Volatile var soobshchenie = ""
        private set
    @Volatile var soobshchenieMs = 0L
        private set

    fun soobshchit(t: String, now: Long = System.currentTimeMillis()) { soobshchenie = t; soobshchenieMs = now }

    fun soobshchenieSeychas(now: Long = System.currentTimeMillis()): String =
        if (soobshchenie.isNotEmpty() && now - soobshchenieMs < SOOBSHCHENIE_MS) soobshchenie else ""
    val deki = arrayOf(DekaVid(), DekaVid())

    // ---- список треков (поверх страницы) ----
    /** Для какой деки открыт список (−1 — закрыт), треки, папка-фильтр ("" — все), прокрутка (точки сетки). */
    @Volatile var spisokDlya = -1
    @Volatile var treki: List<Trek> = emptyList()
    @Volatile var spisokPapka = ""
    @Volatile var spisokSdvig = 0f
    /** Пусто — почему (нет разрешения «Музыка», не залиты треки). */
    @Volatile var spisokPusto = ""
    private var spPalec = -1
    private var spY0 = 0f
    private var spSdvig0 = 0f
    private var spDvigal = false

    /** Папки списка: плейлисты (2.8.24) и другие места (записи пульта), не больше 5. */
    fun papki(): List<String> = if (spisokDlya >= SPISOK_STUDIYA) treki.map { it.papka }.distinct().take(5)      // звуки студии — по источникам
        else (spisokPleylisty + treki.map { it.papka }.filter { it != PAPKA_TREKOV }).distinct().take(5)
    fun vidnyeTreki(): List<Trek> = treki.filter { spisokPapka.isEmpty() || it.papka == spisokPapka || spisokPapka in it.pl }
    /** Номер плейлиста для метки (с 1), 0 — не плейлист. */
    fun nomerPapki(p: String) = if (spisokDlya >= SPISOK_STUDIYA) 0 else spisokPleylisty.indexOf(p) + 1

    /** Где строки списка: верх, высота строки (сетка). */
    private fun gx(px: Float) = (px - sdvigX) / masshtab
    private fun gy(py: Float) = (py - sdvigY) / masshtab

    private fun spisokKasanie(palec: Int, chto: Int, px: Float, py: Float): Boolean {
        val x = gx(px); val y = gy(py)
        when (chto) {
            VNIZ -> {
                if (spPalec >= 0) return false                                    // листают одним пальцем
                spPalec = palec; spY0 = y; spSdvig0 = spisokSdvig; spDvigal = false
                return false
            }
            DVIG -> {
                if (palec != spPalec) return false
                if (abs(y - spY0) > 14f) spDvigal = true
                if (!spDvigal) return false
                val maks = (vidnyeTreki().size * STROKA - (SP_NIZ - SP_VERH)).coerceAtLeast(0f)
                spisokSdvig = (spSdvig0 - (y - spY0)).coerceIn(0f, maks)
                return true
            }
            VVERH, OTMENA -> {
                if (palec != spPalec) return false
                spPalec = -1
                if (chto == OTMENA || spDvigal) return true
                when {
                    x < SP_X0 || x > SP_X1 || y < 204f || y > SP_NIZ + 16f -> spisokDlya = -1          // мимо — закрыть
                    y in 220f..292f && x >= SP_X1 - ZAKRYT_W - 16f -> spisokDlya = -1                  // «ЗАКРЫТЬ»
                    y in 220f..292f -> {                                                               // папки
                        val i = ((x - SP_X0 - 16f) / (PAPKA_W + 12f)).toInt()
                        val p = listOf("") + papki()
                        if (i in p.indices) { tik(); spisokPapka = p[i]; spisokSdvig = 0f }
                    }
                    y in SP_VERH..SP_NIZ -> {
                        val i = ((y - SP_VERH + spisokSdvig) / STROKA).toInt()
                        val v = vidnyeTreki()
                        if (i in v.indices) { tik(); d.zagruzit(spisokDlya, v[i]); spisokDlya = -1 }
                    }
                }
                return true
            }
        }
        return false
    }

    // ---- студия (что прислал мост; окно обновляет, пальцы правят сразу — без ожидания моста) ----
    class StudiyaVid {
        @Volatile var igraet = false
        @Volatile var shag = 0
        @Volatile var uzorIgraet = 0
        @Volatile var uzor = 0
        @Volatile var bpm = 90
        @Volatile var tsep = false
        @Volatile var stupenN = 1
        @Volatile var stupen = "i"
        @Volatile var lad = "ля минор"
        @Volatile var uroven = 0f
        @Volatile var sobiraet = false
        /** Что сказать внизу (собран трек, ошибка) и до какого времени. */
        @Volatile var soobshchenie = ""
        val setka = Array(8) { ByteArray(16) }
        val imena = Array(8) { "" }
        val vidy = Array(8) { "" }
        val vykl = BooleanArray(8)
        val pustye = BooleanArray(4)
    }
    val st = StudiyaVid()

    /** Клетка сетки под точкой: (строка, шаг) или null (между клетками — ближайшая, за краем — нет). */
    fun setkaPod(px: Float, py: Float): Pair<Int, Int>? {
        val x = gx(px); val y = gy(py)
        if (x < SET_X0 - 3f || x > kletkaX(15) + KL_W + 3f || y < SET_Y0 - 3f || y > SET_Y0 + 7 * STR_SHAG + KL_H + 3f) return null
        val r = ((y - SET_Y0 + (STR_SHAG - KL_H) / 2) / STR_SHAG).toInt().coerceIn(0, 7)
        var s = 0
        for (i in 0 until 16) if (x >= kletkaX(i) - 4f) s = i
        return r to s
    }

    private val setkaPaltsy = HashMap<Int, Pair<Int, Int>>()          // палец → (строка, что ставит 0|1)

    private fun setkaKasanie(palec: Int, chto: Int, px: Float, py: Float): Boolean {
        when (chto) {
            VNIZ -> {
                val (r, s) = setkaPod(px, py) ?: return false
                val v = if (st.setka[r][s] > 0) 0 else 1
                setkaPaltsy[palec] = r to v
                postavitKletku(r, s, v)
                if (v == 1 && !st.igraet) d.studiya("proba", r)
                return true
            }
            DVIG -> {
                val (r0, v) = setkaPaltsy[palec] ?: return false
                val (r, s) = setkaPod(px, py) ?: return false
                if (r != r0 || st.setka[r][s].toInt() == v) return false
                postavitKletku(r, s, v)
                return true
            }
            VVERH, OTMENA -> return setkaPaltsy.remove(palec) != null
        }
        return false
    }

    private fun postavitKletku(r: Int, s: Int, v: Int) {
        st.setka[r][s] = v.toByte()
        tik()
        d.studiya("kletka", r, s, v)
    }

    private var povtorOt = 0L
    private fun bpmShag(id: String) { val n = if (id == "bpm_p") 1 else -1; st.bpm = (st.bpm + n).coerceIn(60, 200); d.studiya("bpm", n) }

    /** Каждый кадр окна (~30/с): держат «−»/«+» темпа дольше 0,4 с — темп бежит, 8 шагов в секунду. true — перерисовать. */
    fun kadr(t: Long): Boolean {
        val id = paltsy.values.firstOrNull { it.el.id.startsWith("bpm_") }?.el?.id ?: return false
        if (t < povtorOt) return false
        povtorOt = t + 120
        bpmShag(id)
        return true
    }

    /** Палец на чём-то (держит ручку, ведёт по сетке, листает список). */
    fun paltsyEst() = paltsy.isNotEmpty() || setkaPaltsy.isNotEmpty() || spPalec >= 0

    /** Что-то идёт само: музыка, деки, студия, запись — окну нужен частый кадр (бегунки, волны, полосы). */
    fun zhivoe(): Boolean = igraet || zapisIdet || st.igraet || st.sobiraet || deki.any { it.igraet } || paltsyEst()

    /**
     * 2.8.23: отпечаток всего, что видно на экране. Не поменялся — окно не перерисовывает (Canvas 1440×810 с
     * градиентами — самое дорогое в пульте; без дела оно ничего не рисует).
     */
    fun otpechatok(): Long {
        var h = 1125899906842597L
        fun dl(x: Long) { h = 31 * h + x }
        fun di(x: Int) = dl(x.toLong())
        fun df(x: Float, k: Float) = di((x * k).toInt())
        fun db(x: Boolean) = di(if (x) 1 else 2)
        fun ds(x: String?) = di((x ?: "\u0000").hashCode())
        ds(stranica); di(spisokDlya); df(spisokSdvig, 1f); ds(spisokPapka); di(treki.size); ds(spisokPusto); ds(navedeno)
        for (id in nazhato.sorted()) ds(id)
        for ((k, v) in znach.entries.sortedBy { it.key }) { ds(k); df(v, 1000f) }
        if (stranica == MIKS) for (x in spektr) df(x, 24f)
        db(igraet); ds(trek); ds(avtor); ds(pleylist); di(pleylisty.size); db(plejerZhiv); db(mostEst)
        db(zapisIdet); dl(zapisSek); df(zapisUroven, 20f); dl(zapisSohranenMs); ds(zapisOshibka)
        if (stranica == DEKI) for (x in deki) {
            ds(x.nazvanie); db(x.igraet); df(x.dolya, 2000f); df(x.cue, 2000f); dl(x.pozMs / 1000); dl(x.dlitMs); df(x.gotovo, 100f); ds(x.oshibka)
            df(x.bpm, 10f)
            var v = 0; for (o in x.obzor) v = 31 * v + (o * 50f).toInt(); di(v)
        }
        if (stranica == DEKI) df(igraMuz, 20f)
        if (stranica == STUDIYA) {
            val s = st
            db(s.igraet); di(s.shag); di(s.uzorIgraet); di(s.uzor); di(s.bpm); db(s.tsep); ds(s.stupen); ds(s.lad); df(s.uroven, 20f); db(s.sobiraet)
            for (r in s.setka) di(r.contentHashCode())
            for (x in s.imena) ds(x)
            for (x in s.vidy) ds(x)
            for (x in s.vykl) db(x)
            for (x in s.pustye) db(x)
        }
        ds(st.soobshchenie); ds(soobshchenieSeychas())
        df(muzPoz, 1f); df(muzDlit, 1f); df(muzSkorost, 100f); df(muzPozTyanu ?: -1f, 400f); di(spisokPleylisty.hashCode())
        return h
    }

    /** Значение от моста (ручки и громкость): не трогаем, если палец держит. */
    fun izMosta(id: String, v: Float) { if (!derzhit(id)) znach[id] = v }

    companion object {
        const val SHIR = 1600f
        const val VYS = 900f
        const val VNIZ = 0
        const val DVIG = 1
        const val VVERH = 2
        const val OTMENA = 3
        const val DVOINOE_MS = 350L
        const val MAKS_GROMKOST = 1.5f
        const val MIKS = "miks"
        const val DEKI = "deki"
        const val STUDIYA = "studiya"
        /** Сетка студии (точки 1600×900): левый край, верх, клетка, шаг строк; шаги — по 4 с промежутком. */
        const val SET_X0 = 280f
        const val SET_Y0 = 204f
        const val KL_W = 58f
        const val KL_H = 72f
        const val STR_SHAG = 78f
        fun kletkaX(s: Int) = SET_X0 + s * 63f + (s / 4) * 8f
        /** Список для строки студии: spisokDlya = SPISOK_STUDIYA + строка. */
        const val SPISOK_STUDIYA = 10
        const val SVING_VKL = 58
        const val POVTOR_POSLE_MS = 400L
        /** Список треков (сетка): края панели, верх и низ строк, высота строки, ширина плашки папки. */
        const val SP_X0 = 40f
        const val SP_X1 = 1560f
        const val SP_VERH = 308f
        const val SP_NIZ = 832f
        const val STROKA = 88f
        const val PAPKA_W = 170f
        /** Папка треков дек «Музыка/Plus-treki» — отдельной папкой не показываем (это все треки). */
        const val PAPKA_TREKOV = "Треки Плюса"
        const val SOOBSHCHENIE_MS = 6000L
        const val ZAKRYT_W = 190f
        /** Пэды: звук из assets (0…6). */
        val PADY = listOf("zvuki/donat.mp3", "zvuki/folover.mp3", "zvuki/chat-soobshchenie.mp3", "zvuki/chat-otvet.mp3",
            "zvuki/chat-novyy.mp3", "zvuki/chat-vazhno.mp3", "zvuki/chat-narushenie.mp3")
    }
}
