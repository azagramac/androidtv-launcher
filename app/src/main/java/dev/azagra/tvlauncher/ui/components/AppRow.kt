package dev.azagra.tvlauncher.ui.components

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.ui.theme.TvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CARD_WIDTH = 156.dp
private val CARD_HEIGHT = 88.dp
private val CardBaseDark = Color(0xFF0B0E11)

private const val GLOW_SPREAD_X_DP = 13f
private const val GLOW_SPREAD_Y_DP = 20f

// Caché RAM de halos SDF sutiles pre-horneados (96×64 ARGB_8888 -> HARDWARE, ~24 KB c/u):
// resplandor suave y elegante en el contorno sin manchar vecinas ni sobrecargar la Mali-G31 MP2.
private val cardGlowCache = LruCache<Long, ImageBitmap>(32)

/** Libera las texturas VRAM de halos pre-horneados (invocado solo en segundo plano por MemoryTrimPolicy). */
internal fun clearCardGlowCache() {
    cardGlowCache.evictAll()
}

private fun cardGlowCacheKey(primaryColor: Color, secondaryColor: Color, cornerDp: Float): Long {
    val pArgb = primaryColor.toArgb()
    val sArgb = secondaryColor.toArgb()
    return ((pArgb.toLong() shl 32) or (sArgb.toLong() and 0xFFFFFFFFL)) xor (cornerDp.toInt().toLong() shl 48)
}

private fun peekCardGlow(primaryColor: Color, secondaryColor: Color, cornerDp: Float): ImageBitmap? =
    cardGlowCache.get(cardGlowCacheKey(primaryColor, secondaryColor, cornerDp))

private suspend fun bakeCardGlowIfNeeded(
    primaryColor: Color,
    secondaryColor: Color,
    cornerDp: Float,
): ImageBitmap = withContext(Dispatchers.Default) {
    val pArgb = primaryColor.toArgb()
    val sArgb = secondaryColor.toArgb()
    val key = cardGlowCacheKey(primaryColor, secondaryColor, cornerDp)
    cardGlowCache.get(key)?.let { return@withContext it }

    val w = 96
    val h = 64
    val cw = CARD_WIDTH.value
    val ch = CARD_HEIGHT.value
    val cr = cornerDp.coerceIn(4f, ch / 2f)
    val bw = cw + GLOW_SPREAD_X_DP * 2f
    val bh = ch + GLOW_SPREAD_Y_DP * 2f
    val hx = cw / 2f - cr
    val hy = ch / 2f - cr

    val pr = (pArgb ushr 16) and 0xFF
    val pg = (pArgb ushr 8) and 0xFF
    val pb = pArgb and 0xFF
    val sr = (sArgb ushr 16) and 0xFF
    val sg = (sArgb ushr 8) and 0xFF
    val sb = sArgb and 0xFF

    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        val dyDp = ((y + 0.5f) / h - 0.5f) * bh
        val qy = max(abs(dyDp) - hy, 0f)
        val yf = y.toFloat() / (h - 1)
        val rowOffset = y * w
        for (x in 0 until w) {
            val dxDp = ((x + 0.5f) / w - 0.5f) * bw
            val qx = max(abs(dxDp) - hx, 0f)

            val distNorm = if (qx == 0f && qy == 0f) {
                0f
            } else {
                val len = hypot(qx, qy)
                val dCard = len - cr
                if (dCard <= 0f) {
                    0f
                } else {
                    val nx = qx / (len + 1e-6f)
                    val ny = qy / (len + 1e-6f)
                    val maxSpread = 1f / hypot(nx / GLOW_SPREAD_X_DP, ny / GLOW_SPREAD_Y_DP)
                    (dCard / maxSpread).coerceIn(0f, 1f)
                }
            }

            if (distNorm < 1f) {
                val alpha = (0.34f * (1f - distNorm).pow(2.6f) * 255f).toInt().coerceIn(0, 255)
                // Degradado diagonal idéntico al borde activo (Offset.Zero -> Offset(width, height)).
                val xf = x.toFloat() / (w - 1)
                val u = (xf * 0.65f + yf * 0.35f).coerceIn(0f, 1f)
                val r = (pr + (sr - pr) * u).toInt()
                val g = (pg + (sg - pg) * u).toInt()
                val b = (pb + (sb - pb) * u).toInt()
                pixels[rowOffset + x] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    val bmp = createBitmap(w, h)
    bmp.setPixels(pixels, 0, w, 0, 0, w, h)
    val hw = runCatching { bmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
    val out = if (hw != null) {
        bmp.recycle()
        hw.asImageBitmap()
    } else {
        bmp.asImageBitmap()
    }
    cardGlowCache.put(key, out)
    out
}

/**
 * Desplazamiento amortiguado continuo estilo tvOS calibrado a 60 Hz (16.67 ms):
 * ventana de foco centrada (22%..78%) para que el resorte nativo de Compose deslice el dock
 * de forma continua al encadenar pulsaciones izquierda/derecha sin golpes en los bordes.
 */
@OptIn(ExperimentalFoundationApi::class)
internal object TvSmoothBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val leadingTarget = containerSize * 0.22f
        val trailingLimit = containerSize * 0.78f
        return when {
            offset < leadingTarget -> offset - leadingTarget
            offset + size > trailingLimit -> (offset + size) - trailingLimit
            else -> 0f
        }
    }
}

/**
 * Controlador determinista de foco para listas/cuadrículas de aplicaciones (AppDock y AppGrid):
 * mantiene únicamente FocusRequesters de tarjetas montadas actualmente y prioriza `lastFocusedKey`
 * si sigue visible en pantalla, evitando apuntar a nodos reciclados por LazyRow/LazyVerticalGrid.
 */
@Stable
class AppListFocusController {
    internal val mountedRequesters = HashMap<String, FocusRequester>()
    internal var lastFocusedKey: String? = null
    internal var visibleKeysProvider: () -> List<String> = { emptyList() }
    internal var fallbackRequester: FocusRequester? = null

    fun requestFocus(): Boolean {
        val visibleKeys = visibleKeysProvider()
        val last = lastFocusedKey
        if (last != null && last in visibleKeys) {
            val req = mountedRequesters[last]
            if (req != null && runCatching { req.requestFocus() }.getOrDefault(false)) {
                return true
            }
        }
        for (key in visibleKeys) {
            val req = mountedRequesters[key] ?: continue
            if (runCatching { req.requestFocus() }.getOrDefault(false)) {
                return true
            }
        }
        for ((_, req) in mountedRequesters) {
            if (runCatching { req.requestFocus() }.getOrDefault(false)) {
                return true
            }
        }
        return fallbackRequester?.let { runCatching { it.requestFocus() }.getOrDefault(false) } ?: false
    }
}

/**
 * Componente unificado de tarjeta de aplicación para Inicio y Aplicaciones:
 *  - Borde luminoso en degradado (primario -> secundario, ej. Jellyfin violeta + cian).
 *  - Resplandor exterior por capas redondeadas (drawRoundRect) SIN cortes cuadrados y SIN manchar el interior.
 *  - Escalado spring suave acelerado en graphicsLayer.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDockCard(
    app: TvAppInfo,
    style: IconContainerStyle,
    primaryColor: Color,
    secondaryColor: Color,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
    isMoving: Boolean = false,
    showLabel: Boolean = true,
    onAccentColor: Color = TvColors.OnAccent,
    activeLabelColor: Color = Color.White,
    inactiveLabelColor: Color = Color.White.copy(alpha = 0.65f),
    idleBorderColor: Color = TvColors.SubtleBorder,
) {
    val cornerDp = style.cornerDp.dp
    val shape = remember(cornerDp) { RoundedCornerShape(cornerDp) }
    var isFocused by remember { mutableStateOf(false) }
    var lastLongClickAt by remember { mutableLongStateOf(0L) }
    val active = isFocused || isMoving

    val scale = animateFloatAsState(
        targetValue = if (isMoving) 1.10f else if (isFocused) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f),
        label = "dockCardScale",
    )
    val glowStrength = animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.92f, stiffness = 340f),
        label = "dockCardGlow",
    )
    var glowBitmap by remember(primaryColor, secondaryColor, cornerDp) {
        mutableStateOf(peekCardGlow(primaryColor, secondaryColor, cornerDp.value))
    }
    // Solo hornea el halo cuando la tarjeta está activa (enfocada/moviéndose): evita 7 horneados simultáneos en Cold Start.
    LaunchedEffect(active, primaryColor, secondaryColor, cornerDp) {
        if (active && glowBitmap == null) {
            glowBitmap = bakeCardGlowIfNeeded(primaryColor, secondaryColor, cornerDp.value)
        }
    }

    Column(
        modifier = Modifier
            .width(CARD_WIDTH)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(width = CARD_WIDTH, height = CARD_HEIGHT)
                .drawWithCache {
                    // Halo SDF redondeado horneado fuera del hilo UI (Dispatchers.Default): 0 ms de bloqueo en draw.
                    val spreadX = GLOW_SPREAD_X_DP.dp.toPx().toInt()
                    val spreadY = GLOW_SPREAD_Y_DP.dp.toPx().toInt()
                    val glowOffset = IntOffset(-spreadX, -spreadY)
                    val glowSize = IntSize(size.width.toInt() + spreadX * 2, size.height.toInt() + spreadY * 2)

                    val borderRadius = CornerRadius(cornerDp.toPx(), cornerDp.toPx())
                    val idleStroke = Stroke(width = 1.dp.toPx())
                    val activeStroke = Stroke(width = 2.5.dp.toPx())
                    val activeBorderBrush = Brush.linearGradient(
                        colors = listOf(
                            lerp(primaryColor, Color.White, 0.28f),
                            lerp(secondaryColor, Color.White, 0.28f),
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )

                    onDrawWithContent {
                        val g = glowStrength.value
                        val glow = glowBitmap
                        if (g > 0.01f && glow != null) {
                            drawImage(
                                image = glow,
                                dstOffset = glowOffset,
                                dstSize = glowSize,
                                alpha = g,
                                filterQuality = FilterQuality.Low,
                            )
                        }
                        drawContent()
                        if (g > 0.01f) {
                            drawRoundRect(
                                brush = activeBorderBrush,
                                cornerRadius = borderRadius,
                                style = activeStroke,
                                alpha = g,
                            )
                        } else {
                            drawRoundRect(
                                color = idleBorderColor,
                                cornerRadius = borderRadius,
                                style = idleStroke,
                            )
                        }
                    }
                },
        ) {
            // Box ligero en lugar de tv.material3.Surface: reduce overhead de composición e issue draw commands
            // cuando entran tarjetas fuera del viewport; fondo opaco oscuro para no manchar el interior con el halo.
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .onFocusChanged {
                        isFocused = it.isFocused
                        if (it.isFocused) onFocused(app)
                    }
                    .onKeyEvent { e ->
                        if (!isMoving && e.type == KeyEventType.KeyUp && e.key == Key.Menu) {
                            onMenu(app)
                            true
                        } else {
                            false
                        }
                    }
                    .clip(shape)
                    .background(CardBaseDark)
                    .combinedClickable(
                        onClick = {
                            val elapsed = SystemClock.uptimeMillis() - lastLongClickAt
                            if (elapsed > 500L) {
                                TvDiagLog.action("cardClick", "pkg=${app.packageName}")
                                onClick(app)
                            } else {
                                TvDiagLog.action("cardClickSuppressed", "pkg=${app.packageName} elapsedMs=$elapsed")
                            }
                        },
                        onLongClick = if (isMoving) {
                            null
                        } else {
                            {
                                lastLongClickAt = SystemClock.uptimeMillis()
                                TvDiagLog.action("cardLongClick", "pkg=${app.packageName}")
                                onMenu(app)
                            }
                        },
                    ),
            ) {
                val banner = app.banner
                if (banner != null) {
                    Image(
                        bitmap = banner,
                        contentDescription = app.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val fallbackBrush = Brush.linearGradient(
                                    listOf(TvColors.Surface3, TvColors.Surface1),
                                )
                                onDrawBehind { drawRect(fallbackBrush) }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val icon = app.icon
                        if (icon != null) {
                            Image(
                                bitmap = icon,
                                contentDescription = app.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                        }
                    }
                }

                if (isMoving) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x6607080B)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(primaryColor)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = onAccentColor, modifier = Modifier.size(16.dp))
                            Text(
                                text = stringResource(R.string.action_move),
                                style = MaterialTheme.typography.labelMedium,
                                color = onAccentColor,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = onAccentColor, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        if (showLabel) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (active) activeLabelColor else inactiveLabelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDock(
    apps: List<TvAppInfo>,
    style: IconContainerStyle,
    colorCache: Map<String, Pair<Color, Color>>,
    firstItemFocus: FocusRequester,
    focusController: AppListFocusController,
    resolveUpFocus: () -> FocusRequester,
    onNavigateUp: () -> Boolean,
    homeTick: Int,
    movingPackage: String?,
    onAccentColor: Color,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    onMove: (String, Int) -> Unit,
    onStopMoving: () -> Unit,
    onBackAtHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val requesters = remember { HashMap<String, FocusRequester>() }
    var sawMoveFinishKeyDown by remember(movingPackage) { mutableStateOf(false) }
    var lastMoveStoppedAtMs by remember { mutableLongStateOf(0L) }

    focusController.fallbackRequester = firstItemFocus
    focusController.visibleKeysProvider = {
        listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> apps.getOrNull(info.index)?.key }
    }

    LaunchedEffect(homeTick) {
        if (homeTick > 0 && apps.isNotEmpty() && movingPackage == null) {
            listState.animateScrollToItem(0)
            withFrameNanos { }
            val firstKey = apps.first().key
            focusController.lastFocusedKey = firstKey
            val res = runCatching { requesters[firstKey]?.requestFocus() ?: firstItemFocus.requestFocus() }
            TvDiagLog.focus("dockHomeReset", "homeTick=$homeTick ok=${res.isSuccess}")
        }
    }

    LaunchedEffect(movingPackage, apps) {
        if (movingPackage != null) {
            val idx = apps.indexOfFirst { it.packageName == movingPackage }
            if (idx >= 0) {
                listState.animateScrollToItem(maxOf(0, idx - 1))
                withFrameNanos { }
                runCatching { requesters[apps[idx].key]?.requestFocus() }
            }
        }
    }

    fun focusIndex(targetIdx: Int) {
        if (targetIdx !in apps.indices) return
        val targetKey = apps[targetIdx].key
        TvDiagLog.focus("dockFocusIndex", "targetIdx=$targetIdx pkg=${apps[targetIdx].packageName}")
        scope.launch {
            if (runCatching { requesters[targetKey]?.requestFocus() }.isFailure) {
                listState.animateScrollToItem(maxOf(0, targetIdx - 1))
                withFrameNanos { }
                val res = runCatching { requesters[targetKey]?.requestFocus() }
                TvDiagLog.focus("dockFocusFallback", "targetIdx=$targetIdx ok=${res.isSuccess}")
            }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides TvSmoothBringIntoViewSpec) {
        LazyRow(
            state = listState,
            modifier = modifier,
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 36.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            itemsIndexed(apps, key = { _, a -> a.key }) { index, app ->
                val itemRequester = remember(app.key) {
                    requesters.getOrPut(app.key) { FocusRequester() }
                }
                focusController.mountedRequesters[app.key] = itemRequester
                DisposableEffect(app.key) {
                    focusController.mountedRequesters[app.key] = itemRequester
                    onDispose {
                        if (focusController.mountedRequesters[app.key] === itemRequester) {
                            focusController.mountedRequesters.remove(app.key)
                        }
                    }
                }
                val isMoving = app.packageName == movingPackage
                val (primary, secondary) = colorCache[app.packageName]
                    ?: (Color(app.accentColor) to Color(app.accentSecondaryColor))

                val baseMod = Modifier
                    .focusRequester(itemRequester)
                    .then(if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier)
                    .then(if (!isMoving) Modifier.focusProperties { up = resolveUpFocus() } else Modifier)
                    .onPreviewKeyEvent { e ->
                        if (isMoving) {
                            val isCommitKey = e.key == Key.DirectionCenter ||
                                e.key == Key.Enter ||
                                e.key == Key.NumPadEnter ||
                                e.key == Key.Back ||
                                e.key == Key.Escape
                            when {
                                e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft -> {
                                    onMove(app.packageName, -1)
                                    true
                                }
                                e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight -> {
                                    onMove(app.packageName, +1)
                                    true
                                }
                                e.type == KeyEventType.KeyDown && isCommitKey -> {
                                    // Consume KeyDown (incluidas repeticiones) para que CombinedClickableNode
                                    // jamás inicie su temporizador interno de long-click al confirmar la posición.
                                    sawMoveFinishKeyDown = true
                                    true
                                }
                                e.type == KeyEventType.KeyUp && isCommitKey -> {
                                    if (sawMoveFinishKeyDown) {
                                        sawMoveFinishKeyDown = false
                                        lastMoveStoppedAtMs = SystemClock.uptimeMillis()
                                        onStopMoving()
                                    }
                                    true
                                }
                                e.key == Key.DirectionUp || e.key == Key.DirectionDown ||
                                    e.key == Key.DirectionLeft || e.key == Key.DirectionRight ||
                                    e.key == Key.Menu -> true
                                else -> false
                            }
                        } else if (e.type == KeyEventType.KeyDown) {
                            when (e.key) {
                                Key.DirectionLeft -> {
                                    // Dejamos que LazyRow + TvSmoothBringIntoViewSpec naveguen nativamente a 60fps si el vecino está visible.
                                    val target = index - 1
                                    if (target < 0) true
                                    else if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                                        focusIndex(target)
                                        true
                                    } else {
                                        false
                                    }
                                }
                                Key.DirectionRight -> {
                                    val target = index + 1
                                    if (target > apps.lastIndex) true
                                    else if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                                        focusIndex(target)
                                        true
                                    } else {
                                        false
                                    }
                                }
                                Key.DirectionUp -> {
                                    // Ruta determinista: sube al carrusel si hay tarjetas montadas/enfocables;
                                    // si no (o si falla por transición/scroll), salta directo a TopBar sin bloqueos.
                                    onNavigateUp()
                                }
                                Key.Back -> {
                                    onBackAtHome()
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }

                AppDockCard(
                    app = app,
                    style = style,
                    primaryColor = primary,
                    secondaryColor = secondary,
                    onFocused = {
                        focusController.lastFocusedKey = it.key
                        onFocused(it)
                    },
                    onClick = {
                        if (isMoving) {
                            lastMoveStoppedAtMs = SystemClock.uptimeMillis()
                            onStopMoving()
                        } else {
                            onClick(it)
                        }
                    },
                    onMenu = {
                        val sinceStop = SystemClock.uptimeMillis() - lastMoveStoppedAtMs
                        if (!isMoving && sinceStop > 500L) {
                            onMenu(it)
                        } else {
                            TvDiagLog.action("cardMenuSuppressed", "pkg=${it.packageName} isMoving=$isMoving sinceStopMs=$sinceStop")
                        }
                    },
                    modifier = baseMod,
                    isMoving = isMoving,
                    showLabel = false,
                    onAccentColor = onAccentColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppGrid(
    apps: List<TvAppInfo>,
    style: IconContainerStyle,
    colorCache: Map<String, Pair<Color, Color>>,
    firstItemFocus: FocusRequester,
    focusController: AppListFocusController,
    onNavigateUpToTopBar: () -> Boolean,
    activeLabelColor: Color,
    inactiveLabelColor: Color,
    idleBorderColor: Color,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    focusController.fallbackRequester = firstItemFocus
    focusController.visibleKeysProvider = {
        gridState.layoutInfo.visibleItemsInfo.mapNotNull { info -> apps.getOrNull(info.index)?.key }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides TvSmoothBringIntoViewSpec) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(CARD_WIDTH),
            modifier = modifier,
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 34.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            itemsIndexed(apps, key = { _, app -> app.key }) { index, app ->
                val itemRequester = remember(app.key) { FocusRequester() }
                focusController.mountedRequesters[app.key] = itemRequester
                DisposableEffect(app.key) {
                    focusController.mountedRequesters[app.key] = itemRequester
                    onDispose {
                        if (focusController.mountedRequesters[app.key] === itemRequester) {
                            focusController.mountedRequesters.remove(app.key)
                        }
                    }
                }
                val (primary, secondary) = colorCache[app.packageName]
                    ?: (Color(app.accentColor) to Color(app.accentSecondaryColor))
                AppDockCard(
                    app = app,
                    style = style,
                    primaryColor = primary,
                    secondaryColor = secondary,
                    onFocused = {
                        focusController.lastFocusedKey = it.key
                        onFocused(it)
                    },
                    onClick = onClick,
                    onMenu = onMenu,
                    activeLabelColor = activeLabelColor,
                    inactiveLabelColor = inactiveLabelColor,
                    idleBorderColor = idleBorderColor,
                    modifier = Modifier
                        .focusRequester(itemRequester)
                        .then(if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier)
                        .onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) {
                                val visible = gridState.layoutInfo.visibleItemsInfo
                                val myInfo = visible.firstOrNull { it.index == index }
                                val minTopY = visible.minOfOrNull { it.offset.y }
                                val isTopRow = gridState.firstVisibleItemIndex == 0 &&
                                    myInfo != null && minTopY != null && myInfo.offset.y <= minTopY + 4
                                if (isTopRow) onNavigateUpToTopBar() else false
                            } else {
                                false
                            }
                        },
                )
            }
        }
    }
}

@Composable
fun AppActionDialog(
    app: TvAppInfo,
    pinned: Boolean,
    accentColor: Color,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onStartMove: () -> Unit,
    onTogglePin: () -> Unit,
    onInfo: () -> Unit,
    onUninstall: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val openedAt = remember { SystemClock.uptimeMillis() }
    fun safeAction(name: String, block: () -> Unit) {
        val elapsed = SystemClock.uptimeMillis() - openedAt
        if (elapsed > 450L) {
            TvDiagLog.action("dialogAction", "action=$name pkg=${app.packageName}")
            block()
        } else {
            TvDiagLog.action("dialogActionSuppressed", "action=$name pkg=${app.packageName} elapsedMs=$elapsed")
        }
    }

    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = {
        TvDiagLog.action("dialogDismiss", "pkg=${app.packageName}")
        onDismiss()
    }) {
        Column(
            modifier = Modifier
                .width(340.dp)
                .clip(shape)
                .background(TvColors.Surface1)
                .border(1.dp, TvColors.SubtleBorder, shape)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.titleLarge,
                color = TvColors.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            ActionRow(
                icon = Icons.Rounded.OpenWith,
                text = stringResource(R.string.action_move),
                onClick = { safeAction("move") { onDismiss(); onStartMove() } },
                modifier = Modifier.focusRequester(first),
                accentColor = accentColor,
            )
            ActionRow(
                icon = Icons.Rounded.PlayArrow,
                text = stringResource(R.string.action_open),
                onClick = { safeAction("open") { onDismiss(); onOpen() } },
                accentColor = accentColor,
            )
            ActionRow(
                icon = Icons.Rounded.PushPin,
                text = stringResource(if (pinned) R.string.action_unpin else R.string.action_pin),
                onClick = { safeAction("togglePin") { onTogglePin(); onDismiss() } },
                accentColor = accentColor,
            )
            ActionRow(
                icon = Icons.Rounded.Info,
                text = stringResource(R.string.action_app_info),
                onClick = { safeAction("appInfo") { onDismiss(); onInfo() } },
                accentColor = accentColor,
            )
            ActionRow(
                icon = Icons.Rounded.Delete,
                text = stringResource(R.string.action_uninstall),
                onClick = { safeAction("uninstall") { onDismiss(); onUninstall() } },
                accentColor = accentColor,
            )
        }
    }
    LaunchedEffect(Unit) {
        TvDiagLog.action("dialogOpen", "pkg=${app.packageName}")
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}
