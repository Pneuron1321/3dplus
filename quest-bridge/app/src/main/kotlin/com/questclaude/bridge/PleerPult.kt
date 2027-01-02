package com.questclaude.bridge

import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/**
 * Мини-плеер (2.5.7, Александр 17.10): шторка в приложении управляет плеером muzyka в Ubuntu, как голос.
 * Плеер сам присылает своё состояние (POST /fon/pleer: играет ли, трек, автор, громкость, плейлисты, треки) и
 * сам забирает команды (GET /fon/komanda — ждёт до 25 с). Приложение кладёт команду и рисует то, что прислал
 * плеер: своего знания о треках у моста нет, плейлисты живут в Ubuntu.
 */
class PleerPult(private val chasy: () -> Long = { System.currentTimeMillis() }) {
    @Volatile var sostoyanie: String = ""
        private set
    @Volatile var sostoyanieMs = 0L
        private set
    private val komandy = LinkedBlockingDeque<String>()

    /** Плеер прислал состояние (JSON как есть, не длиннее 64 КБ). */
    fun zapisat(json: String): String {
        sostoyanie = json.take(65536)
        sostoyanieMs = chasy()
        return "{\"ok\":true}"
    }

    /** Плеер жив: присылал состояние меньше 15 с назад. */
    fun zhiv(): Boolean = sostoyanie.isNotEmpty() && chasy() - sostoyanieMs < 15_000

    /** Команда плееру: k — vkl, stop, sled, pred, gromkost, pleylist, vse, udalit; a — трек, число, плейлист. */
    fun komanda(k: String, a: String = ""): Boolean {
        if (k !in KOMANDY) return false
        val j = "{\"k\":${FrameServer.json(k)},\"a\":${FrameServer.json(a.take(200))},\"t\":${chasy()}}"
        // громкость ползунком — только последняя; очередь короткая: старое плееру уже не нужно
        if (k == "gromkost") komandy.removeIf { it.contains("\"k\":\"gromkost\"") }
        komandy.offerLast(j)
        while (komandy.size > 16) komandy.pollFirst()
        return true
    }

    /** Для плеера: следующая команда или «{}» через ms. */
    fun zhdat(ms: Long): String = komandy.pollFirst(ms.coerceIn(0, 25_000), TimeUnit.MILLISECONDS) ?: "{}"

    // ---- 2.8.28 (Александр 08.12: «▶ не включается, не выключается нормально — в плеере, в микшере») ----
    // Плеер сообщает «играет» с опозданием (демон поднимается, первый кусок, опрос раз в 3 с — до ~6 с), а кнопка решала
    // по старому: второе нажатие во время старта снова слало «vkl» (плеер переключал трек), «стоп» не доходил. Теперь
    // кнопка помнит намерение, пока плеер его не подтвердит (или прошло [ZHDAT_MS]): вид — по намерению, следующее
    // нажатие — от него. Одно намерение на шторку и пульт — кнопки показывают одно и то же.
    @Volatile private var hochu: Boolean? = null
    @Volatile private var hochuMs = 0L

    /** Играет ли по словам плеера (жив и прислал «igraet»). */
    fun igraetPleer(): Boolean = zhiv() && Json.obekt(sostoyanie)?.get("igraet") == true

    /** Что показать на кнопке ▶/⏸: намерение, пока плеер не догнал (не дольше [ZHDAT_MS]), иначе — что прислал плеер. */
    fun igraetVidno(): Boolean {
        val h = hochu ?: return igraetPleer()
        val pl = igraetPleer()
        if (h == pl || chasy() - hochuMs > ZHDAT_MS) { hochu = null; return pl }
        return h
    }

    /** ▶/⏸ нажали (шторка, пульт): «vkl» или «stop» — от того, что видно сейчас. Ответ — играть ли теперь. */
    fun pusk(): Boolean {
        val nado = !igraetVidno()
        if (nado) komanda("vkl") else komanda("stop")
        hochu = nado; hochuMs = chasy()
        return nado
    }

    /** Музыку — на паузу (деки заиграли): и команда, и намерение — чтобы кнопка не показывала «играет». */
    fun stop() {
        komanda("stop")
        hochu = false; hochuMs = chasy()
    }

    companion object {
        /** Сколько кнопка держит нажатое, пока плеер не подтвердит: старт демона и первый кусок — до ~6 с. */
        const val ZHDAT_MS = 8_000L
        val KOMANDY = setOf("vkl", "stop", "sled", "pred", "gromkost", "pleylist", "vse", "udalit", "poz", "skorost", "povtor")   // 2.8.26: «ПО КРУГУ»   // 2.8.24: перемотка, скорость
    }
}
