package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 2.8.32, дирижёр S1–S3 (Александр 14–15.12: «три студии и дирижёр… части не должны съедаться»): команды ждут такта и
 * звучат с точностью до отсчёта; переходы; сцены; план по тактам; лист под другой темп; дорожки выключаются.
 */
class DirizherTest {
    private val rate = Dsp.RATE
    private val bpm = 120.0
    private val takt = (rate * 240.0 / bpm).roundToInt()          // 96 000

    /** Лист: [taktov] тактов, тон [hz] с громкостью [a] (в масштабе short). */
    private fun list(imya: String, hz: Double, taktov: Int = 2, a: Double = 8000.0, bpmL: Double? = null, dorog: Int = 1): Dirizher.List {
        val t = ((rate * 240.0 / (bpmL ?: bpm)) * taktov).roundToInt()
        val d = (0 until dorog).map { k ->
            Dirizher.Doroga.iz("$imya-$k", ShortArray(t * 2) { i -> (a * sin(2 * PI * hz * (k + 1) * (i / 2) / rate)).toInt().toShort() })
        }
        return Dirizher.List(imya, d, bpmL)
    }

    private fun igrat(d: Dirizher, kadrov: Int, blok: Int = 1024): Pair<FloatArray, FloatArray> {
        val l = FloatArray(kadrov); val r = FloatArray(kadrov)
        var o = 0
        while (o < kadrov) {
            val n = minOf(blok, kadrov - o)
            val bl = FloatArray(n); val br = FloatArray(n)
            d.dat(bl, br, n)
            bl.copyInto(l, o); br.copyInto(r, o); o += n
        }
        return l to r
    }

    /** Первый отсчёт после [ot], где громкость окна 64 отсчёта выше порога. */
    private fun nachaloZvuka(x: FloatArray, ot: Int, porog: Float = 500f): Int {
        var i = ot
        while (i < x.size) { if (abs(x[i]) > porog) return i; i++ }
        return -1
    }

    private fun rms(x: FloatArray, ot: Int, n: Int): Double { var s = 0.0; for (i in ot until ot + n) s += x[i].toDouble() * x[i]; return Math.sqrt(s / n) }

    @Test fun pervyjSrazuVtorojNaTakte() {
        val d = Dirizher(); d.upr(mapOf("bpm" to "120"))
        d.polozhit(0, 0, list("A", 220.0)); d.polozhit(1, 0, list("B", 330.0))
        assertFalse(d.zvuchit())
        d.igraj(0, 0)                                                         // всё молчит — сразу
        val (l1, _) = igrat(d, 30_000)
        assertTrue(nachaloZvuka(l1, 0) < 50)
        d.igraj(1, 0)                                                         // S2 — со второго такта, ровно на 96 000
        igrat(d, takt - 30_000 - 1000)
        assertEquals(-1, d.studii[1].igraet)                                  // ещё ждёт такта
        assertEquals(listOf("такт 2 — S2 лист 1"), d.ozhidaet)
        igrat(d, 2000)
        assertEquals(0, d.studii[1].igraet)
    }

    @Test fun tochnoNaGraniceTakta() {
        val d = Dirizher(); d.upr(mapOf("bpm" to "120"))
        d.polozhit(0, 0, list("A", 220.0, a = 3000.0)); d.polozhit(1, 0, list("B", 2000.0, a = 9000.0))
        d.igraj(0, 0); igrat(d, 12_345)                                       // посреди первого такта
        d.igraj(1, 0)
        assertEquals(-1, d.studii[1].igraet)
        val (l, _) = igrat(d, takt * 2, blok = 777)                          // блоки неровные — всё равно точно
        // S2 (громче, 2 кГц) входит ровно на отсчёте 96 000 от пуска, т. е. 96 000 − 12 345 от начала этой записи
        val ozhid = takt - 12_345
        assertTrue(d.studii[1].igraet == 0)
        val pered = rms(l, ozhid - 600, 500); val posle = rms(l, ozhid + 50, 500)
        assertTrue("до такта $pered, после $posle", posle > pered * 2.2)
        assertTrue(d.ozhidaet.isEmpty())
        // до отсчёта: вычтем S1 (220 Гц с пуска) — S2 вступает ровно на границе, ни отсчётом раньше или позже
        fun s1(i: Int) = (3000.0 * sin(2 * PI * 220 * ((12_345 + i) % (takt * 2)) / rate)).toInt().toFloat()
        fun s2(k: Int) = (9000.0 * sin(2 * PI * 2000 * k / rate)).toInt().toFloat()
        for (k in -3 until 0) assertEquals("отсчёт $k до такта", 0f, l[ozhid + k] - s1(ozhid + k), 1.5f)
        for (k in 1..5) assertEquals("отсчёт $k после такта", s2(k), l[ozhid + k] - s1(ozhid + k), 1.5f)
    }

    @Test fun planPoTaktamNeSedaetChasti() {
        val d = Dirizher()
        d.polozhit(0, 0, list("A", 220.0)); d.polozhit(1, 0, list("B", 330.0)); d.polozhit(2, 1, list("C", 440.0))
        val z = d.plan("""{"imya":"проба","bpm":120,"sceny":{"1":{"S1":1},"2":{"S1":1,"S2":1},"3":{"S3":2}},
            "shagi":[{"takt":1,"scena":1},{"takt":3,"scena":2},{"takt":5,"scena":3},{"takt":7,"stop":"vse"}]}""")
        assertEquals(emptyList<String>(), z)
        assertEquals("проба", d.planImya)
        val sost = ArrayList<String>()
        for (k in 0 until 8 * 4) { igrat(d, takt / 4, blok = 1000); sost += d.studii.joinToString("") { if (it.igraet >= 0) "${it.igraet + 1}" else "-" } }
        assertEquals("1--", sost[0]); assertEquals("1--", sost[7])           // такты 1–2: сцена 1
        assertEquals("11-", sost[8]); assertEquals("11-", sost[15])          // такты 3–4: сцена 2
        assertEquals("--2", sost[16]); assertEquals("--2", sost[23])         // такты 5–6: сцена 3 (S3 лист 2)
        assertEquals("---", sost[24])                                        // такт 7: стоп
        assertEquals("", d.planImya)
    }

    @Test fun perehodKrossIFiltr() {
        for (vid in listOf("kross", "filtr", "sloy", "udarnye", "eho", "obryv")) {
            val d = Dirizher(); d.upr(mapOf("bpm" to "120"))
            d.polozhit(0, 0, list("A", 220.0)); d.polozhit(1, 0, list("B", 330.0, dorog = 2))
            d.igraj(0, 0); igrat(d, 1000)
            d.perehod(1, 0, 2, vid)
            igrat(d, takt - 1000 + takt / 2)                                 // переход идёт: полтакта из двух
            assertEquals(vid, 0, d.studii[1].igraet)
            val s1 = d.studii[0].igraet
            when (vid) {
                "obryv", "eho" -> assertEquals(vid, -1, s1)
                else -> assertEquals(vid, 0, s1)                             // ещё уходит
            }
            igrat(d, takt + takt / 2 + 1024)
            assertEquals("$vid: S1 в конце молчит", -1, d.studii[0].igraet)
            assertEquals(0, d.studii[1].igraet)
            assertTrue(vid, d.zvuchit())
        }
    }

    @Test fun ehoZvuchitPosleObryva() {
        val d = Dirizher(); d.upr(mapOf("bpm" to "120"))
        d.polozhit(0, 0, list("A", 220.0)); d.polozhit(1, 0, list("B", 330.0, a = 0.0))   // S2 — тишина: слышно только эхо
        d.igraj(0, 0); igrat(d, takt - 10)
        d.perehod(1, 0, 2, "eho")
        val (l, _) = igrat(d, takt)
        assertTrue("эхо после такта", rms(l, 20_000, 4000) > 300)
        val (l2, _) = igrat(d, takt * 2)
        assertTrue("эхо затухло", rms(l2, takt * 2 - 4000, 4000) < 5)
    }

    @Test fun listPodDrugojTempIDorogaVykl() {
        val d = Dirizher(); d.upr(mapOf("bpm" to "120"))
        d.polozhit(0, 0, list("A", 220.0, taktov = 1, bpmL = 60.0, dorog = 2))   // считан под 60 — играется вдвое быстрее
        assertEquals(1, d.studii[0].listy[0]!!.taktov())
        d.igraj(0, 0); igrat(d, takt / 2)
        assertEquals(takt / 2 * 2.0, d.studii[0].poz, 2.0)
        assertTrue(d.upr(mapOf("doroga" to "S1", "list" to "1", "n" to "2", "vykl" to "1")).isEmpty())
        assertTrue(d.studii[0].listy[0]!!.dorogi[1].vykl)
        assertTrue(d.upr(mapOf("doroga" to "S1", "list" to "1", "n" to "9", "vykl" to "1")).isNotEmpty())
    }

    @Test fun komandyIOshibki() {
        val d = Dirizher()
        assertTrue(d.upr(mapOf("igraj" to "S1", "list" to "1")).single().contains("пуст"))
        assertTrue(d.upr(mapOf("igraj" to "S7")).isNotEmpty())
        assertTrue(d.upr(mapOf("perehod" to "S2", "vid" to "вжух")).single().contains("вид перехода"))
        assertTrue(d.upr(mapOf("scena" to "5")).single().contains("сцены 5 нет"))
        assertTrue(d.upr(mapOf("bpm" to "500")).isNotEmpty())
        assertTrue(d.plan("[1,2]").isNotEmpty())
        assertTrue(d.plan("""{"shagi":[{"scena":1}]}""").isNotEmpty())
        assertEquals(1, d.kvantIz("takt")); assertEquals(4, d.kvantIz("fraza")); assertEquals(0, d.kvantIz("srazu"))
        assertEquals(1, d.studiyaIz("s2")); assertEquals(2, d.studiyaIz("3"))
        d.upr(mapOf("grom" to "S2", "v" to "0.5")); assertEquals(0.5f, d.studii[1].grom, 1e-6f)
        d.upr(mapOf("filtr" to "S3", "v" to "-2")); assertEquals(-1f, d.studii[2].filtr, 1e-6f)
        val j = d.json()
        assertTrue(j, j.contains("\"studii\":[{\"imya\":\"S1\"") && j.contains("\"listy\":[null,null,null,null]"))
        assertTrue(Json.obekt(j) != null)
    }

    @Test fun filtrRuchkojGasitVerh() {
        val d = Dirizher(); d.upr(mapOf("bpm" to "120"))
        d.polozhit(0, 0, list("A", 5000.0))
        d.igraj(0, 0); val (l0, _) = igrat(d, 20_000)
        d.upr(mapOf("filtr" to "S1", "v" to "-0.9"))
        val (l1, _) = igrat(d, 20_000)
        assertTrue(rms(l1, 10_000, 8000) < rms(l0, 10_000, 8000) / 10)
    }

    @Test fun nagruzkaMalaya() {
        val d = Dirizher(); d.upr(mapOf("bpm" to "120"))
        for (s in 0 until 3) d.polozhit(s, 0, list("L$s", 200.0 + s * 50, taktov = 4, dorog = 4))
        for (s in 0 until 3) d.igraj(s, 0)
        d.upr(mapOf("filtr" to "S2", "v" to "0.5"))
        igrat(d, rate)                                                        // прогрев
        val t0 = System.nanoTime(); igrat(d, rate * 20)
        val ms = (System.nanoTime() - t0) / 1e6
        assertTrue("20 с трёх студий по 4 дорожки — $ms мс", ms < 2500)
    }

    /** HTTP моста: дорожка — сырой 48 кГц стерео s16le, лист собирается по дорожкам; план; ошибки — замечаниями. */
    @Test fun fonPrinimaetDorogiIPlan() {
        val dir = java.io.File.createTempFile("fon", "").apply { delete(); mkdirs(); deleteOnExit() }
        val f = Fon(dir, java.io.File(dir, "fon-nastroyki"))
        fun syroj(sek: Double, hz: Double): ByteArray {
            val n = (rate * sek).toInt(); val b = java.nio.ByteBuffer.allocate(n * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until n) { val v = (6000 * sin(2 * PI * hz * i / rate)).toInt().toShort(); b.putShort(v); b.putShort(v) }
            return b.array()
        }
        var o = Json.obekt(f.dirizher("/dirizher/zagruzit", mapOf("studiya" to "S2", "list" to "3", "doroga" to "1", "imya" to "дроп%202",
            "imya_dorogi" to "bochka", "bpm" to "130", "novyj" to "1"), syroj(240.0 / 130 * 2, 55.0)))!!
        assertEquals(true, o["ok"])
        f.dirizher("/dirizher/zagruzit", mapOf("studiya" to "S2", "list" to "3", "doroga" to "2", "imya_dorogi" to "bas"), syroj(240.0 / 130 * 2, 110.0))
        val l = f.miks.dirizher.studii[1].listy[2]!!
        assertEquals("дроп 2", l.imya); assertEquals(listOf("bochka", "bas"), l.dorogi.map { it.imya }); assertEquals(2, l.taktov()); assertEquals(130.0, l.bpm!!, 1e-9)
        o = Json.obekt(f.dirizher("/dirizher/zagruzit", mapOf("studiya" to "S9", "list" to "1"), syroj(1.0, 100.0)))!!
        assertEquals(false, o["ok"])
        o = Json.obekt(f.dirizher("/dirizher/zagruzit", mapOf("studiya" to "S1", "list" to "1"), ByteArray(100)))!!
        assertTrue(o["zamechaniya"].toString().contains("сырой звук"))
        o = Json.obekt(f.dirizher("/dirizher/plan", mapOf(), """{"imya":"трек","bpm":130,"sceny":{"1":{"S2":3}},"shagi":[{"takt":1,"scena":1},{"takt":3,"stop":"vse"}]}""".toByteArray()))!!
        assertEquals(true, o["ok"])
        assertTrue(f.miks.dirizher.zvuchit())
        o = Json.obekt(f.dirizher("/dirizher", mapOf("perehod" to "S1", "vid" to "%D0%B2%D0%B6%D1%83%D1%85"), null))!!   // URL-кодировано
        assertEquals(false, o["ok"])
        val j = f.dirizher("/dirizher", mapOf(), null)
        assertTrue(j, j.contains("\"imya\":\"дроп 2\"") && j.contains("\"bpm\":130.0"))
        assertEquals(130.0, f.miks.dirizher.bpm, 1e-9)
    }
}
