package dev.azagra.tvlauncher.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.PreviewMediaItem
import dev.azagra.tvlauncher.ui.theme.TvColors

// 4 tarjetas visibles + asomo de la 5ª en canvas Android TV de 960 dp de ancho (4*198 + 3*16 + 48 = 888 dp).
private val CAROUSEL_CARD_WIDTH = 198.dp
private val CAROUSEL_CARD_HEIGHT = 112.dp

/**
 * Capa 2: Encabezado dinámico animado + carrusel horizontal 16:9 de novedades por aplicación.
 * Sin botón "Abrir aplicación": si la app es AmbientBrandOnly, deja respirar el fondo ambiental.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContextualContentRow(
    state: AppHomePreviewState?,
    accentColor: Color,
    carouselFocus: FocusRequester,
    upFocus: FocusRequester,
    downFocus: FocusRequester,
    onItemFocused: (PreviewMediaItem) -> Unit,
    onItemClick: (PreviewMediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rich = state as? AppHomePreviewState.RichContent
    if (rich == null || rich.items.isEmpty()) {
        Spacer(modifier = modifier.fillMaxWidth())
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Bottom,
    ) {
        // Encabezado dinámico animado (slide vertical 8dp + fade 300ms).
        AnimatedContent(
            targetState = rich.packageName to (rich.sectionTitle to rich.sectionSubtitle),
            transitionSpec = {
                (slideInVertically(tween(300)) { 8 } + fadeIn(tween(300))) togetherWith
                    (slideOutVertically(tween(200)) { -8 } + fadeOut(tween(200)))
            },
            contentKey = { it.first },
            label = "sectionHeaderTransition",
        ) { (_, texts) ->
            Column(modifier = Modifier.padding(start = 48.dp, end = 48.dp, bottom = 10.dp)) {
                Text(
                    text = texts.first,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (texts.second.isNotBlank()) {
                    Text(
                        text = texts.second,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = Color.White.copy(alpha = 0.70f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }

        // Carrusel horizontal 16:9 con desplazamiento amortiguado estilo tvOS y navegación bidireccional.
        CompositionLocalProvider(LocalBringIntoViewSpec provides TvSmoothBringIntoViewSpec) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(rich.items, key = { _, item -> item.id }) { index, item ->
                    MediaPreviewCard(
                        item = item,
                        accentColor = accentColor,
                        upFocus = upFocus,
                        downFocus = downFocus,
                        onFocused = { onItemFocused(item) },
                        onClick = { onItemClick(item) },
                        modifier = if (index == 0) Modifier.focusRequester(carouselFocus) else Modifier,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MediaPreviewCard(
    item: PreviewMediaItem,
    accentColor: Color,
    upFocus: FocusRequester,
    downFocus: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }

    val scale = animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 380f),
        label = "mediaCardScale",
    )

    val request = remember(item.backdropUrl) {
        ImageRequest.Builder(context)
            .data(item.backdropUrl)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(false)
            .size(640, 360)
            .build()
    }

    Column(
        modifier = Modifier
            .width(CAROUSEL_CARD_WIDTH)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
    ) {
        Surface(
            onClick = onClick,
            modifier = modifier
                .width(CAROUSEL_CARD_WIDTH)
                .height(CAROUSEL_CARD_HEIGHT)
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .focusProperties {
                    up = upFocus
                    down = downFocus
                },
            shape = ClickableSurfaceDefaults.shape(shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = TvColors.Surface2,
                focusedContainerColor = TvColors.Surface3,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.SubtleBorder), shape = shape),
                focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape),
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = request,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                item.playbackProgress?.let { p ->
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .background(Color(0x55FFFFFF)),
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(accentColor))
                    }
                }
            }
        }
        // Título y metadato FUERA de la carátula, sobre el fondo oscuro.
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = if (isFocused) Color.White else Color.White.copy(alpha = 0.92f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        if (item.subtitle.isNotBlank()) {
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = Color.White.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}
