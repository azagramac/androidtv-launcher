package dev.azagra.tvlauncher.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.RadialGradient as AndroidRadialGradient
import android.graphics.Shader as AndroidShader
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.ui.theme.TvColors
import kotlinx.coroutines.launch

private val CARD_WIDTH = 156.dp
private val CARD_HEIGHT = 88.dp
private val CardBaseDark = Color(0xFF0B0E11)

// Caché RAM de halos duales pre-horneados (128×84 ARGB_8888, ~42 KB c/u):
// evita evaluar 2 shaders radiales con sqrt() por frame en la Mali-G31 MP2.
private val cardGlowCache = LruCache<Long, ImageBitmap>(32)

/** Libera las texturas VRAM de halos pre-horneados (invocado solo en segundo plano por MemoryTrimPolicy). */
internal fun clearCardGlowCache() {
    cardGlowCache.evictAll()
}

private fun getOrBakeCardGlow(primaryColor: Color, secondaryColor: Color): ImageBitmap {
    val pArgb = primaryColor.toArgb()
    val sArgb = secondaryColor.toArgb()
    val key = (pArgb.toLong() shl 32) or (sArgb.toLong() and 0xFFFFFFFFL)
    cardGlowCache.get(key)?.let { return it }

    val w = 128
    val h = 84
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(bmp)
    val cx = w / 2f
    val cy = h / 2f

    fun withA(argb: Int, a: Float): Int = (argb and 0x00FFFFFF) or (((a * 255f).toInt().coerceIn(0, 255)) shl 24)

    c.save()
    if (sArgb != pArgb) {
        // Dos focos 100% simétricos (42% / 58%) con radio 42%:
        // el pico luminoso se mantiene hasta el borde real de la tarjeta (~58% del radio)
        // y cae suavemente de 0.52 -> 0.24 -> 0.06 -> 0.00 fuera de la tarjeta (sin manchar vecinas ni cortes).
        val rX = w * 0.42f
        val scaleY = (h * 0.48f) / rX
        c.scale(1f, scaleY, cx, cy)
        val leftX = w * 0.42f
        val rightX = w * 0.58f
        val pPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.DITHER_FLAG).apply {
            shader = AndroidRadialGradient(
                leftX,
                cy,
                rX,
                intArrayOf(
                    withA(pArgb, 0.55f),
                    withA(pArgb, 0.50f),
                    withA(pArgb, 0.24f),
                    withA(pArgb, 0.06f),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.56f, 0.74f, 0.89f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
        }
        val sPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.DITHER_FLAG).apply {
            shader = AndroidRadialGradient(
                rightX,
                cy,
                rX,
                intArrayOf(
                    withA(sArgb, 0.55f),
                    withA(sArgb, 0.50f),
                    withA(sArgb, 0.24f),
                    withA(sArgb, 0.06f),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.56f, 0.74f, 0.89f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
        }
        c.drawCircle(leftX, cy, rX, pPaint)
        c.drawCircle(rightX, cy, rX, sPaint)
    } else {
        // Color único centrado exactamente en (cx, cy) con el mismo perfil luminoso desde el borde.
        val rX = w * 0.48f
        val scaleY = (h * 0.48f) / rX
        c.scale(1f, scaleY, cx, cy)
        val pPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.DITHER_FLAG).apply {
            shader = AndroidRadialGradient(
                cx,
                cy,
                rX,
                intArrayOf(
                    withA(pArgb, 0.58f),
                    withA(pArgb, 0.52f),
                    withA(pArgb, 0.24f),
                    withA(pArgb, 0.06f),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.56f, 0.74f, 0.89f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
        }
        c.drawCircle(cx, cy, rX, pPaint)
    }
    c.restore()

    val hw = runCatching { bmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
    val out = if (hw != null) {
        bmp.recycle()
        hw.asImageBitmap()
    } else {
        bmp.asImageBitmap()
    }
    cardGlowCache.put(key, out)
    return out
}

/**
 * Desplazamiento amortiguado estilo tvOS para filas y cuadrículas: mantiene un margen cómodo
 * para que las tarjetas entren y salgan con fluidez sin saltos secos.
 */
@OptIn(ExperimentalFoundationApi::class)
internal object TvSmoothBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val leadingTarget = containerSize * 0.16f
        val trailingLimit = containerSize * 0.84f
        return when {
            offset < leadingTarget -> offset - leadingTarget
            offset + size > trailingLimit -> (offset + size) - trailingLimit
            else -> 0f
        }
    }
}

/**
 * Componente unificado de tarjeta de aplicación para Inicio y Aplicaciones:
 *  - Borde luminoso en degradado (primario -> secundario, ej. Jellyfin violeta + cian).
 *  - Resplandor exterior por capas redondeadas (drawRoundRect) SIN cortes cuadrados y SIN manchar el interior.
 *  - Escalado spring suave acelerado en graphicsLayer.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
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
    onAccentColor: Color = TvColors.OnAccent,
) {
    val cornerDp = style.cornerDp.dp
    val shape = RoundedCornerShape(cornerDp)
    var isFocused by remember { mutableStateOf(false) }
    var lastLongClickAt by remember { mutableLongStateOf(0L) }
    val active = isFocused || isMoving

    val scale = animateFloatAsState(
        targetValue = if (isMoving) 1.10f else if (isFocused) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
        label = "dockCardScale",
    )
    val glowStrength = animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(140),
        label = "dockCardGlow",
    )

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
                    // Halo dual pre-horneado en textura HARDWARE: 1 solo blit bilineal por frame (0 shaders radiales en GPU).
                    // spreadX = 16.dp mantiene el desvanecimiento final a alpha 0 antes de tocar tarjetas vecinas;
                    // spreadY = 26.dp da un resplandor vertical más rico sin llegar al borde del padding (36.dp).
                    val spreadX = 16.dp.toPx().toInt()
                    val spreadY = 26.dp.toPx().toInt()
                    val glowBitmap = getOrBakeCardGlow(primaryColor, secondaryColor)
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
                        if (g > 0.01f) {
                            drawImage(
                                image = glowBitmap,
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
                                color = TvColors.SubtleBorder,
                                cornerRadius = borderRadius,
                                style = idleStroke,
                            )
                        }
                    }
                },
        ) {
            Surface(
                onClick = {
                    val elapsed = SystemClock.uptimeMillis() - lastLongClickAt
                    if (elapsed > 500L) {
                        TvDiagLog.action("cardClick", "pkg=${app.packageName}")
                        onClick(app)
                    } else {
                        TvDiagLog.action("cardClickSuppressed", "pkg=${app.packageName} elapsedMs=$elapsed")
                    }
                },
                onLongClick = {
                    lastLongClickAt = SystemClock.uptimeMillis()
                    TvDiagLog.action("cardLongClick", "pkg=${app.packageName}")
                    onMenu(app)
                },
                modifier = modifier
                    .fillMaxSize()
                    .onFocusChanged {
                        isFocused = it.isFocused
                        if (it.isFocused) onFocused(app)
                    }
                    .onKeyEvent { e ->
                        if (e.type == KeyEventType.KeyUp && e.key == Key.Menu) {
                            onMenu(app)
                            true
                        } else {
                            false
                        }
                    },
                shape = ClickableSurfaceDefaults.shape(shape),
                // Fondo opaco oscuro para impedir que el aura trasera aclare o manche el interior de la tarjeta.
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = CardBaseDark,
                    focusedContainerColor = CardBaseDark,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                border = ClickableSurfaceDefaults.border(
                    border = Border.None,
                    focusedBorder = Border.None,
                ),
            ) {
                Box(Modifier.fillMaxSize()) {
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
                                .background(Brush.linearGradient(listOf(TvColors.Surface3, TvColors.Surface1))),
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
        }
        Text(
            text = app.label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (active) Color.White else Color.White.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDock(
    apps: List<TvAppInfo>,
    style: IconContainerStyle,
    colorCache: Map<String, Pair<Color, Color>>,
    firstItemFocus: FocusRequester,
    resolveUpFocus: () -> FocusRequester,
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
    var lastFocusedKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(homeTick) {
        if (homeTick > 0 && apps.isNotEmpty() && movingPackage == null) {
            listState.animateScrollToItem(0)
            withFrameNanos { }
            val firstKey = apps.first().key
            lastFocusedKey = firstKey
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
                val isMoving = app.packageName == movingPackage
                val attachDockFocus = if (lastFocusedKey != null) app.key == lastFocusedKey else index == 0
                val (primary, secondary) = colorCache[app.packageName]
                    ?: (Color(app.accentColor) to Color(app.accentSecondaryColor))

                val baseMod = Modifier
                    .focusRequester(itemRequester)
                    .then(if (attachDockFocus) Modifier.focusRequester(firstItemFocus) else Modifier)
                    .then(if (!isMoving) Modifier.focusProperties { up = resolveUpFocus() } else Modifier)
                    .onPreviewKeyEvent { e ->
                        if (isMoving) {
                            when {
                                e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft -> {
                                    onMove(app.packageName, -1)
                                    true
                                }
                                e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight -> {
                                    onMove(app.packageName, +1)
                                    true
                                }
                                e.type == KeyEventType.KeyDown && (e.key == Key.DirectionUp || e.key == Key.DirectionDown) -> {
                                    true
                                }
                                e.type == KeyEventType.KeyUp && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.Back) -> {
                                    onStopMoving()
                                    true
                                }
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
                        lastFocusedKey = it.key
                        onFocused(it)
                    },
                    onClick = { if (isMoving) onStopMoving() else onClick(it) },
                    onMenu = { if (!isMoving) onMenu(it) },
                    modifier = baseMod,
                    isMoving = isMoving,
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
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvSmoothBringIntoViewSpec) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(CARD_WIDTH),
            modifier = modifier,
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 34.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            items(apps, key = { it.key }) { app ->
                val (primary, secondary) = colorCache[app.packageName]
                    ?: (Color(app.accentColor) to Color(app.accentSecondaryColor))
                AppDockCard(
                    app = app,
                    style = style,
                    primaryColor = primary,
                    secondaryColor = secondary,
                    onFocused = onFocused,
                    onClick = onClick,
                    onMenu = onMenu,
                    modifier = if (app === apps.first()) Modifier.focusRequester(firstItemFocus) else Modifier,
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
