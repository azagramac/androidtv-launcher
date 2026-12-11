package dev.azagra.tvlauncher.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import dev.azagra.tvlauncher.PreviewUiState
import dev.azagra.tvlauncher.data.AppHomePreviewState
import kotlinx.coroutines.flow.StateFlow

private val WallpaperBase = Color(0xFF0B0E11)

@Immutable
private sealed interface WallpaperTarget {
    data class Backdrop(val url: String) : WallpaperTarget
    data class PosterCollage(val packageName: String, val posterUrls: List<String>) : WallpaperTarget
    data class BrandFallback(val packageName: String, val banner: ImageBitmap?) : WallpaperTarget
}

/**
 * Capa 1: Fondo ambiental dinámico optimizado para 60 FPS (< 16.67 ms) en Mali-G31 MP2:
 *  - SIN Crossfade a pantalla completa (evita doble FBO saveLayer offscreen de 35-45 ms/frame).
 *  - SIN graphicsLayer { alpha < 1f } en contenedores padre (evita FBO offscreen en el collage de 12 pósteres).
 *  - Un único overlay de scrims precalculado en drawWithCache (cero asignaciones de Brush por frame).
 *  - Colección aislada de StateFlow: cambiar de app NO recompone TvLauncherRoot ni AppDock.
 */
@Composable
fun AmbientWallpaperLayer(
    previewStateFlow: StateFlow<PreviewUiState>,
    accentColorFlow: StateFlow<Int>,
    modifier: Modifier = Modifier,
) {
    val previewState by previewStateFlow.collectAsStateWithLifecycle()
    val accentInt by accentColorFlow.collectAsStateWithLifecycle()
    val accentColor = remember(accentInt) { Color(accentInt) }

    val preview = previewState.preview
    val focusedBackdropUrl = previewState.focusedBackdrop

    // Caché por sesión del orden aleatorio del collage (evita re-mezclar al volver a Jellyfin).
    val collageSessionCache = remember { HashMap<String, List<String>>() }

    val effectiveBackdrop = if (preview is AppHomePreviewState.RichContent && !preview.usePosterCollageWallpaper) {
        focusedBackdropUrl
    } else {
        null
    }

    val target: WallpaperTarget = remember(preview, effectiveBackdrop) {
        when (preview) {
            is AppHomePreviewState.RichContent -> {
                if (preview.usePosterCollageWallpaper) {
                    val urls = preview.items.mapNotNull { it.posterUrl ?: it.backdropUrl.ifBlank { null } }
                    if (urls.isNotEmpty()) {
                        val cacheKey = "${preview.packageName}:${urls.size}"
                        val shuffled = collageSessionCache.getOrPut(cacheKey) { urls.shuffled() }
                        WallpaperTarget.PosterCollage(preview.packageName, shuffled)
                    } else {
                        WallpaperTarget.BrandFallback(preview.packageName, null)
                    }
                } else {
                    val url = effectiveBackdrop?.takeIf { it.isNotBlank() }
                        ?: preview.items.firstOrNull()?.backdropUrl.orEmpty()
                    if (url.isNotBlank()) {
                        WallpaperTarget.Backdrop(url)
                    } else {
                        WallpaperTarget.BrandFallback(preview.packageName, null)
                    }
                }
            }
            is AppHomePreviewState.AmbientBrandOnly -> {
                WallpaperTarget.BrandFallback(preview.packageName, preview.fallbackBanner)
            }
            null -> WallpaperTarget.BrandFallback("", null)
        }
    }

    val isBrandFallback = target is WallpaperTarget.BrandFallback

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(WallpaperBase)
            .drawWithCache {
                val accentGlow = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.28f),
                        accentColor.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.76f, size.height * 0.18f),
                    radius = size.width * 0.65f,
                )
                onDrawBehind {
                    drawRect(accentGlow)
                }
            },
    ) {
        // Una sola capa de contenido activa a la vez: cero FBOs dobles en Mali-G31.
        when (target) {
            is WallpaperTarget.Backdrop -> FullScreenBackdrop(target.url)
            is WallpaperTarget.PosterCollage -> DiagonalPosterCollage(target.posterUrls)
            is WallpaperTarget.BrandFallback -> AmbientBrandWallpaper(target.banner)
        }

        // Único overlay de scrims precalculado en drawWithCache para proteger TopBar, textos, carrusel y dock.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val vScrim = if (isBrandFallback) {
                        Brush.verticalGradient(
                            0.0f to WallpaperBase.copy(alpha = 0.70f),
                            0.24f to WallpaperBase.copy(alpha = 0.20f),
                            0.55f to WallpaperBase.copy(alpha = 0.72f),
                            0.74f to WallpaperBase.copy(alpha = 0.96f),
                            1.0f to WallpaperBase,
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to WallpaperBase.copy(alpha = 0.72f),
                            0.28f to WallpaperBase.copy(alpha = 0.30f),
                            0.54f to WallpaperBase.copy(alpha = 0.80f),
                            0.74f to WallpaperBase.copy(alpha = 0.95f),
                            1.0f to WallpaperBase.copy(alpha = 0.98f),
                        )
                    }
                    val hScrim = if (isBrandFallback) {
                        Brush.horizontalGradient(
                            0.0f to WallpaperBase,
                            0.24f to WallpaperBase,
                            0.48f to WallpaperBase.copy(alpha = 0.62f),
                            0.78f to Color.Transparent,
                            1.0f to Color.Transparent,
                        )
                    } else {
                        Brush.horizontalGradient(
                            0.0f to WallpaperBase.copy(alpha = 0.86f),
                            0.42f to WallpaperBase.copy(alpha = 0.52f),
                            0.76f to Color.Transparent,
                            1.0f to Color.Transparent,
                        )
                    }
                    onDrawBehind {
                        drawRect(vScrim)
                        drawRect(hScrim)
                    }
                },
        )
    }
}

@Composable
private fun FullScreenBackdrop(url: String) {
    val context = LocalContext.current
    val request = remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .size(780, 440)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun DiagonalPosterCollage(posterUrls: List<String>) {
    val context = LocalContext.current
    val tiles = remember(posterUrls) {
        if (posterUrls.isEmpty()) emptyList()
        else List(12) { idx -> posterUrls[idx % posterUrls.size] }
    }
    // Transformación 2D pura (alpha = 1f en el contenedor padre => CERO FBO offscreen).
    // El alpha tenue (0.22f) se aplica directamente en el shader de cada textura AsyncImage.
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.84f)
                .fillMaxHeight(0.88f)
                .graphicsLayer {
                    rotationZ = -14f
                    scaleX = 1.25f
                    scaleY = 1.25f
                },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (row in 0 until 2) {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (col in 0 until 6) {
                        val url = tiles.getOrNull(row * 6 + col)
                        val req = remember(url) {
                            ImageRequest.Builder(context)
                                .data(url)
                                .bitmapConfig(Bitmap.Config.RGB_565)
                                .allowHardware(true)
                                .size(160, 240)
                                .build()
                        }
                        AsyncImage(
                            model = req,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.22f,
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(2f / 3f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Fallback ambiental de marca sin recuadro ni botón "Abrir aplicación":
 * sitúa el arte oficial de la app de forma tenue arriba a la derecha (alpha directo, sin FBO offscreen).
 */
@Composable
private fun AmbientBrandWallpaper(banner: ImageBitmap?) {
    if (banner == null) return
    Box(Modifier.fillMaxSize()) {
        Image(
            bitmap = banner,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.30f,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.76f)
                .fillMaxHeight(0.74f),
        )
    }
}
