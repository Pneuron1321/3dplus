package com.questclaude.bridge

/** Жив ли микрофон ушей (2.8.46): ошибка чтения полсекунды или ровные нули 5 с — пора открыть заново, не чаще раза в 3 с (ошибка) и 15 с (нули:
 *  так же молчит микрофон, отданный другому приложению, — дёргать его часто незачем). Обычная JVM. */
class MikrofonZhiv {
    var raz = 0; private set
    private var oshibkaS = 0L
    private var nuliS = 0L
    private var otkryt = 0L
    fun umer(n: Int, b: ShortArray, now: Long): Boolean {
        if (n <= 0) { if (oshibkaS == 0L) oshibkaS = now } else {
            oshibkaS = 0L
            var tiho = true
            for (i in 0 until n) if (b[i].toInt() != 0) { tiho = false; break }
            if (!tiho) nuliS = 0L else if (nuliS == 0L) nuliS = now
        }
        val pora = oshibkaS != 0L && now - oshibkaS >= 500 && now - otkryt >= 3000 || nuliS != 0L && now - nuliS >= 5000 && now - otkryt >= 15000
        if (pora) { otkryt = now; raz++; oshibkaS = 0L; nuliS = 0L }
        return pora
    }
}
