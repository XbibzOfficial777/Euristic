package com.app.euristic.ui

import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.scale
import com.github.ajalt.colormath.hueOr
import com.github.ajalt.colormath.model.RGB
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.ktx.themeColors

/**
 * Seed-color extraction for artwork-driven theming.
 * MaterialKolor ranks theme-suitable colors from the bitmap; Colormath
 * converts/normalizes the result (HSL lightness clamp so seeds stay usable
 * on both light and dark surfaces). Theme.kt (UI owner) can call
 * [schemeFromBitmap] / [seedFromBitmap]; failures fall back to Euristic ember.
 */
object ArtworkColors {
    val fallbackSeed: Color = Color(0xFFFF6D00)

    fun seedFromBitmap(bitmap: Bitmap?): Color =
        seedFromBitmapOrNull(bitmap) ?: fallbackSeed

    /** Like [seedFromBitmap] but null when no theme-suitable color is found,
     *  so callers can keep their own fallback (e.g. system dynamic color). */
    fun seedFromBitmapOrNull(bitmap: Bitmap?): Color? {
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return null
        val small = if (maxOf(bitmap.width, bitmap.height) > 128) {
            val scale = 128f / maxOf(bitmap.width, bitmap.height)
            bitmap.scale(
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bitmap
        }
        val seed = runCatching {
            small.asImageBitmap().themeColors(fallback = Color.Transparent).firstOrNull()
        }.getOrNull()?.takeIf { it != Color.Transparent } ?: return null
        return seedFromColor(seed)
    }

    /** Normalize any color into a theme seed via Colormath HSL conversion. */
    fun seedFromColor(color: Color): Color = runCatching {
        val argb = color.toArgb()
        val rgb = RGB(
            ((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
        )
        val hsl = rgb.toHSL()
        val lightness = hsl.l.coerceIn(0.35f, 0.65f)
        val saturation = hsl.s.coerceIn(0.35f, 1f)
        val adjusted = com.github.ajalt.colormath.model.HSL(hsl.hueOr(24f), saturation, lightness)
            .toSRGB()
        Color(
            red = adjusted.r.coerceIn(0f, 1f),
            green = adjusted.g.coerceIn(0f, 1f),
            blue = adjusted.b.coerceIn(0f, 1f),
        )
    }.getOrDefault(color)

    fun schemeFromBitmap(bitmap: Bitmap?, isDark: Boolean): ColorScheme =
        dynamicColorScheme(seedColor = seedFromBitmap(bitmap), isDark = isDark)

    fun schemeFromColor(color: Color, isDark: Boolean): ColorScheme =
        dynamicColorScheme(seedColor = seedFromColor(color), isDark = isDark)

    /** Hex label like #FF6D00 for licenses/poster tooling (Colormath render). */
    fun hex(color: Color): String = runCatching {
        val argb = color.toArgb()
        RGB(
            ((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
        ).toHex()
    }.getOrDefault("#FF6D00")
}

/** Tonal-spot scheme colors from an artwork seed via MaterialKolor's public
 *  [dynamicColorScheme] (PaletteStyle.TonalSpot), as an alternative to the
 *  scheme above. DynamicColors availability is reported for the theme owner;
 *  applying it to activities is the UI child's call. */
object MaterialColorUtilities {
    fun dynamicColorsAvailable(context: android.content.Context): Boolean =
        com.google.android.material.color.DynamicColors.isDynamicColorAvailable()

    fun tonalSpotPrimary(seed: Color, dark: Boolean): Color =
        dynamicColorScheme(seedColor = seed, isDark = dark, style = PaletteStyle.TonalSpot).primary

    fun tonalSpotSurface(seed: Color, dark: Boolean): Color =
        dynamicColorScheme(seedColor = seed, isDark = dark, style = PaletteStyle.TonalSpot).surface
}
