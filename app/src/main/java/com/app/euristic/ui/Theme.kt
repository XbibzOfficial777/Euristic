package com.app.euristic.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.euristic.R
import com.github.ajalt.colormath.hueOr
import com.github.ajalt.colormath.model.HSL
import com.github.ajalt.colormath.model.RGB
import com.github.ajalt.colormath.transform.interpolate
import com.materialkolor.PaletteStyle
import com.materialkolor.rememberDynamicColorScheme

val EmberRed = Color(0xFFFF2D00)
val EmberOrange = Color(0xFFFF6D00)
val EmberAmber = Color(0xFFFFA000)
val EmberYellow = Color(0xFFFFC400)
val GlassGreen = Color(0xFF34C759)

val EmberBrush: Brush = Brush.horizontalGradient(listOf(EmberRed, EmberOrange, EmberAmber))

/** Bundled UI font. CJK glyphs fall back to the system font automatically. */
val EuristicFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    Font(R.font.plus_jakarta_sans, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))),
)

val LocalReduceMotion = compositionLocalOf { false }

private val DarkScheme = darkColorScheme(
    primary = EmberOrange, onPrimary = Color.White,
    primaryContainer = Color(0xFF5C2400), onPrimaryContainer = Color(0xFFFFDCC7),
    secondary = EmberAmber, onSecondary = Color(0xFF3A2500),
    secondaryContainer = Color(0xFF4A3200), onSecondaryContainer = Color(0xFFFFE3B3),
    tertiary = EmberRed, onTertiary = Color.White,
    tertiaryContainer = Color(0xFF5C1400), onTertiaryContainer = Color(0xFFFFDAD2),
    error = Color(0xFFFFB4A8), onError = Color(0xFF5F1500),
    errorContainer = Color(0xFF8C2B12), onErrorContainer = Color(0xFFFFDAD2),
    background = Color(0xFF0B0705), onBackground = Color(0xFFF5ECE6),
    surface = Color(0xFF140D09), onSurface = Color(0xFFF5ECE6),
    surfaceVariant = Color(0xFF2A1D15), onSurfaceVariant = Color(0xFFD8C4B4),
    surfaceContainerLowest = Color(0xFF090504), surfaceContainerLow = Color(0xFF1A110B),
    surfaceContainer = Color(0xFF1E150F), surfaceContainerHigh = Color(0xFF2A1D15),
    surfaceContainerHighest = Color(0xFF37261A), surfaceBright = Color(0xFF3D2A1D),
    surfaceDim = Color(0xFF140D09), inverseSurface = Color(0xFFF5ECE6),
    inverseOnSurface = Color(0xFF2A1D15), inversePrimary = Color(0xFFB34A00),
    outline = Color(0xFF9A7B66), outlineVariant = Color(0xFF4A382A), scrim = Color.Black,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFFD64F00), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCC7), onPrimaryContainer = Color(0xFF3A1A00),
    secondary = Color(0xFF9A6200), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE3B3), onSecondaryContainer = Color(0xFF3A2500),
    tertiary = Color(0xFFC62800), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDAD2), onTertiaryContainer = Color(0xFF3D0A00),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFF8F2), onBackground = Color(0xFF221610),
    surface = Color(0xFFFFF8F2), onSurface = Color(0xFF221610),
    surfaceVariant = Color(0xFFF3E2D3), onSurfaceVariant = Color(0xFF5A4636),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFF2E6),
    surfaceContainer = Color(0xFFFBEEDF), surfaceContainerHigh = Color(0xFFF6E3CE),
    surfaceContainerHighest = Color(0xFFF0D9BE), surfaceBright = Color(0xFFFFF8F2),
    surfaceDim = Color(0xFFF0DCC8), inverseSurface = Color(0xFF37261A),
    inverseOnSurface = Color(0xFFFFEDE2), inversePrimary = EmberOrange,
    outline = Color(0xFF8A6D58), outlineVariant = Color(0xFFDCC3AC), scrim = Color.Black,
)

/**
 * Normalize an artwork/dynamic seed: Colormath HSL clamps saturation/lightness
 * (vivid but mid-tone, mirroring the old HCT chroma/tone clamp), then blends
 * toward white so dark artwork stays readable.
 */
fun normalizeSeed(seed: Color): Color {
    val hsl = RGB(seed.red, seed.green, seed.blue).toHSL()
    val clamped = HSL(
        hsl.hueOr(24f),
        hsl.s.coerceIn(0.45f, 0.95f),
        hsl.l.coerceIn(0.38f, 0.60f),
    ).toSRGB()
    val mixed = RGB(clamped.r, clamped.g, clamped.b).interpolate(RGB(1f, 1f, 1f), 0.06f).toSRGB()
    return Color(mixed.r, mixed.g, mixed.b)
}

private fun euristicTypography(fontFamily: FontFamily): Typography {
    fun style(weight: FontWeight, size: Int, line: Int) = TextStyle(
        fontFamily = fontFamily, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp,
    )
    return Typography(
        displayLarge = style(FontWeight.ExtraBold, 40, 44),
        displayMedium = style(FontWeight.ExtraBold, 34, 40),
        displaySmall = style(FontWeight.Bold, 30, 36),
        headlineLarge = style(FontWeight.ExtraBold, 30, 36),
        headlineMedium = style(FontWeight.Bold, 24, 30),
        headlineSmall = style(FontWeight.Bold, 20, 26),
        titleLarge = style(FontWeight.Bold, 20, 26),
        titleMedium = style(FontWeight.SemiBold, 16, 22),
        titleSmall = style(FontWeight.SemiBold, 14, 20),
        bodyLarge = style(FontWeight.Normal, 16, 24),
        bodyMedium = style(FontWeight.Normal, 14, 20),
        bodySmall = style(FontWeight.Normal, 12, 16),
        labelLarge = style(FontWeight.SemiBold, 14, 18),
        labelMedium = style(FontWeight.Medium, 12, 16),
        labelSmall = style(FontWeight.Medium, 11, 14),
    )
}

/**
 * Expressive Cupertino-leaning shapes. [Shapes.extraLarge] must stay a fixed
 * radius: Material3 uses it for dialogs and modal bottom sheets, so a percent
 * shape turns those wide surfaces into a giant circle that clips their text.
 * Capsule/percent shapes are only for narrow pill/lens surfaces (see
 * [LensShape]).
 */
private val EuristicShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun EuristicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    seedColor: Color? = null,
    fontFamily: FontFamily = EuristicFontFamily,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val normalizedSeed = remember(seedColor) { seedColor?.let(::normalizeSeed) }
    val colorScheme: ColorScheme = when {
        normalizedSeed != null -> rememberDynamicColorScheme(
            seedColor = normalizedSeed, isDark = darkTheme, style = PaletteStyle.Expressive,
        )
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkScheme
        else -> LightScheme
    }
    val typography = remember(fontFamily) { euristicTypography(fontFamily) }
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = colorScheme, typography = typography, shapes = EuristicShapes, content = content)
    }
}

/** CornerBasedShape required by backdrop lens() SDF (Kyant shapes unsupported there). */
val LensShape = RoundedCornerShape(percent = 50)
