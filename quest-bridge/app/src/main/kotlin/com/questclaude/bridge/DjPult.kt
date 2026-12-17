package com.questclaude.bridge

import kotlin.math.abs
import kotlin.math.max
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
class DjPult(private val d: Deystviya, val mikser: Int = -1) {   // 2.8.33: mikser 0|1 — окно «Микшер A|B» (шторка деки во всё окно)

    /** Что пульт делает — окно (DjOkno) или подделка в тестах. */
    interface Deystviya {
        /** Плееру muzyka: vkl, stop, sled, pred, pleylist ИМЯ, vse. */
        fun komanda(k: String, a: String = "")
        /** 2.8.28: ▶/⏸ фоновой музыки — окно помнит нажатое, пока плеер не подтвердит (PleerPult.pusk). */
        fun muzykaPusk(igraet: Boolean) { komanda(if (igraet) "stop" else "vkl") }
        /** 2.8.28 «РЕЖИМ» и схемы: obhod (переключить), zagruzit N, sohranit N, vernut. */
        fun shema(k: String, n: Int = 0) {}
        /** 2.8.29: готовую запись — на деку и играть; «АВТО НА ДЕКУ» вкл/выкл. */
        fun zapisNaDeku() {}
        fun avtoNaDeku(da: Boolean) {}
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
        /** Дека [n] (0 — A, 1 — B): pusk, cue, uho (v 1|0), poz (доля 0…1), temp (−1…1 → ± диапазон деки), kanal (0…1). */
        fun deka(n: Int, k: String, v: Float = 0f)
        /** Кроссфейдер −1 (A) … 1 (B). */
        fun kross(v: Float)
        /** 2.8.24: «АВТО» — музыка и деки уступают громкой игре (IgraMiks). */
        fun igraAvto(da: Boolean) {}
        /** 2.8.26: пэд [n] держат дольше секунды — запись с микрофона ([da] false — отпустили). */
        fun padZapis(n: Int, da: Boolean) {}
        /** 2.8.26: деке [n] — петли, метки, гейн, полосы, эффект (Fon.dekaDop: те же ключи, что /deki). [tiho] — без строки внизу. */
        fun dekaDop(n: Int, q: Map<String, String>, tiho: Boolean = false) {}
        /** Открыть список треков для деки [n] (окно положит [treki] и откроет). */
        fun spisok(n: Int)
        /** Трек — на деку [n]; n ≥ [SPISOK_STUDIYA] — звук в строку студии n − 10. */
        fun zagruzit(n: Int, t: Trek)
        /** 2.8.22 студия: pusk, bpm (a — на сколько), uzor (a), tsep (v), stupen (a), lad, sving (v), ochistit, kopiya (a — куда),
         *  grom (v 0…100), kletka (a строка, b шаг, v 0|1|2), vykl (a, v), proba (a), sobrat. */
        fun studiya(k: String, a: Int = 0, b: Int = 0, v: Int = 0)
        /** Открыть список звуков для строки [r] (окно положит [treki] — звуки). */
        fun spisokZvukov(r: Int)
        /** 2.8.33: открыть окно «Микшер A|B» рядом с пультом; false — не вышло (тогда — шторка в пульте, как раньше). */
        fun mikserOkno(n: Int): Boolean = false
        /** 2.8.32 дирижёр: те же ключи, что /dirizher (igraj, list, perehod, vid, taktov, kvant, scena, stop, filtr, v, otmena). */
        fun dirizher(q: Map<String, String>) {}
        /** 2.8.35: открыть окно «Плюс · Трек». */
        fun trekOkno() {}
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
     *  фейдера. RUCHKA и GORIZ — −1…1 (середина 0), RUCHKA0 — 0…1. [shN] — в шторке микшера деки 0|1 (2.8.27; ручки шторки —
     *  те же id, что на FX и в центре: одно значение, одна команда). */
    class El(val id: String, val tip: Tip, val nadpis: String, val sx: Float, val sy: Float, val sw: Float, val sh: Float,
             val str: String = MIKS, val maks: Float = MAKS_GROMKOST, val shN: Int = -1) {
        val r = Pr()
    }

    val elementy: List<El> = listOf(
        // верх: плейлист ‹ › и звук клавиш (2.8.28: на МИКШЕРЕ и в СТУДИИ; на ДЕКАХ и FX там — кнопки дек)
        El("pl_pred", Tip.KNOPKA, "‹", 1196f, 28f, 88f, 88f, VERH_PLEER),
        El("pl_sled", Tip.KNOPKA, "›", 1480f, 28f, 88f, 88f, VERH_PLEER),
        El("tik", Tip.PEREKL, "ЩЕЛЧОК", 1004f, 36f, 168f, 72f, VERH_PLEER),
        // 2.8.28 (Александр 05.12: «микшеры закрывают play и паузу», «во вкладке FX нет доступа к декам — ни к плею, ни к
        // следующему, приходится переключать вкладки»): ▶/⏸, CUE и ТРЕК обеих дек — вверху на ДЕКАХ и FX, всегда видны
        El("vpusk_a", Tip.KNOPKA, "▶", 812f, 28f, 88f, 88f, VERH_DEKI),
        El("vcue_a", Tip.KNOPKA, "CUE", 910f, 36f, 92f, 72f, VERH_DEKI),
        El("vtrek_a", Tip.KNOPKA, "ТРЕК", 1012f, 36f, 112f, 72f, VERH_DEKI),
        El("vpusk_b", Tip.KNOPKA, "▶", 1226f, 28f, 88f, 88f, VERH_DEKI),
        El("vcue_b", Tip.KNOPKA, "CUE", 1324f, 36f, 92f, 72f, VERH_DEKI),
        El("vtrek_b", Tip.KNOPKA, "ТРЕК", 1426f, 36f, 112f, 72f, VERH_DEKI),
        El("tab_miks", Tip.VKLADKA, "МИКШЕР", 228f, 36f, 112f, 72f, ""),
        El("tab_deki", Tip.VKLADKA, "ДЕКИ", 344f, 36f, 80f, 72f, ""),
        El("tab_fx", Tip.VKLADKA, "FX", 428f, 36f, 72f, 72f, ""),          // 2.8.26: петли, метки, гейн, полосы, эффекты дек
        El("tab_studiya", Tip.VKLADKA, "СТУДИЯ", 504f, 36f, 104f, 72f, ""),
        El("tab_dir", Tip.VKLADKA, "ДИРИЖЁР", 612f, 36f, 136f, 72f, ""),     // 2.8.32: три студии из клипов и сцены
        El("tab_napev", Tip.VKLADKA, "НАПЕВ", 116f, 36f, 104f, 72f, ""),     // 2.8.35: голос в ноты (место слова «ПУЛЬТ»)
        // 2.8.28 (Александр 08–09.12): «РЕЖИМ» — все эффекты выкл/вкл (ручки на местах) и схемы эффектов 1–6 — ряд под
        // вкладками на МИКШЕРЕ и FX (там, где раньше был спектр; на ДЕКАХ спектр остался)
        El("rezhim", Tip.KNOPKA, "ЭФФЕКТЫ", 40f, 124f, 250f, 72f, RYAD_FX),
        *Array(SHEM) { El("sh${it + 1}", Tip.KNOPKA, "${it + 1}", 420f + it * 92f, 124f, 84f, 72f, RYAD_FX) },
        El("sh_sohr", Tip.KNOPKA, "СОХРАНИТЬ В…", 990f, 124f, 200f, 72f, RYAD_FX),
        El("sh_vernut", Tip.KNOPKA, "ВЕРНУТЬ СХЕМУ", 1200f, 124f, 170f, 72f, RYAD_FX),
        // 2.8.29 (Александр 09.12: «всего мне надо 4 деки»): окно показывает пару — A·B или C·D; кнопка — другая пара
        El("para", Tip.KNOPKA, "ДЕКИ C·D", 1380f, 124f, 188f, 72f, VERH_DEKI),
        // 2.8.29 (Александр 08.12: «запись — сразу на вторую деку… автоматом; кнопкой, чтобы включить и выключить»)
        El("na_deku", Tip.KNOPKA, "▶ ЗАПИСЬ НА ДЕКУ", 40f, 124f, 330f, 72f, DEKI),
        El("avto_deka", Tip.KNOPKA, "АВТО НА ДЕКУ", 380f, 124f, 260f, 72f, DEKI),
        // транспорт и голос
        El("pred", Tip.KNOPKA, "⏮", 40f, 236f, 112f, 112f),
        El("pusk", Tip.KNOPKA, "⏯", 168f, 220f, 144f, 144f),
        El("sled", Tip.KNOPKA, "⏭", 328f, 236f, 112f, 112f),
        // 2.8.24: полоска трека фоновой музыки (тяни — перемотка) и скорость «− 1× +»
        El("muz_poz", Tip.POLOSA, "", 40f, 376f, 400f, 72f),
        // 2.8.26: скорость — плавно ползунком (0,5–2×; у 1× — щелчок), не кнопками; «ПО КРУГУ» — тот же трек снова
        El("skor", Tip.GORIZ, "СКОРОСТЬ", 40f, 460f, 400f, 72f),
        El("tishe", Tip.DERZHAT, "ТИШЕ", 40f, 548f, 168f, 104f),
        El("muz_krug", Tip.PEREKL, "ПО КРУГУ", 216f, 548f, 80f, 104f),
        El("zapis", Tip.KNOPKA, "ЗАПИСЬ", 304f, 548f, 136f, 104f),
        El("duck", Tip.RUCHKA0, "ПОД ГОЛОС", 56f, 664f, 136f, 136f),
        El("sbros", Tip.KNOPKA, "СБРОС ЗВУКА", 224f, 664f, 216f, 72f),
        El("golos", Tip.PEREKL, "ГОЛОС В ЗАПИСЬ", 224f, 744f, 216f, 72f),
        // звук: фильтр, эхо, три полосы и «убрать»
        El("filtr", Tip.RUCHKA, "ФИЛЬТР", 488f, 214f, 250f, 250f),
        El("eho", Tip.RUCHKA0, "ЭХО", 800f, 214f, 150f, 150f),
        // 2.8.26: чьи полосы и фильтр крутят ручки этой карточки — всего микса, деки A или деки B
        El("eq_cel", Tip.KNOPKA, "ВСЁ", 790f, 418f, 170f, 80f),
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
    ) + studiyaEl() + fxEl(0, 24f) + fxEl(1, 816f) + shtorkaEl(0, 24f) + shtorkaEl(1, 960f)

    /**
     * 2.8.27 шторка «МИКШЕР» деки [n] на вкладке «ДЕКИ» (Александр 02.12: «во вкладке деки нету прямого доступа к микшерам
     * каждой деки — шторка вбок: A влево, B вправо, открывалась-закрывалась»). Ложится на карточку деки (x0…x0+616):
     * громкость канала (у края к центру), ГЕЙН, НИЗ, СЕРЕДИНА, ВЕРХ, ФИЛЬТР, три «УБРАТЬ», эффект (6 видов), СИЛА, ВКЛ; ✕ — закрыть.
     */
    private fun shtorkaEl(n: Int, x0: Float): List<El> {
        val s = if (n == 0) "a" else "b"
        val kx = if (n == 0) x0 + 16f else x0 + 112f                 // ручки; фейдер — у центра пульта
        val l = ArrayList<El>()
        l += El("zakr_$s", Tip.KNOPKA, "✕", if (n == 0) x0 + 528f else x0 + 16f, 212f, 72f, 72f, DEKI, shN = n)
        l += El("kanal_$s", Tip.FADER, "ГРОМК.", if (n == 0) x0 + 512f else x0 + 16f, 296f, 88f, 440f, DEKI, 1f, shN = n)
        for ((i, k) in listOf("gain" to "ГЕЙН", "nizkie" to "НИЗ", "srednie" to "СЕРЕДИНА", "vysokie" to "ВЕРХ", "filtr" to "ФИЛЬТР").withIndex())
            l += El("${k.first}_$s", Tip.RUCHKA, k.second, kx + i * 100f, 296f, 88f, 88f, DEKI, shN = n)
        for (i in 0..2) l += El("ubrat${i}_$s", Tip.PEREKL, "УБРАТЬ", kx + 100f + i * 100f, 428f, 88f, 72f, DEKI, shN = n)
        l += El("storona_$s", Tip.KNOPKA, "КРОСС", kx, 428f, 88f, 72f, DEKI, shN = n)        // 2.8.29: сторона кроссфейдера
        for (i in 1..6) l += El("fx${i}_$s", Tip.KNOPKA, DekaFx.IMENA[i], kx + ((i - 1) % 3) * 166f, 520f + ((i - 1) / 3) * 82f, 156f, 72f, DEKI, shN = n)
        l += El("fx_sila_$s", Tip.RUCHKA0, "СИЛА", kx, 690f, 80f, 80f, DEKI, shN = n)
        l += El("fx_vkl_$s", Tip.PEREKL, "ЭФФЕКТ", kx + 120f, 694f, 220f, 72f, DEKI, shN = n)
        return l
    }

    /**
     * 2.8.26 вкладка «FX» — деке [n] с левым краем [x0] (ширина 760): гейн, три полосы, фильтр; ПО КРУГУ, петля ½ ×2, РОЛЛ;
     * метки 1–4, ТОРМОЗ; эффект (6 видов), сила, доля ‹ ›, вкл.
     */
    private fun fxEl(n: Int, x0: Float): List<El> {
        val s = if (n == 0) "a" else "b"
        val l = ArrayList<El>()
        for ((i, k) in listOf("gain" to "ГЕЙН", "nizkie" to "НИЗ", "srednie" to "СЕРЕДИНА", "vysokie" to "ВЕРХ", "filtr" to "ФИЛЬТР").withIndex())
            l += El("${k.first}_$s", Tip.RUCHKA, k.second, x0 + 28f + i * 148f, 206f, 120f, 120f, FX)
        for ((i, k) in listOf("povtor" to "ПО КРУГУ", "vhod" to "IN", "vyhod" to "OUT", "petlya" to "ПЕТЛЯ", "pmen" to "½", "pbol" to "×2",
                "roll" to "РОЛЛ").withIndex())
            l += El("${k.first}_$s", if (k.first == "roll") Tip.DERZHAT else if (k.first == "povtor" || k.first == "petlya") Tip.PEREKL else Tip.KNOPKA,
                k.second, x0 + 16f + i * 107f, 376f, 98f, 76f, FX)
        for (i in 0..3) l += El("metka${i}_$s", Tip.KNOPKA, "${i + 1}", x0 + 16f + i * 123f, 464f, 113f, 76f, FX)
        l += El("tormoz_$s", Tip.KNOPKA, "ТОРМОЗ", x0 + 16f + 4 * 123f, 464f, 113f, 76f, FX)
        l += El("sempl_$s", Tip.KNOPKA, "→ ПЭД", x0 + 16f + 5 * 123f, 464f, 113f, 76f, FX)        // сэмпл деки в пэд
        for (i in 1..6) l += El("fx${i}_$s", Tip.KNOPKA, DekaFx.IMENA[i], x0 + 16f + (i - 1) * 123f, 552f, 113f, 76f, FX)
        l += El("fx_sila_$s", Tip.RUCHKA0, "СИЛА", x0 + 28f, 650f, 120f, 120f, FX)
        l += El("fdol_m_$s", Tip.KNOPKA, "‹", x0 + 176f, 668f, 80f, 80f, FX)
        l += El("fdol_p_$s", Tip.KNOPKA, "›", x0 + 384f, 668f, 80f, 80f, FX)
        l += El("fx_vkl_$s", Tip.PEREKL, "ЭФФЕКТ", x0 + 484f, 668f, 260f, 80f, FX)
        return l
    }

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
        // 2.8.32 ДИРИЖЁР: ряд на студию — её имя (касание — стоп), 4 листа (касание — играть с кванта), «переход сюда»,
        // фильтр студии; справа — квант, вид и длина перехода, отмена, стоп всё; внизу — сцены 1–8 (их задаёт план)
        for (st in 0 until Dirizher.STUDIJ) {
            val y0 = DZ_Y0 + st * DZ_SHAG
            l += El("dz_s$st", Tip.KNOPKA, "S${st + 1}", 24f, y0, 150f, 184f, DIRIZHER)
            for (li in 0 until Dirizher.LISTOV) l += El("dz_l$st$li", Tip.KNOPKA, "", 186f + li * 246f, y0, 236f, 104f, DIRIZHER)
            l += El("dz_p$st", Tip.KNOPKA, "ПЕРЕХОД → S${st + 1}", 1176f, y0, 200f, 184f, DIRIZHER)
            l += El("dz_f$st", Tip.GORIZ, "ФИЛЬТР S${st + 1}", 186f, y0 + 112f, 978f, 72f, DIRIZHER)
        }
        l += El("dz_kvant", Tip.KNOPKA, "", 1392f, 132f, 184f, 80f, DIRIZHER)
        l += El("dz_vid", Tip.KNOPKA, "", 1392f, 222f, 184f, 80f, DIRIZHER)
        l += El("dz_taktov", Tip.KNOPKA, "", 1392f, 312f, 184f, 80f, DIRIZHER)
        l += El("dz_otmena", Tip.KNOPKA, "ОТМЕНА", 1392f, 402f, 184f, 80f, DIRIZHER)
        l += El("dz_stop", Tip.KNOPKA, "СТОП ВСЁ", 1392f, 492f, 184f, 96f, DIRIZHER)
        for (n in 1..8) l += El("dz_sc$n", Tip.KNOPKA, "СЦЕНА $n", 24f + (n - 1) * 170f, 724f, 160f, 80f, DIRIZHER)
        // 2.8.35 НАПЕВ: что петь, чем играть, сколько тактов, куда, музыка; справа — большая «ЗАПИСЬ»; под ними — итог дубля
        for ((i, t) in listOf("МЕЛОДИЯ", "РИТМ", "ИДЕЯ").withIndex()) l += El("np_r$i", Tip.KNOPKA, t, 40f + i * 262f, 140f, 250f, 110f, NAPEV)
        for (i in 0 until 6) l += El("np_i$i", Tip.KNOPKA, "", 40f + i * 178f, 280f, 168f, 96f, NAPEV)
        l += El("np_iesche", Tip.KNOPKA, "ЕЩЁ…", 1108f, 280f, 120f, 96f, NAPEV)
        for ((i, t) in listOf(1, 2, 4, 8).withIndex()) l += El("np_t$t", Tip.KNOPKA, if (t == 1) "1 ТАКТ" else "$t ТАКТА".replace("8 ТАКТА", "8 ТАКТОВ"), 40f + i * 136f, 406f, 126f, 84f, NAPEV)
        l += El("np_kuda", Tip.KNOPKA, "", 600f, 406f, 300f, 84f, NAPEV)
        l += El("np_muz", Tip.KNOPKA, "", 912f, 406f, 316f, 84f, NAPEV)
        l += El("np_zap", Tip.KNOPKA, "", 1252f, 140f, 324f, 350f, NAPEV)
        l += El("np_eshche", Tip.KNOPKA, "ЕЩЁ РАЗ", 40f, 640f, 300f, 96f, NAPEV)
        l += El("np_ok", Tip.KNOPKA, "ОСТАВИТЬ", 352f, 640f, 300f, 96f, NAPEV)
        l += El("np_panel", Tip.KNOPKA, "ОТКРЫТЬ ПАНЕЛЬ ТРЕКА", 664f, 640f, 400f, 96f, NAPEV)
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
            El("temp_$s", Tip.GORIZ, "ТЕМП", x0 + 16f, 584f, 344f, 92f, DEKI),
            El("klyuch_$s", Tip.PEREKL, "KEY", x0 + 372f, 594f, 116f, 72f, DEKI),          // 2.8.26: темп без смены высоты
            El("diap_$s", Tip.KNOPKA, "±8 %", x0 + 500f, 594f, 100f, 72f, DEKI),           // 2.8.26: диапазон темпа 8/16/50 %
            // 2.8.24 (Александр 02.12: «нужна кнопка, которая бы могла сводить звук»): темп и доля — под другую деку;
            // переход — кроссфейдер сам к этой деке за 8 с (сведя доли), другая — стоп
            // 2.8.27: «МИКШЕР» — шторка у своего края: у A слева, у B справа
            El("svesti_$s", Tip.KNOPKA, "СВЕСТИ", x0 + (if (n == 0) 212f else 16f), 704f, 180f, 88f, DEKI),
            El("perehod_$s", Tip.KNOPKA, "ПЕРЕХОД СЮДА", x0 + (if (n == 0) 400f else 204f), 704f, 200f, 88f, DEKI),
            El("mikser_$s", Tip.KNOPKA, if (n == 0) "◀ МИКШЕР" else "МИКШЕР ▶", x0 + (if (n == 0) 16f else 412f), 704f, 188f, 88f, DEKI),
        )
    }
    private val poId = elementy.filter { it.shN >= 0 }.associateBy { it.id } + elementy.filter { it.shN < 0 }.associateBy { it.id }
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
        if (mikser >= 0) {                                                  // 2.8.33: окно микшера — шторка деки во всё окно
            masshtab = min(w / SHT_W, h / SHT_H)
            sdvigX = (w - SHT_W * masshtab) / 2 - shtorkaX(mikser) * masshtab; sdvigY = (h - SHT_H * masshtab) / 2 - SHT_Y * masshtab
        } else {
            masshtab = min(w / SHIR, h / VYS)
            sdvigX = (w - SHIR * masshtab) / 2; sdvigY = (h - VYS * masshtab) / 2
        }
        for (e in elementy) { e.r.x = sdvigX + e.sx * masshtab; e.r.y = sdvigY + e.sy * masshtab; e.r.w = e.sw * masshtab; e.r.h = e.sh * masshtab }
    }

    /** Точка сетки → окно (для рисунка). */
    fun x(sx: Float) = sdvigX + sx * masshtab
    fun y(sy: Float) = sdvigY + sy * masshtab

    /** Какая страница: MIKS или DEKI. */
    @Volatile var stranica = MIKS

    /** 2.8.27 шторки микшера дек: открыта ли (цель) и насколько выехала 0…1 (окно ведёт за [SHTORKA_MS]). */
    val shtorka = BooleanArray(2)
    val shtorkaDolya = FloatArray(2)
    private var shtorkaT = 0L

    fun shtorkaOtkryt(n: Int, da: Boolean) { if (n in 0..1) shtorka[n] = da }

    /** Чья карточка деки под элементом страницы «ДЕКИ» (0 — A, 1 — B, −1 — середина). */
    private fun podShtorkoj(e: El): Int = when {
        e.str != DEKI || e.shN >= 0 -> -1
        e.sx + e.sw <= 652f -> 0
        e.sx >= 948f -> 1
        else -> -1
    }

    /** Видно ли (рисовать) элемент на этой странице: под выехавшей до конца шторкой карточки деки не видно. */
    /** На этой ли вкладке элемент: "" — на всех, "a+b" — на нескольких (2.8.28). */
    fun naStranice(e: El) = e.str.isEmpty() || e.str == stranica || ('+' in e.str && stranica in e.str.split('+'))

    fun vidno(e: El): Boolean {
        if (mikser >= 0) return e.shN == mikser && !e.id.startsWith("zakr_")  // 2.8.33: окно микшера — только его шторка
        if (!naStranice(e)) return false
        if (e.id == "na_deku" && zapisZhdyot.isEmpty()) return false          // 2.8.29: только когда запись ждёт
        if (e.shN >= 0) return shtorkaDolya[e.shN] > 0f
        val n = podShtorkoj(e)
        return n < 0 || shtorkaDolya[n] < 1f
    }

    /** Можно ли тронуть: шторка — только выехавшая до конца, карточка под шторкой (и едущей) — нет. */
    fun aktivno(e: El): Boolean {
        if (!vidno(e)) return false
        if (mikser >= 0) return true
        if (e.shN >= 0) return shtorkaDolya[e.shN] >= 1f
        val n = podShtorkoj(e)
        return n < 0 || (shtorkaDolya[n] <= 0f && !shtorka[n])
    }

    /** Элемент под точкой (ручки и фейдеры — с запасом вокруг: палец не обязан попасть в рисунок). */
    fun pod(px: Float, py: Float): El? = elementy.firstOrNull { aktivno(it) && it.r.v(px, py) } ?: elementy.firstOrNull { e -> aktivno(e) &&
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
                            e.id == "muz_krug" -> { tik(); d.komanda("povtor", if (v > 0.5f) "1" else "0") }
                            e.id.startsWith("povtor_") -> { tik(); d.dekaDop(nomer(e), mapOf("povtor" to if (v > 0.5f) "1" else "0")) }
                            e.id.startsWith("petlya_") -> { tik(); d.dekaDop(nomer(e), mapOf("petlya" to if (v > 0.5f) DekaFx.dolyaStr(deki[nomer(e)].petlyaDoli) else "0")) }
                            e.id.startsWith("fx_vkl_") -> { tik(); d.dekaDop(nomer(e), mapOf("fx_vkl" to if (v > 0.5f) "1" else "0")) }
                            e.id.startsWith("klyuch_") -> { tik(); d.dekaDop(nomer(e), mapOf("klyuch" to if (v > 0.5f) "1" else "0")) }
                            e.id.startsWith("ubrat") -> { tik(); d.dekaDop(nomer(e), mapOf("ubrat" to "nsv"[e.id[5] - '0'].toString(), "da" to if (v > 0.5f) "1" else "0")) }
                            e.id == "tsep" -> { tik(); st.tsep = v > 0.5f; d.studiya("tsep", v = v.toInt()) }
                            e.id == "sving" -> { tik(); d.studiya("sving", v = if (v > 0.5f) SVING_VKL else 50) }
                            e.id.startsWith("mt") -> { tik(); val r = e.id.last() - '0'; st.vykl[r] = v > 0.5f; d.studiya("vykl", r, 0, v.toInt()) }
                            else -> { tik(); d.kill(e.id.last() - '0', v > 0.5f) }
                        }
                    }
                    Tip.VKLADKA -> { if (stranica != e.str2()) { tik(); stranica = e.str2() } }
                    Tip.POLOSA -> if (e.id == "muz_poz") { if (muzDlit > 0f) muzPozTyanu = ((px - e.r.x) / e.r.w).coerceIn(0f, 1f) }
                        else d.deka(nomer(e), "poz", ((px - e.r.x) / e.r.w).coerceIn(0f, 1f))
                    Tip.PAD -> { tik(); d.pad(e.id.last() - '0'); padDerzh = e.id.last() - '0'; padDerzhOt = t }   // держишь — запись
                    Tip.DERZHAT -> if (e.id.startsWith("bpm_")) { tik(); bpmShag(e.id); povtorOt = t + POVTOR_POSLE_MS }
                        else if (e.id.startsWith("roll_")) { tik(); d.dekaDop(nomer(e), mapOf("roll" to DekaFx.dolyaStr(deki[nomer(e)].fxDolya.coerceAtMost(1.0))), true) }
                        else { tik(); d.derzhat(e.id, true) }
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
                    Tip.PAD -> { if (padPishet >= 0) { d.padZapis(padPishet, false); padPishet = -1 }; padDerzh = -1 }
                    Tip.DERZHAT -> if (paltsy.values.none { it.el === e } && !e.id.startsWith("bpm_")) {
                        if (e.id.startsWith("roll_")) d.dekaDop(nomer(e), mapOf("roll" to "0"), true) else d.derzhat(e.id, false)
                    }
                    Tip.FADER -> if (!e.id.startsWith("kanal_")) d.gromkost(e.id, znach[e.id] ?: 1f, true)
                    Tip.GORIZ -> if (e.id == "skor" && skorTyanu) {                          // 2.8.26: отпустил — скорость плееру
                        skorTyanu = false; tik(); d.komanda("skorost", "%.2f".format(java.util.Locale.ROOT, muzSkorost))
                    }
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
        val v1 = if (dvuh && abs(v) < SHCHELCHOK) 0f else v                     // у середины — щелчок в 0
        if (v1 == znach[e.id]) return
        znach[e.id] = v1
        when {
            e.id == "st_grom" -> d.studiya("grom", v = ((v1 + 1f) / 2f * 100f).toInt())
            e.id.startsWith("dz_f") -> d.dirizher(mapOf("filtr" to "S${e.id.last() - '0' + 1}", "v" to "%.2f".format(java.util.Locale.ROOT, v1)))
            e.id == "kross" -> d.kross(v1)
            e.id.startsWith("temp_") -> d.deka(nomer(e), "temp", v1)
            e.id == "skor" -> { muzSkorost = skorIz(v1); skorTyanu = true }               // 2.8.26: отпустил — скорость
            e.id.startsWith("gain_") -> d.dekaDop(nomer(e), mapOf("gain" to "%.1f".format(java.util.Locale.ROOT, gainIz(v1))), true)
            e.id.startsWith("fx_sila_") -> d.dekaDop(nomer(e), mapOf("fx_sila" to "%.2f".format(java.util.Locale.ROOT, v1)), true)
            (e.str == FX || e.shN >= 0) && (e.id.startsWith("nizkie_") || e.id.startsWith("srednie_") || e.id.startsWith("vysokie_") || e.id.startsWith("filtr_")) ->
                d.dekaDop(nomer(e), mapOf(e.id.substringBefore('_') to "%.2f".format(java.util.Locale.ROOT, v1)), true)
            else -> d.ruchka(e.id, v1)
        }
    }

    private fun nomer(e: El) = if (e.id.endsWith("_b")) 1 else 0
    private fun El.str2() = when (id) { "tab_deki" -> DEKI; "tab_fx" -> FX; "tab_studiya" -> STUDIYA; "tab_dir" -> DIRIZHER; "tab_napev" -> NAPEV; else -> MIKS }

    // ---- 2.8.35 напев ----
    /** Напев — общий (окно пульта ставит); на столе — свой. */
    @Volatile var napev: Napev = Napev()
    @Volatile var napevStr = 0                                                     // страница инструментов (0|1)
    private fun npNazhat(id: String): Boolean {
        if (!id.startsWith("np_")) return false
        val n = napev
        when {
            id.length == 5 && id.startsWith("np_r") -> if (!n.zanyat) n.rezhim = id[4] - '0'
            id.length == 5 && id.startsWith("np_i") -> if (!n.zanyat) n.instr = Napev.INSTR[napevStr * 6 + (id[4] - '0')].first
            id == "np_iesche" -> napevStr = 1 - napevStr
            id.startsWith("np_t") -> if (!n.zanyat) n.taktov = id.removePrefix("np_t").toIntOrNull() ?: 4
            id == "np_kuda" -> n.naGolovku = !n.naGolovku
            id == "np_muz" -> n.muzykaTishe = !n.muzykaTishe
            id == "np_zap" -> if (n.sost == Napev.Sost.OTSCHET || n.sost == Napev.Sost.ZAPIS) n.hvatit() else if (!n.zanyat) n.start()
            id == "np_eshche" -> if (n.sost == Napev.Sost.ITOG || n.sost == Napev.Sost.OSHIBKA) n.eshcheRaz()
            id == "np_ok" -> n.ostavit()
            id == "np_panel" -> d.trekOkno()
        }
        return true
    }

    // ---- 2.8.32 дирижёр ----
    private fun dzKv() = when (dz.kvant) { 0 -> "srazu"; 4 -> "fraza"; 8 -> "8"; else -> "takt" }
    private fun dzNazhat(id: String): Boolean {
        if (!id.startsWith("dz_")) return false
        val st = id.getOrNull(4)?.let { it - '0' } ?: -1
        when {
            id.startsWith("dz_sc") -> { val n = id.removePrefix("dz_sc").toIntOrNull() ?: return true
                if (dz.sceny.getOrElse(n) { false }) d.dirizher(mapOf("scena" to "$n", "kvant" to dzKv())) else soobshchit("Сцены $n нет — сцены задаёт план Плюса («dirizher plan»).") }
            id.length == 5 && id.startsWith("dz_s") -> if (dz.igraet[st] >= 0) d.dirizher(mapOf("stop" to "S${st + 1}", "kvant" to dzKv()))
            id.length == 6 && id.startsWith("dz_l") -> { val li = id[5] - '0'
                if (dz.imena[st][li].isEmpty()) soobshchit("Лист ${li + 1} студии S${st + 1} пуст — листы кладёт Плюс («dirizher polozhi»).")
                else d.dirizher(mapOf("igraj" to "S${st + 1}", "list" to "${li + 1}", "kvant" to dzKv())) }
            id.length == 5 && id.startsWith("dz_p") -> d.dirizher(mapOf("perehod" to "S${st + 1}", "vid" to Dirizher.VIDY[dz.vid], "taktov" to "${dz.taktovP}", "kvant" to dzKv()))
            id == "dz_kvant" -> dz.kvant = when (dz.kvant) { 1 -> 4; 4 -> 8; 8 -> 0; else -> 1 }
            id == "dz_vid" -> dz.vid = (dz.vid + 1) % Dirizher.VIDY.size
            id == "dz_taktov" -> dz.taktovP = when (dz.taktovP) { 1 -> 2; 2 -> 4; 4 -> 8; else -> 1 }
            id == "dz_otmena" -> d.dirizher(mapOf("otmena" to "1"))
            id == "dz_stop" -> d.dirizher(mapOf("stop" to "vse", "kvant" to dzKv()))
        }
        return true
    }

    /** Дирижёр — что прислал мост (окно обновляет); квант, вид и длина перехода — выбор пальцем, живут в окне. */
    class DirizherVid {
        @Volatile var bpm = 120.0
        @Volatile var takt = 0L
        val igraet = IntArray(Dirizher.STUDIJ) { -1 }
        val imena = Array(Dirizher.STUDIJ) { Array(Dirizher.LISTOV) { "" } }
        val taktov = Array(Dirizher.STUDIJ) { IntArray(Dirizher.LISTOV) }
        val sceny = BooleanArray(9)
        @Volatile var ozhidaet = ""
        @Volatile var plan = ""
        @Volatile var kvant = 1
        @Volatile var vid = 0
        @Volatile var taktovP = 4
    }
    val dz = DirizherVid()

    private fun nazhat(id: String) {
        if (dzNazhat(id) || npNazhat(id)) return
        when (id) {
            "pusk" -> d.muzykaPusk(igraet)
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
            "pusk_a", "pusk_b", "vpusk_a", "vpusk_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "pusk")
            "cue_a", "cue_b", "vcue_a", "vcue_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "cue")
            "diap_a", "diap_b" -> { val n = if (id.endsWith("b")) 1 else 0; val nov = when (deki[n].diapazon) { 8 -> 16; 16 -> 50; 50 -> 200; else -> 8 }   // 2.8.31: и ±200 %
                d.dekaDop(n, mapOf("diapazon" to nov.toString())) }
            "pmen_a", "pmen_b" -> d.dekaDop(if (id.endsWith("b")) 1 else 0, mapOf("petlya_x" to "0.5"))
            "vhod_a", "vhod_b" -> d.dekaDop(if (id.endsWith("b")) 1 else 0, mapOf("vhod" to "1"))
            "vyhod_a", "vyhod_b" -> d.dekaDop(if (id.endsWith("b")) 1 else 0, mapOf("vyhod" to "1"))
            "sempl_a", "sempl_b" -> { val n = if (id.endsWith("b")) 1 else 0; semplKuda = semplKuda % 7 + 1
                d.dekaDop(n, mapOf("sempl" to semplKuda.toString(), "doli" to DekaFx.dolyaStr(deki[n].fxDolya))) }
            "eq_cel" -> eqCel = when (eqCel) { -1 -> 0; 0 -> 1; else -> -1 }                      // ВСЁ → A → B
            "rezhim" -> d.shema("obhod")                                                           // 2.8.28
            "para" -> { para = 1 - para; spisokDlya = -1 }
            "na_deku" -> d.zapisNaDeku()                                                           // 2.8.29
            "avto_deka" -> d.avtoNaDeku(!avtoNaDeku)                                           // 2.8.29: A·B ⇄ C·D
            "storona_a", "storona_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "storona")
            "sh_sohr" -> sohranyayu = !sohranyayu
            "sh_vernut" -> { sohranyayu = false; d.shema("vernut") }
            "sh1", "sh2", "sh3", "sh4", "sh5", "sh6" -> {
                val n = id.last() - '0'
                if (sohranyayu) { sohranyayu = false; d.shema("sohranit", n) } else d.shema("zagruzit", n)
            }
            "pbol_a", "pbol_b" -> d.dekaDop(if (id.endsWith("b")) 1 else 0, mapOf("petlya_x" to "2"))
            "tormoz_a", "tormoz_b" -> d.dekaDop(if (id.endsWith("b")) 1 else 0, mapOf("tormoz" to "1"))
            "fdol_m_a", "fdol_m_b", "fdol_p_a", "fdol_p_b" -> {
                val n = if (id.endsWith("b")) 1 else 0
                val i = DekaFx.DOLI.indexOfFirst { kotlin.math.abs(it - deki[n].fxDolya) < 1e-6 }.let { if (it < 0) 2 else it }
                val j = (i + if (id.startsWith("fdol_p")) 1 else -1).coerceIn(0, DekaFx.DOLI.size - 1)
                deki[n].fxDolya = DekaFx.DOLI[j]
                d.dekaDop(n, mapOf("fx_dolya" to DekaFx.dolyaStr(DekaFx.DOLI[j]), "petlya" to if (deki[n].petlyaDoli > 0 && (znach["petlya_" + (if (n == 0) "a" else "b")] ?: 0f) > 0.5f) DekaFx.dolyaStr(DekaFx.DOLI[j]) else "").filterValues { it.isNotEmpty() })
                deki[n].petlyaDoli = DekaFx.DOLI[j]
            }
            "mikser_a", "mikser_b" -> { val n = if (id.endsWith("b")) 1 else 0          // 2.8.33: окно рядом; не вышло — шторка
                if (!d.mikserOkno(n)) shtorkaOtkryt(n, true) }
            "zakr_a", "zakr_b" -> shtorkaOtkryt(if (id.endsWith("b")) 1 else 0, false)
            "svesti_a", "svesti_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "svesti")
            "perehod_a", "perehod_b" -> d.deka(if (id.endsWith("b")) 1 else 0, "perehod")
            "trek_a", "trek_b", "vtrek_a", "vtrek_b" -> { val n = if (id.endsWith("b")) 1 else 0; spisokPapka = ""; spisokSdvig = 0f; d.spisok(n) }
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
                for (e in elementy) if (e.id != "duck" && e.str != FX && e.shN < 0 && (e.tip == Tip.RUCHKA || e.tip == Tip.RUCHKA0 || (e.tip == Tip.PEREKL && e.id.startsWith("kill")))) znach[e.id] = 0f
                d.sbros()
            }
            else -> when {
                id.startsWith("metka") -> d.dekaDop(nomer(el(id)), mapOf("metka" to (id[5] - '0' + 1).toString()))
                id.startsWith("fx") && id.length == 5 && id[2].isDigit() -> {
                    val n = nomer(el(id)); val t = id[2] - '0'
                    val tip = if (deki[n].fxTip == t) "net" else DekaFx.IMENA_ID[t]
                    deki[n].fxTip = if (tip == "net") 0 else t
                    d.dekaDop(n, mapOf("fx" to tip))
                }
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
        // 2.8.26
        @Volatile var petlyaDoli = 4.0
        val metki = BooleanArray(4)
        @Volatile var fxTip = 0
        @Volatile var fxDolya = 0.5
        @Volatile var diapazon = 8
        @Volatile var tormozit = false
        /** 2.8.29: сторона кроссфейдера: −1 — A, 1 — B, 0 — мимо. */
        @Volatile var storona = -1
        @Volatile var vhod = false
        val obzor = FloatArray(DekaZvuk.OBZOR)
    }

    /** 2.8.26: свои пэды — какие стоят, какой пишется; пэд держат с [padDerzhOt]; сэмпл — по кругу в пэды 1…7. */
    val svoiPady = BooleanArray(7)
    @Volatile var padPishet = -1
    private var padDerzh = -1
    private var padDerzhOt = 0L
    private var semplKuda = 0
    /** 2.8.26: чьи полосы на МИКШЕРЕ: −1 — всего микса, 0 — деки A, 1 — деки B. */
    @Volatile var eqCel = -1
    /** 2.8.29: готовая запись ждёт кнопки — «B · plus-miks-…» (пусто — не ждёт); «АВТО НА ДЕКУ» включено. */
    @Volatile var zapisZhdyot = ""
    @Volatile var avtoNaDeku = false
    /** 2.8.29: какая пара дек в окне: 0 — A·B, 1 — C·D (слоты окна 0/1 → деки para×2 + слот). */
    @Volatile var para = 0
    /** Буква деки в слоте [slot] окна (A/B или C/D). */
    fun bukva(slot: Int): String = "ABCD"[(para * 2 + slot).coerceIn(0, 3)].toString()
    /** 2.8.28: что общий звук пульта (МИКШЕР) меняет сейчас — словами (DjZvuk.opisanie); пусто — ничего. */
    @Volatile var obshchij = ""
    /** 2.8.28 «РЕЖИМ»: все эффекты в обходе; схемы — загруженная (0 — нет), занятые ячейки, сдвинуты ли ручки после неё. */
    @Volatile var obhod = false
    @Volatile var shemaAkt = 0
    val shemyZanyaty = BooleanArray(SHEM)
    @Volatile var shemaIzmeneno = false
    /** Нажали «СОХРАНИТЬ В…» — следующий номер сохраняет, а не загружает. */
    @Volatile var sohranyayu = false

    /** 2.8.26: тянут ползунок скорости — отпустят, тогда команда плееру. */
    @Volatile var skorTyanu = false

    /** Ползунок −1…1 → скорость 0,5…2 (степень двойки; у середины — 1). */
    fun skorIz(v: Float): Float = Math.pow(2.0, v.toDouble()).toFloat()
    fun skorV(sk: Float): Float = (Math.log(sk.coerceIn(0.5f, 2f).toDouble()) / Math.log(2.0)).toFloat()
    /** Ручка гейна −1…1 → −24…+12 дБ. */
    fun gainIz(v: Float): Float = if (v < 0) v * 24f else v * 12f
    fun gainV(db: Float): Float = if (db < 0) db / 24f else db / 12f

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
    // ---- 2.8.26 правый стик Quest ----
    // Horizon OS отдаёт стик 2D-окну как прокрутку (MotionEvent.ACTION_SCROLL: AXIS_VSCROLL / AXIS_HSCROLL), пока луч на окне:
    // наведи луч на ручку, фейдер, ползунок или волну деки — и веди стиком (вверх/вправо — больше; на волне — перемотка
    // вперёд, 2.8.28: раньше там был толчок скорости, он гас за доли секунды и на стоящей деке не делал ничего). Отпустил на полсекунды —
    // как будто отпустил палец (громкость — в файл, скорость и перемотка — плееру).
    private var stikEl: El? = null
    private var stikMs = 0L

    /** Стик под лучом в ([px], [py]): [h] — вбок, [v] — вверх/вниз. Ответ — было ли что двигать. */
    fun stik(px: Float, py: Float, h: Float, v: Float, t: Long, istochnik: Int = 0): Boolean {
        val e0 = if (spisokDlya >= 0) null else pod(px, py)
        stikZhurnal(t, istochnik, h, v, if (spisokDlya >= 0) "список" else e0?.id ?: "мимо")
        if (spisokDlya >= 0) {                                               // список треков — листать (2.8.28: не дальше конца)
            spisokSdvig = (spisokSdvig - v * STIK_SPISOK * STIK_SILA).coerceIn(0f, spisokMaks()); return true
        }
        val e = e0 ?: return false
        val z = (if (STIK_NAOBOROT) -1f else 1f) * STIK_SILA
        val os = z * (if (e.tip == Tip.GORIZ || e.tip == Tip.POLOSA) (if (abs(h) > abs(v)) h else v) else (if (abs(v) >= abs(h)) v else h))
        if (os == 0f) return false
        when (e.tip) {
            Tip.RUCHKA, Tip.RUCHKA0 -> postavit(e, stikZnach(e, os * STIK_SHAG * (if (e.tip == Tip.RUCHKA) 2f else 1f)))
            Tip.FADER -> {
                val n = ((znach[e.id] ?: 1f) + os * STIK_SHAG * e.maks).coerceIn(0f, e.maks)
                if (n == znach[e.id]) return true
                znach[e.id] = n
                if (e.id.startsWith("kanal_")) d.deka(nomer(e), "kanal", n) else d.gromkost(e.id, n, false)
            }
            Tip.GORIZ -> postavit(e, stikZnach(e, os * STIK_SHAG * 2f))
            Tip.POLOSA -> if (e.id == "muz_poz") {
                if (muzDlit <= 0f) return false
                muzPozTyanu = ((muzPozTyanu ?: (muzPoz / muzDlit).coerceAtLeast(0f)) + os * STIK_PEREMOTKA).coerceIn(0f, 1f)
            } else d.dekaDop(nomer(e), mapOf("sdvig" to "%.2f".format(java.util.Locale.ROOT, os * STIK_PEREMOTKA_S)), true)   // 2.8.28: перемотка деки (и стоящей)
            else -> return false
        }
        stikEl = e; stikMs = t
        return true
    }

    /**
     * 2.8.28 (Александр 05.12: «прокручивает до центра, потом не работает»): у ручки с нулём посередине (полосы, фильтр,
     * кроссфейдер, темп) щелчок в 0 ловил всё меньше [SHCHELCHOK] — шаг стика не нажатого до упора меньше, и ручка навсегда
     * оставалась в 0. Теперь: перешёл середину — щелчок в 0, из 0 — сразу за щелчок.
     */
    private fun stikZnach(e: El, d: Float): Float {
        val sejchas = znach[e.id] ?: 0f
        val n = sejchas + d
        if (e.tip != Tip.RUCHKA && e.tip != Tip.GORIZ) return n
        return when {
            sejchas == 0f && abs(n) < SHCHELCHOK -> Math.signum(d) * SHCHELCHOK
            sejchas != 0f && Math.signum(n) != Math.signum(sejchas) -> 0f
            else -> n
        }
    }

    /** Сколько можно пролистать список (как пальцем). */
    private fun spisokMaks() = (vidnyeTreki().size * STROKA - (SP_NIZ - SP_VERH)).coerceAtLeast(0f)

    /** Стик отпущен (полсекунды тишины) — как поднятый палец. */
    private fun stikKonec(t: Long): Boolean {
        val e = stikEl ?: return false
        if (t - stikMs < STIK_KONEC_MS) return false
        stikEl = null
        when {
            e.tip == Tip.FADER && !e.id.startsWith("kanal_") -> d.gromkost(e.id, znach[e.id] ?: 1f, true)
            e.id == "skor" && skorTyanu -> { skorTyanu = false; d.komanda("skorost", "%.2f".format(java.util.Locale.ROOT, muzSkorost)) }
            e.id == "muz_poz" -> muzPozTyanu?.let { f -> muzPozTyanu = null; if (muzDlit > 0f) { muzPoz = f * muzDlit; d.komanda("poz", (f * muzDlit).toInt().toString()) } }
        }
        return true
    }

    fun kadr(t: Long): Boolean {
        val sh = shtorkaShag(t)
        if (stikKonec(t)) return true
        if (padDerzh >= 0 && padPishet < 0 && t - padDerzhOt >= PAD_ZAPIS_MS && paltsy.values.any { it.el.tip == Tip.PAD }) {
            padPishet = padDerzh; d.padZapis(padDerzh, true); return true                         // держит пэд — пишем
        }
        val id = paltsy.values.firstOrNull { it.el.id.startsWith("bpm_") }?.el?.id ?: return sh
        if (t < povtorOt) return sh
        povtorOt = t + 120
        bpmShag(id)
        return true
    }

    /** 2.8.27: шторки едут к цели (кадры окна ~30/с; пропуск кадров — не дольше 0,1 с за раз). true — сдвинулась. */
    private fun shtorkaShag(t: Long): Boolean {
        val dt = if (shtorkaT == 0L) 33L else (t - shtorkaT).coerceIn(0L, 100L)
        shtorkaT = t
        var izm = false
        for (n in 0..1) {
            val cel = if (shtorka[n]) 1f else 0f
            val f = shtorkaDolya[n]
            if (f == cel) continue
            val shag = dt / SHTORKA_MS.toFloat()
            shtorkaDolya[n] = if (cel > f) min(cel, f + shag) else max(cel, f - shag)
            izm = true
        }
        return izm
    }

    fun shtorkaEdet() = (0..1).any { shtorkaDolya[it] != (if (shtorka[it]) 1f else 0f) }

    /** Палец на чём-то (держит ручку, ведёт по сетке, листает список). */
    fun paltsyEst() = paltsy.isNotEmpty() || setkaPaltsy.isNotEmpty() || spPalec >= 0

    /** Что-то идёт само: музыка, деки, студия, запись — окну нужен частый кадр (бегунки, волны, полосы). */
    fun zhivoe(): Boolean = igraet || zapisIdet || st.igraet || st.sobiraet || deki.any { it.igraet } || paltsyEst() || shtorkaEdet()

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
        if (stranica == DEKI) for (x in spektr) df(x, 24f)                                      // 2.8.28: спектр — на ДЕКАХ
        db(igraet); ds(trek); ds(avtor); ds(pleylist); di(pleylisty.size); db(plejerZhiv); db(mostEst)
        db(zapisIdet); dl(zapisSek); df(zapisUroven, 20f); dl(zapisSohranenMs); ds(zapisOshibka)
        if (stranica == DEKI) for (x in deki) {
            ds(x.nazvanie); db(x.igraet); df(x.dolya, 2000f); df(x.cue, 2000f); dl(x.pozMs / 1000); dl(x.dlitMs); df(x.gotovo, 100f); ds(x.oshibka)
            df(x.bpm, 10f)
            var v = 0; for (o in x.obzor) v = 31 * v + (o * 50f).toInt(); di(v)
        }
        if (stranica == DEKI) df(igraMuz, 20f)
        for (n in 0..1) { db(shtorka[n]); df(shtorkaDolya[n], 1000f) }                         // 2.8.27
        for (x in deki) {                                                                       // 2.8.27: и FX, и шторка
            df(x.petlyaDoli.toFloat(), 1000f); for (k in x.metki) db(k); di(x.fxTip); df(x.fxDolya.toFloat(), 1000f); di(x.diapazon)
            db(x.tormozit); db(x.vhod); if (stranica != DEKI) { ds(x.nazvanie); df(x.bpm, 10f) }
        }
        di(padPishet); for (x in svoiPady) db(x); di(eqCel)
        for (x in deki) { db(x.igraet); df(x.gotovo, 100f); ds(x.oshibka) }                    // 2.8.28: ▶ дек вверху и на FX
        di(para); for (x in deki) di(x.storona); ds(zapisZhdyot); db(avtoNaDeku)
        ds(obshchij); db(obhod); di(shemaAkt); for (x in shemyZanyaty) db(x); db(shemaIzmeneno); db(sohranyayu)
        if (stranica == STUDIYA) {
            val s = st
            db(s.igraet); di(s.shag); di(s.uzorIgraet); di(s.uzor); di(s.bpm); db(s.tsep); ds(s.stupen); ds(s.lad); df(s.uroven, 20f); db(s.sobiraet)
            for (r in s.setka) di(r.contentHashCode())
            for (x in s.imena) ds(x)
            for (x in s.vidy) ds(x)
            for (x in s.vykl) db(x)
            for (x in s.pustye) db(x)
        }
        if (stranica == DIRIZHER) {
            val z = dz
            df(z.bpm.toFloat(), 10f); di(z.takt.toInt()); ds(z.ozhidaet); ds(z.plan); di(z.kvant); di(z.vid); di(z.taktovP)
            for (x in z.igraet) di(x); for (r in z.imena) for (x in r) ds(x); for (x in z.sceny) db(x)
        }
        if (stranica == NAPEV) { val n = napev; di(n.sost.ordinal); ds(n.tekst); di(n.schet); di(n.rezhim); di(n.instr); di(n.taktov); db(n.naGolovku); db(n.muzykaTishe); di(napevStr); ds(n.imya) }
        ds(st.soobshchenie); ds(soobshchenieSeychas())
        df(muzPoz, 1f); df(muzDlit, 1f); df(muzSkorost, 100f); df(muzPozTyanu ?: -1f, 400f); di(spisokPleylisty.hashCode())
        return h
    }

    /** Значение от моста (ручки и громкость): не трогаем, если палец держит. */
    fun izMosta(id: String, v: Float) { if (!derzhit(id)) znach[id] = v }

    companion object {
        const val SHIR = 1600f
        /** 2.8.33: шторка деки в сетке пульта — ширина, высота, верх; лево — [shtorkaX]. */
        const val SHT_W = 616f
        const val SHT_H = 612f
        const val SHT_Y = 204f
        fun shtorkaX(n: Int) = if (n == 0) 24f else 960f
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
        const val DIRIZHER = "dirizher"
        const val NAPEV = "napev"
        /** Ряды дирижёра: верх первого и шаг. */
        const val DZ_Y0 = 132f
        const val DZ_SHAG = 196f
        const val FX = "fx"
        /** 2.8.28: элемент на нескольких вкладках — через «+». */
        const val VERH_PLEER = "$MIKS+$STUDIYA+$DIRIZHER+$NAPEV"
        const val VERH_DEKI = "$DEKI+$FX"
        /** 2.8.28: ряд «РЕЖИМ» и схем — на МИКШЕРЕ и FX. */
        const val RYAD_FX = "$MIKS+$FX"
        const val SHEM = 6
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
        /** Пэд держат дольше — запись своего звука с микрофона. */
        const val PAD_ZAPIS_MS = 1000L
        /** Шторка микшера деки выезжает за столько мс. */
        const val SHTORKA_MS = 220L
        /** Стик: шаг ручки на единицу прокрутки, перемотки (доля трека), списка (точек); «отпустил» — через столько мс. */
        const val STIK_SHAG = 0.03f
        const val STIK_PEREMOTKA = 0.01f
        const val STIK_SPISOK = 60f
        const val STIK_KONEC_MS = 500L
        /** Стик «наоборот» (если на шлеме вверх уменьшает): /dj?stik_naoborot=1, `dj stik naoborot`. */
        @Volatile var STIK_NAOBOROT = false
        /**
         * 2.8.28 (Александр 05.12: «перемотка джойстиком не работает, только если зажму триггером и потяну»): стик на волне
         * деки — перемотка, секунд на единицу прокрутки (вверх/вправо — вперёд). Своё — /dj?stik_peremotka=0.1…5.
         */
        @Volatile var STIK_PEREMOTKA_S = 0.5f
        /** 2.8.28: сила стика (×): /dj?stik_sila=0.2…5, помнится. */
        @Volatile var STIK_SILA = 1f
        /** Щелчок двухсторонней ручки в 0 — ближе этого к середине. */
        const val SHCHELCHOK = 0.04f
        /** 2.8.28: что на деле присылает Quest от стика (последние 12 событий) — /dj, `dj stik`; по ним подстроить силу. */
        private val STIK_ZHURNAL = ArrayDeque<String>()
        private var stikPoslT = 0L
        fun stikZhurnal(t: Long, istochnik: Int, h: Float, v: Float, chto: String) = synchronized(STIK_ZHURNAL) {
            val dt = if (stikPoslT == 0L) 0L else (t - stikPoslT).coerceIn(0L, 99_999L)
            stikPoslT = t
            STIK_ZHURNAL.addLast(String.format(java.util.Locale.ROOT, "+%dмс ист=0x%x h=%.2f v=%.2f %s", dt, istochnik, h, v, chto))
            while (STIK_ZHURNAL.size > 12) STIK_ZHURNAL.removeFirst()
        }
        fun stikZhurnal(): List<String> = synchronized(STIK_ZHURNAL) { STIK_ZHURNAL.toList() }
        const val ZAKRYT_W = 190f
        /** Пэды: звук из assets (0…6). */
        val PADY = listOf("zvuki/donat.mp3", "zvuki/folover.mp3", "zvuki/chat-soobshchenie.mp3", "zvuki/chat-otvet.mp3",
            "zvuki/chat-novyy.mp3", "zvuki/chat-vazhno.mp3", "zvuki/chat-narushenie.mp3")
    }
}
