package com.app.euristic.ui

import android.app.Activity
import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.content.edit
import app.rive.runtime.kotlin.RiveAnimationView
import app.rive.runtime.kotlin.core.Fit
import app.rive.runtime.kotlin.core.Rive
import com.app.euristic.BuildConfig
import kotlin.math.min

/**
 * Splash intro, rebuilt to the user's 2026-12-28 minimalist SVG
 * (bahan-svg/splash.txt): matte black, two silver crescents rotating in
 * from -/+32 degrees, white play triangle scaling 0.90 -> 1 with a black
 * eighth-note cutout, letterspaced "Euristic" title rising in, and an
 * ultra-thin hairline progress bar near the bottom.
 *
 * Deliberately the lightest screen in the app: pure vector paths drawn
 * per frame (4 fills + text + 2 rects), NO bitmaps, NO blur, NO
 * particles, progress read only in the draw phase (zero recomposition),
 * one clock, overlay removes itself when done. The previous neon scene
 * (cached bitmap layers, embers, equalizer) was replaced at the user's
 * request — this spec is both the look and the optimisation.
 *
 * Debug fixture: `--ef euristic_splash_hold 0.35` freezes progress for
 * KVM screenshots (debug builds only).
 */
// Short on purpose (verdict 2026-12-28: the old 1750ms overlay, on top
// of a slow first frame, read as a 6-10s static emblem). The SVG
// choreography below is authored on a 1750ms design timeline and
// compressed into this duration, so shortening never cuts a phase.
internal const val SPLASH_INTRO_MS = 2000

internal const val SPLASH_HOLD_EXTRA = "euristic_splash_hold"

private const val PREFS = "euristic_splash"
private const val KEY_REDUCE_MOTION = "reduce_motion"

internal fun cachedSplashReduceMotion(context: Context): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_REDUCE_MOTION, false)

internal fun cacheSplashReduceMotion(context: Context, reduceMotion: Boolean) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit { putBoolean(KEY_REDUCE_MOTION, reduceMotion) }
}

internal fun animatorDurationScale(context: Context): Float =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    )

internal fun systemAnimatorDisabled(context: Context): Boolean =
    animatorDurationScale(context) == 0f

internal fun splashHoldProgress(raw: Float?): Float? =
    raw?.takeIf { it.isFinite() && it >= 0f }?.let {
        if (it <= 1f) it else (it / SPLASH_INTRO_MS).coerceAtMost(1f)
    }

internal fun splashHoldProgress(raw: String?): Float? =
    splashHoldProgress(raw?.trim()?.toFloatOrNull())

/** One frame of the intro, derived purely from progress 0..1. */
internal data class SplashFrame(
    val arcTopRotationDeg: Float,
    val arcBotRotationDeg: Float,
    val arcAlpha: Float,
    val triScale: Float,
    val triAlpha: Float,
    val noteAlpha: Float,
    val noteOffsetY: Float,
    val titleAlpha: Float,
    val titleOffsetY: Float,
    val barFill: Float,
    val overlayAlpha: Float,
)

/** cubic-bezier(0.22, 1, 0.36, 1) approximation used by the SVG. */
private fun easeOutQuint(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val inv = 1f - x
    return 1f - inv * inv * inv * inv * inv
}

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/**
 * Timings from the SVG, normalised to [SPLASH_INTRO_MS]:
 * arcs 0.05-0.85s rotate -/+32 -> 0, triangle 0-0.55s scale .90 -> 1,
 * note 0.10-0.65s rise, title 0.35-0.90s rise to 0.92 alpha,
 * bar 0.40-1.60s fill, overlay fades out over the last 15%.
 */
internal fun splashFrameAt(progress: Float): SplashFrame {
    val p = progress.coerceIn(0f, 1f)
    val seconds = p * 1.75f // design timeline, see SPLASH_INTRO_MS
    val arcT = easeOutQuint((seconds - 0.05f) / 0.80f)
    val triT = easeOutQuint(seconds / 0.55f)
    val noteT = easeOutQuint((seconds - 0.10f) / 0.55f)
    val titleT = easeOutQuint((seconds - 0.35f) / 0.55f)
    val barT = easeOutQuint((seconds - 0.40f) / 1.20f)
    return SplashFrame(
        arcTopRotationDeg = -32f * (1f - arcT),
        arcBotRotationDeg = 32f * (1f - arcT),
        arcAlpha = arcT,
        triScale = 0.90f + 0.10f * triT,
        triAlpha = triT,
        noteAlpha = noteT,
        noteOffsetY = 6f * (1f - noteT),
        titleAlpha = 0.92f * titleT,
        titleOffsetY = 12f * (1f - titleT),
        barFill = barT,
        overlayAlpha = 1f - smoothstep((p - 0.85f) / 0.15f),
    )
}

// Geometry in the SVG's local logo coordinates (centre 0,0, radius 168).
private fun crescentPath(centreX: Float, centreY: Float, cutDx: Float, cutDy: Float): Path =
    Path().apply {
        fillType = PathFillType.EvenOdd
        addOval(
            androidx.compose.ui.geometry.Rect(
                centreX - 168f, centreY - 168f, centreX + 168f, centreY + 168f,
            ),
        )
        addOval(
            androidx.compose.ui.geometry.Rect(
                centreX + cutDx - 150f, centreY + cutDy - 150f,
                centreX + cutDx + 150f, centreY + cutDy + 150f,
            ),
        )
    }

private fun playPath(): Path = Path().apply {
    // SVG: M69,-15.59 A18,18 0 0 1 69,15.59 L-21,67.55 A18,18 0 0 1
    // -48,51.96 L-48,-51.96 A18,18 0 0 1 -21,-67.55 Z (rounded corners
    // approximated with quadratics).
    moveTo(52f, -26f)
    quadraticTo(74f, -12f, 74f, 0f)
    quadraticTo(74f, 12f, 52f, 26f)
    lineTo(-28f, 72f)
    quadraticTo(-48f, 82f, -48f, 52f)
    lineTo(-48f, -52f)
    quadraticTo(-48f, -82f, -28f, -72f)
    close()
}

private fun notePath(): Path = Path().apply {
    moveTo(-3f, 13f)
    lineTo(-3f, -29f)
    quadraticTo(-3f, -33f, 4f, -37f)
    lineTo(28f, -43f)
    quadraticTo(35f, -44f, 35f, -37f)
    lineTo(35f, -26f)
    quadraticTo(35f, -19f, 28f, -18f)
    lineTo(8f, -13f)
    lineTo(8f, 15f)
    quadraticTo(8f, 21f, 0f, 20f)
    quadraticTo(-3f, 19f, -3f, 13f)
    close()
}

/**
 * User-supplied Rive splash (res/raw/euristic_splash.riv, artboard
 * EuristicSplash / animation splash), rendered by the Rive runtime at
 * display refresh. Any load failure falls back to the vector canvas
 * intro below — splash must never block or crash startup.
 */
@Suppress("DEPRECATION")
@Composable
internal fun SplashIntroOverlay(reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val hold = remember(context) {
        if (!BuildConfig.DEBUG) null else {
            val intent = (context as? Activity)?.intent
            splashHoldProgress(
                intent?.getFloatExtra(SPLASH_HOLD_EXTRA, -1f)?.takeIf { it >= 0f },
            ) ?: splashHoldProgress(intent?.getStringExtra(SPLASH_HOLD_EXTRA))
        }
    }
    var finished by remember { mutableStateOf(false) }
    var riveFailed by remember { mutableStateOf(false) }
    if (finished || (reduceMotion && hold == null)) return
    if (riveFailed) {
        SplashCanvasFallback(reduceMotion, modifier)
        return
    }
    val startMs = remember { System.currentTimeMillis() }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(hold) {
        if (hold == null) {
            kotlinx.coroutines.delay(SPLASH_INTRO_MS.toLong() - 320L)
            fade.animateTo(
                0f,
                tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            )
            android.util.Log.i(
                "EuristicStartup",
                "rive splash shownMs=${System.currentTimeMillis() - startMs}",
            )
            finished = true
        }
    }
    androidx.compose.foundation.layout.Box(
        modifier.fillMaxSize()
            .background(Color.Black)
            .alpha(fade.value)
            .clearAndSetSemantics {}
            .testTag("splash_intro"),
    ) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                try {
                    Rive.init(ctx)
                    RiveAnimationView(ctx).apply {
                        setRiveResource(
                            com.app.euristic.R.raw.euristic_splash,
                            artboardName = "EuristicSplash",
                            animationName = "splash",
                            autoplay = hold == null,
                            fit = Fit.CONTAIN,
                        )
                        if (hold != null) {
                            // Freeze mid-animation for screenshots.
                            play("splash")
                            pause()
                        }
                    }
                } catch (failure: Throwable) {
                    android.util.Log.w("EuristicStartup", "rive splash failed", failure)
                    riveFailed = true
                    android.view.View(ctx)
                }
            },
            modifier = Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 160.dp).testTag("splash_rive"),
        )
    }
}

@Composable
private fun SplashCanvasFallback(reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val hold = remember(context) {
        if (!BuildConfig.DEBUG) {
            null
        } else {
            val intent = (context as? Activity)?.intent
            splashHoldProgress(
                intent?.getFloatExtra(SPLASH_HOLD_EXTRA, -1f)?.takeIf { it >= 0f },
            ) ?: splashHoldProgress(intent?.getStringExtra(SPLASH_HOLD_EXTRA))
        }
    }
    val animatorScale = remember(context) { animatorDurationScale(context) }
    var finished by remember { mutableStateOf(false) }

    if (finished || ((reduceMotion || animatorScale == 0f) && hold == null)) return

    val progress = remember { Animatable(hold ?: 0f) }
    LaunchedEffect(hold, animatorScale) {
        if (hold == null) {
            val durationMs = (SPLASH_INTRO_MS * animatorScale.coerceIn(0.25f, 2f))
                .toInt().coerceAtLeast(1)
            progress.animateTo(1f, tween(durationMs, easing = LinearEasing))
            finished = true
        }
    }
    // Top crescent thick upper-right, bottom thick lower-left (SVG arcs).
    val crescentTop = remember { crescentPath(14f, -14f, -24f, 24f) }
    val crescentBot = remember { crescentPath(-14f, 14f, 24f, -24f) }
    val play = remember { playPath() }
    val note = remember { notePath() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .testTag("splash_intro"),
    ) {
        val frame = splashFrameAt(progress.value)
        val alpha = frame.overlayAlpha
        drawRect(Color.Black, alpha = alpha)

        // SVG composition: logo centre (540,900)/1080x1920, scale 0.84.
        val centreX = size.width / 2f
        val centreY = size.height * (900f / 1920f)
        val unit = size.width / 1080f * 0.84f

        withTransform({
            translate(centreX, centreY)
            scale(unit, unit, Offset.Zero)
        }) {
            if (frame.arcAlpha > 0.01f) {
                withTransform({ rotate(frame.arcTopRotationDeg, Offset.Zero) }) {
                    drawPath(
                        crescentTop,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF9CA3AF), Color(0xFFE5E7EB), Color.White,
                            ),
                            start = Offset(-145f, 78f),
                            end = Offset(128f, -108f),
                        ),
                        alpha = alpha * frame.arcAlpha,
                    )
                }
                withTransform({ rotate(frame.arcBotRotationDeg, Offset.Zero) }) {
                    drawPath(
                        crescentBot,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White, Color(0xFFD4D4D8), Color(0xFF71717A),
                            ),
                            start = Offset(128f, -78f),
                            end = Offset(-132f, 102f),
                        ),
                        alpha = alpha * frame.arcAlpha,
                    )
                }
            }
            // Play triangle, optically shifted right +8 (SVG).
            withTransform({
                translate(8f, 0f)
                scale(frame.triScale, frame.triScale, Offset.Zero)
            }) {
                drawPath(play, Color.White, alpha = alpha * frame.triAlpha)
                // Note cutout: black note over the white play on matte
                // black reads exactly as the SVG mask.
                withTransform({ translate(0f, frame.noteOffsetY) }) {
                    drawPath(note, Color.Black, alpha = alpha * frame.noteAlpha)
                    withTransform({ rotate(-22f, Offset(-14f, 18f)) }) {
                        drawOval(
                            color = Color.Black,
                            topLeft = Offset(-31f, 4.8f),
                            size = Size(34f, 26.4f),
                            alpha = alpha * frame.noteAlpha,
                        )
                    }
                }
            }
        }

        // Title: "Euristic", letterspaced, below the logo (SVG y=1145).
        if (frame.titleAlpha > 0.01f) {
            val titleY = size.height * (1145f / 1920f) +
                frame.titleOffsetY * unit
            drawContext.canvas.nativeCanvas.apply {
                val paint = android.graphics.Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.rgb(228, 228, 231)
                    textSize = 32f * size.width / 1080f
                    textAlign = android.graphics.Paint.Align.CENTER
                    letterSpacing = 9f / 32f
                    typeface = android.graphics.Typeface.create(
                        android.graphics.Typeface.DEFAULT,
                        android.graphics.Typeface.NORMAL,
                    )
                }
                paint.alpha = (255 * alpha * frame.titleAlpha).toInt().coerceIn(0, 255)
                drawText("Euristic", centreX, titleY, paint)
            }
        }

        // Hairline progress bar (SVG: 220x3 at y=1640).
        val barWidth = size.width * (220f / 1080f)
        val barHeight = maxOf(3f * unit, 2f)
        val barTop = size.height * (1640f / 1920f)
        drawRoundRect(
            color = Color(0xFF27272A),
            topLeft = Offset(centreX - barWidth / 2f, barTop),
            size = Size(barWidth, barHeight),
            cornerRadius = CornerRadius(barHeight / 2f, barHeight / 2f),
            alpha = alpha,
        )
        if (frame.barFill > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFFA1A1AA), Color.White),
                    startX = centreX - barWidth / 2f,
                    endX = centreX + barWidth / 2f,
                ),
                topLeft = Offset(centreX - barWidth / 2f, barTop),
                size = Size(maxOf(barWidth * frame.barFill, barHeight), barHeight),
                cornerRadius = CornerRadius(barHeight / 2f, barHeight / 2f),
                alpha = alpha,
            )
        }
    }
}
