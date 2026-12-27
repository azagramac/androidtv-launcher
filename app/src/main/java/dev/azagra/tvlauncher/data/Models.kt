package dev.azagra.tvlauncher.data

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

enum class NavTab { HOME, APPS, SETTINGS }

enum class IconContainerStyle(val cornerDp: Int) {
    ROUNDED_22(22),
    SQUIRCLE_28(28),
    CLASSIC_16(16),
}

enum class AppsThemeMode {
    AUTO,
    DARK,
    LIGHT,
}

@Immutable
data class TvAppInfo(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isTvApp: Boolean,
    val icon: ImageBitmap?,
    val banner: ImageBitmap? = null,
    val accentColor: Int = DEFAULT_APP_ACCENT,
    val accentSecondaryColor: Int = DEFAULT_APP_ACCENT,
) {
    val key: String get() = "$packageName/$activityName"

    companion object {
        const val DEFAULT_APP_ACCENT = 0xFF3B82F6.toInt()
    }
}

@Immutable
data class PreviewMediaItem(
    val id: String,
    val packageName: String,
    val title: String,
    val subtitle: String,
    val backdropUrl: String,
    val posterUrl: String?,
    val deepLinkUri: Uri?,
    /** 0f..1f, o null si no aplica. */
    val playbackProgress: Float? = null,
)

sealed interface AppHomePreviewState {
    /** Apps con catálogo/novedades (Prime Video, Disney+, Jellyfin, etc.) */
    @Immutable
    data class RichContent(
        val packageName: String,
        val sectionTitle: String,
        val sectionSubtitle: String,
        val items: List<PreviewMediaItem>,
        val usePosterCollageWallpaper: Boolean = false,
        val fallbackBanner: ImageBitmap? = null,
        val isTmdbCatalog: Boolean = false,
    ) : AppHomePreviewState

    /** Apps sin feed (YouTube sin sesión, TDT Spain, TV Live, Play Store) */
    @Immutable
    data class AmbientBrandOnly(
        val packageName: String,
        val appLabel: String,
        val fallbackBanner: ImageBitmap?,
    ) : AppHomePreviewState
}

sealed interface NetworkState {
    val isVpnActive: Boolean
    /** Interfaz activa del túnel VPN (p. ej. "tun0" en WireGuard GoBackend o "wg0" en kernel), o null. */
    val vpnInterface: String?

    @Immutable
    data class Disconnected(
        override val isVpnActive: Boolean = false,
        override val vpnInterface: String? = null,
    ) : NetworkState

    @Immutable
    data class Ethernet(
        override val isVpnActive: Boolean = false,
        override val vpnInterface: String? = null,
    ) : NetworkState

    /** level en 0..4 */
    @Immutable
    data class Wifi(
        val level: Int,
        override val isVpnActive: Boolean = false,
        override val vpnInterface: String? = null,
    ) : NetworkState
}

@Immutable
data class ClockState(
    val formattedTime: String,
    val isNight: Boolean = true,
)

@Immutable
data class TvLauncherSettings(
    val iconStyle: IconContainerStyle = IconContainerStyle.ROUNDED_22,
    val appsThemeMode: AppsThemeMode = AppsThemeMode.AUTO,
    val showContentPreview: Boolean = true,
    val showNonTvApps: Boolean = false,
    /** Orden = orden de visualización en el dock. */
    val pinnedPackages: List<String> = emptyList(),
    /** Configuración opcional del servidor local Jellyfin (prioritaria sobre TvProvider) y clave TMDB. */
    val jellyfinUrl: String = "",
    val jellyfinApiKey: String = "",
    val tmdbApiKey: String = "",
)

/** Mapeo puro RSSI (dBm) -> nivel 0..4. Testeable sin Android. */
fun rssiToLevel(rssi: Int): Int = when {
    rssi >= -55 -> 4
    rssi >= -66 -> 3
    rssi >= -77 -> 2
    rssi >= -88 -> 1
    else -> 0
}
