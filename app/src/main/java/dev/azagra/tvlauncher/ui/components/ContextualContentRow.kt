package dev.azagra.tvlauncher.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import dev.azagra.tvlauncher.PreviewUiState
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.PreviewMediaItem
import dev.azagra.tvlauncher.ui.theme.TvColors
import dev.azagra.tvlauncher.ui.theme.dynamicAccentTokens
import kotlinx.coroutines.flow.StateFlow

// 4 tarjetas visibles + asomo de la 5ª en canvas Android TV de 960 dp de ancho (4*198 + 3*16 + 48 = 888 dp).
private val CAROUSEL_CARD_WIDTH = 198.dp
private val CAROUSEL_CARD_HEIGHT = 112.dp
private const val CONTENT_TRANSITION_MS = 140
private const val CONTENT_SWITCH_START_ALPHA = 0.38f

/**
 * Capa 2: Encabezado dinámico + carrusel horizontal 16:9 de novedades por aplicación.
 * Colecciona su propio StateFlow para no recomponer TvLauncherRoot ni AppDock al mover el D-Pad.
 * Mantiene altura fija reservada y transición pura de opacidad (140 ms, cero rebote, cero FBOs).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContextualContentRow(
    previewStateFlow: StateFlow<PreviewUiState>,
    accentColorFlow: StateFlow<Int>,
    carouselFocus: FocusRequester,
    upFocus: FocusRequester,
    downFocus: FocusRequester,
    onItemFocused: (PreviewMediaItem) -> Unit,
    onItemClick: (PreviewMediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewState by previewStateFlow.collectAsStateWithLifecycle()
    val accentInt by accentColorFlow.collectAsStateWithLifecycle()
    val accentColor = remember(accentInt) { dynamicAccentTokens(Color(accentInt)).buttonContainer }

    // Altura invariante (156 dp fijos + 92 sp de líneas tipográficas) para evitar cualquier re-layout vertical.
    val density = LocalDensity.current
    val reservedHeight = remember(density) {
        156.dp + with(density) { 92.sp.toDp() }
    }

    // Estado de scroll horizontal independiente por app (persiste incluso al pasar por apps sin contenido).
    val listStates = remember { HashMap<String, LazyListState>() }

    val activeRich = (previewState.preview as? AppHomePreviewState.RichContent)
        ?.takeIf { it.items.isNotEmpty() }

    // Retiene el último RichContent durante los 140 ms de fundido de salida hacia AmbientBrandOnly.
    var displayedRich by remember { mutableStateOf(activeRich) }
    if (activeRich != null) {
        displayedRich = activeRich
    }

    val contentAlpha = remember { Animatable(if (activeRich != null) 1f else 0f) }
    val renderedPkg = remember { mutableStateOf(activeRich?.packageName) }

    LaunchedEffect(activeRich?.packageName, activeRich != null) {
        if (activeRich != null) {
            val pkgChanged = renderedPkg.value != null && renderedPkg.value != activeRich.packageName
            if (pkgChanged && contentAlpha.value > CONTENT_SWITCH_START_ALPHA) {
                contentAlpha.snapTo(CONTENT_SWITCH_START_ALPHA)
            }
            renderedPkg.value = activeRich.packageName
            contentAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = CONTENT_TRANSITION_MS, easing = FastOutSlowInEasing),
            )
        } else {
            contentAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = CONTENT_TRANSITION_MS, easing = FastOutSlowInEasing),
            )
            renderedPkg.value = null
            displayedRich = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(reservedHeight),
        contentAlignment = Alignment.BottomStart,
    ) {
        val rich = displayedRich
        if (rich != null) {
            val listState = remember(rich.packageName) {
                listStates.getOrPut(rich.packageName) { LazyListState() }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusProperties { canFocus = activeRich != null }
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val switching = activeRich != null &&
                            renderedPkg.value != null &&
                            renderedPkg.value != activeRich.packageName
                        alpha = if (switching) {
                            minOf(contentAlpha.value, CONTENT_SWITCH_START_ALPHA)
                        } else {
                            contentAlpha.value
                        }
                    },
                verticalArrangement = Arrangement.Bottom,
            ) {
                Column(modifier = Modifier.padding(start = 48.dp, end = 48.dp, bottom = 10.dp)) {
                    Text(
                        text = rich.sectionTitle,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = rich.sectionSubtitle.ifBlank { " " },
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = Color.White.copy(alpha = if (rich.sectionSubtitle.isNotBlank()) 0.70f else 0f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }

                CompositionLocalProvider(LocalBringIntoViewSpec provides TvSmoothBringIntoViewSpec) {
                    LazyRow(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(rich.items, key = { _, item -> item.id }) { index, item ->
                            MediaPreviewCard(
                                item = item,
                                retryTick = previewState.imageRetryTick,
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
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MediaPreviewCard(
    item: PreviewMediaItem,
    retryTick: Int,
    accentColor: Color,
    upFocus: FocusRequester,
    downFocus: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = remember { RoundedCornerShape(16.dp) }
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }

    val scale = animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = CONTENT_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "mediaCardScale",
    )

    val request = remember(item.backdropUrl) {
        ImageRequest.Builder(context)
            .data(item.backdropUrl)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .size(480, 270)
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
                key(retryTick) {
                    AsyncImage(
                        model = request,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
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
        Text(
            text = item.subtitle.ifBlank { " " },
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            color = Color.White.copy(alpha = if (item.subtitle.isNotBlank()) 0.65f else 0f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}
