package dev.azagra.tvlauncher.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.TvPreviewItem
import dev.azagra.tvlauncher.data.TvPreviewState
import dev.azagra.tvlauncher.ui.theme.DynamicAccentTokens
import dev.azagra.tvlauncher.ui.theme.TvColors

private val HERO_HEIGHT = 224.dp
private val POSTER_HEIGHT = 152.dp

/** Contenedor superior cinematográfico: novedades / continuar viendo de la app enfocada, o hero a todo el ancho como fallback. */
@Composable
fun PreviewHero(
    state: TvPreviewState,
    accent: DynamicAccentTokens,
    focusedAppIcon: ImageBitmap?,
    downFocus: FocusRequester,
    onItemClick: (TvPreviewItem) -> Unit,
    onOpenApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth().height(HERO_HEIGHT)) {
        AnimatedContent(
            targetState = state,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
            contentKey = { s ->
                when (s) {
                    TvPreviewState.Idle -> "idle"
                    TvPreviewState.Loading -> "loading"
                    is TvPreviewState.Content -> "content:${s.packageName}"
                    is TvPreviewState.FallbackBanner -> "banner:${s.packageName}"
                }
            },
            label = "previewHeroTransition",
        ) { target ->
            when (target) {
                TvPreviewState.Idle, TvPreviewState.Loading -> Box(Modifier.fillMaxSize())
                is TvPreviewState.Content -> ContentRow(target, accent, downFocus, onItemClick)
                is TvPreviewState.FallbackBanner -> FallbackHeroCard(target, accent, focusedAppIcon, downFocus, onOpenApp)
            }
        }
    }
}

@Composable
private fun ContentRow(
    state: TvPreviewState.Content,
    accent: DynamicAccentTokens,
    downFocus: FocusRequester,
    onItemClick: (TvPreviewItem) -> Unit,
) {
    val hasWatchNext = state.items.any { it.isWatchNext }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.padding(start = 44.dp, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent.buttonContainer),
            )
            Text(
                text = stringResource(if (hasWatchNext) R.string.preview_continue_watching else R.string.preview_latest),
                style = MaterialTheme.typography.titleMedium,
                color = TvColors.OnSurface,
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 44.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(state.items, key = { "${it.isWatchNext}-${it.id}" }) { item ->
                PreviewCard(item, accent, downFocus, onItemClick)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PreviewCard(
    item: TvPreviewItem,
    accent: DynamicAccentTokens,
    downFocus: FocusRequester,
    onClick: (TvPreviewItem) -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val context = LocalContext.current
    // Imagen opaca: RGB_565 (mitad de memoria que ARGB_8888).
    val request = remember(item.posterArtUri) {
        ImageRequest.Builder(context)
            .data(item.posterArtUri)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(false)
            .size(640, 360)
            .build()
    }
    Surface(
        onClick = { onClick(item) },
        modifier = Modifier
            .height(POSTER_HEIGHT)
            .aspectRatio(16f / 9f)
            .focusProperties { down = downFocus },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = TvColors.Surface2, focusedContainerColor = TvColors.Surface3),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvColors.SubtleBorder), shape = shape),
            focusedBorder = Border(BorderStroke(2.5.dp, TvColors.FocusBorder), shape = shape),
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.60f)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE007080B)))),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!item.subtitle.isNullOrBlank()) {
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = TvColors.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            item.playbackProgress?.let { p ->
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .background(Color(0x44FFFFFF)),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(accent.buttonContainer))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FallbackHeroCard(
    state: TvPreviewState.FallbackBanner,
    accent: DynamicAccentTokens,
    focusedAppIcon: ImageBitmap?,
    downFocus: FocusRequester,
    onOpenApp: (String) -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    val baseColor = accent.cardTint
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 44.dp, vertical = 8.dp)
            .clip(shape)
            .background(baseColor)
            .border(1.dp, TvColors.SubtleBorder, shape),
    ) {
        // Arte a la derecha integrado con un único degradado continuo a todo el ancho (sin corte vertical).
        val banner = state.banner
        if (banner != null) {
            Image(
                bitmap = banner,
                contentDescription = state.appLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.62f),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to baseColor,
                            0.38f to baseColor,
                            0.58f to baseColor.copy(alpha = 0.72f),
                            0.82f to Color.Transparent,
                            1.0f to Color.Transparent,
                        ),
                    ),
            )
        } else if (focusedAppIcon != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 56.dp)
                    .size(116.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(TvColors.Surface2.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = focusedAppIcon,
                    contentDescription = state.appLabel,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Contenido textual + botón pill dinámico en una sola línea a la izquierda.
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.52f)
                .padding(horizontal = 32.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = state.appLabel,
                style = MaterialTheme.typography.headlineMedium,
                color = TvColors.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            val pill = CircleShape
            Surface(
                onClick = { onOpenApp(state.packageName) },
                modifier = Modifier
                    .wrapContentWidth()
                    .focusProperties { down = downFocus },
                shape = ClickableSurfaceDefaults.shape(pill),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = accent.buttonContainer,
                    contentColor = accent.onButtonContainer,
                    focusedContainerColor = TvColors.OnSurface,
                    focusedContentColor = TvColors.Background,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(BorderStroke(2.dp, TvColors.FocusBorder), shape = pill),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = LocalContentColor.current,
                    )
                    Text(
                        text = stringResource(R.string.preview_open_app),
                        style = MaterialTheme.typography.titleMedium,
                        color = LocalContentColor.current,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
