package dev.azagra.tvlauncher.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Paleta OLED oscura + elevación tonal M3 (sin desenfoques en tiempo real: la Mali-G31 no los soporta a 60 FPS). */
object TvColors {
    val Background = Color(0xFF07080B)
    val Surface1 = Color(0xFF111319)
    val Surface2 = Color(0xFF181B24)
    val Surface3 = Color(0xFF222633)
    val Accent = Color(0xFFA8C7FA)
    val OnAccent = Color(0xFF062E6F)
    val OnSurface = Color(0xFFE3E6EF)
    val OnSurfaceVariant = Color(0xFF9AA0B2)
    val FocusBorder = Color(0xE6FFFFFF)
}

private val TvColorScheme = darkColorScheme(
    primary = TvColors.Accent,
    onPrimary = TvColors.OnAccent,
    background = TvColors.Background,
    onBackground = TvColors.OnSurface,
    surface = TvColors.Background,
    onSurface = TvColors.OnSurface,
    onSurfaceVariant = TvColors.OnSurfaceVariant,
    surfaceContainerLowest = TvColors.Background,
    surfaceContainerLow = TvColors.Surface1,
    surfaceContainer = TvColors.Surface2,
    surfaceContainerHigh = TvColors.Surface3,
    surfaceContainerHighest = Color(0xFF2C3142),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TvColorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography(),
        content = content,
    )
}
