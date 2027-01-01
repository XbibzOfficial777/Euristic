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

// Euristic Atelier — Deep Obsidian & Emerald-Gold design system.
// Completely distinct from Auvalys (no neon lime, royal blue, harsh red, or pure #000).
val AtelierGround = Color(0xFF0B1014)
val AtelierSurfaceLow = Color(0xFF11181F)
val AtelierSurfaceCard = Color(0xFF162028)
val AtelierSurfaceHigh = Color(0xFF1E2B35)
val AtelierSurfaceActive = Color(0xFF273743)
val AtelierHairline = Color(0xFF24323D)
val AtelierInk = Color(0xFFF1F5F9)
val AtelierMuted = Color(0xFF94A3B8)

val AtelierTeal = Color(0xFF2DD4BF)
val AtelierOnTeal = Color(0xFF042F2E)
val AtelierGold = Color(0xFFF5B971)
val AtelierOnGold = Color(0xFF3B1D06)
val AtelierIndigo = Color(0xFF818CF8)
val AtelierOnIndigo = Color(0xFF1E1B4B)
val AtelierEmerald = Color(0xFF064E3B)

// Atmospheric non-neon story backgrounds for Kilas balik ("Putar ceritanya").
val AtelierStoryPalette: List<Color> = listOf(
    Color(0xFF0F172A),
    Color(0xFF064E3B),
    Color(0xFF451A03),
    Color(0xFF312E81),
    Color(0xFF134E4A),
)

// Legacy token aliases remapped to Atelier so every existing screen inherits the new identity.
val EmberRed = AtelierTeal
val EmberOrange = AtelierGold
val EmberAmber = AtelierIndigo
val EmberYellow = AtelierGold
val GlassGreen = AtelierTeal


// Solid-tonal token names retained as Atelier aliases (navbar/slider/switch/seekbar callers).
val TonalCopper = AtelierTeal
val TonalOnCopper = AtelierOnTeal
val TonalGround = AtelierGround
val TonalInk = AtelierInk
val TonalMuted = AtelierMuted
val TonalSurfaceLowest = Color(0xFF070B0E)
val TonalSurfaceLow = AtelierSurfaceLow
val TonalSurfaceContainer = AtelierSurfaceCard
val TonalSurfaceHigh = AtelierSurfaceHigh
val TonalSurfaceHighest = AtelierSurfaceActive
val TonalOutline = Color(0xFF334452)
val TonalHairline = AtelierHairline
val TonalSuccess = Color(0xFF34D399)
val TonalWarning = AtelierGold
val TonalError = Color(0xFFF87171)

val EmberBrush: Brush = Brush.horizontalGradient(listOf(AtelierTeal, AtelierGold, AtelierIndigo))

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
    primary = AtelierTeal, onPrimary = AtelierOnTeal,
    primaryContainer = AtelierSurfaceActive, onPrimaryContainer = AtelierInk,
    secondary = AtelierGold, onSecondary = AtelierOnGold,
    secondaryContainer = AtelierSurfaceHigh, onSecondaryContainer = AtelierInk,
    tertiary = AtelierIndigo, onTertiary = AtelierOnIndigo,
    tertiaryContainer = AtelierSurfaceHigh, onTertiaryContainer = AtelierInk,
    error = Color(0xFFF87171), onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF3F1D21), onErrorContainer = Color(0xFFFECACA),
    background = AtelierGround, onBackground = AtelierInk,
    surface = AtelierGround, onSurface = AtelierInk,
    surfaceVariant = AtelierSurfaceHigh, onSurfaceVariant = AtelierMuted,
    surfaceContainerLowest = Color(0xFF070B0E), surfaceContainerLow = AtelierSurfaceLow,
    surfaceContainer = AtelierSurfaceCard, surfaceContainerHigh = AtelierSurfaceHigh,
    surfaceContainerHighest = AtelierSurfaceActive, surfaceBright = Color(0xFF314452),
    surfaceDim = AtelierGround, inverseSurface = Color(0xFFF4F7F9),
    inverseOnSurface = AtelierGround, inversePrimary = Color(0xFF0F766E),
    outline = Color(0xFF334452), outlineVariant = AtelierHairline, scrim = Color(0xFF040709),
)

// Light scheme with real contrast (verdict: tema terang pucat):
// background a step deeper so white cards separate, secondary text
// #55565C (~7:1 on the background, was #6E6E73 ~4.6:1), outlines and
// container steps darkened so hairlines/chips stay visible outdoors.
private val LightScheme = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFFB45309), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFEF3C7), onSecondaryContainer = Color(0xFF451A03),
    tertiary = Color(0xFF4338CA), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0E7FF), onTertiaryContainer = Color(0xFF1E1B4B),
    error = Color(0xFFDC2626), onError = Color.White,
    errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF7F1D1D),
    background = Color(0xFFF4F7F9), onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF4F7F9), onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0), onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEEF2F6),
    surfaceContainerHighest = Color(0xFFE2E8F0), surfaceBright = Color.White,
    surfaceDim = Color(0xFFDCE3EA), inverseSurface = AtelierSurfaceCard,
    inverseOnSurface = AtelierInk, inversePrimary = AtelierTeal,
    outline = Color(0xFF64748B), outlineVariant = Color(0xFFCBD5E1), scrim = Color(0xFF0F172A),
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
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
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
