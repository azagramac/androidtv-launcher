package dev.azagra.tvlauncher.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Date

/**
 * Reloj del sistema dirigido por eventos: ACTION_TIME_TICK (1/min, emitido por el sistema),
 * ACTION_TIME_CHANGED y ACTION_TIMEZONE_CHANGED. Sin timers ni bucles.
 * DateFormat.getTimeFormat respeta el formato 12h/24h (DateFormat.is24HourFormat) del sistema.
 */
class SystemClockRepository(context: Context) {
    private val appContext = context.applicationContext

    val state: Flow<ClockState> = callbackFlow {
        fun emit() {
            // Se recrea el formateador en cada evento para recoger cambios de locale/zona/12-24h
            // y se recalcula el estado solar amanecer/anochecer localmente sin red ni escrituras en NAND.
            val now = System.currentTimeMillis()
            trySend(
                ClockState(
                    formattedTime = DateFormat.getTimeFormat(appContext).format(Date(now)),
                    isNight = SolarSchedule.isNightAt(now),
                ),
            )
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = emit()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        emit()
        awaitClose { appContext.unregisterReceiver(receiver) }
    }.distinctUntilChanged().conflate()
}
