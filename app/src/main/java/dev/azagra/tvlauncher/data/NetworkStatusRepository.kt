package dev.azagra.tvlauncher.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Estado de red 100 % por eventos (default NetworkCallback). Sin escaneos activos ni polling.
 * Se registra solo mientras haya un colector y se desregistra en awaitClose.
 */
class NetworkStatusRepository(context: Context) {
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(ConnectivityManager::class.java)
    private val wifi = appContext.getSystemService(WifiManager::class.java)

    val state: Flow<NetworkState> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(resolve(caps))
            }

            override fun onLost(network: Network) {
                trySend(NetworkState.Disconnected)
            }
        }
        val initial = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        trySend(initial?.let(::resolve) ?: NetworkState.Disconnected)
        cm.registerDefaultNetworkCallback(callback)
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged().conflate()

    private fun resolve(caps: NetworkCapabilities): NetworkState = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkState.Ethernet
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkState.Wifi(wifiLevel(caps))
        else -> NetworkState.Disconnected
    }

    @Suppress("DEPRECATION")
    private fun wifiLevel(caps: NetworkCapabilities): Int {
        // 1) RSSI real expuesto por las capabilities (sin permisos de ubicación ni escaneo).
        val strength = caps.signalStrength
        if (strength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) return rssiToLevel(strength)
        // 2) Enlace actual ya asociado (lectura puntual, no escaneo).
        val info = (caps.transportInfo as? WifiInfo) ?: wifi?.connectionInfo
        val rssi = info?.rssi ?: return 0
        return if (rssi == -127) 0 else rssiToLevel(rssi)
    }
}
