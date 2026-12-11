package dev.azagra.tvlauncher

import android.content.ComponentCallbacks2

/**
 * Política inteligente de liberación de memoria (inspirada en cleanyourtv):
 * nunca libera las texturas VRAM/RAM de fondos o halos mientras Inicio está visible en pantalla;
 * solo las vacía cuando el launcher está en segundo plano y el sistema solicita recortar memoria
 * (por ejemplo, al abrir una app pesada de streaming o un juego en el Nokia 8010).
 */
object MemoryTrimPolicy {
    @Suppress("DEPRECATION")
    fun shouldRelease(level: Int, homeVisible: Boolean): Boolean {
        if (homeVisible) return false
        return level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
    }
}
