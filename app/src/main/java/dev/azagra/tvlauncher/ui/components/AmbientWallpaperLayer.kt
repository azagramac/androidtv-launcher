package dev.azagra.tvlauncher.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import dev.azagra.tvlauncher.data.AppHomePreviewState

private val WallpaperBase = Color(0xFF0B0E11)

@Immutable
private sealed interface WallpaperTarget {
    data class Backdrop(val url: String) : WallpaperTarget
    data class PosterCollage(val packageName: String, val posterUrls: List<String>) : WallpaperTarget
    data class BrandFallback(val packageName: String, val banner: ImageBitmap?) : WallpaperTarget
}

/**
 * Capa 1: Fondo ambiental dinámico a pantalla completa optimizado para Mali-G31 (cero blur en tiempo real).
 * Soporta backdrop 16:9 con doble scrim de legibilidad, collage diagonal de pósteres (Jellyfin)
 * y fallback de marca con resplandor radial del color dominante.
 */
@Composable
fun AmbientWallpaperLayer(
    preview: AppHomePreviewState?,
    focusedBackdropUrl: String?,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val ambientAccent = animateColorAsState(
        targetValue = accentColor,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "wallpaperAmbientAccent",
    )

    // Caché por sesión del orden aleatorio del collage (evita re-mezclar o parpadear al mover el foco).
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(WallpaperBase)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(ambientAccent.value.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.78f, size.height * 0.14f),
                        radius = size.width * 0.78f,
                    ),
                )
            },
    ) {
        Crossfade(
            targetState = target,
            animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
            label = "ambientWallpaperCrossfade",
        ) { current ->
            when (current) {
                is WallpaperTarget.Backdrop -> FullScreenBackdrop(current.url)
                is WallpaperTarget.PosterCollage -> DiagonalPosterCollage(current.posterUrls)
                is WallpaperTarget.BrandFallback -> BrandAmbientWallpaper(current.banner)
            }
        }
    }
}

@Composable
private fun FullScreenBackdrop(url: String) {
    val context = LocalContext.current
    val request = remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(false)
            .size(960, 540)
            .build()
    }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Scrim vertical: 75% arriba (TopBar), 35% tercio medio derecho, 94% mitad inferior (carrusel + dock).
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to WallpaperBase.copy(alpha = 0.75f),
                        0.26f to WallpaperBase.copy(alpha = 0.35f),
                        0.52f to WallpaperBase.copy(alpha = 0.78f),
                        0.72f to WallpaperBase.copy(alpha = 0.94f),
                        1.0f to WallpaperBase.copy(alpha = 0.97f),
                    ),
                ),
        )
        // Scrim lateral izquierdo (85%) para contraste WCAG AAA bajo los títulos blancos.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to WallpaperBase.copy(alpha = 0.85f),
                        0.42f to WallpaperBase.copy(alpha = 0.55f),
                        0.75f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
                ),
        )
    }
}

@Composable
private fun DiagonalPosterCollage(posterUrls: List<String>) {
    val context = LocalContext.current
    val tiles = remember(posterUrls) {
        if (posterUrls.isEmpty()) emptyList()
        else List(12) { idx -> posterUrls[idx % posterUrls.size] }
    }
    Box(Modifier.fillMaxSize()) {
        // Mosaico diagonal inclinado -14° a opacidad tenue (0.22f) acelerado por GPU via graphicsLayer.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.78f)
                .fillMaxHeight(0.85f)
                .graphicsLayer {
                    rotationZ = -14f
                    scaleX = 1.25f
                    scaleY = 1.25f
                    alpha = 0.22f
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
                                .allowHardware(false)
                                .size(180, 270)
                                .build()
                        }
                        AsyncImage(
                            model = req,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                    }
                }
            }
        }
        // Viñeta oscura perimetral para que nunca compita con carrusel ni dock.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to WallpaperBase.copy(alpha = 0.60f),
                        0.32f to WallpaperBase.copy(alpha = 0.20f),
                        0.60f to WallpaperBase.copy(alpha = 0.88f),
                        1.0f to WallpaperBase.copy(alpha = 0.98f),
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to WallpaperBase.copy(alpha = 0.92f),
                        0.40f to WallpaperBase.copy(alpha = 0.55f),
                        0.78f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
                ),
        )
    }
}

@Composable
private fun BrandAmbientWallpaper(banner: ImageBitmap?) {
    Box(Modifier.fillMaxSize()) {
        if (banner != null) {
            Image(
                bitmap = banner,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.26f },
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to WallpaperBase.copy(alpha = 0.72f),
                            0.35f to WallpaperBase.copy(alpha = 0.45f),
                            0.72f to WallpaperBase.copy(alpha = 0.92f),
                            1.0f to WallpaperBase.copy(alpha = 0.98f),
                        ),
                    ),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to WallpaperBase.copy(alpha = 0.82f),
                            0.50f to WallpaperBase.copy(alpha = 0.35f),
                            1.0f to Color.Transparent,
                        ),
                    ),
            )
        }
    }
}
