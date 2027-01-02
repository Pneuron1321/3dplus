package com.questclaude.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** 2.8.42 (Александр 24.12: «обрезать можно, а вернуть назад нельзя»): любой срез камеры возвращается, окно не прыгает. */
class OknoSrezTest {
    private val nol = FloatArray(4)

    /** Видимая картинка в кадре, % (Л, В, П, Н) — так же, как рисует развилка (в точках). */
    private fun vidno(v: Okno.Vid, ar: Float, z: FloatArray): FloatArray {
        val m = Okno.vidimoe(Okno.sdvigObrezki(Okno.mesto(1920, 1080, ar, v), 1920, 1080, v, z), z)
        return floatArrayOf(m[0] / 19.2f, (1080 - m[1] - m[3]) / 10.8f, (m[0] + m[2]) / 19.2f, (1080 - m[1]) / 10.8f)
    }

    private fun sluchay(r: Random): Pair<Okno.Vid, Float> {
        val ar = listOf(16f / 9, 9f / 16, 4f / 3, 1f).random(r)
        val v = if (r.nextInt(3) == 0) Okno.Vid("ugol", listOf("pn", "ln", "pv", "lv").random(r), 0.1f + r.nextFloat() * 0.4f, 0,
            r.nextBoolean(), listOf(0f, 4f, 10f).random(r))
        else {
            fun os(): Pair<Float, Float> { val d = 8f + r.nextFloat() * 92f; val a = r.nextFloat() * (100f - d)
                return when (r.nextInt(3)) { 0 -> 0f to d; 1 -> 100f - d to 100f; else -> a to a + d } }
            val (l, p) = os(); val (t, n) = os()
            Okno.Vid("svoe", ramka = floatArrayOf(l, t, p, n))
        }
        return v to ar
    }

    @Test fun chtoUgodnoVozvrashchaetsyaStrelkami() {
        val r = Random(24)
        repeat(3000) { nomer ->
            val (v0, ar) = sluchay(r)
            var v = v0; var z = nol.copyOf()
            repeat(r.nextInt(1, 14)) {                       // нажимает как попало: срезать, вернуть
                val (a, b) = Okno.srez(v, ar, z, r.nextInt(4), if (r.nextInt(3) == 0) -5f else 5f); v = a; z = b
            }
            var bylo = Okno.kartinka(v, ar, z).take(4)
            repeat(80) {                                    // и возвращает: каждое нажатие «наружу» что-то возвращает
                val i = (0..3).firstOrNull { bylo[it] >= 0.5f } ?: return@repeat
                val (a, b) = Okno.srez(v, ar, z, i, -5f); v = a; z = b
                val stalo = Okno.kartinka(v, ar, z).take(4)
                assertTrue("случай $nomer, сторона $i: ${bylo[i]} → ${stalo[i]}", stalo[i] < bylo[i] - 0.05f)
                bylo = stalo
            }
            assertTrue("случай $nomer: не вернулось $bylo ($v0, $ar)", bylo.all { it < 0.5f })
            val k = vidno(v, ar, z)
            assertTrue("случай $nomer: картинка за кадром ${k.toList()} ($v)", k[0] > -0.2f && k[1] > -0.2f && k[2] < 100.2f && k[3] < 100.2f)
        }
    }

    @Test fun srezatIVernutNaTomZheMeste() {
        val r = Random(7)
        repeat(2000) { nomer ->
            val (v0, ar) = sluchay(r)
            val i = r.nextInt(4)
            val (v1, z1) = Okno.srez(v0, ar, nol, i, 5f)
            val (v2, z2) = Okno.srez(v1, ar, z1, i, -5f)
            assertArrayEquals(nol, z2, 0.0001f)
            assertArrayEquals("случай $nomer", vidno(v0, ar, nol), vidno(v2, ar, z2), 0.16f)
        }
    }

    @Test fun formaOknaVozvrashchaetsyaSOdnojStorony() {
        // «сузь» голосом: окно 16:9 сжали — картинку режет поровну с двух сторон, срез краёв при этом ноль
        val ar = 16f / 9
        val v0 = Okno.izmenit(Okno.Vid("svoe", ramka = floatArrayOf(40f, 40f, 80f, 80f)), mapOf("rastyani" to "vlevo:-10"), ar)
        val k0 = Okno.kartinka(v0, ar, nol)
        assertEquals(12.5f, k0[0], 0.2f); assertEquals(12.5f, k0[2], 0.2f)
        val do0 = vidno(v0, ar, nol)
        val (v1, z1) = Okno.srez(v0, ar, nol, 0, -5f)           // раньше стрелка «вернуть слева» здесь не делала ничего
        val k1 = Okno.kartinka(v1, ar, z1)
        assertEquals(7.5f, k1[0], 0.2f); assertEquals(12.5f, k1[2], 0.2f)
        val posle = vidno(v1, ar, z1)
        assertEquals(do0[2], posle[2], 0.15f)                    // правый край на месте, левый отошёл влево
        assertTrue(posle[0] < do0[0] - 1f)
        assertEquals(do0[1], posle[1], 0.15f); assertEquals(do0[3], posle[3], 0.15f)
    }

    @Test fun oknoUKrayaKadraRastyotVnutr() {
        // прижато к правому краю, срезано справа: вернул — видимая картинка всё ещё вплотную и не за кадром
        val ar = 16f / 9
        val v = Okno.Vid("svoe", ramka = floatArrayOf(75f, 75f, 100f, 100f))
        val (v1, z1) = Okno.srez(v, ar, nol, 2, 20f)
        assertEquals(100f, vidno(v1, ar, z1)[2], 0.1f)
        assertEquals(80f, vidno(v1, ar, z1)[0], 0.15f)
        val (v2, z2) = Okno.srez(v1, ar, z1, 2, -20f)
        assertArrayEquals(vidno(v, ar, nol), vidno(v2, ar, z2), 0.12f)
    }

    @Test fun sdvinSoSrezomBezPryzhka() {
        // раньше первое «сдвинь» у окна в углу со срезанным краем прыгало на срезанное
        val ar = 9f / 16
        val z = floatArrayOf(0f, 0f, 0.2f, 0.1f)
        val v = Okno.Vid("ugol", "pn", 0.25f, 0, true, 4f)
        val a = vidno(v, ar, z)
        val b = vidno(Okno.izmenit(v, mapOf("sdvin" to "vlevo:2"), ar, z), ar, z)
        assertEquals(a[0] - 2f, b[0], 0.12f); assertEquals(a[2] - 2f, b[2], 0.12f); assertEquals(a[3], b[3], 0.12f)
        val c = vidno(Okno.izmenit(Okno.izmenit(v, mapOf("sdvin" to "vlevo:2"), ar, z), mapOf("sdvin" to "vpravo:2"), ar, z), ar, z)
        assertArrayEquals(a, c, 0.15f)
    }

    @Test fun bolsheMensheNeRezhetINazad() {
        // «камеру больше» у края кадра: раньше окно упиралось, меняло форму — картинку резало, «меньше» не возвращало
        val r = Random(5)
        repeat(1500) { nomer ->
            val (v0, ar) = sluchay(r)
            val z = floatArrayOf(r.nextInt(5) * 0.05f, 0f, r.nextInt(5) * 0.05f, 0f)
            val v = Okno.izmenit(v0, mapOf("sdvin" to "vniz:0"), ar, z)
            val b = Okno.izmenit(v, mapOf("masshtab" to "1.15"), ar, z)
            assertArrayEquals("случай $nomer", Okno.kartinka(v, ar, z), Okno.kartinka(b, ar, z), 1.0f)
            val k = vidno(b, ar, z)
            assertTrue("случай $nomer: за кадром ${k.toList()}", k[0] > -0.2f && k[1] > -0.2f && k[2] < 100.2f && k[3] < 100.2f)
            val m = Okno.izmenit(b, mapOf("masshtab" to "0.869565"), ar, z)
            val s0 = vidno(v, ar, z); val s1 = vidno(m, ar, z)
            if (minOf(s0[2] - s0[0], s0[3] - s0[1]) > 6f && s0[2] - s0[0] < 80f && s0[3] - s0[1] < 80f) assertEquals("случай $nomer", s0[2] - s0[0], s1[2] - s1[0], 0.4f)
        }
    }

    @Test fun skrytIPokazatTakimZhe() {
        val svoe = Okno.Vid("svoe", ramka = floatArrayOf(10f, 10f, 40f, 60f))
        val s = Okno.Vid.iz(mapOf("pokaz" to "0"), svoe)
        assertEquals("skryt", s.rezhim)
        val iz = Okno.Vid.izStroki(s.toString())                       // мост перезапустили — помнит
        val p = Okno.Vid.iz(mapOf("pokaz" to "1"), iz)
        assertEquals("svoe", p.rezhim); assertArrayEquals(svoe.ramka, p.ramka, 0.01f)
        assertEquals("krupno", Okno.Vid.iz(mapOf("pokaz" to "1"), Okno.Vid.iz(mapOf("v" to "skryt"), Okno.Vid("krupno"))).rezhim)
        assertEquals("ugol", Okno.Vid.iz(mapOf("pokaz" to "1"), Okno.Vid.izStroki("skryt pn 0.25 90 1 4.0 70,70,96,100")).rezhim)   // старый файл
        assertEquals("ugol", Okno.Vid.iz(mapOf("pokaz" to "1"), Okno.Vid("ugol")).rezhim)      // показана — ничего не меняет
        assertEquals("svoe", Okno.Vid.iz(mapOf("pokaz" to "0"), s).bylo)       // «скрыть» дважды — помнит настоящее
    }

    @Test fun povorotSOknom() {
        // своё окно 16:9; картинку повернули на 90° — окно встаёт стоя, картинка целиком
        val v = Okno.Vid("svoe", ramka = floatArrayOf(75f, 75f, 100f, 100f))
        val p = Okno.povernut(v, 16f / 9, nol)
        val k = Okno.kartinka(p, 9f / 16, nol)
        assertTrue("режет ${k.toList()}", (0..3).all { k[it] < 0.5f })
        val m = vidno(p, 9f / 16, nol)
        assertEquals(100f, m[2], 0.1f); assertEquals(100f, m[3], 0.1f)      // было в углу — в углу и осталось
        assertEquals(480f, (m[3] - m[1]) * 10.8f, 2f)                          // та же длинная сторона
    }

    @Test fun strokaSoSdvigomZaKadr() {
        val v = Okno.Vid("svoe", ramka = floatArrayOf(-12.5f, 40f, 60f, 110f), prizh = 1)
        val w = Okno.Vid.izStroki(v.toString())
        assertArrayEquals(v.ramka, w.ramka, 0.01f); assertEquals(1, w.prizh)
        assertTrue(abs(vidno(w, 1f, floatArrayOf(0.2f, 0f, 0f, 0.2f))[0]) < 0.1f)
    }

    @Test fun krestVlezaetVLyuboeOkno() {
        for (shirina in 160..1500) {
            val k = KrestRazmer.kletka(shirina, 5)
            assertTrue("$shirina: клетка $k", 5 * (k + 2 * KrestRazmer.ZAZOR) <= shirina)
            assertTrue(k in 24..KrestRazmer.KLETKA)
        }
        assertEquals(KrestRazmer.KLETKA, KrestRazmer.kletka(1024, 5))
    }
}
