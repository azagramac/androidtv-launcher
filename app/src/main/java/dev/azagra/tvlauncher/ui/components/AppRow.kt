package dev.azagra.tvlauncher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.IconContainerStyle
import dev.azagra.tvlauncher.data.TvAppInfo
import dev.azagra.tvlauncher.ui.theme.TvColors

private val CARD_WIDTH = 156.dp
private val CARD_HEIGHT = 88.dp

/**
 * Tarjeta 16:9 de aplicación: usa el banner oficial Leanback a sangre (sin doble caja),
 * o cae limpiamente a un fondo tonal con el icono redondeado centrado.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AppCard(
    app: TvAppInfo,
    style: IconContainerStyle,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(style.cornerDp.dp)
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.width(CARD_WIDTH),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            onClick = { onClick(app) },
            onLongClick = { onMenu(app) },
            modifier = modifier
                .size(width = CARD_WIDTH, height = CARD_HEIGHT)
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
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.SubtleBorder), shape = shape),
                focusedBorder = Border(BorderStroke(2.5.dp, TvColors.FocusBorder), shape = shape),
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
                        .background(
                            Brush.linearGradient(
                                listOf(TvColors.Surface3, TvColors.Surface1),
                            ),
                        ),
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
        }
        Text(
            text = app.label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isFocused) TvColors.OnSurface else TvColors.OnSurfaceVariant,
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
    firstItemFocus: FocusRequester,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 44.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        itemsIndexed(apps, key = { _, a -> a.key }) { index, app ->
            AppCard(
                app = app,
                style = style,
                onFocused = onFocused,
                onClick = onClick,
                onMenu = onMenu,
                modifier = if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier,
            )
        }
    }
}

@Composable
fun AppGrid(
    apps: List<TvAppInfo>,
    style: IconContainerStyle,
    firstItemFocus: FocusRequester,
    onFocused: (TvAppInfo) -> Unit,
    onClick: (TvAppInfo) -> Unit,
    onMenu: (TvAppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CARD_WIDTH),
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 44.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(apps, key = { it.key }) { app ->
            AppCard(
                app = app,
                style = style,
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
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onMove: (Int) -> Unit,
    onInfo: () -> Unit,
    onUninstall: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(360.dp)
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
            ActionRow(Icons.Rounded.PlayArrow, stringResource(R.string.action_open), { onDismiss(); onOpen() }, Modifier.focusRequester(first))
            ActionRow(
                Icons.Rounded.PushPin,
                stringResource(if (pinned) R.string.action_unpin else R.string.action_pin),
                { onTogglePin(); onDismiss() },
            )
            if (pinned) {
                ActionRow(Icons.Rounded.ChevronLeft, stringResource(R.string.action_move_left), { onMove(-1) })
                ActionRow(Icons.Rounded.ChevronRight, stringResource(R.string.action_move_right), { onMove(1) })
            }
            ActionRow(Icons.Rounded.Info, stringResource(R.string.action_app_info), { onDismiss(); onInfo() })
            ActionRow(Icons.Rounded.Delete, stringResource(R.string.action_uninstall), { onDismiss(); onUninstall() })
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}
