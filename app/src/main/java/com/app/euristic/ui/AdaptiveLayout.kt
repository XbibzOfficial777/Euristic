package com.app.euristic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

/**
 * Adaptive landscape (reference: Auvalys landscape frames): a wide
 * landscape window gets an icon-only rail on the left, a capsule
 * mini-player at the bottom-right and wider multi-column content,
 * instead of the portrait bottom navbar. Portrait (and narrow/small
 * landscape, e.g. split-screen) keeps the existing chrome untouched.
 *
 * Perf: the rail and landscape capsule are flat tints -- landscape
 * chrome has ZERO backdrop-blur surfaces (the portrait navbar bar,
 * lens and search circle are not composed at all), and tab switches
 * crossfade instead of keeping pager neighbours composed.
 */

/** Rail width reserved on the left of wide-landscape content. */
internal const val LANDSCAPE_RAIL_WIDTH_DP = 76

/** Pure rule, unit-tested: landscape aspect and at least 600dp wide. */
internal fun isWideLandscape(widthDp: Int, heightDp: Int): Boolean =
    widthDp >= 600 && widthDp > heightDp

@Composable
internal fun rememberWideLandscape(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    return with(density) {
        isWideLandscape(size.width.toDp().value.toInt(), size.height.toDp().value.toInt())
    }
}

/** True inside the wide-landscape shell (provided by RootScreen). */
internal val LocalWideLandscape = compositionLocalOf { false }

/**
 * Landscape/tablet mini-player capsule width (verdict 2026-12-29
 * 23:00: "miniplayer di mode tablet atau landscape kok gitu ya").
 * Proportional to the window but clamped: phone landscape ~800dp
 * gets a compact right-anchored capsule that never spans the card
 * row; tablet landscape grows only to a readable max instead of
 * stretching with the screen. Pure + unit-tested.
 */
internal fun miniCapsuleWidthDp(windowWidthDp: Int): Int =
    (windowWidthDp * 0.42f).toInt().coerceIn(340, 480)

/**
 * Portrait chrome (mini + navbar) max width: phones fill the width,
 * tablet portrait centers a 640dp column instead of stretching the
 * capsule/navbar edge-to-edge across 800dp+.
 */
internal fun portraitChromeMaxWidthDp(windowWidthDp: Int): Int =
    if (windowWidthDp >= 600) 640 else windowWidthDp

/** Content columns for list/grid surfaces in each shell. */
internal fun adaptiveColumns(wideLandscape: Boolean): Int =
    // 3 in wide landscape (was 2): at ~760dp content width rows were
    // ~370dp of mostly empty card; 3 columns use the wide grid like
    // the reference and keep rows compact.
    if (wideLandscape) 3 else 1

/** Crisp 1dp hairline thickness for solid tonal surfaces. */
internal const val TONAL_HAIRLINE_DP = 1

/** Responsive window classes covering portrait phones, tablets, and landscape. */
internal enum class EuristicWindowClass {
    COMPACT_PORTRAIT,
    MEDIUM_PORTRAIT,
    WIDE_LANDSCAPE,
    TABLET_LANDSCAPE,
}

internal fun windowSizeClass(widthDp: Int, heightDp: Int): EuristicWindowClass = when {
    widthDp >= 900 && widthDp > heightDp -> EuristicWindowClass.TABLET_LANDSCAPE
    isWideLandscape(widthDp, heightDp) -> EuristicWindowClass.WIDE_LANDSCAPE
    widthDp >= 600 -> EuristicWindowClass.MEDIUM_PORTRAIT
    else -> EuristicWindowClass.COMPACT_PORTRAIT
}

@Composable
internal fun rememberWindowSizeClass(): EuristicWindowClass {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    return with(density) {
        windowSizeClass(size.width.toDp().value.toInt(), size.height.toDp().value.toInt())
    }
}

internal fun horizontalPageMarginDp(widthDp: Int): Int =
    if (widthDp >= 600) 20 else 16

internal fun adaptiveGridColumns(widthDp: Int, heightDp: Int): Int = when (windowSizeClass(widthDp, heightDp)) {
    EuristicWindowClass.TABLET_LANDSCAPE -> 3
    EuristicWindowClass.WIDE_LANDSCAPE -> 3
    EuristicWindowClass.MEDIUM_PORTRAIT -> 2
    EuristicWindowClass.COMPACT_PORTRAIT -> 1
}

/**
 * Reserved bottom dock height (dp, excluding system navigationBars inset)
 * for the wide-landscape mini-player capsule. Returning 0 when absent ensures
 * zero dead empty space; scaling gently past fontScale 1.3 keeps larger text
 * inside the capsule from ever overlapping page content.
 * Pure + unit-tested.
 */
internal fun landscapeMiniPlayerDockDp(
    hasMiniPlayer: Boolean,
    fontScale: Float = 1f,
): Int {
    if (!hasMiniPlayer) return 0
    val extra = if (fontScale > 1.3f) {
        ((fontScale - 1.3f) * 28f).toInt().coerceIn(0, 28)
    } else {
        0
    }
    return 84 + extra
}
