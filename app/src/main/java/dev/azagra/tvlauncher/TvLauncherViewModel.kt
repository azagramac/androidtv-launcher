package dev.azagra.tvlauncher

import android.app.Application
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.NetworkState
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.data.TvBackupManager
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.data.TvPreviewItem
import dev.azagra.tvlauncher.data.TvPreviewState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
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
    val preview: TvPreviewState = TvPreviewState.Idle,
    val accentColor: Int = DEFAULT_ACCENT,
    val homeTick: Int = 0,
    val message: UiMessage? = null,
) {
    companion object {
        const val DEFAULT_ACCENT = 0xFF3B4A6B.toInt()
    }
}

@Immutable
private data class LocalState(
    val tab: NavTab = NavTab.HOME,
    val preview: TvPreviewState = TvPreviewState.Idle,
    val accent: Int = TvLauncherUiState.DEFAULT_ACCENT,
    val homeTick: Int = 0,
    val message: UiMessage? = null,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class TvLauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as TvLauncherApp).container
    private val appsRepo = container.apps
    private val previews = container.previews
    private val settingsStore = container.settings

    private val local = MutableStateFlow(LocalState())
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
            accentColor = l.accent,
            homeTick = l.homeTick,
            message = l.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TvLauncherUiState())

    init {
        // Mostrar/ocultar apps no-TV reconfigura el repositorio (carga en IO).
        viewModelScope.launch {
            settingsStore.settings.map { it.showNonTvApps }.distinctUntilChanged()
                .collect { appsRepo.setShowNonTvApps(it) }
        }

        // Color ambiental de la app enfocada: debounce para no saturar CPU al recorrer filas rápido.
        viewModelScope.launch {
            focusedPackage.debounce(FOCUS_DEBOUNCE_MS).distinctUntilChanged().collectLatest { pkg ->
                val c = pkg?.let { appsRepo.accentColor(it) } ?: TvLauncherUiState.DEFAULT_ACCENT
                local.update { it.copy(accent = c) }
            }
        }

        // Previsualización de contenido: debounce + cancelación (flatMapLatest) + invalidación por ContentObserver.
        viewModelScope.launch {
            combine(
                focusedPackage.debounce(FOCUS_DEBOUNCE_MS).distinctUntilChanged(),
                settingsStore.settings.map { it.showContentPreview }.distinctUntilChanged(),
                previews.invalidations.onStart { emit(Unit) },
            ) { pkg, enabled, _ -> if (enabled) pkg else null }
                .flatMapLatest { pkg ->
                    flow {
                        if (pkg == null) {
                            emit(TvPreviewState.Idle)
                        } else {
                            emit(TvPreviewState.Loading)
                            val items = previews.load(pkg)
                            if (items.isNotEmpty()) {
                                emit(TvPreviewState.Content(pkg, items))
                            } else {
                                val label = appsRepo.apps.value.firstOrNull { it.packageName == pkg }?.label ?: pkg
                                emit(TvPreviewState.FallbackBanner(pkg, label, appsRepo.banner(pkg)))
                            }
                        }
                    }
                }
                .collect { p -> local.update { it.copy(preview = p) } }
        }
    }

    // --- Navegación / foco ---
    fun selectTab(tab: NavTab) = local.update { it.copy(tab = tab) }
    fun goHome() = local.update { it.copy(tab = NavTab.HOME, homeTick = it.homeTick + 1) }
    fun onAppFocused(app: TvAppInfo) { focusedPackage.value = app.packageName }
    fun clearMessage() = local.update { it.copy(message = null) }

    // --- Acciones sobre apps ---
    fun launchApp(app: TvAppInfo) = appsRepo.launchApp(app)
    fun launchPreview(item: TvPreviewItem) = previews.launch(item)
    fun openAppInfo(app: TvAppInfo) = appsRepo.openAppInfo(app.packageName)
    fun uninstallApp(app: TvAppInfo) = appsRepo.uninstall(app.packageName)
    fun togglePin(app: TvAppInfo) { viewModelScope.launch { settingsStore.togglePin(app.packageName) } }
    fun movePinned(app: TvAppInfo, delta: Int) { viewModelScope.launch { settingsStore.movePinned(app.packageName, delta) } }

    // --- Ajustes del sistema (Intents reales) ---
    fun openSystemSettings() = appsRepo.openSystemSettings(Settings.ACTION_SETTINGS)
    fun openDisplaySettings() = appsRepo.openSystemSettings(Settings.ACTION_DISPLAY_SETTINGS)
    fun openWifiSettings() = appsRepo.openSystemSettings(Settings.ACTION_WIFI_SETTINGS)
    fun openAllAppsSettings() = appsRepo.openSystemSettings(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS)

    // --- Ajustes persistentes ---
    fun setIconStyle(s: IconContainerStyle) { viewModelScope.launch { settingsStore.setIconStyle(s) } }
    fun setShowContentPreview(v: Boolean) { viewModelScope.launch { settingsStore.setShowContentPreview(v) } }
    fun setShowNonTvApps(v: Boolean) { viewModelScope.launch { settingsStore.setShowNonTvApps(v) } }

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

    private companion object {
        const val FOCUS_DEBOUNCE_MS = 190L
    }
}
