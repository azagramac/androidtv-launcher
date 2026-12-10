package dev.azagra.tvlauncher.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.TvPreviewItem
import dev.azagra.tvlauncher.data.TvPreviewState
import dev.azagra.tvlauncher.ui.theme.TvColors

private val HERO_HEIGHT = 250.dp
private val POSTER_HEIGHT = 169.dp

/** Contenedor superior: novedades / continuar viendo de la app enfocada, o tarjeta de banner como fallback. */
@Composable
fun PreviewHero(
    state: TvPreviewState,
    onItemClick: (TvPreviewItem) -> Unit,
    onOpenApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth().height(HERO_HEIGHT)) {
        when (state) {
            TvPreviewState.Idle, TvPreviewState.Loading -> Unit
            is TvPreviewState.Content -> ContentRow(state, onItemClick)
            is TvPreviewState.FallbackBanner -> FallbackCard(state, onOpenApp)
        }
    }
}

@Composable
private fun ContentRow(state: TvPreviewState.Content, onItemClick: (TvPreviewItem) -> Unit) {
    val hasWatchNext = state.items.any { it.isWatchNext }
    Column {
        Text(
            text = stringResource(if (hasWatchNext) R.string.preview_continue_watching else R.string.preview_latest),
            style = MaterialTheme.typography.titleMedium,
            color = TvColors.OnSurfaceVariant,
            modifier = Modifier.padding(start = 48.dp, bottom = 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(state.items, key = { "${it.isWatchNext}-${it.id}" }) { item ->
                PreviewCard(item, onItemClick)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PreviewCard(item: TvPreviewItem, onClick: (TvPreviewItem) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val context = LocalContext.current
    // Imagen opaca: RGB_565 (mitad de memoria que ARGB_8888). Aviso: RGB_565 desactiva el bitmap HARDWARE en esta petición.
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
        modifier = Modifier.height(POSTER_HEIGHT).aspectRatio(16f / 9f),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = TvColors.Surface2, focusedContainerColor = TvColors.Surface3),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, TvColors.FocusBorder), shape = shape)),
    ) {
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Gradiente tonal inferior para legibilidad (sin blur).
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC07080B)))),
            )
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 16.dp),
            )
            item.playbackProgress?.let { p ->
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x55FFFFFF)),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(TvColors.Accent))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FallbackCard(state: TvPreviewState.FallbackBanner, onOpenApp: (String) -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = Modifier
            .padding(horizontal = 48.dp, vertical = 12.dp)
            .clip(shape)
            .background(TvColors.Surface1)
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        val banner = state.banner
        if (banner != null) {
            Image(
                bitmap = banner,
                contentDescription = state.appLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier.height(POSTER_HEIGHT - 32.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(state.appLabel, style = MaterialTheme.typography.headlineMedium, color = TvColors.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val pill = RoundedCornerShape(50)
            Surface(
                onClick = { onOpenApp(state.packageName) },
                modifier = Modifier.width(200.dp),
                shape = ClickableSurfaceDefaults.shape(pill),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = TvColors.Accent,
                    contentColor = TvColors.OnAccent,
                    focusedContainerColor = TvColors.OnSurface,
                    focusedContentColor = TvColors.Background,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            ) {
                Row(
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = androidx.tv.material3.LocalContentColor.current,
                    )
                    Text(
                        stringResource(R.string.preview_open_app),
                        style = MaterialTheme.typography.titleMedium,
                        color = androidx.tv.material3.LocalContentColor.current,
                    )
                }
            }
        }
    }
}
