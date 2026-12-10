package dev.azagra.tvlauncher

import android.app.Application
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.NetworkState
import dev.azagra.tvlauncher.data.PreviewMediaItem
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.data.TvBackupManager
import dev.azagra.tvlauncher.data.TvLauncherSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class UiMessage(@StringRes val resId: Int, val arg: String? = null)

@Immutable
data class TvLauncherUiState(
    val tab: NavTab = NavTab.HOME,
    val apps: List<TvAppInfo> = emptyList(),
    val pinned: List<TvAppInfo> = emptyList(),
    val settings: TvLauncherSettings = TvLauncherSettings(),
    val network: NetworkState = NetworkState.Disconnected,
    val clock: ClockState = ClockState(""),
    val preview: AppHomePreviewState? = null,
    val focusedPreviewBackdrop: String? = null,
    val accentColor: Int = DEFAULT_ACCENT,
    val movingPackage: String? = null,
    val developerOptionsAvailable: Boolean = false,
    val homeTick: Int = 0,
    val message: UiMessage? = null,
) {
    companion object {
        const val DEFAULT_ACCENT = TvAppInfo.DEFAULT_APP_ACCENT
    }
}

@Immutable
private data class LocalState(
    val tab: NavTab = NavTab.HOME,
    val preview: AppHomePreviewState? = null,
    val focusedPreviewBackdrop: String? = null,
    val accent: Int = TvLauncherUiState.DEFAULT_ACCENT,
    val movingPackage: String? = null,
    val developerOptionsAvailable: Boolean = false,
    val homeTick: Int = 0,
    val message: UiMessage? = null,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class TvLauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as TvLauncherApp).container
    private val appsRepo = container.apps
    private val previews = container.previews
    private val settingsStore = container.settings

    private val local = MutableStateFlow(
        LocalState(developerOptionsAvailable = appsRepo.isDeveloperOptionsAvailable()),
    )
    private val focusedPackage = MutableStateFlow<String?>(null)

    val state: StateFlow<TvLauncherUiState> = combine(
        appsRepo.apps,
        settingsStore.settings,
        container.network.state,
        container.clock.state,
        local,
    ) { apps, settings, network, clock, l ->
        val byPackage = apps.groupBy { it.packageName }
        TvLauncherUiState(
            tab = l.tab,
            apps = apps,
            pinned = settings.pinnedPackages.mapNotNull { byPackage[it]?.firstOrNull() },
            settings = settings,
            network = network,
            clock = clock,
            preview = l.preview,
            focusedPreviewBackdrop = l.focusedPreviewBackdrop,
            accentColor = l.accent,
            movingPackage = l.movingPackage,
            developerOptionsAvailable = l.developerOptionsAvailable,
            homeTick = l.homeTick,
            message = l.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TvLauncherUiState())

    init {
        viewModelScope.launch {
            settingsStore.settings.map { it.showNonTvApps }.distinctUntilChanged()
                .collect { appsRepo.setShowNonTvApps(it) }
        }

        // Precalentamiento en segundo plano de Jellyfin y TMDB al arrancar para carga instantánea (0 ms).
        viewModelScope.launch {
            combine(
                settingsStore.settings,
                appsRepo.apps,
            ) { s, apps -> s to apps }
                .collect { (s, apps) ->
                    if (!s.showContentPreview) return@collect
                    if (s.jellyfinUrl.isNotBlank() && s.jellyfinApiKey.isNotBlank()) {
                        previews.load("org.jellyfin.androidtv", s.jellyfinUrl, s.jellyfinApiKey, s.jellyfinUserId)
                    }
                    val tmdbKey = effectiveTmdbKey(s)
                    if (tmdbKey.isNotBlank()) {
                        val supported = previews.tmdbSupportedPackages()
                        val targetPkgs = (s.pinnedPackages + apps.map { it.packageName })
                            .distinct()
                            .filter { it in supported }
                        for (pkg in targetPkgs) {
                            previews.load(pkg, tmdbApiKey = tmdbKey)
                        }
                    }
                }
        }

        // Fondo ambiental + carrusel contextual con debounce(140ms) para navegación rápida sin tirones.
        viewModelScope.launch {
            combine(
                focusedPackage.debounce(WALLPAPER_DEBOUNCE_MS).distinctUntilChanged(),
                settingsStore.settings,
                previews.invalidations.onStart { emit(Unit) },
            ) { pkg, settings, _ -> pkg to settings }
                .flatMapLatest { (pkg, settings) ->
                    flow {
                        if (pkg == null) {
                            emit(null)
                        } else {
                            val app = appsRepo.apps.value.firstOrNull { it.packageName == pkg }
                            val label = app?.label ?: pkg
                            val items = if (settings.showContentPreview) {
                                previews.load(
                                    packageName = pkg,
                                    jellyfinUrl = settings.jellyfinUrl,
                                    jellyfinApiKey = settings.jellyfinApiKey,
                                    jellyfinUserId = settings.jellyfinUserId,
                                    tmdbApiKey = effectiveTmdbKey(settings),
                                )
                            } else {
                                emptyList()
                            }
                            if (items.isNotEmpty()) {
                                val (title, subtitle) = previews.sectionTexts(pkg, label)
                                emit(
                                    AppHomePreviewState.RichContent(
                                        packageName = pkg,
                                        sectionTitle = title,
                                        sectionSubtitle = subtitle,
                                        items = items,
                                        usePosterCollageWallpaper = previews.isJellyfinPackage(pkg),
                                    ),
                                )
                            } else {
                                val banner = app?.banner ?: appsRepo.banner(pkg)
                                emit(
                                    AppHomePreviewState.AmbientBrandOnly(
                                        packageName = pkg,
                                        appLabel = label,
                                        fallbackBanner = banner,
                                    ),
                                )
                            }
                        }
                    }
                }
                .collect { p ->
                    local.update { it.copy(preview = p, focusedPreviewBackdrop = null) }
                }
        }
    }

    // --- Navegación / foco ---
    fun selectTab(tab: NavTab) {
        val devAvail = if (tab == NavTab.SETTINGS) appsRepo.isDeveloperOptionsAvailable() else local.value.developerOptionsAvailable
        TvDiagLog.nav("selectTab", "from=${local.value.tab} to=$tab devOptions=$devAvail")
        local.update {
            it.copy(
                tab = tab,
                movingPackage = null,
                developerOptionsAvailable = devAvail,
            )
        }
    }

    fun goHome() {
        TvDiagLog.nav("goHome", "from=${local.value.tab} moving=${local.value.movingPackage}")
        local.update { it.copy(tab = NavTab.HOME, movingPackage = null, homeTick = it.homeTick + 1) }
    }

    /** Reacción instantánea (0 ms) del color acento para el aura del dock; el wallpaper usa debounce(140ms). */
    fun onAppFocused(app: TvAppInfo) {
        if (focusedPackage.value != app.packageName) {
            TvDiagLog.focus("appFocused", "pkg=${app.packageName} label=${app.label}")
        }
        focusedPackage.value = app.packageName
        local.update { it.copy(accent = app.accentColor, focusedPreviewBackdrop = null) }
    }

    /** Al navegar por las tarjetas del carrusel superior, actualiza el backdrop a pantalla completa. */
    fun onPreviewItemFocused(item: PreviewMediaItem) {
        if (item.backdropUrl.isNotBlank()) {
            local.update { it.copy(focusedPreviewBackdrop = item.backdropUrl) }
        }
    }

    fun clearMessage() = local.update { it.copy(message = null) }

    // --- Modo mover ---
    fun startMoving(app: TvAppInfo) {
        TvDiagLog.action("startMoving", "pkg=${app.packageName} label=${app.label}")
        local.update { it.copy(tab = NavTab.HOME, movingPackage = app.packageName) }
    }

    fun stopMoving() {
        TvDiagLog.action("stopMoving", "pkg=${local.value.movingPackage}")
        local.update { it.copy(movingPackage = null) }
    }

    fun moveApp(packageName: String, delta: Int) {
        val s = state.value
        val pinnedPkgs = s.pinned.mapTo(HashSet()) { it.packageName }
        val visibleOrder = (s.pinned + s.apps.filter { it.packageName !in pinnedPkgs }).map { it.packageName }
        val idx = visibleOrder.indexOf(packageName)
        TvDiagLog.action("moveApp", "pkg=$packageName delta=$delta idx=$idx size=${visibleOrder.size}")
        viewModelScope.launch { settingsStore.moveInOrder(packageName, delta, visibleOrder) }
    }

    // --- Acciones sobre apps ---
    fun launchApp(app: TvAppInfo) = appsRepo.launchApp(app)
    fun launchPreview(item: PreviewMediaItem) {
        TvDiagLog.action("launchPreview", "pkg=${item.packageName} id=${item.id} title=${item.title}")
        previews.launch(item)
    }

    fun openAppInfo(app: TvAppInfo) = appsRepo.openAppInfo(app.packageName)
    fun uninstallApp(app: TvAppInfo) = appsRepo.uninstall(app.packageName)
    fun togglePin(app: TvAppInfo) {
        TvDiagLog.action("togglePin", "pkg=${app.packageName}")
        viewModelScope.launch { settingsStore.togglePin(app.packageName) }
    }

    // --- Ajustes del sistema ---
    fun openSystemSettings() = appsRepo.openSystemSettings(Settings.ACTION_SETTINGS)

    fun openNetworkSettings() {
        when (state.value.network) {
            NetworkState.Ethernet -> appsRepo.openSystemSettings(
                Settings.ACTION_WIRELESS_SETTINGS,
                Settings.ACTION_WIFI_SETTINGS,
            )
            else -> appsRepo.openSystemSettings(
                Settings.ACTION_WIFI_SETTINGS,
                Settings.ACTION_WIRELESS_SETTINGS,
            )
        }
    }

    fun openAllAppsSettings() = appsRepo.openSystemSettings(
        Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS,
        Settings.ACTION_APPLICATION_SETTINGS,
    )

    fun openDeveloperOptions() = appsRepo.openSystemSettings(
        Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
    )

    // --- Ajustes persistentes ---
    fun cycleIconStyle() {
        val values = IconContainerStyle.entries
        val next = values[(state.value.settings.iconStyle.ordinal + 1) % values.size]
        TvDiagLog.settings("cycleIconStyle", "next=$next")
        viewModelScope.launch { settingsStore.setIconStyle(next) }
    }

    fun setShowContentPreview(v: Boolean) {
        TvDiagLog.settings("setShowContentPreview", "value=$v")
        viewModelScope.launch { settingsStore.setShowContentPreview(v) }
    }

    fun setShowNonTvApps(v: Boolean) {
        TvDiagLog.settings("setShowNonTvApps", "value=$v")
        viewModelScope.launch { settingsStore.setShowNonTvApps(v) }
    }

    fun exportBackup() {
        viewModelScope.launch {
            val path = TvBackupManager.export(getApplication(), state.value.settings)
            val msg = if (path != null) UiMessage(R.string.settings_export_ok, path) else UiMessage(R.string.settings_export_error)
            local.update { it.copy(message = msg) }
        }
    }

    fun importBackup() {
        viewModelScope.launch {
            val s = TvBackupManager.import(getApplication())
            val msg = if (s != null) {
                settingsStore.restore(s)
                UiMessage(R.string.settings_import_ok)
            } else {
                UiMessage(R.string.settings_import_error)
            }
            local.update { it.copy(message = msg) }
        }
    }

    private fun effectiveTmdbKey(s: TvLauncherSettings): String =
        s.tmdbApiKey.ifBlank { BuildConfig.TMDB_API_KEY }

    private companion object {
        const val WALLPAPER_DEBOUNCE_MS = 140L
    }
}
