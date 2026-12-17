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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.data.AppHomePreviewState
import dev.azagra.tvlauncher.data.PreviewMediaItem
import dev.azagra.tvlauncher.ui.theme.TvColors
import dev.azagra.tvlauncher.ui.theme.dynamicAccentTokens
import kotlinx.coroutines.flow.StateFlow

// 4 tarjetas visibles + asomo de la 5ª en canvas Android TV de 960 dp de ancho (4*198 + 3*16 + 48 = 888 dp).
private val CAROUSEL_CARD_WIDTH = 198.dp
private val CAROUSEL_CARD_HEIGHT = 112.dp
private const val CONTENT_TRANSITION_MS = 120
private const val CONTENT_SWITCH_START_ALPHA = 0.72f
private const val MIN_FOCUSABLE_ALPHA = 0.25f

/**
 * Controlador determinista de foco para el carrusel contextual:
 * registra únicamente tarjetas realmente montadas en el árbol activo y garantiza que `DPAD_UP`
 * desde el dock nunca intente enfocar un `index = 0` desplazado fuera de pantalla o desmontado.
 */
@Stable
class CarouselFocusController {
    internal var activePackage: String? = null
    internal var activeListState: LazyListState? = null
    internal var activeItems: List<PreviewMediaItem> = emptyList()
    internal var currentAlphaProvider: () -> Float = { 0f }
    internal val mountedRequesters = HashMap<String, FocusRequester>()
    internal val lastFocusedIdByPkg = HashMap<String, String>()

    fun requestFocus(): Boolean {
        val pkg = activePackage ?: return false
        val state = activeListState ?: return false
        val items = activeItems
        if (items.isEmpty() || mountedRequesters.isEmpty()) return false
        if (currentAlphaProvider() < MIN_FOCUSABLE_ALPHA) return false

        val visibleIndices = state.layoutInfo.visibleItemsInfo.map { it.index }
        if (visibleIndices.isEmpty()) return false

        // 1) Última tarjeta enfocada de esta app si sigue visible y montada.
        val lastId = lastFocusedIdByPkg[pkg]
        if (lastId != null) {
            val lastIdx = items.indexOfFirst { it.id == lastId }
            if (lastIdx in visibleIndices) {
                val req = mountedRequesters["$pkg|$lastId"]
                if (req != null && runCatching { req.requestFocus() }.getOrDefault(false)) {
                    return true
                }
            }
        }

        // 2) Primera tarjeta visible actualmente en pantalla.
        for (idx in visibleIndices.sorted()) {
            val item = items.getOrNull(idx) ?: continue
            val req = mountedRequesters["$pkg|${item.id}"] ?: continue
            if (runCatching { req.requestFocus() }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }
}

/**
 * Capa 2: Encabezado dinámico + carrusel horizontal 16:9 de novedades por aplicación.
 * Colecciona su propio StateFlow para no recomponer TvLauncherRoot ni AppDock al mover el D-Pad.
 * Mantiene altura fija reservada y transición pura de opacidad (120 ms, cero rebote, cero overdraw en AmbientBrandOnly).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContextualContentRow(
    previewStateFlow: StateFlow<PreviewUiState>,
    accentColorFlow: StateFlow<Int>,
    focusController: CarouselFocusController,
    upFocus: FocusRequester,
    downFocus: FocusRequester,
    onNavigateUpToTopBar: () -> Boolean,
    onNavigateDownToDock: () -> Boolean,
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

    val rich = (previewState.preview as? AppHomePreviewState.RichContent)
        ?.takeIf { it.items.isNotEmpty() }

    val contentAlpha = remember { Animatable(if (rich != null) 1f else 0f) }
    val renderedPkg = remember { mutableStateOf(rich?.packageName) }

    // Sincroniza el estado activo del controlador determinista de foco en cada recomposición.
    focusController.activePackage = rich?.packageName
    focusController.activeItems = rich?.items.orEmpty()
    focusController.currentAlphaProvider = {
        if (rich == null) {
            0f
        } else if (renderedPkg.value != rich.packageName) {
            if (renderedPkg.value == null) 0f else CONTENT_SWITCH_START_ALPHA
        } else {
            contentAlpha.value
        }
    }
    if (rich == null) {
        focusController.activeListState = null
    }

    LaunchedEffect(rich?.packageName) {
        if (rich != null) {
            val startAlpha = if (renderedPkg.value == null) 0f else CONTENT_SWITCH_START_ALPHA
            if (renderedPkg.value != rich.packageName) {
                contentAlpha.snapTo(startAlpha)
                renderedPkg.value = rich.packageName
            }
            contentAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = CONTENT_TRANSITION_MS, easing = FastOutSlowInEasing),
            )
        } else {
            renderedPkg.value = null
            contentAlpha.snapTo(0f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(reservedHeight),
        contentAlignment = Alignment.BottomStart,
    ) {
        if (rich != null) {
            val listState = remember(rich.packageName) {
                listStates.getOrPut(rich.packageName) { LazyListState() }
            }
            focusController.activeListState = listState

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val pendingPkgSwitch = renderedPkg.value != rich.packageName
                        alpha = when {
                            pendingPkgSwitch && renderedPkg.value == null -> 0f
                            pendingPkgSwitch -> CONTENT_SWITCH_START_ALPHA
                            else -> contentAlpha.value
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
                    // Aislar LazyRow por packageName evita que cambiar de LazyListState corrompa nodos de foco internos.
                    key(rich.packageName) {
                        LazyRow(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            itemsIndexed(rich.items, key = { _, item -> item.id }) { _, item ->
                                val mountKey = "${rich.packageName}|${item.id}"
                                val cardRequester = remember(mountKey) { FocusRequester() }
                                focusController.mountedRequesters[mountKey] = cardRequester
                                DisposableEffect(mountKey) {
                                    focusController.mountedRequesters[mountKey] = cardRequester
                                    onDispose {
                                        if (focusController.mountedRequesters[mountKey] === cardRequester) {
                                            focusController.mountedRequesters.remove(mountKey)
                                        }
                                    }
                                }
                                MediaPreviewCard(
                                    item = item,
                                    retryTick = previewState.imageRetryTick,
                                    accentColor = accentColor,
                                    upFocus = upFocus,
                                    downFocus = downFocus,
                                    onNavigateUp = onNavigateUpToTopBar,
                                    onNavigateDown = onNavigateDownToDock,
                                    onFocused = {
                                        focusController.lastFocusedIdByPkg[rich.packageName] = item.id
                                        onItemFocused(item)
                                    },
                                    onClick = { onItemClick(item) },
                                    modifier = Modifier.focusRequester(cardRequester),
                                )
                            }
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
    onNavigateUp: () -> Boolean,
    onNavigateDown: () -> Boolean,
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

    val cardImageUrl = item.backdropUrl.ifBlank { item.posterUrl.orEmpty() }
    val request = remember(cardImageUrl) {
        ImageRequest.Builder(context)
            .data(cardImageUrl)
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
                }
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown) {
                        when (e.key) {
                            Key.DirectionUp -> {
                                val ok = onNavigateUp()
                                TvDiagLog.focus("carouselUpToTopBar", "pkg=${item.packageName} ok=$ok")
                                ok
                            }
                            Key.DirectionDown -> {
                                val ok = onNavigateDown()
                                TvDiagLog.focus("carouselDownToDock", "pkg=${item.packageName} ok=$ok")
                                ok
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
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
