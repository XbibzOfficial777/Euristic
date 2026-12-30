package com.app.euristic.ui

import android.app.Activity
import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.content.edit
import com.app.euristic.BuildConfig

/**
 * Splash intro native Compose Canvas — TANPA library Rive/Lottie
 * (user 2026-12-30). Gerak sama persis SVG user
 * (splash_0_ykem.txt, viewBox 120, anim-assemble): stem jatuh dari
 * atas-kanan (barDropLeft), tiga bar geser masuk berurutan dari kiri
 * (barSlideRight, delay 0.103/0.171/0.240), overshoot kecil, ring
 * pulse membesar memudar. Polygon E persis, tidak diutak-atik.
 * Tempo santai: timeline SVG ~0,55 dtk direntangkan ke 2,0 dtk.
 */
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

/** cubic-bezier(0.16, 1, 0.3, 1) dari SVG. */
private val AssembleEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** Satu piece: offset (satuan viewBox 120) + alpha pada progress global. */
internal data class SplashPiece(val dx: Float, val dy: Float, val alpha: Float)

internal data class SplashFrame(
    val stem: SplashPiece,
    val bars: List<SplashPiece>,
    val ringScale: Float,
    val ringAlpha: Float,
    val overlayAlpha: Float,
)

private fun segment(progress: Float, start: Float, end: Float): Float =
    ((progress - start) / (end - start)).coerceIn(0f, 1f)

private fun eased(t: Float): Float = AssembleEasing.transform(t.coerceIn(0f, 1f))

/** Keyframe 3 titik SVG: 0% -> 70% overshoot -> 100% diam. */
private fun key3(t: Float, from: Float, over: Float): Float = when {
    t <= 0f -> from
    t < 0.7f -> from + (over - from) * eased(t / 0.7f)
    else -> over + (0f - over) * eased((t - 0.7f) / 0.3f)
}

internal fun splashFrameAt(progress: Float): SplashFrame {
    val p = progress.coerceIn(0f, 1f)
    // Assemble selesai di 0.72 timeline (santai, lalu diam + fade).
    val stemT = segment(p, 0f, 0.48f)
    val stem = SplashPiece(
        dx = key3(stemT, 20f, -1f),
        dy = key3(stemT, -110f, 4f),
        alpha = eased(segment(stemT, 0f, 0.7f)),
    )
    val delays = listOf(0.13f, 0.22f, 0.31f)
    val bars = delays.map { delay ->
        val t = segment(p, delay, delay + 0.41f)
        SplashPiece(
            dx = key3(t, -110f, 4f),
            dy = 0f,
            alpha = eased(segment(t, 0f, 0.7f)),
        )
    }
    val ringT = segment(p, 0.11f, 0.72f)
    return SplashFrame(
        stem = stem,
        bars = bars,
        ringScale = 0.6f + (1.75f - 0.6f) * eased(ringT),
        ringAlpha = 0.7f * (1f - eased(ringT)),
        overlayAlpha = 1f - segment(p, 0.84f, 1f),
    )
}

// Polygon E persis SVG user (viewBox 120x120), jangan diutak-atik.
private val E_PIECES: List<List<Pair<Float, Float>>> = listOf(
    listOf(31f to 22f, 46f to 22f, 28f to 98f, 13f to 98f),
    listOf(54f to 22f, 103f to 22f, 98f to 40f, 49f to 40f),
    listOf(47f to 51f, 92f to 51f, 87f to 69f, 42f to 69f),
    listOf(40f to 80f, 91f to 80f, 86f to 98f, 35f to 98f),
)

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
    val animatorScale = remember(context) { animatorDurationScale(context) }
    var finished by remember { mutableStateOf(false) }
    if (finished || ((reduceMotion || animatorScale == 0f) && hold == null)) return

    val progress = remember { Animatable(hold ?: 0f) }
    LaunchedEffect(hold, animatorScale) {
        if (hold == null) {
            val startMs = System.currentTimeMillis()
            val durationMs = (SPLASH_INTRO_MS * animatorScale.coerceIn(0.25f, 2f))
                .toInt().coerceAtLeast(1)
            progress.animateTo(1f, tween(durationMs, easing = LinearEasing))
            android.util.Log.i(
                "EuristicStartup",
                "native splash shownMs=${System.currentTimeMillis() - startMs}",
            )
            finished = true
        }
    }
    val paths = remember {
        E_PIECES.map { points ->
            Path().apply {
                moveTo(points[0].first, points[0].second)
                points.drop(1).forEach { lineTo(it.first, it.second) }
                close()
            }
        }
    }
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .testTag("splash_intro"),
    ) {
        val frame = splashFrameAt(progress.value)
        drawRect(Color.Black, alpha = frame.overlayAlpha)
        // Logo di tengah, lebar ~42% layar (satuan viewBox 120).
        val unit = size.width * 0.42f / 120f
        val originX = size.width / 2f - 60f * unit
        val originY = size.height / 2f - 60f * unit
        withTransform({ translate(originX, originY); scale(unit, unit, Offset.Zero) }) {
            if (frame.ringAlpha > 0.01f) {
                drawCircle(
                    color = Color.White,
                    radius = 52f * frame.ringScale,
                    center = Offset(60f, 60f),
                    alpha = frame.overlayAlpha * frame.ringAlpha,
                    style = Stroke(width = 1.6f),
                )
            }
            val pieces = listOf(frame.stem) + frame.bars
            paths.forEachIndexed { index, path ->
                val piece = pieces[index]
                if (piece.alpha > 0.01f) {
                    withTransform({ translate(piece.dx, piece.dy) }) {
                        drawPath(
                            path, Color.White,
                            alpha = frame.overlayAlpha * piece.alpha,
                        )
                    }
                }
            }
        }
    }
}
