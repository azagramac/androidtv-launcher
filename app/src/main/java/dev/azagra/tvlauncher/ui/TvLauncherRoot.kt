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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.TvLauncherUiState
import dev.azagra.tvlauncher.TvLauncherViewModel
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.NetworkState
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
import kotlinx.coroutines.flow.StateFlow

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

    val homeApps = remember(state.pinned, state.apps) {
        val pinnedPkgs = state.pinned.mapTo(HashSet()) { it.packageName }
        state.pinned + state.apps.filter { it.packageName !in pinnedPkgs }
    }
    val hasApps = homeApps.isNotEmpty()

    // Resolución dinámica del foco superior sin recomponer AppDock cuando cambia el carrusel.
    val resolveDockUpFocus = remember(state.settings.showContentPreview) {
        {
            val hasRich = (viewModel.previewState.value.preview as? AppHomePreviewState.RichContent)
                ?.items?.isNotEmpty() == true
            if (state.settings.showContentPreview && hasRich) carouselFocus else topBarFocus
        }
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
        // CAPA 1: Fondo ambiental dinámico aislado (no recompone TvLauncherRoot ni AppDock).
        AmbientWallpaperLayer(
            previewStateFlow = viewModel.previewState,
            accentColorFlow = viewModel.accentColor,
        )

        // CAPA 2 + CAPA 3: Cabecera superior, carrusel contextual y dock inferior.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties { canFocus = state.tab != NavTab.SETTINGS },
        ) {
            TopBarSection(
                tab = state.tab,
                network = state.network,
                clock = state.clock,
                accentColorFlow = viewModel.accentColor,
                activeTabFocus = topBarFocus,
                resolveDownFocus = {
                    val hasRich = (viewModel.previewState.value.preview as? AppHomePreviewState.RichContent)
                        ?.items?.isNotEmpty() == true
                    when {
                        state.tab == NavTab.APPS -> gridFocus
                        state.settings.showContentPreview && hasRich -> carouselFocus
                        else -> dockFocus
                    }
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
                    transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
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
                                    previewStateFlow = viewModel.previewState,
                                    accentColorFlow = viewModel.accentColor,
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
                                    resolveUpFocus = resolveDockUpFocus,
                                    homeTick = state.homeTick,
                                    movingPackage = state.movingPackage,
                                    onAccentColor = TvColors.OnAccent,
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
                                    color = if (state.movingPackage != null) TvColors.Accent else Color.White.copy(alpha = 0.55f),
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
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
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
            exit = slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeOut(tween(140)),
        ) {
            SettingsDrawerSection(
                state = state,
                accentColorFlow = viewModel.accentColor,
                drawerFocus = drawerFocus,
                viewModel = viewModel,
            )
        }
    }

    menuApp?.let { app ->
        val pinned = app.packageName in state.settings.pinnedPackages
        val dialogAccent = remember(app.accentColor) { dynamicAccentTokens(Color(app.accentColor)).buttonContainer }
        AppActionDialog(
            app = app,
            pinned = pinned,
            accentColor = dialogAccent,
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
private fun TopBarSection(
    tab: NavTab,
    network: NetworkState,
    clock: ClockState,
    accentColorFlow: StateFlow<Int>,
    activeTabFocus: FocusRequester,
    resolveDownFocus: () -> FocusRequester,
    onTab: (NavTab) -> Unit,
) {
    val accentInt by accentColorFlow.collectAsStateWithLifecycle()
    val accentTokens = remember(accentInt) { dynamicAccentTokens(Color(accentInt)) }
    TopBar(
        tab = tab,
        network = network,
        clock = clock,
        accent = accentTokens,
        activeTabFocus = activeTabFocus,
        resolveDownFocus = resolveDownFocus,
        onTab = onTab,
    )
}

@Composable
private fun SettingsDrawerSection(
    state: TvLauncherUiState,
    accentColorFlow: StateFlow<Int>,
    drawerFocus: FocusRequester,
    viewModel: TvLauncherViewModel,
) {
    val accentInt by accentColorFlow.collectAsStateWithLifecycle()
    val accentTokens = remember(accentInt) { dynamicAccentTokens(Color(accentInt)) }
    SettingsDrawer(
        settings = state.settings,
        network = state.network,
        clock = state.clock,
        developerOptionsAvailable = state.developerOptionsAvailable,
        hasBuiltInTmdbKey = viewModel.hasBuiltInTmdbKey(),
        accent = accentTokens,
        firstItemFocus = drawerFocus,
        onNetwork = viewModel::openNetworkSettings,
        onAllApps = viewModel::openAllAppsSettings,
        onSystem = viewModel::openSystemSettings,
        onDeveloperOptions = viewModel::openDeveloperOptions,
        onCycleIconStyle = viewModel::cycleIconStyle,
        onShowPreview = viewModel::setShowContentPreview,
        onShowNonTv = viewModel::setShowNonTvApps,
        onSaveJellyfin = viewModel::saveJellyfinConfig,
        onSaveTmdb = viewModel::saveTmdbApiKey,
        onExport = viewModel::exportBackup,
        onImport = viewModel::importBackup,
    )
}

@Composable
private fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = TvColors.OnSurfaceVariant)
    }
}
