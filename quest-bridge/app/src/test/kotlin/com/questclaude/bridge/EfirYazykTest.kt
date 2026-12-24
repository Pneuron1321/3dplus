package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.8.42: соведущая в эфир по-английски, Александру и гостям — по-русски в уши; четыре переключателя. */
class EfirYazykTest {
    @Test fun komuSlyshnoAngliyskiy() {
        val y = EfirYazyk()
        assertEquals("oba", y.rezhim("oba", "ved", "en"))           // обычно — и ему, и в эфир
        y.upr(mapOf("angl_uho" to "0"))
        assertEquals(EfirYazyk.VED_EFIR, y.rezhim("oba", "ved", "en")) // «выключить ее голос себе в уши»
        assertEquals("oba", y.rezhim("oba", "ved", "ru"))           // по-русски — как всегда: кнопка — про английский
        assertEquals("oba", y.rezhim("oba", "ved", null))
        assertNull(y.rezhim("uho", "ved", "en"))                     // «всё в ухо» и английский не нужен — звучит только перевод
        assertEquals("uho", y.rezhim("uho", "ved", null))           // шёпот ему — остаётся ему
        assertEquals("oba", y.rezhim("oba", null, "en"))            // голос Плюса не трогаем
        assertEquals("efir", y.rezhim("efir", null, null))
    }

    @Test fun komuSlyshnoPerevod() {
        val y = EfirYazyk()
        assertEquals(EfirYazyk.UHO_GOSTI, y.rezhim("uho", "perevod", null))  // «в эфир бы это не шло, и могли бы слышать гости»
        y.upr(mapOf("perevod_efir" to "pereklyuchit"))
        assertEquals("oba", y.rezhim("uho", "perevod", null))                // «перевод в эфир»
        y.upr(mapOf("perevod" to "0"))
        assertNull(y.rezhim("uho", "perevod", null))                          // выключен — не звучит
    }

    /** 2.8.44: «одновременно с её английской речью», но «если включено и одно и другое — чтобы не накладывалось одно на другое». */
    @Test fun vmesteToljkoKogdaNiktoNeSlyshitOboih() {
        val y = EfirYazyk()
        assertFalse("её английский у него в ушах — по очереди", y.srazu)
        assertEquals("oba", y.rezhim("oba", "ved", "en", ryadom = true))
        y.upr(mapOf("angl_uho" to "0"))
        assertTrue(y.srazu)
        assertEquals(EfirYazyk.VED_ZRITELYAM, y.rezhim("oba", "ved", "en", ryadom = true))   // гостям в этот миг — перевод
        assertEquals("голос прежний: перевод после — гости слышат и её", EfirYazyk.VED_EFIR, y.rezhim("oba", "ved", "en"))
        assertEquals("oba", y.rezhim("oba", "ved", "ru", ryadom = true))
        assertEquals(EfirYazyk.UHO_GOSTI, y.rezhim("uho", "perevod", null, ryadom = true))
        y.upr(mapOf("perevod_efir" to "1"))
        assertFalse("зрители слышали бы обоих — по очереди", y.srazu)
        assertEquals(EfirYazyk.VED_EFIR, y.rezhim("oba", "ved", "en", ryadom = true))
        y.upr(mapOf("perevod_efir" to "0", "perevod" to "0"))
        assertFalse(y.srazu)
        assertEquals("перевода нет — её слышат и гости", EfirYazyk.VED_EFIR, y.rezhim("oba", "ved", "en", ryadom = true))
        assertNull(y.rezhim("uho", "perevod", null, ryadom = true))
    }

    @Test fun zapominaet() {
        val f = File.createTempFile("yazyk", ".json").also { it.delete(); it.deleteOnExit() }
        assertEquals("{\"angl\":false,\"angl_uho\":true,\"perevod\":true,\"perevod_efir\":false}", EfirYazyk(f).json())
        EfirYazyk(f).upr(mapOf("angl" to "1", "angl_uho" to "vykl", "chuzhoe" to "1"))
        assertEquals("{\"angl\":true,\"angl_uho\":false,\"perevod\":true,\"perevod_efir\":false}", EfirYazyk(f).json())
        f.writeText("мусор")
        assertEquals("{\"angl\":false,\"angl_uho\":true,\"perevod\":true,\"perevod_efir\":false}", EfirYazyk(f).json())
    }

    @Test fun nadpisiGovoryatChtoSejchas() {
        assertTrue(EfirYazyk.nadpisAngl(true).contains("ВКЛ"))
        assertTrue(EfirYazyk.nadpisUho(false).contains("только эфир и гости"))
        assertTrue(EfirYazyk.nadpisUho(false, srazu = true).contains("только зрители"))
        assertTrue(EfirYazyk.nadpisPerevod(false).contains("выкл"))
        assertTrue(EfirYazyk.nadpisPerevod(true, srazu = true).contains("вместе с ней"))
        assertTrue(EfirYazyk.nadpisPerevod(true).contains("после её слов"))
        assertTrue(EfirYazyk.nadpisKuda(false).contains("ТОЛЬКО МНЕ В УШИ"))
        assertTrue(EfirYazyk.nadpisKuda(true).contains("И В ЭФИРЕ"))
    }
}
