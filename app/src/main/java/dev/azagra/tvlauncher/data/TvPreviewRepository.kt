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
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Proveedor modular de contenido para la pantalla Inicio:
 *  1) Lee Watch Next y PreviewPrograms publicados por cada app en TvProvider (estándar Android TV).
 *  2) Para Jellyfin (org.jellyfin.androidtv), si TvProvider está restringido o vacío, consulta
 *     directamente su MediaContentProvider exportado (content://org.jellyfin.androidtv.content/suggestions/...).
 *  3) Si no hay feed disponible, devuelve lista vacía -> la UI muestra AmbientBrandOnly.
 */
class TvPreviewRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val cache = LruCache<String, List<PreviewMediaItem>>(24)
    private val tmdb = TmdbCatalogRepository(appContext)
    private val jellyfinDiskCacheFile = File(appContext.cacheDir, "jellyfin_latest_cache.json")
    @Volatile private var jellyfinCachedAtMs = 0L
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

    suspend fun load(
        packageName: String,
        jellyfinUrl: String = "",
        jellyfinApiKey: String = "",
        jellyfinUserId: String = "",
        tmdbApiKey: String = "",
    ): List<PreviewMediaItem> = withContext(Dispatchers.IO) {
        val cacheKey = when {
            isJellyfinPackage(packageName) -> "$packageName|$jellyfinUrl|$jellyfinUserId"
            tmdb.providerFor(packageName) != null -> "$packageName|tmdb:${tmdbApiKey.hashCode()}"
            else -> packageName
        }
        cache.get(cacheKey)?.let { cached ->
            if (!isJellyfinPackage(packageName) || System.currentTimeMillis() - jellyfinCachedAtMs < JELLYFIN_CACHE_TTL_MS) {
                return@withContext cached
            }
        }
        val items = runCatching {
            if (isJellyfinPackage(packageName) && jellyfinUrl.isNotBlank() && jellyfinApiKey.isNotBlank()) {
                val diskItems = readJellyfinDiskCache(cacheKey)
                if (diskItems != null) {
                    jellyfinCachedAtMs = System.currentTimeMillis()
                    return@runCatching diskItems
                }
                val apiItems = queryJellyfinApi(packageName, jellyfinUrl, jellyfinApiKey, jellyfinUserId)
                if (apiItems.isNotEmpty()) {
                    jellyfinCachedAtMs = System.currentTimeMillis()
                    writeJellyfinDiskCache(cacheKey, apiItems)
                    return@runCatching apiItems
                }
            }
            // Aislamos TvProvider en su propio runCatching para que SecurityException en Android 14
            // nunca aborte TMDB ni Jellyfin MediaContentProvider.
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
                isJellyfinPackage(packageName) -> queryJellyfinProvider(packageName)
                tmdbApiKey.isNotBlank() && tmdb.providerFor(packageName) != null -> tmdb.load(packageName, tmdbApiKey)
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
        TvDiagLog.action("previewLoad", "pkg=$packageName count=${items.size}")
        if (items.isNotEmpty()) cache.put(cacheKey, items)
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

    /**
     * Consulta directa al servidor local Jellyfin (/Users/{userId}/Items ordenados por DateCreated DESC,
     * filtrando estrictamente Movie y Series para evitar MusicAlbums).
     * Si no se indica userId, autodetecta el primer usuario desde /Users (o /Users/Public).
     */
    private fun queryJellyfinApi(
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
        val body = httpGetJson(endpoint, apiKey) ?: return emptyList()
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
                "$base/Items/$id/Images/Backdrop?maxWidth=960&quality=85&api_key=$apiKey"
            } else {
                "$base/Items/$id/Images/Primary?maxWidth=640&quality=85&api_key=$apiKey"
            }
            val poster = "$base/Items/$id/Images/Primary?maxWidth=260&quality=80&api_key=$apiKey"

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

    private fun resolveFirstJellyfinUser(base: String, apiKey: String): String? {
        val body = httpGetJson("$base/Users", apiKey) ?: httpGetJson("$base/Users/Public", apiKey) ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        return (0 until arr.length()).firstNotNullOfOrNull { idx ->
            arr.optJSONObject(idx)?.optString("Id")?.takeIf { it.isNotBlank() }
        }
    }

    private fun httpGetJson(urlStr: String, apiKey: String): String? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3_000
            readTimeout = 4_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "MediaBrowser Token=\"$apiKey\"")
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                TvDiagLog.action("jellyfinApiHttp", "code=${conn.responseCode} url=$urlStr")
                null
            }
        } finally {
            conn.disconnect()
        }
    }.onFailure { err ->
        TvDiagLog.action("jellyfinApiError", "err=${err.javaClass.simpleName}:${err.message}")
    }.getOrNull()

    /**
     * Integración directa con el MediaContentProvider exportado de jellyfin-androidtv
     * (org.jellyfin.androidtv.content / ImageProvider). Funciona aunque TvProvider esté restringido.
     */
    private fun queryJellyfinProvider(pkg: String): List<PreviewMediaItem> {
        val uri = Uri.parse("content://$pkg.content/suggestions/${SearchManager.SUGGEST_URI_PATH_QUERY}")
            .buildUpon()
            .appendQueryParameter(SearchManager.SUGGEST_PARAMETER_LIMIT, MAX_ITEMS.toString())
            .build()
        for (term in listOf("", "a", "e")) {
            val out = ArrayList<PreviewMediaItem>()
            runCatching {
                resolver.query(uri, null, null, arrayOf(term), null)?.use { c ->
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
                TvDiagLog.action("jellyfinProviderError", "pkg=$pkg term='$term' err=${err.javaClass.simpleName}:${err.message}")
            }
            if (out.isNotEmpty()) return out
        }
        return emptyList()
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

    private fun readJellyfinDiskCache(expectedKey: String): List<PreviewMediaItem>? = runCatching {
        if (!jellyfinDiskCacheFile.exists()) return null
        val root = JSONObject(jellyfinDiskCacheFile.readText())
        if (root.optString("key") != expectedKey) return null
        val ts = root.optLong("ts", 0L)
        if (System.currentTimeMillis() - ts > JELLYFIN_CACHE_TTL_MS) return null
        val arr = root.optJSONArray("items") ?: return null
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
        out.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun writeJellyfinDiskCache(cacheKey: String, items: List<PreviewMediaItem>) {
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
            val root = JSONObject()
                .put("key", cacheKey)
                .put("ts", System.currentTimeMillis())
                .put("items", arr)
            jellyfinDiskCacheFile.writeText(root.toString())
        }
    }

    private companion object {
        const val MAX_ITEMS = 12
        const val JELLYFIN_CACHE_TTL_MS = 10 * 60 * 1000L // 10 minutos
        const val JELLYFIN_PKG = "org.jellyfin.androidtv"
        const val JELLYFIN_DEBUG_PKG = "org.jellyfin.androidtv.debug"
        const val JELLYFIN_ITEM_SCHEME = "jellyfin-item"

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
