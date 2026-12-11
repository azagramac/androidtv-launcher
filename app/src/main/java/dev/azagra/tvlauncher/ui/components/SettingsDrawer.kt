package dev.azagra.tvlauncher.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.NetworkState
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.ui.theme.DynamicAccentTokens
import dev.azagra.tvlauncher.ui.theme.TvColors

/**
 * Hoja flotante compacta de Ajustes rápidos (cabe en una sola pantalla sin scroll):
 * información básica (red + hora), red adaptativa, accesos del sistema (incl. Opciones de desarrollo si están activas),
 * estética y copia de seguridad.
 */
@Composable
fun SettingsDrawer(
    settings: TvLauncherSettings,
    network: NetworkState,
    clock: ClockState,
    developerOptionsAvailable: Boolean,
    accent: DynamicAccentTokens,
    firstItemFocus: FocusRequester,
    onNetwork: () -> Unit,
    onAllApps: () -> Unit,
    onSystem: () -> Unit,
    onDeveloperOptions: () -> Unit,
    onCycleIconStyle: () -> Unit,
    onShowPreview: (Boolean) -> Unit,
    onShowNonTv: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val on = stringResource(R.string.settings_on)
    val off = stringResource(R.string.settings_off)
    val sheetShape = RoundedCornerShape(28.dp)
    val accentColor = accent.buttonContainer

    val (netIcon, netLabel, baseNetStatus) = when (network) {
        is NetworkState.Ethernet -> Triple(
            Icons.Rounded.Lan,
            stringResource(R.string.settings_network),
            stringResource(R.string.network_ethernet),
        )
        is NetworkState.Wifi -> Triple(
            Icons.Rounded.Wifi,
            stringResource(R.string.settings_wifi),
            stringResource(R.string.network_connected),
        )
        is NetworkState.Disconnected -> Triple(
            Icons.Rounded.SignalWifiOff,
            stringResource(R.string.settings_network),
            stringResource(R.string.network_disconnected),
        )
    }
    val netStatus = if (network.isVpnActive) "$baseNetStatus • VPN" else baseNetStatus

    val styleLabel = when (settings.iconStyle) {
        IconContainerStyle.ROUNDED_22 -> stringResource(R.string.style_rounded)
        IconContainerStyle.SQUIRCLE_28 -> stringResource(R.string.style_squircle)
        IconContainerStyle.CLASSIC_16 -> stringResource(R.string.style_classic)
    }

    Column(
        modifier = modifier
            .padding(top = 16.dp, bottom = 16.dp, end = 16.dp)
            .width(376.dp)
            .fillMaxHeight()
            .clip(sheetShape)
            .background(TvColors.Surface1)
            .border(1.dp, TvColors.SubtleBorder, sheetShape)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Cabecera con información básica (título + estado de red y hora).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = TvColors.OnSurface,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(TvColors.Surface2)
                    .border(1.dp, TvColors.SubtleBorder, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(netIcon, contentDescription = null, tint = accentColor, modifier = Modifier.size(15.dp))
                Text(
                    text = clock.formattedTime,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = TvColors.OnSurface,
                )
            }
        }

        // Red y sistema
        ActionRow(
            icon = netIcon,
            text = netLabel,
            onClick = onNetwork,
            modifier = Modifier.focusRequester(firstItemFocus),
            trailing = netStatus,
            selected = network !is NetworkState.Disconnected,
            accentColor = accentColor,
        )
        ActionRow(Icons.Rounded.Apps, stringResource(R.string.settings_all_apps), onAllApps, accentColor = accentColor)
        ActionRow(Icons.Rounded.Settings, stringResource(R.string.settings_system), onSystem, accentColor = accentColor)
        if (developerOptionsAvailable) {
            ActionRow(Icons.Rounded.Code, stringResource(R.string.settings_developer), onDeveloperOptions, accentColor = accentColor)
        }

        // Estética y visualización
        Text(
            text = stringResource(R.string.settings_section_appearance),
            style = MaterialTheme.typography.labelLarge,
            color = TvColors.OnSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        ActionRow(
            icon = Icons.Rounded.Palette,
            text = stringResource(R.string.settings_icon_style),
            onClick = onCycleIconStyle,
            trailing = styleLabel,
            accentColor = accentColor,
        )
        ActionRow(
            icon = Icons.Rounded.Visibility,
            text = stringResource(R.string.settings_show_preview),
            onClick = { onShowPreview(!settings.showContentPreview) },
            selected = settings.showContentPreview,
            trailing = if (settings.showContentPreview) on else off,
            accentColor = accentColor,
        )
        ActionRow(
            icon = Icons.Rounded.PhoneAndroid,
            text = stringResource(R.string.settings_show_non_tv),
            onClick = { onShowNonTv(!settings.showNonTvApps) },
            selected = settings.showNonTvApps,
            trailing = if (settings.showNonTvApps) on else off,
            accentColor = accentColor,
        )

        Spacer(Modifier.weight(1f))

        // Copia de seguridad compacta en dos botones lado a lado
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionRow(
                icon = Icons.Rounded.FileUpload,
                text = stringResource(R.string.settings_export_short),
                onClick = onExport,
                modifier = Modifier.weight(1f),
                accentColor = accentColor,
            )
            ActionRow(
                icon = Icons.Rounded.FileDownload,
                text = stringResource(R.string.settings_import_short),
                onClick = onImport,
                modifier = Modifier.weight(1f),
                accentColor = accentColor,
            )
        }
    }
}
