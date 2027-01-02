package com.questclaude.bridge

import android.media.MediaPlayer
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Голос моста на столе (2.8.44): два голоса сразу — её английский в эфир, перевод ему в ухо. Проигрыватель поддельный
 * (android.media.MediaPlayer рядом): «звучит» столько мс, сколько байт в MP3; раскодированное — по 48 отсчётов на байт.
 */
class GolosTest {
    private val pool = Executors.newCachedThreadPool()
    private lateinit var g: Golos
    private val golosEfira = Vstavka()
    private val zritelyam = Vstavka()
    @Volatile private var efirIdyot = true

    private fun mp3(ms: Int) = ByteArray(ms) { 1 }
    private fun igrat(ms: Int, mode: String): Future<String> = pool.submit<String> { g.play(mp3(ms), mode) }
    private fun ryadom(ms: Int): Future<String> = pool.submit<String> { g.ryadom(mp3(ms)) }
    private fun itog(f: Future<String>) = f.get(3, TimeUnit.SECONDS)
    private fun zhdat(f: () -> Boolean): Boolean {
        val do_ = System.currentTimeMillis() + 2000
        while (System.currentTimeMillis() < do_) { if (f()) return true; Thread.sleep(5) }
        return false
    }

    @Before fun nachalo() {
        MediaPlayer.vse.clear()
        val dir = File(System.getProperty("java.io.tmpdir"), "golos-test-${System.nanoTime()}").apply { mkdirs(); deleteOnExit() }
        g = Golos(dir) { f -> ShortArray(f.length().toInt() * 48) { 1000 } }
        Hub.vstavkaGolos = golosEfira; Hub.vstavkaZritelyam = zritelyam; Hub.mikser = null
        thread(isDaemon = true) {                            // эфир: берёт звук вставок в настоящем времени
            val b = ShortArray(480 * 2)
            while (efirIdyot) { golosEfira.mix(b, 480); zritelyam.mix(b, 480); Thread.sleep(10) }
        }
    }

    @After fun konec() {
        efirIdyot = false; g.stop(); Hub.vstavkaGolos = null; Hub.vstavkaZritelyam = null; Hub.mikser = null; pool.shutdownNow()
    }

    /** «Русский перевод звучит тебе в уши одновременно с её английской речью, а не после неё». */
    @Test fun perevodVmesteSEyoRechyu() {
        val en = igrat(500, EfirYazyk.VED_ZRITELYAM)
        assertTrue(zhdat { zritelyam.ostalos() > 0 })
        assertFalse(g.slyshnoVShleme); assertTrue(g.slyshnoVEfire)          // ему её английский не слышен — музыка в шлеме не тише
        val ru = ryadom(200)
        assertTrue(zhdat { MediaPlayer.vse.size == 1 && MediaPlayer.vse[0].zvuchit })
        assertTrue("она говорит дальше", zritelyam.ostalos() > 0)
        assertEquals(EfirYazyk.VED_EFIR, g.govoritSeychas)                    // лицо в эфире: говорит по-прежнему она
        assertTrue(g.slyshnoVShleme && g.slyshnoVEfire)
        assertEquals("done", itog(ru))
        assertTrue("перевод кончился — её речь цела", zritelyam.ostalos() > 0)
        assertEquals("done", itog(en))
        assertFalse(g.govorit)
        assertEquals("в шлеме звучал только перевод", 1, MediaPlayer.vse.size)
    }

    /** Её следующая фраза перевод не обрывает: он отстаёт от неё и договаривает. */
    @Test fun sleduyushchayaFrazaNeObryvaet() {
        val a = igrat(150, EfirYazyk.VED_ZRITELYAM)
        val ru = ryadom(600)
        assertEquals("done", itog(a))
        val b = igrat(150, EfirYazyk.VED_ZRITELYAM)
        assertEquals("done", itog(b))
        assertTrue(g.govorit); assertEquals(null, g.govoritSeychas)           // зрители уже ничего не слышат — рот Плюса не шевелится
        assertTrue(g.slyshnoVShleme); assertFalse(g.slyshnoVEfire)
        assertEquals("done", itog(ru))
        assertFalse(g.govorit)
    }

    /** «Плюс плюс», «тихо» — молчат оба; «только перевод» и «только основной» — порознь. */
    @Test fun ostanovitObaIPorozn() {
        val en = igrat(2000, EfirYazyk.VED_ZRITELYAM); val ru = ryadom(2000)
        assertTrue(zhdat { zritelyam.ostalos() > 0 && MediaPlayer.vse.any { it.zvuchit } })
        g.stop()
        assertEquals("stopped", itog(en)); assertEquals("stopped", itog(ru)); assertEquals(0, zritelyam.ostalos()); assertFalse(g.govorit)

        val en2 = igrat(700, EfirYazyk.VED_ZRITELYAM); val ru2 = ryadom(2000)
        assertTrue(zhdat { zritelyam.ostalos() > 0 && MediaPlayer.vse.last().zvuchit })
        g.stopRyadom()
        assertEquals("stopped", itog(ru2)); assertTrue(zritelyam.ostalos() > 0); assertEquals("done", itog(en2))

        val en3 = igrat(2000, EfirYazyk.VED_ZRITELYAM); val ru3 = ryadom(500)
        assertTrue(zhdat { zritelyam.ostalos() > 0 && MediaPlayer.vse.last().zvuchit })
        g.stopOsnovnoy()
        assertEquals("stopped", itog(en3)); assertEquals("done", itog(ru3))
    }

    /** Гости слышат перевод в тот же миг; её английский одним зрителям в их смесь не попадает (vstavkaGolos пуста). */
    @Test fun gostyamPerevodANeAngliyskiy() {
        val kl = Komnata.Klyuchi.iz(null) { }
        val k = Komnata(kl)
        val m = Mikser(k); Hub.mikser = m
        val svyaz = object : Komnata.Svyaz { override fun tekst(json: String) {}; override fun zakryt(prichina: String) {} }
        k.vhod(svyaz, kl.moder, "Гость", false, true)!!
        assertTrue(m.estGosti())
        val en = igrat(400, EfirYazyk.VED_ZRITELYAM); val ru = ryadom(300)
        assertTrue(zhdat { m.shepot.ostalos() > 0 && zritelyam.ostalos() > 0 })
        assertEquals(0, golosEfira.ostalos())
        assertEquals("done", itog(ru)); assertEquals("done", itog(en))
        // её следующая фраза (основной голос) не стирает у гостей ещё звучащий перевод
        val ru2 = ryadom(600); assertTrue(zhdat { m.shepot.ostalos() > 0 })
        assertEquals("done", itog(igrat(100, EfirYazyk.VED_ZRITELYAM)))
        assertTrue(m.shepot.ostalos() > 0)
        g.stop(); assertEquals("stopped", itog(ru2)); assertEquals(0, m.shepot.ostalos())
    }

    /** Без «рядом» всё по-прежнему: новая реплика сменяет прежнюю, эфира нет — «done» сразу. */
    @Test fun odinGolosKakRanshe() {
        val a = igrat(2000, "uho"); assertTrue(zhdat { MediaPlayer.vse.size == 1 && MediaPlayer.vse[0].zvuchit })
        val b = igrat(100, "uho")
        assertEquals("stopped", itog(a)); assertEquals("done", itog(b))
        Hub.vstavkaZritelyam = null
        assertEquals("done", itog(igrat(5000, EfirYazyk.VED_ZRITELYAM)))
        assertEquals(2, MediaPlayer.vse.size)
    }
}
