package dev.azagra.tvlauncher

import android.util.Log
import android.view.KeyEvent

/**
 * Registro estructurado del ciclo de vida, eventos del mando D-Pad, foco y acciones del launcher.
 * Filtrar con: adb logcat -v time -s TvLauncherDiag:I AndroidRuntime:E
 */
object TvDiagLog {
    const val TAG = "TvLauncherDiag"

    fun lifecycle(event: String, detail: String = "") {
        val suffix = if (detail.isNotEmpty()) " | $detail" else ""
        Log.i(TAG, "[LIFECYCLE] $event$suffix")
    }

    fun key(event: KeyEvent, consumed: Boolean) {
        if (!Log.isLoggable(TAG, Log.VERBOSE)) return
        val action = when (event.action) {
            KeyEvent.ACTION_DOWN -> "DOWN"
            KeyEvent.ACTION_UP -> "UP"
            KeyEvent.ACTION_MULTIPLE -> "MULTI"
            else -> event.action.toString()
        }
        val code = KeyEvent.keyCodeToString(event.keyCode)
        val flags = buildString {
            if (event.repeatCount > 0) append(" repeat=${event.repeatCount}")
            if (event.isLongPress) append(" LONG")
        }
        Log.i(TAG, "[KEY] $action $code$flags consumed=$consumed")
    }

    fun nav(event: String, detail: String = "") {
        val suffix = if (detail.isNotEmpty()) " | $detail" else ""
        Log.i(TAG, "[NAV] $event$suffix")
    }

    fun focus(event: String, detail: String = "") {
        val suffix = if (detail.isNotEmpty()) " | $detail" else ""
        Log.i(TAG, "[FOCUS] $event$suffix")
    }

    fun action(event: String, detail: String = "") {
        val suffix = if (detail.isNotEmpty()) " | $detail" else ""
        Log.i(TAG, "[ACTION] $event$suffix")
    }

    fun settings(event: String, detail: String = "") {
        val suffix = if (detail.isNotEmpty()) " | $detail" else ""
        Log.i(TAG, "[SETTINGS] $event$suffix")
    }
}
