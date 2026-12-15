package dev.azagra.tvlauncher.data

import android.app.SearchManager
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.database.Cursor
import android.media.tv.TvContract
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.BaseColumns
import android.provider.MediaStore
import android.util.LruCache
import androidx.tvprovider.media.tv.TvContractCompat
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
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
    private val jellyfinDiskCacheFile = File(appContext.cacheDir, "jellyfin_latest_cache.json")
    @Volatile private var jellyfinUnreachableUntilMs = 0L
    @Volatile private var lastJellyfinPersistedPayload: String? = null
    @Volatile private var tvProviderDenied = false

    private val _invalidations = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val invalidations: SharedFlow<Unit> = _invalidations

    private var observer: ContentObserver? = null

    fun setUiVisible(visible: Boolean) {
        if (visible) {
            if (observer != null) return
            val o = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    cache.evictAll()
                    ramLoadedAtElapsedMs.clear()
                    refreshBackoffUntilElapsedMs.clear()
                    _invalidations.tryEmit(Unit)
                }
            }
            runCatching {
                resolver.registerContentObserver(TvContractCompat.WatchNextPrograms.CONTENT_URI, true, o)
                resolver.registerContentObserver(TvContractCompat.PreviewPrograms.CONTENT_URI, true, o)
                resolver.registerContentObserver(TvContractCompat.Channels.CONTENT_URI, true, o)
            }
            observer = o
        } else {
            observer?.let { runCatching { resolver.unregisterContentObserver(it) } }
            observer = null
        }
    }

    fun isJellyfinPackage(packageName: String): Boolean =
        packageName == JELLYFIN_PKG || packageName == JELLYFIN_DEBUG_PKG

    fun tmdbSupportedPackages(): Set<String> = tmdb.supportedPackages()

    fun invalidateJellyfin() {
        jellyfinUnreachableUntilMs = 0L
        lastJellyfinPersistedPayload = null
        cache.evictAll()
        ramLoadedAtElapsedMs.clear()
        refreshBackoffUntilElapsedMs.clear()
        runCatching { if (jellyfinDiskCacheFile.exists()) jellyfinDiskCacheFile.delete() }
        _invalidations.tryEmit(Unit)
    }

    fun invalidateTmdb() {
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
        jellyfinUnreachableUntilMs = 0L
        refreshBackoffUntilElapsedMs.clear()
        tmdb.clearNegativeCooldowns()
        _invalidations.tryEmit(Unit)
    }

    private fun cacheKeyFor(
        packageName: String,
        jellyfinUrl: String,
        jellyfinUserId: String,
        tmdbApiKey: String,
    ): String = when {
        isJellyfinPackage(packageName) -> "$packageName|$jellyfinUrl|$jellyfinUserId"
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
        jellyfinUrl: String = "",
        jellyfinUserId: String = "",
        tmdbApiKey: String = "",
    ): List<PreviewMediaItem>? {
        val key = cacheKeyFor(packageName, jellyfinUrl, jellyfinUserId, tmdbApiKey)
        cache.get(key)?.let { return it }
        if (tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null) {
            tmdb.peekMemory(packageName, tmdbApiKey)?.let { return it }
        }
        if (isJellyfinPackage(packageName) && SystemClock.elapsedRealtime() < jellyfinUnreachableUntilMs) {
            return emptyList()
        }
        return null
    }

    /** Comprueba sin bloqueo si el catálogo dinámico en RAM de `packageName` ha superado el TTL de 6 horas. */
    fun isRamCacheExpired(
        packageName: String,
        jellyfinUrl: String = "",
        jellyfinUserId: String = "",
        tmdbApiKey: String = "",
    ): Boolean {
        val isDynamic = isJellyfinPackage(packageName) ||
            (tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null)
        if (!isDynamic) return false
        val key = cacheKeyFor(packageName, jellyfinUrl, jellyfinUserId, tmdbApiKey)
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
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
        jellyfinUserId: String = "",
        tmdbApiKey: String = "",
    ): List<PreviewMediaItem>? = withContext(Dispatchers.IO) {
        val cacheKey = cacheKeyFor(packageName, jellyfinUrl, jellyfinUserId, tmdbApiKey)
        val fresh: List<PreviewMediaItem>? = runCatching {
            when {
                isJellyfinPackage(packageName) -> {
                    if (jellyfinUrl.isNotBlank() && jellyfinApiKey.isNotBlank()) {
                        withTimeoutOrNull(JELLYFIN_TIMEOUT_MS) {
                            queryJellyfinApi(packageName, jellyfinUrl, jellyfinApiKey, jellyfinUserId)
                        }?.takeIf { it.isNotEmpty() }
                    } else {
                        withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                            queryJellyfinProvider(packageName)
                        }?.takeIf { it.isNotEmpty() }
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
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
        jellyfinUserId: String = "",
        tmdbApiKey: String = "",
    ): List<PreviewMediaItem> = withContext(Dispatchers.IO) {
        val cacheKey = cacheKeyFor(packageName, jellyfinUrl, jellyfinUserId, tmdbApiKey)
        cache.get(cacheKey)?.let { return@withContext it }

        var initialAgeMs = 0L
        val items = runCatching {
            if (isJellyfinPackage(packageName)) {
                if (SystemClock.elapsedRealtime() < jellyfinUnreachableUntilMs) {
                    return@runCatching emptyList()
                }
                if (jellyfinUrl.isNotBlank() && jellyfinApiKey.isNotBlank()) {
                    val diskPair = readJellyfinDiskCacheWithAge(cacheKey)
                    if (diskPair != null) {
                        initialAgeMs = diskPair.second
                        return@runCatching diskPair.first
                    }
                    val apiItems = withTimeoutOrNull(JELLYFIN_TIMEOUT_MS) {
                        queryJellyfinApi(packageName, jellyfinUrl, jellyfinApiKey, jellyfinUserId)
                    }.orEmpty()
                    if (apiItems.isNotEmpty()) {
                        jellyfinUnreachableUntilMs = 0L
                        writeJellyfinDiskCacheIfChanged(cacheKey, apiItems)
                        return@runCatching apiItems
                    } else {
                        // NAS caída o inalcanzable: cooldown en RAM para no reintentar en cada paso del D-Pad.
                        jellyfinUnreachableUntilMs = SystemClock.elapsedRealtime() + JELLYFIN_COOLDOWN_MS
                        TvDiagLog.action("jellyfinFallback", "NAS unreachable/timeout -> AmbientBrandOnly (cooldown 60s)")
                        return@runCatching emptyList()
                    }
                }
                return@runCatching withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    queryJellyfinProvider(packageName)
                }.orEmpty()
            }

            // Aislamos TvProvider en su propio runCatching para que SecurityException en Android 14
            // nunca aborte TMDB ni bloquee otras apps.
            val fromTvProvider = if (tvProviderDenied) {
                emptyList()
            } else {
                runCatching {
                    val watchNext = queryWatchNext(packageName)
                    val remaining = MAX_ITEMS - watchNext.size
                    watchNext + if (remaining > 0) queryPreview(packageName, remaining) else emptyList()
                }.onFailure { err ->
                    if (err is SecurityException) {
                        tvProviderDenied = true
                        TvDiagLog.action("tvProviderDenied", "Android 14 restricts TvProvider; using modular providers")
                    }
                }.getOrDefault(emptyList())
            }
            when {
                fromTvProvider.isNotEmpty() -> fromTvProvider
                tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null -> {
                    val (tmdbItems, ageMs) = tmdb.loadWithAge(packageName, tmdbApiKey)
                    initialAgeMs = ageMs
                    tmdbItems
                }
                else -> emptyList()
            }
        }.getOrDefault(emptyList())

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

    fun sectionTexts(packageName: String, appLabel: String): Pair<String, String> =
        tmdb.providerFor(packageName)?.let { it.title to it.subtitle }
            ?: if (isJellyfinPackage(packageName)) {
                appContext.getString(R.string.section_jellyfin_title, appLabel) to
                    appContext.getString(R.string.section_jellyfin_subtitle)
            } else {
                appContext.getString(R.string.section_app_title, appLabel) to
                    appContext.getString(R.string.section_app_subtitle)
            }

    private fun limitedQuery(uri: Uri, projection: Array<String>, selection: String, args: Array<String>, sort: String?) =
        resolver.query(
            uri,
            projection,
            Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                sort?.let { putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, it) }
                putInt(ContentResolver.QUERY_ARG_LIMIT, MAX_ITEMS)
            },
            null,
        )

    private fun queryWatchNext(pkg: String): List<PreviewMediaItem> {
        val out = ArrayList<PreviewMediaItem>()
        limitedQuery(
            TvContractCompat.WatchNextPrograms.CONTENT_URI,
            WATCH_NEXT_PROJECTION,
            "${TvContractCompat.WatchNextPrograms.COLUMN_PACKAGE_NAME}=?",
            arrayOf(pkg),
            "${TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < MAX_ITEMS) {
                out += c.toPreviewItem(pkg, prefix = "wn")
            }
        }
        return out
    }

    private fun queryPreview(pkg: String, limit: Int): List<PreviewMediaItem> {
        val channelIds = ArrayList<Long>()
        resolver.query(
            TvContractCompat.Channels.CONTENT_URI,
            CHANNEL_PROJECTION,
            "${TvContractCompat.Channels.COLUMN_PACKAGE_NAME}=?",
            arrayOf(pkg),
            null,
        )?.use { c ->
            val idIdx = c.getColumnIndex(BaseColumns._ID)
            val typeIdx = c.getColumnIndex(TvContractCompat.Channels.COLUMN_TYPE)
            val browsableIdx = c.getColumnIndex(TvContractCompat.Channels.COLUMN_BROWSABLE)
            while (c.moveToNext()) {
                val type = if (typeIdx >= 0) c.getString(typeIdx) else null
                val browsable = browsableIdx >= 0 && c.getInt(browsableIdx) == 1
                if (idIdx >= 0 && type == TvContractCompat.Channels.TYPE_PREVIEW && browsable) {
                    channelIds += c.getLong(idIdx)
                }
            }
        }
        if (channelIds.isEmpty()) return emptyList()
        val out = ArrayList<PreviewMediaItem>()
        limitedQuery(
            TvContractCompat.PreviewPrograms.CONTENT_URI,
            PREVIEW_PROJECTION,
            "${TvContractCompat.PreviewPrograms.COLUMN_PACKAGE_NAME}=? AND " +
                "${TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID} IN (${channelIds.joinToString(",")})",
            arrayOf(pkg),
            "${TvContractCompat.PreviewPrograms.COLUMN_WEIGHT} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                out += c.toPreviewItem(pkg, prefix = "pr")
            }
        }
        return out
    }

    private suspend fun queryJellyfinApi(
        pkg: String,
        rawUrl: String,
        apiKey: String,
        configuredUserId: String,
    ): List<PreviewMediaItem> {
        val base = rawUrl.trim().trimEnd('/')
        val userId = configuredUserId.trim().ifBlank { resolveFirstJellyfinUser(base, apiKey) } ?: return emptyList()
        val endpoint = "$base/Users/$userId/Items" +
            "?SortBy=DateCreated&SortOrder=Descending&Recursive=true" +
            "&IncludeItemTypes=Movie,Series&Limit=$MAX_ITEMS" +
            "&Fields=PrimaryImageAspectRatio,Overview,ProductionYear,Genres"
        val body = httpGetJsonCancellable(endpoint, apiKey) ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("Items") }.getOrNull() ?: return emptyList()
        val out = ArrayList<PreviewMediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("Id").takeIf { it.isNotBlank() } ?: continue
            val title = o.optString("Name").takeIf { it.isNotBlank() } ?: continue
            val type = when (o.optString("Type")) {
                "Movie" -> "Película"
                "Series" -> "Serie"
                "Episode" -> "Episodio"
                else -> ""
            }
            val genres = o.optJSONArray("Genres")?.let { g ->
                (0 until minOf(g.length(), 2)).mapNotNull { idx -> g.optString(idx).takeIf { it.isNotBlank() } }
            }.orEmpty()
            val year = o.optInt("ProductionYear", 0).takeIf { it > 0 }?.toString()
            val subtitle = listOfNotNull(
                type.takeIf { it.isNotBlank() },
                genres.firstOrNull(),
                year,
            ).joinToString(" • ")

            val hasBackdrop = (o.optJSONArray("BackdropImageTags")?.length() ?: 0) > 0
            val backdrop = if (hasBackdrop) {
                "$base/Items/$id/Images/Backdrop?maxWidth=780&quality=82&api_key=$apiKey"
            } else {
                "$base/Items/$id/Images/Primary?maxWidth=640&quality=82&api_key=$apiKey"
            }
            val poster = "$base/Items/$id/Images/Primary?maxWidth=200&quality=78&api_key=$apiKey"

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
                backdropUrl = backdrop,
                posterUrl = poster,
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

    private fun queryJellyfinProvider(pkg: String): List<PreviewMediaItem> {
        val uri = Uri.parse("content://$pkg.content/suggestions/${SearchManager.SUGGEST_URI_PATH_QUERY}")
            .buildUpon()
            .appendQueryParameter(SearchManager.SUGGEST_PARAMETER_LIMIT, MAX_ITEMS.toString())
            .build()
        val out = ArrayList<PreviewMediaItem>()
        runCatching {
            resolver.query(uri, null, null, arrayOf(""), null)?.use { c ->
                while (c.moveToNext() && out.size < MAX_ITEMS) {
                    val itemId = c.stringOrNull(SearchManager.SUGGEST_COLUMN_INTENT_DATA)
                        ?: c.stringOrNull(BaseColumns._ID)
                        ?: continue
                    val title = c.stringOrNull(SearchManager.SUGGEST_COLUMN_TEXT_1).orEmpty()
                    if (title.isBlank()) continue
                    val tagline = c.stringOrNull(SearchManager.SUGGEST_COLUMN_TEXT_2)
                    val year = c.stringOrNull(SearchManager.SUGGEST_COLUMN_PRODUCTION_YEAR)
                    val subtitle = listOfNotNull(
                        tagline?.takeIf { it.isNotBlank() },
                        year?.takeIf { it.isNotBlank() },
                    ).joinToString(" • ")
                    val img = c.stringOrNull(SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE).orEmpty()
                    out += PreviewMediaItem(
                        id = "jf-$itemId",
                        packageName = pkg,
                        title = title,
                        subtitle = subtitle,
                        backdropUrl = img,
                        posterUrl = img.ifBlank { null },
                        deepLinkUri = Uri.Builder()
                            .scheme(JELLYFIN_ITEM_SCHEME)
                            .appendPath(itemId)
                            .build(),
                        playbackProgress = null,
                    )
                }
            }
        }.onFailure { err ->
            TvDiagLog.action("jellyfinProviderError", "pkg=$pkg err=${err.javaClass.simpleName}:${err.message}")
        }
        return out
    }

    private fun Cursor.toPreviewItem(pkg: String, prefix: String): PreviewMediaItem {
        val id = longOrDefault(BaseColumns._ID, 0L)
        val title = stringOrNull(TvContract.Programs.COLUMN_TITLE).orEmpty()
        val subtitle = stringOrNull(TvContract.Programs.COLUMN_SHORT_DESCRIPTION).orEmpty()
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
            backdropUrl = thumbnail ?: poster.orEmpty(),
            posterUrl = poster ?: thumbnail,
            deepLinkUri = intentUri?.let { runCatching { Uri.parse(it) }.getOrNull() },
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
            if (uri.scheme == JELLYFIN_ITEM_SCHEME) {
                val itemId = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: return
                val i = Intent(Intent.ACTION_MAIN)
                    .setComponent(ComponentName(item.packageName, "org.jellyfin.androidtv.ui.startup.StartupActivity"))
                    .putExtra("ItemId", itemId)
                    .putExtra("ItemIsUserView", false)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val resolved = i.resolveActivity(appContext.packageManager)
                val target = if (resolved != null) {
                    i
                } else {
                    appContext.packageManager.getLeanbackLaunchIntentForPackage(item.packageName)
                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ?: return
                }
                TvDiagLog.action("launchJellyfinItem", "pkg=${item.packageName} itemId=$itemId direct=${resolved != null}")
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

    private fun readJellyfinDiskCacheWithAge(expectedKey: String): Pair<List<PreviewMediaItem>, Long>? = runCatching {
        if (!jellyfinDiskCacheFile.exists()) return null
        val root = JSONObject(jellyfinDiskCacheFile.readText())
        if (root.optString("key") != expectedKey) return null
        val ts = root.optLong("ts", 0L)
        val ageMs = (System.currentTimeMillis() - ts).coerceAtLeast(0L)
        if (ageMs > JELLYFIN_CACHE_TTL_MS) return null
        val arr = root.optJSONArray("items") ?: return null
        lastJellyfinPersistedPayload = arr.toString()
        val out = ArrayList<PreviewMediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += PreviewMediaItem(
                id = o.getString("id"),
                packageName = o.getString("pkg"),
                title = o.getString("title"),
                subtitle = o.optString("subtitle", ""),
                backdropUrl = o.optString("backdrop", ""),
                posterUrl = o.optString("poster", "").ifBlank { null },
                deepLinkUri = o.optString("uri", "").takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
                playbackProgress = if (o.has("progress")) o.optDouble("progress").toFloat() else null,
            )
        }
        out.takeIf { it.isNotEmpty() }?.let { it to ageMs }
    }.getOrNull()

    /** Escribe en NAND únicamente cuando los ítems de Jellyfin cambian realmente. */
    private fun writeJellyfinDiskCacheIfChanged(cacheKey: String, items: List<PreviewMediaItem>) {
        runCatching {
            val arr = JSONArray()
            for (item in items) {
                val o = JSONObject()
                    .put("id", item.id)
                    .put("pkg", item.packageName)
                    .put("title", item.title)
                    .put("subtitle", item.subtitle)
                    .put("backdrop", item.backdropUrl)
                    .put("poster", item.posterUrl.orEmpty())
                    .put("uri", item.deepLinkUri?.toString().orEmpty())
                item.playbackProgress?.let { o.put("progress", it.toDouble()) }
                arr.put(o)
            }
            val serialized = arr.toString()
            if (lastJellyfinPersistedPayload == serialized) return
            val root = JSONObject()
                .put("key", cacheKey)
                .put("ts", System.currentTimeMillis())
                .put("items", arr)
            jellyfinDiskCacheFile.writeText(root.toString())
            lastJellyfinPersistedPayload = serialized
        }
    }

    companion object {
        const val RAM_CATALOG_TTL_MS = 6 * 60 * 60 * 1000L // 6 horas de TTL por packageName en RAM
        private const val REFRESH_RETRY_BACKOFF_MS = 15 * 60 * 1000L // 15 min si falla un refresco periódico
        private const val MAX_ITEMS = 12
        private const val JELLYFIN_CONNECT_MS = 1_500
        private const val JELLYFIN_READ_MS = 2_000
        private const val JELLYFIN_TIMEOUT_MS = 2_500L
        private const val PROVIDER_TIMEOUT_MS = 1_200L
        private const val JELLYFIN_COOLDOWN_MS = 60_000L // 60 s de cooldown si la NAS está caída
        private const val JELLYFIN_CACHE_TTL_MS = 6 * 60 * 60 * 1000L // 6 horas (protección NAND)
        private const val JELLYFIN_PKG = "org.jellyfin.androidtv"
        private const val JELLYFIN_DEBUG_PKG = "org.jellyfin.androidtv.debug"
        private const val JELLYFIN_ITEM_SCHEME = "jellyfin-item"

        /** Función pura verificable por tests unitarios para la expiración de 6 horas en caché RAM. */
        internal fun isCatalogAgeExpired(
            loadedAtElapsedMs: Long?,
            nowElapsedMs: Long,
            ttlMs: Long = RAM_CATALOG_TTL_MS,
        ): Boolean = loadedAtElapsedMs != null && (nowElapsedMs - loadedAtElapsedMs) >= ttlMs

        val CHANNEL_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContractCompat.Channels.COLUMN_TYPE,
            TvContractCompat.Channels.COLUMN_BROWSABLE,
        )

        val WATCH_NEXT_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContract.Programs.COLUMN_TITLE,
            TvContract.Programs.COLUMN_SHORT_DESCRIPTION,
            TvContract.Programs.COLUMN_POSTER_ART_URI,
            TvContract.Programs.COLUMN_THUMBNAIL_URI,
            TvContractCompat.WatchNextPrograms.COLUMN_INTENT_URI,
            TvContractCompat.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContractCompat.WatchNextPrograms.COLUMN_DURATION_MILLIS,
        )

        val PREVIEW_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContract.Programs.COLUMN_TITLE,
            TvContract.Programs.COLUMN_SHORT_DESCRIPTION,
            TvContract.Programs.COLUMN_POSTER_ART_URI,
            TvContract.Programs.COLUMN_THUMBNAIL_URI,
            TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI,
            TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContractCompat.PreviewPrograms.COLUMN_DURATION_MILLIS,
        )
    }
}
