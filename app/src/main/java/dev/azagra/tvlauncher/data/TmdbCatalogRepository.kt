package dev.azagra.tvlauncher.data

import android.content.Context
import android.net.Uri
import android.util.LruCache
import dev.azagra.tvlauncher.TvDiagLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class TmdbProviderSpec(
    val providerId: String,
    val title: String,
    val subtitle: String,
)

/**
 * Proveedor desacoplado de novedades de plataformas de streaming vía TMDB API (watch_region=ES, es-ES).
 * Mantiene caché en memoria + caché persistente en disco (`cacheDir/tmdb_provider_<id>_cache.json`) con TTL de 6 h
 * para navegación instantánea (0 ms) sin repetir peticiones al recorrer el dock.
 */
class TmdbCatalogRepository(context: Context) {

    private val cacheDir: File = context.applicationContext.cacheDir
    private val memoryCache = LruCache<String, List<PreviewMediaItem>>(16)

    fun providerFor(packageName: String): TmdbProviderSpec? = PROVIDERS[packageName]

    fun supportedPackages(): Set<String> = PROVIDERS.keys

    suspend fun load(packageName: String, apiKey: String): List<PreviewMediaItem> = withContext(Dispatchers.IO) {
        val spec = PROVIDERS[packageName] ?: return@withContext emptyList()
        val key = apiKey.trim()
        if (key.isBlank()) return@withContext emptyList()

        val memKey = "${spec.providerId}|${key.hashCode()}"
        memoryCache.get(memKey)?.let { return@withContext it }

        val fromDisk = readDiskCache(spec.providerId, packageName)
        if (fromDisk != null) {
            memoryCache.put(memKey, fromDisk)
            return@withContext fromDisk
        }

        val tvItems = fetchDiscover(packageName, spec.providerId, key, isTv = true)
        val movieItems = fetchDiscover(packageName, spec.providerId, key, isTv = false)

        // Intercala series y películas deduplicando por título (máx. 12 elementos).
        val seenTitles = HashSet<String>()
        val merged = ArrayList<PreviewMediaItem>(MAX_ITEMS)
        val maxLen = maxOf(tvItems.size, movieItems.size)
        for (i in 0 until maxLen) {
            if (i < tvItems.size && merged.size < MAX_ITEMS && seenTitles.add(tvItems[i].title.lowercase())) {
                merged += tvItems[i]
            }
            if (i < movieItems.size && merged.size < MAX_ITEMS && seenTitles.add(movieItems[i].title.lowercase())) {
                merged += movieItems[i]
            }
        }

        TvDiagLog.action("tmdbLoad", "pkg=$packageName provider=${spec.providerId} count=${merged.size}")
        if (merged.isNotEmpty()) {
            memoryCache.put(memKey, merged)
            writeDiskCache(spec.providerId, merged)
        }
        merged
    }

    private fun fetchDiscover(
        packageName: String,
        providerId: String,
        apiKey: String,
        isTv: Boolean,
    ): List<PreviewMediaItem> {
        val mediaType = if (isTv) "tv" else "movie"
        val isBearer = apiKey.contains('.') && apiKey.length > 40
        val authParam = if (isBearer) "" else "&api_key=$apiKey"
        val url = "https://api.themoviedb.org/3/discover/$mediaType" +
            "?watch_region=$WATCH_REGION&with_watch_providers=$providerId" +
            "&sort_by=popularity.desc&language=$LANGUAGE&page=1$authParam"

        val body = httpGet(url, if (isBearer) apiKey else null) ?: return emptyList()
        val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptyList()
        val out = ArrayList<PreviewMediaItem>(6)
        for (i in 0 until results.length()) {
            if (out.size >= 6) break
            val o = results.optJSONObject(i) ?: continue
            val backdropPath = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val posterPath = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
            val id = o.optLong("id", 0L).takeIf { it > 0L } ?: continue
            val title = (if (isTv) o.optString("name") else o.optString("title")).takeIf { it.isNotBlank() } ?: continue
            val dateRaw = if (isTv) o.optString("first_air_date") else o.optString("release_date")
            val year = dateRaw.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }
            val genre = firstGenreName(o.optJSONArray("genre_ids"))
            val kind = if (isTv) "Serie" else "Película"
            val subtitle = listOfNotNull(kind, genre, year).joinToString(" • ")

            out += PreviewMediaItem(
                id = "tmdb-$mediaType-$id",
                packageName = packageName,
                title = title,
                subtitle = subtitle,
                backdropUrl = "https://image.tmdb.org/t/p/w1280$backdropPath",
                posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" },
                deepLinkUri = Uri.Builder()
                    .scheme(TMDB_SEARCH_SCHEME)
                    .authority(packageName)
                    .appendQueryParameter("q", title)
                    .build(),
                playbackProgress = null,
            )
        }
        return out
    }

    private fun httpGet(urlStr: String, bearerToken: String?): String? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 5_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            if (bearerToken != null) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                TvDiagLog.action("tmdbHttp", "code=${conn.responseCode}")
                null
            }
        } finally {
            conn.disconnect()
        }
    }.onFailure { err ->
        TvDiagLog.action("tmdbError", "${err.javaClass.simpleName}:${err.message}")
    }.getOrNull()

    private fun cacheFile(providerId: String): File = File(cacheDir, "tmdb_provider_${providerId}_cache.json")

    private fun readDiskCache(providerId: String, packageName: String): List<PreviewMediaItem>? = runCatching {
        val f = cacheFile(providerId)
        if (!f.exists()) return null
        val root = JSONObject(f.readText())
        val ts = root.optLong("ts", 0L)
        if (System.currentTimeMillis() - ts > CACHE_TTL_MS) return null
        val arr = root.optJSONArray("items") ?: return null
        val out = ArrayList<PreviewMediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
            out += PreviewMediaItem(
                id = o.getString("id"),
                packageName = packageName,
                title = title,
                subtitle = o.optString("subtitle", ""),
                backdropUrl = o.optString("backdrop", ""),
                posterUrl = o.optString("poster", "").ifBlank { null },
                deepLinkUri = Uri.Builder()
                    .scheme(TMDB_SEARCH_SCHEME)
                    .authority(packageName)
                    .appendQueryParameter("q", title)
                    .build(),
                playbackProgress = null,
            )
        }
        out.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun writeDiskCache(providerId: String, items: List<PreviewMediaItem>) {
        runCatching {
            val arr = JSONArray()
            for (item in items) {
                arr.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("title", item.title)
                        .put("subtitle", item.subtitle)
                        .put("backdrop", item.backdropUrl)
                        .put("poster", item.posterUrl.orEmpty()),
                )
            }
            val root = JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("items", arr)
            cacheFile(providerId).writeText(root.toString())
        }
    }

    private fun firstGenreName(genreIds: JSONArray?): String? {
        if (genreIds == null || genreIds.length() == 0) return null
        for (i in 0 until genreIds.length()) {
            GENRE_MAP_ES[genreIds.optInt(i)]?.let { return it }
        }
        return null
    }

    companion object {
        const val TMDB_SEARCH_SCHEME = "tmdb-search"
        private const val WATCH_REGION = "ES"
        private const val LANGUAGE = "es-ES"
        private const val MAX_ITEMS = 12
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L // 6 horas

        private val PROVIDERS = mapOf(
            "com.amazon.amazonvideo.livingroom" to TmdbProviderSpec(
                providerId = "119",
                title = "Novedades en Prime Video",
                subtitle = "Últimos estrenos y populares",
            ),
            "com.disney.disneyplus" to TmdbProviderSpec(
                providerId = "337",
                title = "Novedades en Disney+",
                subtitle = "Estrenos y destacados del catálogo",
            ),
            "com.netflix.ninja" to TmdbProviderSpec(
                providerId = "8",
                title = "Novedades en Netflix",
                subtitle = "Series y películas populares",
            ),
            "com.wbd.stream" to TmdbProviderSpec(
                providerId = "1899",
                title = "Novedades en Max",
                subtitle = "Estrenos y destacados de Max",
            ),
            "com.hbo.hbonow" to TmdbProviderSpec(
                providerId = "1899",
                title = "Novedades en Max",
                subtitle = "Estrenos y destacados de Max",
            ),
            "com.apple.atve.androidtv.appletv" to TmdbProviderSpec(
                providerId = "350",
                title = "Novedades en Apple TV+",
                subtitle = "Originales y destacados",
            ),
            "com.skyshowtime.skyshowtime.google" to TmdbProviderSpec(
                providerId = "1773",
                title = "Novedades en SkyShowtime",
                subtitle = "Estrenos y populares",
            ),
        )

        private val GENRE_MAP_ES = mapOf(
            28 to "Acción",
            12 to "Aventura",
            16 to "Animación",
            35 to "Comedia",
            80 to "Crimen",
            99 to "Documental",
            18 to "Drama",
            10751 to "Familia",
            14 to "Fantasía",
            36 to "Historia",
            27 to "Terror",
            10402 to "Música",
            9648 to "Misterio",
            10749 to "Romance",
            878 to "Sci-Fi",
            53 to "Suspense",
            10752 to "Bélica",
            37 to "Western",
            10759 to "Acción",
            10762 to "Infantil",
            10765 to "Sci-Fi",
            10768 to "Política",
        )
    }
}
