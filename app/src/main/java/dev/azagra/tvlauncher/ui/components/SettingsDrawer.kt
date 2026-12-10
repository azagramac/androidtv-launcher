package dev.azagra.tvlauncher.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.ui.theme.TvColors

/** Panel lateral de ajustes rápidos: 100 % iconografía Material Symbols Rounded y accesos reales al sistema. */
@Composable
fun SettingsDrawer(
    settings: TvLauncherSettings,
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
    Column(
        modifier = modifier
            .width(440.dp)
            .fillMaxHeight()
            .background(TvColors.Surface1)
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            color = TvColors.OnSurface,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        ActionRow(Icons.Rounded.Settings, stringResource(R.string.settings_system), onSystem, Modifier.focusRequester(firstItemFocus))
        ActionRow(Icons.Rounded.Tv, stringResource(R.string.settings_display), onDisplay)
        ActionRow(Icons.Rounded.Wifi, stringResource(R.string.settings_wifi), onWifi)
        ActionRow(Icons.Rounded.Apps, stringResource(R.string.settings_all_apps), onAllApps)

        Text(
            stringResource(R.string.settings_icon_style),
            style = MaterialTheme.typography.labelLarge,
            color = TvColors.OnSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp),
        )
        ActionRow(Icons.Rounded.Palette, stringResource(R.string.style_rounded), { onIconStyle(IconContainerStyle.ROUNDED_22) }, selected = settings.iconStyle == IconContainerStyle.ROUNDED_22, trailing = if (settings.iconStyle == IconContainerStyle.ROUNDED_22) on else null)
        ActionRow(Icons.Rounded.Palette, stringResource(R.string.style_squircle), { onIconStyle(IconContainerStyle.SQUIRCLE_28) }, selected = settings.iconStyle == IconContainerStyle.SQUIRCLE_28, trailing = if (settings.iconStyle == IconContainerStyle.SQUIRCLE_28) on else null)
        ActionRow(Icons.Rounded.Palette, stringResource(R.string.style_classic), { onIconStyle(IconContainerStyle.CLASSIC_16) }, selected = settings.iconStyle == IconContainerStyle.CLASSIC_16, trailing = if (settings.iconStyle == IconContainerStyle.CLASSIC_16) on else null)

        ActionRow(
            Icons.Rounded.Visibility,
            stringResource(R.string.settings_show_preview),
            { onShowPreview(!settings.showContentPreview) },
            modifier = Modifier.padding(top = 16.dp),
            trailing = if (settings.showContentPreview) on else off,
        )
        ActionRow(
            Icons.Rounded.PhoneAndroid,
            stringResource(R.string.settings_show_non_tv),
            { onShowNonTv(!settings.showNonTvApps) },
            trailing = if (settings.showNonTvApps) on else off,
        )
        ActionRow(Icons.Rounded.FileUpload, stringResource(R.string.settings_export), onExport, Modifier.padding(top = 16.dp))
        ActionRow(Icons.Rounded.FileDownload, stringResource(R.string.settings_import), onImport)
    }
}
