package dev.azagra.tvlauncher

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.AppsThemeMode
import dev.azagra.tvlauncher.data.ClockState
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.ManualOtaCheckOutcome
import dev.azagra.tvlauncher.data.NavTab
import dev.azagra.tvlauncher.data.NetworkState
import dev.azagra.tvlauncher.data.OtaInstallResult
import dev.azagra.tvlauncher.data.OtaUpdateRepository
import dev.azagra.tvlauncher.data.PreviewMediaItem
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.data.TvBackupManager
import dev.azagra.tvlauncher.data.TvLauncherSettings
import dev.azagra.tvlauncher.ui.components.OtaDialogPhase
import dev.azagra.tvlauncher.ui.components.OtaDialogUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

@Immutable
data class UiMessage(@StringRes val resId: Int, val arg: String? = null)

@Immutable
data class PreviewUiState(
    val preview: AppHomePreviewState? = null,
    val focusedBackdrop: String? = null,
    val imageRetryTick: Int = 0,
)

@Immutable
enum class ManualOtaStatus { IDLE, CHECKING, UP_TO_DATE, ERROR }

/**
 * Estado estructural del launcher. NO contiene `accentColor` ni `preview` para que mover el D-Pad
 * por el dock o la cuadrícula NO recomponga TvLauncherRoot ni AppDock/AppGrid (60 FPS reales).
 */
@Immutable
data class TvLauncherUiState(
    val tab: NavTab = NavTab.HOME,
    val apps: List<TvAppInfo> = emptyList(),
    val pinned: List<TvAppInfo> = emptyList(),
    val settings: TvLauncherSettings = TvLauncherSettings(),
    val network: NetworkState = NetworkState.Disconnected(),
    val clock: ClockState = ClockState(""),
    val movingPackage: String? = null,
    val developerOptionsAvailable: Boolean = false,
    val wireGuardAvailable: Boolean = false,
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
    private val ota = container.ota

    private val local = MutableStateFlow(
        LocalState(developerOptionsAvailable = appsRepo.isDeveloperOptionsAvailable()),
    )
    private val focusedPackage = MutableStateFlow<String?>(null)
    private val isForeground = MutableStateFlow(false)
    val isForegroundState: StateFlow<Boolean> = isForeground.asStateFlow()
    private val firstFrameReady = MutableStateFlow(false)
    private val inFlightRefreshes: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val _accentColor = MutableStateFlow(TvLauncherUiState.DEFAULT_ACCENT)
    val accentColor: StateFlow<Int> = _accentColor.asStateFlow()

    private val _previewState = MutableStateFlow(PreviewUiState())
    val previewState: StateFlow<PreviewUiState> = _previewState.asStateFlow()

    private val _otaDialogState = MutableStateFlow<OtaDialogUiState?>(null)
    val otaDialogState: StateFlow<OtaDialogUiState?> = _otaDialogState.asStateFlow()

    private val _manualOtaStatus = MutableStateFlow(ManualOtaStatus.IDLE)
    val manualOtaStatus: StateFlow<ManualOtaStatus> = _manualOtaStatus.asStateFlow()

    private var downloadedOtaApk: File? = null
    private var otaDownloadJob: Job? = null

    val state: StateFlow<TvLauncherUiState> = combine(
        combine(appsRepo.apps, appsRepo.wireGuardPackage) { apps, wgPkg -> apps to (wgPkg != null) },
        settingsStore.settings,
        container.network.state,
        container.clock.state,
        local,
    ) { (apps, wgAvail), settings, network, clock, l ->
        val byPackage = apps.groupBy { it.packageName }
        TvLauncherUiState(
            tab = l.tab,
            apps = apps,
            pinned = settings.pinnedPackages.mapNotNull { byPackage[it]?.firstOrNull() },
            settings = settings,
            network = network,
            clock = clock,
            movingPackage = l.movingPackage,
            developerOptionsAvailable = l.developerOptionsAvailable,
            wireGuardAvailable = wgAvail,
            homeTick = l.homeTick,
            message = l.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TvLauncherUiState())

    init {
        viewModelScope.launch {
            settingsStore.settings.map { it.showNonTvApps }.distinctUntilChanged()
                .collect { appsRepo.setShowNonTvApps(it) }
        }

        // Recuperación automática tras reinicio, reconexión de Wi-Fi/Ethernet o conmutación del túnel VPN (WireGuard):
        // limpia los cooldowns de fallo en frío y dispara recarga inmediata del foco y del prewarm
        // (p. ej. servidores Jellyfin accesibles exclusivamente a través del túnel WireGuard).
        val networkRouteSignal = container.network.state
            .map { (it !is NetworkState.Disconnected) to it.isVpnActive }
            .distinctUntilChanged()
        val networkOnline = networkRouteSignal
            .map { it.first }
            .distinctUntilChanged()

        viewModelScope.launch {
            var initialized = false
            var prevOnline = false
            var prevVpn = false
            networkRouteSignal.collect { (online, vpnActive) ->
                if (initialized) {
                    val becameOnline = online && !prevOnline
                    val vpnChanged = online && (vpnActive != prevVpn)
                    if (becameOnline || vpnChanged) {
                        TvDiagLog.action(
                            "networkRestored",
                            "online=$online vpn=$vpnActive clearing offline cooldowns and refreshing previews",
                        )
                        previews.onNetworkRestored()
                        _previewState.update { it.copy(imageRetryTick = it.imageRetryTick + 1) }
                    }
                }
                initialized = true
                prevOnline = online
                prevVpn = vpnActive
            }
        }

        // Precalentamiento PARALELO y AISLADO (SupervisorJob): espera al primer frame para no
        // competir con el Cold Start; si Jellyfin no tiene NAS, Prime Video, Disney+ y Netflix
        // cargan igualmente en paralelo sin esperar ni bloquearse.
        // También se relanza automáticamente cuando la red pasa de Disconnected -> Connected o cambia el estado VPN.
        viewModelScope.launch {
            firstFrameReady.first { it }
            combine(
                settingsStore.settings,
                appsRepo.apps.map { list -> list.map { it.packageName }.toSet() }.distinctUntilChanged(),
                networkRouteSignal,
            ) { s, installedPkgs, route -> Triple(s, installedPkgs, route) }
                .distinctUntilChanged { old, new ->
                    old.third == new.third &&
                        old.second == new.second &&
                        old.first.showContentPreview == new.first.showContentPreview &&
                        old.first.tmdbApiKey == new.first.tmdbApiKey &&
                        old.first.jellyfinUrl == new.first.jellyfinUrl &&
                        old.first.jellyfinApiKey == new.first.jellyfinApiKey &&
                        old.first.pinnedPackages.toSet() == new.first.pinnedPackages.toSet()
                }
                .collect { (s, installedPkgs, _) ->
                    if (!s.showContentPreview) return@collect
                    val tmdbKey = effectiveTmdbKey(s)
                    val supportedTmdb = previews.tmdbSupportedPackages()
                    val tmdbTargets = (s.pinnedPackages + installedPkgs)
                        .distinct()
                        .filter { it in supportedTmdb }

                    supervisorScope {
                        val tvProviderPrewarmTargets = listOf(
                            "org.jellyfin.androidtv",
                            "com.google.android.youtube.tv",
                        )
                        for (pkg in tvProviderPrewarmTargets) {
                            if (pkg in installedPkgs) {
                                launch {
                                    val items = previews.load(
                                        packageName = pkg,
                                        jellyfinUrl = s.jellyfinUrl,
                                        jellyfinApiKey = s.jellyfinApiKey,
                                    )
                                    prewarmCardThumbnails(items)
                                }
                            }
                        }
                        if (tmdbKey.isNotBlank()) {
                            for (pkg in tmdbTargets) {
                                launch {
                                    val items = previews.load(pkg, tmdbApiKey = tmdbKey)
                                    prewarmCardThumbnails(items)
                                    if (previews.isRamCacheExpired(pkg, tmdbApiKey = tmdbKey)) {
                                        refreshSinglePackageInBackground(pkg, s)
                                    }
                                }
                            }
                        }
                    }
                }
        }

        // Limpieza de APKs residuales y comprobación OTA (1 vez por reinicio a los 5 min de encendido,
        // siempre tras el primer frame + ventana de calma post-arranque para 0 interferencia en Cold Start y benchmarks).
        viewModelScope.launch {
            firstFrameReady.first { it }
            val delayMs = (OtaUpdateRepository.BOOT_DELAY_MS - SystemClock.elapsedRealtime())
                .coerceAtLeast(OTA_POST_LAUNCH_QUIET_MS)
            delay(delayMs)
            ota.cleanupResidualApks()
            networkOnline.first { it }
            val result = ota.checkOncePerBoot(
                installedVersionName = BuildConfig.VERSION_NAME,
                installedVersionCode = BuildConfig.VERSION_CODE,
            )
            if (result != null) {
                // Espera a que el usuario no esté en medio de una ráfaga D-Pad antes de mostrar el modal.
                val idleWait = dev.azagra.tvlauncher.ui.InputActivity.remainingIdleMs()
                if (idleWait > 0L) delay(idleWait)
                _otaDialogState.value = OtaDialogUiState(result = result, phase = OtaDialogPhase.Prompt)
            }
        }

        // Ticker ligero de 6 horas activo ÚNICAMENTE en primer plano (0 despertares en reposo, 0 escrituras NAND).
        viewModelScope.launch {
            isForeground.flatMapLatest { fg ->
                flow {
                    if (!fg) return@flow
                    while (true) {
                        delay(CATALOG_EXPIRY_CHECK_INTERVAL_MS)
                        emit(Unit)
                    }
                }
            }.collect {
                refreshExpiredCatalogsAsync()
            }
        }

        // Carga asíncrona SOLO cuando la app enfocada aún NO está en caché RAM (miss en frío)
        // o cuando llega una invalidación (cambio de ajustes / reconexión de red).
        // Los aciertos de RAM se resuelven de forma síncrona en 0 ms dentro de onAppFocused().
        viewModelScope.launch {
            combine(
                focusedPackage.debounce(COLD_FETCH_DEBOUNCE_MS).distinctUntilChanged(),
                settingsStore.settings,
                previews.invalidations.onStart { emit(Unit) },
            ) { pkg, settings, _ -> pkg to settings }
                .flatMapLatest { (pkg, settings) ->
                    flow {
                        if (pkg == null) {
                            emit(null)
                            return@flow
                        }
                        val app = appsRepo.apps.value.firstOrNull { it.packageName == pkg }
                        val label = app?.label ?: pkg
                        val tmdbKey = effectiveTmdbKey(settings)

                        if (!settings.showContentPreview) {
                            emit(ambientFallback(pkg, label, app))
                            return@flow
                        }

                        // Si ya está en RAM (p. ej. tras invalidación o arranque), emitir al instante.
                        val cached = previews.peekCached(
                            packageName = pkg,
                            tmdbApiKey = tmdbKey,
                            jellyfinUrl = settings.jellyfinUrl,
                            jellyfinApiKey = settings.jellyfinApiKey,
                        )
                        if (cached != null) {
                            emit(buildPreviewStateSync(pkg, label, app, cached))
                            return@flow
                        }

                        // Mientras llega red/NAS, mostrar inmediatamente el fondo de marca de esta app.
                        emit(ambientFallback(pkg, label, app))

                        val items = previews.load(
                            packageName = pkg,
                            tmdbApiKey = tmdbKey,
                            jellyfinUrl = settings.jellyfinUrl,
                            jellyfinApiKey = settings.jellyfinApiKey,
                        )
                        if (items.isNotEmpty()) {
                            prewarmCardThumbnails(items)
                            emit(buildPreviewStateSync(pkg, label, app, items))
                        }
                    }
                }
                .collect { p ->
                    if (_previewState.value.preview != p) {
                        _previewState.update { it.copy(preview = p, focusedBackdrop = null) }
                    }
                }
        }
    }

    private suspend fun ambientFallback(pkg: String, label: String, app: TvAppInfo?): AppHomePreviewState.AmbientBrandOnly {
        val banner = app?.banner ?: appsRepo.banner(pkg)
        return AppHomePreviewState.AmbientBrandOnly(
            packageName = pkg,
            appLabel = label,
            fallbackBanner = banner,
        )
    }

    private fun buildPreviewStateSync(
        pkg: String,
        label: String,
        app: TvAppInfo?,
        items: List<PreviewMediaItem>,
    ): AppHomePreviewState = if (items.isNotEmpty()) {
        val (title, subtitle) = previews.sectionTexts(pkg, label)
        AppHomePreviewState.RichContent(
            packageName = pkg,
            sectionTitle = title,
            sectionSubtitle = subtitle,
            items = items,
            usePosterCollageWallpaper = previews.isJellyfinPackage(pkg),
            fallbackBanner = app?.banner,
            isTmdbCatalog = pkg in previews.tmdbSupportedPackages() && items.any { it.backdropUrl.isNotBlank() },
        )
    } else {
        AppHomePreviewState.AmbientBrandOnly(
            packageName = pkg,
            appLabel = label,
            fallbackBanner = app?.banner,
        )
    }

    /** Precarga proactiva en MemoryCache de Coil (RAM) de las 5 primeras carátulas visibles del carrusel. */
    private fun prewarmCardThumbnails(items: List<PreviewMediaItem>) {
        if (items.isEmpty()) return
        val appCtx = getApplication<Application>()
        val loader = SingletonImageLoader.get(appCtx)
        items.take(5).forEach { item ->
            val cardImageUrl = item.backdropUrl.ifBlank { item.posterUrl.orEmpty() }
            if (cardImageUrl.isNotBlank()) {
                val req = ImageRequest.Builder(appCtx)
                    .data(cardImageUrl)
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .allowHardware(true)
                    .size(396, 224)
                    .build()
                loader.enqueue(req)
            }
        }
    }

    /**
     * Señala que el primer frame ya se ha dibujado para iniciar el precalentamiento en segundo plano
     * y la comprobación de TTL de 6 horas sin competir con el arranque en frío.
     */
    fun onFirstFrameDrawn() {
        if (firstFrameReady.compareAndSet(false, true) && isForeground.value) {
            refreshExpiredCatalogsAsync()
        }
    }

    /**
     * Marca si el launcher está visible en primer plano (`ON_START` / `ON_STOP`):
     * al volver a primer plano verifica sin bloqueo si algún catálogo en RAM ha superado las 6 h.
     */
    fun setForeground(active: Boolean) {
        val wasActive = isForeground.value
        isForeground.value = active
        if (active && !wasActive) {
            // Si el usuario vuelve desde el instalador del sistema (canceló o falló la instalación),
            // desbloqueamos el diálogo OTA devolviéndolo al estado Prompt para que pueda reintentar o salir.
            _otaDialogState.update { current ->
                if (current?.phase is OtaDialogPhase.Installing) {
                    current.copy(phase = OtaDialogPhase.Prompt)
                } else {
                    current
                }
            }
            if (firstFrameReady.value) {
                refreshExpiredCatalogsAsync()
            }
        }
    }

    private fun refreshExpiredCatalogsAsync() {
        val s = state.value.settings
        if (!s.showContentPreview) return
        val tmdbKey = effectiveTmdbKey(s)
        val installedPkgs = appsRepo.apps.value.map { it.packageName }
        val candidates = ArrayList<String>()
        if (tmdbKey.isNotBlank()) {
            val supportedTmdb = previews.tmdbSupportedPackages()
            (s.pinnedPackages + installedPkgs)
                .distinct()
                .filterTo(candidates) { it in supportedTmdb }
        }
        if (s.jellyfinUrl.isNotBlank() && s.jellyfinApiKey.isNotBlank()) {
            candidates.add("org.jellyfin.androidtv")
        }
        for (pkg in candidates) {
            if (previews.isRamCacheExpired(pkg, tmdbKey, s.jellyfinUrl, s.jellyfinApiKey)) {
                refreshSinglePackageInBackground(pkg, s)
            }
        }
    }

    private fun refreshSinglePackageInBackground(pkg: String, s: TvLauncherSettings) {
        if (!inFlightRefreshes.add(pkg)) return
        viewModelScope.launch {
            try {
                val tmdbKey = effectiveTmdbKey(s)
                val fresh = previews.refreshInBackground(
                    packageName = pkg,
                    tmdbApiKey = tmdbKey,
                    jellyfinUrl = s.jellyfinUrl,
                    jellyfinApiKey = s.jellyfinApiKey,
                )
                if (!fresh.isNullOrEmpty()) {
                    prewarmCardThumbnails(fresh)
                    if (focusedPackage.value == pkg && state.value.settings.showContentPreview) {
                        val app = appsRepo.apps.value.firstOrNull { it.packageName == pkg }
                        val next = buildPreviewStateSync(pkg, app?.label ?: pkg, app, fresh)
                        _previewState.update { it.copy(preview = next, focusedBackdrop = null) }
                    }
                }
            } finally {
                inFlightRefreshes.remove(pkg)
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

    /**
     * Reacción síncrona en el mismo frame (0 ms):
     * actualiza el color acento y, si el contenido de la app ya está en RAM (LruCache),
     * emite RichContent / AmbientBrandOnly al instante sin debounce ni salto de corrutina.
     */
    fun onAppFocused(app: TvAppInfo) {
        val changed = focusedPackage.value != app.packageName
        if (changed) {
            TvDiagLog.focus("appFocused", "pkg=${app.packageName} label=${app.label}")
        }
        focusedPackage.value = app.packageName
        if (_accentColor.value != app.accentColor) {
            _accentColor.value = app.accentColor
        }
        val settings = state.value.settings
        if (!settings.showContentPreview) {
            val next = AppHomePreviewState.AmbientBrandOnly(app.packageName, app.label, app.banner)
            if (_previewState.value.preview != next || _previewState.value.focusedBackdrop != null) {
                _previewState.update { it.copy(preview = next, focusedBackdrop = null) }
            }
            return
        }
        val cached = previews.peekCached(
            packageName = app.packageName,
            tmdbApiKey = effectiveTmdbKey(settings),
            jellyfinUrl = settings.jellyfinUrl,
            jellyfinApiKey = settings.jellyfinApiKey,
        )
        if (cached != null) {
            val next = buildPreviewStateSync(app.packageName, app.label, app, cached)
            if (_previewState.value.preview != next || _previewState.value.focusedBackdrop != null) {
                _previewState.update { it.copy(preview = next, focusedBackdrop = null) }
                if (changed) {
                    TvDiagLog.focus("previewSyncHit", "pkg=${app.packageName} items=${cached.size}")
                }
            }
            if (previews.isRamCacheExpired(
                    app.packageName,
                    effectiveTmdbKey(settings),
                    settings.jellyfinUrl,
                    settings.jellyfinApiKey,
                )
            ) {
                refreshSinglePackageInBackground(app.packageName, settings)
            }
        } else if (_previewState.value.focusedBackdrop != null) {
            _previewState.update { it.copy(focusedBackdrop = null) }
        }
    }

    /** Al navegar por las tarjetas del carrusel superior, actualiza el backdrop a pantalla completa. */
    fun onPreviewItemFocused(item: PreviewMediaItem) {
        if (item.backdropUrl.isNotBlank() && _previewState.value.focusedBackdrop != item.backdropUrl) {
            _previewState.update { it.copy(focusedBackdrop = item.backdropUrl) }
        }
    }

    fun clearMessage() = local.update { it.copy(message = null) }

    // --- Actualizador OTA ---
    fun startOtaDownload(useStableOption: Boolean) {
        val current = _otaDialogState.value ?: return
        val target = if (useStableOption) {
            current.result.stableSwitchOption ?: return
        } else {
            current.result.primaryUpdate
        }
        if (otaDownloadJob?.isActive == true) return
        downloadedOtaApk = null
        otaDownloadJob = viewModelScope.launch {
            _otaDialogState.value = current.copy(
                phase = OtaDialogPhase.Downloading(target, 0L, target.apkSizeBytes),
            )
            val file = ota.downloadApk(target) { downloaded, total ->
                val cur = _otaDialogState.value ?: return@downloadApk
                _otaDialogState.value = cur.copy(
                    phase = OtaDialogPhase.Downloading(target, downloaded, total),
                )
            }
            if (file == null) {
                val cur = _otaDialogState.value ?: return@launch
                _otaDialogState.value = cur.copy(
                    phase = OtaDialogPhase.Error(target, "network"),
                )
                return@launch
            }
            downloadedOtaApk = file
            _otaDialogState.value = current.copy(phase = OtaDialogPhase.Installing(target))
            when (val res = ota.launchInstaller(getApplication(), file)) {
                OtaInstallResult.Launched -> {
                    // Mantiene el indicador ondulado mientras el instalador del sistema toma el foco.
                }
                OtaInstallResult.PermissionRequired -> {
                    _otaDialogState.value = current.copy(phase = OtaDialogPhase.PermissionRequired(target))
                }
                is OtaInstallResult.Failed -> {
                    _otaDialogState.value = current.copy(phase = OtaDialogPhase.Error(target, res.reason))
                }
            }
        }
    }

    fun retryOtaInstall() {
        val current = _otaDialogState.value ?: return
        val file = downloadedOtaApk?.takeIf { it.exists() }
        val target = when (val phase = current.phase) {
            is OtaDialogPhase.PermissionRequired -> phase.release
            is OtaDialogPhase.Error -> phase.release
            else -> current.result.primaryUpdate
        }
        if (file == null) {
            startOtaDownload(useStableOption = target == current.result.stableSwitchOption)
            return
        }
        _otaDialogState.value = current.copy(phase = OtaDialogPhase.Installing(target))
        when (val res = ota.launchInstaller(getApplication(), file)) {
            OtaInstallResult.Launched -> Unit
            OtaInstallResult.PermissionRequired -> {
                _otaDialogState.value = current.copy(phase = OtaDialogPhase.PermissionRequired(target))
            }
            is OtaInstallResult.Failed -> {
                _otaDialogState.value = current.copy(phase = OtaDialogPhase.Error(target, res.reason))
            }
        }
    }

    fun dismissOtaDialog() {
        val current = _otaDialogState.value ?: return
        otaDownloadJob?.cancel()
        otaDownloadJob = null
        _otaDialogState.value = null
        viewModelScope.launch {
            ota.markDismissed(
                installedVersionName = BuildConfig.VERSION_NAME,
                remoteVersionTag = current.result.primaryUpdate.tagName,
            )
        }
    }

    fun resetManualOtaStatus() {
        if (_manualOtaStatus.value != ManualOtaStatus.IDLE) {
            _manualOtaStatus.value = ManualOtaStatus.IDLE
        }
    }

    fun checkForUpdatesManually(onUpdateFound: () -> Unit) {
        if (_manualOtaStatus.value == ManualOtaStatus.CHECKING) return
        _manualOtaStatus.value = ManualOtaStatus.CHECKING
        viewModelScope.launch {
            when (
                val outcome = ota.checkNow(
                    installedVersionName = BuildConfig.VERSION_NAME,
                    installedVersionCode = BuildConfig.VERSION_CODE,
                )
            ) {
                is ManualOtaCheckOutcome.UpdateAvailable -> {
                    _manualOtaStatus.value = ManualOtaStatus.IDLE
                    onUpdateFound()
                    _otaDialogState.value = OtaDialogUiState(
                        result = outcome.result,
                        phase = OtaDialogPhase.Prompt,
                    )
                }
                ManualOtaCheckOutcome.UpToDate -> {
                    _manualOtaStatus.value = ManualOtaStatus.UP_TO_DATE
                }
                ManualOtaCheckOutcome.Error -> {
                    _manualOtaStatus.value = ManualOtaStatus.ERROR
                }
            }
        }
    }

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

    fun openVpnSettings() = appsRepo.openWireGuardOrVpnSettings()

    fun openNetworkSettings() {
        when (state.value.network) {
            is NetworkState.Ethernet -> appsRepo.openSystemSettings(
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

    fun cycleAppsThemeMode() {
        val values = AppsThemeMode.entries
        val next = values[(state.value.settings.appsThemeMode.ordinal + 1) % values.size]
        TvDiagLog.settings("cycleAppsThemeMode", "next=$next")
        viewModelScope.launch { settingsStore.setAppsThemeMode(next) }
    }

    fun setShowContentPreview(v: Boolean) {
        TvDiagLog.settings("setShowContentPreview", "value=$v")
        viewModelScope.launch { settingsStore.setShowContentPreview(v) }
    }

    fun setShowNonTvApps(v: Boolean) {
        TvDiagLog.settings("setShowNonTvApps", "value=$v")
        viewModelScope.launch { settingsStore.setShowNonTvApps(v) }
    }

    fun saveJellyfinConfig(url: String, apiKey: String) {
        val cleanUrl = url.trim()
        val cleanKey = apiKey.trim()
        TvDiagLog.settings("saveJellyfinConfig", "hasUrl=${cleanUrl.isNotBlank()} hasKey=${cleanKey.isNotBlank()}")
        viewModelScope.launch {
            settingsStore.setJellyfinConfig(cleanUrl, cleanKey)
            previews.invalidateJellyfin()
            local.update { it.copy(message = UiMessage(R.string.settings_provider_saved)) }
        }
    }

    fun saveTmdbApiKey(apiKey: String) {
        TvDiagLog.settings("saveTmdbApiKey", "hasKey=${apiKey.isNotBlank()}")
        viewModelScope.launch {
            settingsStore.setTmdbApiKey(apiKey)
            previews.invalidateTmdb()
            local.update { it.copy(message = UiMessage(R.string.settings_provider_saved)) }
        }
    }

    fun hasBuiltInTmdbKey(): Boolean = BuildConfig.TMDB_API_KEY.isNotBlank()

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
        const val COLD_FETCH_DEBOUNCE_MS = 80L
        const val CATALOG_EXPIRY_CHECK_INTERVAL_MS = 15 * 60 * 1000L // 15 min solo en primer plano
        const val OTA_POST_LAUNCH_QUIET_MS = 20_000L // ventana de calma tras abrir el launcher (0 impacto en Cold Start)
    }
}
