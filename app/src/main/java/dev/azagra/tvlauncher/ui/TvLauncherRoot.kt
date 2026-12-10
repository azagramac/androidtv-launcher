package dev.azagra.tvlauncher.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.TvLauncherUiState
import dev.azagra.tvlauncher.TvLauncherViewModel
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.data.TvPreviewState
import dev.azagra.tvlauncher.ui.components.AppActionDialog
import dev.azagra.tvlauncher.ui.components.AppDock
import dev.azagra.tvlauncher.ui.components.AppGrid
import dev.azagra.tvlauncher.ui.components.PreviewHero
import dev.azagra.tvlauncher.ui.components.SettingsDrawer
import dev.azagra.tvlauncher.ui.components.TopBar
import dev.azagra.tvlauncher.ui.theme.TvColors
import dev.azagra.tvlauncher.ui.theme.dynamicAccentTokens

@Composable
fun TvLauncherRoot(state: TvLauncherUiState, viewModel: TvLauncherViewModel) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val dockFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val drawerFocus = remember { FocusRequester() }
    var menuApp by remember { mutableStateOf<TvAppInfo?>(null) }

    // Color ambiental: el State se lee solo en drawBehind (invalidación de dibujo, cero recomposición por frame).
    val ambientGlow = animateColorAsState(
        targetValue = Color(state.accentColor),
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "ambientAccent",
    )
    val accentTokens = remember(state.accentColor) {
        dynamicAccentTokens(Color(state.accentColor))
    }

    val homeApps = remember(state.pinned, state.apps) {
        val pinnedPkgs = state.pinned.mapTo(HashSet()) { it.packageName }
        state.pinned + state.apps.filter { it.packageName !in pinnedPkgs }
    }
    val hasApps = homeApps.isNotEmpty()
    val focusedAppIcon = remember(state.preview, state.apps) {
        val pkg = (state.preview as? TvPreviewState.FallbackBanner)?.packageName
        pkg?.let { p -> state.apps.firstOrNull { it.packageName == p }?.icon }
    }

    // Foco inicial / al cambiar de pestaña o pulsar HOME.
    LaunchedEffect(state.tab, state.homeTick, hasApps) {
        if (state.movingPackage != null) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val target = when (state.tab) {
            NavTab.HOME -> dockFocus
            NavTab.APPS -> gridFocus
            NavTab.SETTINGS -> drawerFocus
        }
        val res = runCatching { target.requestFocus() }
        TvDiagLog.focus("tabInitialFocus", "tab=${state.tab} homeTick=${state.homeTick} ok=${res.isSuccess}")
    }

    // Mensajes puntuales (exportar/importar) como Toast del sistema.
    LaunchedEffect(state.message) {
        state.message?.let { m ->
            val text = if (m.arg != null) resources.getString(m.resId, m.arg) else resources.getString(m.resId)
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            viewModel.clearMessage()
        }
    }

    // Como launcher, "Atrás" nunca cierra la actividad: sale de modo mover, vuelve a Inicio o reinicia foco al dock.
    BackHandler {
        TvDiagLog.nav("backPressed", "tab=${state.tab} moving=${state.movingPackage}")
        when {
            state.movingPackage != null -> viewModel.stopMoving()
            state.tab != NavTab.HOME -> viewModel.selectTab(NavTab.HOME)
            else -> viewModel.goHome()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(ambientGlow.value.copy(alpha = 0.34f), Color.Transparent),
                        center = Offset(size.width * 0.78f, size.height * 0.08f),
                        radius = size.width * 0.78f,
                    ),
                )
            },
    ) {
        // Contenido principal; con el panel de ajustes abierto no captura foco D-Pad.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties { canFocus = state.tab != NavTab.SETTINGS },
        ) {
            TopBar(
                tab = state.tab,
                network = state.network,
                clock = state.clock,
                accent = accentTokens,
                onTab = { target ->
                    if (target == NavTab.HOME && state.tab == NavTab.HOME) {
                        viewModel.goHome()
                    } else {
                        viewModel.selectTab(target)
                    }
                },
            )
            Box(Modifier.weight(1f).fillMaxSize()) {
                AnimatedContent(
                    targetState = state.tab == NavTab.APPS,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                    label = "tabContentTransition",
                ) { isAppsTab ->
                    if (isAppsTab) {
                        if (state.apps.isEmpty()) {
                            EmptyHint(stringResource(R.string.apps_empty))
                        } else {
                            AppGrid(
                                apps = state.apps,
                                style = state.settings.iconStyle,
                                firstItemFocus = gridFocus,
                                onFocused = viewModel::onAppFocused,
                                onClick = viewModel::launchApp,
                                onMenu = { menuApp = it },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            if (state.settings.showContentPreview) {
                                PreviewHero(
                                    state = state.preview,
                                    accent = accentTokens,
                                    focusedAppIcon = focusedAppIcon,
                                    downFocus = dockFocus,
                                    onItemClick = viewModel::launchPreview,
                                    onOpenApp = { pkg -> state.apps.firstOrNull { it.packageName == pkg }?.let(viewModel::launchApp) },
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (hasApps) {
                                AppDock(
                                    apps = homeApps,
                                    style = state.settings.iconStyle,
                                    firstItemFocus = dockFocus,
                                    homeTick = state.homeTick,
                                    movingPackage = state.movingPackage,
                                    accentColor = accentTokens.buttonContainer,
                                    onAccentColor = accentTokens.onButtonContainer,
                                    onFocused = viewModel::onAppFocused,
                                    onClick = viewModel::launchApp,
                                    onMenu = { menuApp = it },
                                    onMove = viewModel::moveApp,
                                    onStopMoving = viewModel::stopMoving,
                                )
                            } else {
                                EmptyHint(stringResource(R.string.apps_empty))
                            }
                            val bottomHint = when {
                                state.movingPackage != null -> stringResource(R.string.move_mode_hint)
                                state.pinned.isEmpty() && hasApps -> stringResource(R.string.favorites_empty)
                                else -> null
                            }
                            if (bottomHint != null) {
                                Text(
                                    text = bottomHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (state.movingPackage != null) accentTokens.buttonContainer else TvColors.OnSurfaceVariant,
                                    modifier = Modifier.padding(start = 44.dp, bottom = 14.dp),
                                )
                            } else {
                                Spacer(Modifier.padding(bottom = 14.dp))
                            }
                        }
                    }
                }
            }
        }

        // Scrim oscuro a pantalla completa detrás de la hoja flotante de ajustes.
        androidx.compose.animation.AnimatedVisibility(
            visible = state.tab == NavTab.SETTINGS,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(160)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvColors.Scrim),
            )
        }

        // Hoja flotante Material 3 Expressive de ajustes rápidos.
        androidx.compose.animation.AnimatedVisibility(
            visible = state.tab == NavTab.SETTINGS,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeOut(tween(150)),
        ) {
            SettingsDrawer(
                settings = state.settings,
                network = state.network,
                clock = state.clock,
                developerOptionsAvailable = state.developerOptionsAvailable,
                accent = accentTokens,
                firstItemFocus = drawerFocus,
                onNetwork = viewModel::openNetworkSettings,
                onAllApps = viewModel::openAllAppsSettings,
                onSystem = viewModel::openSystemSettings,
                onDeveloperOptions = viewModel::openDeveloperOptions,
                onCycleIconStyle = viewModel::cycleIconStyle,
                onShowPreview = viewModel::setShowContentPreview,
                onShowNonTv = viewModel::setShowNonTvApps,
                onExport = viewModel::exportBackup,
                onImport = viewModel::importBackup,
            )
        }
    }

    menuApp?.let { app ->
        val pinned = app.packageName in state.settings.pinnedPackages
        AppActionDialog(
            app = app,
            pinned = pinned,
            accentColor = accentTokens.buttonContainer,
            onDismiss = { menuApp = null },
            onOpen = { viewModel.launchApp(app) },
            onStartMove = { viewModel.startMoving(app) },
            onTogglePin = { viewModel.togglePin(app) },
            onInfo = { viewModel.openAppInfo(app) },
            onUninstall = { viewModel.uninstallApp(app) },
        )
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = TvColors.OnSurfaceVariant)
    }
}
