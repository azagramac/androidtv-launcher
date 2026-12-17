package dev.azagra.tvlauncher.ui

import android.os.SystemClock

/**
 * Marca la última pulsación del mando para que animaciones ambientales decorativas (paneo del fondo)
 * se pausen mientras el usuario navega con el D-Pad y no compitan con los frames de foco/scroll.
 */
object InputActivity {
    @Volatile
    var lastKeyUptimeMs: Long = 0L

    const val IDLE_THRESHOLD_MS = 1_500L

    fun markKey() {
        lastKeyUptimeMs = SystemClock.uptimeMillis()
    }

    fun isIdle(): Boolean = SystemClock.uptimeMillis() - lastKeyUptimeMs >= IDLE_THRESHOLD_MS

    fun remainingIdleMs(): Long =
        (IDLE_THRESHOLD_MS - (SystemClock.uptimeMillis() - lastKeyUptimeMs)).coerceAtLeast(0L)
}
