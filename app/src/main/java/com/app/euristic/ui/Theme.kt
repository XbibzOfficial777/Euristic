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
    // v1.1.0 UI parity (video pixel sampling): near-black blue-gray
    // #0D1114 background, #171B1E-#1C2023 cards, white text. Brown/maroon
    // appears only as dynamic artwork tint painted by RootScreen.
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = Color(0xFF3A3A3C), onPrimaryContainer = Color.White,
    secondary = Color(0xFFE5E5EA), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2C2C2E), onSecondaryContainer = Color(0xFFF2F2F7),
    tertiary = Color(0xFF9AA0A6), onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF2C2C2E), onTertiaryContainer = Color(0xFFF2F2F7),
    error = Color(0xFFFF453A), onError = Color.White,
    errorContainer = Color(0xFF3A1512), onErrorContainer = Color(0xFFFFDAD2),
    background = Color(0xFF0D1114), onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF0D1114), onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF23282D), onSurfaceVariant = Color(0xFF9AA0A6),
    surfaceContainerLowest = Color(0xFF090C0E), surfaceContainerLow = Color(0xFF12161A),
    surfaceContainer = Color(0xFF171B1E), surfaceContainerHigh = Color(0xFF1C2023),
    surfaceContainerHighest = Color(0xFF23282D), surfaceBright = Color(0xFF2E343A),
    surfaceDim = Color(0xFF0D1114), inverseSurface = Color(0xFFF2F2F7),
    inverseOnSurface = Color(0xFF1C1C1E), inversePrimary = Color.Black,
    outline = Color(0xFF3A4147), outlineVariant = Color(0xFF23282D), scrim = Color.Black,
)

// Light scheme with real contrast (verdict: tema terang pucat):
// background a step deeper so white cards separate, secondary text
// #55565C (~7:1 on the background, was #6E6E73 ~4.6:1), outlines and
// container steps darkened so hairlines/chips stay visible outdoors.
private val LightScheme = lightColorScheme(
    primary = Color.Black, onPrimary = Color.White,
    primaryContainer = Color(0xFFD9DAE0), onPrimaryContainer = Color(0xFF111114),
    secondary = Color(0xFF3A3A3C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E4EA), onSecondaryContainer = Color(0xFF111114),
    tertiary = Color(0xFFB33E00), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE3E4EA), onTertiaryContainer = Color(0xFF111114),
    error = Color(0xFFC4000F), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFE9EAF0), onBackground = Color(0xFF000000),
    surface = Color(0xFFE9EAF0), onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFD9DAE0), onSurfaceVariant = Color(0xFF55565C),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F7FA),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF0F0F5),
    surfaceContainerHighest = Color(0xFFDEDFE6), surfaceBright = Color.White,
    surfaceDim = Color(0xFFD9DAE0), inverseSurface = Color(0xFF1C1C1E),
    inverseOnSurface = Color(0xFFF2F2F7), inversePrimary = Color.Black,
    outline = Color(0xFF8E8E93), outlineVariant = Color(0xFFC2C3CC), scrim = Color.Black,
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

/** Light-theme seed: darker + less saturated so dynamic primaries keep
 *  contrast on white surfaces instead of washing out. */
fun normalizeSeedLight(seed: Color): Color {
    val hsl = RGB(seed.red, seed.green, seed.blue).toHSL()
    val clamped = HSL(
        hsl.hueOr(24f),
        hsl.s.coerceIn(0.25f, 0.60f),
        hsl.l.coerceIn(0.28f, 0.42f),
    ).toSRGB()
    return Color(clamped.r, clamped.g, clamped.b)
}

private fun euristicTypography(fontFamily: FontFamily): Typography {
    fun style(weight: FontWeight, size: Int, line: Int) = TextStyle(
        fontFamily = fontFamily, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp,
    )
    return Typography(
        displayLarge = style(FontWeight.ExtraBold, 40, 44),
        displayMedium = style(FontWeight.ExtraBold, 34, 40),
        displaySmall = style(FontWeight.Bold, 30, 36),
        headlineLarge = style(FontWeight.Bold, 28, 34),
        headlineMedium = style(FontWeight.Bold, 22, 28),
        headlineSmall = style(FontWeight.Bold, 20, 26),
        titleLarge = style(FontWeight.SemiBold, 20, 25),
        titleMedium = style(FontWeight.Normal, 17, 22),
        titleSmall = style(FontWeight.SemiBold, 14, 20),
        bodyLarge = style(FontWeight.Normal, 17, 23),
        bodyMedium = style(FontWeight.Normal, 15, 20),
        bodySmall = style(FontWeight.Normal, 13, 17),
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
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun EuristicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    seedColor: Color? = null,
    fontFamily: FontFamily = EuristicFontFamily,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // System-wide animations off (animator duration scale 0) is a
    // reduce-motion signal too: frame-clock loops (streak flame, EQ
    // bars, poster float) ignore the animator scale, so without this
    // they redraw every vsync forever on a device/emulator whose user
    // explicitly disabled animation -- pure CPU/battery burn, and on
    // swiftshader it saturates the emulator (KVM API35 52186987279:
    // Pixel Launcher ANR from boot, emulator died at flame/metrics).
    val systemAnimationsOff = remember(context) { systemAnimatorDisabled(context) }
    val effectiveReduceMotion = reduceMotion || systemAnimationsOff
    // Light theme gets a darker, calmer seed: the dark-theme clamp
    // (lightness .38-.60, saturation to .95) produced pale saturated
    // primaries (yellow buttons/sliders) on white.
    val normalizedSeed = remember(seedColor, darkTheme) {
        seedColor?.let { if (darkTheme) normalizeSeed(it) else normalizeSeedLight(it) }
    }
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
    // One long-press-drag session for the whole app (one context menu at
    // a time); provided here so source rows and the menu overlay, which
    // live in different subtrees, share it. See ContextDrag.kt.
    val contextDrag = remember { ContextMenuDragState() }
    CompositionLocalProvider(
        LocalReduceMotion provides effectiveReduceMotion,
        LocalContextDrag provides contextDrag,
    ) {
        MaterialTheme(colorScheme = colorScheme, typography = typography, shapes = EuristicShapes, content = content)
    }
}

/** CornerBasedShape required by backdrop lens() SDF (Kyant shapes unsupported there). */
val LensShape = RoundedCornerShape(percent = 50)
