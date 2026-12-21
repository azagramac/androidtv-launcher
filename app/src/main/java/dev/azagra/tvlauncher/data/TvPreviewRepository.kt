package dev.azagra.tvlauncher.data

import androidx.core.net.toUri
import android.app.SearchManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.database.Cursor
import android.media.tv.TvContract
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.BaseColumns
import android.provider.MediaStore
import android.util.LruCache
import androidx.tvprovider.media.tv.TvContractCompat
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Proveedor modular y aislado de contenido para la pantalla Inicio:
 *  - Caché en RAM prioritaria (`peekCached` síncrono en 0 ms al recorrer el dock).
 *  - Aislamiento total por paquete: timeouts cortos (2.5 s), cancelación real de sockets HTTP
 *    y cooldown negativo en RAM (60 s) si la NAS/red cae -> caída instantánea a AmbientBrandOnly.
 *  - Protección NAND: persistencia en disco solo si el contenido ha cambiado realmente y con TTL amplio.
 */
class TvPreviewRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val cache = LruCache<String, List<PreviewMediaItem>>(24)
    private val ramLoadedAtElapsedMs = ConcurrentHashMap<String, Long>()
    private val refreshBackoffUntilElapsedMs = ConcurrentHashMap<String, Long>()
    private val tmdb = TmdbCatalogRepository(appContext)
    private val resolvedJellyfinUsers = ConcurrentHashMap<String, String>()
    @Volatile private var jellyfinUnreachableUntilMs = 0L
    @Volatile private var tvProviderDenied = false

    init {
        // Restos de la antigua integración por API (contenían el token en las URLs).
        runCatching { File(appContext.cacheDir, "jellyfin_latest_cache.json").delete() }
    }

    private val _invalidations = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val invalidations: SharedFlow<Unit> = _invalidations

    private val mainHandler = Handler(Looper.getMainLooper())
    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tvProviderTrackedPackages: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var observer: ContentObserver? = null
    private var observerDiffJob: Job? = null

    private val pendingInvalidationRunnable = Runnable {
        observerDiffJob?.cancel()
        observerDiffJob = observerScope.launch {
            refreshTvProviderSilentDiff()
        }
    }

    private fun scheduleDebouncedInvalidation() {
        mainHandler.removeCallbacks(pendingInvalidationRunnable)
        mainHandler.postDelayed(pendingInvalidationRunnable, OBSERVER_DEBOUNCE_MS)
    }

    /**
     * Re-consulta en Dispatchers.IO solo los paquetes procedentes de TvProvider y emite invalidación
     * únicamente si la lista ha cambiado realmente (evita parpadeos y repintados en ráfagas post-arranque).
     */
    private fun refreshTvProviderSilentDiff() {
        if (tvProviderDenied) return
        val tracked = tvProviderTrackedPackages.toList()
        if (tracked.isEmpty()) return

        var anyChanged = false
        for (pkg in tracked) {
            val fresh = queryTvProviderSafely(pkg)
            val current = cache.get(pkg)
            if (current == null || !samePreviewList(current, fresh)) {
                val isDynamic = isJellyfinPackage(pkg)
                if (fresh.isNotEmpty() || !isDynamic) {
                    cache.put(pkg, fresh)
                    if (isDynamic && fresh.isNotEmpty()) {
                        ramLoadedAtElapsedMs[pkg] = SystemClock.elapsedRealtime()
                    }
                } else {
                    cache.remove(pkg)
                    ramLoadedAtElapsedMs.remove(pkg)
                }
                anyChanged = true
            }
        }
        if (anyChanged) {
            TvDiagLog.action("tvProviderDiff", "updated=true tracked=${tracked.size}")
            _invalidations.tryEmit(Unit)
        }
    }

    fun setUiVisible(visible: Boolean) {
        if (visible) {
            if (observer != null) return
            // Mantiene intacta la caché en RAM al volver de otras apps (0 ms y 0 parpadeos)
            // y programa un diff silencioso en IO por si Jellyfin cambió TvProvider en segundo plano.
            val o = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    scheduleDebouncedInvalidation()
                }
            }
            runCatching {
                resolver.registerContentObserver(TvContractCompat.WatchNextPrograms.CONTENT_URI, true, o)
                resolver.registerContentObserver(TvContractCompat.PreviewPrograms.CONTENT_URI, true, o)
                resolver.registerContentObserver(TvContractCompat.Channels.CONTENT_URI, true, o)
            }
            observer = o
            scheduleDebouncedInvalidation()
        } else {
            mainHandler.removeCallbacks(pendingInvalidationRunnable)
            observerDiffJob?.cancel()
            observerDiffJob = null
            observer?.let { runCatching { resolver.unregisterContentObserver(it) } }
            observer = null
        }
    }

    fun isJellyfinPackage(packageName: String): Boolean =
        packageName == JELLYFIN_PKG || packageName == JELLYFIN_DEBUG_PKG

    fun tmdbSupportedPackages(): Set<String> = tmdb.supportedPackages()

    /** Descarta lo leído del TvProvider (permiso concedido o vuelta al launcher). */
    fun onTvListingsChanged() {
        mainHandler.removeCallbacks(pendingInvalidationRunnable)
        tvProviderDenied = false
        cache.evictAll()
        ramLoadedAtElapsedMs.clear()
        refreshBackoffUntilElapsedMs.clear()
        _invalidations.tryEmit(Unit)
    }

    fun invalidateTmdb() {
        mainHandler.removeCallbacks(pendingInvalidationRunnable)
        tmdb.clearCache()
        cache.evictAll()
        ramLoadedAtElapsedMs.clear()
        refreshBackoffUntilElapsedMs.clear()
        _invalidations.tryEmit(Unit)
    }

    fun invalidateJellyfin() {
        mainHandler.removeCallbacks(pendingInvalidationRunnable)
        jellyfinUnreachableUntilMs = 0L
        resolvedJellyfinUsers.clear()
        cache.evictAll()
        ramLoadedAtElapsedMs.clear()
        refreshBackoffUntilElapsedMs.clear()
        tvProviderTrackedPackages.removeAll { isJellyfinPackage(it) }
        _invalidations.tryEmit(Unit)
    }

    /**
     * Invocado al recuperar red (p. ej. cuando Wi-Fi/Ethernet termina de conectar tras un reinicio):
     * limpia los cooldowns de fallo en RAM y notifica a la UI para recargar el foco actual automáticamente.
     */
    fun onNetworkRestored() {
        jellyfinUnreachableUntilMs = 0L
        refreshBackoffUntilElapsedMs.clear()
        tmdb.clearNegativeCooldowns()
        _invalidations.tryEmit(Unit)
    }

    private fun hasJellyfinApiConfig(jellyfinUrl: String, jellyfinApiKey: String): Boolean =
        normalizeJellyfinBaseUrl(jellyfinUrl).isNotBlank() && jellyfinApiKey.isNotBlank()

    private fun cacheKeyFor(
        packageName: String,
        tmdbApiKey: String,
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
    ): String = when {
        isJellyfinPackage(packageName) && hasJellyfinApiConfig(jellyfinUrl, jellyfinApiKey) ->
            "$packageName|jfapi:${normalizeJellyfinBaseUrl(jellyfinUrl).hashCode()}:${jellyfinApiKey.hashCode()}"
        tmdb.providerFor(packageName) != null -> "$packageName|tmdb:${tmdbApiKey.hashCode()}"
        else -> packageName
    }

    /**
     * Lectura síncrona O(1) en RAM (0 ms, sin I/O).
     * Aplica Stale-While-Revalidate: nunca expulsa los datos antiguos al vencer las 6 h hasta que
     * `refreshInBackground` tenga los nuevos listos.
     */
    fun peekCached(
        packageName: String,
        tmdbApiKey: String = "",
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
    ): List<PreviewMediaItem>? {
        val key = cacheKeyFor(packageName, tmdbApiKey, jellyfinUrl, jellyfinApiKey)
        cache.get(key)?.let { return it }
        if (tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null) {
            tmdb.peekMemory(packageName, tmdbApiKey)?.let { return it }
        }
        return null
    }

    /** Comprueba sin bloqueo si el catálogo dinámico en RAM de `packageName` ha superado el TTL de 6 horas. */
    fun isRamCacheExpired(
        packageName: String,
        tmdbApiKey: String = "",
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
    ): Boolean {
        val isJellyfinApi = isJellyfinPackage(packageName) && hasJellyfinApiConfig(jellyfinUrl, jellyfinApiKey)
        val isDynamic = isJellyfinApi || (tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null)
        if (!isDynamic) return false
        val key = cacheKeyFor(packageName, tmdbApiKey, jellyfinUrl, jellyfinApiKey)
        if (cache.get(key) == null) return false
        val now = SystemClock.elapsedRealtime()
        if (now < (refreshBackoffUntilElapsedMs[key] ?: 0L)) return false
        val ttl = if (isJellyfinApi) JELLYFIN_RAM_TTL_MS else RAM_CATALOG_TTL_MS
        return isCatalogAgeExpired(ramLoadedAtElapsedMs[key], now, ttl)
    }

    /**
     * Refresca en segundo plano (`Dispatchers.IO`) un catálogo expirado SIN escribir en NAND
     * y SIN borrar los datos previos en RAM si la petición remota falla.
     */
    suspend fun refreshInBackground(
        packageName: String,
        tmdbApiKey: String = "",
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
    ): List<PreviewMediaItem>? = withContext(Dispatchers.IO) {
        val cacheKey = cacheKeyFor(packageName, tmdbApiKey, jellyfinUrl, jellyfinApiKey)
        val fresh: List<PreviewMediaItem>? = runCatching {
            when {
                isJellyfinPackage(packageName) && hasJellyfinApiConfig(jellyfinUrl, jellyfinApiKey) -> {
                    val base = normalizeJellyfinBaseUrl(jellyfinUrl)
                    withTimeoutOrNull(JELLYFIN_TOTAL_TIMEOUT_MS) {
                        queryJellyfinApi(packageName, base, jellyfinApiKey.trim())
                    }
                }
                tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null -> {
                    tmdb.refreshMemoryOnly(packageName, tmdbApiKey)
                }
                else -> null
            }
        }.getOrNull()

        val now = SystemClock.elapsedRealtime()
        if (!fresh.isNullOrEmpty()) {
            cache.put(cacheKey, fresh)
            ramLoadedAtElapsedMs[cacheKey] = now
            refreshBackoffUntilElapsedMs.remove(cacheKey)
            TvDiagLog.action("catalogRefresh", "pkg=$packageName count=${fresh.size}")
            fresh
        } else {
            refreshBackoffUntilElapsedMs[cacheKey] = now + REFRESH_RETRY_BACKOFF_MS
            TvDiagLog.action("catalogRefreshDeferred", "pkg=$packageName keepStale=true")
            null
        }
    }

    suspend fun load(
        packageName: String,
        tmdbApiKey: String = "",
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
    ): List<PreviewMediaItem> = withContext(Dispatchers.IO) {
        val cacheKey = cacheKeyFor(packageName, tmdbApiKey, jellyfinUrl, jellyfinApiKey)
        cache.get(cacheKey)?.let { return@withContext it }

        var initialAgeMs = 0L
        var usedTvProvider = false
        val isJellyfinApi = isJellyfinPackage(packageName) && hasJellyfinApiConfig(jellyfinUrl, jellyfinApiKey)
        val hasTmdbProvider = tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null

        val items = runCatching {
            when {
                isJellyfinApi -> {
                    val now = SystemClock.elapsedRealtime()
                    if (now < jellyfinUnreachableUntilMs) {
                        TvDiagLog.action("jellyfinCooldown", "NAS unreachable -> AmbientBrandOnly")
                        emptyList()
                    } else {
                        val base = normalizeJellyfinBaseUrl(jellyfinUrl)
                        val loaded = withTimeoutOrNull(JELLYFIN_TOTAL_TIMEOUT_MS) {
                            queryJellyfinApi(packageName, base, jellyfinApiKey.trim())
                        }
                        if (loaded == null) {
                            jellyfinUnreachableUntilMs = now + JELLYFIN_OFFLINE_COOLDOWN_MS
                            TvDiagLog.action("jellyfinFallback", "NAS unreachable/timeout -> AmbientBrandOnly (cooldown 60s)")
                            emptyList()
                        } else {
                            jellyfinUnreachableUntilMs = 0L
                            loaded
                        }
                    }
                }
                hasTmdbProvider -> {
                    // Prioridad de TMDB sobre TvProvider para Prime Video, Disney+, Netflix, HBO/Max:
                    // garantiza backdrops 16:9 limpios y rotación automática cada 10 s.
                    val (tmdbItems, ageMs) = tmdb.loadWithAge(packageName, tmdbApiKey)
                    if (tmdbItems.isNotEmpty()) {
                        initialAgeMs = ageMs
                        tmdbItems
                    } else {
                        usedTvProvider = true
                        queryTvProviderSafely(packageName)
                    }
                }
                else -> {
                    usedTvProvider = true
                    queryTvProviderSafely(packageName)
                }
            }
        }.getOrDefault(emptyList())

        if (usedTvProvider && (items.isNotEmpty() || isJellyfinPackage(packageName))) {
            tvProviderTrackedPackages.add(packageName)
        } else if (!usedTvProvider) {
            tvProviderTrackedPackages.remove(packageName)
        }

        TvDiagLog.action("previewLoad", "pkg=$packageName mode=${if (isJellyfinApi) "jfapi" else if (usedTvProvider) "tvp" else "tmdb"} count=${items.size}")
        // Cacheamos también emptyList() en RAM para apps sin feed (YouTube, TDT Spain, TV, Spotify, Play Store)
        // para que volver a pasar por ellas responda en 0 ms sin repetir consultas ni logs.
        val isDynamicFeed = isJellyfinPackage(packageName) || tmdb.providerFor(packageName) != null
        if (items.isNotEmpty() || !isDynamicFeed) {
            cache.put(cacheKey, items)
            if (isDynamicFeed && items.isNotEmpty()) {
                val now = SystemClock.elapsedRealtime()
                ramLoadedAtElapsedMs[cacheKey] = now - initialAgeMs.coerceAtLeast(0L)
            }
        }
        items
    }

    private fun queryTvProviderSafely(packageName: String): List<PreviewMediaItem> {
        if (tvProviderDenied) return emptyList()
        return runCatching {
            if (isJellyfinPackage(packageName)) {
                queryJellyfin(packageName)
            } else {
                val watchNext = queryWatchNext(packageName)
                watchNext + queryPreview(packageName, MAX_ITEMS - watchNext.size)
            }
        }.onFailure { err ->
            TvDiagLog.action("tvProviderError", "pkg=$packageName ${err.javaClass.simpleName}: ${err.message}")
            if (err is SecurityException) {
                tvProviderDenied = true
                TvDiagLog.action("tvProviderDenied", "Android 14 restricts TvProvider; using modular providers")
            }
        }.getOrDefault(emptyList())
    }

    fun sectionTexts(packageName: String, appLabel: String): Pair<String, String> =
        tmdb.providerFor(packageName)?.let { it.title to it.subtitle }
            ?: if (isJellyfinPackage(packageName)) {
                appContext.getString(R.string.section_jellyfin_title, appLabel) to
                    appContext.getString(R.string.section_jellyfin_subtitle)
            } else {
                appContext.getString(R.string.section_app_title, appLabel) to
                    appContext.getString(R.string.section_app_subtitle)
            }

    /** Sin `selection`: el TvProvider la rechaza a apps de terceros. Se filtra en memoria. */
    private fun <T> queryOwnedBy(uri: Uri, projection: Array<String>, pkg: String, map: Cursor.() -> T): List<T> =
        // Con las columnas explícitas: con projection = null algunas TVs fallan (split_id).
        resolver.query(uri, projection, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    if (c.stringOrNull(TvContractCompat.PreviewPrograms.COLUMN_PACKAGE_NAME) == pkg) add(c.map())
                }
            }
        }.orEmpty()

    private fun queryWatchNext(pkg: String): List<PreviewMediaItem> =
        queryOwnedBy(TvContractCompat.WatchNextPrograms.CONTENT_URI, WATCH_NEXT_PROJECTION, pkg) {
            longOrDefault(TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, 0L) to
                toPreviewItem(pkg, prefix = "wn")
        }.sortedByDescending { it.first }.take(MAX_ITEMS).map { it.second }

    private fun queryJellyfin(pkg: String): List<PreviewMediaItem> {
        val watchNextCandidates = queryOwnedBy(TvContractCompat.WatchNextPrograms.CONTENT_URI, WATCH_NEXT_PROJECTION, pkg) {
            val item = toPreviewItem(pkg, prefix = "wn")
            JellyfinCandidate(
                programType = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_TYPE, -1),
                isWatchNext = true,
                hasProgress = item.playbackProgress != null,
                weight = 0,
                id = longOrDefault(BaseColumns._ID, 0L),
                engagementTimeMs = longOrDefault(TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, 0L),
                item = item,
            )
        }

        var rawPreviewCount = 0
        val previewCandidates = queryOwnedBy(TvContractCompat.PreviewPrograms.CONTENT_URI, PREVIEW_PROJECTION, pkg) {
            rawPreviewCount++
            val item = toPreviewItem(pkg, prefix = "pr")
            JellyfinCandidate(
                programType = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_TYPE, -1),
                isWatchNext = false,
                hasProgress = item.playbackProgress != null,
                weight = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_WEIGHT, 0),
                id = longOrDefault(BaseColumns._ID, 0L),
                engagementTimeMs = 0L,
                item = item,
            )
        }

        val combined = watchNextCandidates + previewCandidates
        val movieCount = combined.count { it.programType == TvContractCompat.PreviewPrograms.TYPE_MOVIE }
        val seriesCount = combined.count { it.programType in JELLYFIN_SERIES_TYPES }
        val discardedTypes = combined
            .filter {
                it.programType != TvContractCompat.PreviewPrograms.TYPE_MOVIE &&
                    it.programType !in JELLYFIN_SERIES_TYPES
            }
            .groupingBy { it.programType }
            .eachCount()
            .entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}:${it.value}" }
            .ifEmpty { "none" }
        val result = sortJellyfinCandidates(combined, MAX_ITEMS)

        TvDiagLog.action(
            "jellyfinScan",
            "pkg=$pkg raw=$rawPreviewCount watchNext=${watchNextCandidates.size} movies=$movieCount series=$seriesCount types=$discardedTypes final=${result.size}",
        )
        return result
    }

    private fun queryPreview(
        pkg: String,
        limit: Int,
    ): List<PreviewMediaItem> {
        if (limit <= 0) return emptyList()
        // No se exige `browsable`: eso solo indica qué filas muestra el launcher de Google.
        val channelIds = queryOwnedBy(TvContractCompat.Channels.CONTENT_URI, CHANNEL_PROJECTION, pkg) {
            longOrDefault(BaseColumns._ID, -1L)
        }.filter { it >= 0L }
        TvDiagLog.action("tvChannels", "pkg=$pkg total=${channelIds.size} used=${channelIds.size}")
        if (channelIds.isEmpty()) return emptyList()
        val wantedChannelIds = channelIds.toHashSet()

        val candidates = queryOwnedBy(TvContractCompat.PreviewPrograms.CONTENT_URI, PREVIEW_PROJECTION, pkg) {
            if (longOrDefault(TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID, -1L) in wantedChannelIds) {
                PreviewCandidate(
                    weight = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_WEIGHT, 0),
                    id = longOrDefault(BaseColumns._ID, 0L),
                    item = toPreviewItem(pkg, prefix = "pr"),
                )
            } else {
                null
            }
        }.filterNotNull()

        return candidates.sortedWith(
            compareByDescending<PreviewCandidate> { it.weight }
                .thenBy { it.id },
        )
            .map { it.item }
            .distinctBy { it.deepLinkUri?.toString()?.takeIf(String::isNotBlank) ?: it.id }
            .take(limit)
    }

    private data class PreviewCandidate(
        val weight: Int,
        val id: Long,
        val item: PreviewMediaItem,
    )

    private fun Cursor.toPreviewItem(pkg: String, prefix: String): PreviewMediaItem {
        val id = longOrDefault(BaseColumns._ID, 0L)
        val title = stringOrNull(TvContract.Programs.COLUMN_TITLE).orEmpty()
        val subtitle = if (isJellyfinPackage(pkg)) {
            // La sinopsis es muy larga para la tarjeta: solo el año.
            stringOrNull(TvContractCompat.PreviewPrograms.COLUMN_RELEASE_DATE)?.take(4).orEmpty()
        } else {
            stringOrNull(TvContract.Programs.COLUMN_SHORT_DESCRIPTION).orEmpty()
        }
        val poster = stringOrNull(TvContract.Programs.COLUMN_POSTER_ART_URI)?.takeIf { it.isNotBlank() }
        val thumbnail = stringOrNull(TvContract.Programs.COLUMN_THUMBNAIL_URI)?.takeIf { it.isNotBlank() }
        val intentUri = stringOrNull(TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI)
        val pos = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, 0)
        val dur = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_DURATION_MILLIS, 0)
        return PreviewMediaItem(
            id = "$prefix-$id",
            packageName = pkg,
            title = title,
            subtitle = subtitle,
            // Nunca usar miniaturas/pósteres de TvProvider como backdrop a pantalla completa (contienen texto promocional).
            backdropUrl = "",
            posterUrl = poster ?: thumbnail,
            deepLinkUri = intentUri?.let { runCatching { it.toUri() }.getOrNull() },
            playbackProgress = progress(pos, dur),
        )
    }

    private fun Cursor.stringOrNull(column: String): String? {
        val idx = getColumnIndex(column)
        return if (idx >= 0 && !isNull(idx)) getString(idx) else null
    }

    private fun Cursor.intOrDefault(column: String, fallback: Int): Int {
        val idx = getColumnIndex(column)
        return if (idx >= 0 && !isNull(idx)) getInt(idx) else fallback
    }

    private fun Cursor.longOrDefault(column: String, fallback: Long): Long {
        val idx = getColumnIndex(column)
        return if (idx >= 0 && !isNull(idx)) getLong(idx) else fallback
    }

    private fun progress(position: Int, duration: Int): Float? =
        if (duration > 0 && position > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else null

    private suspend fun queryJellyfinApi(
        pkg: String,
        base: String,
        apiKey: String,
    ): List<PreviewMediaItem>? {
        val userKey = "$base|${apiKey.hashCode()}"
        val uid = resolvedJellyfinUsers[userKey]
            ?: resolveFirstJellyfinUser(base, apiKey)?.also { resolvedJellyfinUsers[userKey] = it }
            ?: return null

        val url = "$base/Users/$uid/Items/Latest" +
            "?Limit=$MAX_ITEMS" +
            "&IncludeItemTypes=Movie,Series" +
            "&Fields=PrimaryImageAspectRatio,Genres,ProductionYear" +
            "&ImageTypeLimit=1" +
            "&EnableImageTypes=Primary,Backdrop,Thumb"
        val body = httpGetJsonCancellable(url, apiKey) ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null

        val out = ArrayList<PreviewMediaItem>(minOf(arr.length(), MAX_ITEMS))
        for (i in 0 until minOf(arr.length(), MAX_ITEMS)) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("Id").takeIf { it.isNotBlank() } ?: continue
            val title = o.optString("Name").takeIf { it.isNotBlank() } ?: continue
            val type = when (o.optString("Type")) {
                "Movie" -> appContext.getString(R.string.media_type_movie)
                "Series" -> appContext.getString(R.string.media_type_series)
                else -> ""
            }
            val genres = o.optJSONArray("Genres")?.let { g ->
                (0 until g.length()).mapNotNull { idx -> g.optString(idx).takeIf { it.isNotBlank() } }
            }.orEmpty()
            val year = o.optInt("ProductionYear", 0).takeIf { it > 0 }?.toString()
            val subtitle = listOfNotNull(
                type.takeIf { it.isNotBlank() },
                genres.firstOrNull(),
                year,
            ).joinToString(" • ")

            val hasBackdrop = (o.optJSONArray("BackdropImageTags")?.length() ?: 0) > 0
            val cardImageUrl = if (hasBackdrop) {
                "$base/Items/$id/Images/Backdrop?maxWidth=480&quality=80&api_key=$apiKey"
            } else {
                "$base/Items/$id/Images/Primary?maxWidth=480&quality=80&api_key=$apiKey"
            }
            val posterUrl = "$base/Items/$id/Images/Primary?maxWidth=240&quality=75&api_key=$apiKey"

            val userData = o.optJSONObject("UserData")
            val playedPct = userData?.optDouble("PlayedPercentage", Double.NaN)
            val progress = if (playedPct != null && !playedPct.isNaN() && playedPct > 0.0) {
                (playedPct / 100.0).toFloat().coerceIn(0f, 1f)
            } else {
                null
            }

            out += PreviewMediaItem(
                id = "jfapi-$id",
                packageName = pkg,
                title = title,
                subtitle = subtitle,
                // Usado por la tarjeta 16:9 del carrusel; Jellyfin mantiene el collage vertical en fondo.
                backdropUrl = cardImageUrl,
                posterUrl = posterUrl,
                deepLinkUri = Uri.Builder()
                    .scheme(JELLYFIN_ITEM_SCHEME)
                    .appendPath(id)
                    .build(),
                playbackProgress = progress,
            )
        }
        return out
    }

    private suspend fun resolveFirstJellyfinUser(base: String, apiKey: String): String? {
        val body = httpGetJsonCancellable("$base/Users", apiKey)
            ?: httpGetJsonCancellable("$base/Users/Public", apiKey)
            ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        return (0 until arr.length()).firstNotNullOfOrNull { idx ->
            arr.optJSONObject(idx)?.optString("Id")?.takeIf { it.isNotBlank() }
        }
    }

    private suspend fun httpGetJsonCancellable(urlStr: String, apiKey: String): String? =
        suspendCancellableCoroutine { cont ->
            val conn = runCatching {
                (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = JELLYFIN_CONNECT_MS
                    readTimeout = JELLYFIN_READ_MS
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Authorization", "MediaBrowser Token=\"$apiKey\"")
                }
            }.getOrNull()

            if (conn == null) {
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }

            cont.invokeOnCancellation { runCatching { conn.disconnect() } }

            val body = runCatching {
                try {
                    if (conn.responseCode in 200..299) {
                        conn.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        TvDiagLog.action("jellyfinApiHttp", "code=${conn.responseCode}")
                        null
                    }
                } finally {
                    conn.disconnect()
                }
            }.onFailure { err ->
                if (cont.isActive) {
                    TvDiagLog.action("jellyfinApiError", "err=${err.javaClass.simpleName}:${err.message}")
                }
            }.getOrNull()

            if (cont.isActive) cont.resume(body)
        }

    fun launch(item: PreviewMediaItem) {
        val uri = item.deepLinkUri ?: return
        runCatching {
            if (uri.scheme == JELLYFIN_ITEM_SCHEME) {
                val itemId = uri.lastPathSegment.orEmpty()
                val pm = appContext.packageManager
                val direct = Intent()
                    .setClassName(item.packageName, "org.jellyfin.androidtv.ui.startup.StartupActivity")
                    .putExtra("ItemId", itemId)
                    .putExtra("ItemIsUserView", false)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val target = if (direct.resolveActivity(pm) != null) {
                    direct
                } else {
                    pm.getLeanbackLaunchIntentForPackage(item.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ?: pm.getLaunchIntentForPackage(item.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ?: return
                }
                TvDiagLog.action("launchJellyfinItem", "pkg=${item.packageName} itemId=$itemId")
                appContext.startActivity(target)
                return
            }
            if (uri.scheme == TmdbCatalogRepository.TMDB_SEARCH_SCHEME) {
                val query = uri.getQueryParameter("q").orEmpty().ifBlank { item.title }
                val pm = appContext.packageManager
                val candidates = listOf(
                    Intent(MediaStore.INTENT_ACTION_MEDIA_SEARCH)
                        .setPackage(item.packageName)
                        .putExtra(SearchManager.QUERY, query)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    Intent(Intent.ACTION_SEARCH)
                        .setPackage(item.packageName)
                        .putExtra(SearchManager.QUERY, query)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                val target = candidates.firstOrNull { it.resolveActivity(pm) != null }
                    ?: pm.getLeanbackLaunchIntentForPackage(item.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?: pm.getLaunchIntentForPackage(item.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?: return
                TvDiagLog.action("launchTmdbItem", "pkg=${item.packageName} query=$query action=${target.action}")
                appContext.startActivity(target)
                return
            }
            val i = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
            if (i.component == null) i.setPackage(item.packageName)
            i.selector = null
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(i)
        }.onFailure { err ->
            TvDiagLog.action("launchPreviewError", "pkg=${item.packageName} err=${err.javaClass.simpleName}:${err.message}")
        }
    }

    companion object {
        private val CARD_COLUMNS = arrayOf(
            BaseColumns._ID,
            TvContractCompat.PreviewPrograms.COLUMN_PACKAGE_NAME,
            TvContract.Programs.COLUMN_TITLE,
            TvContract.Programs.COLUMN_SHORT_DESCRIPTION,
            TvContract.Programs.COLUMN_POSTER_ART_URI,
            TvContract.Programs.COLUMN_THUMBNAIL_URI,
            TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI,
            TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContractCompat.PreviewPrograms.COLUMN_DURATION_MILLIS,
        )
        private val CHANNEL_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContractCompat.Channels.COLUMN_PACKAGE_NAME,
        )
        private val PREVIEW_PROJECTION = CARD_COLUMNS + arrayOf(
            TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID,
            TvContractCompat.PreviewPrograms.COLUMN_TYPE,
            TvContractCompat.PreviewPrograms.COLUMN_WEIGHT,
            TvContractCompat.PreviewPrograms.COLUMN_RELEASE_DATE,
        )
        private val WATCH_NEXT_PROJECTION = CARD_COLUMNS + arrayOf(
            TvContractCompat.PreviewPrograms.COLUMN_TYPE,
            TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
        )

        const val RAM_CATALOG_TTL_MS = 6 * 60 * 60 * 1000L // 6 horas de TTL por packageName en RAM
        private const val JELLYFIN_RAM_TTL_MS = 10 * 60 * 1000L // 10 min en RAM para API directa local
        private const val REFRESH_RETRY_BACKOFF_MS = 15 * 60 * 1000L // 15 min si falla un refresco periódico
        private const val JELLYFIN_OFFLINE_COOLDOWN_MS = 60 * 1000L // 60 s si el servidor no responde
        private const val JELLYFIN_CONNECT_MS = 2_000
        private const val JELLYFIN_READ_MS = 2_500
        private const val JELLYFIN_TOTAL_TIMEOUT_MS = 3_000L
        private const val JELLYFIN_DEFAULT_PORT = 8096
        private const val JELLYFIN_ITEM_SCHEME = "jfitem"
        private const val OBSERVER_DEBOUNCE_MS = 750L
        private const val MAX_ITEMS = 12
        private const val JELLYFIN_PKG = "org.jellyfin.androidtv"
        private const val JELLYFIN_DEBUG_PKG = "org.jellyfin.androidtv.debug"

        /**
         * Normaliza la dirección introducida por el usuario para Jellyfin:
         *  - Acepta `http://` o `https://`; si falta protocolo, usa `http://`.
         *  - Si no indica puerto explícito después del host/IP, añade `:8096`.
         *  - Si indica puerto explícito, respeta ese puerto.
         *  - Limpia barras finales y rutas accidentales `/web...`.
         */
        internal fun normalizeJellyfinBaseUrl(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) return ""
            val hasExplicitScheme = s.startsWith("http://", ignoreCase = true) ||
                s.startsWith("https://", ignoreCase = true)
            val scheme = when {
                s.startsWith("https://", ignoreCase = true) -> "https"
                else -> "http"
            }
            if (hasExplicitScheme) {
                s = s.substringAfter("://")
            }
            // Recorta cualquier ruta /web... o parámetros accidentales.
            val slashIdx = s.indexOf('/')
            val authority = (if (slashIdx >= 0) s.substring(0, slashIdx) else s)
                .substringBefore('?')
                .substringBefore('#')
                .trim()
            if (authority.isEmpty()) return ""

            val normalizedAuthority = if (authority.startsWith("[")) {
                // IPv6 literal: [::1] o [::1]:8443
                val closeBracket = authority.indexOf(']')
                if (closeBracket < 0) return ""
                val afterBracket = authority.substring(closeBracket + 1)
                if (afterBracket.startsWith(":")) authority else "$authority:$JELLYFIN_DEFAULT_PORT"
            } else if (authority.contains(':')) {
                val host = authority.substringBeforeLast(':')
                val port = authority.substringAfterLast(':')
                if (host.isBlank()) return ""
                if (port.isNotBlank() && port.all { it.isDigit() }) {
                    "$host:$port"
                } else {
                    "$host:$JELLYFIN_DEFAULT_PORT"
                }
            } else {
                "$authority:$JELLYFIN_DEFAULT_PORT"
            }
            return "$scheme://$normalizedAuthority"
        }
        private val JELLYFIN_SERIES_TYPES = setOf(
            TvContractCompat.PreviewPrograms.TYPE_TV_SERIES,
            TvContractCompat.PreviewPrograms.TYPE_TV_SEASON,
            TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE,
        )

        /** Candidato intermedio de Jellyfin para ordenación pura y testeable en JVM. */
        internal data class JellyfinCandidate(
            val programType: Int,
            val isWatchNext: Boolean,
            val hasProgress: Boolean,
            val weight: Int,
            val id: Long,
            val engagementTimeMs: Long,
            val item: PreviewMediaItem,
            val dedupeKey: String = item.deepLinkUri?.toString()?.takeIf(String::isNotBlank) ?: item.id,
        )

        /**
         * Ordena los candidatos de Jellyfin (WatchNext + PreviewPrograms):
         *  - Permite películas (TYPE_MOVIE) y bloque de series (TYPE_TV_SERIES, TYPE_TV_SEASON, TYPE_TV_EPISODE).
         *  - En WatchNext prioriza películas o elementos con progreso real (descarta series/episodios sin progreso).
         *  - Películas siempre por delante del bloque de series; dentro del mismo bloque, WatchNext con progreso,
         *    luego weight descendente, engagementTimeMs descendente e _ID ascendente (Jellyfin inserta por
         *    bulkInsert en orden /Items/Latest: el índice 0 / _ID más bajo es el añadido más recientemente).
         */
        internal fun sortJellyfinCandidates(
            candidates: List<JellyfinCandidate>,
            limit: Int = MAX_ITEMS,
        ): List<PreviewMediaItem> {
            if (limit <= 0 || candidates.isEmpty()) return emptyList()
            return candidates.asSequence()
                .filter { c ->
                    when (c.programType) {
                        TvContractCompat.PreviewPrograms.TYPE_MOVIE -> true
                        in JELLYFIN_SERIES_TYPES -> !c.isWatchNext || c.hasProgress
                        else -> false
                    }
                }
                .sortedWith(
                    compareByDescending<JellyfinCandidate> {
                        if (it.programType == TvContractCompat.PreviewPrograms.TYPE_MOVIE) 1 else 0
                    }
                        .thenByDescending { if (it.isWatchNext && it.hasProgress) 1 else 0 }
                        .thenByDescending { it.weight }
                        .thenByDescending { it.engagementTimeMs }
                        .thenBy { it.id },
                )
                .distinctBy { it.dedupeKey }
                .map { it.item }
                .take(limit)
                .toList()
        }

        /**
         * Comparación ligera de firma para evitar invalidaciones y parpadeos si los datos no han cambiado.
         * No compara `id` porque Jellyfin borra y re-inserta filas en cada sync generando nuevos `_ID`
         * para las mismas películas/series.
         */
        internal fun samePreviewList(
            a: List<PreviewMediaItem>,
            b: List<PreviewMediaItem>,
        ): Boolean {
            if (a.size != b.size) return false
            for (i in a.indices) {
                val x = a[i]
                val y = b[i]
                if (x.title != y.title ||
                    x.posterUrl != y.posterUrl ||
                    x.playbackProgress != y.playbackProgress ||
                    x.deepLinkUri != y.deepLinkUri
                ) {
                    return false
                }
            }
            return true
        }

        /** Función pura verificable por tests unitarios para la expiración de 6 horas en caché RAM. */
        internal fun isCatalogAgeExpired(
            loadedAtElapsedMs: Long?,
            nowElapsedMs: Long,
            ttlMs: Long = RAM_CATALOG_TTL_MS,
        ): Boolean = loadedAtElapsedMs != null && (nowElapsedMs - loadedAtElapsedMs) >= ttlMs
    }
}