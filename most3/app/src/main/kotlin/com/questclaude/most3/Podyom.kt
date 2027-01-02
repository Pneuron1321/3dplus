package com.questclaude.most3

/**
 * 3.3.8 (02.01.2027, после обновления шлема): звук карты обрывается через полсекунды после вставки — система перезапускает свой звук.
 * Поднимаем сами, с паузами: сразу драться с системой нельзя — каждый захват может вызвать новый перезапуск. Продержался
 * 20 с — счёт с начала. Не вышло за все попытки — ждём человека (most3 zvuk vykl, потом vkl). Обычная JVM — ZvukTest.
 */
class Podyom {
    var popytka = 0; private set
    /** Сколько ждать до подъёма, мс; null — больше не пробуем. [prozhilMs] — сколько звук шёл до обрыва. */
    @Synchronized fun pauza(prozhilMs: Long): Long? {
        if (prozhilMs >= DERZHITSYA) popytka = 0
        return PAUZY.getOrNull(popytka)?.also { popytka++ }
    }
    @Synchronized fun zanovo() { popytka = 0 }
    companion object {
        const val DERZHITSYA = 20_000L
        val PAUZY = listOf(2_000L, 3_000L, 5_000L, 10_000L, 20_000L, 30_000L)
    }
}
