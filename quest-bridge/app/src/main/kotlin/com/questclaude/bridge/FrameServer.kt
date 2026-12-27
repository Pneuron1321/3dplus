package com.questclaude.bridge

import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.concurrent.thread

/**
 * Tiny HTTP server for the headset view and ears. Plain Kotlin/JVM on purpose:
 * no Android classes, so it is tested on a desktop JVM.
 *
 *   GET /frame.jpg           -> latest JPEG, 768 px (404 until the first frame)
 *   GET /frame.jpg?size=x2   -> same moment, twice the pixels (1086 px) — «зум зум»
 *   GET /frame.jpg?size=big  -> same moment, 1536 px, four times — «зум зум зум»
 *   GET /frame.jpg?zoom=2    -> centre of the view at full resolution (960×540) — «зум зум центр»
 *   GET /frame.jpg?t=MS      -> the film frame nearest to moment MS (last 30 s, 768 px; 2.3.9) — the call
 *                              frame for «посмотри», without a snapshot on every «плюс плюс»
 *   GET /plenka.jpg[?t=MS&n=7|13] -> «плёнка» одной картинкой: 13 кадров от t−3 с до t+3 с
 *                                («зум чек»), 7 — от t−1,5 с до t+1,5 с («чек чек»)
 *                              через 0,5 с (t — момент вызова; без t — последний «плюс
 *                              плюс»); если кадры «после» ещё снимаются — ждёт их
 *   GET /status              -> JSON: capturing, frame size, count, age, stale, ears; umeet — what this app
 *                              can (2.3.9: kadr_t, chat_pachka), scripts check it before using new calls
 *   GET /ear[?after=N][&wait=S][&plus=1] -> JSON: next heard event after N (waits up to S s
 *                              for it), or the last id; ms — when it happened;
 *                              plus=1 — ushi says Claude (tmux «plus») is alive,
 *                              strim=1 — the stream relay (retr) has fresh frames
 *   GET /ear/wav?id=N        -> the phrase as WAV (16 kHz mono), for Whisper in Termux
 *   GET /ear/set[?pause=S&max=S] -> set/read end-of-phrase silence and max phrase length, s
 *                               (and dosluh=S, db=N: the follow-up window after Plus answers, 2.3.1)
 *   GET /ear/dosluh          -> golos daemon: Plus finished an answer — listen 1 s without "плюс плюс"
 *   POST /say?mode=uho|vsluh|oba -> play the MP3 body (Ava's voice), reply when it ends:
 *                              {"end":"done|stopped|error"}; uho — not captured by the stream; oba (2.3.9) — into
 *                              the headset like uho and straight into our stream's sound
 *   GET /say/stop[?chto=ryadom|golos], /say/status -> stop the voice (ryadom — only the translation beside her, golos — only
 *                              the main voice, nothing — both); {"playing":…,"rezhimy":[…]}
 *   GET /say/ved?angl=&angl_uho=&perevod=&perevod_efir= (1|0|pereklyuchit) -> соведущая в эфир по-английски, её английский
 *                              Александру в уши, перевод голосом Плюса, перевод и в эфир (2.8.42); POST /say…&kto=ved&yaz=en,
 *                              &kto=perevod — кому слышно, решают эти переключатели; &ryadom=1 (2.8.44) — два голоса сразу:
 *                              перевод звучит, пока она говорит в эфир, а её английский тогда слышат одни зрители
 *   GET /knopki?posle=N&zhdat=S -> нажатия кнопок моста для скриптов шлема (2.8.42): {"posl":N,"knopki":[{"id","chto"}]}
 *   POST /fon?mode=oba|efir|uho (MP3) -> фоновая музыка кусками, рядом с голосом (2.5.6); ждёт места в очереди
 *   GET /fon/status, /fon/stop, /fon/gromkost?v=|shlem=|efir= (0–150), /fon/duck?v=0.33,
 *       /fon/plashka?pokaz=1|0&tekst=…&avtor=… -> музыка: состояние, стоп, громкость, приглушение, полоска в кадре
 *   POST /fon/pleer (JSON от muzyka), GET /fon/pleer -> мини-плеер (2.5.7): состояние плеера для шторки приложения;
 *   GET /fon/komanda?zhdat=20 -> команда из шторки для плеера ({"k","a"} или {}), /fon/pult?k=sled&a= -> положить команду
 *   POST /chat/pachka        -> chat for the stream overlay in one batch (2.3.9): each body line is a /chat/upr query
 *   GET /efir                -> эфир: {"state":"off|podklyuchayus|efir|obryv", kbps, sec, zvuk, oshibka…}
 *   GET /efir/start[?size=720|1080&fps=&kbps=&pl=twitch,kick] -> начать эфир (ключи — с /efir/key); pl — площадки
 *                            (запоминаются; эфир идёт — набор меняется на ходу); без pl — запомненные (сначала twitch)
 *   GET /efir/stop           -> закончить эфир
 *   GET /efir/mic?g=3        -> громкость голоса в эфире (0,5–8; приложение запоминает)
 *   POST /efir/key[?pl=twitch|kick|youtube] -> тело — ключ эфира площадки (без pl — twitch; из `kluch …`, через
 *                            `efir`); обратно не отдаётся нигде — в /efir только «kluchi»: есть/нет
 *   GET /efir/adres?pl=kick&url=rtmps://…/app -> адрес приёма Kick (свой у аккаунта; без ключа)
 *   GET /efir/scena?s=skoro&min=5&t=…|otoshyol[&min=]|konec|net -> сцена во весь кадр эфира (2.7.0, визор);
 *                              без s — состояние {"stil","scena","tajmer","ostalos_sek","fraza"}
 *   GET /efir/stil?v=viz|staryj -> стиль плашек эфира (приложение запоминает; по умолчанию viz)
 *   GET /efir/lico?v=plus|zver -> лицо в эфире: Плюс или живой рисунок зверя (приложение запоминает)
 *   GET /pamyat[?n=N]        -> хвост замера памяти (свободно у шлема, сколько держит приложение)
 *   GET /kamera              -> камера телефона: {"state":"vykl|zhdu|idyot", razmer, fps, kbps, v_efire, vid, gde,
 *                              dolya, povorot, vplotnuyu, sboku, adres (без ключа), oshibka}
 *   GET /kamera/vid?v=ugol|krupno|skryt&gde=pn|ln|pv|lv&r=0.25 -> окно камеры в эфире (приложение запоминает);
 *                            polnyj=1 (2.8.16) — вся картинка: срез краёв 0 и своему окну форма картинки;
 *                              pov=0|90|180|270 — повернуть картинку по часовой, kray=0 — вплотную снизу (сверху),
 *                              1 — с отступом 3 % высоты; bok=4 — отступ сбоку, % ширины (0 — вплотную; 2.3.8)
 *   GET /kamera/stranica     -> открыть на 2 минуты страницу для айфона (http://plus.local:8770): {"adres","ip","sek"}
 *   GET /opoveshchenie?vid=follow|sub|raid&kto=НИК -> плашка сверху эфира на 6 с (2.7.8): «NEW FOLLOWER» и ник
 *   GET /donat?kto=НИК&skolko=$5     -> маленькая строка «НИК donated $5!» слева вверху эфира (2.8.2)
 *   GET /zvuk?imya=soobshchenie|otvet|novyy|vazhno|narushenie[&efir=1] -> короткий звук чата Splus (2.8.6; без efir — шлем)
 *   GET /schet, /schet/upr?zr_tw=N&pod_kick=N&nik=…&zr=0|1&pod=0|1&niki=0|1 -> счётчики и ник внизу (2.8.2, Schet)
 *   GET /klip/upr[?rezhim=otdelno|efir|vykl] -> клип шлема: свой кодировщик без окна камеры (уступает игре) | сам эфир | нет
 *                            2.8.13: &kachestvo=1|0 (1080p60 20 Мбит/с со всем оформлением) &most3=1|0 (чистая игра Моста 3) &kamera=1|0
 *   GET /klip[?sek=150]      -> «клип клип клип» (2.7.8): клипы камеры и эфира на одно время (2.8.12: 2,5 минуты, sek — до 300) в «Фильмы/Plus»: {"kamera":{…},"efir":{…}}
 *   GET /kamera/klip[?sek=60] -> клип камеры (2.5.9): последние sek (до 150) с видео телефона — MP4 в «Фильмы/Plus»
 *   GET /karta               -> звук карты захвата (2.6.0): {"vkl","idyot","karta","hz","db","gromkost","vhody":[…]}
 *   GET /karta/upr?vkl=0|1&g=100 -> звук карты в шлем и эфир вкл/выкл, громкость %
 *   GET /karta/kartinka[?yarkost=&kontrast=&nasyshchennost=&ton=  (N, +N, -N, =N, def) &preset=sochno|kak_bylo]
 *                            -> ручки картинки в самой карте (UVC): {"yarkost":{cur,min,max,def,nado},…,"oshibka"}
 *   GET /nalet               -> плашки эфира: {"vsego":"123,45","za_efir":"1,20",…,"lico","pokaz","radar",
 *                              "kompas":"absolute|relative|none","kurs":"247° WSW","datchiki"}
 *   GET /nalet/upr?lico=0|1&pokaz=0|1&radar=0|1&sever=1&koiny=123.45 -> показать/скрыть лицо,
 *                              налёт, радар; «север здесь»; перенести налёт
 *   GET /gosti               -> гости эфира (2.5.0): комната, звук, видео, сеть — без ключей и адреса
 *   GET /gosti/start, /gosti/stop -> открыть / закрыть комнату (сервер 127.0.0.1:8771 для туннеля)
 *   GET /gosti/upr?chto=vpustit|otklonit|vygnat|skryt|pokazat|zaglushit|vklyuchit|golos|novaya|vpusk|mest&kto=ИМЯ|id&dop=…
 *                              golos (2.8.42): dop=efir | uho (слышит только Александр) | vykl
 *   POST /gosti/adres        -> тело — адрес туннеля https://….trycloudflare.com (пусто — нет туннеля); обратно не отдаётся
 *   GET /gosti/ssylki        -> открыть на 10 минут страницу ссылок для айфона (plus.local:8770/gosti): {"adres","ip","sek"}
 *   GET /gosti/sobytiya?posle=N&zhdat=S -> кто ждёт, вошёл, вышел (для голоса в ухо), ждать до S с
 *   GET /gosti/nastroyka?shlem=0.8&efir=1&eho=0.25&eho_db=10&kartinka=0|1&twitch=КАНАЛ
 *   GET /titry/rech?zhdat=S  -> следующая фраза для субтитров (WAV 16 кГц; X-Golos, X-Nachalo, X-Tihih, X-Db), 204 — нет
 *   GET /titry/upr?ya=0|1&igra=0|1&gosti=0|1&gde=u_plitki|vnizu -> какие голоса слушать, где субтитры гостей
 *   GET /klipy, /klipy/otkryt, /klipy/zakryt -> страница клипов для айфона (2.7.0, KlipyStranica): на 15 минут,
 *                              адрес с ключом — только на экране приложения; ответ: {"otkryta","sek","ip","port","klipov",…};
 *                              2.8.20: открыть — и значок айфона http://plus.local:8770/klipy на те же 15 минут
 *   GET /ear/klip?proba=10   -> 2.8.20: проба клипа на 10 минут — уши дают сигнал «услышал бы», клип не сохраняют; proba=0 — кончить
 *   GET /dj[?filtr=-0.5&nizkie=&srednie=&vysokie=&eho=&eho_ms=&kill_n=1&tishe=1&sbros=1] -> DJ-пульт (2.8.21): ручки звука
 *                              музыки — {"dj":{…},"gromkost":{"shlem","efir"},"duck"}; окно «Плюс · DJ» — то же пальцами
 *   GET /dirizher[?igraj=S1&list=2&kvant=takt|fraza|srazu, perehod=S2&taktov=4&vid=kross|filtr|obryv|eho|udarnye|sloy,
 *                 scena=N, stop=S1|vse, bpm=, grom=S1&v=, filtr=S1&v=, doroga=S1&list=&n=&vykl=, ubrat=S1&list=, otmena=1]
 *                              -> дирижёр S1–S3 (2.8.32): POST /dirizher/plan (JSON: сцены и шаги по тактам),
 *                              POST /dirizher/zagruzit?studiya=S1&list=1&doroga=1&imya=&bpm=&novyj=1 (сырой 48 кГц стерео s16le)
 *   GET /studiya[?pusk=1&bpm=…] -> студия (2.8.22): сетка 8×16, узоры A–D, звуки — команды Studiya.upr, ответ — состояние
 *                              и проект; GET|POST /studiya/proekt (JSON проекта: слить; ?novyj=1 — с чистого), /studiya/zvuki —
 *                              все звуки, POST /studiya/pak?imya=ПАК (pack.json, страж лицензий), POST /studiya/pak/fayl?pak=&imya=
 *                              (WAV), /studiya/paki, /studiya/pak?imya=&udalit=1, /studiya/sobrat[?krugov=N&petlya=1] — трек в
 *                              «Музыка/Plus-treki» с паспортом
 *   GET /efir/perehod[?v=svet|net|proba] -> световой переход основы эфира игра ↔ шлем (2.8.25): {"perehod":"svet|net"}
 *   GET /dj/zapis[?start=1&golos=1|stop=1] -> запись пульта (2.8.21): микс в «Загрузки/Plus-miksy/plus-miks-….m4a» (2.8.28) —
 *                              {"idet","sek","golos","imya","sohranen","papka"}
 *   GET /snimok[?aifon=0]    -> «снимок» (2.8.20, Snimok): кадр эфира целиком (что видят зрители; без эфира — вид шлема)
 *                              JPEG в «Изображения/Plus»: {"ok","put","w","h","kb","otkuda":"efir|shlem"}; страница клипов
 *                              айфону открывается сама (KlipNastroyki.aifon), aifon=0 — нет
 *
 * Listens on 127.0.0.1 only: the headset view is not exposed to the Wi-Fi.
 * The laptop reaches it through `adb forward tcp:8766 tcp:8766`, and apps on
 * the headset (Termux) through localhost.
 */
class FrameServer(
    private val port: Int,
    private val frame: () -> Frame?,
    private val capturing: () -> Boolean,
    private val stale: () -> Boolean = { false },
    private val variant: (String) -> ByteArray? = { null },
    private val ear: Ear? = null,
    private val say: Say? = null,
    private val plenka: (Long, Int) -> ByteArray? = { _, _ -> null },
    private val lastWake: () -> Long = { 0L },
    private val efir: () -> EfirUpr? = { null },
    private val pamyat: (Int) -> String = { "" },
    private val kamera: () -> KameraUpr? = { null },
    private val nalet: () -> NaletUpr? = { null },
    private val plashki: () -> PlashkiUpr? = { null },
    /** Кадр плёнки, ближайший к моменту (мс), — /frame.jpg?t= (2.3.9). */
    private val kadrV: (Long) -> ByteArray? = { null },
    /** Гости эфира (2.5.0). */
    private val gosti: () -> GostiUpr? = { null },
    /** Речь для субтитров по каждому голосу (2.5.0). */
    private val rechi: Rechi? = null,
    /** Фоновая музыка (2.5.6). */
    private val fon: () -> FonUpr? = { null },
    /** Звук карты захвата (2.6.0). */
    private val karta: () -> KartaUpr? = { null },
    /** Страница клипов для айфона (2.7.0). */
    private val klipy: () -> KlipyStranica.Upr? = { null },
) {
    class Frame(val jpeg: ByteArray, val width: Int, val height: Int, val timeMs: Long, val count: Long)

    /** Голос Авы через приложение (Android MediaPlayer — Golos.kt; в тестах — подделка). */
    interface Say {
        /** Играет MP3 и ждёт конца: "done", "stopped" (stop() или вызов) или "error". */
        fun play(mp3: ByteArray, mode: String): String
        /** 2.8.44: перевод соведущей вторым голосом — ему в ухо и гостям, пока она говорит в эфир; её речь не обрывает. Ответ — как у [play]. */
        fun ryadom(mp3: ByteArray): String = play(mp3, EfirYazyk.UHO_GOSTI)
        /** Замолчать совсем: оба голоса. */
        fun stop()
        /** Только основной голос — перевод рядом договаривает. */
        fun stopOsnovnoy() = stop()
        /** Только перевод рядом. */
        fun stopRyadom() {}
        val playing: Boolean
        /** Ава говорит сама (play-audio Termux, «вслух»): рот лица в эфире — sek секунд; 0 — замолчала. */
        fun rot(sek: Double) {}
        /** Говорит ли Ава сейчас хоть как (приложение, Termux, только эфир) — соведущий ждёт тишины. */
        val govorit: Boolean get() = playing
    }

    /** Эфир из приложения (CaptureService + Efir; в тестах — подделка). Ответы — JSON. */
    interface EfirUpr {
        fun start(q: Map<String, String>): String
        fun stop(): String
        fun status(): String
        /** Сохранить ключ эфира; false — не похоже на ключ. */
        fun key(k: String): Boolean
        /** Ключ площадки (2.7.0: twitch | kick | youtube). */
        fun key(pl: String, k: String): Boolean = pl == "twitch" && key(k)
        /** Адрес приёма площадки (Kick — свой у каждого аккаунта). */
        fun adres(pl: String, url: String): String = "{\"adres\":false}"
        /** Громкость голоса в эфире (и запомнить на следующий). */
        fun mic(g: Float): String
        /** Частота (fps=30|50|60) и поток (kbps) эфира: запомнить на следующий и, если эфир идёт, — на ходу. */
        fun nastroyki(q: Map<String, String>): String = status()
    }

    /** Налёт и плашка в эфире (CaptureService; в тестах — подделка). Ответы — JSON. */
    interface NaletUpr {
        fun status(): String
        /** lico, pokaz — 0/1; koiny — перенести налёт (всего). */
        fun upr(q: Map<String, String>): String
    }

    /** Камера телефона в эфире (Kamera; в тестах — подделка). Ключ камеры сюда не отдаётся. */
    interface KameraUpr {
        fun status(): String
        /** Окно: v (ugol|krupno|skryt), gde (pn|ln|pv|lv), r (доля ширины 0,1–0,5). */
        fun vid(q: Map<String, String>): String
        /** Открыть на 2 минуты страницу для айфона; ответ — её адреса (без ключа). */
        fun stranica(): String = "{\"oshibka\":\"нет страницы\"}"
        /** Клип камеры (2.5.9): последние sek (до 150) секунд видео телефона как есть — в «Фильмы/Plus». */
        fun klip(q: Map<String, String>): String = "{\"oshibka\":\"клипов нет\"}"
        /** 2.8.20: страница айфона на sek секунд только ради значка клипов (/klipy), без страницы камеры. */
        fun dverKlipov(sek: Int): String = "{\"oshibka\":\"нет страницы\"}"
    }

    /**
     * Субтитры, цель доната и итоги вечера в эфире (CaptureService; в тестах — подделка).
     * q == null — только состояние. Ответы — JSON.
     */
    interface PlashkiUpr {
        fun titr(q: Map<String, String>): String
        fun cel(q: Map<String, String>?): String
        fun itogi(q: Map<String, String>?): String
        /** Табло соведущего (ставки, вызов): q == null — состояние. */
        fun igra(q: Map<String, String>?): String = "{}"
        /** Топ-донатор (2.3.0): q == null — состояние. */
        fun top(q: Map<String, String>?): String = "{}"
        /** Счётчики зрителей и фолловеров, ник внизу (2.8.2): q == null — состояние. */
        fun schet(q: Map<String, String>?): String = "{}"
        /** Чат Twitch в кадре (2.3.4): q == null — состояние. */
        fun chat(q: Map<String, String>?): String = "{}"
        /** Пачка сообщений чата (2.3.9): каждое — как /chat/upr. */
        fun chatPachka(qs: List<Map<String, String>>): String {
            var otvet = chat(null)
            for (q in qs) otvet = chat(q)
            return otvet
        }
    }

    /**
     * Фоновая музыка (2.5.6, Fon; в тестах — подделка): второй канал рядом с голосом, приглушается под
     * голосом. Ответы — JSON.
     */
    /** Звук карты захвата в шлем и эфир (2.6.0): status — какие входы видит Android; upr — vkl=0|1, g=0..150. */
    interface KartaUpr {
        fun status(): String
        fun upr(q: Map<String, String>): String
    }

    interface FonUpr {
        /** Кусок MP3 в очередь (mode: oba | efir | uho); ждёт, пока впереди станет меньше запаса. */
        fun kusok(mp3: ByteArray, mode: String): String
        fun stop(): String
        fun status(): String
        /** v (оба), shlem, efir — проценты 0–150. */
        fun gromkost(q: Map<String, String>): String
        /** v — до какой доли стихает под голосом (0–1). */
        fun duck(q: Map<String, String>): String
        /** pokaz=1|0, tekst, avtor — полоска «сейчас играет» в кадре эфира. */
        fun plashka(q: Map<String, String>): String
        /** Мини-плеер (2.5.7): json — состояние от muzyka (POST), null — отдать его (GET). */
        fun pleer(json: String?): String
        /** k, a — команда плееру из шторки (или от скрипта). */
        fun komanda(q: Map<String, String>): String
        /** Плеер ждёт команду до ms; нет — «{}». */
        fun zhdatKomandu(ms: Long): String
        /** 2.8.21 DJ-пульт: ручки звука (filtr, nizkie, srednie, vysokie, eho, eho_ms, kill_n|s|v, tishe, sbros=1). */
        fun dj(q: Map<String, String>): String = "{\"oshibka\":\"пульта нет\"}"
        /** 2.8.22 студия: put — /studiya, /studiya/proekt, /studiya/zvuki, /studiya/pak, /studiya/pak/fayl, /studiya/paki,
         *  /studiya/sobrat; telo — тело POST (JSON проекта или пака, WAV), null — GET. */
        fun studiya(put: String, q: Map<String, String>, telo: ByteArray?): String = "{\"oshibka\":\"студии нет\"}"
        /** 2.8.32 дирижёр S1–S3: put — /dirizher, /dirizher/plan, /dirizher/zagruzit; telo — тело POST (план, сырой звук). */
        fun dirizher(put: String, q: Map<String, String>, telo: ByteArray?): String = "{\"oshibka\":\"дирижёра нет\"}"
        /** 2.8.24: каталог треков от muzyka (POST — сохранить, null — отдать): список «как файлы» с метками плейлистов. */
        fun katalog(json: String?): String = "{}"
        /** 2.8.26: свои пэды (Fon.pad): n=1–7, zapis=1|0, sbros=1, deka=a|b — сэмпл, тело — звук 48 кГц моно 16 бит. */
        fun pad(q: Map<String, String>, telo: ByteArray?): String = "{\"ok\":false,\"oshibka\":\"пэдов нет\"}"
        /** 2.8.24: деки для Плюса (Fon.deki). */
        fun deki(q: Map<String, String>): String = "{\"ok\":false,\"oshibka\":\"дек нет\"}"
        /** 2.8.29 «музыка = дека A»: k=vkl|stop|pusk|sled|pred|pleylist|vse|poz|skorost|povtor|gromkost|udalit, a=…; без k — состояние. */
        fun muzyka(q: Map<String, String>): String = "{\"ok\":false,\"oshibka\":\"музыки на деке нет\"}"
        /** 2.8.29: «АВТО НА ДЕКУ» — запись после «стоп» сама на свободную деку. */
        var avtoNaDeku: Boolean
            get() = false
            set(@Suppress("UNUSED_PARAMETER") v) {}
        /** 2.8.29: запись ждёт кнопки «▶ НА ДЕКУ»: имя, номер MediaStore, номер деки. */
        val zapisZhdyot: Triple<String, Long, Int>? get() = null
        /** 2.8.29: ждущая запись — на деку и играть; ответ словами. */
        fun zapisNaDeku(): String = "мост не запущен"
        /** 2.8.30: почему последняя запись не встала на деку (длиннее 12 мин); "" — встала. */
        val zapisNeVlezla: String get() = ""
    }

    /** Гости эфира (Gosti; в тестах — подделка). Ответы — JSON; ключи и адрес туннеля сюда не попадают. */
    interface GostiUpr {
        fun status(): String
        fun start(): String
        fun stop(): String
        fun upr(q: Map<String, String>): String
        fun adres(u: String?): String
        fun ssylki(): String
        fun sobytiya(posle: Long, zhdatMs: Long): String
        fun nastroyka(q: Map<String, String>): String
    }

    companion object {
        /** Громкость голоса по умолчанию (Efir.Opts.MIC; здесь — без Android). */
        const val MIC_EFIR = 3f
        /** Что умеет это приложение сверх 2.3.8 — /status «umeet» (скрипты проверяют перед новым). */
        const val UMEET = "[\"kadr_t\",\"chat_pachka\",\"gosti\",\"titry_rech\",\"fon\",\"vo_fraze\",\"deki\",\"muzdeka\",\"stranica\",\"telo\"]"
        /** Как умеет звучать голос — /say/status «rezhimy» (голос-демон: «oba» — «вслух» через приложение). */
        const val REZHIMY = "[\"uho\",\"vsluh\",\"efir\",\"oba\",\"ryadom\"]"

        /** Строки «k=v&k=v» (как query) — в словари; пустые строки — мимо. */
        fun stroki(telo: String): List<Map<String, String>> = telo.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            .map { l -> l.split('&').mapNotNull { val kv = it.split('=', limit = 2); if (kv.size == 2) kv[0] to kv[1] else null }.toMap() }

        /** Явно IPv4: на Android getLoopbackAddress() — это ::1, и curl к 127.0.0.1 не попадал. */
        val LOOPBACK: InetAddress = InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1))

        fun json(s: String): String {
            val b = StringBuilder("\"")
            for (c in s) when {
                c == '"' -> b.append("\\\"")
                c == '\\' -> b.append("\\\\")
                c == '\n' -> b.append("\\n")
                c < ' ' -> b.append(String.format("\\u%04x", c.code))
                else -> b.append(c)
            }
            return b.append('"').toString()
        }
    }

    @Volatile private var socket: ServerSocket? = null
    @Volatile private var acceptor: Thread? = null

    val boundAddress: InetAddress? get() = socket?.inetAddress

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(LOOPBACK, port))
        socket = s
        acceptor = thread(name = "frame-server", isDaemon = true) {
            while (!s.isClosed) {
                val client = try { s.accept() } catch (e: SocketException) { break }
                thread(name = "frame-client", isDaemon = true) {
                    // 2.8.28 (журнал 07.12 23:01: «ПАДЕНИЕ в потоке frame-client: Broken pipe»): клиент ушёл раньше ответа —
                    // чаще всего кусок музыки (/fon ждёт места в очереди, а плеер успел остановиться). Мост от этого не падал
                    // (поток один на запрос), но в журнале было «ПАДЕНИЕ». Теперь — тихо, строкой раз в минуту.
                    try { serve(client) } catch (e: java.io.IOException) { obryv(e) }
                }
            }
        }
    }

    @Volatile private var obryvov = 0
    @Volatile private var obryvMs = 0L

    /** Клиент оборвал соединение (Broken pipe, сброс, таймаут чтения): не ошибка моста — счёт и строка в журнал раз в минуту. */
    private fun obryv(e: java.io.IOException) {
        obryvov++
        val t = System.currentTimeMillis()
        if (t - obryvMs < 60_000) return
        obryvMs = t
        try { Pamyat.zapis("сеть моста: клиент ушёл раньше ответа ($obryvov раз; последний — ${e.javaClass.simpleName}: ${e.message}) — не страшно") } catch (x: Throwable) { }
        obryvov = 0
    }

    /** Порт свободен, когда stop() вернулся: JVM отпускает сокет, только когда
     *  поток, ждущий в accept(), проснётся, — поэтому ждём этот поток. */
    fun stop() {
        socket?.close()
        acceptor?.join(2000)
        socket = null
        acceptor = null
    }

    private fun serve(client: Socket) = client.use { c ->
        c.soTimeout = 5000
        val reader = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val request = reader.readLine() ?: return
        var length = 0
        while (true) {                                  // заголовки: нужна только длина тела
            val h = reader.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("content-length:", ignoreCase = true)) length = h.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val target = request.split(' ').getOrNull(1) ?: ""
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').mapNotNull {
            val kv = it.split('=', limit = 2)
            if (kv.size == 2) kv[0] to kv[1] else null
        }.toMap()
        val out = c.getOutputStream()
        when (path) {
            "/frame.jpg" -> {
                val kind = when {
                    query["size"] == "big" -> "big"
                    query["size"] == "x2" -> "x2"
                    query["zoom"] == "2" -> "zoom"
                    else -> null
                }
                // кадр момента — из плёнки (2.3.9); маленькое t — не момент, а «не кэшируй» (как было)
                val t = query["t"]?.toLongOrNull()?.takeIf { it > 1_000_000_000_000L }
                if (t != null && kind == null) {
                    val jpeg = kadrV(t)
                    if (jpeg == null) reply(out, 404, "text/plain", "no film frame near $t".toByteArray())
                    else reply(out, 200, "image/jpeg", jpeg)
                } else if (kind == null) {
                    val f = frame()
                    if (f == null) reply(out, 404, "text/plain", "no frame yet".toByteArray())
                    else reply(out, 200, "image/jpeg", f.jpeg)
                } else {
                    val jpeg = variant(kind)
                    if (jpeg == null) reply(out, 503, "text/plain", "no frame for $kind".toByteArray())
                    else reply(out, 200, "image/jpeg", jpeg)
                }
            }
            "/plenka.jpg" -> {
                val now = System.currentTimeMillis()
                val n = query["n"]?.toIntOrNull()?.takeIf { it in Plenka.KADROV } ?: 13
                val pol = Plenka.polovina(n)
                val t = Plenka.moment(query["t"]?.toLongOrNull(), lastWake(), now, n)   // 2.8.33: старый зов — последние секунды
                val zhdat = t + pol + 300 - now                  // кадры «после» ещё снимаются
                if (zhdat > 0) Thread.sleep(zhdat.coerceAtMost(4000))
                val jpeg = plenka(t, n)
                if (jpeg == null) reply(out, 503, "text/plain", "no frames around $t (capture off?)".toByteArray())
                else reply(out, 200, "image/jpeg", jpeg)
            }
            "/status" -> {
                val f = frame()
                val age = if (f == null) -1 else System.currentTimeMillis() - f.timeMs
                val json = "{\"capturing\":${capturing()},\"width\":${f?.width ?: 0},\"height\":${f?.height ?: 0}," +
                    "\"frames\":${f?.count ?: 0},\"ageMs\":$age,\"stale\":${stale()}," +
                    "\"ear\":\"${ear?.state ?: "off"}\",\"micDb\":${ear?.micDb ?: -1},\"lastWakeMs\":${lastWake()}" +
                    ",\"dosluh\":${ear?.dosluh?.status() ?: "null"},\"umeet\":$UMEET}"
                reply(out, 200, "application/json", json.toByteArray())
            }
            "/telo" -> reply(out, 200, "application/json", Telo.seychas(Hub.app).toByteArray())      // 2.8.41: батарея, ток, тепло
            "/ear" -> {
                val e = ear
                fun seen() {
                    if (query["plus"] == "1") e?.plusSeenMs = System.currentTimeMillis()
                    if (query["strim"] == "1") e?.strimSeenMs = System.currentTimeMillis()
                }
                seen()
                val after = query["after"]?.toLongOrNull()
                val waitMs = ((query["wait"]?.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 4.0) * 1000).toLong()
                val ev = if (e == null || after == null) null else e.after(after, waitMs)
                seen()                                      // ждали — Плюс всё ещё жив
                val json = if (ev == null) "{\"id\":${e?.lastId() ?: 0},\"kind\":\"none\",\"state\":\"${e?.state ?: "off"}\"}"
                    else "{\"id\":${ev.id},\"kind\":\"${ev.kind}\",\"text\":${json(ev.text)},\"audio\":${ev.audio != null}," +
                        "\"stop\":${ev.stop},\"ms\":${ev.ms},\"lead\":${ev.lead},\"how\":${json(ev.how)}}"
                reply(out, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
            }
            "/ear/wav" -> {
                val a = query["id"]?.toLongOrNull()?.let { ear?.get(it) }?.audio
                if (a == null) reply(out, 404, "text/plain", "no audio".toByteArray())
                else reply(out, 200, "audio/wav", Ear.wav(a))
            }
            "/ear/set" -> {
                val e = ear
                if (e == null) reply(out, 404, "text/plain", "no ears".toByteArray())
                else {
                    e.set(query["pause"]?.toFloatOrNull(), query["max"]?.toFloatOrNull(),
                        query["dosluh"]?.toFloatOrNull(), query["db"]?.toIntOrNull())
                    reply(out, 200, "application/json", e.nastroyki().toByteArray())
                }
            }
            "/ear/klip" -> {                       // 2.8.17: слово клипа — ?slovo=sks («кс-кс-кс») | klip; 2.8.18: &primanki=1|0
                // 2.8.20: &proba=10 — 10 минут проба (сигнал вместо клипа), proba=0 — кончить
                val pr = query["proba"]?.let { v -> if (v == "vykl" || v == "net") 0.0 else v.replace(',', '.').toDoubleOrNull() }
                val izm = KlipSlovo.postavit(query["slovo"]) or KlipSlovo.postavitPrimanki(query["primanki"]) or
                    KlipSlovo.postavitProbu(pr) or KlipSlovo.postavitPorog(query["porog"], query["varianty"])   // 2.8.26
                val kk = Hub.klipKalibr                        // 2.8.37: &kalibr=start|stop|sbros — калибровка по его голосу
                val itog = when (query["kalibr"]) {
                    "start" -> { kk.nachat(); "калибровка: скажи фразу клипа один раз (жду ${KlipKalibrovka.SEK} с)" }
                    "stop" -> kk.zakonchit()
                    "sbros" -> { kk.sbrosit(); "калибровка снята — клип по прежним правилам" }
                    else -> null
                }
                reply(out, 200, "application/json; charset=utf-8",
                    (KlipSlovo.json().dropLast(1) + ",\"izmeneno\":$izm,\"kalibrovka\":${kk.json()}" +
                        (if (itog != null) ",\"itog\":${FrameServer.json(itog)}" else "") + "}").toByteArray(Charsets.UTF_8))
            }
            "/ear/slyshal" ->                      // 2.8.17: последние итоги грамматики ушей — как слышны слова вызова
                reply(out, 200, "application/json; charset=utf-8",
                    ("{\"klip\":${KlipSlovo.json()},\"itogi\":${ear?.slyshalJson() ?: "[]"}}").toByteArray(Charsets.UTF_8))
            "/ear/dosluh" -> {                     // голос-демон: договорила ответ — слушай секунду
                val e = ear
                if (e == null) reply(out, 404, "text/plain", "no ears".toByteArray())
                else {
                    e.dosluh.otkryt()
                    reply(out, 200, "application/json", e.dosluh.status().toByteArray())
                }
            }
            "/efir/scena" ->                       // визор: сцена во весь кадр (skoro, otoshyol, konec, net)
                reply(out, 200, "application/json; charset=utf-8", Oformlenie.scenaUpr(query).toByteArray(Charsets.UTF_8))
            "/efir/stil" ->                        // визор: стиль плашек viz | staryj
                reply(out, 200, "application/json; charset=utf-8", Oformlenie.stilUpr(query["v"]).toByteArray(Charsets.UTF_8))
            "/efir/plus" ->                        // 2.8.7: Плюс в любое место кадра
                reply(out, 200, "application/json; charset=utf-8", Oformlenie.plusUpr(query).toByteArray(Charsets.UTF_8))
            "/efir/mesto" ->                       // 2.8.12: любой слой визора в любое место кадра; без chto — где что
                reply(out, 200, "application/json; charset=utf-8", Oformlenie.mestoUpr(query).toByteArray(Charsets.UTF_8))
            "/efir/ocenka" -> {                    // 2.8.15 «свой глаз»: SSIM/PSNR эфира против кадра развилки, ?sek=10
                val f = Hub.ocenkaEfira
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"эфир не идёт\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", f(query["sek"]?.toIntOrNull() ?: 10).toByteArray(Charsets.UTF_8))
            }
            "/efir/zerkalo" ->                     // 2.8.12: камера зеркально
                reply(out, 200, "application/json; charset=utf-8", Oformlenie.zerkaloUpr(query["v"]).toByteArray(Charsets.UTF_8))
            "/efir/fon" ->                         // 2.8.7: вырезать зелёный/синий фон камеры
                reply(out, 200, "application/json; charset=utf-8", Oformlenie.fonUpr(query).toByteArray(Charsets.UTF_8))
            "/efir/lico" ->                        // лицо в эфире: plus | zver (живой рисунок зверя)
                reply(out, 200, "application/json; charset=utf-8", Oformlenie.licoUpr(query["v"]).toByteArray(Charsets.UTF_8))
            "/efir/perehod" ->                     // 2.8.25: игра ↔ шлем — порталом света: ?v=svet|net|proba
                reply(out, 200, "application/json; charset=utf-8", EfirPerehod.ustanovit(query["v"]).toByteArray(Charsets.UTF_8))
            "/efir/osnova" ->                      // Струны: основа эфира — igra (Мост 3) или shlem
                reply(out, 200, "application/json; charset=utf-8", Struny.ustanovit(query["v"]).toByteArray(Charsets.UTF_8))
            "/efir", "/efir/start", "/efir/stop", "/efir/mic", "/efir/nastroyki", "/efir/adres" -> {
                val e = efir()
                if (e == null) reply(out, 503, "application/json", "{\"state\":\"off\",\"oshibka\":\"захват не идёт\"}".toByteArray())
                else {
                    val json = when (path) {
                        "/efir/start" -> e.start(query)
                        "/efir/stop" -> e.stop()
                        "/efir/mic" -> e.mic(query["g"]?.toFloatOrNull() ?: MIC_EFIR)
                        "/efir/nastroyki" -> e.nastroyki(query)
                        "/efir/adres" -> e.adres(query["pl"].orEmpty(),
                            try { java.net.URLDecoder.decode(query["url"].orEmpty(), "UTF-8") } catch (ex: Exception) { "" })
                        else -> e.status()
                    }
                    reply(out, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                }
            }
            "/opoveshchenie" -> {                         // 2.7.8: плашка «NEW FOLLOWER» и др. сверху эфира
                val op = Hub.opoveshchenie
                if (op == null) reply(out, 503, "application/json", "{\"oshibka\":\"захват не идёт\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8",
                    op.pokazat(query["vid"] ?: "follow", Titry.dekod(query["kto"] ?: "")).toByteArray(Charsets.UTF_8))
            }
            "/klip/upr" -> {                              // 2.7.9: как писать клип шлема — otdelno | efir | vykl
                val f = Hub.klipUpr
                if (f == null) {                          // 2.8.19: длину и тишину можно и без захвата
                    KlipNastroyki.uprDop(query)
                    reply(out, 200, "application/json; charset=utf-8",
                        "{${KlipNastroyki.json()},\"zahvat\":false}".toByteArray(Charsets.UTF_8))
                }
                else reply(out, 200, "application/json; charset=utf-8", f(query).toByteArray(Charsets.UTF_8))
            }
            "/dj/zapis" -> {                              // 2.8.21: запись пульта — ?start=1[&golos=1] | stop=1 | golos=1|0
                val z = Hub.djZapisDai()
                if (z == null) reply(out, 503, "application/json", "{\"oshibka\":\"мост не запущен\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", when {
                    query["start"] == "1" -> z.start(query["golos"] == "1" || (query["golos"] == null && z.golos))
                    query["stop"] == "1" -> z.stop()
                    query["na_deku"] == "1" -> (fon()?.let { f -> z.status().dropLast(1) + ",\"soobshchenie\":${json(f.zapisNaDeku())}}" } ?: z.status())
                    else -> {
                        query["golos"]?.let { z.golos = it == "1" }
                        query["igra"]?.let { z.igra = it == "1" }                   // 2.8.29: игра в записи
                        query["avto"]?.let { v -> fon()?.avtoNaDeku = v == "1" }    // 2.8.29: «АВТО НА ДЕКУ»
                        z.status()
                    }
                }.let { t -> fon()?.let { f -> t.dropLast(1) + ",\"avto_na_deku\":${f.avtoNaDeku}," +
                    "\"zhdyot\":${f.zapisZhdyot?.let { (im, _, n) -> json("${"ABCD"[n]} · $im") } ?: "null"}," +
                    "\"ne_vlezla\":${json(f.zapisNeVlezla)}}" } ?: t }.toByteArray(Charsets.UTF_8))
            }
            "/studiya", "/studiya/proekt", "/studiya/zvuki", "/studiya/pak", "/studiya/pak/fayl", "/studiya/paki", "/studiya/sobrat",
            "/dirizher", "/dirizher/plan", "/dirizher/zagruzit" -> {
                val f = fon()                             // 2.8.22: студия — сетка, звуки, паки, «собрать»; 2.8.32: дирижёр
                val dir = path.startsWith("/dirizher")
                val predel = if (dir) Dirizher.MAKS_SEK * 48000 * 4 + 1024 else 12_000_000   // дорожка дирижёра — до 3 мин сырого звука
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"мост не запущен\"}".toByteArray())
                else if (length > predel) reply(out, 413, "application/json", "{\"ok\":false,\"oshibka\":\"больше ${predel / 1_000_000} МБ\"}".toByteArray())
                else {
                    val telo = if (length > 0) {
                        val chars = CharArray(length)
                        var got = 0
                        c.soTimeout = 15000
                        while (got < length) { val k = reader.read(chars, got, length - got); if (k < 0) break; got += k }
                        ByteArray(got) { chars[it].code.toByte() }                      // ISO-8859-1: символ = байт
                    } else null
                    c.soTimeout = 0                                                      // «собрать» — до минуты
                    reply(out, 200, "application/json; charset=utf-8", (if (dir) f.dirizher(path, query, telo) else f.studiya(path, query, telo)).toByteArray(Charsets.UTF_8))
                }
            }
            "/dj/pad" -> {                                // 2.8.26: свои пэды — микрофон, сэмпл деки, файл со шлема
                val f = fon()
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"мост не запущен\"}".toByteArray())
                else if (length > 2_000_000) reply(out, 413, "application/json", "{\"ok\":false,\"oshibka\":\"больше 2 МБ (≈20 с)\"}".toByteArray())
                else {
                    val telo = if (length > 0) {
                        val chars = CharArray(length)
                        var got = 0
                        c.soTimeout = 15000
                        while (got < length) { val k = reader.read(chars, got, length - got); if (k < 0) break; got += k }
                        ByteArray(got) { chars[it].code.toByte() }                      // ISO-8859-1: символ = байт
                    } else null
                    c.soTimeout = 0
                    reply(out, 200, "application/json; charset=utf-8", f.pad(query, telo).toByteArray(Charsets.UTF_8))
                }
            }
            "/prilozhenie/postavit", "/prilozhenie/otkryt", "/prilozhenie/spisok", "/prilozhenie/udalit" -> {   // 2.8.29: APK, приложения
                val ctx = Hub.app
                fun d(x: String?) = x?.let { try { java.net.URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }.orEmpty()
                val otvet = if (ctx == null) Prilozheniya.oshibka("мост не запущен") else when (path) {
                    "/prilozhenie/spisok" -> Prilozheniya.spisok(ctx)
                    "/prilozhenie/otkryt" -> Prilozheniya.otkryt(ctx, d(query["paket"] ?: query["imya"]))
                    "/prilozhenie/udalit" -> Prilozheniya.udalit(ctx, d(query["paket"] ?: query["imya"]))
                    else -> {
                        val imya = Prilozheniya.imyaApk(d(query["imya"]))
                        if (imya == null) Prilozheniya.oshibka("нужно имя файла .apk (imya=…)")
                        else if (length <= 0 || length > Prilozheniya.MAKS_BAJT) Prilozheniya.oshibka("файл пустой или больше 1,5 ГБ")
                        else {
                            val f = java.io.File(Prilozheniya.papka(ctx), imya)
                            Prilozheniya.ochistit(f.parentFile!!, imya)          // 2.8.30: прежние APK — прочь
                            c.soTimeout = 60_000
                            var got = 0L
                            val ch = CharArray(65536); val b = ByteArray(65536)
                            f.outputStream().use { o ->                 // тело — байт за символом (ISO-8859-1), кусками
                                while (got < length) {
                                    val k = reader.read(ch, 0, minOf(ch.size.toLong(), length - got).toInt())
                                    if (k < 0) break
                                    for (j in 0 until k) b[j] = ch[j].code.toByte()
                                    o.write(b, 0, k); got += k
                                }
                            }
                            if (got < length) { f.delete(); Prilozheniya.oshibka("файл пришёл не целиком ($got из $length байт)") }
                            else Prilozheniya.postavit(ctx, f)
                        }
                    }
                }
                reply(out, 200, "application/json; charset=utf-8", otvet.toByteArray(Charsets.UTF_8))
            }
            "/stranica" -> {                              // 2.8.30: страница в эфире — Плюсу (`stranica …`)
                val f = Hub.stranica
                if (f == null) reply(out, 503, "application/json", "{\"ok\":false,\"oshibka\":\"глаза Плюса не запущены (захват)\"}".toByteArray(Charsets.UTF_8))
                else reply(out, 200, "application/json; charset=utf-8", f(query).toByteArray(Charsets.UTF_8))
            }
            "/muzyka" -> {                                // 2.8.29: музыка = дека A — Плюсу (`muzyka …`)
                val f = fon()
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"мост не запущен\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", f.muzyka(query).toByteArray(Charsets.UTF_8))
            }
            "/deki" -> {                                  // 2.8.24: деки — Плюсу (поставить трек, играть, место, кроссфейдер)
                val f = fon()
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"мост не запущен\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", f.deki(query).toByteArray(Charsets.UTF_8))
            }
            "/dj" -> {                                    // 2.8.21: DJ-пульт — ручки звука музыки (окно «Плюс · DJ» — то же)
                val f = fon()
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"музыки нет — мост не запущен\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", f.dj(query).toByteArray(Charsets.UTF_8))
            }
            "/snimok" -> {                                // 2.8.20: снимок кадра эфира в «Изображения/Plus»
                val f = Hub.snimok
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"захват не идёт\"}".toByteArray())
                else {
                    val r = f()
                    if (r.contains("\"ok\":true") && query["aifon"] != "0") Hub.aifonPosle()
                    reply(out, 200, "application/json; charset=utf-8", r.toByteArray(Charsets.UTF_8))
                }
            }
            "/klip" -> {                                  // 2.7.8: клип (?sek=; 2.8.19: без повторов, &vse=1 — целиком)
                val f = Hub.klipKlip
                if (f == null) reply(out, 503, "application/json", "{\"oshibka\":\"захват не идёт\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8",
                    f(query["sek"]?.toIntOrNull() ?: KlipNastroyki.sek, query["vse"] == "1").toByteArray(Charsets.UTF_8))
            }
            "/kamera", "/kamera/vid", "/kamera/stranica", "/kamera/klip" -> {
                val k = kamera()
                if (k == null) reply(out, 503, "application/json", "{\"state\":\"vykl\",\"oshibka\":\"захват не идёт\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8",
                    when (path) {
                        "/kamera/vid" -> k.vid(query)
                        "/kamera/stranica" -> k.stranica()
                        "/kamera/klip" -> k.klip(query)
                        else -> k.status()
                    }.toByteArray(Charsets.UTF_8))
            }
            "/zvuk" ->                                    // 2.8.6: короткий звук чата Splus (efir=1 — и в эфир)
                reply(out, 200, "application/json; charset=utf-8",
                    Hub.zvukChata(query["imya"] ?: "", query["efir"] == "1").toByteArray(Charsets.UTF_8))
            "/donat" -> {                                 // 2.8.2: маленькая строка доната слева вверху эфира
                val d = Hub.donatStroka
                if (d == null) reply(out, 503, "application/json", "{\"oshibka\":\"захват не идёт\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8",
                    d.pokazat(Titry.dekod(query["kto"] ?: ""), Titry.dekod(query["skolko"] ?: "")).toByteArray(Charsets.UTF_8))
            }
            "/titr", "/cel", "/cel/upr", "/itogi", "/itogi/upr", "/igra", "/igra/upr", "/top", "/top/upr",
            "/schet", "/schet/upr", "/chat", "/chat/upr" -> {
                if (path == "/chat/upr") ChatLenta.upr(query)        // 2.8.1: окно «Плюс · Чат» — и без захвата
                val p = plashki()
                if (p == null) reply(out, 503, "application/json", "{\"oshibka\":\"нет захвата\"}".toByteArray())
                else reply(out, 200, "application/json", when (path) {
                    "/titr" -> p.titr(query)
                    "/cel" -> p.cel(null)
                    "/cel/upr" -> p.cel(query)
                    "/itogi" -> p.itogi(null)
                    "/igra" -> p.igra(null)
                    "/igra/upr" -> p.igra(query)
                    "/top" -> p.top(null)
                    "/top/upr" -> p.top(query)
                    "/schet" -> p.schet(null)
                    "/schet/upr" -> p.schet(query)
                    "/chat" -> p.chat(null)
                    "/chat/upr" -> p.chat(query)
                    else -> p.itogi(query)
                }.toByteArray(Charsets.UTF_8))
            }
            "/chat/pachka" -> {
                val p = plashki()
                val telo = if (length in 1..200_000) CharArray(length).let { ch ->
                    var got = 0
                    while (got < length) { val n = reader.read(ch, got, length - got); if (n < 0) break; got += n }
                    String(ByteArray(got) { ch[it].code.toByte() }, Charsets.UTF_8)
                } else ""
                val pachka = stroki(telo)
                ChatLenta.pachka(pachka)                              // 2.8.1: окно «Плюс · Чат» — и без захвата
                if (p == null) reply(out, 503, "application/json", "{\"oshibka\":\"нет захвата\"}".toByteArray())
                else reply(out, 200, "application/json", p.chatPachka(pachka).toByteArray(Charsets.UTF_8))
            }
            "/nalet", "/nalet/upr" -> {
                val n = nalet()
                if (n == null) reply(out, 503, "application/json", "{\"oshibka\":\"захват не идёт\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8",
                    (if (path == "/nalet/upr") n.upr(query) else n.status()).toByteArray(Charsets.UTF_8))
            }
            "/gosti", "/gosti/start", "/gosti/stop", "/gosti/upr", "/gosti/ssylki", "/gosti/sobytiya", "/gosti/nastroyka" -> {
                val g = gosti()
                if (g == null) reply(out, 503, "application/json", "{\"idyot\":false,\"oshibka\":\"захват не идёт\"}".toByteArray(Charsets.UTF_8))
                else {
                    if (path == "/gosti/sobytiya") c.soTimeout = 30_000
                    val json = when (path) {
                        "/gosti/start" -> g.start()
                        "/gosti/stop" -> g.stop()
                        "/gosti/upr" -> g.upr(query)
                        "/gosti/ssylki" -> g.ssylki()
                        "/gosti/sobytiya" -> g.sobytiya(query["posle"]?.toLongOrNull() ?: 0L,
                            ((query["zhdat"]?.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 25.0) * 1000).toLong())
                        "/gosti/nastroyka" -> g.nastroyka(query)
                        else -> g.status()
                    }
                    reply(out, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                }
            }
            "/gosti/adres" -> {
                val g = gosti()
                val body = if (length in 1..600) CharArray(length).let { ch ->
                    var got = 0
                    while (got < length) { val n = reader.read(ch, got, length - got); if (n < 0) break; got += n }
                    String(ch, 0, got).trim()
                } else ""
                if (g == null) reply(out, 503, "application/json", "{\"ok\":false}".toByteArray())
                else reply(out, 200, "application/json", g.adres(body.ifEmpty { null }).toByteArray(Charsets.UTF_8))
            }
            "/titry/rech" -> {
                val r = rechi
                val zhdat = ((query["zhdat"]?.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 25.0) * 1000).toLong()
                val f = r?.sleduyushaya(zhdat)
                if (f == null) reply(out, 204, "text/plain", ByteArray(0))
                else reply(out, 200, "audio/wav", Rechi.wav(f.pcm), "X-Golos: ${f.golos}\r\nX-Nachalo: ${f.nachaloMs}\r\n" +
                    "X-Tihih: ${String.format(java.util.Locale.ROOT, "%.3f", f.tihih)}\r\nX-Db: ${String.format(java.util.Locale.ROOT, "%.1f", f.db)}\r\n")
            }
            "/titry/upr" -> {
                val r = rechi
                if (r == null) reply(out, 404, "text/plain", "no rechi".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", r.upr(query).toByteArray(Charsets.UTF_8))
            }
            "/pamyat" -> reply(out, 200, "text/plain; charset=utf-8",
                pamyat(query["n"]?.toIntOrNull() ?: 60).toByteArray(Charsets.UTF_8))
            "/efir/key" -> {
                val e = efir()
                val body = if (length in 1..1000) CharArray(length).let { ch ->
                    var got = 0
                    while (got < length) { val n = reader.read(ch, got, length - got); if (n < 0) break; got += n }
                    String(ByteArray(got) { ch[it].code.toByte() }, Charsets.UTF_8).trim()
                } else ""
                val pl = query["pl"] ?: "twitch"                // без pl — twitch, как до 2.7.0
                val ok = e != null && pl in Ploshchadki.VSE && body.length in 8..300 &&
                    body.none { it.isWhitespace() || it < ' ' } && e.key(pl, body)
                reply(out, if (ok) 200 else if (e == null) 503 else 400, "application/json", "{\"key\":$ok}".toByteArray())
            }
            "/say" -> {
                val g = say
                if (g == null || length <= 0 || length > 8_000_000) reply(out, 404, "text/plain", "no voice".toByteArray())
                else {
                    val chars = CharArray(length)
                    var got = 0
                    c.soTimeout = 15000
                    while (got < length) {
                        val n = reader.read(chars, got, length - got)
                        if (n < 0) break
                        got += n
                    }
                    val mp3 = ByteArray(got) { chars[it].code.toByte() }   // ISO-8859-1: символ = байт
                    c.soTimeout = 0                                         // играет, сколько длится
                    val kto = query["kto"]
                    val nd = Hub.naedine
                    // 2.8.42: английский соведущей и его перевод — кому слышно, решают кнопки (EfirYazyk); null — не играть
                    val ryadom = query["ryadom"] == "1"                 // 2.8.44: русский — в тот же миг, что и её английский
                    val mode = Hub.yazyk.rezhim(nd.rezhim(when (query["mode"]) { "uho" -> "uho"; "efir" -> "efir"; "oba" -> "oba"; else -> "vsluh" }, kto),
                        kto, query["yaz"], ryadom)
                    // 2.8.36: голос Плюса выключен — не играем («done»: голос не ищет обходной путь); «наедине» — в ухо
                    val end = if (mode == null || nd.molchat(kto)) "done"
                        else if (ryadom && kto == "perevod") g.ryadom(mp3)      // ktoGovorit не трогаем: зрителям говорит она
                        else {
                        Hub.ktoGovorit = kto                               // 2.8.8: «ved» — соведущая, не Плюс
                        try { g.play(mp3, mode) }
                        finally { Hub.ktoGovorit = null }
                    }
                    reply(out, 200, "application/json", "{\"end\":\"$end\"}".toByteArray())
                }
            }
            "/karta/kartinka" -> {
                val k = Hub.kartinka
                if (k == null) reply(out, 503, "application/json", "{\"oshibka\":\"мост ещё не запущен\"}".toByteArray(Charsets.UTF_8))
                else reply(out, 200, "application/json; charset=utf-8", k.upr(query).toByteArray(Charsets.UTF_8))
            }
            "/karta", "/karta/upr" -> {
                val k = karta()
                if (k == null) reply(out, 503, "application/json", "{\"oshibka\":\"мост ещё не запущен\"}".toByteArray(Charsets.UTF_8))
                else reply(out, 200, "application/json; charset=utf-8",
                    (if (path == "/karta/upr") k.upr(query) else k.status()).toByteArray(Charsets.UTF_8))
            }
            "/fon" -> {
                val f = fon()
                if (f == null) reply(out, 404, "application/json", "{\"ok\":false,\"oshibka\":\"нет музыки\"}".toByteArray(Charsets.UTF_8))
                else if (length <= 0) reply(out, 200, "application/json; charset=utf-8", f.status().toByteArray(Charsets.UTF_8))
                else if (length > 8_000_000) reply(out, 413, "application/json", "{\"ok\":false}".toByteArray())
                else {
                    val chars = CharArray(length)
                    var got = 0
                    c.soTimeout = 15000
                    while (got < length) {
                        val k = reader.read(chars, got, length - got)
                        if (k < 0) break
                        got += k
                    }
                    val mp3 = ByteArray(got) { chars[it].code.toByte() }   // ISO-8859-1: символ = байт
                    c.soTimeout = 0                                         // кусок ждёт места в очереди
                    val mode = when (query["mode"]) { "uho" -> "uho"; "efir" -> "efir"; else -> "oba" }
                    reply(out, 200, "application/json; charset=utf-8", f.kusok(mp3, mode).toByteArray(Charsets.UTF_8))
                }
            }
            "/fon/pleer" -> {
                val f = fon()
                if (f == null) reply(out, 404, "application/json", "{\"ok\":false,\"oshibka\":\"нет музыки\"}".toByteArray(Charsets.UTF_8))
                else if (length <= 0) reply(out, 200, "application/json; charset=utf-8", f.pleer(null).toByteArray(Charsets.UTF_8))
                else if (length > 65536) reply(out, 413, "application/json", "{\"ok\":false}".toByteArray())
                else {
                    val chars = CharArray(length)
                    var got = 0
                    c.soTimeout = 5000
                    while (got < length) {
                        val k = reader.read(chars, got, length - got)
                        if (k < 0) break
                        got += k
                    }
                    val t = String(ByteArray(got) { chars[it].code.toByte() }, Charsets.UTF_8)   // ISO-8859-1: символ = байт
                    reply(out, 200, "application/json; charset=utf-8", f.pleer(t).toByteArray(Charsets.UTF_8))
                }
            }
            "/fon/katalog" -> {                           // 2.8.24: каталог треков (muzyka) — шторка и пульт
                val f = fon()
                if (f == null) reply(out, 404, "application/json", "{\"ok\":false}".toByteArray())
                else if (length > 2_000_000) reply(out, 413, "application/json", "{\"ok\":false}".toByteArray())
                else if (length <= 0) reply(out, 200, "application/json; charset=utf-8", f.katalog(null).toByteArray(Charsets.UTF_8))
                else {
                    val chars = CharArray(length)
                    var got = 0
                    c.soTimeout = 5000
                    while (got < length) { val k = reader.read(chars, got, length - got); if (k < 0) break; got += k }
                    reply(out, 200, "application/json; charset=utf-8",
                        f.katalog(String(ByteArray(got) { chars[it].code.toByte() }, Charsets.UTF_8)).toByteArray(Charsets.UTF_8))
                }
            }
            "/fon/komanda" -> {
                val f = fon()
                if (f == null) reply(out, 404, "application/json", "{}".toByteArray())
                else {
                    val ms = ((query["zhdat"]?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
                    c.soTimeout = 0
                    reply(out, 200, "application/json; charset=utf-8", f.zhdatKomandu(ms).toByteArray(Charsets.UTF_8))
                }
            }
            "/fon/pult" -> {
                val f = fon()
                if (f == null) reply(out, 404, "application/json", "{\"ok\":false}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", f.komanda(query).toByteArray(Charsets.UTF_8))
            }
            "/fon/status", "/fon/stop", "/fon/gromkost", "/fon/duck", "/fon/plashka" -> {
                val f = fon()
                if (f == null) reply(out, 404, "application/json", "{\"ok\":false,\"oshibka\":\"нет музыки\"}".toByteArray(Charsets.UTF_8))
                else reply(out, 200, "application/json; charset=utf-8", when (path) {
                    "/fon/stop" -> f.stop()
                    "/fon/gromkost" -> f.gromkost(query)
                    "/fon/duck" -> f.duck(query)
                    "/fon/plashka" -> f.plashka(query)
                    else -> f.status()
                }.toByteArray(Charsets.UTF_8))
            }
            "/ear/naedine", "/say/golos" -> {      // 2.8.36: Плюс сам: «наедине» (v=1|0) и голос Плюса (golos=1|0)
                val j = if (path == "/say/golos") Hub.naedine.upr(null, query["v"]) else Hub.naedine.upr(query["v"], query["golos"])
                if (path == "/say/golos" && !Hub.naedine.golosPlusa) say?.stop()     // выключили — замолкает сразу
                Pamyat.zapis("наедине/голос: $j")
                reply(out, 200, "application/json", j.toByteArray())
            }
            "/say/ved" -> {                        // 2.8.42: соведущая в эфир по-английски и перевод (кнопки — то же)
                val j = Hub.yazyk.upr(query)
                if (query.isNotEmpty()) Pamyat.zapis("соведущая, язык эфира: $j")
                reply(out, 200, "application/json", j.toByteArray())
            }
            "/knopki" -> reply(out, 200, "application/json",   // 2.8.42: нажатия кнопок моста — ушам шлема
                Hub.knopki.otvet(query["posle"]?.toLongOrNull() ?: -1L, ((query["zhdat"]?.toDoubleOrNull() ?: 0.0) * 1000).toLong()).toByteArray())
            "/say/stop" -> {
                when (query["chto"]) {                 // 2.8.44: ryadom — только перевод, golos — только основной; без chto — всё
                    "ryadom" -> say?.stopRyadom()
                    "golos" -> say?.stopOsnovnoy()
                    else -> say?.stop()
                }
                reply(out, if (say == null) 404 else 200, "application/json", "{\"ok\":${say != null}}".toByteArray())
            }
            "/say/rot" -> {
                val g = say
                val sek = query["sek"]?.toDoubleOrNull()
                if (g == null) reply(out, 404, "text/plain", "no voice".toByteArray())
                else if (sek == null || sek.isNaN() || sek < 0) reply(out, 400, "application/json", "{\"ok\":false}".toByteArray())
                else { g.rot(sek); reply(out, 200, "application/json", "{\"ok\":true}".toByteArray()) }
            }
            "/say/status" -> {
                val g = say
                if (g == null) reply(out, 404, "text/plain", "no voice".toByteArray())
                else reply(out, 200, "application/json",
                    ("{\"playing\":${g.playing},\"govorit\":${g.govorit},\"rezhimy\":$REZHIMY," +
                        "\"naedine\":${Hub.naedine.vkl},\"golos_plusa\":${Hub.naedine.golosPlusa},\"ved\":${Hub.yazyk.json()}}").toByteArray())
            }
            "/klipy", "/klipy/otkryt", "/klipy/zakryt" -> {
                val k = klipy()
                if (k == null) reply(out, 503, "application/json", "{\"oshibka\":\"страница клипов не запущена\"}".toByteArray())
                else reply(out, 200, "application/json; charset=utf-8", when (path) {
                    "/klipy/otkryt" -> k.otkryt().let { r ->              // 2.8.20: и значок айфона на те же 15 минут
                        val dv = if (r.contains("\"ok\":true")) try { kamera()?.dverKlipov(KlipyStranica.SEK) } catch (e: Exception) { null } else null
                        if (dv?.contains("\"adres\"") == true) r.replaceFirst("{", "{\"znachok\":\"http://${MdnsImya.IMYA}:${KameraStranica.PORT}/klipy\",")
                        else r
                    }
                    "/klipy/zakryt" -> k.zakryt()
                    else -> k.status()
                }.toByteArray(Charsets.UTF_8))
            }
            else -> reply(out, 404, "text/plain", "try /frame.jpg, /status or /ear".toByteArray())
        }
    }

    private fun reply(out: OutputStream, code: Int, type: String, body: ByteArray, dop: String = "") {
        val reason = when (code) { 200 -> "OK"; 204 -> "No Content"; 503 -> "Service Unavailable"; else -> "Not Found" }
        out.write(("HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            dop + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }
}
