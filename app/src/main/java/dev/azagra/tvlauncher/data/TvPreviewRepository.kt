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
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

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

    /**
     * Invocado al recuperar red (p. ej. cuando Wi-Fi/Ethernet termina de conectar tras un reinicio):
     * limpia los cooldowns de fallo en RAM y notifica a la UI para recargar el foco actual automáticamente.
     */
    fun onNetworkRestored() {
        refreshBackoffUntilElapsedMs.clear()
        tmdb.clearNegativeCooldowns()
        _invalidations.tryEmit(Unit)
    }

    private fun cacheKeyFor(
        packageName: String,
        tmdbApiKey: String,
    ): String = when {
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
    ): List<PreviewMediaItem>? {
        val key = cacheKeyFor(packageName, tmdbApiKey)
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
    ): Boolean {
        val isDynamic = (tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null)
        if (!isDynamic) return false
        val key = cacheKeyFor(packageName, tmdbApiKey)
        if (cache.get(key) == null) return false
        val now = SystemClock.elapsedRealtime()
        if (now < (refreshBackoffUntilElapsedMs[key] ?: 0L)) return false
        return isCatalogAgeExpired(ramLoadedAtElapsedMs[key], now, RAM_CATALOG_TTL_MS)
    }

    /**
     * Refresca en segundo plano (`Dispatchers.IO`) un catálogo expirado (> 6 h) SIN escribir en NAND
     * y SIN borrar los datos previos en RAM si la petición remota falla.
     */
    suspend fun refreshInBackground(
        packageName: String,
        tmdbApiKey: String = "",
    ): List<PreviewMediaItem>? = withContext(Dispatchers.IO) {
        val cacheKey = cacheKeyFor(packageName, tmdbApiKey)
        val fresh: List<PreviewMediaItem>? = runCatching {
            when {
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
            TvDiagLog.action("catalogRefresh6h", "pkg=$packageName count=${fresh.size}")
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
    ): List<PreviewMediaItem> = withContext(Dispatchers.IO) {
        val cacheKey = cacheKeyFor(packageName, tmdbApiKey)
        cache.get(cacheKey)?.let { return@withContext it }

        var initialAgeMs = 0L
        var usedTvProvider = false
        val hasTmdbProvider = tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null

        val items = runCatching {
            if (hasTmdbProvider) {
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
            } else {
                usedTvProvider = true
                queryTvProviderSafely(packageName)
            }
        }.getOrDefault(emptyList())

        if (usedTvProvider && (items.isNotEmpty() || isJellyfinPackage(packageName))) {
            tvProviderTrackedPackages.add(packageName)
        } else if (!usedTvProvider) {
            tvProviderTrackedPackages.remove(packageName)
        }

        TvDiagLog.action("previewLoad", "pkg=$packageName count=${items.size}")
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

    fun launch(item: PreviewMediaItem) {
        val uri = item.deepLinkUri ?: return
        runCatching {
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
        private const val REFRESH_RETRY_BACKOFF_MS = 15 * 60 * 1000L // 15 min si falla un refresco periódico
        private const val OBSERVER_DEBOUNCE_MS = 750L
        private const val MAX_ITEMS = 12
        private const val JELLYFIN_PKG = "org.jellyfin.androidtv"
        private const val JELLYFIN_DEBUG_PKG = "org.jellyfin.androidtv.debug"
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