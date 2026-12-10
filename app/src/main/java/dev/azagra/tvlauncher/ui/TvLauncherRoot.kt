package dev.azagra.tvlauncher.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.TvLauncherUiState
import dev.azagra.tvlauncher.TvLauncherViewModel
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.ui.components.AmbientWallpaperLayer
import dev.azagra.tvlauncher.ui.components.AppActionDialog
import dev.azagra.tvlauncher.ui.components.AppDock
import dev.azagra.tvlauncher.ui.components.AppGrid
import dev.azagra.tvlauncher.ui.components.ContextualContentRow
import dev.azagra.tvlauncher.ui.components.SettingsDrawer
import dev.azagra.tvlauncher.ui.components.TopBar
import dev.azagra.tvlauncher.ui.theme.TvColors
import dev.azagra.tvlauncher.ui.theme.dynamicAccentTokens

@Composable
fun TvLauncherRoot(state: TvLauncherUiState, viewModel: TvLauncherViewModel) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val topBarFocus = remember { FocusRequester() }
    val dockFocus = remember { FocusRequester() }
    val carouselFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val drawerFocus = remember { FocusRequester() }
    var menuApp by remember { mutableStateOf<TvAppInfo?>(null) }

    // Caché O(1) de pares de colores dominantes (primario -> secundario) por packageName para respuesta instantánea (0 ms).
    val appColorCache = remember { mutableStateMapOf<String, Pair<Color, Color>>() }
    LaunchedEffect(state.apps) {
        state.apps.forEach { app ->
            if (app.packageName !in appColorCache) {
                appColorCache[app.packageName] = Color(app.accentColor) to Color(app.accentSecondaryColor)
            }
        }
    }

    val currentAccent = Color(state.accentColor)
    val accentTokens = remember(state.accentColor) {
        dynamicAccentTokens(currentAccent)
    }

    val homeApps = remember(state.pinned, state.apps) {
        val pinnedPkgs = state.pinned.mapTo(HashSet()) { it.packageName }
        state.pinned + state.apps.filter { it.packageName !in pinnedPkgs }
    }
    val hasApps = homeApps.isNotEmpty()
    val hasRichCarousel = (state.preview as? AppHomePreviewState.RichContent)?.items?.isNotEmpty() == true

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

    LaunchedEffect(state.message) {
        state.message?.let { m ->
            val text = if (m.arg != null) resources.getString(m.resId, m.arg) else resources.getString(m.resId)
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            viewModel.clearMessage()
        }
    }

    BackHandler {
        TvDiagLog.nav("backPressed", "tab=${state.tab} moving=${state.movingPackage}")
        when {
            state.movingPackage != null -> viewModel.stopMoving()
            state.tab != NavTab.HOME -> viewModel.selectTab(NavTab.HOME)
            else -> viewModel.goHome()
        }
    }

    Box(Modifier.fillMaxSize()) {
        // CAPA 1: Fondo ambiental dinámico a pantalla completa (backdrop / collage Jellyfin / marca).
        AmbientWallpaperLayer(
            preview = state.preview,
            focusedBackdropUrl = state.focusedPreviewBackdrop,
            accentColor = currentAccent,
        )

        // CAPA 2 + CAPA 3: Cabecera superior, carrusel contextual (sin botón "Abrir aplicación") y dock inferior.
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
                activeTabFocus = topBarFocus,
                downFocus = when {
                    state.tab == NavTab.APPS -> gridFocus
                    state.settings.showContentPreview && hasRichCarousel -> carouselFocus
                    else -> dockFocus
                },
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
                                colorCache = appColorCache,
                                firstItemFocus = gridFocus,
                                onFocused = viewModel::onAppFocused,
                                onClick = viewModel::launchApp,
                                onMenu = { menuApp = it },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            Spacer(Modifier.weight(1f))
                            if (state.settings.showContentPreview) {
                                ContextualContentRow(
                                    state = state.preview,
                                    accentColor = accentTokens.buttonContainer,
                                    carouselFocus = carouselFocus,
                                    upFocus = topBarFocus,
                                    downFocus = dockFocus,
                                    onItemFocused = viewModel::onPreviewItemFocused,
                                    onItemClick = viewModel::launchPreview,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            if (hasApps) {
                                AppDock(
                                    apps = homeApps,
                                    style = state.settings.iconStyle,
                                    colorCache = appColorCache,
                                    firstItemFocus = dockFocus,
                                    upFocus = if (state.settings.showContentPreview && hasRichCarousel) carouselFocus else topBarFocus,
                                    homeTick = state.homeTick,
                                    movingPackage = state.movingPackage,
                                    onAccentColor = accentTokens.onButtonContainer,
                                    onFocused = viewModel::onAppFocused,
                                    onClick = viewModel::launchApp,
                                    onMenu = { menuApp = it },
                                    onMove = viewModel::moveApp,
                                    onStopMoving = viewModel::stopMoving,
                                    onBackAtHome = viewModel::goHome,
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
                                    color = if (state.movingPackage != null) accentTokens.buttonContainer else Color.White.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(start = 48.dp, bottom = 14.dp),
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
