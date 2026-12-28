package com.app.euristic.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.app.euristic.R
import com.app.euristic.shared.StreakLevel
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Streak flame, native Compose/Canvas port of the user's SVG reference
 * set (docs/flame SVG set, viewBox 120x120): halo pulse 2.60s, body sway
 * 2.40s, core breathe 1.45s, side wisps 1.75/1.95s, outer/mid path morph
 * 1.90/2.18s, diamond embers rising 1.7-2.3s. Geometry and gradients are
 * identical across the five SVGs; only the palette changes. Grey (Cold /
 * extinguished) and purple (Mythic) have no SVG and are derived from the
 * same stop pattern.
 *
 * Perf contract (user's main criterion, lightweight):
 * - one frame clock, read only inside the Canvas draw phase: zero
 *   recomposition per frame, paths/brushes/particles pre-remembered and
 *   reused (Path.reset, no per-frame allocation beyond draw commands);
 * - the clock only runs while the flame is on screen (window bounds)
 *   AND the lifecycle is RESUMED; off-screen / background = no frames;
 * - no blur anywhere: the glow is the SVG radial-gradient halo pass;
 * - particle count is capped per level (0..24, fewer on tiny sizes);
 * - reduce-motion, animation toggle off, Cold and extinguished render
 *   one static pose and never start the clock.
 */

/** Days shown by the debug flame fixture, one per level. */
val STREAK_FLAME_FIXTURE_DAYS = listOf(0, 3, 10, 20, 45, 75, 120)

/** Hero flame clock cap (~24fps); see the clock comment in [StreakFlame]. */
internal const val STREAK_FLAME_FRAME_MS = 42L

/**
 * Gallery flames share the sheet (up to six burning at once), so they
 * tick slower (~20fps) than the single hero flame: same slow periods
 * (1.45-2.6s), a third less redraw work across the grid.
 */
internal const val STREAK_GALLERY_FRAME_MS = 50L

/** Ember cap per level: 0 cold, then rising to the 24 hard cap at Max. */
fun streakFlameParticleCount(level: StreakLevel): Int = when (level) {
    StreakLevel.COLD -> 0
    StreakLevel.TORCH -> 4
    StreakLevel.WARM_VIBE -> 7
    StreakLevel.FRESH_BEAT -> 10
    StreakLevel.BLUE_HEAT -> 14
    StreakLevel.MYTHIC_VIBE -> 19
    StreakLevel.PRISM_LEGEND -> 24
}

/** Animation speed multiplier over the SVG base timings, per level. */
fun streakFlameSpeed(level: StreakLevel): Float = when (level) {
    StreakLevel.COLD -> 0f
    StreakLevel.TORCH -> 0.80f
    StreakLevel.WARM_VIBE -> 1.00f
    StreakLevel.FRESH_BEAT -> 1.12f
    StreakLevel.BLUE_HEAT -> 1.25f
    StreakLevel.MYTHIC_VIBE -> 1.40f
    StreakLevel.PRISM_LEGEND -> 1.55f
}

/**
 * Whether the flame burns, derived from real listening dates.
 * Grey is NOT just the starting level: a full day without music puts
 * the flame out (user rule), overriding the level colour.
 */
enum class StreakFlameState {
    /** Never listened (or no history): Cold grey, still. */
    COLD,

    /** Listened today: level colour, fully lit. */
    LIT,

    /** Listened yesterday, not yet today: level colour, dimmed warning. */
    AT_RISK,

    /** A full day (or more) without music: grey, out, still. */
    EXTINGUISHED,
}

/**
 * Pure state mapping. [daysSinceLastListen] is null when the user has
 * never listened. Recovery tokens do not keep the flame lit by
 * themselves; they only bridge the missed day once the user listens
 * again (existing StreakState.recordListen rule), so a recoverable
 * flame still shows grey until that listen happens.
 */
fun streakFlameState(
    currentDays: Int,
    listenedToday: Boolean,
    daysSinceLastListen: Int?,
): StreakFlameState = when {
    daysSinceLastListen == null -> StreakFlameState.COLD
    listenedToday && currentDays > 0 -> StreakFlameState.LIT
    daysSinceLastListen <= 1 -> StreakFlameState.AT_RISK
    else -> StreakFlameState.EXTINGUISHED
}

/** Date-fixture friendly overload: epoch days in, state out. */
fun streakFlameStateForDates(
    currentDays: Int,
    lastListenEpochDay: Long?,
    todayEpochDay: Long,
): StreakFlameState = streakFlameState(
    currentDays = currentDays,
    listenedToday = lastListenEpochDay == todayEpochDay,
    daysSinceLastListen = lastListenEpochDay?.let { (todayEpochDay - it).toInt() },
)

/** Accent colour for level-tinted UI (sheet progress bar). */
internal fun streakFlameAccent(level: StreakLevel, state: StreakFlameState): Color =
    if (state == StreakFlameState.COLD || state == StreakFlameState.EXTINGUISHED) {
        Color(0xFF7A8288)
    } else {
        flamePalette(level).halo
    }

internal fun streakFlameNameRes(level: StreakLevel): Int = when (level) {
    StreakLevel.COLD -> R.string.streak_flame_level_0
    StreakLevel.TORCH -> R.string.streak_flame_level_1
    StreakLevel.WARM_VIBE -> R.string.streak_flame_level_2
    StreakLevel.FRESH_BEAT -> R.string.streak_flame_level_3
    StreakLevel.BLUE_HEAT -> R.string.streak_flame_level_4
    StreakLevel.MYTHIC_VIBE -> R.string.streak_flame_level_5
    StreakLevel.PRISM_LEGEND -> R.string.streak_flame_level_6
}

internal fun streakFlameDescRes(level: StreakLevel): Int = when (level) {
    StreakLevel.COLD -> R.string.streak_flame_level_0_desc
    StreakLevel.TORCH -> R.string.streak_flame_level_1_desc
    StreakLevel.WARM_VIBE -> R.string.streak_flame_level_2_desc
    StreakLevel.FRESH_BEAT -> R.string.streak_flame_level_3_desc
    StreakLevel.BLUE_HEAT -> R.string.streak_flame_level_4_desc
    StreakLevel.MYTHIC_VIBE -> R.string.streak_flame_level_5_desc
    StreakLevel.PRISM_LEGEND -> R.string.streak_flame_level_6_desc
}

// ---------------------------------------------------------------------------
// Palettes: exact SVG stops. Gradient direction is bottom (offset 0) to
// top (offset 1), matching the SVG userSpaceOnUse y1=104 -> y2=8 etc.
// ---------------------------------------------------------------------------

private class FlamePalette(
    val outer: List<Pair<Float, Color>>,
    val mid: List<Pair<Float, Color>>,
    val core: List<Pair<Float, Color>>,
    val halo: Color,
    val haloAlt: Color? = null,
    val sparks: List<Color>,
    /** Prism only: gradient tiles and scrolls like the SVG repeat spread. */
    val scrolling: Boolean = false,
)

private fun stops(vararg pairs: Pair<Float, Long>): List<Pair<Float, Color>> =
    pairs.map { (offset, argb) -> offset to Color(argb) }

private val GreyPalette = FlamePalette(
    // Derived (no SVG): same 0/32/72/100 pattern, desaturated.
    outer = stops(0f to 0xFF3A3F44, 0.32f to 0xFF565D63, 0.72f to 0xFF7A8288, 1f to 0xFF9AA3AB),
    mid = stops(0f to 0xFF6B7278, 0.52f to 0xFF8A9299, 1f to 0xFFB4BCC2),
    core = stops(0f to 0xFFC9D1D8, 1f to 0xFFE8EDF1),
    halo = Color(0xFF8A9299),
    sparks = emptyList(),
)

private fun flamePalette(level: StreakLevel): FlamePalette = when (level) {
    StreakLevel.COLD -> GreyPalette
    StreakLevel.TORCH -> FlamePalette(
        outer = stops(0f to 0xFFC41608, 0.32f to 0xFFFF3B0A, 0.72f to 0xFFFF8A00, 1f to 0xFFFFC824),
        mid = stops(0f to 0xFFFF6A00, 0.52f to 0xFFFFB81C, 1f to 0xFFFFE966),
        core = stops(0f to 0xFFFFF1A8, 1f to 0xFFFFFFFF),
        halo = Color(0xFFFF5500),
        sparks = listOf(Color(0xFFFFC83D), Color(0xFFFF7A18), Color(0xFFFFF1A8), Color(0xFFFF4D0A)),
    )
    StreakLevel.WARM_VIBE -> FlamePalette(
        outer = stops(0f to 0xFFC25900, 0.32f to 0xFFF59E0B, 0.72f to 0xFFFFD000, 1f to 0xFFFFF052),
        mid = stops(0f to 0xFFFFB703, 0.52f to 0xFFFFE438, 1f to 0xFFFFF799),
        core = stops(0f to 0xFFFFFBC2, 1f to 0xFFFFFFFF),
        halo = Color(0xFFFFB800),
        sparks = listOf(Color(0xFFFFE84D), Color(0xFFFFA800), Color(0xFFFFF9C4), Color(0xFFFFD000)),
    )
    StreakLevel.FRESH_BEAT -> FlamePalette(
        outer = stops(0f to 0xFF046346, 0.32f to 0xFF00B84D, 0.72f to 0xFF39FF5A, 1f to 0xFFB0FF66),
        mid = stops(0f to 0xFF00DE5F, 0.52f to 0xFF7DFF6B, 1f to 0xFFDCFF9E),
        core = stops(0f to 0xFFE8FFE0, 1f to 0xFFFFFFFF),
        halo = Color(0xFF00E664),
        sparks = listOf(Color(0xFF6BFF7B), Color(0xFF00D65D), Color(0xFFDBFFA1), Color(0xFF39FF5A)),
    )
    StreakLevel.BLUE_HEAT -> FlamePalette(
        outer = stops(0f to 0xFF0B24B8, 0.32f to 0xFF006BFF, 0.72f to 0xFF00C2FF, 1f to 0xFF5CEFFF),
        mid = stops(0f to 0xFF0095FF, 0.52f to 0xFF38E0FF, 1f to 0xFFA8F8FF),
        core = stops(0f to 0xFFD8FCFF, 1f to 0xFFFFFFFF),
        halo = Color(0xFF009DFF),
        sparks = listOf(Color(0xFF5CEFFF), Color(0xFF00B4FF), Color(0xFFB8FAFF), Color(0xFF2979FF)),
    )
    StreakLevel.MYTHIC_VIBE -> FlamePalette(
        // Derived (no SVG): purple family on the same stop pattern,
        // plus the alt aura ring the prism SVG uses.
        outer = stops(0f to 0xFF2E1065, 0.32f to 0xFF6D28D9, 0.72f to 0xFFA855F7, 1f to 0xFFE879F9),
        mid = stops(0f to 0xFF9333EA, 0.52f to 0xFFC084FC, 1f to 0xFFF0ABFC),
        core = stops(0f to 0xFFFAE8FF, 1f to 0xFFFFFFFF),
        halo = Color(0xFFA855F7),
        haloAlt = Color(0xFF7C3AED),
        sparks = listOf(Color(0xFFE879F9), Color(0xFFA855F7), Color(0xFFF5D0FE), Color(0xFF7C3AED)),
    )
    StreakLevel.PRISM_LEGEND -> FlamePalette(
        outer = stops(
            0f to 0xFFFF2970, 0.166f to 0xFFFF8A00, 0.333f to 0xFFFFE600,
            0.5f to 0xFF18FF7A, 0.666f to 0xFF00C2FF, 0.833f to 0xFF8C4BFF, 1f to 0xFFFF2970,
        ),
        mid = stops(
            0f to 0xFFFF7DB2, 0.2f to 0xFFFFD84D, 0.4f to 0xFF6AFFAE,
            0.6f to 0xFF6CE5FF, 0.8f to 0xFFC49BFF, 1f to 0xFFFF7DB2,
        ),
        core = stops(0f to 0xFFFFF6E5, 1f to 0xFFFFFFFF),
        halo = Color(0xFFFF2970),
        haloAlt = Color(0xFF8C4BFF),
        sparks = listOf(Color(0xFFFF3B81), Color(0xFFFFD829), Color(0xFF00F0A8), Color(0xFF00C2FF)),
        scrolling = true,
    )
}

// ---------------------------------------------------------------------------
// Geometry: exact SVG path data (120x120). Morph variants are the four
// <animate attributeName="d"> keyframes; interpolation is smoothstepped.
// ---------------------------------------------------------------------------

private val OuterVariants = arrayOf(
    floatArrayOf(60f, 104f, 39f, 104f, 25f, 89f, 25f, 69f, 25f, 50f, 38f, 38f, 46f, 27f, 51f, 20f, 53f, 15f, 58f, 8f, 63f, 17f, 69f, 24f, 75f, 34f, 84f, 48f, 95f, 55f, 95f, 69f, 95f, 89f, 81f, 104f, 60f, 104f),
    floatArrayOf(60f, 104f, 40f, 104f, 26f, 90f, 26f, 70f, 26f, 51f, 40f, 39f, 49f, 26f, 56f, 17f, 59f, 13f, 65f, 7f, 68f, 17f, 71f, 25f, 76f, 36f, 84f, 49f, 94f, 56f, 94f, 70f, 94f, 90f, 80f, 104f, 60f, 104f),
    floatArrayOf(60f, 104f, 38f, 104f, 24f, 89f, 24f, 68f, 24f, 49f, 36f, 37f, 44f, 26f, 48f, 19f, 49f, 14f, 54f, 9f, 60f, 17f, 67f, 23f, 73f, 33f, 83f, 47f, 96f, 54f, 96f, 68f, 96f, 89f, 82f, 104f, 60f, 104f),
    floatArrayOf(60f, 104f, 40f, 104f, 25f, 90f, 25f, 70f, 25f, 51f, 39f, 38f, 47f, 26f, 52f, 19f, 56f, 14f, 61f, 6f, 65f, 16f, 70f, 24f, 75f, 35f, 83f, 48f, 95f, 56f, 95f, 70f, 95f, 90f, 81f, 104f, 60f, 104f),
)

private val MidVariants = arrayOf(
    floatArrayOf(60f, 102f, 46f, 102f, 36f, 91f, 36f, 76f, 36f, 61f, 45f, 50f, 51f, 41f, 54f, 36f, 56f, 32f, 60f, 28f, 64f, 34f, 68f, 41f, 72f, 48f, 78f, 57f, 84f, 65f, 84f, 76f, 84f, 91f, 74f, 102f, 60f, 102f),
    floatArrayOf(60f, 102f, 47f, 102f, 37f, 92f, 37f, 77f, 37f, 62f, 47f, 51f, 53f, 41f, 57f, 35f, 60f, 31f, 64f, 26f, 67f, 34f, 69f, 41f, 73f, 49f, 78f, 58f, 83f, 66f, 83f, 77f, 83f, 92f, 73f, 102f, 60f, 102f),
    floatArrayOf(60f, 102f, 45f, 102f, 35f, 90f, 35f, 75f, 35f, 60f, 44f, 49f, 49f, 40f, 52f, 35f, 53f, 31f, 57f, 27f, 62f, 34f, 67f, 40f, 71f, 47f, 77f, 56f, 85f, 64f, 85f, 75f, 85f, 90f, 75f, 102f, 60f, 102f),
    floatArrayOf(60f, 102f, 46f, 102f, 36f, 91f, 36f, 76f, 36f, 61f, 46f, 50f, 52f, 41f, 55f, 36f, 58f, 32f, 62f, 27f, 65f, 34f, 69f, 41f, 73f, 49f, 78f, 58f, 84f, 65f, 84f, 76f, 84f, 91f, 74f, 102f, 60f, 102f),
)

/** Rebuild [path] as the morph pose at [phase] (0..1 over the full loop). */
private fun morphPath(path: Path, variants: Array<FloatArray>, phase: Float) {
    val scaled = (phase - floor(phase)) * variants.size
    val index = floor(scaled).toInt() % variants.size
    val next = (index + 1) % variants.size
    var t = scaled - floor(scaled)
    t = t * t * (3f - 2f * t) // smoothstep, approximates SVG ease
    val a = variants[index]
    val b = variants[next]
    fun v(i: Int) = a[i] + (b[i] - a[i]) * t
    path.reset()
    path.moveTo(v(0), v(1))
    var i = 2
    while (i < a.size) {
        path.cubicTo(v(i), v(i + 1), v(i + 2), v(i + 3), v(i + 4), v(i + 5))
        i += 6
    }
    path.close()
}

private fun fixedPath(points: FloatArray): Path = Path().apply {
    moveTo(points[0], points[1])
    var i = 2
    while (i < points.size) {
        cubicTo(points[i], points[i + 1], points[i + 2], points[i + 3], points[i + 4], points[i + 5])
        i += 6
    }
    close()
}

private val CorePoints = floatArrayOf(
    60f, 99f, 51f, 99f, 46f, 92f, 46f, 82f, 46f, 72f, 54f, 63f, 60f, 56f,
    66f, 63f, 74f, 72f, 74f, 82f, 74f, 92f, 69f, 99f, 60f, 99f,
)
private val WispLeftPoints = floatArrayOf(
    38f, 72f, 30f, 62f, 29f, 50f, 35f, 38f, 38f, 46f, 44f, 50f, 45f, 60f, 46f, 66f, 43f, 72f, 38f, 72f,
)
private val WispRightPoints = floatArrayOf(
    82f, 74f, 90f, 64f, 90f, 52f, 84f, 42f, 81f, 50f, 75f, 54f, 74f, 63f, 73f, 69f, 77f, 74f, 82f, 74f,
)

/** Deterministic 0..1 hash so embers need no stored random state. */
private fun hash01(seed: Int): Float {
    var x = seed * 0x9E3779B1.toInt()
    x = x xor (x ushr 13)
    x *= 0x85EBCA6B.toInt()
    x = x xor (x ushr 16)
    return (x and 0xFFFF) / 65535f
}

/** Sine phase 0..1 for a looping period, ease-in-out like the CSS. */
private fun loopPhase(timeMs: Long, periodMs: Float): Float {
    val p = (timeMs % periodMs.toLong().coerceAtLeast(1L)) / periodMs
    return (0.5f - 0.5f * kotlin.math.cos(p * 2f * PI.toFloat()))
}

/**
 * The one shared streak flame: Beranda streak card, streak sheet and the
 * Kamu chip all render this, so level/colour/animation can never drift
 * between surfaces. [days] is the real current streak; [state] decides
 * lit / at-risk dim / grey-out.
 */
@Composable
fun StreakFlame(
    days: Int,
    state: StreakFlameState,
    animate: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    frameIntervalMs: Long = STREAK_FLAME_FRAME_MS,
) {
    val reduceMotion = LocalReduceMotion.current
    // Weak devices burn at ~15fps instead of ~24 (gallery passes its
    // own slower interval explicitly and is left alone).
    val effectiveFrameMs = if (frameIntervalMs == STREAK_FLAME_FRAME_MS) {
        DeviceTierPolicy.flameFrameMs(
            DeviceTierDetector.tier(
                androidx.compose.ui.platform.LocalContext.current,
            ),
        )
    } else {
        frameIntervalMs
    }
    val level = StreakLevel.forStreak(days)
    val grey = state == StreakFlameState.COLD || state == StreakFlameState.EXTINGUISHED
    val palette = remember(level, grey) { if (grey) GreyPalette else flamePalette(level) }
    val speed = streakFlameSpeed(level) * if (state == StreakFlameState.AT_RISK) 0.65f else 1f
    val running = animate && !reduceMotion && !grey && speed > 0f

    // Visibility gate: bounds inside the window + lifecycle RESUMED.
    // Pager neighbours and scrolled-off LazyColumn items stop the clock.
    var onScreen by remember { mutableStateOf(true) }
    val windowSize = LocalWindowInfo.current.containerSize
    val windowW = windowSize.width.toFloat()
    val windowH = windowSize.height.toFloat()
    var resumed by remember { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Frame clock: absolute frame time so every flame on screen (card +
    // chip) shares one phase. Read only in the draw phase below.
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(running, onScreen, resumed, effectiveFrameMs) {
        if (!running || !onScreen || !resumed) return@LaunchedEffect
        // ~24fps cap (gallery ~20fps): flame periods are 1.7-2.6s, and
        // every clock tick re-draws inside the recorded backdrop layer,
        // which re-runs every glass blur above it (navbar bar/search,
        // mini-player, island). At 120Hz that was 5x the backdrop work
        // for motion nobody can distinguish from 24fps; idle Beranda
        // with a lit streak was re-running 4 blur passes 30x/s forever.
        // Between due ticks the clock sleeps instead of waking on every
        // vsync just to compare timestamps: on a 120Hz panel that cuts
        // wakeups per flame from 120/s to the tick rate (~24/s, gallery
        // ~20/s), which matters when six gallery flames burn at once.
        var lastMs = -1L
        while (true) {
            val frame = withFrameMillis { it }
            if (lastMs < 0L || frame - lastMs >= effectiveFrameMs) {
                lastMs = frame
                clock.longValue = frame
            }
            val remainingMs = effectiveFrameMs - (frame - lastMs)
            // Wake just before the next due tick; withFrameMillis then
            // aligns the actual update to vsync.
            if (remainingMs > 17L) delay(remainingMs - 16L)
        }
    }

    val outerPath = remember { Path() }
    val midPath = remember { Path() }
    val corePath = remember { fixedPath(CorePoints) }
    val wispLeft = remember { fixedPath(WispLeftPoints) }
    val wispRight = remember { fixedPath(WispRightPoints) }
    val diamond = remember {
        Path().apply {
            moveTo(0f, -1f); lineTo(0.62f, 0f); lineTo(0f, 1f); lineTo(-0.62f, 0f); close()
        }
    }
    // Brushes in 120-unit space, rebuilt only when the palette changes.
    val brushes = remember(palette) {
        FlameBrushes(
            outer = Brush.verticalGradient(
                *palette.outer.toTypedArray(),
                startY = if (palette.scrolling) 120f else 104f,
                endY = if (palette.scrolling) 0f else 8f,
                tileMode = if (palette.scrolling) TileMode.Repeated else TileMode.Clamp,
            ),
            mid = Brush.verticalGradient(
                *palette.mid.toTypedArray(),
                startY = if (palette.scrolling) 100f else 102f,
                endY = if (palette.scrolling) 0f else 28f,
                tileMode = if (palette.scrolling) TileMode.Repeated else TileMode.Clamp,
            ),
            core = Brush.verticalGradient(
                *palette.core.toTypedArray(), startY = 99f, endY = 56f,
            ),
            halo = Brush.radialGradient(
                *arrayOf(
                    0f to palette.halo.copy(alpha = if (grey) 0.10f else 0.42f),
                    0.55f to palette.halo.copy(alpha = if (grey) 0.04f else 0.14f),
                    1f to palette.halo.copy(alpha = 0f),
                ),
                center = Offset(60f, 74f), radius = 48f,
            ),
            haloAlt = palette.haloAlt?.let { alt ->
                Brush.radialGradient(
                    *arrayOf(
                        0f to alt.copy(alpha = 0.24f),
                        0.6f to alt.copy(alpha = 0.12f),
                        1f to alt.copy(alpha = 0f),
                    ),
                    center = Offset(60f, 70f), radius = 44f,
                )
            },
        )
    }
    val label = stringResource(
        if (state == StreakFlameState.EXTINGUISHED) {
            R.string.streak_flame_extinguished
        } else {
            streakFlameNameRes(level)
        },
    )
    val dim = when (state) {
        StreakFlameState.AT_RISK -> 0.72f
        StreakFlameState.COLD, StreakFlameState.EXTINGUISHED -> 0.85f
        StreakFlameState.LIT -> 1f
    }
    // Tiny chip flames keep the same look with a smaller ember budget.
    val particleBudget = when {
        grey -> 0
        size < 36.dp -> minOf(streakFlameParticleCount(level), 6)
        state == StreakFlameState.AT_RISK -> streakFlameParticleCount(level) / 2
        // Gallery cells (~52dp): several flames share the sheet, so cap
        // embers harder than the single hero flame.
        size < 56.dp -> minOf(streakFlameParticleCount(level), 10)
        else -> streakFlameParticleCount(level)
    }

    Canvas(
        modifier = modifier
            .size(size)
            .onGloballyPositioned { coords ->
                val b = coords.boundsInWindow()
                val visible = coords.isAttached &&
                    b.right > 0f && b.bottom > 0f && b.left < windowW && b.top < windowH
                if (visible != onScreen) onScreen = visible
            }
            .semantics { contentDescription = label }
            .testTag("streak_flame"),
    ) {
        // Draw phase only from here: reading the clock invalidates draw,
        // never composition.
        val timeMs = if (running) clock.longValue else STATIC_TIME_MS
        val t = (timeMs * speed).toLong()
        val canvasW = this.size.width
        val canvasH = this.size.height
        withTransform({ scale(canvasW / 120f, canvasH / 120f, Offset.Zero) }) {
            // Halo pulse (SVG 2.60s, scale .95-1.06, opacity .78-1).
            val pulse = loopPhase(t, 2600f)
            val haloScale = 0.95f + 0.11f * pulse
            val haloAlpha = (0.78f + 0.22f * pulse) * dim *
                if (level == StreakLevel.TORCH && !grey) 0.8f else 1f
            withTransform({ scale(haloScale, haloScale, Offset(60f, 74f)) }) {
                drawCircle(brushes.halo, radius = 48f, center = Offset(60f, 74f), alpha = haloAlpha)
                brushes.haloAlt?.let {
                    drawCircle(it, radius = 44f, center = Offset(60f, 70f), alpha = haloAlpha)
                }
            }
            // Body sway (SVG 2.40s): scaleY .98-1.03 + lean; rotation
            // around the base stands in for the CSS skewX.
            val sway = sin(t / 2400f * 2f * PI.toFloat())
            val bodyScaleY = 1f + 0.025f * sway
            withTransform({
                scale(1f, bodyScaleY, Offset(60f, 104f))
                rotate(degrees = 1.5f * sway, pivot = Offset(60f, 104f))
            }) {
                // Side wisps (SVG 1.75/1.95s): rotate, rise, fade.
                val wispStrength = when (level) {
                    StreakLevel.TORCH -> 0.7f
                    StreakLevel.WARM_VIBE -> 0.85f
                    else -> 1f
                } * if (grey) 0.4f else 1f
                val wl = loopPhase(t, 1750f)
                withTransform({
                    translate(0f, -5f * wl)
                    rotate(degrees = -7f * wl, pivot = Offset(40f, 70f))
                    scale(0.92f + 0.16f * wl, 0.92f + 0.16f * wl, Offset(40f, 70f))
                }) {
                    drawPath(wispLeft, brushes.outer, alpha = (0.65f + 0.33f * wl) * 0.9f * wispStrength * dim)
                }
                val wr = loopPhase(t + 420L, 1950f)
                withTransform({
                    translate(0f, -6f * wr)
                    rotate(degrees = 6f * wr, pivot = Offset(80f, 72f))
                    scale(0.95f + 0.11f * wr, 0.95f + 0.11f * wr, Offset(80f, 72f))
                }) {
                    drawPath(wispRight, brushes.outer, alpha = (0.62f + 0.33f * wr) * 0.9f * wispStrength * dim)
                }
                // Morphing outer + mid tongues (SVG 1.90/2.18s). The
                // prism gradient scroll is faked by counter-translating
                // the fill via a clipped redraw offset: cheaper, the
                // tile-mode brush is shifted by drawing under a moving
                // translate and the path clip keeps the silhouette.
                morphPath(outerPath, OuterVariants, (t % 1900L) / 1900f)
                morphPath(midPath, MidVariants, (t % 2180L) / 2180f)
                if (palette.scrolling && running) {
                    val shift = (t % 2800L) / 2800f * 120f
                    withTransform({ clipPath(outerPath); translate(0f, -shift) }) {
                        drawRect(brushes.outer, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(120f, 240f), alpha = dim)
                    }
                    val shiftMid = (t % 2200L) / 2200f * 100f
                    withTransform({ clipPath(midPath); translate(0f, -shiftMid) }) {
                        drawRect(brushes.mid, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(120f, 220f), alpha = dim)
                    }
                } else {
                    drawPath(outerPath, brushes.outer, alpha = dim)
                    drawPath(midPath, brushes.mid, alpha = dim)
                }
                // Core breathe (SVG 1.45s): scale .95/1.07, rise 1.5.
                val breathe = loopPhase(t, 1450f)
                withTransform({
                    translate(0f, -1.5f * breathe)
                    scale(1f - 0.05f * breathe, 1f + 0.07f * breathe, Offset(60f, 99f))
                }) {
                    drawPath(corePath, brushes.core, alpha = dim)
                }
            }
            // Embers: deterministic diamonds rising like the SVG sparks.
            if (particleBudget > 0 && palette.sparks.isNotEmpty()) {
                for (i in 0 until particleBudget) {
                    val duration = 1700f + 600f * hash01(i * 7 + 1)
                    val offset = hash01(i * 7 + 2) * duration
                    val p = ((t + offset) % duration) / duration
                    val baseX = 40f + 40f * hash01(i * 7 + 3)
                    val baseY = 36f + 24f * hash01(i * 7 + 4)
                    val drift = (hash01(i * 7 + 5) - 0.5f) * 14f
                    val rise = 24f + 12f * hash01(i * 7 + 6)
                    val alpha = when {
                        p < 0.2f -> p / 0.2f * 0.95f
                        p > 0.75f -> (1f - p) / 0.25f * 0.6f
                        else -> 0.95f - (p - 0.2f) * 0.6f
                    } * dim
                    val r = (1.7f + 1.5f * hash01(i * 7 + 7)) *
                        (0.5f + 0.5f * sin(p * PI.toFloat()))
                    withTransform({
                        translate(baseX + drift * p, baseY - rise * p)
                        scale(r, r * 1.35f, Offset.Zero)
                    }) {
                        drawPath(
                            diamond,
                            palette.sparks[i % palette.sparks.size],
                            alpha = alpha.coerceIn(0f, 1f),
                        )
                    }
                }
            }
        }
    }
}

private class FlameBrushes(
    val outer: Brush,
    val mid: Brush,
    val core: Brush,
    val halo: Brush,
    val haloAlt: Brush?,
)

/** Frozen pose for reduce-motion / toggle off / grey: mid-morph, embers up. */
private const val STATIC_TIME_MS = 900L

/** How one gallery flame relates to the user's real streak. */
internal enum class StreakGalleryStatus { CURRENT, REACHED, LOCKED }

/**
 * Gallery status per level. "Reached" uses the longest streak ever, so a
 * level earned before a reset stays unlocked; only the flame burning
 * right now (or the grey one, when cold/extinguished) is CURRENT, and
 * levels past the longest streak are LOCKED.
 */
internal fun streakGalleryStatus(
    level: StreakLevel,
    currentDays: Int,
    longestDays: Int,
    state: StreakFlameState,
): StreakGalleryStatus {
    val grey = state == StreakFlameState.COLD || state == StreakFlameState.EXTINGUISHED
    if (level == StreakLevel.COLD) {
        return if (grey) StreakGalleryStatus.CURRENT else StreakGalleryStatus.REACHED
    }
    if (!grey && level == StreakLevel.forStreak(currentDays)) {
        return StreakGalleryStatus.CURRENT
    }
    val best = StreakLevel.forStreak(maxOf(currentDays, longestDays))
    return if (level.ordinal <= best.ordinal) {
        StreakGalleryStatus.REACHED
    } else {
        StreakGalleryStatus.LOCKED
    }
}

internal fun streakFlameRangeRes(level: StreakLevel): Int = when (level) {
    StreakLevel.COLD -> R.string.streak_flame_range_0
    StreakLevel.TORCH -> R.string.streak_flame_range_1
    StreakLevel.WARM_VIBE -> R.string.streak_flame_range_2
    StreakLevel.FRESH_BEAT -> R.string.streak_flame_range_3
    StreakLevel.BLUE_HEAT -> R.string.streak_flame_range_4
    StreakLevel.MYTHIC_VIBE -> R.string.streak_flame_range_5
    StreakLevel.PRISM_LEGEND -> R.string.streak_flame_range_6
}

/**
 * Gallery of every flame type inside the streak sheet (tap the streak
 * card/flame on Beranda): grey extinguished, Torch 1-7, Warm Vibe 8-14,
 * Fresh Beat 15-29, Blue Heat 30-59, Mythic 60-99, Prism 100+. The
 * current flame is ringed in its accent colour with a "current" badge;
 * not-yet-reached flames are dimmed, static and lock-badged. Reached
 * flames animate through the shared [StreakFlame] clock contract
 * (~20fps cap, stops off-screen/background, static on reduce-motion).
 */
@Composable
internal fun StreakFlameGallery(streak: StreakStats, animate: Boolean) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.testTag("streak_gallery"),
    ) {
        Text(
            stringResource(R.string.streak_gallery_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        StreakLevel.entries.chunked(2).forEach { rowLevels ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowLevels.forEach { level ->
                    StreakGalleryCell(
                        level = level,
                        streak = streak,
                        animate = animate,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowLevels.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StreakGalleryCell(
    level: StreakLevel,
    streak: StreakStats,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val state = streak.flameState
    val status = streakGalleryStatus(level, streak.current, streak.longest, state)
    val locked = status == StreakGalleryStatus.LOCKED
    val current = status == StreakGalleryStatus.CURRENT
    val cellState = when {
        level == StreakLevel.COLD ->
            if (state == StreakFlameState.COLD) state else StreakFlameState.EXTINGUISHED
        current -> state
        else -> StreakFlameState.LIT
    }
    val name = stringResource(
        if (level == StreakLevel.COLD && state != StreakFlameState.COLD) {
            R.string.streak_flame_extinguished
        } else {
            streakFlameNameRes(level)
        },
    )
    val range = stringResource(streakFlameRangeRes(level))
    val badge = when {
        current -> R.string.streak_gallery_current
        locked -> R.string.streak_gallery_locked
        level != StreakLevel.COLD -> R.string.streak_gallery_reached
        else -> null
    }
    val badgeText = badge?.let { stringResource(it) }
    val accent = streakFlameAccent(level, cellState)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = if (current) 2.dp else 1.dp,
                color = if (current) {
                    accent
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
                shape = RoundedCornerShape(18.dp),
            )
            .graphicsLayer { alpha = if (locked) 0.45f else 1f }
            .padding(12.dp)
            .semantics(mergeDescendants = true) {
                contentDescription =
                    listOfNotNull(name, range, badgeText).joinToString(", ")
            }
            .testTag("streak_gallery_${level.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            StreakFlame(
                days = level.minStreak,
                state = cellState,
                // Locked flames stay a still, dimmed pose; reached and
                // current flames burn (shared capped/visibility clock).
                animate = animate && !locked,
                size = 52.dp,
                frameIntervalMs = STREAK_GALLERY_FRAME_MS,
            )
            if (locked) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            minLines = 2,
        )
        Text(
            range,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (badge != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (current) accent.copy(alpha = 0.18f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    if (locked) Icons.Rounded.Lock else Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = if (current) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(badge),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (current) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Spacer(Modifier.height(22.dp))
        }
    }
}

/**
 * Debug-only fixture gallery (euristic://fixture/flame): every level at
 * its fixture day count plus the at-risk and extinguished states, so KVM
 * can screenshot each one. Only reachable through the debug fixture
 * routing in RootScreen/MainActivity.
 */
@Composable
internal fun StreakFlameFixtureScreen() {
    val rows = remember {
        STREAK_FLAME_FIXTURE_DAYS.map { days ->
            Triple(days, if (days == 0) StreakFlameState.COLD else StreakFlameState.LIT, "flame_fixture_$days")
        } + listOf(
            Triple(45, StreakFlameState.AT_RISK, "flame_fixture_risk"),
            Triple(0, StreakFlameState.EXTINGUISHED, "flame_fixture_padam"),
        )
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(20.dp)
            .testTag("flame_fixture"),
        contentPadding = PaddingValues(bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(rows) { (days, state, tag) ->
            val level = StreakLevel.forStreak(days)
            Row(
                modifier = Modifier.fillMaxWidth().testTag(tag),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StreakFlame(days = days, state = state, animate = true, size = 96.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(
                            when (state) {
                                StreakFlameState.EXTINGUISHED -> R.string.streak_flame_extinguished
                                StreakFlameState.AT_RISK -> R.string.streak_flame_at_risk
                                else -> streakFlameNameRes(level)
                            },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(
                            if (state == StreakFlameState.EXTINGUISHED) {
                                R.string.streak_flame_extinguished_desc
                            } else {
                                streakFlameDescRes(level)
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.streak_days, days),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
