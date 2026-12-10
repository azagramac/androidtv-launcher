package dev.azagra.tvlauncher.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.BaseColumns
import android.util.LruCache
import androidx.tvprovider.media.tv.TvContractCompat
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
            WATCH_NEXT_PROJECTION,
            "${TvContractCompat.WatchNextPrograms.COLUMN_PACKAGE_NAME}=?",
            arrayOf(pkg),
            "${TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < MAX_ITEMS) {
                out += c.toPreviewItem(pkg, isWatchNext = true)
            }
        }
        return out
    }

    private fun queryPreview(pkg: String, limit: Int): List<TvPreviewItem> {
        // Solo canales visibles (browsable) de tipo preview publicados por la app.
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
        val out = ArrayList<TvPreviewItem>()
        limitedQuery(
            TvContractCompat.PreviewPrograms.CONTENT_URI,
            PREVIEW_PROJECTION,
            "${TvContractCompat.PreviewPrograms.COLUMN_PACKAGE_NAME}=? AND " +
                "${TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID} IN (${channelIds.joinToString(",")})",
            arrayOf(pkg),
            "${TvContractCompat.PreviewPrograms.COLUMN_WEIGHT} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                out += c.toPreviewItem(pkg, isWatchNext = false)
            }
        }
        return out
    }

    private fun Cursor.toPreviewItem(pkg: String, isWatchNext: Boolean): TvPreviewItem {
        val id = longOrDefault(BaseColumns._ID, 0L)
        val title = stringOrNull(TvContractCompat.PreviewPrograms.COLUMN_TITLE).orEmpty()
        val subtitle = stringOrNull(TvContractCompat.PreviewPrograms.COLUMN_SHORT_DESCRIPTION)
        val poster = stringOrNull(TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_URI)
        val intentUri = stringOrNull(TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI)
        val pos = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, 0)
        val dur = intOrDefault(TvContractCompat.PreviewPrograms.COLUMN_DURATION_MILLIS, 0)
        return TvPreviewItem(
            id = id,
            packageName = pkg,
            title = title,
            subtitle = subtitle,
            posterArtUri = poster,
            intentUri = intentUri,
            isWatchNext = isWatchNext,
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

        val CHANNEL_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContractCompat.Channels.COLUMN_TYPE,
            TvContractCompat.Channels.COLUMN_BROWSABLE,
        )

        val WATCH_NEXT_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContractCompat.WatchNextPrograms.COLUMN_TITLE,
            TvContractCompat.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContractCompat.WatchNextPrograms.COLUMN_POSTER_ART_URI,
            TvContractCompat.WatchNextPrograms.COLUMN_INTENT_URI,
            TvContractCompat.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContractCompat.WatchNextPrograms.COLUMN_DURATION_MILLIS,
        )

        val PREVIEW_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContractCompat.PreviewPrograms.COLUMN_TITLE,
            TvContractCompat.PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_URI,
            TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI,
            TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContractCompat.PreviewPrograms.COLUMN_DURATION_MILLIS,
        )
    }
}
