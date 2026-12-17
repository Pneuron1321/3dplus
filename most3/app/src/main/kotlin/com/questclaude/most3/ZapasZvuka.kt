package com.questclaude.most3

/**
 * 3.3.6 (Александр 17.12: «с PlayStation видео есть, звука нет»; выключил «быстрый звук» — вернулся). Запас очереди шлема:
 * сверх него кусок звука выбрасывается, чтобы звук не отставал от картинки. Был жёсткий: 40 мс в быстром режиме — а буфер
 * самой дорожки шлема бывает больше (Quest дал не «быструю» дорожку или обновился), и тогда очередь «переполнена» всегда:
 * в сброс уходило ~92 % звука — тишина. Теперь запас не меньше буфера дорожки + 20 мс (быстрый) / + 40 мс (обычный), а если
 * за окно (~0,4 с) выброшено больше 30 % — запас растёт на 20 мс (не больше +160): звук всегда важнее 20 мс задержки.
 * Обычная JVM — ZvukTest.
 */
class ZapasZvuka(private val bystro: Boolean, private val oknoBajt: Int) {
    /** Буфер дорожки шлема, мс (что дала система). */
    @Volatile var buferMs = 0
    /** Сколько добавлено к запасу из-за сбросов, мс. */
    @Volatile var dop = 0; private set
    val ms: Int get() = maxOf(if (bystro) 40 else 120, buferMs + if (bystro) 20 else 40) + dop
    private var vsego = 0L
    private var sbros = 0L

    /** Кусок звука [n] байт, из них выброшено [vybrosheno]. true — запас только что вырос. */
    fun kusok(n: Int, vybrosheno: Int): Boolean {
        vsego += n; sbros += vybrosheno
        if (vsego < oknoBajt) return false
        val plokho = sbros * 100 > vsego * 30
        vsego = 0; sbros = 0
        if (plokho && dop < MAKS_DOP) { dop += SHAG; return true }
        return false
    }

    companion object {
        const val SHAG = 20
        const val MAKS_DOP = 160
    }
}
