package dev.azagra.tvlauncher.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.ui.theme.DynamicAccentTokens
import dev.azagra.tvlauncher.ui.theme.TvColors

/** Hoja flotante Material 3 Expressive de ajustes rápidos: esquinas redondeadas, borde sutil y filas compactas. */
@Composable
fun SettingsDrawer(
    settings: TvLauncherSettings,
    accent: DynamicAccentTokens,
    firstItemFocus: FocusRequester,
    onSystem: () -> Unit,
    onDisplay: () -> Unit,
    onWifi: () -> Unit,
    onAllApps: () -> Unit,
    onIconStyle: (IconContainerStyle) -> Unit,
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

    Column(
        modifier = modifier
            .padding(top = 16.dp, bottom = 16.dp, end = 16.dp)
            .width(370.dp)
            .fillMaxHeight()
            .clip(sheetShape)
            .background(TvColors.Surface1)
            .border(1.dp, TvColors.SubtleBorder, sheetShape)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            color = TvColors.OnSurface,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        ActionRow(Icons.Rounded.Settings, stringResource(R.string.settings_system), onSystem, Modifier.focusRequester(firstItemFocus), accentColor = accentColor)
        ActionRow(Icons.Rounded.Tv, stringResource(R.string.settings_display), onDisplay, accentColor = accentColor)
        ActionRow(Icons.Rounded.Wifi, stringResource(R.string.settings_wifi), onWifi, accentColor = accentColor)
        ActionRow(Icons.Rounded.Apps, stringResource(R.string.settings_all_apps), onAllApps, accentColor = accentColor)

        Text(
            text = stringResource(R.string.settings_icon_style),
            style = MaterialTheme.typography.labelLarge,
            color = TvColors.OnSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        )
        ActionRow(
            Icons.Rounded.Palette,
            stringResource(R.string.style_rounded),
            { onIconStyle(IconContainerStyle.ROUNDED_22) },
            selected = settings.iconStyle == IconContainerStyle.ROUNDED_22,
            trailing = if (settings.iconStyle == IconContainerStyle.ROUNDED_22) on else null,
            accentColor = accentColor,
        )
        ActionRow(
            Icons.Rounded.Palette,
            stringResource(R.string.style_squircle),
            { onIconStyle(IconContainerStyle.SQUIRCLE_28) },
            selected = settings.iconStyle == IconContainerStyle.SQUIRCLE_28,
            trailing = if (settings.iconStyle == IconContainerStyle.SQUIRCLE_28) on else null,
            accentColor = accentColor,
        )
        ActionRow(
            Icons.Rounded.Palette,
            stringResource(R.string.style_classic),
            { onIconStyle(IconContainerStyle.CLASSIC_16) },
            selected = settings.iconStyle == IconContainerStyle.CLASSIC_16,
            trailing = if (settings.iconStyle == IconContainerStyle.CLASSIC_16) on else null,
            accentColor = accentColor,
        )

        ActionRow(
            Icons.Rounded.Visibility,
            stringResource(R.string.settings_show_preview),
            { onShowPreview(!settings.showContentPreview) },
            modifier = Modifier.padding(top = 12.dp),
            selected = settings.showContentPreview,
            trailing = if (settings.showContentPreview) on else off,
            accentColor = accentColor,
        )
        ActionRow(
            Icons.Rounded.PhoneAndroid,
            stringResource(R.string.settings_show_non_tv),
            { onShowNonTv(!settings.showNonTvApps) },
            selected = settings.showNonTvApps,
            trailing = if (settings.showNonTvApps) on else off,
            accentColor = accentColor,
        )
        ActionRow(
            Icons.Rounded.FileUpload,
            stringResource(R.string.settings_export),
            onExport,
            modifier = Modifier.padding(top = 12.dp),
            accentColor = accentColor,
        )
        ActionRow(Icons.Rounded.FileDownload, stringResource(R.string.settings_import), onImport, accentColor = accentColor)
    }
}
