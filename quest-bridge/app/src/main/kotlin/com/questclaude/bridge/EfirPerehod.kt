package com.questclaude.bridge

import java.io.File

/**
 * Световой переход в эфире (2.8.25, SvetPerehod): основа кадра меняется игра (Мост 3) ↔ вид шлема — не рывком, а
 * порталом света 0,9 с. `efir perehod svet|net|proba` (proba — прогнать портал сейчас, чтобы посмотреть в эфире/клипе).
 * Выбор — в файле efir-perehod (переживает перезапуск). Обычная JVM — SvetPerehodTest.
 */
object EfirPerehod {
    private const val FAJL = "efir-perehod"
    @Volatile var vkl = true
        private set
    @Volatile var dir: File? = null
    /** Попросили прогнать портал (proba) — Razvilka заберёт в ближайший кадр. */
    @Volatile var proba = false

    fun zagruzit(d: File) {
        dir = d
        vkl = try { File(d, FAJL).readText().trim() != "net" } catch (e: Exception) { true }
    }

    fun ustanovit(v: String?): String {
        when (v) {
            "svet", "vkl" -> { vkl = true; sohranit() }
            "net", "vykl" -> { vkl = false; sohranit() }
            "proba" -> proba = true
        }
        return status()
    }

    fun status() = "{\"perehod\":\"${if (vkl) "svet" else "net"}\",\"dlit_ms\":${SvetPerehod.VHOD_MS}}"

    private fun sohranit() { dir?.let { try { File(it, FAJL).writeText(if (vkl) "svet" else "net") } catch (e: Exception) { } } }
}
