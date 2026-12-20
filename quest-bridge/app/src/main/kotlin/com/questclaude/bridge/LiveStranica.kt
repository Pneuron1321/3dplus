package com.questclaude.bridge

import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Эфир по ссылке в домашней Wi-Fi (2.8.31) — для источника «Ссылка» в TikTok LIVE Studio (встроенный браузер, как
 * Browser Source в OBS) и для VLC на ноутбуке. Ключа TikTok у Александра нет, напрямую TikTok наш поток не принял
 * (проба 2.8.31-tt, 12.12) — Live Studio сама возьмёт картинку со звуком с этой страницы.
 *
 *   GET /tiktok  (и /, /live) -> страница: во весь экран <video> — тот же эфир, что уходит на Twitch (H.264 + AAC),
 *                                 проигрыватель mpegts.js (assets/live, Apache-2.0); нет эфира — ждёт и подключается сама
 *   GET /live.flv              -> поток HTTP-FLV: те же пакеты кодировщика, что площадкам (второй раз ничего не сжимается)
 *   GET /mpegts.js             -> проигрыватель для страницы (без интернета)
 *   GET /kadr.jpg, /live.mjpg  -> кадр «глаз» Плюса (2 к/с, 768 точек) — для проверки, не для эфира
 *
 * Только ЧТЕНИЕ: ключей и управления здесь нет (в отличие от FrameServer — тот слушает лишь localhost). Каждый зритель —
 * свой отправщик (Otpravka) со своей очередью: медленная Wi-Fi сбрасывает его очередь до ключевого кадра и площадкам
 * не мешает. Обычная JVM — проверяется на столе (LiveStranicaTest; поток — настоящим ffmpeg и Chromium).
 */
class LiveStranica(
    private val kadr: () -> ByteArray?,
    private val potok: () -> Istochnik? = { null },
    private val fayl: (String) -> ByteArray? = { null },
    private val port: Int = PORT,
    private val bind: InetAddress? = null,
    private val fps: Int = 10,
    private val son: (Long) -> Unit = { Thread.sleep(it) },
) {
    /** Откуда зрителю брать эфир: площадки эфира (Ploshchadki) — тот же кодировщик; нет эфира — null. */
    interface Istochnik {
        fun dobavit(o: Otpravka)
        fun ubrat(o: Otpravka)
        /** Ключевой кадр у кодировщика (новый зритель видит картинку сразу, а не через 2 с). */
        fun klyuchevoy()
    }

    @Volatile private var server: ServerSocket? = null
    @Volatile private var priyom: Thread? = null
    private val zriteli = AtomicInteger(0)

    val rabotaet: Boolean get() = server?.isClosed == false
    /** Сколько сейчас смотрят поток по ссылке (Live Studio, VLC…). */
    val smotryat: Int get() = zriteli.get()

    @Synchronized fun start() {
        if (server != null) return
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(bind, port))
        server = s
        priyom = thread(name = "live-stranica", isDaemon = true) {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: IOException) { break }
                thread(name = "live-otvet", isDaemon = true) { try { c.use { obsluzhit(it) } } catch (e: Exception) { } }
            }
        }
    }

    @Synchronized fun stop() {
        try { server?.close() } catch (e: IOException) { }
        server = null; priyom = null
    }

    private fun obsluzhit(c: Socket) {
        c.soTimeout = 15_000
        c.tcpNoDelay = true
        val vhod = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val first = vhod.readLine() ?: return
        while (true) { val l = vhod.readLine() ?: break; if (l.isEmpty()) break }    // заголовки — не нужны
        val put = first.split(' ').getOrNull(1)?.substringBefore('?') ?: "/"
        val out = c.getOutputStream()
        when (put) {
            "/", "/live", "/tiktok" -> text(out, 200, "text/html; charset=utf-8", STRANICA)
            "/mpegts.js" -> {
                val b = fayl("live/mpegts.js")
                if (b == null) text(out, 404, "text/plain; charset=utf-8", "нет проигрывателя")
                else { nagolovki(out, 200, "application/javascript", b.size); out.write(b); out.flush() }
            }
            "/live.flv" -> flv(c, out)
            "/kadr.jpg" -> {
                val j = kadr()
                if (j == null) text(out, 503, "text/plain; charset=utf-8", "эфир не идёт — кадра пока нет")
                else { nagolovki(out, 200, "image/jpeg", j.size); out.write(j); out.flush() }
            }
            "/live.mjpg" -> mjpeg(out)
            else -> text(out, 404, "text/plain; charset=utf-8", "нет такой страницы")
        }
    }

    /** Поток HTTP-FLV: свой отправщик на зрителя, живёт, пока зритель читает и идёт тот же эфир. */
    private fun flv(c: Socket, out: OutputStream) {
        val ist = potok() ?: return text(out, 503, "text/plain; charset=utf-8", "эфир не идёт — начни эфир, страница подключится сама")
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/x-flv\r\nCache-Control: no-cache, no-store\r\n" +
            "Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
        val k = FlvKanal(out)
        var vydan = false
        val o = Otpravka({
            if (vydan) throw IOException("зритель ушёл")       // второй раз не подключаемся: зритель переподключится сам
            vydan = true; k
        }, { ist.klyuchevoy() }, PAUZA_MS, LIMIT)
        zriteli.incrementAndGet()
        ist.dobavit(o)
        o.start()
        // 2.8.36: ушедшего зрителя видно по концу его потока (read = -1), а не только по сбою записи — иначе, пока
        // кадров нет (очередь пуста), отправщик ушедшего висел (и стенд то проходил, то нет)
        val vh = c.getInputStream()
        c.soTimeout = KAK_TAM_MS.toInt()
        try {
            while (k.alive && rabotaet && potok() === ist && !c.isClosed) {
                val r = try { vh.read() } catch (e: java.net.SocketTimeoutException) { 0 } catch (e: IOException) { -1 }
                if (r < 0) break
            }
        } finally {
            ist.ubrat(o)
            o.stop()
            zriteli.decrementAndGet()
        }
    }

    /** Поток MJPEG: кадр «глаз» ~fps раз в секунду, пока жив сокет. */
    private fun mjpeg(out: OutputStream) {
        val zag = ("HTTP/1.1 200 OK\r\n" +
            "Content-Type: multipart/x-mixed-replace; boundary=$GRANICA\r\n" +
            "Cache-Control: no-cache, no-store\r\nConnection: close\r\nPragma: no-cache\r\n\r\n")
        out.write(zag.toByteArray(Charsets.ISO_8859_1)); out.flush()
        val pauza = (1000L / fps.coerceIn(1, 30))
        var proshlo: ByteArray? = null
        while (true) {
            val j = kadr()
            if (j != null && j !== proshlo) {
                val chast = ("--$GRANICA\r\nContent-Type: image/jpeg\r\nContent-Length: ${j.size}\r\n\r\n")
                out.write(chast.toByteArray(Charsets.ISO_8859_1))
                out.write(j); out.write(KONEC)
                out.flush()
                proshlo = j
            }
            son(pauza)
        }
    }

    private fun nagolovki(out: OutputStream, kod: Int, tip: String, dlina: Int) {
        out.write(("HTTP/1.1 $kod ${if (kod == 200) "OK" else "X"}\r\nContent-Type: $tip\r\n" +
            "Content-Length: $dlina\r\nCache-Control: no-cache, no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
    }

    private fun text(out: OutputStream, kod: Int, tip: String, telo: String) {
        val b = telo.toByteArray(Charsets.UTF_8)
        nagolovki(out, kod, tip, b.size); out.write(b); out.flush()
    }

    companion object {
        const val PORT = 8773
        /** Очередь зрителя (пакетов): Wi-Fi не успевает — сброс до ключевого кадра, а не секунды задержки. */
        const val LIMIT = 240
        private const val PAUZA_MS = 500L
        private const val KAK_TAM_MS = 500L
        private const val GRANICA = "kadr"
        private val KONEC = "\r\n".toByteArray(Charsets.ISO_8859_1)

        /** Полная ссылка для Live Studio по адресу шлема в Wi-Fi; нет Wi-Fi — null. */
        fun ssylka(ip: String?): String? = ip?.let { "http://$it:$PORT/tiktok" }

        /**
         * Страница для источника «Ссылка». Без надписей в кадре, пока всё хорошо: только видео во весь экран.
         * Нет эфира / обрыв — тёмный экран со строкой «жду эфир» и переподключение раз в 2 с; картинка встала на 5 с —
         * переподключение. Браузер не пускает звук без нажатия — играет без звука и сверху просит нажать (видно в
         * превью Live Studio). Браузер без H.264 — так и пишет (ссылка в этой программе не сработает).
         * ?diag — строка проверки внизу (кадры, потери, задержка, звук).
         */
        val STRANICA = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Эфир Плюса</title>
<style>
html,body{margin:0;background:#000;height:100%;overflow:hidden}
video{display:block;width:100vw;height:100vh;object-fit:contain;background:#000}
.s{position:fixed;left:0;right:0;font:600 22px/1.4 sans-serif;color:#ccc;text-align:center;padding:8px}
#st{top:45%}#zv{top:0;background:#b00;color:#fff;cursor:pointer;display:none}
#dg{bottom:0;font-size:14px;text-align:left;color:#7f7;background:rgba(0,0,0,.6);display:none}
</style></head><body>
<video id="v" autoplay playsinline></video>
<div id="st" class="s">Жду эфир…</div>
<div id="zv" class="s">ЗВУК ВЫКЛЮЧЕН БРАУЗЕРОМ — нажми на картинку</div>
<div id="dg" class="s"></div>
<script src="/mpegts.js"></script>
<script>
var v=document.getElementById('v'),st=document.getElementById('st'),zv=document.getElementById('zv'),dg=document.getElementById('dg');
var diag=location.search.indexOf('diag')>=0,pl=null,poslT=-1,stoit=0,pereposl=0;
if(diag)dg.style.display='block';
function pishi(t){st.textContent=t;st.style.display=t?'block':'none';}
function umeet(){return !!(window.mpegts&&mpegts.getFeatureList().mseLivePlayback&&window.MediaSource&&
  MediaSource.isTypeSupported('video/mp4; codecs="avc1.640028"'));}
function ubrat(){if(pl){try{pl.pause();pl.unload();pl.detachMediaElement();pl.destroy();}catch(e){}pl=null;}}
function zanovo(prichina){ubrat();pishi(prichina||'Жду эфир…');clearTimeout(pereposl);pereposl=setTimeout(start,2000);}
function zvukVidno(){zv.style.display=v.muted?'block':'none';}
function igrat(){
  v.muted=false;var p=v.play();
  if(p&&p.then)p.then(zvukVidno,function(){v.muted=true;v.play().catch(function(){});zvukVidno();});
}
function start(){
  if(!umeet()){pishi('Этот браузер не умеет видео H.264 — ссылка здесь не сработает.');return;}
  ubrat();poslT=-1;stoit=0;
  pl=mpegts.createPlayer({type:'flv',isLive:true,hasAudio:true,hasVideo:true,url:'/live.flv'},
    {enableStashBuffer:false,lazyLoad:false,liveBufferLatencyChasing:true,liveBufferLatencyMaxLatency:1.5,
     liveBufferLatencyMinRemain:0.4,autoCleanupSourceBuffer:true});
  pl.on(mpegts.Events.ERROR,function(){zanovo('Жду эфир…');});
  pl.on(mpegts.Events.LOADING_COMPLETE,function(){zanovo('Эфир прервался — жду…');});
  pl.attachMediaElement(v);pl.load();igrat();
}
v.addEventListener('playing',function(){pishi('');zvukVidno();});
document.addEventListener('click',function(){v.muted=false;v.play().then(zvukVidno,zvukVidno);});
setInterval(function(){
  if(!pl)return;
  var t=v.currentTime;
  if(t===poslT){if(++stoit>=5)zanovo('Картинка встала — подключаюсь заново…');}else{stoit=0;}
  poslT=t;
  if(diag){var q=v.getVideoPlaybackQuality?v.getVideoPlaybackQuality():{};var b=v.buffered.length?v.buffered.end(v.buffered.length-1)-t:0;
    dg.textContent='кадров '+(q.totalVideoFrames||0)+' · потеряно '+(q.droppedVideoFrames||0)+' · задержка '+b.toFixed(2)+
    ' с · '+v.videoWidth+'×'+v.videoHeight+' · звук '+(v.muted?'выкл':'вкл')+' · H.264 '+(umeet()?'да':'нет');}
},1000);
start();
</script></body></html>"""
    }
}

/**
 * Поток FLV в сокет зрителя (2.8.31): заголовок FLV, потом теги — те же полезные нагрузки RTMP (Flv.video/Flv.audio —
 * это и есть тела тегов FLV). Время — от первого ключевого кадра этого зрителя (Otpravka). Обрыв записи — alive=false.
 */
class FlvKanal(private val out: OutputStream) : Otpravka.Kanal {
    @Volatile private var zhiv = true
    @Volatile private var n = 0L

    init {
        pisat(ZAGOLOVOK)
    }

    override fun video(payload: ByteArray, ms: Long) = teg(9, payload, ms)
    override fun audio(payload: ByteArray, ms: Long) = teg(8, payload, ms)
    override val alive: Boolean get() = zhiv
    override val sent: Long get() = n

    override fun close() {
        zhiv = false
        try { out.close() } catch (e: IOException) { }
    }

    private fun teg(tip: Int, d: ByteArray, ms: Long) {
        val t = ms.coerceAtLeast(0)
        val z = ByteArray(11)
        z[0] = tip.toByte()
        z[1] = (d.size ushr 16).toByte(); z[2] = (d.size ushr 8).toByte(); z[3] = d.size.toByte()
        z[4] = (t ushr 16).toByte(); z[5] = (t ushr 8).toByte(); z[6] = t.toByte(); z[7] = (t ushr 24).toByte()
        val dl = 11 + d.size
        val hvost = byteArrayOf((dl ushr 24).toByte(), (dl ushr 16).toByte(), (dl ushr 8).toByte(), dl.toByte())
        pisat(z, d, hvost)
    }

    private fun pisat(vararg chasti: ByteArray) {
        if (!zhiv) throw IOException("зритель ушёл")
        try {
            synchronized(out) { for (c in chasti) out.write(c); out.flush() }
            for (c in chasti) n += c.size
        } catch (e: IOException) {
            zhiv = false
            throw e
        }
    }

    companion object {
        /** «FLV», версия 1, есть звук и видео, длина заголовка 9, PreviousTagSize0 = 0. */
        val ZAGOLOVOK = byteArrayOf(0x46, 0x4C, 0x56, 1, 5, 0, 0, 0, 9, 0, 0, 0, 0)
    }
}
