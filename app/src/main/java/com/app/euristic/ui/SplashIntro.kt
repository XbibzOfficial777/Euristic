package com.app.euristic.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Splash intro: the second half of the launch sequence.
 *
 * The system splash (installSplashScreen + @drawable/euristic_splash_logo)
 * covers process start with a static vector logo, because it runs before
 * app code and cannot honour the in-app reduce-motion setting. This overlay
 * starts from that exact frame (black, same logo, same 240dp box the system
 * icon occupies) on the first Compose frame, so there is no size/position
 * jump: the glow ring rotates and breathes, the play/note springs once, then
 * the whole overlay crossfades into Beranda, which has been composing and
 * loading underneath the entire time.
 *
 * Startup cost rules:
 * - No keep-on-screen condition and no artificial delay anywhere: the system
 *   splash leaves at first frame, Beranda is never blocked.
 * - The overlay installs no pointer input, so touches pass straight through
 *   to Beranda even while it is fading.
 * - One [Animatable] clock, one Canvas, ~30 arc/path draws, no bitmap, no
 *   blur, no infinite loop; it removes itself from composition after
 *   [SPLASH_INTRO_MS] and never runs again in this process.
 * - Reduce-motion (in-app setting or system animator scale 0) skips the
 *   overlay entirely.
 *
 * Geometry/colours mirror res/drawable/euristic_splash_logo.xml (432-unit
 * canvas); keep the two in sync.
 */
internal const val SPLASH_INTRO_MS = 780

private const val PREFS = "euristic_splash"
private const val KEY_REDUCE_MOTION = "reduce_motion"

/**
 * Synchronous mirror of the persisted reduce-motion setting, same pattern as
 * the language mirror in AppLocale: DataStore loads async, but the splash
 * exit animation must decide before the first frame. Written whenever the
 * loaded setting is known; DataStore stays authoritative.
 */
internal fun cachedSplashReduceMotion(context: Context): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_REDUCE_MOTION, false)

internal fun cacheSplashReduceMotion(context: Context, reduceMotion: Boolean) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_REDUCE_MOTION, reduceMotion).apply()
}

/** True when the user disabled animations system-wide (animator scale 0). */
internal fun systemAnimatorDisabled(context: Context): Boolean =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f

/** One frame of the intro, derived purely from progress 0..1. */
internal data class SplashFrame(
    val ringRotationDeg: Float,
    val ringScale: Float,
    val playScale: Float,
    val glowAlpha: Float,
    val overlayAlpha: Float,
    val logoScale: Float,
)

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
}

/**
 * Frame at [progress]. At 0 this is exactly the system-splash frame
 * (identity transforms, opaque), which is what makes the handoff seamless;
 * at 1 the overlay is fully transparent. The ring turns ~26 degrees while
 * breathing once; the play shape springs with a damped overshoot and settles
 * back to 1 before the fade, so nothing is mid-bounce when Beranda appears.
 */
internal fun splashFrameAt(progress: Float): SplashFrame {
    val p = progress.coerceIn(0f, 1f)
    val breathe = sin(PI * min(p / 0.72f, 1f)).toFloat()
    val fade = smoothstep((p - 0.66f) / 0.34f)
    return SplashFrame(
        ringRotationDeg = 26f * easeInOutCubic(p),
        ringScale = 1f + 0.028f * breathe,
        playScale = 1f + 0.09f * (sin(2.0 * PI * 1.15 * p) * exp(-3.2 * p)).toFloat(),
        glowAlpha = (0.85f + 0.30f * breathe).coerceAtMost(1f),
        overlayAlpha = 1f - fade,
        logoScale = 1f + 0.045f * fade,
    )
}

// Ring segments: (startAngleDeg, sweepDeg, colour). Angles follow the
// Canvas convention (0 = east, clockwise). Two arcs with gaps at the
// upper-right and lower-left, red -> orange -> yellow like the app icon.
private val RingSegments: List<Triple<Float, Float, Color>> = listOf(
    Triple(185f, 17.5f, Color(0xFFFF3800)),
    Triple(202.5f, 17.5f, Color(0xFFFF4F00)),
    Triple(220f, 17.5f, Color(0xFFFF6600)),
    Triple(237.5f, 17.5f, Color(0xFFFF7A00)),
    Triple(255f, 17.5f, Color(0xFFFF8C00)),
    Triple(272.5f, 17.5f, Color(0xFFFF9E00)),
    Triple(290f, 17.5f, Color(0xFFFFB404)),
    Triple(307.5f, 17.5f, Color(0xFFFFCB08)),
    Triple(345f, 20f, Color(0xFFFFCB08)),
    Triple(365f, 20f, Color(0xFFFFB404)),
    Triple(385f, 20f, Color(0xFFFF9E00)),
    Triple(405f, 20f, Color(0xFFFF8C00)),
    Triple(425f, 20f, Color(0xFFFF7A00)),
    Triple(445f, 20f, Color(0xFFFF6600)),
    Triple(465f, 20f, Color(0xFFFF4F00)),
    Triple(485f, 20f, Color(0xFFFF3800)),
)

private fun playPath(): Path = Path().apply {
    moveTo(136f, 104f)
    quadraticBezierTo(136f, 76f, 164f, 90f)
    lineTo(316f, 184f)
    quadraticBezierTo(344f, 200f, 316f, 218f)
    lineTo(164f, 314f)
    quadraticBezierTo(136f, 328f, 136f, 300f)
    close()
}

private fun notePath(): Path = Path().apply {
    moveTo(230f, 272f)
    lineTo(230f, 164f)
    lineTo(284f, 154f)
    lineTo(284f, 188f)
    lineTo(244f, 196f)
    lineTo(244f, 272f)
    close()
}

@Composable
internal fun SplashIntroOverlay(reduceMotion: Boolean, modifier: Modifier = Modifier) {
    var finished by remember { mutableStateOf(false) }
    if (finished || reduceMotion) return

    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(SPLASH_INTRO_MS, easing = LinearEasing))
        finished = true
    }
    val play = remember { playPath() }
    val note = remember { notePath() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .testTag("splash_intro"),
    ) {
        // progress is read only in the draw phase: each frame redraws this
        // Canvas without recomposing anything.
        val frame = splashFrameAt(progress.value)
        val alpha = frame.overlayAlpha
        drawRect(Color.Black, alpha = alpha)

        // 240dp matches the system splash icon container; capped so small
        // or landscape windows keep the logo inside the screen.
        val logoPx = min(240.dp.toPx(), min(size.width, size.height) * 0.78f)
        val scale = logoPx / 432f
        withTransform({
            translate(size.width / 2f - 216f * scale, size.height / 2f - 216f * scale)
            scale(scale * frame.logoScale, scale * frame.logoScale, Offset(216f, 216f))
        }) {
            withTransform({
                rotate(frame.ringRotationDeg, Offset(216f, 216f))
                scale(frame.ringScale, frame.ringScale, Offset(216f, 216f))
            }) {
                // Glow passes, then the main ring.
                for ((width, baseAlpha) in listOf(52f to 0.07f, 34f to 0.14f, 17f to 1f)) {
                    for ((start, sweep, color) in RingSegments) {
                        drawArc(
                            color = color,
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(94f, 94f),
                            size = Size(244f, 244f),
                            alpha = alpha * baseAlpha * frame.glowAlpha,
                            style = Stroke(width = width, cap = StrokeCap.Butt),
                        )
                    }
                }
            }
            withTransform({
                val s = 0.58f * frame.playScale
                scale(s, s, Offset(216f, 216f))
            }) {
                withTransform({ translate(0f, 7f) }) {
                    drawPath(play, Color(0xFF424DFF), alpha = alpha * 0.22f)
                }
                drawPath(play, Color.White, alpha = alpha)
                withTransform({ translate(0f, -24f) }) {
                    drawPath(note, Color.Black, alpha = alpha)
                    drawOval(
                        color = Color.Black,
                        topLeft = Offset(180f, 248f),
                        size = Size(56f, 48f),
                        alpha = alpha,
                    )
                }
            }
        }
    }
}
