package dev.azagra.tvlauncher.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Estado de red 100 % por eventos (sin polling ni escaneos):
 *  - `registerDefaultNetworkCallback` para transporte base (Ethernet / Wi-Fi + RSSI).
 *  - `registerNetworkCallback` específico para `TRANSPORT_VPN` (WireGuard full-tunnel o split-tunnel).
 */
class NetworkStatusRepository(context: Context) {
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(ConnectivityManager::class.java)
    private val wifi = appContext.getSystemService(WifiManager::class.java)

    val state: Flow<NetworkState> = callbackFlow {
        val lock = Any()
        val vpnNetworks = HashSet<Network>()
        var lastDefaultCaps: NetworkCapabilities? = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }

        fun isVpnUpLocked(): Boolean =
            vpnNetworks.isNotEmpty() || lastDefaultCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

        fun emitCurrentLocked() {
            val vpnUp = isVpnUpLocked()
            val caps = lastDefaultCaps
            val next = if (caps != null) {
                resolve(caps, vpnUp)
            } else {
                NetworkState.Disconnected(isVpnActive = vpnUp)
            }
            trySend(next)
        }

        val defaultCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                synchronized(lock) {
                    lastDefaultCaps = caps
                    emitCurrentLocked()
                }
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    lastDefaultCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                    emitCurrentLocked()
                }
            }
        }

        val vpnCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(lock) {
                    vpnNetworks.add(network)
                    emitCurrentLocked()
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                synchronized(lock) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        vpnNetworks.add(network)
                    } else {
                        vpnNetworks.remove(network)
                    }
                    emitCurrentLocked()
                }
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    vpnNetworks.remove(network)
                    emitCurrentLocked()
                }
            }
        }

        val vpnRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        synchronized(lock) { emitCurrentLocked() }
        cm.registerDefaultNetworkCallback(defaultCallback)
        runCatching { cm.registerNetworkCallback(vpnRequest, vpnCallback) }

        awaitClose {
            runCatching { cm.unregisterNetworkCallback(defaultCallback) }
            runCatching { cm.unregisterNetworkCallback(vpnCallback) }
        }
    }.distinctUntilChanged().conflate()

    private fun resolve(caps: NetworkCapabilities, vpnUp: Boolean): NetworkState = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkState.Ethernet(isVpnActive = vpnUp)
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkState.Wifi(wifiLevel(caps), isVpnActive = vpnUp)
        // Si activeNetwork es el propio túnel WireGuard sin transporte subyacente reportado,
        // mantenemos el estado conectado buscando la red subyacente de Wi-Fi/Ethernet.
        vpnUp -> resolveUnderlyingTransport()
        else -> NetworkState.Disconnected(isVpnActive = false)
    }

    @Suppress("DEPRECATION")
    private fun resolveUnderlyingTransport(): NetworkState {
        val nets = runCatching { cm.allNetworks }.getOrNull().orEmpty()
        for (n in nets) {
            val c = runCatching { cm.getNetworkCapabilities(n) }.getOrNull() ?: continue
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return NetworkState.Ethernet(isVpnActive = true)
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return NetworkState.Wifi(wifiLevel(c), isVpnActive = true)
        }
        return NetworkState.Wifi(level = 4, isVpnActive = true)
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
