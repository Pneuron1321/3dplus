package com.questclaude.bridge

import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Смесь гостей: каждый слышит всех, кроме себя; шлем — всех гостей; эфир — всех; фон — с его
 * громкостью игры; заслонка эха; «говорит»; речь для субтитров. Opus — как у браузера (кодирует
 * гость) и обратно (раскодирует гость) — Concentus.
 */
class MikserTest {
    private class Svyaz : Komnata.Svyaz {
        val pakety = mutableListOf<ByteArray>()
        val teksty = mutableListOf<String>()
        override fun tekst(json: String) { teksty += json }
        override fun zakryt(prichina: String) {}
        override fun dvoichnoe(d: ByteArray, vid: Char, key: Boolean) { if (vid == 'a') pakety += d }
    }

    private val kl = Komnata.Klyuchi.iz(null) { }
    private val k = Komnata(kl)
    private val rechi = HashMap<String, Int>()
    @Volatile private var slushaet = false
    private val m = Mikser(k, { g, _, n -> rechi[g] = (rechi[g] ?: 0) + n }, { slushaet })

    private fun gost(imya: String, mikrofon: Boolean = true): Pair<Komnata.Uchastnik, Svyaz> {
        val s = Svyaz()
        val u = k.vhod(s, kl.moder, imya, false, mikrofon)!!
        return u to s
    }

    /** Кодировщик «браузера» гостя: тон частоты f. */
    private class Ton(val f: Double, val amp: Double = 6000.0) {
        val enc = OpusEncoder(48000, 1, OpusApplication.OPUS_APPLICATION_VOIP).apply { bitrate = 48000 }
        var t = 0L
        val out = ByteArray(1500)
        fun paket(): ByteArray {
            val pcm = ShortArray(960) { (amp * sin(2 * PI * f * (t + it) / 48000)).toInt().toShort() }
            t += 960
            val n = enc.encode(pcm, 0, 960, out, 0, out.size)
            return out.copyOf(n)
        }
    }

    /** Мощность частоты f в сигнале (Гёрцель), нормированная. */
    private fun ton(a: ShortArray, f: Double, rate: Int = 48000): Double {
        val w = 2 * PI * f / rate
        val c = 2 * cos(w)
        var s1 = 0.0; var s2 = 0.0
        for (v in a) { val s = v + c * s1 - s2; s2 = s1; s1 = s }
        return sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / a.size
    }

    private fun raskodirovat(pakety: List<ByteArray>): ShortArray {
        val d = OpusDecoder(48000, 1)
        val out = ArrayList<Short>()
        val pcm = ShortArray(960)
        for (p in pakety) {
            assertEquals(11, p[0].toInt())
            val n = d.decode(p, 3, p.size - 3, pcm, 0, 960, false)
            for (i in 0 until n) out += pcm[i]
        }
        return out.toShortArray()
    }

    /** 2.8.45: картинка гостя — с Twitch, на 2 с позади. Звук игры у него — тоже на 2 с позади, голоса — сразу; у соседа всё как было. */
    @Test fun igraPodKartinkuTwitchGolosaSrazu() {
        val (a, sa) = gost("Анна", mikrofon = false)
        val (b, sb) = gost("Боря", mikrofon = false)
        k.sam(a, null, null, 1.0, false, zad = 2000)
        k.sam(b, null, null, 1.0, true)
        assertEquals(2000, a.zadMs)
        val shlem = ShortArray(Mikser.KADR)
        fun ton(f: Double, amp: Double, t: Int) = ShortArray(Mikser.KADR) { (amp * sin(2 * PI * f * (t * 960 + it) / 48000)).toInt().toShort() }
        val tih = ShortArray(Mikser.KADR)
        val vsego = 250                                       // 5 с: игра зазвучала на 1-й секунде, голос — на 3-й
        for (t in 0 until vsego) {
            m.fon(if (t >= 50) ton(700.0, 6000.0, t) else tih, Mikser.KADR)
            m.golos(if (t >= 150) ton(1500.0, 6000.0, t) else tih, Mikser.KADR)
            m.tik(shlem)
        }
        fun nachalo(s: Svyaz, f: Double): Int {               // такт, с которого тон слышен
            val x = raskodirovat(s.pakety)
            return (0 until x.size / 960).first { ton(x.copyOfRange(it * 960, (it + 1) * 960), f) > 800 }
        }
        val igraA = nachalo(sa, 700.0); val igraB = nachalo(sb, 700.0)
        assertEquals("игра у Анны — на 2 с позже, чем у соседа", 100.0, (igraA - igraB).toDouble(), 2.0)
        assertEquals("голос — обоим сразу", nachalo(sb, 1500.0).toDouble(), nachalo(sa, 1500.0).toDouble(), 1.0)
        k.sam(a, null, null, null, null, zad = 99_000)
        assertEquals(Mikser.ZAD_MAKS_MS, a.zadMs)
        k.sam(a, null, null, null, null, zad = -5)
        assertEquals(0, a.zadMs)
    }

    @Test fun kazhdyySlyshitVsehKromeSebya() {
        val (a, sa) = gost("А")
        val (b, sb) = gost("Б")
        val (c, sc) = gost("Слушатель", mikrofon = false)       // модератор без микрофона — тоже слышит
        val ta = Ton(440.0); val tb = Ton(1000.0)
        val shlem = ShortArray(960)
        val shlemVse = ArrayList<Short>()
        val efir = ArrayList<Short>()
        val efirBuf = ShortArray(2048)
        for (i in 0 until 150) {                                   // 3 секунды
            val pa = ta.paket(); m.prinyat(a, i, pa, 0, pa.size)
            val pb = tb.paket(); m.prinyat(b, i, pb, 0, pb.size)
            m.fon(ShortArray(960) { (3000 * sin(2 * PI * 3000.0 * (i * 960 + it) / 48000)).toInt().toShort() }, 960)
            m.tik(shlem, 1000L + i * 20)
            if (i > 20) shlemVse.addAll(shlem.toList())
            if (i % 2 == 0) {                                       // эфир берёт куски по 1024 кадра
                java.util.Arrays.fill(efirBuf, 0)
                m.vEfir(efirBuf, 1024)
                if (i > 20) for (j in 0 until 1024) efir += efirBuf[2 * j]
            }
        }
        val A = raskodirovat(sa.pakety.drop(20)); val B = raskodirovat(sb.pakety.drop(20)); val C = raskodirovat(sc.pakety.drop(20))
        // А слышит Б (1000), не себя (440); Б — наоборот; слушатель — обоих
        assertTrue("А слышит Б", ton(A, 1000.0) > 20 * ton(A, 440.0))
        assertTrue("Б слышит А", ton(B, 440.0) > 20 * ton(B, 1000.0))
        assertTrue(ton(C, 440.0) > 100 && ton(C, 1000.0) > 100)
        // фон (игра) — у всех, громкость игры по умолчанию 0,5
        assertTrue(ton(A, 3000.0) > 100)
        // шлем и эфир — оба гостя, без фона (фон в эфире и так есть, в шлеме — свой звук игры)
        val sh = shlemVse.toShortArray(); val ef = efir.toShortArray()
        assertTrue(ton(sh, 440.0) > 100 && ton(sh, 1000.0) > 100)
        assertTrue(ton(sh, 3000.0) < 5)
        assertTrue(ton(ef, 440.0) > 100 && ton(ef, 1000.0) > 100)
        // говорят оба, третий — нет; речь для субтитров по 320 отсчётов 16 кГц на такт
        assertTrue(a.govorit && b.govorit && !c.govorit)
        assertTrue(rechi["g1"]!! > 100 * 320 && rechi["g2"]!! > 100 * 320)
        assertTrue(m.gostZvuchit(1000L + 150 * 20))
        assertFalse(m.gostZvuchit(1000L + 150 * 20 + 5000))
        assertTrue(m.status().contains("\"opus_proc\""))
    }

    @Test fun gromkostIgryUKazhdogoSvoya() {
        val (a, sa) = gost("Тихо")
        val (b, sb) = gost("Громко")
        k.sam(a, null, null, 0.0, null)
        k.sam(b, null, null, 1.0, null)
        val shlem = ShortArray(960)
        for (i in 0 until 60) {
            m.fon(ShortArray(960) { (4000 * sin(2 * PI * 700.0 * (i * 960 + it) / 48000)).toInt().toShort() }, 960)
            m.tik(shlem, i * 20L)
        }
        val A = raskodirovat(sa.pakety.drop(10)); val B = raskodirovat(sb.pakety.drop(10))
        assertTrue(ton(A, 700.0) < 3)
        assertTrue(ton(B, 700.0) > 300)
    }

    /** 2.8.42 (Александр 24.12): голос гостя — в эфир, только ему в ухо или выключен; кто слышит — по звуку, а не по флагу. */
    @Test fun golosGostyaTriPolozheniya() {
        val (a, sa) = gost("Макс")
        val (b, sb) = gost("Лена")
        val ta = Ton(700.0); val tb = Ton(1300.0)
        val shlem = ShortArray(960); val efirBuf = ShortArray(2048)
        var seq = 0; var t = 0L
        class Itog(val shlem: Double, val efir: Double, val lena: Double, val subtitry: Int, val svetitsya: Boolean)
        fun sekunda(): Itog {
            sb.pakety.clear(); sa.teksty.clear(); sb.teksty.clear(); rechi.clear()
            val sh = ArrayList<Short>(); val ef = ArrayList<Short>()
            for (i in 0 until 60) {
                val pa = ta.paket(); m.prinyat(a, seq, pa, 0, pa.size); val pb = tb.paket(); m.prinyat(b, seq, pb, 0, pb.size); seq++
                m.tik(shlem, t); t += 20
                java.util.Arrays.fill(efirBuf, 0); if (i % 2 == 0) m.vEfir(efirBuf, 1024)
                if (i >= 20) { sh.addAll(shlem.toList()); if (i % 2 == 0) for (j in 0 until 1024) ef += efirBuf[2 * j] }
            }
            return Itog(ton(sh.toShortArray(), 700.0), ton(ef.toShortArray(), 700.0), ton(raskodirovat(sb.pakety.drop(20)), 700.0),
                rechi["g1"] ?: 0, sb.teksty.any { it.contains("govoryat") && it.contains("[${a.id}") || it.contains("govoryat") && it.contains(",${a.id}]") })
        }
        sekunda()
        val e = sekunda()
        assertTrue("в эфире: ${e.shlem} ${e.efir} ${e.lena}", e.shlem > 100 && e.efir > 100 && e.lena > 100 && e.subtitry > 10_000)
        assertTrue(k.upr(null, "golos", a.id, "uho").contains("\"ok\":true")); assertEquals("uho", a.golosKuda)
        sekunda()
        val u = sekunda()
        assertTrue("только ему: в шлеме ${u.shlem}", u.shlem > 100)
        // остаток — просачивание тона Лены в соседнюю частоту, а не голос Макса: сверяем с тем, как он звучал в эфире
        assertTrue("в эфире ${u.efir} против ${e.efir}, у Лены ${u.lena}, субтитры ${u.subtitry}", u.efir < e.efir / 40 && u.lena < 3 && u.subtitry == 0)
        k.upr(null, "golos", a.id, "vykl"); assertEquals("vykl", a.golosKuda)
        sekunda()
        val v = sekunda()
        assertTrue("выключен: ${v.shlem} ${v.efir} ${v.lena}", v.shlem < e.shlem / 40 && v.efir < e.efir / 40 && v.lena < 3)
        k.upr(null, "golos", a.id, "efir")
        sekunda()
        val o = sekunda()
        assertTrue("снова в эфире: ${o.shlem} ${o.efir} ${o.lena}", o.shlem > 100 && o.efir > 100 && o.lena > 100)
        assertTrue("Лену всё это время слышно", ton(raskodirovat(sa.pakety.takeLast(40)), 1300.0) > 100)
    }

    /** 2.8.42: гость «только в ухо» не слышен зрителям и через микрофон шлема; заговорил Александр — микрофон в эфире сразу полный. */
    @Test fun uhoNeProsachivaetsyaCherezMikrofon() {
        val (a, _) = gost("Макс")
        val ta = Ton(700.0); val shlem = ShortArray(960)
        var seq = 0; var t = 0L
        fun takty(n: Int, gromkostMic: Double) { repeat(n) {
            val pa = ta.paket(); m.prinyat(a, seq, pa, 0, pa.size)
            m.mic(ShortArray(320) { i -> (gromkostMic * sin(2 * PI * 700.0 * (seq * 320 + i) / 16000)).toInt().toShort() }, 320)
            seq++; m.tik(shlem, t); t += 20 } }
        takty(60, 300.0)                                             // эхо гостя в микрофоне; гость в эфире — микрофон как есть
        assertEquals(1f, m.micVEfir, 0.001f)
        k.upr(null, "golos", a.id, "uho")
        takty(30, 300.0)
        assertTrue("эхо «только в ухо» в эфире: ${m.micVEfir}", m.micVEfir < 0.06f)
        takty(25, 9000.0)                                            // Александр заговорил сам
        assertEquals(1f, m.micVEfir, 0.001f)
        k.upr(null, "golos", a.id, "efir")
        takty(30, 300.0)
        assertEquals(1f, m.micVEfir, 0.001f)
    }

    /** 2.8.42: перевод соведущей — гостям (и в «🔇 Только голоса»), а в эфире его нет. */
    @Test fun perevodGostyamNoNeVEfir() {
        val (a, sa) = gost("Макс")
        k.sam(a, null, null, 0.0, null)
        assertTrue(m.estGosti())
        m.shepot.dobavit(ShortArray(48000) { (6000 * sin(2 * PI * 900.0 * it / 48000)).toInt().toShort() })   // секунда
        val shlem = ShortArray(960); val shlemVse = ArrayList<Short>(); val efir = ArrayList<Short>(); val efirBuf = ShortArray(2048)
        for (i in 0 until 100) {
            m.tik(shlem, i * 20L); shlemVse.addAll(shlem.toList())
            if (i % 2 == 0) { java.util.Arrays.fill(efirBuf, 0); m.vEfir(efirBuf, 1024); for (j in 0 until 1024) efir += efirBuf[2 * j] }
        }
        val A = raskodirovat(sa.pakety)
        val pervaya = A.copyOfRange(4800, 43200); val vtoraya = A.copyOfRange(57600, 91200)
        assertTrue("гость слышит перевод", ton(pervaya, 900.0) > 500)
        assertTrue("кончился — тишина", ton(vtoraya, 900.0) < 3)
        assertTrue("в эфире перевода нет", ton(efir.toShortArray(), 900.0) < 1)
        assertTrue("в шлем его кладёт голос, а не смесь", ton(shlemVse.toShortArray(), 900.0) < 1)
        // «⚡ Лайт» без Плюса — и перевода не слышно
        val (b, sb) = gost("Лайт")
        k.sam(b, null, null, null, null, null, true, true, false)
        m.shepot.dobavit(ShortArray(48000) { (6000 * sin(2 * PI * 900.0 * it / 48000)).toInt().toShort() })
        for (i in 100 until 150) m.tik(shlem, i * 20L)
        assertTrue(ton(raskodirovat(sb.pakety), 900.0) < 3)
    }

    /** 2.5.3, «🔇 Только голоса»: игра у гостя — ноль, а голос Плюса (вставки эфира) звучит всегда. */
    @Test fun tolkoGolosaPlyusOstaetsya() {
        val (a, sa) = gost("Без наушников")
        k.sam(a, null, null, 0.0, null)
        val shlem = ShortArray(960)
        for (i in 0 until 60) {
            m.fon(ShortArray(960) { (4000 * sin(2 * PI * 700.0 * (i * 960 + it) / 48000)).toInt().toShort() }, 960)
            m.golos(ShortArray(960) { (4000 * sin(2 * PI * 1900.0 * (i * 960 + it) / 48000)).toInt().toShort() }, 960)
            m.tik(shlem, i * 20L)
        }
        val A = raskodirovat(sa.pakety.drop(10))
        assertTrue("игры нет", ton(A, 700.0) < 3)
        assertTrue("Плюс слышен", ton(A, 1900.0) > 300)
        assertTrue("Плюса нет в шлеме гостей", ton(shlem, 1900.0) < 5)
        assertTrue(m.status().contains("\"golos_ms\""))
    }

    /** 2.8.8 «⚡ Лайт»: гость слышит только Александра и Плюса — без игры и других гостей; каждый — своей кнопкой. */
    @Test fun laitTolkoAleksandrIPlus() {
        val (a, sa) = gost("Лайт")
        val (b, _) = gost("Гость")
        k.sam(a, null, null, 1.0, null, lait = true)
        val tb = Ton(440.0)
        val shlem = ShortArray(960)
        fun takty(ot: Int, n: Int) {
            for (i in ot until ot + n) {
                val p = tb.paket(); m.prinyat(b, i, p, 0, p.size)
                m.fon(ShortArray(960) { (4000 * sin(2 * PI * 700.0 * (i * 960 + it) / 48000)).toInt().toShort() }, 960)
                m.golos(ShortArray(960) { (4000 * sin(2 * PI * 1900.0 * (i * 960 + it) / 48000)).toInt().toShort() }, 960)
                m.mic(ShortArray(320) { (3000 * sin(2 * PI * 1000.0 * (i * 320 + it) / 16000)).toInt().toShort() }, 320)
                m.tik(shlem, 50_000L + i * 20)
            }
        }
        takty(0, 80)
        val A = raskodirovat(sa.pakety.drop(30))
        // игра в смесь не кладётся вовсе; на 700 Гц — лишь призвуки кодека от Плюса и Александра (≈ −40 дБ)
        assertTrue("игры нет", ton(A, 700.0) * 50 < ton(A, 1900.0))
        assertTrue("других гостей нет", ton(A, 440.0) < 3)
        assertTrue("Плюс слышен", ton(A, 1900.0) > 300)
        assertTrue("Александр слышен", ton(A, 1000.0) > 300)
        assertTrue(k.status().contains("\"lait\":true"))
        // выключил Александра — его нет, Плюс остался
        k.sam(a, null, null, null, null, aleks = false)
        sa.pakety.clear(); takty(80, 60)
        val A2 = raskodirovat(sa.pakety.drop(15))
        assertTrue(ton(A2, 1000.0) * 50 < ton(A2, 1900.0) && ton(A2, 1900.0) > 300)
        // выключил и Плюса — тишина
        k.sam(a, null, null, null, null, plus = false)
        sa.pakety.clear(); takty(140, 60)
        val A3 = raskodirovat(sa.pakety.drop(15))
        assertTrue(ton(A3, 1000.0) < 3 && ton(A3, 1900.0) < 3)
        // вышел из лайта — снова игра и гости (кнопки лайта на полный режим не влияют)
        k.sam(a, null, null, null, null, lait = false)
        sa.pakety.clear(); takty(200, 60)
        val A4 = raskodirovat(sa.pakety.drop(15))
        assertTrue(ton(A4, 700.0) > 300 && ton(A4, 440.0) > 100 && ton(A4, 1900.0) > 300)
    }

    @Test fun plusSlushaetGostiTishe() {
        val (a, _) = gost("А")
        val t = Ton(500.0)
        val shlem = ShortArray(960)
        var gromko = 0.0; var tiho = 0.0
        for (i in 0 until 100) {
            val p = t.paket(); m.prinyat(a, i, p, 0, p.size)
            slushaet = i >= 50
            m.tik(shlem, i * 20L)
            if (i in 20..45) gromko += ton(shlem, 500.0)
            if (i in 70..95) tiho += ton(shlem, 500.0)
        }
        assertTrue("−18 дБ ≈ в 8 раз", gromko > 6 * tiho)
    }

    @Test fun zaslonkaEha() {
        val (a, sa) = gost("Гость")
        val t = Ton(500.0, amp = 12000.0)
        val shlem = ShortArray(960)
        // эхо: микрофон слышит гостя из динамиков тихо (−26 дБ) — гостю его микрофон глушится
        for (i in 0 until 100) {
            val p = t.paket(); m.prinyat(a, i, p, 0, p.size)
            m.mic(ShortArray(320) { (300 * sin(2 * PI * 200.0 * (i * 320 + it) / 16000)).toInt().toShort() }, 320)
            m.tik(shlem, i * 20L)
        }
        val eho = raskodirovat(sa.pakety.drop(40))
        // Александр говорит громко поверх гостя — микрофон проходит
        sa.pakety.clear()
        for (i in 100 until 200) {
            val p = t.paket(); m.prinyat(a, i, p, 0, p.size)
            m.mic(ShortArray(320) { (6000 * sin(2 * PI * 200.0 * (i * 320 + it) / 16000)).toInt().toShort() }, 320)
            m.tik(shlem, i * 20L)
        }
        val rech = raskodirovat(sa.pakety.drop(40))
        val usilEho = ton(eho, 200.0) / 300
        val usilRech = ton(rech, 200.0) / 6000
        assertTrue("эхо заглушено (${usilEho / usilRech})", usilEho < usilRech * 0.45)
        // заслонка выключена — микрофон как есть
        m.eho = 0f
        sa.pakety.clear()
        for (i in 200 until 300) {
            val p = t.paket(); m.prinyat(a, i, p, 0, p.size)
            m.mic(ShortArray(320) { (300 * sin(2 * PI * 200.0 * (i * 320 + it) / 16000)).toInt().toShort() }, 320)
            m.tik(shlem, i * 20L)
        }
        val bez = raskodirovat(sa.pakety.drop(40))
        assertTrue(ton(bez, 200.0) / 300 > usilRech * 0.8)
    }

    @Test fun zaglushennyyNeSlyshen() {
        val (a, _) = gost("А")
        val (b, sb) = gost("Б")
        val t = Ton(440.0)
        k.upr(null, "zaglushit", a.id)
        val shlem = ShortArray(960)
        for (i in 0 until 60) { val p = t.paket(); m.prinyat(a, i, p, 0, p.size); m.tik(shlem, i * 20L) }
        assertTrue(ton(raskodirovat(sb.pakety.drop(10)), 440.0) < 3)
        assertFalse(a.govorit)
    }

    @Test fun ushelKanalProch() {
        val (a, _) = gost("А")
        val t = Ton(440.0)
        val p = t.paket(); m.prinyat(a, 0, p, 0, p.size)
        assertTrue(m.status().contains("\"id\":${a.id}"))
        m.ushel(a)
        assertFalse(m.status().contains("\"id\":${a.id},"))
    }

    /** 2.7.6, Санёк 25.10: микрофон гостя включён, но он молчит — уши Плюса не глохнут. */
    @Test fun molchashchiyGostNeGlushitUshi() {
        val (a, _) = gost("Тишина")
        val t = Ton(440.0, amp = 20.0)                              // шум комнаты гостя, ≈ −64 дБ
        val shlem = ShortArray(960)
        for (i in 0 until 100) { val p = t.paket(); m.prinyat(a, i, p, 0, p.size); m.tik(shlem, 10_000L + i * 20) }
        assertFalse(a.govorit)
        assertFalse(m.gostZvuchit(10_000L + 100 * 20))
    }

    /** Гость говорит, а Александр говорит громче эха — его «плюс плюс» уши слушают; замолчал — снова бережёмся. */
    @Test fun aleksandrPoverhGostyaSlyshen() {
        val (a, _) = gost("Болтун")
        val t = Ton(440.0)
        val shlem = ShortArray(960)
        for (i in 0 until 50) { val p = t.paket(); m.prinyat(a, i, p, 0, p.size); m.tik(shlem, 10_000L + i * 20) }
        assertTrue("гость говорит — голосом из динамиков не будим", m.gostZvuchit(10_000L + 50 * 20))
        for (i in 50 until 100) {
            val p = t.paket(); m.prinyat(a, i, p, 0, p.size)
            m.mic(ShortArray(320) { (8000 * sin(2 * PI * 300.0 * (i * 320 + it) / 16000)).toInt().toShort() }, 320)
            m.tik(shlem, 10_000L + i * 20)
        }
        assertFalse("Александр говорит сам — слушаем", m.gostZvuchit(10_000L + 100 * 20))
        for (i in 100 until 200) { val p = t.paket(); m.prinyat(a, i, p, 0, p.size); m.tik(shlem, 10_000L + i * 20) }
        assertTrue(m.gostZvuchit(10_000L + 200 * 20))
    }

    /** 2.7.7: тихий гость (−40 дБ) в шлеме выравнивается к речи, громкий — не усиливается. */
    @Test fun tihiyGostGromche() {
        val (a, _) = gost("Тихий")
        val t = Ton(440.0, amp = 400.0)                             // ≈ −41 дБ RMS
        val shlem = ShortArray(960)
        var pik = 0
        for (i in 0 until 200) {
            val p = t.paket(); m.prinyat(a, i, p, 0, p.size); m.tik(shlem, 20_000L + i * 20)
            if (i > 150) pik = maxOf(pik, shlem.maxOf { kotlin.math.abs(it.toInt()) })
        }
        assertTrue("усилили: пик $pik", pik > 400 * 0.8 * 4)
        assertTrue(m.status().contains("\"usil\":"))
        val (b, _) = gost("Громкий")
        val tb = Ton(1000.0, amp = 12000.0)
        for (i in 0 until 100) { val p = tb.paket(); m.prinyat(b, i, p, 0, p.size); m.tik(shlem, 30_000L + i * 20) }
        assertTrue(m.status().contains("\"id\":${b.id},") && Regex("\"id\":${b.id},[^}]*\"usil\":1\\.0").containsMatchIn(m.status()))
    }
}
