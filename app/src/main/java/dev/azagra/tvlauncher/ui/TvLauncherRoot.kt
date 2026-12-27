package dev.azagra.tvlauncher.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.TvLauncherUiState
import dev.azagra.tvlauncher.TvLauncherViewModel
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.NetworkState
import dev.azagra.tvlauncher.data.SolarSchedule
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.ui.components.AmbientWallpaperLayer
import dev.azagra.tvlauncher.ui.components.AppActionDialog
import dev.azagra.tvlauncher.ui.components.AppDock
import dev.azagra.tvlauncher.ui.components.AppGrid
import dev.azagra.tvlauncher.ui.components.AppListFocusController
import dev.azagra.tvlauncher.ui.components.CarouselFocusController
import dev.azagra.tvlauncher.ui.components.ContextualContentRow
import dev.azagra.tvlauncher.ui.components.OtaUpdateDialog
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
    val gridFocus = remember { FocusRequester() }
    val drawerFocus = remember { FocusRequester() }
    val carouselController = remember { CarouselFocusController() }
    val dockController = remember { AppListFocusController() }
    val gridController = remember { AppListFocusController() }
    var menuApp by remember { mutableStateOf<TvAppInfo?>(null) }

    // Conserva qué vista principal (Inicio vs Aplicaciones) está activa detrás de Ajustes rápidos.
    var lastContentTab by remember { mutableStateOf(NavTab.HOME) }
    if (state.tab == NavTab.HOME || state.tab == NavTab.APPS) {
        lastContentTab = state.tab
    }
    val isAppsView = lastContentTab == NavTab.APPS

    // Modo Oscuro (#474747) / Modo Claro (#919191) en Aplicaciones (Automático amanecer/anochecer o manual).
    val isAppsDark = remember(state.settings.appsThemeMode, state.clock.isNight) {
        SolarSchedule.resolveAppsDarkMode(state.settings.appsThemeMode, state.clock.isNight)
    }
    val isAppsLight = !isAppsDark
    val appsLightProgressState = animateFloatAsState(
        targetValue = if (isAppsLight) 1f else 0f,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "appsLightProgress",
    )
    val appsLightProgress = appsLightProgressState.value
    val appsActiveLabelColor = lerp(Color.White, Color(0xFF101216), appsLightProgress)
    val appsIdleLabelColor = lerp(Color.White.copy(alpha = 0.84f), Color(0xD4181B20), appsLightProgress)
    val appsIdleBorderColor = lerp(Color(0x2EFFFFFF), Color(0x38101318), appsLightProgress)
    val appsEmptyHintColor = lerp(TvColors.OnSurfaceVariant, Color(0xFF1E2229), appsLightProgress)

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

    val navigateToTopBar: () -> Boolean = remember(topBarFocus) {
        { runCatching { topBarFocus.requestFocus() }.getOrDefault(false) }
    }

    val navigateDockUp: () -> Boolean = remember(state.settings.showContentPreview, carouselController, navigateToTopBar) {
        {
            val wentCarousel = state.settings.showContentPreview && carouselController.requestFocus()
            if (wentCarousel) {
                TvDiagLog.focus("dockUpToCarousel", "pkg=${carouselController.activePackage}")
                true
            } else {
                val wentTop = navigateToTopBar()
                TvDiagLog.focus("dockUpToTopBar", "ok=$wentTop")
                wentTop
            }
        }
    }

    val navigateDownFromTopBar: () -> Boolean = remember(isAppsView, state.settings.showContentPreview, gridController, carouselController, dockController) {
        {
            if (isAppsView) {
                gridController.requestFocus()
            } else {
                (state.settings.showContentPreview && carouselController.requestFocus()) ||
                    dockController.requestFocus()
            }
        }
    }

    // Respaldo de liberación de precalentamiento tras el primer frame dibujado.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        viewModel.onFirstFrameDrawn()
    }

    // Resolución de focusProperties complementaria (respaldo nativo de Compose).
    val resolveDockUpFocus = remember {
        { topBarFocus }
    }

    // Foco inicial / al cambiar de pestaña o pulsar HOME.
    LaunchedEffect(state.tab, state.homeTick, hasApps) {
        if (state.movingPackage != null) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val ok = when (state.tab) {
            NavTab.HOME -> dockController.requestFocus()
            NavTab.APPS -> gridController.requestFocus()
            NavTab.SETTINGS -> runCatching { drawerFocus.requestFocus() }.getOrDefault(false)
        }
        TvDiagLog.focus("tabInitialFocus", "tab=${state.tab} homeTick=${state.homeTick} ok=$ok")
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
        // CAPA 1: En Inicio renderiza el fondo ambiental estático (con rotación cada 10 s solo en TMDB);
        // en Aplicaciones se oculta por completo y muestra el fondo sólido limpio (#474747 oscuro / #919191 claro).
        if (isAppsView) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(
                            lerp(
                                TvColors.AppsDarkBackground,
                                TvColors.AppsLightBackground,
                                appsLightProgressState.value,
                            ),
                        )
                    },
            )
        } else {
            AmbientWallpaperLayer(
                previewStateFlow = viewModel.previewState,
                accentColorFlow = viewModel.accentColor,
                isForegroundFlow = viewModel.isForegroundState,
                isRotationActive = state.tab == NavTab.HOME && menuApp == null,
            )
        }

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
                wireGuardAvailable = state.wireGuardAvailable,
                accentColorFlow = viewModel.accentColor,
                activeTabFocus = topBarFocus,
                isAppsView = isAppsView,
                isAppsLight = isAppsLight,
                resolveDownFocus = { if (isAppsView) gridFocus else dockFocus },
                onNavigateDown = navigateDownFromTopBar,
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
                    targetState = isAppsView,
                    transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
                    label = "tabContentTransition",
                ) { isAppsTab ->
                    if (isAppsTab) {
                        if (state.apps.isEmpty()) {
                            EmptyHint(stringResource(R.string.apps_empty), color = appsEmptyHintColor)
                        } else {
                            AppGrid(
                                apps = state.apps,
                                style = state.settings.iconStyle,
                                colorCache = appColorCache,
                                firstItemFocus = gridFocus,
                                focusController = gridController,
                                onNavigateUpToTopBar = navigateToTopBar,
                                activeLabelColor = appsActiveLabelColor,
                                inactiveLabelColor = appsIdleLabelColor,
                                idleBorderColor = appsIdleBorderColor,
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
                                    focusController = carouselController,
                                    upFocus = topBarFocus,
                                    downFocus = dockFocus,
                                    onNavigateUpToTopBar = navigateToTopBar,
                                    onNavigateDownToDock = { dockController.requestFocus() },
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
                                    focusController = dockController,
                                    resolveUpFocus = resolveDockUpFocus,
                                    onNavigateUp = navigateDockUp,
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

    OtaDialogHost(viewModel = viewModel)
}

@Composable
private fun OtaDialogHost(viewModel: TvLauncherViewModel) {
    val otaDialogState by viewModel.otaDialogState.collectAsStateWithLifecycle()
    otaDialogState?.let { otaState ->
        OtaUpdateDialog(
            uiState = otaState,
            onUpdatePrimary = { viewModel.startOtaDownload(useStableOption = false) },
            onUpdateStable = { viewModel.startOtaDownload(useStableOption = true) },
            onRetryInstall = viewModel::retryOtaInstall,
            onDismiss = viewModel::dismissOtaDialog,
        )
    }
}

@Composable
private fun TopBarSection(
    tab: NavTab,
    network: NetworkState,
    clock: ClockState,
    wireGuardAvailable: Boolean,
    accentColorFlow: StateFlow<Int>,
    activeTabFocus: FocusRequester,
    isAppsView: Boolean,
    isAppsLight: Boolean,
    resolveDownFocus: () -> FocusRequester,
    onNavigateDown: () -> Boolean,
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
        onNavigateDown = onNavigateDown,
        onTab = onTab,
        isAppsView = isAppsView,
        isAppsLight = isAppsLight,
        isWireGuardAvailable = wireGuardAvailable,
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
        wireGuardAvailable = state.wireGuardAvailable,
        hasBuiltInTmdbKey = viewModel.hasBuiltInTmdbKey(),
        manualOtaStatusFlow = viewModel.manualOtaStatus,
        accent = accentTokens,
        firstItemFocus = drawerFocus,
        onNetwork = viewModel::openNetworkSettings,
        onVpn = viewModel::openVpnSettings,
        onAllApps = viewModel::openAllAppsSettings,
        onSystem = viewModel::openSystemSettings,
        onDeveloperOptions = viewModel::openDeveloperOptions,
        onCycleAppsTheme = viewModel::cycleAppsThemeMode,
        onCycleIconStyle = viewModel::cycleIconStyle,
        onShowPreview = viewModel::setShowContentPreview,
        onShowNonTv = viewModel::setShowNonTvApps,
        onSaveJellyfin = viewModel::saveJellyfinConfig,
        onSaveTmdb = viewModel::saveTmdbApiKey,
        onExport = viewModel::exportBackup,
        onImport = viewModel::importBackup,
        onCheckUpdates = viewModel::checkForUpdatesManually,
        onResetManualOta = viewModel::resetManualOtaStatus,
    )
}

@Composable
private fun EmptyHint(text: String, color: Color = TvColors.OnSurfaceVariant) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = color)
    }
}
