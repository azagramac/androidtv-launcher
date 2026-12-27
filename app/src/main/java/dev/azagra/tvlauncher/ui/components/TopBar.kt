package dev.azagra.tvlauncher.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkWifi1Bar
import androidx.compose.material.icons.rounded.NetworkWifi2Bar
import androidx.compose.material.icons.rounded.NetworkWifi3Bar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalWifi0Bar
import androidx.compose.material.icons.rounded.SignalWifi4Bar
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.NetworkState
import dev.azagra.tvlauncher.ui.theme.DynamicAccentTokens
import dev.azagra.tvlauncher.ui.theme.TvColors

/**
 * Barra superior compacta calibrada para 960x540 dp: píldoras de navegación a la izquierda,
 * cápsula de estado (red + hora) a la derecha.
 */
@Composable
fun TopBar(
    tab: NavTab,
    network: NetworkState,
    clock: ClockState,
    accent: DynamicAccentTokens,
    activeTabFocus: FocusRequester,
    resolveDownFocus: () -> FocusRequester,
    onNavigateDown: () -> Boolean,
    onTab: (NavTab) -> Unit,
    modifier: Modifier = Modifier,
    isAppsView: Boolean = false,
    isAppsLight: Boolean = false,
    isWireGuardAvailable: Boolean = false,
) {
    val appsSurfaceMix by animateFloatAsState(
        targetValue = if (isAppsView) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "topAppsSurfaceMix",
    )
    val lightMix by animateFloatAsState(
        targetValue = if (isAppsView && isAppsLight) 1f else 0f,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "topAppsLightMix",
    )
    val pillSelectedText = lerp(TvColors.OnSurface, Color(0xFF0E1116), lightMix)
    val pillIdleText = lerp(
        lerp(TvColors.OnSurfaceVariant, Color(0xFFE2E4EC), appsSurfaceMix),
        Color(0xFF22262E),
        lightMix,
    )
    val pillFocusFill = lerp(TvColors.OnSurface, Color(0xFF14171D), lightMix)
    val pillFocusText = lerp(TvColors.Background, Color(0xFFF5F7FA), lightMix)
    val pillSelectedBg = lerp(
        lerp(accent.buttonContainer.copy(alpha = 0.22f), Color(0x33FFFFFF), appsSurfaceMix),
        Color(0x26101318),
        lightMix,
    )
    val capsuleBg = lerp(
        lerp(TvColors.Surface1.copy(alpha = 0.72f), Color(0x6611141B), appsSurfaceMix),
        Color(0x47FFFFFF),
        lightMix,
    )
    val capsuleBorder = lerp(
        lerp(TvColors.SubtleBorder, Color(0x33FFFFFF), appsSurfaceMix),
        Color(0x38101318),
        lightMix,
    )
    val downKeyHandler = Modifier.onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
            onNavigateDown()
        } else {
            false
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NavPill(
                icon = Icons.Rounded.Home,
                label = stringResource(R.string.nav_home),
                selected = tab == NavTab.HOME,
                selectedBg = pillSelectedBg,
                selectedTextColor = pillSelectedText,
                idleTextColor = pillIdleText,
                focusFillColor = pillFocusFill,
                focusTextColor = pillFocusText,
                modifier = Modifier
                    .then(if (tab == NavTab.HOME) Modifier.focusRequester(activeTabFocus) else Modifier)
                    .focusProperties { down = resolveDownFocus() }
                    .then(downKeyHandler),
            ) { onTab(NavTab.HOME) }
            NavPill(
                icon = Icons.Rounded.Apps,
                label = stringResource(R.string.nav_apps),
                selected = tab == NavTab.APPS,
                selectedBg = pillSelectedBg,
                selectedTextColor = pillSelectedText,
                idleTextColor = pillIdleText,
                focusFillColor = pillFocusFill,
                focusTextColor = pillFocusText,
                modifier = Modifier
                    .then(if (tab == NavTab.APPS) Modifier.focusRequester(activeTabFocus) else Modifier)
                    .focusProperties { down = resolveDownFocus() }
                    .then(downKeyHandler),
            ) { onTab(NavTab.APPS) }
            NavPill(
                icon = Icons.Rounded.Settings,
                label = stringResource(R.string.nav_settings),
                selected = tab == NavTab.SETTINGS,
                selectedBg = pillSelectedBg,
                selectedTextColor = pillSelectedText,
                idleTextColor = pillIdleText,
                focusFillColor = pillFocusFill,
                focusTextColor = pillFocusText,
                modifier = Modifier
                    .then(if (tab == NavTab.SETTINGS) Modifier.focusRequester(activeTabFocus) else Modifier)
                    .focusProperties { down = resolveDownFocus() }
                    .then(downKeyHandler),
            ) { onTab(NavTab.SETTINGS) }
        }
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(capsuleBg)
                .border(1.dp, capsuleBorder, CircleShape)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NetworkIndicator(network, tint = pillIdleText)
            if (network.isVpnActive) {
                Spacer(Modifier.width(8.dp))
                val useWgIcon = isWireGuardAvailable ||
                    network.vpnInterface?.startsWith("wg", ignoreCase = true) == true
                VpnActiveBadge(isWireGuard = useWgIcon)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = clock.formattedTime,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = pillSelectedText,
            )
        }
    }
}

@Composable
private fun NavPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    selectedBg: Color,
    selectedTextColor: Color,
    idleTextColor: Color,
    focusFillColor: Color,
    focusTextColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Spring expresivo; el estado (State) se lee solo en graphicsLayer/drawBehind => sin recomposiciones por frame.
    val scale = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pillScale",
    )
    val fill = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "pillFill",
    )
    val idle = if (selected) selectedBg else Color.Transparent
    val contentColor = when {
        focused -> focusTextColor
        selected -> selectedTextColor
        else -> idleTextColor
    }
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(CircleShape)
            .drawBehind {
                drawRect(idle)
                drawRect(focusFillColor.copy(alpha = fill.value))
            }
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun VpnActiveBadge(isWireGuard: Boolean = false) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xFF30D158))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
    ) {
        Icon(
            imageVector = if (isWireGuard) BrandVectors.WireGuard else Icons.Rounded.Lock,
            contentDescription = if (isWireGuard) "WireGuard VPN" else "VPN",
            tint = Color(0xFF06290F),
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = "VPN",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = Color(0xFF06290F),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun NetworkIndicator(network: NetworkState, tint: Color = TvColors.OnSurfaceVariant) {
    val (icon, desc) = when (network) {
        is NetworkState.Ethernet -> Icons.Rounded.Lan to stringResource(R.string.network_ethernet)
        is NetworkState.Disconnected -> Icons.Rounded.SignalWifiOff to stringResource(R.string.network_disconnected)
        is NetworkState.Wifi -> when (network.level) {
            0 -> Icons.Rounded.SignalWifi0Bar
            1 -> Icons.Rounded.NetworkWifi1Bar
            2 -> Icons.Rounded.NetworkWifi2Bar
            3 -> Icons.Rounded.NetworkWifi3Bar
            else -> Icons.Rounded.SignalWifi4Bar
        } to stringResource(R.string.network_wifi)
    }
    Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(18.dp))
}
