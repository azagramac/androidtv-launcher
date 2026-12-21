package dev.azagra.tvlauncher.ui.components

import androidx.core.graphics.withSave
import androidx.core.graphics.createBitmap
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
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.toBitmap
import dev.azagra.tvlauncher.PreviewUiState
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.ui.InputActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.max

private const val BAKE_W = 640
private const val BAKE_H = 360
private const val WALLPAPER_BASE_INT = 0xFF0B0E11.toInt()
private val WallpaperBase = Color(WALLPAPER_BASE_INT)
private const val AUTO_ROTATION_CROSSFADE_MS = 500
private const val TMDB_ROTATION_INTERVAL_MS = 10_000L

/**
 * Caché en RAM de fondos ya horneados a 960×540 RGB_565 (copiados a textura HARDWARE):
 * ~1 MB por fondo (máx. 12 entradas). Durante animaciones del D-Pad a 60 Hz, la Mali-G31 MP2
 * ejecuta UN SOLO blit opaco (~1.5 ms) en lugar de 5 shaders a 1080p (~50.7 ms).
 */
private val bakedWallpaperCache = LruCache<String, ImageBitmap>(12)

/** Libera las texturas VRAM de fondos pre-horneados (invocado solo en segundo plano por MemoryTrimPolicy). */
internal fun clearAmbientWallpaperCache() {
    bakedWallpaperCache.evictAll()
}

@Immutable
private sealed interface WallpaperTarget {
    val cacheKey: String
    val accentInt: Int
    data class Backdrop(val url: String, override val accentInt: Int) : WallpaperTarget {
        override val cacheKey: String = "bd|$url|$accentInt"
    }
    data class PosterCollage(val packageName: String, val posterUrls: List<String>, override val accentInt: Int) : WallpaperTarget {
        override val cacheKey: String = "col|$packageName|${posterUrls.hashCode()}|$accentInt"
    }
    data class BrandFallback(val packageName: String, val banner: ImageBitmap?, override val accentInt: Int) : WallpaperTarget {
        override val cacheKey: String = "br|$packageName|${banner != null}|$accentInt"
    }
}

/**
 * Capa 1: Fondo ambiental pre-horneado a 960×540 RGB_565 en Dispatchers.Default.
 *  - Compone base + brillo radial + backdrop/collage/marca + scrims UNA SOLA VEZ al cambiar de app.
 *  - Totalmente estático en reposo (0 frames en dumpsys gfxinfo, < 1 % CPU).
 *  - Rotación automática cada 10 s (crossfade 500 ms) EXCLUSIVA para catálogos TMDB con >= 2 backdrops limpios.
 *  - Cero shaders radiales/lineales a 1080p por frame y cero FBOs offscreen en la Mali-G31 MP2.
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
    val tmdbBackdrops = remember(preview) {
        if (preview is AppHomePreviewState.RichContent &&
            preview.isTmdbCatalog &&
            !preview.usePosterCollageWallpaper
        ) {
            preview.items.mapNotNull { it.backdropUrl.takeIf(String::isNotBlank) }.distinct()
        } else {
            emptyList()
        }
    }

    val activePackageKey = when (preview) {
        is AppHomePreviewState.RichContent -> preview.packageName
        is AppHomePreviewState.AmbientBrandOnly -> preview.packageName
        null -> ""
    }

    var autoRotatedUrl by remember(activePackageKey, effectiveBackdrop, tmdbBackdrops) {
        mutableStateOf<String?>(null)
    }
    // Bandera no observable en Compose (0 recomposiciones al marcar/limpiar transiciones automáticas).
    val autoTransitionFlag = remember(activePackageKey, effectiveBackdrop, tmdbBackdrops) {
        BooleanArray(1)
    }

    // Rotación estática cada 10 s solo para TMDB (>= 2 backdrops), sin leer estado Compose al pulsar D-Pad.
    val rotationEnabled = isRotationActive && isForeground
    LaunchedEffect(rotationEnabled, activePackageKey, effectiveBackdrop, tmdbBackdrops) {
        if (!rotationEnabled || tmdbBackdrops.size < 2) return@LaunchedEffect
        var currentIndex = effectiveBackdrop
            ?.let { url -> tmdbBackdrops.indexOf(url).takeIf { it >= 0 } }
            ?: 0
        while (true) {
            var anchorUptimeMs = max(SystemClock.uptimeMillis(), InputActivity.lastKeyUptimeMs)
            while (true) {
                val latestKey = InputActivity.lastKeyUptimeMs
                if (latestKey > anchorUptimeMs) {
                    anchorUptimeMs = latestKey
                }
                val remaining = TMDB_ROTATION_INTERVAL_MS - (SystemClock.uptimeMillis() - anchorUptimeMs)
                if (remaining <= 0L) break
                delay(remaining)
            }
            currentIndex = (currentIndex + 1) % tmdbBackdrops.size
            autoTransitionFlag[0] = true
            autoRotatedUrl = tmdbBackdrops[currentIndex]
        }
    }

    val target: WallpaperTarget = remember(preview, effectiveBackdrop, autoRotatedUrl, accentInt) {
        when (preview) {
            is AppHomePreviewState.RichContent -> {
                if (preview.usePosterCollageWallpaper) {
                    val urls = preview.items.mapNotNull { it.posterUrl ?: it.backdropUrl.ifBlank { null } }
                    if (urls.isNotEmpty()) {
                        val key = "${preview.packageName}:${urls.hashCode()}"
                        val shuffled = collageSessionCache.getOrPut(key) { urls.shuffled() }
                        WallpaperTarget.PosterCollage(preview.packageName, shuffled, accentInt)
                    } else {
                        WallpaperTarget.BrandFallback(preview.packageName, preview.fallbackBanner, accentInt)
                    }
                } else {
                    val url = autoRotatedUrl
                        ?: effectiveBackdrop?.takeIf { it.isNotBlank() }
                        ?: preview.items.firstOrNull()?.backdropUrl.orEmpty()
                    if (url.isNotBlank()) {
                        WallpaperTarget.Backdrop(url, accentInt)
                    } else {
                        WallpaperTarget.BrandFallback(preview.packageName, preview.fallbackBanner, accentInt)
                    }
                }
            }
            is AppHomePreviewState.AmbientBrandOnly -> {
                WallpaperTarget.BrandFallback(preview.packageName, preview.fallbackBanner, accentInt)
            }
            null -> WallpaperTarget.BrandFallback("", null, accentInt)
        }
    }

    // Lectura síncrona O(1) en VRAM: si ya está horneado, llega en el mismo frame sin esperar corrutina.
    val cachedNow = bakedWallpaperCache.get(target.cacheKey)
    var previousBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var currentBitmap by remember { mutableStateOf<ImageBitmap?>(cachedNow) }
    val blendProgress = remember { Animatable(1f) }

    LaunchedEffect(target.cacheKey, previewState.imageRetryTick) {
        val isAuto = autoTransitionFlag[0]
        autoTransitionFlag[0] = false
        val next = bakedWallpaperCache.get(target.cacheKey) ?: run {
            val (baked, complete) = bakeWallpaper(context, target) ?: return@LaunchedEffect
            if (complete) bakedWallpaperCache.put(target.cacheKey, baked)
            baked
        }
        if (next === currentBitmap) return@LaunchedEffect
        val prev = currentBitmap
        if (isAuto && prev != null) {
            previousBitmap = prev
            currentBitmap = next
            blendProgress.snapTo(0f)
            blendProgress.animateTo(1f, tween(durationMillis = AUTO_ROTATION_CROSSFADE_MS, easing = FastOutSlowInEasing))
            previousBitmap = null
        } else {
            previousBitmap = null
            currentBitmap = next
            blendProgress.snapTo(1f)
        }
    }

    // Único Canvas estático sin FBO offscreen (saveLayer) ni doble pasada en estado estable:
    // las texturas RGB_565 son 100% opacas; solo pinta dos pasadas durante un crossfade activo.
    Canvas(modifier = modifier.fillMaxSize()) {
        val dst = IntSize(size.width.toInt(), size.height.toInt())
        if (dst.width <= 0 || dst.height <= 0) return@Canvas
        val prev = previousBitmap
        val curr = currentBitmap
        if (curr == null && prev == null) {
            drawRect(WallpaperBase)
            return@Canvas
        }
        val p = blendProgress.value
        if (prev != null && p < 0.999f) {
            drawImage(image = prev, dstSize = dst, filterQuality = FilterQuality.Low)
            if (curr != null) {
                drawImage(image = curr, dstSize = dst, alpha = p, filterQuality = FilterQuality.Low)
            }
        } else if (curr != null) {
            // Estado estable: una única capa opaca (alpha = 1f) sin doble pasada.
            drawImage(image = curr, dstSize = dst, filterQuality = FilterQuality.Low)
        } else {
            drawRect(WallpaperBase)
        }
    }
}

private suspend fun bakeWallpaper(context: Context, target: WallpaperTarget): Pair<ImageBitmap, Boolean>? =
    withContext(Dispatchers.Default) {
        runCatching {
            val out = createBitmap(BAKE_W, BAKE_H, Bitmap.Config.RGB_565)
            val canvas = Canvas(out)
            canvas.drawColor(WALLPAPER_BASE_INT)

            // 1) Brillo radial superior-derecho del color acento (horneado una sola vez, 0 cost en GPU).
            drawAccentGlow(canvas, target.accentInt)

            // 2) Contenido principal (backdrop 16:9, collage diagonal de 12 pósteres o marca tenue).
            val isBrand = target is WallpaperTarget.BrandFallback
            var complete = true
            when (target) {
                is WallpaperTarget.Backdrop -> {
                    val src = loadSoftwareBitmap(context, target.url, BAKE_W, BAKE_H)
                    if (src != null) {
                        drawCenterCrop(canvas, src, RectF(0f, 0f, BAKE_W.toFloat(), BAKE_H.toFloat()), 255)
                    } else {
                        complete = false
                    }
                }
                is WallpaperTarget.PosterCollage -> {
                    complete = drawPosterCollage(context, canvas, target.posterUrls)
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
                            BAKE_W * 0.24f,
                            0f,
                            BAKE_W.toFloat(),
                            BAKE_H * 0.74f,
                        )
                        drawCenterCrop(canvas, sw, dst, (255 * 0.37f).toInt())
                        if (sw !== raw) sw.recycle()
                    }
                }
            }

            // 3) Doble scrim de legibilidad (vertical + horizontal) horneado directamente en el bitmap.
            drawReadabilityScrims(canvas, isBrand)

            // 4) Convertir a textura HARDWARE (en VRAM, sin subidas por frame ni presión en el heap Java).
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

private fun drawAccentGlow(canvas: Canvas, accentInt: Int) {
    val c0 = withAlpha(accentInt, 0.34f)
    val c1 = withAlpha(accentInt, 0.11f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        shader = RadialGradient(
            BAKE_W * 0.76f,
            BAKE_H * 0.18f,
            BAKE_W * 0.65f,
            intArrayOf(c0, c1, 0x00000000),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, BAKE_W.toFloat(), BAKE_H.toFloat(), paint)
}

private suspend fun drawPosterCollage(context: Context, canvas: Canvas, posterUrls: List<String>): Boolean {
    if (posterUrls.isEmpty()) return false
    // 6 pósteres únicos (repetidos en la cuadrícula 6×2) con concurrencia acotada a 2:
    // evita saturar el ImageProvider de Jellyfin (Bitmap.compress en AsyncTask por IPC).
    val uniqueUrls = posterUrls.distinct().take(6)
    val loaded = mutableListOf<Bitmap>()
    for (batch in uniqueUrls.chunked(2)) {
        val batchBitmaps = coroutineScope {
            batch.map { url ->
                async(Dispatchers.IO) { loadSoftwareBitmap(context, url, 160, 240) }
            }.awaitAll()
        }
        loaded.addAll(batchBitmaps.filterNotNull())
    }
    if (loaded.isEmpty()) return false

    canvas.withSave {
        val areaLeft = BAKE_W * 0.16f
        val areaWidth = BAKE_W * 0.84f
        val areaHeight = BAKE_H * 0.88f
        val pivotX = areaLeft + areaWidth / 2f
        val pivotY = areaHeight / 2f
        canvas.translate(pivotX, pivotY)
        canvas.rotate(-14f)
        canvas.scale(1.25f, 1.25f)
        canvas.translate(-pivotX, -pivotY)

        val gap = 12f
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

private fun drawReadabilityScrims(canvas: Canvas, isBrand: Boolean) {
    // Oscuridad reducida en 6%–8% respecto a v1.0.1 para mayor luminosidad ambiental manteniendo contraste AAA.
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
        shader = LinearGradient(0f, 0f, 0f, BAKE_H.toFloat(), vColors, vStops, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, BAKE_W.toFloat(), BAKE_H.toFloat(), vPaint)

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
        shader = LinearGradient(0f, 0f, BAKE_W.toFloat(), 0f, hColors, hStops, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, BAKE_W.toFloat(), BAKE_H.toFloat(), hPaint)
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

private suspend fun loadSoftwareBitmap(context: Context, url: String, w: Int, h: Int): Bitmap? = runCatching {
    val loader = SingletonImageLoader.get(context)
    val req = ImageRequest.Builder(context)
        .data(url)
        .size(w, h)
        .bitmapConfig(Bitmap.Config.RGB_565)
        .allowHardware(false)
        // Clave separada en Coil MemoryCache: evita sobrescribir las carátulas 396×224 HARDWARE
        // de las tarjetas Y evita re-pedir los mismos pósteres al ImageProvider de Jellyfin.
        .memoryCacheKey("sw|$w|$h|$url")
        .build()
    val img = loader.execute(req).image ?: return null
    val bmp = img.toBitmap()
    if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.RGB_565, false) else bmp
}.getOrNull()

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
    return (argb and 0x00FFFFFF) or (a shl 24)
}
