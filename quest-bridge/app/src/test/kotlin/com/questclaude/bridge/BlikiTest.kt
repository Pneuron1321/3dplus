package com.questclaude.bridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

/** 2.8.27 блики на зелёном фоне камеры: что ищется, что нет (лицо, шлем, кожа, белая стена), зоны и /efir/fon?blik. */
class BlikiTest {
    private val w = 240
    private val h = 135

    /** Кадр: зелёная ткань; [kraski] — прямоугольники (x, y снизу, ширина, высота) своего цвета. */
    private fun kadr(vararg kraski: Pair<IntArray, IntArray>): ByteArray {
        val b = ByteArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            var c = intArrayOf(62 + (x % 7), 158 + (y % 9), 66)              // зелёный, неровный
            for ((r, cv) in kraski) if (x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3]) c = cv
            val i = (y * w + x) * 4
            b[i] = c[0].toByte(); b[i + 1] = c[1].toByte(); b[i + 2] = c[2].toByte(); b[i + 3] = 255.toByte()
        }
        return b
    }
    private val BELYJ = intArrayOf(246, 246, 218)                               // как в эфире Александра 03.12
    private val KOZHA = intArrayOf(205, 150, 120)
    private val SHLEM = intArrayOf(232, 232, 226)
    private val TOLSTOVKA = intArrayOf(70, 50, 75)

    @After fun chisto() = Oformlenie.zanovo()

    @Test fun nahoditBlikNaFone() {
        val z = Bliki.nayti(kadr(intArrayOf(40, 110, 24, 9) to BELYJ, intArrayOf(80, 100, 6, 5) to intArrayOf(200, 215, 190)), w, h, false, 0.15f)
        assertEquals(2, z.size)
        val a = z[0]                                                             // крупный первым
        assertTrue(a.contentToString(), a[0] <= 40f / w && a[0] + a[2] >= 64f / w && a[1] <= 110f / h && a[1] + a[3] >= 119f / h)
        assertTrue(a[2] < 0.2f && a[3] < 0.15f)                                 // не больше нужного
        val j = Bliki.json(z)
        assertTrue(j, j.contains("\"sverhu\":"))
    }

    @Test fun neTrogaetLicoShlemIKozhu() {
        val z = Bliki.nayti(kadr(
            intArrayOf(90, 0, 70, 60) to TOLSTOVKA,                              // плечи
            intArrayOf(100, 60, 50, 60) to KOZHA,                                // голова
            intArrayOf(105, 90, 40, 14) to SHLEM,                                // белый шлем на лице — вокруг лицо, не фон
            intArrayOf(180, 100, 12, 8) to KOZHA,                                // рука на фоне — кожа
        ), w, h, false, 0.15f)
        assertTrue(z.joinToString { it.contentToString() }, z.isEmpty())
        val stena = Bliki.nayti(kadr(intArrayOf(0, 0, 120, 135) to BELYJ), w, h, false, 0.15f)   // полкадра белого — не блик
        assertTrue(stena.isEmpty())
    }

    @Test fun shejderIPoiskOdnoMerilo() {
        assertTrue(Bliki.blik(246 / 255f, 246 / 255f, 218 / 255f) > 0.9f)
        assertTrue(Bliki.blik(205 / 255f, 150 / 255f, 120 / 255f) < 0.05f)      // кожа
        assertTrue(Bliki.blik(70 / 255f, 50 / 255f, 75 / 255f) < 0.05f)         // тёмная толстовка
        assertTrue(Bliki.blik(62 / 255f, 160 / 255f, 66 / 255f) < 0.05f)        // зелёный — его режет вырез фона
        assertTrue(Bliki.fonnost(62 / 255f, 160 / 255f, 66 / 255f, false) > 0.4f)
    }

    @Test fun zonyVTeksturuISlit() {
        val m = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)   // SurfaceTexture: y наоборот
        val t = Bliki.vTeksture(floatArrayOf(0.1f, 0.6f, 0.2f, 0.1f), m)
        assertEquals(0.1f, t[0], 1e-5f); assertEquals(0.3f, t[1], 1e-5f); assertEquals(0.3f, t[2], 1e-5f); assertEquals(0.4f, t[3], 1e-5f)
        val s = Bliki.slit(listOf(floatArrayOf(0.1f, 0.1f, 0.1f, 0.1f), floatArrayOf(0.15f, 0.15f, 0.1f, 0.1f), floatArrayOf(0.7f, 0.7f, 0.05f, 0.05f)))
        assertEquals(2, s.size)
        assertEquals(0.15f, s[0][2], 1e-5f)
        assertEquals(2, Bliki.izStroki(Bliki.vStroku(s)).size)
    }

    @Test fun efirFonBlik() {
        val d = java.nio.file.Files.createTempDirectory("bliki").toFile()
        Oformlenie.zagruzit(d)
        assertTrue(Oformlenie.fonUpr(mapOf("blik" to "iskat")).contains("сначала вырежь фон"))
        Oformlenie.fonUpr(mapOf("v" to "zel"))
        assertNotNull(Oformlenie.blikUpr("iskat", 200))                          // камера молчит — честно
        val kadr = kadr(intArrayOf(40, 110, 24, 9) to BELYJ)
        val t = thread { while (true) { Oformlenie.blikZakaz.getAndSet(null)?.let { it(w, h, kadr); return@thread }; Thread.sleep(5) } }
        val o = Oformlenie.fonUpr(mapOf("blik" to "iskat"))
        t.join(2000)
        assertTrue(o, o.contains("\"bliki\":[{") && !o.contains("oshibka"))
        assertEquals(1, Oformlenie.bliki.size)
        assertNull(Oformlenie.blikUpr("70,60,10,10"))                             // своя зона: % слева, сверху, ширина, высота
        assertEquals(2, Oformlenie.bliki.size)
        val moya = Oformlenie.bliki.first { kotlin.math.abs(it[0] - 0.7f) < 1e-4f }
        assertEquals(0.3f, moya[1], 1e-4f)                                       // снизу: 1 − 0,60 − 0,10
        Oformlenie.zanovo(); Oformlenie.zagruzit(d)
        assertEquals(2, Oformlenie.bliki.size)                                   // помнит после перезапуска
        Oformlenie.fonUpr(mapOf("blik" to "vykl"))
        assertEquals(0, Oformlenie.bliki.size)
        d.deleteRecursively()
    }
}
