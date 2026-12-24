package dev.azagra.tvlauncher.data

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import dev.azagra.tvlauncher.TvDiagLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

data class TmdbProviderSpec(
    val providerId: String,
    val title: String,
    val subtitle: String,
)

/**
 * Proveedor desacoplado de novedades de plataformas de streaming vía TMDB API (watch_region=ES, es-ES).
 * - Caché RAM prioritaria (0 ms al recorrer el dock).
 * - Peticiones TV + Movie en paralelo con timeout estricto (2.5 s) y cancelación real del socket.
 * - Cooldown negativo en RAM si falla la red (30 s) para no bloquear el D-Pad.
 * - Persistencia en disco SOLO si cambian los datos y con TTL amplio (24 h) para proteger la NAND.
 */
class TmdbCatalogRepository(context: Context) {

    private val cacheDir: File = context.applicationContext.cacheDir
    private val memoryCache = LruCache<String, List<PreviewMediaItem>>(16)
    private val lastPersistedPayload = ConcurrentHashMap<String, String>()
    private val negativeCooldownUntil = ConcurrentHashMap<String, Long>()

    fun providerFor(packageName: String): TmdbProviderSpec? = PROVIDERS[packageName]

    fun supportedPackages(): Set<String> = PROVIDERS.keys

    fun clearCache() {
        memoryCache.evictAll()
        negativeCooldownUntil.clear()
    }

    /** Limpia cooldowns de fallo tras recuperar Wi-Fi/Ethernet (p. ej. al arrancar tras reinicio). */
    fun clearNegativeCooldowns() {
        negativeCooldownUntil.clear()
    }

    /** Lectura síncrona O(1) en RAM: 0 ms de bloqueo y 0 I/O al cambiar de app en el dock. */
    fun peekMemory(packageName: String, apiKey: String): List<PreviewMediaItem>? {
        val spec = PROVIDERS[packageName] ?: return null
        val key = apiKey.trim()
        if (key.isBlank()) return null
        return memoryCache.get("${spec.providerId}|${key.hashCode()}")
    }

    /**
     * Carga inicial con datos + edad en disco (`ageMs = 0` si vino directo de red).
     */
    suspend fun loadWithAge(packageName: String, apiKey: String): Pair<List<PreviewMediaItem>, Long> = withContext(Dispatchers.IO) {
        val spec = PROVIDERS[packageName] ?: return@withContext emptyList<PreviewMediaItem>() to 0L
        val key = apiKey.trim()
        if (key.isBlank()) return@withContext emptyList<PreviewMediaItem>() to 0L

        val memKey = "${spec.providerId}|${key.hashCode()}"
        memoryCache.get(memKey)?.let { return@withContext it to 0L }

        val fromDisk = readDiskCacheWithAge(spec.providerId, packageName)
        if (fromDisk != null) {
            memoryCache.put(memKey, fromDisk.first)
            return@withContext fromDisk
        }

        val now = SystemClock.elapsedRealtime()
        val cooldown = negativeCooldownUntil[spec.providerId] ?: 0L
        if (now < cooldown) return@withContext emptyList<PreviewMediaItem>() to 0L

        val merged = fetchMergedCatalog(packageName, spec.providerId, key)
        TvDiagLog.action("tmdbLoad", "pkg=$packageName provider=${spec.providerId} count=${merged.size}")
        if (merged.isNotEmpty()) {
            negativeCooldownUntil.remove(spec.providerId)
            memoryCache.put(memKey, merged)
            writeDiskCacheIfChanged(spec.providerId, merged)
        } else {
            negativeCooldownUntil[spec.providerId] = SystemClock.elapsedRealtime() + NEGATIVE_COOLDOWN_MS
        }
        merged to 0L
    }

    suspend fun load(packageName: String, apiKey: String): List<PreviewMediaItem> =
        loadWithAge(packageName, apiKey).first

    /**
     * Refresco periódico en RAM (cada 6 h): consulta la red en segundo plano sin escribir en NAND
     * y sin expulsar la caché previa hasta tener la nueva lista lista.
     */
    suspend fun refreshMemoryOnly(packageName: String, apiKey: String): List<PreviewMediaItem>? = withContext(Dispatchers.IO) {
        val spec = PROVIDERS[packageName] ?: return@withContext null
        val key = apiKey.trim()
        if (key.isBlank()) return@withContext null

        val merged = fetchMergedCatalog(packageName, spec.providerId, key)
        if (merged.isNotEmpty()) {
            val memKey = "${spec.providerId}|${key.hashCode()}"
            negativeCooldownUntil.remove(spec.providerId)
            memoryCache.put(memKey, merged)
            merged
        } else {
            null
        }
    }

    private suspend fun fetchMergedCatalog(
        packageName: String,
        providerId: String,
        key: String,
    ): List<PreviewMediaItem> = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
        coroutineScope {
            val tvDeferred = async { fetchDiscover(packageName, providerId, key, isTv = true) }
            val movieDeferred = async { fetchDiscover(packageName, providerId, key, isTv = false) }
            val tvItems = tvDeferred.await()
            val movieItems = movieDeferred.await()

            val seenTitles = HashSet<String>()
            val out = ArrayList<PreviewMediaItem>(MAX_ITEMS)
            val maxLen = maxOf(tvItems.size, movieItems.size)
            for (i in 0 until maxLen) {
                if (i < tvItems.size && out.size < MAX_ITEMS && seenTitles.add(tvItems[i].title.lowercase())) {
                    out += tvItems[i]
                }
                if (i < movieItems.size && out.size < MAX_ITEMS && seenTitles.add(movieItems[i].title.lowercase())) {
                    out += movieItems[i]
                }
            }
            out
        }
    }.orEmpty()

    private suspend fun fetchDiscover(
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

        val body = httpGetCancellable(url, if (isBearer) apiKey else null) ?: return emptyList()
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
                backdropUrl = "https://image.tmdb.org/t/p/w780$backdropPath",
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

    private suspend fun httpGetCancellable(urlStr: String, bearerToken: String?): String? =
        suspendCancellableCoroutine { cont ->
            val conn = runCatching {
                (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/json")
                    if (bearerToken != null) {
                        setRequestProperty("Authorization", "Bearer $bearerToken")
                    }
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
                        TvDiagLog.action("tmdbHttp", "code=${conn.responseCode}")
                        null
                    }
                } finally {
                    conn.disconnect()
                }
            }.onFailure { err ->
                if (cont.isActive) {
                    TvDiagLog.action("tmdbError", "${err.javaClass.simpleName}:${err.message}")
                }
            }.getOrNull()

            if (cont.isActive) cont.resume(body)
        }

    private fun cacheFile(providerId: String): File = File(cacheDir, "tmdb_provider_${providerId}_cache.json")

    private fun readDiskCacheWithAge(providerId: String, packageName: String): Pair<List<PreviewMediaItem>, Long>? = runCatching {
        val f = cacheFile(providerId)
        if (!f.exists()) return null
        val root = JSONObject(f.readText())
        val ts = root.optLong("ts", 0L)
        val ageMs = (System.currentTimeMillis() - ts).coerceAtLeast(0L)
        if (ageMs > CACHE_TTL_MS) return null
        val arr = root.optJSONArray("items") ?: return null
        lastPersistedPayload[providerId] = arr.toString()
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
        out.takeIf { it.isNotEmpty() }?.let { it to ageMs }
    }.getOrNull()

    /** Escribe en NAND únicamente si el catálogo ha cambiado respecto al archivo persistido. */
    private fun writeDiskCacheIfChanged(providerId: String, items: List<PreviewMediaItem>) {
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
            val serializedItems = arr.toString()
            if (lastPersistedPayload[providerId] == serializedItems) return
            val root = JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("items", arr)
            cacheFile(providerId).writeText(root.toString())
            lastPersistedPayload[providerId] = serializedItems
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
        private const val TMDB_W780_PREFIX = "https://image.tmdb.org/t/p/w780"
        private const val TMDB_W1280_PREFIX = "https://image.tmdb.org/t/p/w1280"
        private const val TMDB_ORIGINAL_PREFIX = "https://image.tmdb.org/t/p/original"

        /**
         * Mejora exclusivamente la URL de fondo TMDB sin tocar la resolución de las tarjetas del carrusel:
         *  - Hasta QHD (1440p): `w1280`
         *  - Superficie UHD 4K (2160p): `original`
         */
        fun resolveWallpaperUrl(url: String, preferOriginal: Boolean): String {
            if (!url.startsWith(TMDB_W780_PREFIX)) return url
            val targetPrefix = if (preferOriginal) TMDB_ORIGINAL_PREFIX else TMDB_W1280_PREFIX
            return targetPrefix + url.removePrefix(TMDB_W780_PREFIX)
        }
        private const val WATCH_REGION = "ES"
        private const val LANGUAGE = "es-ES"
        private const val MAX_ITEMS = 12
        private const val CONNECT_TIMEOUT_MS = 1_800
        private const val READ_TIMEOUT_MS = 2_200
        private const val REQUEST_TIMEOUT_MS = 2_600L
        private const val NEGATIVE_COOLDOWN_MS = 30_000L
        private const val CACHE_TTL_MS = 24 * 60 * 60 * 1000L // 24 h (protección NAND)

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
