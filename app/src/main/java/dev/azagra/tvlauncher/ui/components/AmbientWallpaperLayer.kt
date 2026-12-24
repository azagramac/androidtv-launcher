package dev.azagra.tvlauncher.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.toBitmap
import dev.azagra.tvlauncher.PreviewUiState
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.TmdbCatalogRepository
import dev.azagra.tvlauncher.ui.InputActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val WALLPAPER_BASE_INT = 0xFF0B0E11.toInt()
private val WallpaperBase = Color(WALLPAPER_BASE_INT)
private const val AUTO_ROTATION_CROSSFADE_MS = 1_200
private const val TMDB_ROTATION_INTERVAL_MS = 10_000L
private const val PRELOAD_LEAD_DELAY_MS = 3_000L
private const val WALLPAPER_CACHE_BUDGET_BYTES = 24 * 1024 * 1024 // 24 MiB de presupuesto de bitmaps en RAM (6 fondos 720p / 3 fondos 1080p)

@Immutable
internal data class WallpaperRenderProfile(
    val bakeW: Int,
    val bakeH: Int,
    val preferOriginalTmdb: Boolean,
    val tier: String,
)

/**
 * Selecciona la resolución de horneado según la superficie real de renderizado (no el panel físico):
 *  - HD (720p), Full HD (1080p) y QHD (1440p) -> 1280×720 (`w1280`)
 *  - UHD 4K (2160p+) -> 1920×1080 (`original`)
 * Respeta la relación de aspecto real de la ventana para evitar deformaciones.
 */
internal fun resolveWallpaperProfile(surfaceWidthPx: Int, surfaceHeightPx: Int): WallpaperRenderProfile {
    val w = if (surfaceWidthPx > 0) surfaceWidthPx else 1920
    val h = if (surfaceHeightPx > 0) surfaceHeightPx else 1080
    val isReal4k = min(w, h) >= 2160
    val targetShort = if (isReal4k) 1080 else 720
    val aspect = w.toFloat() / h.toFloat()
    val bakeH = targetShort
    val bakeW = (targetShort * aspect).roundToInt().coerceIn(targetShort, if (isReal4k) 2560 else 1920)
    return WallpaperRenderProfile(
        bakeW = bakeW,
        bakeH = bakeH,
        preferOriginalTmdb = isReal4k,
        tier = if (isReal4k) "4k-1080" else "hd-720",
    )
}

/**
 * Caché LRU en RAM acotada por bytes reales de píxeles (`24 MiB`, cero caché en disco/NAND):
 *  - ~3,52 MiB por fondo `1280×720 ARGB_8888` (~6 fondos simultáneos)
 *  - ~7,91 MiB por fondo `1920×1080 ARGB_8888` (~3 fondos simultáneos)
 */
private val bakedWallpaperCache = object : LruCache<String, ImageBitmap>(WALLPAPER_CACHE_BUDGET_BYTES) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        (value.width * value.height * 4).coerceAtLeast(1)
}

/** Libera las texturas de fondos pre-horneados (invocado solo en segundo plano por MemoryTrimPolicy). */
internal fun clearAmbientWallpaperCache() {
    bakedWallpaperCache.evictAll()
}

@Immutable
private sealed interface WallpaperTarget {
    val cacheKey: String
    val accentInt: Int
    val profile: WallpaperRenderProfile

    data class Backdrop(
        val url: String,
        override val accentInt: Int,
        override val profile: WallpaperRenderProfile,
    ) : WallpaperTarget {
        override val cacheKey: String =
            "bd|$url|${profile.tier}|${profile.bakeW}x${profile.bakeH}|$accentInt"
    }

    data class PosterCollage(
        val packageName: String,
        val posterUrls: List<String>,
        override val accentInt: Int,
        override val profile: WallpaperRenderProfile,
    ) : WallpaperTarget {
        override val cacheKey: String =
            "col|$packageName|${posterUrls.hashCode()}|${profile.tier}|${profile.bakeW}x${profile.bakeH}|$accentInt"
    }

    data class BrandFallback(
        val packageName: String,
        val banner: ImageBitmap?,
        override val accentInt: Int,
        override val profile: WallpaperRenderProfile,
    ) : WallpaperTarget {
        override val cacheKey: String =
            "br|$packageName|${banner != null}|${profile.tier}|${profile.bakeW}x${profile.bakeH}|$accentInt"
    }
}

/**
 * Capa 1: Fondo ambiental de alta calidad con resolución adaptativa (`1280×720` hasta QHD, `1920×1080` en 4K)
 * horneado en `ARGB_8888` (cero banding) y gestionado con doble búfer (`currentBitmap`, `nextBitmap`):
 *  - Totalmente estático en reposo (0 frames en dumpsys gfxinfo, sin actividad sostenida de CPU).
 *  - Navegación manual (D-Pad): cambio inmediato sin crossfade ni colas de transición.
 *  - Rotación automática TMDB (cada 10 s, >= 2 fondos): precarga anticipada del siguiente fondo y
 *    crossfade puro de opacidad de 1200 ms (`FastOutSlowInEasing`), cancelado al pasar a segundo plano.
 */
@Composable
fun AmbientWallpaperLayer(
    previewStateFlow: StateFlow<PreviewUiState>,
    accentColorFlow: StateFlow<Int>,
    isForegroundFlow: StateFlow<Boolean>,
    modifier: Modifier = Modifier,
    isRotationActive: Boolean = true,
) {
    val context = LocalContext.current
    val containerSize = LocalWindowInfo.current.containerSize
    val profile = remember(containerSize.width, containerSize.height) {
        resolveWallpaperProfile(containerSize.width, containerSize.height)
    }

    val previewState by previewStateFlow.collectAsStateWithLifecycle()
    val accentInt by accentColorFlow.collectAsStateWithLifecycle()
    val isForeground by isForegroundFlow.collectAsStateWithLifecycle()

    val preview = previewState.preview
    val focusedBackdropUrl = previewState.focusedBackdrop

    // Caché por sesión del orden aleatorio del collage (evita re-mezclar al volver a Jellyfin).
    val collageSessionCache = remember { HashMap<String, List<String>>() }

    val effectiveBackdrop = if (preview is AppHomePreviewState.RichContent && !preview.usePosterCollageWallpaper) {
        focusedBackdropUrl
    } else {
        null
    }

    // Backdrops limpios elegibles para rotación automática (EXCLUSIVO para catálogos TMDB con >= 2 fondos).
    val tmdbBackdrops = remember(preview, profile.preferOriginalTmdb) {
        if (preview is AppHomePreviewState.RichContent &&
            preview.isTmdbCatalog &&
            !preview.usePosterCollageWallpaper
        ) {
            preview.items
                .mapNotNull { it.backdropUrl.takeIf(String::isNotBlank) }
                .distinct()
                .map { TmdbCatalogRepository.resolveWallpaperUrl(it, profile.preferOriginalTmdb) }
        } else {
            emptyList()
        }
    }

    val activePackageKey = when (preview) {
        is AppHomePreviewState.RichContent -> preview.packageName
        is AppHomePreviewState.AmbientBrandOnly -> preview.packageName
        null -> ""
    }

    val primaryTarget: WallpaperTarget = remember(preview, effectiveBackdrop, accentInt, profile) {
        when (preview) {
            is AppHomePreviewState.RichContent -> {
                if (preview.usePosterCollageWallpaper) {
                    val urls = preview.items.mapNotNull { it.posterUrl ?: it.backdropUrl.ifBlank { null } }
                    if (urls.isNotEmpty()) {
                        val key = "${preview.packageName}:${urls.hashCode()}"
                        val shuffled = collageSessionCache.getOrPut(key) { urls.shuffled() }
                        WallpaperTarget.PosterCollage(preview.packageName, shuffled, accentInt, profile)
                    } else {
                        WallpaperTarget.BrandFallback(preview.packageName, preview.fallbackBanner, accentInt, profile)
                    }
                } else {
                    val rawUrl = effectiveBackdrop?.takeIf { it.isNotBlank() }
                        ?: preview.items.firstOrNull()?.backdropUrl.orEmpty()
                    if (rawUrl.isNotBlank()) {
                        val resolved = if (preview.isTmdbCatalog) {
                            TmdbCatalogRepository.resolveWallpaperUrl(rawUrl, profile.preferOriginalTmdb)
                        } else {
                            rawUrl
                        }
                        WallpaperTarget.Backdrop(resolved, accentInt, profile)
                    } else {
                        WallpaperTarget.BrandFallback(preview.packageName, preview.fallbackBanner, accentInt, profile)
                    }
                }
            }
            is AppHomePreviewState.AmbientBrandOnly -> {
                WallpaperTarget.BrandFallback(preview.packageName, preview.fallbackBanner, accentInt, profile)
            }
            null -> WallpaperTarget.BrandFallback("", null, accentInt, profile)
        }
    }

    // Doble búfer explícito: holder.baseBitmap (visible) + nextBitmap (solo activo durante el crossfade de 1200 ms).
    // Usar un holder plano evita mutar MutableState durante la composición: en hits de caché por D-Pad
    // se dibuja síncronamente en el mismo frame con 0 recomposiciones extra y 0 coroutines lanzadas.
    val cachedNow = bakedWallpaperCache.get(primaryTarget.cacheKey)
    val drawHolder = remember {
        object {
            var targetKey: String = ""
            var baseBitmap: ImageBitmap? = null
        }
    }
    var asyncRevision by remember { mutableIntStateOf(0) }
    var nextBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    val crossfadeAlpha = remember { Animatable(0f) }

    val targetChanged = primaryTarget.cacheKey != drawHolder.targetKey
    if (cachedNow != null && targetChanged) {
        drawHolder.targetKey = primaryTarget.cacheKey
        drawHolder.baseBitmap = cachedNow
    }

    // 1) Navegación manual / cambio de foco o perfil: solo actúa en cache-miss o si cambió el foco con crossfade activo.
    val cancelActiveCrossfade = targetChanged && nextBitmap != null
    if (cachedNow == null || cancelActiveCrossfade) {
        LaunchedEffect(primaryTarget.cacheKey, previewState.imageRetryTick) {
            if (nextBitmap != null) {
                nextBitmap = null
                crossfadeAlpha.snapTo(0f)
            }
            if (cachedNow == null) {
                val ready = getOrBakeWallpaper(context, primaryTarget) ?: return@LaunchedEffect
                drawHolder.targetKey = primaryTarget.cacheKey
                if (ready !== drawHolder.baseBitmap) {
                    drawHolder.baseBitmap = ready
                    asyncRevision++
                }
            }
        }
    }

    // 2) Rotación automática TMDB (cada 10 s): precarga anticipada del siguiente fondo y crossfade 1200 ms.
    // Solo se crea el LaunchedEffect cuando la app activa tiene catálogo TMDB con >= 2 fondos.
    val rotationEnabled = isRotationActive && isForeground && tmdbBackdrops.size >= 2
    if (rotationEnabled) {
        LaunchedEffect(activePackageKey, primaryTarget.cacheKey, tmdbBackdrops, accentInt, profile) {
            val initialUrl = (primaryTarget as? WallpaperTarget.Backdrop)?.url
            var currentIndex = initialUrl
                ?.let { url -> tmdbBackdrops.indexOf(url).takeIf { it >= 0 } }
                ?: 0

            while (true) {
                val nextIndex = (currentIndex + 1) % tmdbBackdrops.size
                val nextTarget = WallpaperTarget.Backdrop(tmdbBackdrops[nextIndex], accentInt, profile)
                var preloadedNext: ImageBitmap? = bakedWallpaperCache.get(nextTarget.cacheKey)

                var anchorUptimeMs = max(SystemClock.uptimeMillis(), InputActivity.lastKeyUptimeMs)
                while (true) {
                    val latestKey = InputActivity.lastKeyUptimeMs
                    if (latestKey > anchorUptimeMs) {
                        anchorUptimeMs = latestKey
                    }
                    val elapsed = SystemClock.uptimeMillis() - anchorUptimeMs
                    val remaining = TMDB_ROTATION_INTERVAL_MS - elapsed
                    if (remaining <= 0L) break

                    // Precarga anticipada en segundo plano cuando ya llevamos >= 3 s sin pulsar el D-Pad.
                    if (preloadedNext == null && elapsed >= PRELOAD_LEAD_DELAY_MS) {
                        preloadedNext = getOrBakeWallpaper(context, nextTarget)
                    } else {
                        val waitMs = if (preloadedNext == null) {
                            min(remaining, (PRELOAD_LEAD_DELAY_MS - elapsed).coerceAtLeast(100L))
                        } else {
                            remaining
                        }
                        delay(waitMs)
                    }
                }

                // No iniciar transición hasta que el siguiente bitmap esté completamente preparado.
                val prepared = preloadedNext ?: getOrBakeWallpaper(context, nextTarget)
                if (prepared != null && prepared !== drawHolder.baseBitmap) {
                    nextBitmap = prepared
                    crossfadeAlpha.snapTo(0f)
                    crossfadeAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = AUTO_ROTATION_CROSSFADE_MS,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                    drawHolder.baseBitmap = prepared
                    nextBitmap = null
                    crossfadeAlpha.snapTo(0f)
                    asyncRevision++
                    currentIndex = nextIndex
                } else {
                    // Si la imagen falló (red caída), mantenemos el fondo actual y avanzamos al siguiente ciclo.
                    currentIndex = nextIndex
                }
            }
        }
    }

    // Único Canvas sin FBO offscreen (saveLayer): 1 pasada opaca en reposo/D-Pad, 2 pasadas solo en crossfade automático.
    // FilterQuality.Low = bilineal hardware puro en Mali-G31 (idéntico visualmente en magnificación 720p->1080p
    // sin coste de generación ni VRAM extra de mipmaps de FilterQuality.Medium).
    val activeBase = drawHolder.baseBitmap
    val activeNext = if (targetChanged) null else nextBitmap
    val revision = asyncRevision
    Canvas(modifier = modifier.fillMaxSize()) {
        // Lectura explícita de revision para invalidar solo cuando termina una carga asíncrona.
        @Suppress("UNUSED_EXPRESSION")
        revision
        val dst = IntSize(size.width.toInt(), size.height.toInt())
        if (dst.width <= 0 || dst.height <= 0) return@Canvas
        val curr = activeBase
        val next = activeNext
        if (curr == null && next == null) {
            drawRect(WallpaperBase)
            return@Canvas
        }
        val a = crossfadeAlpha.value
        if (curr != null) {
            drawImage(image = curr, dstSize = dst, filterQuality = FilterQuality.Low)
        }
        if (next != null && a > 0.001f) {
            drawImage(image = next, dstSize = dst, alpha = a, filterQuality = FilterQuality.Low)
        }
    }
}

private suspend fun getOrBakeWallpaper(context: Context, target: WallpaperTarget): ImageBitmap? {
    bakedWallpaperCache.get(target.cacheKey)?.let { return it }
    val (baked, complete) = bakeWallpaper(context, target) ?: return null
    if (complete) {
        bakedWallpaperCache.put(target.cacheKey, baked)
    }
    return baked
}

private suspend fun bakeWallpaper(context: Context, target: WallpaperTarget): Pair<ImageBitmap, Boolean>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val w = target.profile.bakeW
            val h = target.profile.bakeH
            val out = createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(WALLPAPER_BASE_INT)

            // 1) Brillo radial superior-derecho del color acento (horneado una sola vez, 0 cost en GPU).
            drawAccentGlow(canvas, w, h, target.accentInt)

            // 2) Contenido principal (backdrop HD/4K, collage diagonal o marca tenue).
            val isBrand = target is WallpaperTarget.BrandFallback
            var complete = true
            when (target) {
                is WallpaperTarget.Backdrop -> {
                    val src = loadSoftwareBitmap(context, target.url, w, h, Bitmap.Config.ARGB_8888)
                    if (src != null) {
                        drawCenterCrop(canvas, src, RectF(0f, 0f, w.toFloat(), h.toFloat()), 255)
                    } else {
                        complete = false
                    }
                }
                is WallpaperTarget.PosterCollage -> {
                    complete = drawPosterCollage(context, canvas, w, h, target.posterUrls)
                }
                is WallpaperTarget.BrandFallback -> {
                    target.banner?.let { img ->
                        val raw = img.asAndroidBitmap()
                        val sw = if (raw.config == Bitmap.Config.HARDWARE) {
                            raw.copy(Bitmap.Config.ARGB_8888, false)
                        } else {
                            raw
                        }
                        val dst = RectF(
                            w * 0.24f,
                            0f,
                            w.toFloat(),
                            h * 0.74f,
                        )
                        drawCenterCrop(canvas, sw, dst, (255 * 0.37f).toInt())
                        if (sw !== raw) sw.recycle()
                    }
                }
            }

            // 3) Doble scrim de legibilidad (vertical + horizontal) horneado en ARGB_8888 (sin banding).
            drawReadabilityScrims(canvas, w, h, isBrand)

            // 4) Marcar opaco y subir a textura HARDWARE (evita duplicar 65 MB en texture cache de HWUI).
            out.setHasAlpha(false)
            val hw = runCatching { out.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
            val bmp = if (hw != null) {
                out.recycle()
                hw.asImageBitmap()
            } else {
                out.asImageBitmap()
            }
            bmp to complete
        }.getOrNull()
    }

private fun drawAccentGlow(canvas: Canvas, w: Int, h: Int, accentInt: Int) {
    val c0 = withAlpha(accentInt, 0.34f)
    val c1 = withAlpha(accentInt, 0.11f)
    val paint = Paint(Paint.DITHER_FLAG).apply {
        shader = RadialGradient(
            w * 0.76f,
            h * 0.18f,
            w * 0.65f,
            intArrayOf(c0, c1, 0x00000000),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
}

private suspend fun drawPosterCollage(
    context: Context,
    canvas: Canvas,
    w: Int,
    h: Int,
    posterUrls: List<String>,
): Boolean {
    if (posterUrls.isEmpty()) return false
    // 6 pósteres únicos (repetidos en la cuadrícula 6×2) con concurrencia acotada a 2.
    val uniqueUrls = posterUrls.distinct().take(6)
    val posterW = (w / 5).coerceIn(180, 320)
    val posterH = (posterW * 1.5f).roundToInt()
    val loaded = mutableListOf<Bitmap>()
    for (batch in uniqueUrls.chunked(2)) {
        val batchBitmaps = coroutineScope {
            batch.map { url ->
                async(Dispatchers.IO) { loadSoftwareBitmap(context, url, posterW, posterH, Bitmap.Config.ARGB_8888) }
            }.awaitAll()
        }
        loaded.addAll(batchBitmaps.filterNotNull())
    }
    if (loaded.isEmpty()) return false

    canvas.withSave {
        val areaLeft = w * 0.16f
        val areaWidth = w * 0.84f
        val areaHeight = h * 0.88f
        val pivotX = areaLeft + areaWidth / 2f
        val pivotY = areaHeight / 2f
        canvas.translate(pivotX, pivotY)
        canvas.rotate(-14f)
        canvas.scale(1.25f, 1.25f)
        canvas.translate(-pivotX, -pivotY)

        val gap = w * 0.018f
        val cols = 6
        val rows = 2
        val tileW = (areaWidth - gap * (cols - 1)) / cols
        val tileH = tileW * 1.5f
        val alphaInt = (255 * 0.31f).toInt()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val bmp = loaded[(r * cols + c) % loaded.size]
                val x = areaLeft + c * (tileW + gap)
                val y = r * (tileH + gap)
                drawCenterCrop(canvas, bmp, RectF(x, y, x + tileW, y + tileH), alphaInt)
            }
        }
    }
    return true
}

private fun drawReadabilityScrims(canvas: Canvas, w: Int, h: Int, isBrand: Boolean) {
    val vColors = if (isBrand) {
        intArrayOf(
            withAlpha(WALLPAPER_BASE_INT, 0.63f),
            withAlpha(WALLPAPER_BASE_INT, 0.14f),
            withAlpha(WALLPAPER_BASE_INT, 0.65f),
            withAlpha(WALLPAPER_BASE_INT, 0.89f),
            withAlpha(WALLPAPER_BASE_INT, 0.94f),
        )
    } else {
        intArrayOf(
            withAlpha(WALLPAPER_BASE_INT, 0.65f),
            withAlpha(WALLPAPER_BASE_INT, 0.22f),
            withAlpha(WALLPAPER_BASE_INT, 0.73f),
            withAlpha(WALLPAPER_BASE_INT, 0.88f),
            withAlpha(WALLPAPER_BASE_INT, 0.92f),
        )
    }
    val vStops = if (isBrand) {
        floatArrayOf(0f, 0.24f, 0.55f, 0.74f, 1f)
    } else {
        floatArrayOf(0f, 0.28f, 0.54f, 0.74f, 1f)
    }
    val vPaint = Paint(Paint.DITHER_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, h.toFloat(), vColors, vStops, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vPaint)

    val hColors = if (isBrand) {
        intArrayOf(
            withAlpha(WALLPAPER_BASE_INT, 0.93f),
            withAlpha(WALLPAPER_BASE_INT, 0.90f),
            withAlpha(WALLPAPER_BASE_INT, 0.54f),
            0x00000000,
            0x00000000,
        )
    } else {
        intArrayOf(
            withAlpha(WALLPAPER_BASE_INT, 0.78f),
            withAlpha(WALLPAPER_BASE_INT, 0.44f),
            0x00000000,
            0x00000000,
        )
    }
    val hStops = if (isBrand) {
        floatArrayOf(0f, 0.24f, 0.48f, 0.78f, 1f)
    } else {
        floatArrayOf(0f, 0.42f, 0.76f, 1f)
    }
    val hPaint = Paint(Paint.DITHER_FLAG).apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), 0f, hColors, hStops, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), hPaint)
}

private fun drawCenterCrop(canvas: Canvas, src: Bitmap, dst: RectF, alpha: Int) {
    if (src.width <= 0 || src.height <= 0) return
    val scale = max(dst.width() / src.width, dst.height() / src.height)
    val cropW = (dst.width() / scale).toInt().coerceIn(1, src.width)
    val cropH = (dst.height() / scale).toInt().coerceIn(1, src.height)
    val left = (src.width - cropW) / 2
    val top = (src.height - cropH) / 2
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
        this.alpha = alpha
    }
    canvas.drawBitmap(src, Rect(left, top, left + cropW, top + cropH), dst, paint)
}

private suspend fun loadSoftwareBitmap(
    context: Context,
    url: String,
    w: Int,
    h: Int,
    config: Bitmap.Config,
): Bitmap? = runCatching {
    val loader = SingletonImageLoader.get(context)
    val req = ImageRequest.Builder(context)
        .data(url)
        .size(w, h)
        .bitmapConfig(config)
        .allowHardware(false)
        // Sin duplicar el bitmap crudo en Coil MemoryCache: el resultado ya horneado vive en bakedWallpaperCache.
        .memoryCachePolicy(CachePolicy.DISABLED)
        .build()
    val img = loader.execute(req).image ?: return null
    val bmp = img.toBitmap()
    if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(config, false) else bmp
}.getOrNull()

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
    return (argb and 0x00FFFFFF) or (a shl 24)
}
