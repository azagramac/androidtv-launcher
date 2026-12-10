package dev.azagra.tvlauncher.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext

/**
 * Lee novedades / "continuar viendo" publicadas por cada app en el TvProvider estándar.
 * Solo lectura, en Dispatchers.IO y con LIMIT 10. Se invalida por ContentObserver (sin polling).
 * Si la app no publica nada (o el sistema deniega el acceso) devuelve lista vacía -> fallback de banner en la UI.
 */
class TvPreviewRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val cache = LruCache<String, List<TvPreviewItem>>(24)

    private val _invalidations = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** Emite cuando cambian los datos de TvProvider (caché ya invalidada). */
    val invalidations: SharedFlow<Unit> = _invalidations

    private var observer: ContentObserver? = null

    /** Registra el ContentObserver solo mientras la UI es visible. */
    fun setUiVisible(visible: Boolean) {
        if (visible) {
            cache.evictAll() // pudimos perder cambios mientras estábamos en segundo plano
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

    suspend fun load(packageName: String): List<TvPreviewItem> = withContext(Dispatchers.IO) {
        cache.get(packageName)?.let { return@withContext it }
        val items = runCatching {
            val watchNext = queryWatchNext(packageName)
            val remaining = MAX_ITEMS - watchNext.size
            watchNext + if (remaining > 0) queryPreview(packageName, remaining) else emptyList()
        }.getOrDefault(emptyList()) // SecurityException u otros: la UI mostrará el fallback
        cache.put(packageName, items)
        items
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

    private fun queryWatchNext(pkg: String): List<TvPreviewItem> {
        val out = ArrayList<TvPreviewItem>()
        limitedQuery(
            TvContractCompat.WatchNextPrograms.CONTENT_URI,
            WatchNextProgram.PROJECTION,
            "${TvContractCompat.WatchNextPrograms.COLUMN_PACKAGE_NAME}=?",
            arrayOf(pkg),
            "${TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < MAX_ITEMS) {
                val p = WatchNextProgram.fromCursor(c)
                out += TvPreviewItem(
                    id = p.id,
                    packageName = pkg,
                    title = p.title.orEmpty(),
                    subtitle = p.description,
                    posterArtUri = p.posterArtUri?.toString(),
                    intentUri = p.intentUri?.toString(),
                    isWatchNext = true,
                    playbackProgress = progress(p.lastPlaybackPositionMillis, p.durationMillis),
                )
            }
        }
        return out
    }

    private fun queryPreview(pkg: String, limit: Int): List<TvPreviewItem> {
        // Solo canales visibles (browsable) de tipo preview publicados por la app.
        val channelIds = ArrayList<Long>()
        resolver.query(
            TvContractCompat.Channels.CONTENT_URI,
            Channel.PROJECTION,
            "${TvContractCompat.Channels.COLUMN_PACKAGE_NAME}=?",
            arrayOf(pkg),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val ch = Channel.fromCursor(c)
                if (ch.type == TvContractCompat.Channels.TYPE_PREVIEW && ch.isBrowsable) channelIds += ch.id
            }
        }
        if (channelIds.isEmpty()) return emptyList()
        val out = ArrayList<TvPreviewItem>()
        limitedQuery(
            TvContractCompat.PreviewPrograms.CONTENT_URI,
            PreviewProgram.PROJECTION,
            "${TvContractCompat.PreviewPrograms.COLUMN_PACKAGE_NAME}=? AND " +
                "${TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID} IN (${channelIds.joinToString(",")})",
            arrayOf(pkg),
            "${TvContractCompat.PreviewPrograms.COLUMN_WEIGHT} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                val p = PreviewProgram.fromCursor(c)
                out += TvPreviewItem(
                    id = p.id,
                    packageName = pkg,
                    title = p.title.orEmpty(),
                    subtitle = p.description,
                    posterArtUri = p.posterArtUri?.toString(),
                    intentUri = p.intentUri?.toString(),
                    isWatchNext = false,
                    playbackProgress = progress(p.lastPlaybackPositionMillis, p.durationMillis),
                )
            }
        }
        return out
    }

    private fun progress(position: Int, duration: Int): Float? =
        if (duration > 0 && position > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else null

    fun launch(item: TvPreviewItem) {
        val raw = item.intentUri ?: return
        runCatching {
            val i = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME)
            // Solo permitimos abrir contenido de la propia app que lo publicó.
            if (i.component == null) i.setPackage(item.packageName)
            i.selector = null
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(i)
        }
    }

    private companion object {
        const val MAX_ITEMS = 10
    }
}
