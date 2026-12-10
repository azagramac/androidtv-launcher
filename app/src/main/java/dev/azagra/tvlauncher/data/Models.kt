package dev.azagra.tvlauncher.data

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

enum class NavTab { HOME, APPS, SETTINGS }

enum class IconContainerStyle(val cornerDp: Int) {
    ROUNDED_22(22),
    SQUIRCLE_28(28),
    CLASSIC_16(16),
}

@Immutable
data class TvAppInfo(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isTvApp: Boolean,
    val icon: ImageBitmap?,
    val banner: ImageBitmap? = null,
) {
    val key: String get() = "$packageName/$activityName"
}

@Immutable
data class TvPreviewItem(
    val id: Long,
    val packageName: String,
    val title: String,
    val subtitle: String?,
    val posterArtUri: String?,
    val intentUri: String?,
    val isWatchNext: Boolean,
    /** 0f..1f, o null si no aplica. */
    val playbackProgress: Float?,
)

sealed interface TvPreviewState {
    @Immutable
    data object Idle : TvPreviewState

    @Immutable
    data object Loading : TvPreviewState

    @Immutable
    data class Content(val packageName: String, val items: List<TvPreviewItem>) : TvPreviewState

    @Immutable
    data class FallbackBanner(
        val packageName: String,
        val appLabel: String,
        val banner: ImageBitmap?,
    ) : TvPreviewState
}

sealed interface NetworkState {
    @Immutable
    data object Disconnected : NetworkState

    @Immutable
    data object Ethernet : NetworkState

    /** level en 0..4 */
    @Immutable
    data class Wifi(val level: Int) : NetworkState
}

@Immutable
data class ClockState(val formattedTime: String)

@Immutable
data class TvLauncherSettings(
    val iconStyle: IconContainerStyle = IconContainerStyle.ROUNDED_22,
    val showContentPreview: Boolean = true,
    val showNonTvApps: Boolean = false,
    /** Orden = orden de visualización en el dock. */
    val pinnedPackages: List<String> = emptyList(),
)

/** Mapeo puro RSSI (dBm) -> nivel 0..4. Testeable sin Android. */
fun rssiToLevel(rssi: Int): Int = when {
    rssi >= -55 -> 4
    rssi >= -66 -> 3
    rssi >= -77 -> 2
    rssi >= -88 -> 1
    else -> 0
}
