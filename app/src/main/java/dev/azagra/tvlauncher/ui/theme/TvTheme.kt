package dev.azagra.tvlauncher.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Paleta OLED oscura + elevación tonal M3 (sin desenfoques en tiempo real: la Mali-G31 no los soporta a 60 FPS). */
object TvColors {
    val Background = Color(0xFF07080B)
    val Surface1 = Color(0xFF11141B)
    val Surface2 = Color(0xFF191D27)
    val Surface3 = Color(0xFF232937)
    val Accent = Color(0xFFA8C7FA)
    val OnAccent = Color(0xFF062E6F)
    val OnSurface = Color(0xFFF0F2F8)
    val OnSurfaceVariant = Color(0xFF9EA5B8)
    val FocusBorder = Color(0xF2FFFFFF)
    val SubtleBorder = Color(0x18FFFFFF)
    val Scrim = Color(0xB3040508)
    val AppsDarkBackground = Color(0xFF4C4B39)
    val AppsLightBackground = Color(0xFF9D9C9D)
}

@Immutable
data class DynamicAccentTokens(
    val glow: Color,
    val buttonContainer: Color,
    val onButtonContainer: Color,
    val cardTint: Color,
)

/** Deriva tonos dinámicos con contraste garantizado a partir del color extraído por Palette. */
fun dynamicAccentTokens(accent: Color): DynamicAccentTokens {
    // Si el color es demasiado oscuro para un botón/barra, lo aclaramos hacia blanco manteniendo el matiz.
    val lum = accent.luminance()
    val button = when {
        lum < 0.14f -> lerp(accent, Color.White, 0.52f)
        lum < 0.28f -> lerp(accent, Color.White, 0.28f)
        else -> accent
    }
    val onButton = if (button.luminance() > 0.42f) Color(0xFF080B12) else Color(0xFFF8FAFF)
    val cardTint = lerp(TvColors.Surface1, accent, 0.16f)
    return DynamicAccentTokens(
        glow = accent,
        buttonContainer = button,
        onButtonContainer = onButton,
        cardTint = cardTint,
    )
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
    surfaceContainerHighest = Color(0xFF2C3244),
)

private val TvTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.15.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TvColorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = TvTypography,
        content = content,
    )
}
