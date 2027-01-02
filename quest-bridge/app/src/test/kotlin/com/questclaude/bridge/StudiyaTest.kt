package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class StudiyaTest {
    private fun igrat(ins: Instrument, nota: Int, otschetov: Int, otpustitCherez: Int = Int.MAX_VALUE): FloatArray {
        val out = FloatArray(otschetov)
        val l = FloatArray(1024); val r = FloatArray(1024)
        ins.notaVkl(nota, 1f)
        var o = 0
        while (o < otschetov) {
            val n = minOf(1024, otschetov - o)
            if (o <= otpustitCherez && otpustitCherez < o + n) ins.notaVykl(nota)
            l.fill(0f); r.fill(0f)
            ins.dat(l, r, 0, n)
            for (j in 0 until n) out[o + j] = (l[j] + r[j]) / 2
            o += n
        }
        return out
    }

    private fun gercel(x: FloatArray, hz: Double, ot: Int = 0, n: Int = x.size - ot): Double {
        val k = 2 * cos(2 * PI * hz / 48000)
        var q1 = 0.0; var q2 = 0.0
        for (i in ot until ot + n) { val q0 = k * q1 - q2 + x[i]; q2 = q1; q1 = q0 }
        return sqrt(maxOf(q1 * q1 + q2 * q2 - k * q1 * q2, 0.0)) / n
    }

    private fun pik(x: FloatArray) = x.maxOf { abs(it) }

    @Test fun shumOdinakovyjSOdnimZernom() {
        val a = Shum(7); val b = Shum(7)
        repeat(1000) { val x = a.dalshe(); assertEquals(x, b.dalshe(), 0f); assertTrue(x >= -1f && x < 1f) }
    }

    @Test fun vsePresetyZvuchatBezNanIZatihayut() {
        for (p in Presety.vse) {
            val ins = p.sozdat()
            val nota = when (p.vid) { "bas" -> 45; "akkord" -> 60; else -> 60 }
            val x = igrat(ins, nota, 48000 * 7, 48000)
            assertTrue("${p.id}: NaN", x.none { it.isNaN() || it.isInfinite() })
            assertTrue("${p.id}: тихо (${pik(x)})", pik(x) > 0.05f)
            assertTrue("${p.id}: слишком громко (${pik(x)})", pik(x) < 1.6f)
            assertFalse("${p.id}: не затих за 6 с после отпускания", ins.zvuchit())
        }
    }

    @Test fun basSabNaLya2Rovno110Gc() {
        val x = igrat(Presety.najti("sint:bas-sab")!!.sozdat(), 45, 48000)
        var perehody = 0
        for (i in 4800 + 1 until 43200) if (x[i - 1] < 0 && x[i] >= 0) perehody++
        val hz = perehody / (38400 / 48000.0)
        assertEquals(110.0, hz, 2.0)
    }

    @Test fun bochkaVnizuHetVverhu() {
        val k = igrat(Presety.najti("sint:bochka-panch")!!.sozdat(), 60, 9600)
        assertTrue(gercel(k, 55.0) > 10 * gercel(k, 4000.0))
        val h = igrat(Presety.najti("sint:het-zakrytyj")!!.sozdat(), 60, 4800)
        assertTrue(gercel(h, 9000.0) > 5 * gercel(h, 200.0))
    }

    @Test fun limiterNePuskaetVyshePotolka() {
        val lim = Limiter()
        val l = FloatArray(1024); val r = FloatArray(1024)
        var maks = 0f
        for (b in 0 until 50) {
            for (j in 0 until 1024) { val t = (b * 1024 + j) / 48000.0; l[j] = (4 * sin(2 * PI * 100 * t)).toFloat(); r[j] = l[j] * 0.5f }
            lim.obrabotat(l, r, 0, 1024)
            if (b > 0) for (j in 0 until 1024) maks = maxOf(maks, abs(l[j]), abs(r[j]))
        }
        assertTrue("пик $maks", maks <= 0.8915f)
        assertTrue(maks > 0.8f)
    }

    @Test fun ladIAkkordy() {
        val p = StudiyaProekt()
        assertEquals(45, p.notaBasa(1))
        assertEquals(listOf(57, 60, 64), p.akkord(1).toList())
        assertEquals("i", p.rimskaya(1)); assertEquals("ii°", p.rimskaya(2)); assertEquals("VI", p.rimskaya(6))
        p.tonika = 0; p.lad = "major"
        assertEquals(listOf(60, 64, 67), p.akkord(1).toList())
        assertEquals("vi", p.rimskaya(6))
        assertEquals("до мажор", p.ladImya())
    }

    @Test fun jsonTudaObratno() {
        val p = StudiyaProekt()
        p.bpm = 128; p.sving = 58; p.tonika = 2; p.lad = "dorian"; p.tsep = true; p.uzor = 2
        p.postavit(0, 0, 0, 1); p.postavit(0, 0, 8, 2); p.postavit(3, 7, 15, 1); p.uzory[3].stupen = 7
        p.stroki[2].zvuk = "sint:het-metall"; p.stroki[2].vykl = true; p.stroki[5].pan = -0.5f
        p.presety = listOf(Preset("moy:bas", "Мой бас", "bas", "sint", mapOf("cutoff" to 500f), 0.1f))
        val q = StudiyaProekt()
        assertTrue(q.izJson(p.json()).isEmpty())
        assertEquals(p.json(), q.json())
        assertTrue(p.json().contains("\"kletki\":[\"x.......X.......\""))
    }

    @Test fun jsonNevernoeMimoSPrichinoj() {
        val p = StudiyaProekt()
        val z = p.izJson("{\"bpm\":500,\"lad\":\"blues\",\"tonika\":\"H\",\"presety\":[{\"id\":\"bad\"}]}")
        assertEquals(4, z.size)
        assertEquals(90, p.bpm)
    }

    private fun klikProekt(): StudiyaProekt {
        val p = StudiyaProekt()
        p.presety = listOf(Preset("moy:klik", "Щелчок", "perk", "baraban", mapOf("ton" to 0f, "klik" to 1f, "grom" to 1f)))
        for (r in 0 until 8) p.stroki[r].zvuk = "moy:klik"
        for (r in 1 until 8) p.stroki[r].vykl = true
        p.bpm = 120
        return p
    }

    private fun nachala(x: FloatArray): List<Int> {
        val res = ArrayList<Int>()
        var tiho = 1000
        for (i in x.indices step 2) {
            if (abs(x[i]) > 0.02f) { if (tiho > 500) res += i / 2; tiho = 0 } else tiho++
        }
        return res
    }

    @Test fun shagiTochnoPoOtschetam() {
        val p = klikProekt()
        p.postavit(0, 0, 0, 1); p.postavit(0, 0, 4, 1); p.postavit(0, 0, 8, 1)
        val x = Studiya(StudiyaZvuki(), p).rendrovat(1, false, 0f)
        val n = nachala(x)
        val zad = Limiter.VPERED
        assertEquals(listOf(zad, 24000 + zad, 48000 + zad), n.map { it }.take(3))
        assertEquals(96000 * 2, x.size)                                          // такт 120 BPM = 2 с
    }

    @Test fun svingSdvigaetChetnye() {
        val p = klikProekt()
        p.sving = 75
        p.postavit(0, 0, 0, 1); p.postavit(0, 0, 1, 1)
        val n = nachala(Studiya(StudiyaZvuki(), p).rendrovat(1, false, 0f))
        assertEquals(9000 + Limiter.VPERED, n[1])                                // шестнадцатая 6000 × 1,5
    }

    @Test fun cepochkaIgraetNepustyeUzory() {
        val p = klikProekt()
        p.tsep = true
        p.postavit(0, 0, 0, 1); p.postavit(2, 0, 4, 1)
        assertEquals(listOf(0, 2), p.cepochka())
        val n = nachala(Studiya(StudiyaZvuki(), p).rendrovat(1, false, 0f))
        assertEquals(listOf(Limiter.VPERED, 96000 + 24000 + Limiter.VPERED), n)
    }

    @Test fun rendrPovtoryaetsyaPobitno() {
        val p = StudiyaProekt()
        demoBit(p)
        val a = Studiya(StudiyaZvuki(), p).rendrovat(1, true, 0.5f)
        val q = StudiyaProekt(); q.izJson(p.json())
        val b = Studiya(StudiyaZvuki(), q).rendrovat(1, true, 0.5f)
        assertTrue(a.contentEquals(b))
        assertTrue(pik(a) <= 0.8915f)
        assertTrue(a.none { it.isNaN() })
    }

    @Test fun strazhLicenzij() {
        val l = StudiyaZvuki.Companion::licenziya
        assertEquals("CC0", l("http://creativecommons.org/publicdomain/zero/1.0/"))
        assertEquals("CC0", l("Creative Commons 0"))
        assertEquals("CC-BY", l("https://creativecommons.org/licenses/by/4.0/"))
        assertEquals("CC-BY", l("Attribution"))
        assertEquals("CC-BY-SA", l("CC BY-SA 4.0"))
        assertEquals("своё", l("своё"))
        assertEquals("MIT", l("MIT"))
        assertNull(l("https://creativecommons.org/licenses/by-nc/4.0/"))
        assertNull(l("Attribution NonCommercial"))
        assertNull(l("CC-BY-ND"))
        assertNull(l("Sampling+"))
        assertNull(l("скачал с ютуба"))
        assertNull(l(""))
    }

    @Test fun manifestStrazhIAvtor() {
        val (ok, net) = StudiyaZvuki.razobratManifest("pak1", """{"licenziya":"CC0","zvuki":[
            {"fayl":"a.wav","vid":"bochka"},
            {"fayl":"b.wav","licenziya":"CC BY-NC 4.0","avtor":"x"},
            {"fayl":"c.wav","licenziya":"CC BY 4.0"},
            {"fayl":"d.wav","licenziya":"CC BY 4.0","avtor":"Ivan","ssylka":"https://freesound.org/s/1/","vid":"bas","nota":45},
            {"fayl":"../e.wav"}]}""")
        assertEquals(listOf("pak:pak1/a.wav", "pak:pak1/d.wav"), ok.map { it.id })
        assertEquals(3, net.size)
        assertEquals(45, ok[1].nota)
    }

    @Test fun wavTudaObratnoIPeresChet() {
        val st = FloatArray(4800 * 2) { (sin(it / 2 * 0.05) * 0.5).toFloat() }
        val b = StudiyaWav.zapisat(st)
        val x = StudiyaWav.razobrat(b)!!
        assertEquals(st.size, x.size)
        for (i in st.indices) assertEquals(st[i], x[i], 1e-4f)
        // моно 24 кГц 16 бит → вдвое больше кадров
        val bb = java.nio.ByteBuffer.allocate(44 + 2400 * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + 4800); bb.put("WAVE".toByteArray()); bb.put("fmt ".toByteArray())
        bb.putInt(16); bb.putShort(1); bb.putShort(1); bb.putInt(24000); bb.putInt(48000); bb.putShort(2); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(4800)
        repeat(2400) { bb.putShort(10000) }
        val m = StudiyaWav.razobrat(bb.array())!!
        assertEquals(4800 * 2, m.size)
        assertEquals(10000 / 32768f, m[1001], 1e-4f)
        assertNull(StudiyaWav.razobrat(ByteArray(100)))
    }

    @Test fun pakPrinyatIIgrat() {
        val d = createTempDir("paki")
        try {
            val z = StudiyaZvuki(d)
            assertTrue(z.prinyatManifest("moj-pak", """{"avtor":"Ivan","licenziya":"CC BY 4.0","zvuki":[{"fayl":"udar.wav","imya":"Удар","vid":"perk"}]}""").contains("\"ok\":true"))
            assertTrue(z.prinyatFayl("moj-pak", "chuzhoj.wav", StudiyaWav.zapisat(FloatArray(200))).contains("\"ok\":false"))
            val wav = StudiyaWav.zapisat(FloatArray(9600) { if (it < 4800) 0.5f else 0f })
            assertTrue(z.prinyatFayl("moj-pak", "udar.wav", wav).contains("\"ok\":true"))
            val ist = z.sozdat("pak:moj-pak/udar.wav")
            assertNotNull(ist)
            assertEquals("CC-BY", ist!!.zvuk.licenziya)
            val x = igrat(ist.instr, 60, 4800)
            assertEquals(0.5f * 0.8f, x[1000], 1e-3f)
            // паспорт: строка с паком — в титрах
            val p = StudiyaProekt()
            p.stroki[5].zvuk = "pak:moj-pak/udar.wav"; p.postavit(0, 5, 0, 1); p.postavit(0, 0, 0, 1)
            val s = Studiya(z, p)
            val pas = s.pasport("t.m4a", 2.7, 1)
            assertTrue(pas, pas.contains("Звук «Удар» — Ivan (CC-BY)"))
            assertTrue(pas.contains("своё + звуки паков"))
            assertTrue(z.udalitPak("moj-pak"))
            assertNull(z.sozdat("pak:moj-pak/udar.wav"))
        } finally { d.deleteRecursively() }
    }

    @Test fun pasportVsyoSvoe() {
        val p = StudiyaProekt(); demoBit(p)
        val pas = Studiya(StudiyaZvuki(), p).pasport("x.m4a", 10.0, 1)
        assertTrue(pas.contains("100 % своё: синтез моста"))
        assertTrue(pas.contains("\"titry\":[]"))
    }

    @Test fun neizvestnyjZvukZamenyaetsya() {
        val p = StudiyaProekt(); p.stroki[0].zvuk = "pak:net/net.wav"
        val s = Studiya(StudiyaZvuki(), p)
        assertFalse(s.gotova)                                      // 2.8.23: лениво — до первого «▶» ничего не собрано
        assertEquals("pak:net/net.wav", p.stroki[0].zvuk)
        val z = s.sverit()
        assertEquals(1, z.size)
        assertEquals("sint:bochka-panch", p.stroki[0].zvuk)
        assertTrue(s.gotova)
    }

    @Test fun studiyaLenivaya() {
        val s = Studiya(StudiyaZvuki())
        assertFalse(s.gotova); assertFalse(s.zvuchit())
        assertEquals("Бочка «Панч»", s.zvukStroki(0)?.imya)          // описание есть и без инструментов
        s.proba(0)
        assertTrue(s.gotova); assertTrue(s.zvuchit())
    }

    @Test fun vFonMiksStudiyaZvuchit() {
        val m = FonMiks()
        demoBit(m.studiya.proekt)
        m.studiya.sverit()
        val sh = ShortArray(2 * 1024)
        assertEquals(0, m.vzyat(1024, sh, null, false, false))
        m.studiya.pusk()
        var maks = 0
        repeat(20) { assertEquals(1024, m.vzyat(1024, sh, null, false, false)); maks = maxOf(maks, sh.maxOf { abs(it.toInt()) }) }
        assertTrue(maks > 3000)
        m.studiya.stop()
        var tiho = 0
        repeat(400) { if (m.vzyat(1024, sh, null, false, false) == 0) tiho++ }
        assertTrue(tiho > 0)
        assertFalse(m.studiya.zvuchit())
    }

    @Test fun sborkaDlinaTreka() {
        assertEquals(6, StudiyaSborka.krugov(10.67, null))              // 4 такта 90 BPM — 6 кругов ≈ 64 с
        assertEquals(1, StudiyaSborka.krugov(300.0, null))              // круг длиннее 4 мин — один
        assertEquals(22, StudiyaSborka.krugov(10.67, 50))               // просили 50 — не длиннее 4 мин
    }

    /** Демо для ушей Александра и стенда слуха: WAV в build/studiya-demo. */
    @Test fun demoFayly() {
        val d = File("build/studiya-demo"); d.mkdirs()
        val p = StudiyaProekt(); demoBit(p)
        val s = Studiya(StudiyaZvuki(), p)
        File(d, "demo-bit.wav").writeBytes(StudiyaWav.zapisat(s.rendrovat(2, true, 2f)))
        for (vid in Presety.VIDY) {
            val sp = Presety.vse.filter { it.vid == vid }
            val out = FloatArray(48000 * 2 * sp.size)
            sp.forEachIndexed { i, pr ->
                val nota = if (vid == "bas") 45 else if (vid == "akkord") 57 else 60
                val ins = pr.sozdat()
                val x = if (vid == "akkord") {
                    val o = FloatArray(48000); val l = FloatArray(1024); val r = FloatArray(1024)
                    for (n in listOf(57, 60, 64)) ins.notaVkl(n, 0.8f)
                    var k = 0
                    while (k < 48000) { val n = minOf(1024, 48000 - k); if (k == 24576) ins.vsyoVykl(); l.fill(0f); r.fill(0f); ins.dat(l, r, 0, n); for (j in 0 until n) o[k + j] = (l[j] + r[j]) / 2; k += n }
                    o
                } else igrat(ins, nota, 48000, 24000)
                for (j in 0 until 48000) { out[2 * (i * 48000 + j)] = x[j]; out[2 * (i * 48000 + j) + 1] = x[j] }
            }
            File(d, "zvuki-$vid.wav").writeBytes(StudiyaWav.zapisat(out))
        }
    }

    companion object {
        /** Лоу-фай бит 90: бочка, малый, хэты, хлопок, бас и щипок — ход i–VI–iv–v (цепь A–D). */
        fun demoBit(p: StudiyaProekt) {
            p.izJson("""{"bpm":90,"sving":56,"tonika":"A","lad":"minor","tsep":true,"uzory":{
              "A":{"stupen":1,"kletki":["x.....x...x.....","....x.......x...","x.x.x.x.x.x.x.xX","..............x.","............x...","................","x.....x...x.....","x.......x......."]},
              "B":{"stupen":6,"kletki":["x.....x...x.....","....x.......x...","x.x.x.x.x.x.x.x.","..............x.","................","................","x.....x...x.....","x.......x......."]},
              "C":{"stupen":4,"kletki":["x.....x...x..x..","....x.......x...","x.x.x.x.x.x.x.xX","..............x.","............x...","................","x.....x...x.....","x.......x......."]},
              "D":{"stupen":5,"kletki":["x.....x...x.....","....x.......x..x","x.x.x.x.x.x.x.x.","......x.......x.","............x...","..........x...x.","x.....x...x...x.","x.......x......."]}}}""")
        }
    }
}
