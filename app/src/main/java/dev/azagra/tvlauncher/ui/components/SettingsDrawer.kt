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
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.azagra.tvlauncher.BuildConfig
import dev.azagra.tvlauncher.ManualOtaStatus
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.AppsThemeMode
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.NetworkState
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.ui.theme.DynamicAccentTokens
import dev.azagra.tvlauncher.ui.theme.TvColors
import kotlinx.coroutines.flow.StateFlow

/**
 * Hoja flotante compacta de Ajustes rápidos:
 * información básica (red + VPN + hora), accesos del sistema, proveedores de contenido
 * (TMDB configurables directamente con el mando), estética y copia de seguridad.
 */
@Composable
fun SettingsDrawer(
    settings: TvLauncherSettings,
    network: NetworkState,
    clock: ClockState,
    developerOptionsAvailable: Boolean,
    wireGuardAvailable: Boolean,
    hasBuiltInTmdbKey: Boolean,
    manualOtaStatusFlow: StateFlow<ManualOtaStatus>,
    accent: DynamicAccentTokens,
    firstItemFocus: FocusRequester,
    onNetwork: () -> Unit,
    onVpn: () -> Unit,
    onAllApps: () -> Unit,
    onSystem: () -> Unit,
    onDeveloperOptions: () -> Unit,
    onCycleAppsTheme: () -> Unit,
    onCycleIconStyle: () -> Unit,
    onShowPreview: (Boolean) -> Unit,
    onShowNonTv: (Boolean) -> Unit,
    onSaveJellyfin: (url: String, apiKey: String) -> Unit,
    onSaveTmdb: (apiKey: String) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onCheckUpdates: (onUpdateFound: () -> Unit) -> Unit,
    onResetManualOta: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val on = stringResource(R.string.settings_on)
    val off = stringResource(R.string.settings_off)
    val sheetShape = RoundedCornerShape(28.dp)
    val accentColor = accent.buttonContainer

    var showJellyfinDialog by remember { mutableStateOf(false) }
    var showTmdbDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    val versionBadge = remember {
        val raw = BuildConfig.VERSION_NAME
        if (raw.startsWith("v", ignoreCase = true)) raw else "v$raw"
    }
    val isWireGuardProvider = wireGuardAvailable ||
        network.vpnInterface?.startsWith("wg", ignoreCase = true) == true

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
    val (appsThemeIcon, appsThemeLabel, appsThemeSubtitle) = when (settings.appsThemeMode) {
        AppsThemeMode.AUTO -> Triple(
            Icons.Rounded.BrightnessAuto,
            stringResource(R.string.theme_mode_auto),
            stringResource(R.string.settings_apps_theme_sub_auto),
        )
        AppsThemeMode.DARK -> Triple(
            Icons.Rounded.DarkMode,
            stringResource(R.string.theme_mode_dark),
            null,
        )
        AppsThemeMode.LIGHT -> Triple(
            Icons.Rounded.LightMode,
            stringResource(R.string.theme_mode_light),
            null,
        )
    }

    val jellyfinConfigured = settings.jellyfinUrl.isNotBlank() && settings.jellyfinApiKey.isNotBlank()
    val jellyfinStatus = if (jellyfinConfigured) {
        stringResource(R.string.settings_provider_configured)
    } else {
        stringResource(R.string.settings_provider_native)
    }
    val tmdbStatus = when {
        settings.tmdbApiKey.isNotBlank() -> stringResource(R.string.settings_provider_configured)
        hasBuiltInTmdbKey -> stringResource(R.string.settings_provider_builtin)
        else -> stringResource(R.string.settings_provider_not_set)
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
                if (network.isVpnActive) {
                    Icon(
                        imageVector = if (isWireGuardProvider) BrandVectors.WireGuard else Icons.Rounded.Lock,
                        contentDescription = "VPN",
                        tint = Color(0xFF30D158),
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = clock.formattedTime,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = TvColors.OnSurface,
                )
            }
        }

        // Red, VPN (WireGuard) y sistema
        ActionRow(
            icon = netIcon,
            text = netLabel,
            onClick = onNetwork,
            modifier = Modifier.focusRequester(firstItemFocus),
            trailing = netStatus,
            selected = network !is NetworkState.Disconnected,
            accentColor = accentColor,
        )
        if (wireGuardAvailable || network.isVpnActive) {
            val vpnTitle = stringResource(
                if (isWireGuardProvider) R.string.vpn_wireguard else R.string.vpn_generic,
            )
            val vpnSubtitle = network.vpnInterface?.let { iface ->
                stringResource(R.string.vpn_active_tunnel, iface)
            }
            val vpnStatus = stringResource(
                if (network.isVpnActive) R.string.network_connected else R.string.vpn_disconnected,
            )
            ActionRow(
                icon = if (isWireGuardProvider) BrandVectors.WireGuard else Icons.Rounded.Lock,
                text = vpnTitle,
                subtitle = vpnSubtitle,
                onClick = onVpn,
                trailing = vpnStatus,
                selected = network.isVpnActive,
                accentColor = if (network.isVpnActive) Color(0xFF30D158) else accentColor,
            )
        }
        ActionRow(Icons.Rounded.Apps, stringResource(R.string.settings_all_apps), onAllApps, accentColor = accentColor)
        ActionRow(Icons.Rounded.Settings, stringResource(R.string.settings_system), onSystem, accentColor = accentColor)
        if (developerOptionsAvailable) {
            ActionRow(Icons.Rounded.Code, stringResource(R.string.settings_developer), onDeveloperOptions, accentColor = accentColor)
        }

        // Proveedores de contenido (Jellyfin + TMDB) configurables desde la UI
        Text(
            text = stringResource(R.string.settings_section_providers),
            style = MaterialTheme.typography.labelLarge,
            color = TvColors.OnSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        ActionRow(
            icon = Icons.Rounded.Dns,
            text = stringResource(R.string.settings_provider_jellyfin),
            onClick = { showJellyfinDialog = true },
            selected = jellyfinConfigured,
            trailing = jellyfinStatus,
            accentColor = accentColor,
        )
        ActionRow(
            icon = Icons.Rounded.Cloud,
            text = stringResource(R.string.settings_provider_tmdb),
            onClick = { showTmdbDialog = true },
            selected = settings.tmdbApiKey.isNotBlank() || hasBuiltInTmdbKey,
            trailing = tmdbStatus,
            accentColor = accentColor,
        )

        // Estética y visualización
        Text(
            text = stringResource(R.string.settings_section_appearance),
            style = MaterialTheme.typography.labelLarge,
            color = TvColors.OnSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        ActionRow(
            icon = appsThemeIcon,
            text = stringResource(R.string.settings_apps_theme),
            subtitle = appsThemeSubtitle,
            onClick = onCycleAppsTheme,
            selected = settings.appsThemeMode != AppsThemeMode.AUTO,
            trailing = appsThemeLabel,
            accentColor = accentColor,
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

        ActionRow(
            icon = Icons.Rounded.Info,
            text = stringResource(R.string.settings_about),
            onClick = {
                onResetManualOta()
                showAboutDialog = true
            },
            trailing = versionBadge,
            accentColor = accentColor,
        )
    }

    if (showJellyfinDialog) {
        JellyfinConfigDialog(
            initialUrl = settings.jellyfinUrl,
            initialToken = settings.jellyfinApiKey,
            accentColor = accentColor,
            onDismiss = { showJellyfinDialog = false },
            onSave = { url, token ->
                onSaveJellyfin(url, token)
                showJellyfinDialog = false
            },
        )
    }

    if (showTmdbDialog) {
        TmdbConfigDialog(
            initialKey = settings.tmdbApiKey,
            accentColor = accentColor,
            onDismiss = { showTmdbDialog = false },
            onSave = { key ->
                onSaveTmdb(key)
                showTmdbDialog = false
            },
        )
    }

    if (showAboutDialog) {
        AboutDialog(
            manualOtaStatusFlow = manualOtaStatusFlow,
            accentColor = accentColor,
            onCheckUpdates = {
                onCheckUpdates { showAboutDialog = false }
            },
            onDismiss = {
                showAboutDialog = false
                onResetManualOta()
            },
        )
    }
}

@Composable
private fun JellyfinConfigDialog(
    initialUrl: String,
    initialToken: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSave: (url: String, token: String) -> Unit,
) {
    var url by remember { mutableStateOf(initialUrl) }
    var token by remember { mutableStateOf(initialToken) }
    val urlFocus = remember { FocusRequester() }
    val tokenFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    val shape = RoundedCornerShape(28.dp)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(shape)
                .background(TvColors.Surface1)
                .border(1.dp, TvColors.SubtleBorder, shape)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.dialog_jellyfin_title),
                style = MaterialTheme.typography.titleLarge,
                color = TvColors.OnSurface,
            )
            Text(
                text = stringResource(R.string.dialog_jellyfin_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.OnSurfaceVariant,
            )
            ProviderTextField(
                value = url,
                onValueChange = { url = it },
                label = stringResource(R.string.dialog_jellyfin_url),
                accentColor = accentColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(urlFocus)
                    .focusProperties { down = tokenFocus }
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
                            runCatching { tokenFocus.requestFocus() }.getOrDefault(false)
                        } else {
                            false
                        }
                    },
            )
            ProviderTextField(
                value = token,
                onValueChange = { token = it },
                label = stringResource(R.string.dialog_jellyfin_token),
                accentColor = accentColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(tokenFocus)
                    .focusProperties {
                        up = urlFocus
                        down = saveFocus
                    }
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
                            runCatching { saveFocus.requestFocus() }.getOrDefault(false)
                        } else if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) {
                            runCatching { urlFocus.requestFocus() }.getOrDefault(false)
                        } else {
                            false
                        }
                    },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionRow(
                    icon = Icons.Rounded.Check,
                    text = stringResource(R.string.action_save),
                    onClick = { onSave(url, token) },
                    modifier = Modifier.weight(1f).focusRequester(saveFocus),
                    selected = true,
                    accentColor = accentColor,
                )
                ActionRow(
                    icon = Icons.Rounded.DeleteOutline,
                    text = stringResource(R.string.action_clear),
                    onClick = { onSave("", "") },
                    modifier = Modifier.weight(1f),
                    accentColor = accentColor,
                )
                ActionRow(
                    icon = Icons.Rounded.Close,
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    accentColor = accentColor,
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { urlFocus.requestFocus() }
    }
}

@Composable
private fun TmdbConfigDialog(
    initialKey: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSave: (key: String) -> Unit,
) {
    var key by remember { mutableStateOf(initialKey) }
    val firstFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    val shape = RoundedCornerShape(28.dp)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(shape)
                .background(TvColors.Surface1)
                .border(1.dp, TvColors.SubtleBorder, shape)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.dialog_tmdb_title),
                style = MaterialTheme.typography.titleLarge,
                color = TvColors.OnSurface,
            )
            Text(
                text = stringResource(R.string.dialog_tmdb_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.OnSurfaceVariant,
            )
            ProviderTextField(
                value = key,
                onValueChange = { key = it },
                label = stringResource(R.string.dialog_tmdb_key),
                accentColor = accentColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstFocus)
                    .focusProperties { down = saveFocus }
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
                            runCatching { saveFocus.requestFocus() }.getOrDefault(false)
                        } else {
                            false
                        }
                    },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionRow(
                    icon = Icons.Rounded.Check,
                    text = stringResource(R.string.action_save),
                    onClick = { onSave(key) },
                    modifier = Modifier.weight(1f).focusRequester(saveFocus),
                    selected = true,
                    accentColor = accentColor,
                )
                ActionRow(
                    icon = Icons.Rounded.DeleteOutline,
                    text = stringResource(R.string.action_clear),
                    onClick = { onSave("") },
                    modifier = Modifier.weight(1f),
                    accentColor = accentColor,
                )
                ActionRow(
                    icon = Icons.Rounded.Close,
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    accentColor = accentColor,
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }
}

@Composable
private fun ProviderTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = accentColor,
            unfocusedBorderColor = TvColors.SubtleBorder,
            focusedLabelColor = accentColor,
            unfocusedLabelColor = TvColors.OnSurfaceVariant,
            focusedTextColor = TvColors.OnSurface,
            unfocusedTextColor = TvColors.OnSurface,
            cursorColor = accentColor,
            focusedContainerColor = TvColors.Surface2,
            unfocusedContainerColor = TvColors.Surface2,
        ),
    )
}
