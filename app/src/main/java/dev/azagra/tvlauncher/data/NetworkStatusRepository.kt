package dev.azagra.tvlauncher.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import dev.azagra.tvlauncher.TvDiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Locale

/**
 * Estado de red y VPN 100 % por eventos (0 polling, 0 despertares en reposo):
 *  - `StateFlow` compartido en el contenedor para evitar registrar callbacks duplicados en ConnectivityManager.
 *  - `vpnRequest` con `clearCapabilities() + TRANSPORT_VPN`: en Android 14 los servicios `VpnService` de terceros
 *    (como `GoBackend$VpnService` de WireGuard) NO poseen `NET_CAPABILITY_TRUSTED`, por lo que el `NetworkRequest`
 *    por defecto los ignoraba si no se limpiaban las capabilities implícitas.
 *  - `physicalRequest` (`ETHERNET | WIFI` + `NOT_VPN`): conserva siempre el transporte físico real y el RSSI Wi-Fi
 *    exacto cuando WireGuard toma la ruta por defecto (`0.0.0.0/0`, `::/0`).
 *  - Respaldo puntual sin polling (`findActiveSystemTunnelInterface` en eventos de red y al volver a `onStart`)
 *    para detectar túneles WireGuard con exclusión por app (`IncludedApplications` / `ExcludedApplications`)
 *    y el backend de módulo de kernel (`WgQuickBackend`, interfaces `wg*` o túneles L3 `POINTOPOINT`).
 */
class NetworkStatusRepository(
    context: Context,
    scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(ConnectivityManager::class.java)
    private val wifi = appContext.getSystemService(WifiManager::class.java)

    private val refreshTriggers = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Revalida al instante el estado al volver al launcher (p. ej. tras conmutar WireGuard en TvMainActivity). */
    fun refresh() {
        refreshTriggers.tryEmit(Unit)
    }

    @Suppress("DEPRECATION")
    val state: StateFlow<NetworkState> = callbackFlow {
        val lock = Any()
        val vpnNetworks = HashSet<Network>()
        val vpnLinkNames = HashMap<Network, String>()
        val physicalNetworks = HashMap<Network, NetworkCapabilities>()
        var lastDefaultNetwork: Network? = cm.activeNetwork
        var lastDefaultCaps: NetworkCapabilities? = lastDefaultNetwork?.let {
            runCatching { cm.getNetworkCapabilities(it) }.getOrNull()
        }

        fun seedInitialNetworksLocked() {
            val all = runCatching { cm.allNetworks }.getOrNull().orEmpty()
            for (n in all) {
                val c = runCatching { cm.getNetworkCapabilities(n) }.getOrNull() ?: continue
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    vpnNetworks.add(n)
                    runCatching { cm.getLinkProperties(n)?.interfaceName }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { vpnLinkNames[n] = it }
                } else if (c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                ) {
                    physicalNetworks[n] = c
                }
            }
        }

        fun resolveActiveVpnInterfaceLocked(): String? {
            // 1) Redes TRANSPORT_VPN notificadas por ConnectivityManager (GoBackend full-tunnel y split-tunnel).
            val staleVpn = ArrayList<Network>()
            var detectedIface: String? = null
            for (n in vpnNetworks) {
                val c = runCatching { cm.getNetworkCapabilities(n) }.getOrNull()
                if (c == null || !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    staleVpn.add(n)
                    continue
                }
                if (detectedIface == null) {
                    detectedIface = vpnLinkNames[n]
                        ?: runCatching { cm.getLinkProperties(n)?.interfaceName }.getOrNull()
                        ?: DEFAULT_VPN_IFACE_LABEL
                }
            }
            if (staleVpn.isNotEmpty()) {
                staleVpn.forEach {
                    vpnNetworks.remove(it)
                    vpnLinkNames.remove(it)
                }
            }
            if (detectedIface != null) return detectedIface

            // 2) Red activa por defecto si expone TRANSPORT_VPN directamente.
            if (lastDefaultCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                return lastDefaultNetwork
                    ?.let { runCatching { cm.getLinkProperties(it)?.interfaceName }.getOrNull() }
                    ?.takeIf { it.isNotBlank() }
                    ?: DEFAULT_VPN_IFACE_LABEL
            }

            // 3) Barrido ligero de cm.allNetworks por si el túnel subió antes de registrar vpnCallback.
            val all = runCatching { cm.allNetworks }.getOrNull().orEmpty()
            for (n in all) {
                val c = runCatching { cm.getNetworkCapabilities(n) }.getOrNull() ?: continue
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    vpnNetworks.add(n)
                    val iface = runCatching { cm.getLinkProperties(n)?.interfaceName }.getOrNull()
                    if (!iface.isNullOrBlank()) vpnLinkNames[n] = iface
                    return iface?.takeIf { it.isNotBlank() } ?: DEFAULT_VPN_IFACE_LABEL
                }
            }

            // 4) Respaldo para WireGuard con exclusión por aplicación (IncludedApplications / ExcludedApplications,
            //    donde ConnectivityService filtra la red VPN para UIDs excluidos) y para WgQuickBackend (wg0).
            return findActiveSystemTunnelInterface()
        }

        fun emitCurrentLocked() {
            val vpnIface = resolveActiveVpnInterfaceLocked()
            val vpnUp = vpnIface != null
            val next = resolveTransportStateLocked(
                defaultCaps = lastDefaultCaps,
                physicalCapsMap = physicalNetworks,
                vpnUp = vpnUp,
                vpnInterface = vpnIface,
            )
            trySend(next)
        }

        val defaultCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(lock) {
                    lastDefaultNetwork = network
                    lastDefaultCaps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                    emitCurrentLocked()
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                synchronized(lock) {
                    lastDefaultNetwork = network
                    lastDefaultCaps = caps
                    emitCurrentLocked()
                }
            }

            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                synchronized(lock) {
                    if (lastDefaultCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                        lp.interfaceName?.takeIf { it.isNotBlank() }?.let { vpnLinkNames[network] = it }
                    }
                    emitCurrentLocked()
                }
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    lastDefaultNetwork = cm.activeNetwork
                    lastDefaultCaps = lastDefaultNetwork?.let {
                        runCatching { cm.getNetworkCapabilities(it) }.getOrNull()
                    }
                    emitCurrentLocked()
                }
            }
        }

        val physicalCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(lock) {
                    runCatching { cm.getNetworkCapabilities(network) }.getOrNull()?.let {
                        if (!it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                            physicalNetworks[network] = it
                        }
                    }
                    emitCurrentLocked()
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                synchronized(lock) {
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        physicalNetworks[network] = caps
                    } else {
                        physicalNetworks.remove(network)
                    }
                    emitCurrentLocked()
                }
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    physicalNetworks.remove(network)
                    emitCurrentLocked()
                }
            }
        }

        val vpnCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(lock) {
                    vpnNetworks.add(network)
                    runCatching { cm.getLinkProperties(network)?.interfaceName }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { vpnLinkNames[network] = it }
                    TvDiagLog.action("vpnAvailable", "net=$network iface=${vpnLinkNames[network]}")
                    emitCurrentLocked()
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                synchronized(lock) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        vpnNetworks.add(network)
                    } else {
                        vpnNetworks.remove(network)
                        vpnLinkNames.remove(network)
                    }
                    emitCurrentLocked()
                }
            }

            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                synchronized(lock) {
                    val iface = lp.interfaceName?.takeIf { it.isNotBlank() }
                    if (iface != null) {
                        vpnLinkNames[network] = iface
                    }
                    emitCurrentLocked()
                }
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    val removedIface = vpnLinkNames.remove(network)
                    vpnNetworks.remove(network)
                    TvDiagLog.action("vpnLost", "net=$network iface=$removedIface")
                    emitCurrentLocked()
                }
            }
        }

        // clearCapabilities() elimina NET_CAPABILITY_TRUSTED, NET_CAPABILITY_NOT_VPN y NOT_RESTRICTED
        // para recibir eventos en tiempo real de cualquier VpnService de terceros (WireGuard GoBackend).
        val vpnRequest = NetworkRequest.Builder()
            .clearCapabilities()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .build()

        val physicalRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        synchronized(lock) {
            seedInitialNetworksLocked()
            emitCurrentLocked()
        }

        runCatching { cm.registerDefaultNetworkCallback(defaultCallback) }
        runCatching { cm.registerNetworkCallback(physicalRequest, physicalCallback) }
        runCatching { cm.registerNetworkCallback(vpnRequest, vpnCallback) }

        val refreshJob = launch {
            refreshTriggers.collect {
                synchronized(lock) { emitCurrentLocked() }
            }
        }

        awaitClose {
            refreshJob.cancel()
            runCatching { cm.unregisterNetworkCallback(defaultCallback) }
            runCatching { cm.unregisterNetworkCallback(physicalCallback) }
            runCatching { cm.unregisterNetworkCallback(vpnCallback) }
        }
    }.distinctUntilChanged()
        .conflate()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), computeInitialSnapshot())

    @Suppress("DEPRECATION")
    private fun computeInitialSnapshot(): NetworkState {
        val all = runCatching { cm.allNetworks }.getOrNull().orEmpty()
        val physicalMap = HashMap<Network, NetworkCapabilities>()
        var vpnIface: String? = null
        for (n in all) {
            val c = runCatching { cm.getNetworkCapabilities(n) }.getOrNull() ?: continue
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                if (vpnIface == null) {
                    vpnIface = runCatching { cm.getLinkProperties(n)?.interfaceName }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: DEFAULT_VPN_IFACE_LABEL
                }
            } else if (c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            ) {
                physicalMap[n] = c
            }
        }
        val activeCaps = cm.activeNetwork?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        if (vpnIface == null && activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
            vpnIface = DEFAULT_VPN_IFACE_LABEL
        }
        if (vpnIface == null) {
            vpnIface = findActiveSystemTunnelInterface()
        }
        return resolveTransportStateLocked(
            defaultCaps = activeCaps,
            physicalCapsMap = physicalMap,
            vpnUp = vpnIface != null,
            vpnInterface = vpnIface,
        )
    }

    @Suppress("DEPRECATION")
    private fun resolveTransportStateLocked(
        defaultCaps: NetworkCapabilities?,
        physicalCapsMap: Map<Network, NetworkCapabilities>,
        vpnUp: Boolean,
        vpnInterface: String?,
    ): NetworkState {
        val normalizedIface = vpnInterface?.takeIf { vpnUp && it != DEFAULT_VPN_IFACE_LABEL }
        // Si la red por defecto NO es el propio túnel VPN, sus capabilities reflejan directamente el enlace primario.
        if (defaultCaps != null && !defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            if (defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return NetworkState.Ethernet(isVpnActive = vpnUp, vpnInterface = normalizedIface)
            }
            if (defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return NetworkState.Wifi(
                    level = wifiLevel(defaultCaps),
                    isVpnActive = vpnUp,
                    vpnInterface = normalizedIface,
                )
            }
        }

        // Cuando WireGuard es la red activa por defecto (sus capabilities llevan VpnTransportInfo y RSSI sin especificar),
        // resolvemos el transporte físico subyacente real desde physicalCapsMap / allNetworks.
        val physicalCandidates = if (physicalCapsMap.isNotEmpty()) {
            physicalCapsMap.values.toList()
        } else {
            runCatching { cm.allNetworks }.getOrNull().orEmpty().mapNotNull { n ->
                runCatching { cm.getNetworkCapabilities(n) }.getOrNull()
                    ?.takeIf { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
            }
        }

        if (physicalCandidates.any { it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) }) {
            return NetworkState.Ethernet(isVpnActive = vpnUp, vpnInterface = normalizedIface)
        }
        val physWifi = physicalCandidates.firstOrNull { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
        if (physWifi != null) {
            return NetworkState.Wifi(
                level = wifiLevel(physWifi),
                isVpnActive = vpnUp,
                vpnInterface = normalizedIface,
            )
        }

        // Último recurso si el sistema propagó el bit de transporte en el propio defaultCaps del túnel.
        if (defaultCaps != null) {
            if (defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return NetworkState.Ethernet(isVpnActive = vpnUp, vpnInterface = normalizedIface)
            }
            if (defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return NetworkState.Wifi(
                    level = wifiLevel(defaultCaps),
                    isVpnActive = vpnUp,
                    vpnInterface = normalizedIface,
                )
            }
        }

        return NetworkState.Disconnected(isVpnActive = vpnUp, vpnInterface = normalizedIface)
    }

    @Suppress("DEPRECATION")
    private fun wifiLevel(caps: NetworkCapabilities): Int {
        // 1) RSSI real expuesto por las capabilities físicas (sin permisos de ubicación ni escaneo).
        val strength = caps.signalStrength
        if (strength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) return rssiToLevel(strength)
        // 2) Enlace actual ya asociado (lectura puntual, no escaneo).
        val info = (caps.transportInfo as? WifiInfo) ?: wifi?.connectionInfo
        val rssi = info?.rssi ?: return 0
        return if (rssi == -127) 0 else rssiToLevel(rssi)
    }

    companion object {
        private const val DEFAULT_VPN_IFACE_LABEL = "vpn"
        private val TUN_DEVICE_REGEX = Regex("^tun\\d+$")
        private val WG_DEVICE_REGEX = Regex("^wg[a-z0-9_-]*$")
        private val OTHER_VPN_DEVICE_REGEX = Regex("^(ppp|tap|utun)\\d+$")

        private val EXCLUDED_SYSTEM_PREFIXES = arrayOf(
            "lo",
            "eth",
            "wlan",
            "p2p",
            "ap",
            "aware",
            "tunl",    // Dispositivo kernel IPIP (tunl0), NO es /dev/tun
            "v4-",     // 464XLAT NAT64 (v4-eth0 / v4-wlan0)
            "clat",    // 464XLAT clat4
            "rmnet",   // Datos móviles Qualcomm
            "ccmni",   // Datos móviles MediaTek
            "dummy",
            "ifb",
            "sit",
            "gre",
            "erspan",
            "ip_vti",
            "ip6",
            "bond",
            "br",
            "docker",
            "veth",
            "pan",
            "bt-",
            "usb",
        )

        /**
         * Verifica si un nombre de interfaz corresponde a un túnel VPN (`tun0` de WireGuard GoBackend,
         * `wg0` / `wg-*` de WireGuard kernel, o interfaz L3 point-to-point de `wg-quick`) descartando
         * dispositivos virtuales del kernel Android/Linux (`tunl0`, `v4-wlan0`, `clat4`, `dummy0`, etc.).
         */
        internal fun isVpnTunnelInterfaceName(rawName: String, isPointToPoint: Boolean = false): Boolean {
            val name = rawName.trim().lowercase(Locale.ROOT)
            if (name.isEmpty()) return false
            if (EXCLUDED_SYSTEM_PREFIXES.any { name == it || name.startsWith(it) }) return false
            if (TUN_DEVICE_REGEX.matches(name) ||
                WG_DEVICE_REGEX.matches(name) ||
                OTHER_VPN_DEVICE_REGEX.matches(name)
            ) {
                return true
            }
            // WgQuickBackend crea la interfaz con el nombre del perfil `.conf` (p. ej. "casa", "mullvad"):
            // en Linux/Android es siempre una interfaz L3 POINTOPOINT activa con IP unicast asignada.
            return isPointToPoint
        }

        internal fun hasUsableTunnelAddress(addresses: Iterable<InetAddress>): Boolean =
            addresses.any { addr ->
                !addr.isLoopbackAddress && !addr.isLinkLocalAddress && !addr.isAnyLocalAddress
            }

        private fun findActiveSystemTunnelInterface(): String? = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            var fallbackMatch: String? = null
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement() ?: continue
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.orEmpty()
                val p2p = runCatching { ni.isPointToPoint }.getOrDefault(false)
                if (!isVpnTunnelInterfaceName(name, isPointToPoint = p2p)) continue
                val addrs = ni.inetAddresses?.asSequence()?.toList().orEmpty()
                if (!hasUsableTunnelAddress(addrs)) continue
                // Prioriza interfaces explícitas de WireGuard (wg*) si coexisten.
                if (name.startsWith("wg", ignoreCase = true)) return name
                if (fallbackMatch == null) fallbackMatch = name
            }
            fallbackMatch
        }.getOrNull()
    }
}
