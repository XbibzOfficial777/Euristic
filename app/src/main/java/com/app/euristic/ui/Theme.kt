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

// Solid Tonal Espresso / Copper design system (reference: menu screenshot)
val TonalCopper = Color(0xFFE67E45)
val TonalOnCopper = Color(0xFF1C0B03)
val TonalGround = Color(0xFF120E0C)
val TonalInk = Color(0xFFF4EFEA)
val TonalMuted = Color(0xFFAFA49C)
val TonalSurfaceLowest = Color(0xFF0C0908)
val TonalSurfaceLow = Color(0xFF181311)
val TonalSurfaceContainer = Color(0xFF211C19)
val TonalSurfaceHigh = Color(0xFF2B2420)
val TonalSurfaceHighest = Color(0xFF352D28)
val TonalOutline = Color(0xFF544841)
val TonalHairline = Color(0xFF302925)
val TonalSuccess = Color(0xFF4CAF7D)
val TonalWarning = Color(0xFFE5A93C)
val TonalError = Color(0xFFE85D4A)

// Legacy aliases retained so existing callers keep compiling cleanly.
val EmberRed = TonalCopper
val EmberOrange = Color(0xFFD96A32)
val EmberAmber = Color(0xFFE5A93C)
val EmberYellow = Color(0xFFFFD4BD)
val GlassGreen = TonalSuccess

val EmberBrush: Brush = Brush.horizontalGradient(listOf(TonalCopper, EmberAmber))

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
    // Solid warm espresso-charcoal tonal palette matching the menu reference:
    // zero liquid glass, zero neon, calm hierarchy with muted copper accent.
    primary = TonalCopper, onPrimary = TonalOnCopper,
    primaryContainer = Color(0xFF3B1E11), onPrimaryContainer = Color(0xFFFFD4BD),
    secondary = Color(0xFFD7CCC4), onSecondary = Color(0xFF231D1A),
    secondaryContainer = Color(0xFF2B2420), onSecondaryContainer = Color(0xFFEAE1DA),
    tertiary = TonalMuted, onTertiary = Color(0xFF231D1A),
    tertiaryContainer = Color(0xFF2B2420), onTertiaryContainer = Color(0xFFEAE1DA),
    error = TonalError, onError = Color(0xFF290703),
    errorContainer = Color(0xFF3A1512), onErrorContainer = Color(0xFFFFDAD2),
    background = TonalGround, onBackground = TonalInk,
    surface = TonalGround, onSurface = TonalInk,
    surfaceVariant = TonalSurfaceHighest, onSurfaceVariant = TonalMuted,
    surfaceContainerLowest = TonalSurfaceLowest, surfaceContainerLow = TonalSurfaceLow,
    surfaceContainer = TonalSurfaceContainer, surfaceContainerHigh = TonalSurfaceHigh,
    surfaceContainerHighest = TonalSurfaceHighest, surfaceBright = Color(0xFF3E3530),
    surfaceDim = TonalGround, inverseSurface = TonalInk,
    inverseOnSurface = Color(0xFF231D1A), inversePrimary = Color(0xFF8C3F19),
    outline = TonalOutline, outlineVariant = TonalHairline, scrim = TonalSurfaceLowest,
)

// Light scheme with real contrast (verdict: tema terang pucat):
// background a step deeper so white cards separate, secondary text
// #55565C (~7:1 on the background, was #6E6E73 ~4.6:1), outlines and
// container steps darkened so hairlines/chips stay visible outdoors.
private val LightScheme = lightColorScheme(
    // Warm parchment tonal light counterpart (solid, no glass).
    primary = Color(0xFFC25E2B), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDEC9), onPrimaryContainer = Color(0xFF3B1E11),
    secondary = Color(0xFF594D46), onSecondary = Color.White,
    secondaryContainer = Color(0xFFECE4DC), onSecondaryContainer = Color(0xFF1F1916),
    tertiary = Color(0xFF7D5A47), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECE4DC), onTertiaryContainer = Color(0xFF1F1916),
    error = Color(0xFFC43D2D), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5F0EB), onBackground = Color(0xFF1C1512),
    surface = Color(0xFFF5F0EB), onSurface = Color(0xFF1C1512),
    surfaceVariant = Color(0xFFE6DDD4), onSurfaceVariant = Color(0xFF665A52),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAF6F2),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF0EAE3),
    surfaceContainerHighest = Color(0xFFE4DBD2), surfaceBright = Color.White,
    surfaceDim = Color(0xFFE6DDD4), inverseSurface = Color(0xFF28211D),
    inverseOnSurface = TonalInk, inversePrimary = TonalCopper,
    outline = Color(0xFF8F8278), outlineVariant = Color(0xFFD6CCC2), scrim = Color.Black,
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
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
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

/** Capsule pill shape used by navbar, buttons, and compact tonal controls. */
val LensShape = RoundedCornerShape(percent = 50)
