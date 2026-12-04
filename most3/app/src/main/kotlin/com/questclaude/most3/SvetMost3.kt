package com.questclaude.most3

import java.io.File

/**
 * Световая прослойка в окне Моста 3 (3.3.3, SvetPerehod): игра в шлеме не «включается», а входит светом.
 *  - первый кадр после открытия окна (или возврата в приложение) — ПОРТАЛ: из темноты растёт золотое кольцо, внутри
 *    уже игра, окно на миг светится по краю — в комнате Quest 3 окно само становится источником света;
 *  - вернулся в окно Моста 3 от другого окна (мост 2, Плюс, пульт) — через 20 с и больше — ПОРТАЛ, через 1,5–20 с —
 *    ДЫХАНИЕ (свет по краям 0,65 с), быстрее — ничего (чтобы не мельтешило).
 * В клип и в эфир свет не идёт (эфиру переход рисует мост 2 сам). `most3 svet vkl|vykl|proba`. Без Android — решение
 * [poVozvratu] (проверка на столе); файл svet — вкл/выкл.
 */
object SvetMost3 {
    const val DYHANIE_OT_MS = 1_500L
    const val PORTAL_OT_MS = 20_000L
    val tajmer = SvetPerehod.Tajmer()
    @Volatile var vkl = true
    @Volatile private var ushelMs = -1L
    @Volatile var dir: File? = null

    /** Какой свет при возврате в окно после [otsutstvovalMs] отсутствия: VHOD, FOKUS или null. */
    fun poVozvratu(otsutstvovalMs: Long): Int? = when {
        otsutstvovalMs >= PORTAL_OT_MS -> SvetPerehod.VHOD
        otsutstvovalMs >= DYHANIE_OT_MS -> SvetPerehod.FOKUS
        else -> null
    }

    fun pervyjKadr(nowMs: Long) { if (vkl) tajmer.start(nowMs, SvetPerehod.VHOD) }

    fun fokus(est: Boolean, nowMs: Long) {
        if (!est) { ushelMs = nowMs; return }
        val u = ushelMs
        ushelMs = -1L
        if (!vkl || u < 0) return
        poVozvratu(nowMs - u)?.let { tajmer.start(nowMs, it) }
    }

    fun zagruzit(d: File) { dir = d; vkl = try { File(d, "svet").readText().trim() != "net" } catch (e: Exception) { true } }

    fun upr(v: String?, nowMs: Long): String {
        when (v) {
            "vkl" -> { vkl = true; sohranit() }
            "vykl" -> { vkl = false; tajmer.stop(); sohranit() }
            "proba" -> tajmer.start(nowMs, SvetPerehod.VHOD)
        }
        return "{\"svet\":${if (vkl) "true" else "false"},\"idet\":${tajmer.idet}}"
    }

    private fun sohranit() { dir?.let { try { File(it, "svet").writeText(if (vkl) "svet" else "net") } catch (e: Exception) { } } }
}
