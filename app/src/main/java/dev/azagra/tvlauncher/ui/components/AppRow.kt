package dev.azagra.tvlauncher.ui.components

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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

/**
 * Capa 3: Tarjeta de aplicación del dock con aura luminosa trasera (radialGradient en drawBehind),
 * escalado spring expresivo y borde reactivo al color dominante de cada icono.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AppDockCard(
    app: TvAppInfo,
    style: IconContainerStyle,
    appColor: Color,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
    isMoving: Boolean = false,
    onAccentColor: Color = TvColors.OnAccent,
) {
    val shape = RoundedCornerShape(style.cornerDp.dp)
    var isFocused by remember { mutableStateOf(false) }
    var lastLongClickAt by remember { mutableLongStateOf(0L) }
    val active = isFocused || isMoving

    val scale = animateFloatAsState(
        targetValue = if (isMoving) 1.10f else if (isFocused) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "dockCardScale",
    )
    val glowAlpha = animateFloatAsState(
        targetValue = if (active) 0.48f else 0f,
        animationSpec = tween(260),
        label = "dockCardGlow",
    )
    val luminousBorder = animateColorAsState(
        targetValue = if (active) lerp(appColor, Color.White, 0.35f) else TvColors.SubtleBorder,
        animationSpec = tween(300),
        label = "dockCardBorder",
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
                .drawBehind {
                    val alpha = glowAlpha.value
                    if (alpha > 0.01f) {
                        // Resplandor elíptico que cae completamente a Color.Transparent dentro del área sin cortes rectos.
                        val spreadX = 28.dp.toPx()
                        val spreadY = 26.dp.toPx()
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radiusX = (size.width / 2f) + spreadX
                        val scaleY = ((size.height / 2f) + spreadY) / radiusX
                        withTransform({
                            scale(scaleX = 1f, scaleY = scaleY, pivot = center)
                        }) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0.0f to appColor.copy(alpha = alpha),
                                    0.52f to appColor.copy(alpha = alpha * 0.48f),
                                    0.80f to appColor.copy(alpha = alpha * 0.14f),
                                    1.0f to Color.Transparent,
                                    center = center,
                                    radius = radiusX,
                                ),
                                radius = radiusX,
                                center = center,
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
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = TvColors.Surface2,
                    focusedContainerColor = TvColors.Surface3,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                border = ClickableSurfaceDefaults.border(
                    border = Border(
                        BorderStroke(if (active) 2.5.dp else 1.dp, luminousBorder.value),
                        shape = shape,
                    ),
                    focusedBorder = Border(
                        BorderStroke(2.5.dp, luminousBorder.value),
                        shape = shape,
                    ),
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
                                    .background(appColor)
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

@Composable
fun AppDock(
    apps: List<TvAppInfo>,
    style: IconContainerStyle,
    colorCache: Map<String, Color>,
    firstItemFocus: FocusRequester,
    upFocus: FocusRequester?,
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
            listState.scrollToItem(0)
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
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
            if (!visible) {
                listState.animateScrollToItem(maxOf(0, targetIdx - 1))
                withFrameNanos { }
            }
            if (runCatching { requesters[targetKey]?.requestFocus() }.isFailure) {
                listState.scrollToItem(targetIdx)
                withFrameNanos { }
                val res = runCatching { requesters[targetKey]?.requestFocus() }
                TvDiagLog.focus("dockFocusFallback", "targetIdx=$targetIdx ok=${res.isSuccess}")
            }
        }
    }

    LazyRow(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 34.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(apps, key = { _, a -> a.key }) { index, app ->
            val itemRequester = remember(app.key) {
                requesters.getOrPut(app.key) { FocusRequester() }
            }
            val isMoving = app.packageName == movingPackage
            val attachDockFocus = if (lastFocusedKey != null) app.key == lastFocusedKey else index == 0
            val appColor = colorCache[app.packageName] ?: Color(app.accentColor)

            val baseMod = Modifier
                .focusRequester(itemRequester)
                .then(if (attachDockFocus) Modifier.focusRequester(firstItemFocus) else Modifier)
                .then(if (upFocus != null && !isMoving) Modifier.focusProperties { up = upFocus } else Modifier)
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
                                if (index > 0) focusIndex(index - 1)
                                true
                            }
                            Key.DirectionRight -> {
                                if (index < apps.lastIndex) focusIndex(index + 1)
                                true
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
                appColor = appColor,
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

@Composable
fun AppGrid(
    apps: List<TvAppInfo>,
    style: IconContainerStyle,
    colorCache: Map<String, Color>,
    firstItemFocus: FocusRequester,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CARD_WIDTH),
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        items(apps, key = { it.key }) { app ->
            AppDockCard(
                app = app,
                style = style,
                appColor = colorCache[app.packageName] ?: Color(app.accentColor),
                onFocused = onFocused,
                onClick = onClick,
                onMenu = onMenu,
                modifier = if (app === apps.first()) Modifier.focusRequester(firstItemFocus) else Modifier,
            )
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
