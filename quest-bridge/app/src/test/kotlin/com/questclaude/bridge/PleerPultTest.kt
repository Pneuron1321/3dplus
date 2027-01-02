package com.questclaude.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Мини-плеер (2.5.7): состояние от плеера и очередь команд из шторки. */
class PleerPultTest {
    @Test fun sostoyanieIZhiv() {
        var t = 1_000L
        val p = PleerPult { t }
        assertFalse(p.zhiv())
        p.zapisat("{\"igraet\":true,\"trek\":\"Hope\"}")
        assertTrue(p.zhiv())
        t += 16_000
        assertFalse(p.zhiv())                                     // плеер давно молчит — шторка скажет «не отвечает»
    }

    @Test fun komandyPoOcheredi() {
        val p = PleerPult { 5L }
        assertTrue(p.komanda("sled"))
        assertTrue(p.komanda("vkl", "Hope \"remix\""))
        assertFalse(p.komanda("rm", "-rf"))                       // чужих команд нет
        assertEquals("{\"k\":\"sled\",\"a\":\"\",\"t\":5}", p.zhdat(0))
        assertEquals("{\"k\":\"vkl\",\"a\":\"Hope \\\"remix\\\"\",\"t\":5}", p.zhdat(0))
        assertEquals("{}", p.zhdat(10))
    }

    @Test fun gromkostTolkoPoslednyaya() {
        val p = PleerPult { 5L }
        p.komanda("gromkost", "20")
        p.komanda("sled")
        p.komanda("gromkost", "60")
        assertTrue(p.zhdat(0).contains("\"sled\""))
        assertTrue(p.zhdat(0).contains("\"60\""))
        assertEquals("{}", p.zhdat(0))
    }

    @Test fun ocheredKorotkaya() {
        val p = PleerPult { 5L }
        repeat(30) { p.komanda("vkl", "t$it") }
        assertTrue(p.zhdat(0).contains("t14"))                     // старое отброшено — 16 последних
    }

    // ---- 2.8.28: ▶/⏸ помнит нажатое, пока плеер не подтвердит (Александр 08.12: «не включается, не выключается») ----
    @Test fun puskVoVremyaStartaShlyotStop() {
        var t = 1_000L
        val p = PleerPult { t }
        p.zapisat("{\"igraet\":false,\"vkl\":false}")
        assertFalse(p.igraetVidno())
        assertTrue(p.pusk())                                        // ▶ → vkl
        assertTrue(p.zhdat(0).contains("\"vkl\""))
        assertTrue(p.igraetVidno())                                 // плеер ещё не ответил — кнопка уже ⏸
        t += 2_000; p.zapisat("{\"igraet\":false,\"vkl\":true}")   // демон поднимается: «не играет» по-старому
        assertTrue(p.igraetVidno())
        assertFalse(p.pusk())                                       // второе нажатие во время старта — «стоп», не vkl снова
        assertTrue(p.zhdat(0).contains("\"stop\""))
        assertEquals("{}", p.zhdat(0))                              // и ровно одна команда
        assertFalse(p.igraetVidno())
    }

    @Test fun puskPodtverzhdyonIIstyok() {
        var t = 1_000L
        val p = PleerPult { t }
        p.zapisat("{\"igraet\":false}")
        p.pusk(); p.zhdat(0)
        t += 1_000; p.zapisat("{\"igraet\":true}")
        assertTrue(p.igraetVidno())                                 // подтвердил — дальше верим плееру
        t += 1_000; p.zapisat("{\"igraet\":false}")               // трек кончился сам
        assertFalse(p.igraetVidno())
        assertTrue(p.pusk()); p.zhdat(0)                            // ▶, а плеер так и не заиграл (нет треков)
        t += 7_000; p.zapisat("{\"igraet\":false}")
        assertTrue(p.igraetVidno())                                 // 7 с — ещё ждём
        t += 2_000; p.zapisat("{\"igraet\":false}")
        assertFalse(p.igraetVidno())                                // 9 с — кнопка честно снова ▶
        assertTrue(p.pusk())                                        // и нажатие снова «vkl»
        assertTrue(p.zhdat(0).contains("\"vkl\""))
    }

    @Test fun stopOtDekiSrazuNaKnopke() {
        var t = 1_000L
        val p = PleerPult { t }
        p.zapisat("{\"igraet\":true}")
        p.stop()                                                    // дека заиграла — музыка на паузу
        assertFalse(p.igraetVidno())                                // кнопка сразу ▶, хоть плеер ещё «играет»
        assertTrue(p.zhdat(0).contains("\"stop\""))
        assertTrue(p.pusk())                                        // ▶ снова — «vkl», а не второй «stop»
        assertTrue(p.zhdat(0).contains("\"vkl\""))
    }

    @Test fun mertvyyPleerNeIgraet() {
        var t = 1_000L
        val p = PleerPult { t }
        p.zapisat("{\"igraet\":true}")
        t += 16_000                                                 // плеер замолчал (Плюс выключен) — не «играет»
        assertFalse(p.igraetVidno())
    }
}
