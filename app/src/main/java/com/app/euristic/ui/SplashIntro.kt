package com.app.euristic.ui

import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withScale

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.app.euristic.BuildConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Splash intro: the second half of the launch sequence, rebuilt to the
 * user's 2026-12-27 19:35 reference (1080x1920 black canvas; reconstruction
 * in docs/splash-referensi.svg): breathing red/gold radial auras, dark satin
 * corner waves with glowing ribbons, two interlocking neon crescents
 * (red-orange-yellow) sweeping in then slowly orbiting with a pulsing halo,
 * soundwave pulse rings, ember particles, the white-periwinkle play tilted
 * -2 degrees (spring pop, heartbeat, sheen sweep), black note pop + groove,
 * and a 5-bar equalizer over a red-yellow progress pill.
 *
 * The system splash (installSplashScreen + @drawable/euristic_splash_logo)
 * still covers process start with the static ring logo; this overlay starts
 * on the first Compose frame at the same centre, same play size, on black,
 * so the 200ms whole-view crossfade morphs ring -> crescents with no jump,
 * then the scene builds up and crossfades into Beranda, which has been
 * composing and loading underneath the entire time.
 *
 * Optimisation rules (the binding constraint for this splash):
 * - NO Gaussian blur anywhere, per frame or otherwise. Every glow is faked
 *   with layered translucent passes baked ONCE into cached bitmaps
 *   (aura, satin/ribbons, crescent emblem, halo, soundwave ring, ember
 *   sprite) at half resolution or capped size; see [SplashLayers].
 * - Per frame the Canvas only blits those cached layers with transform /
 *   alpha, draws [SPLASH_PARTICLE_COUNT] ember sprites, the play/note
 *   vector paths (5 draws), 5 equalizer bars and the progress pill.
 *   Progress is read in the draw phase only: zero recomposition per frame.
 * - One [Animatable] clock, [SPLASH_INTRO_MS] total, no infinite loop, no
 *   keep-on-screen condition, no pointer input (touches pass through).
 *   The overlay removes itself and recycles its bitmaps when done, so the
 *   animation stops completely and never runs again in this process.
 * - Reduce-motion (in-app setting, or system animator scale 0) skips the
 *   overlay entirely; a non-zero animator scale scales the duration.
 *
 * Debug fixture: launch with `--ef euristic_splash_hold 0.35` (or `--es`
 * with the same value, or a millisecond value > 1) to freeze the intro at
 * that progress for KVM screenshots. Debug builds only, read here instead
 * of MainActivity so the existing fixture extra (which suppresses the
 * splash for deterministic screen shots) is untouched.
 */
internal const val SPLASH_INTRO_MS = 1900

/** Fixed, small ember count: enough to read as sparks, cheap to blit. */
internal const val SPLASH_PARTICLE_COUNT = 28

internal const val SPLASH_HOLD_EXTRA = "euristic_splash_hold"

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
        .edit { putBoolean(KEY_REDUCE_MOTION, reduceMotion) }
}

/** System animator duration scale; 0 means the user disabled animations. */
internal fun animatorDurationScale(context: Context): Float =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    )

/** True when the user disabled animations system-wide (animator scale 0). */
internal fun systemAnimatorDisabled(context: Context): Boolean =
    animatorDurationScale(context) == 0f

/**
 * Debug-fixture hold value -> frozen progress 0..1, or null for a normal
 * launch. Values in 0..1 are progress directly; values > 1 are read as
 * milliseconds into the intro (handy for screenshot timing tables).
 */
internal fun splashHoldProgress(raw: Float?): Float? =
    raw?.takeIf { it.isFinite() && it >= 0f }?.let {
        if (it <= 1f) it else (it / SPLASH_INTRO_MS).coerceAtMost(1f)
    }

internal fun splashHoldProgress(raw: String?): Float? =
    splashHoldProgress(raw?.trim()?.toFloatOrNull())

/** One frame of the intro, derived purely from progress 0..1. */
internal data class SplashFrame(
    val sceneAlpha: Float,
    val auraAlpha: Float,
    val auraScale: Float,
    val emblemRotationDeg: Float,
    val emblemScale: Float,
    val emblemAlpha: Float,
    val haloScale: Float,
    val haloAlpha: Float,
    val pulse1Scale: Float,
    val pulse1Alpha: Float,
    val pulse2Scale: Float,
    val pulse2Alpha: Float,
    val playScale: Float,
    val playRotationDeg: Float,
    val noteScale: Float,
    val noteRotationDeg: Float,
    val noteOffsetY: Float,
    val noteAlpha: Float,
    val sheenProgress: Float,
    val particleAlpha: Float,
    val loadingAlpha: Float,
    val progressFill: Float,
    val overlayAlpha: Float,
    val logoScale: Float,
    val centreYFrac: Float,
)

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun easeOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val inv = 1f - x
    return 1f - inv * inv * inv
}

private fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
}

/** Overshooting ease for the pops; 0 at t=0, ~1.10 peak, settles at 1. */
private fun easeOutBack(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val s = 1.70158f
    val u = x - 1f
    return 1f + (s + 1f) * u * u * u + s * u * u
}

private fun bump(p: Float, centre: Float, width: Float): Float {
    val d = (p - centre) / width
    return exp(-d * d)
}

/**
 * Frame at [progress]. At 0 the emblem/play sit at the system-splash
 * centre on black with the scene already at a dim floor (aura/satin
 * visible under the 200ms system-splash crossfade, never a bare black
 * frame — KVM run 52111707487 caught exactly that and the scene read as
 * missing); the crescents then
 * sweep in from -55 degrees, the play pops at p=0.16 and heartbeats twice,
 * the note pops and grooves, a sheen crosses the play, and from p=0.80 the
 * whole overlay crossfades into Beranda with everything settled.
 */
internal fun splashFrameAt(progress: Float): SplashFrame {
    val p = progress.coerceIn(0f, 1f)
    val fade = smoothstep((p - 0.80f) / 0.20f)
    // Dim floor from frame 0 + fast ramp: aura/satin/halo are clearly
    // visible by p=0.18 (~260ms), not still fading in at p=0.28.
    val scene = 0.58f + 0.42f * smoothstep(p / 0.18f)
    val breath = sin(PI * min(p / 0.90f, 1f)).toFloat()

    // Emblem: rotational sweep + scale-in with a small overshoot, then a
    // slow orbit for the rest of the intro.
    val sweep = easeOutCubic(p / 0.40f)
    val orbit = easeInOutCubic((p - 0.40f) / 0.60f)
    val emblemRotation = -55f * (1f - sweep) + 14f * orbit
    val emblemScale = 0.80f + 0.20f * easeOutBack(p / 0.40f) + 0.012f * breath

    // Halo: two soft pulses behind the emblem.
    val haloWave = 0.5f + 0.5f * sin(2.0 * PI * 1.25 * p - PI / 2.0).toFloat()
    val haloScale = 0.96f + 0.09f * haloWave
    val haloAlpha = (0.35f + 0.45f * haloWave) * scene * (1f - fade)

    // Soundwave pulse rings: two staggered expanding tick rings.
    fun pulse(offset: Float): Pair<Float, Float> {
        val phase = (p * 1.7f + offset) % 1f
        val scale = 1.02f + 0.42f * phase
        val alpha = (1f - phase) * 0.55f * scene * (1f - fade)
        return scale to alpha
    }
    val (pulse1Scale, pulse1Alpha) = pulse(0f)
    val (pulse2Scale, pulse2Alpha) = pulse(0.5f)

    // Play: spring pop from 0.74, tilt settling to the reference -2 degrees,
    // then two heartbeat thumps once it has landed.
    val popT = (p - 0.16f) / 0.34f
    val heartbeatGate = smoothstep((p - 0.50f) / 0.10f)
    val heartbeat = heartbeatGate * (0.034f * bump(p, 0.60f, 0.035f) +
        0.024f * bump(p, 0.72f, 0.035f))
    val playScale = 0.74f + 0.26f * easeOutBack(popT) + heartbeat
    val playRotation = -8f + 6f * easeOutCubic(popT)

    // Note: later pop, then a damped groove (rotation + bob) that settles
    // before the fade so nothing is mid-swing when Beranda appears.
    val noteT = (p - 0.30f) / 0.26f
    val grooveDecay = exp(-3.2f * maxOf(0f, p - 0.30f))
    val groovePhase = 2.0 * PI * (p - 0.30f) / 0.50
    val noteScale = 0.62f + 0.38f * easeOutBack(noteT)
    val noteRotation = (5.0 * sin(groovePhase) * grooveDecay).toFloat()
    val noteOffsetY = (4.0 * cos(groovePhase) * grooveDecay).toFloat()
    val noteAlpha = 0.85f + 0.15f * smoothstep((p - 0.28f) / 0.12f)

    // Loader arrives early (full by p=0.24) so any mid-intro frame or
    // screenshot shows the equalizer + progress pill, not just emblem.
    val loadingAlpha = (0.35f + 0.65f * smoothstep(p / 0.14f)) *
        (1f - smoothstep((p - 0.86f) / 0.12f))

    return SplashFrame(
        sceneAlpha = scene,
        auraAlpha = (0.72f + 0.28f * breath) * scene,
        auraScale = 1f + 0.025f * breath,
        emblemRotationDeg = emblemRotation,
        emblemScale = emblemScale,
        emblemAlpha = 1f,
        haloScale = haloScale,
        haloAlpha = haloAlpha,
        pulse1Scale = pulse1Scale,
        pulse1Alpha = pulse1Alpha,
        pulse2Scale = pulse2Scale,
        pulse2Alpha = pulse2Alpha,
        playScale = playScale,
        playRotationDeg = playRotation,
        noteScale = noteScale,
        noteRotationDeg = noteRotation,
        noteOffsetY = noteOffsetY,
        noteAlpha = noteAlpha,
        sheenProgress = smoothstep((p - 0.48f) / 0.30f),
        particleAlpha = smoothstep(p / 0.12f) * (1f - fade),
        loadingAlpha = loadingAlpha,
        progressFill = easeInOutCubic((p - 0.06f) / 0.82f),
        overlayAlpha = 1f - fade,
        logoScale = 1f + 0.05f * fade,
        // Starts at the system splash icon centre (0.50) and glides up
        // to the reference composition (0.44) as the scene builds, so
        // the handoff never jumps.
        centreYFrac = 0.50f - 0.06f * smoothstep(p / 0.35f),
    )
}

/** Height fraction 0..1 of equalizer bar [index] (0..4) at [progress]. */
internal fun equalizerLevelAt(index: Int, progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val wave = abs(sin(PI * (p * 2.4f + index * 0.22f))).toFloat()
    return (0.28f + 0.72f * wave).coerceIn(0.15f, 1f)
}

// Play/note geometry mirrors res/drawable/euristic_splash_logo.xml and the
// app icon exactly (432-unit box, play scaled 0.58 inside it); only the
// ring around them became the two crescents in the cached emblem layer.
private fun playPath(): Path = Path().apply {
    moveTo(136f, 104f)
    quadraticTo(136f, 76f, 164f, 90f)
    lineTo(316f, 184f)
    quadraticTo(344f, 200f, 316f, 218f)
    lineTo(164f, 314f)
    quadraticTo(136f, 328f, 136f, 300f)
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

private val EqualizerColors: List<Color> = listOf(
    Color(0xFFFF3800),
    Color(0xFFFF6600),
    Color(0xFFFF8C00),
    Color(0xFFFFB404),
    Color(0xFFFFCB08),
)

/** One deterministic ember; positions are fractions of the canvas. */
private data class Ember(
    val xFrac: Float,
    val yFrac: Float,
    val radiusDp: Float,
    val riseFrac: Float,
    val phase: Float,
)

private fun emberTable(): List<Ember> {
    val random = Random(20261227)
    return List(SPLASH_PARTICLE_COUNT) {
        Ember(
            xFrac = 0.06f + 0.88f * random.nextFloat(),
            yFrac = 0.18f + 0.82f * random.nextFloat(),
            radiusDp = 2.2f + 3.4f * random.nextFloat(),
            riseFrac = 0.05f + 0.09f * random.nextFloat(),
            phase = random.nextFloat(),
        )
    }
}

/**
 * Cached static/glow layers, rendered once per canvas size (and once per
 * size change, e.g. rotation mid-intro) and blitted with transform/alpha
 * per frame. No blur filter is used even here: glows are layered
 * translucent gradient/stroke passes baked into the bitmap, which is both
 * cheaper and identical on every OEM. Total transient memory on a
 * 1080x2400 phone is roughly 10 MB, recycled the moment the intro ends.
 */
private class SplashLayers {
    private var width = 0
    private var height = 0
    private var emblemPx = 0
    private val bitmaps = mutableListOf<Bitmap>()

    var aura: ImageBitmap? = null
        private set
    var satin: ImageBitmap? = null
        private set
    var emblem: ImageBitmap? = null
        private set
    var halo: ImageBitmap? = null
        private set
    var pulseRing: ImageBitmap? = null
        private set
    var emberDot: ImageBitmap? = null
        private set

    fun ensure(canvasWidth: Int, canvasHeight: Int, emblemSizePx: Int) {
        if (canvasWidth <= 0 || canvasHeight <= 0) return
        if (canvasWidth == width && canvasHeight == height &&
            emblemSizePx == emblemPx && aura != null
        ) return
        recycle()
        width = canvasWidth
        height = canvasHeight
        emblemPx = emblemSizePx

        // Background layers at half resolution (capped): auras and satin
        // waves are soft by design, so upscaling them is invisible and
        // halves the fill cost of every frame.
        val bgWidth = (canvasWidth / 3).coerceIn(1, 480)
        val bgHeight = (canvasHeight.toLong() * bgWidth / canvasWidth)
            .toInt().coerceAtLeast(1)
        aura = render(bgWidth, bgHeight) { drawAura(it, bgWidth, bgHeight) }
        satin = render(bgWidth, bgHeight) { drawSatin(it, bgWidth, bgHeight) }
        emblem = render(
            emblemSizePx.coerceIn(256, 512),
            emblemSizePx.coerceIn(256, 512),
        ) { drawEmblem(it) }
        halo = render(320, 320) { drawHalo(it) }
        pulseRing = render(512, 512) { drawPulseRing(it) }
        emberDot = render(64, 64) { drawEmberDot(it) }
    }

    fun recycle() {
        bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        bitmaps.clear()
        aura = null
        satin = null
        emblem = null
        halo = null
        pulseRing = null
        emberDot = null
        width = 0
        height = 0
        emblemPx = 0
    }

    private fun render(w: Int, h: Int, draw: (AndroidCanvas) -> Unit): ImageBitmap {
        val bitmap = createBitmap(w, h)
        draw(AndroidCanvas(bitmap))
        bitmaps += bitmap
        return bitmap.asImageBitmap()
    }

    private fun fillPaint(shader: Shader? = null, color: Int = 0, alpha: Int = 255): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.shader = shader
            if (shader == null) this.color = color
            this.alpha = alpha
        }

    private fun strokePaint(
        shader: Shader? = null,
        color: Int = 0,
        alpha: Int = 255,
        widthPx: Float,
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = widthPx
        this.shader = shader
        if (shader == null) this.color = color
        this.alpha = alpha
    }

    /** Breathing radial auras: red upper-left, gold lower-right. */
    private fun drawAura(canvas: AndroidCanvas, w: Int, h: Int) {
        val maxDim = maxOf(w, h).toFloat()
        val red = RadialGradient(
            w * 0.10f, h * 0.08f, maxDim * 0.78f,
            intArrayOf(
                AndroidColor.argb(200, 255, 42, 0),
                AndroidColor.argb(108, 200, 30, 0),
                AndroidColor.argb(0, 160, 20, 0),
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint(shader = red))
        val gold = RadialGradient(
            w * 0.94f, h * 0.96f, maxDim * 0.78f,
            intArrayOf(
                AndroidColor.argb(184, 255, 176, 0),
                AndroidColor.argb(96, 220, 130, 0),
                AndroidColor.argb(0, 180, 100, 0),
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint(shader = gold))
    }

    /** Dark satin corner waves + glowing red/gold ribbons. */
    private fun drawSatin(canvas: AndroidCanvas, w: Int, h: Int) {
        val wf = w.toFloat()
        val hf = h.toFloat()

        fun wavePath(mirror: Boolean): AndroidPath = AndroidPath().apply {
            if (!mirror) {
                moveTo(0f, 0f)
                lineTo(wf * 0.66f, 0f)
                cubicTo(wf * 0.42f, hf * 0.10f, wf * 0.20f, hf * 0.17f, 0f, hf * 0.32f)
            } else {
                moveTo(wf, hf)
                lineTo(wf * 0.34f, hf)
                cubicTo(wf * 0.58f, hf * 0.90f, wf * 0.80f, hf * 0.83f, wf, hf * 0.68f)
            }
            close()
        }

        // Two overlapping satin sheets per corner, plum then blue-grey,
        // each fading into the black so the edge reads as folded fabric.
        val sheets = listOf(
            Triple(false, AndroidColor.argb(160, 42, 22, 38), 1f),
            Triple(false, AndroidColor.argb(124, 24, 28, 52), 0.72f),
            Triple(true, AndroidColor.argb(150, 48, 34, 14), 1f),
            Triple(true, AndroidColor.argb(116, 30, 26, 48), 0.72f),
        )
        for ((mirror, color, scale) in sheets) {
            canvas.withScale(scale, scale, if (mirror) wf else 0f, if (mirror) hf else 0f) {
            val gradient = if (mirror) {
                LinearGradient(
                    wf, hf, wf * 0.45f, hf * 0.72f,
                    intArrayOf(color, AndroidColor.argb(0, 0, 0, 0)),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
                )
            } else {
                LinearGradient(
                    0f, 0f, wf * 0.55f, hf * 0.28f,
                    intArrayOf(color, AndroidColor.argb(0, 0, 0, 0)),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(wavePath(mirror), fillPaint(shader = gradient))
            }
        }

        // Satin sheen lines along the wave edges.
        val sheenTop = AndroidPath().apply {
            moveTo(0f, hf * 0.32f)
            cubicTo(wf * 0.20f, hf * 0.17f, wf * 0.42f, hf * 0.10f, wf * 0.66f, 0f)
        }
        val sheenBottom = AndroidPath().apply {
            moveTo(wf, hf * 0.68f)
            cubicTo(wf * 0.80f, hf * 0.83f, wf * 0.58f, hf * 0.90f, wf * 0.34f, hf)
        }
        for (path in listOf(sheenTop, sheenBottom)) {
            canvas.drawPath(
                path,
                strokePaint(color = AndroidColor.argb(255, 255, 235, 220), alpha = 52, widthPx = wf * 0.014f),
            )
            canvas.drawPath(
                path,
                strokePaint(color = AndroidColor.argb(255, 255, 255, 255), alpha = 30, widthPx = wf * 0.04f),
            )
        }

        // Glowing ribbons: wide translucent passes under a bright core,
        // baked here so no blur is ever needed at draw time.
        fun ribbon(mirror: Boolean, from: Int, mid: Int, to: Int) {
            val path = AndroidPath().apply {
                if (!mirror) {
                    moveTo(-wf * 0.05f, hf * 0.24f)
                    cubicTo(wf * 0.16f, hf * 0.05f, wf * 0.36f, hf * 0.11f, wf * 0.58f, -hf * 0.04f)
                } else {
                    moveTo(wf * 1.05f, hf * 0.76f)
                    cubicTo(wf * 0.84f, hf * 0.95f, wf * 0.64f, hf * 0.89f, wf * 0.42f, hf * 1.04f)
                }
            }
            val gradient = if (mirror) {
                LinearGradient(
                    wf, hf * 0.8f, wf * 0.42f, hf,
                    intArrayOf(from, mid, to), floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            } else {
                LinearGradient(
                    0f, hf * 0.2f, wf * 0.58f, 0f,
                    intArrayOf(from, mid, to), floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            for ((widthFrac, alpha) in listOf(0.05f to 76, 0.024f to 136, 0.009f to 242)) {
                canvas.drawPath(
                    path,
                    strokePaint(shader = gradient, alpha = alpha, widthPx = wf * widthFrac),
                )
            }
        }
        ribbon(
            mirror = false,
            from = AndroidColor.argb(0, 255, 42, 0),
            mid = AndroidColor.argb(255, 255, 72, 0),
            to = AndroidColor.argb(0, 255, 150, 0),
        )
        ribbon(
            mirror = true,
            from = AndroidColor.argb(0, 255, 176, 0),
            mid = AndroidColor.argb(255, 255, 196, 32),
            to = AndroidColor.argb(0, 255, 120, 0),
        )
    }

    /**
     * Two interlocking neon crescents in the 432-unit logo box. Each is a
     * disc minus an offset disc (true pointed tips), centres nudged apart
     * along the diagonal so they interlock with gaps at the upper-right
     * and lower-left — the same gap positions as the app icon's ring.
     * One shared red->orange->yellow gradient keeps the colour flowing
     * across both crescents.
     */
    private fun drawEmblem(canvas: AndroidCanvas) {
        val size = canvas.width.toFloat()
        canvas.scale(size / 432f, size / 432f)

        fun crescent(centreX: Float, centreY: Float, cutDx: Float, cutDy: Float): AndroidPath {
            val outer = AndroidPath().apply {
                addCircle(centreX, centreY, 150f, AndroidPath.Direction.CW)
            }
            val cut = AndroidPath().apply {
                addCircle(centreX + cutDx, centreY + cutDy, 128f, AndroidPath.Direction.CW)
            }
            return AndroidPath().apply { op(outer, cut, AndroidPath.Op.DIFFERENCE) }
        }
        // Thick at lower-left, cut opening toward upper-right, and vice versa.
        val crescentA = crescent(204f, 228f, 21f, -21f)
        val crescentB = crescent(228f, 204f, -21f, 21f)

        val gradient = LinearGradient(
            66f, 366f, 366f, 66f,
            intArrayOf(
                AndroidColor.rgb(255, 42, 0),
                AndroidColor.rgb(255, 106, 0),
                AndroidColor.rgb(255, 166, 0),
                AndroidColor.rgb(255, 214, 10),
            ),
            floatArrayOf(0f, 0.38f, 0.72f, 1f),
            Shader.TileMode.CLAMP,
        )

        // Glow: scaled translucent copies under the solid crescents.
        for ((scale, alpha) in listOf(1.07f to 26, 1.045f to 46, 1.02f to 70)) {
            canvas.withScale(scale, scale, 216f, 216f) {
                val paint = fillPaint(shader = gradient, alpha = alpha)
                drawPath(crescentA, paint)
                drawPath(crescentB, paint)
            }
        }
        val main = fillPaint(shader = gradient)
        canvas.drawPath(crescentA, main)
        canvas.drawPath(crescentB, main)
        // Neon rim light along both edges.
        val rim = strokePaint(
            color = AndroidColor.argb(255, 255, 242, 204), alpha = 110, widthPx = 2.5f,
        )
        canvas.drawPath(crescentA, rim)
        canvas.drawPath(crescentB, rim)

        // Orbit sparks sitting in the two gaps.
        fun spark(x: Float, y: Float, radius: Float, color: Int) {
            canvas.drawCircle(x, y, radius * 2.3f, fillPaint(color = color, alpha = 56))
            canvas.drawCircle(x, y, radius, fillPaint(color = color))
        }
        spark(353f, 120f, 10f, AndroidColor.rgb(255, 214, 10))
        spark(79f, 312f, 8f, AndroidColor.rgb(255, 72, 0))
    }

    /** Soft halo ring behind the emblem; alpha/scale pulse per frame. */
    private fun drawHalo(canvas: AndroidCanvas) {
        val centre = canvas.width / 2f
        val gradient = RadialGradient(
            centre, centre, centre,
            intArrayOf(
                AndroidColor.argb(0, 255, 120, 0),
                AndroidColor.argb(0, 255, 120, 0),
                AndroidColor.argb(118, 255, 110, 0),
                AndroidColor.argb(0, 255, 90, 0),
            ),
            floatArrayOf(0f, 0.52f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(centre, centre, centre, fillPaint(shader = gradient))
    }

    /** Soundwave tick ring; scaled up and faded per pulse. */
    private fun drawPulseRing(canvas: AndroidCanvas) {
        val centre = canvas.width / 2f
        val innerRadius = centre * 0.74f
        val sweep = SweepGradient(
            centre, centre,
            intArrayOf(
                AndroidColor.rgb(255, 56, 0),
                AndroidColor.rgb(255, 140, 0),
                AndroidColor.rgb(255, 203, 8),
                AndroidColor.rgb(255, 140, 0),
                AndroidColor.rgb(255, 56, 0),
            ),
            floatArrayOf(0f, 0.3f, 0.55f, 0.8f, 1f),
        )
        val ticks = 56
        for (i in 0 until ticks) {
            val angle = 2.0 * PI * i / ticks
            // Deterministic pseudo-varied tick lengths, like a waveform.
            val length = centre * (0.07f + 0.11f *
                (0.5f + 0.5f * sin(i * 2.399963f)))
            val alpha = (110 + 90 * (0.5f + 0.5f * sin(i * 1.7f))).toInt()
            val paint = strokePaint(shader = sweep, alpha = alpha, widthPx = centre * 0.022f)
            canvas.drawLine(
                centre + (innerRadius * cos(angle)).toFloat(),
                centre + (innerRadius * sin(angle)).toFloat(),
                centre + ((innerRadius + length) * cos(angle)).toFloat(),
                centre + ((innerRadius + length) * sin(angle)).toFloat(),
                paint,
            )
        }
    }

    /** Soft ember sprite; drawn scaled per particle. */
    private fun drawEmberDot(canvas: AndroidCanvas) {
        val centre = canvas.width / 2f
        val gradient = RadialGradient(
            centre, centre, centre,
            intArrayOf(
                AndroidColor.argb(255, 255, 244, 214),
                AndroidColor.argb(224, 255, 170, 40),
                AndroidColor.argb(0, 255, 90, 0),
            ),
            floatArrayOf(0f, 0.35f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(centre, centre, centre, fillPaint(shader = gradient))
    }
}

@Composable
internal fun SplashIntroOverlay(reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Debug-only freeze for KVM screenshots; an explicit hold also wins
    // over reduce-motion so the frozen frame can always be captured.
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
    val layers = remember { SplashLayers() }
    var finished by remember { mutableStateOf(false) }

    DisposableEffect(layers) {
        onDispose { layers.recycle() }
    }
    // A loaded setting turning reduce-motion on stops the intro (and frees
    // the cached layers) immediately instead of finishing it.
    LaunchedEffect(reduceMotion, hold) {
        if (reduceMotion && hold == null) layers.recycle()
    }

    if (finished || ((reduceMotion || animatorScale == 0f) && hold == null)) return

    val progress = remember { Animatable(hold ?: 0f) }
    LaunchedEffect(hold, animatorScale) {
        if (hold == null) {
            // Start the clock only after the first frame (cached layers
            // baked) is actually on screen: starting in LaunchedEffect
            // burned the sweep/pop while the main thread baked bitmaps,
            // so on device only the static emblem was seen
            // (verdict 2026-12-28).
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            // Honour the system animator scale (0 already returned above).
            val durationMs = (SPLASH_INTRO_MS * animatorScale.coerceIn(0.25f, 2f))
                .toInt().coerceAtLeast(1)
            progress.animateTo(1f, tween(durationMs, easing = LinearEasing))
            layers.recycle()
            finished = true
        }
    }
    val play = remember { playPath() }
    val note = remember { notePath() }
    val embers = remember { emberTable() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .testTag("splash_intro"),
    ) {
        // Progress is read only in the draw phase: each frame redraws this
        // Canvas (cached-layer blits + transforms/alpha) without
        // recomposing anything.
        val frame = splashFrameAt(progress.value)
        val alpha = frame.overlayAlpha
        drawRect(Color.Black, alpha = alpha)

        val minDim = min(size.width, size.height)
        // Emblem is the hero (272dp cap); the play keeps the exact 240dp
        // box of the system splash icon so the handoff does not jump.
        val emblemPx = min(272.dp.toPx(), minDim * 0.84f)
        val playBoxPx = min(240.dp.toPx(), minDim * 0.78f)
        val centreX = size.width / 2f
        val centreY = size.height * frame.centreYFrac

        layers.ensure(size.width.toInt(), size.height.toInt(), emblemPx.toInt())

        // Breathing auras, then satin waves/ribbons with a small parallax
        // settle as the scene fades in.
        layers.aura?.let { aura ->
            withTransform({
                scale(frame.auraScale, frame.auraScale, Offset(centreX, centreY))
            }) {
                drawImage(
                    image = aura,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    alpha = alpha * frame.auraAlpha,
                    filterQuality = FilterQuality.Low,
                )
            }
        }
        val satinOffsetY = (1f - frame.sceneAlpha) * 18.dp.toPx()
        layers.satin?.let { satin ->
            withTransform({
                translate(0f, satinOffsetY)
            }) {
                drawImage(
                    image = satin,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    alpha = alpha * frame.sceneAlpha,
                    filterQuality = FilterQuality.Low,
                )
            }
        }

        // Pulsing halo + soundwave pulse rings behind the emblem.
        layers.halo?.let { halo ->
            val haloPx = (emblemPx * 1.38f * frame.haloScale).toInt()
            drawImage(
                image = halo,
                dstOffset = IntOffset(
                    (centreX - haloPx / 2f).toInt(),
                    (centreY - haloPx / 2f).toInt(),
                ),
                dstSize = IntSize(haloPx, haloPx),
                alpha = alpha * frame.haloAlpha,
                filterQuality = FilterQuality.Low,
            )
        }
        layers.pulseRing?.let { ring ->
            for ((pulseScale, pulseAlpha) in listOf(
                frame.pulse1Scale to frame.pulse1Alpha,
                frame.pulse2Scale to frame.pulse2Alpha,
            )) {
                if (pulseAlpha <= 0.01f) continue
                val ringPx = (emblemPx * 1.16f * pulseScale).toInt()
                drawImage(
                    image = ring,
                    dstOffset = IntOffset(
                        (centreX - ringPx / 2f).toInt(),
                        (centreY - ringPx / 2f).toInt(),
                    ),
                    dstSize = IntSize(ringPx, ringPx),
                    alpha = alpha * pulseAlpha,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }

        // Ember particles: fixed count, deterministic paths, sprite blits.
        layers.emberDot?.let { dot ->
            if (frame.particleAlpha > 0.01f) {
                val p = progress.value
                for (ember in embers) {
                    val twinkle = 0.35f + 0.65f *
                        abs(sin(PI * (p * 1.5f + ember.phase))).toFloat()
                    val x = (ember.xFrac +
                        0.018f * sin(2.0 * PI * (p + ember.phase)).toFloat()) * size.width
                    val y = (ember.yFrac - ember.riseFrac * p) * size.height
                    val dotPx = (ember.radiusDp.dp.toPx() * 2f).toInt().coerceAtLeast(2)
                    drawImage(
                        image = dot,
                        dstOffset = IntOffset(
                            (x - dotPx / 2f).toInt(),
                            (y - dotPx / 2f).toInt(),
                        ),
                        dstSize = IntSize(dotPx, dotPx),
                        alpha = alpha * frame.particleAlpha * twinkle,
                        filterQuality = FilterQuality.Low,
                    )
                }
            }
        }

        // Crescent emblem: sweep/orbit rotation + breathing scale, all as
        // a transform over the cached bitmap.
        layers.emblem?.let { emblem ->
            val emblemDrawPx = (emblemPx * frame.emblemScale * frame.logoScale).toInt()
            withTransform({
                rotate(frame.emblemRotationDeg, Offset(centreX, centreY))
            }) {
                drawImage(
                    image = emblem,
                    dstOffset = IntOffset(
                        (centreX - emblemDrawPx / 2f).toInt(),
                        (centreY - emblemDrawPx / 2f).toInt(),
                    ),
                    dstSize = IntSize(emblemDrawPx, emblemDrawPx),
                    alpha = alpha * frame.emblemAlpha,
                    // Medium (not Low): rotated cached bitmap, Low aliases
                    // the crescent edges into visible steps.
                    filterQuality = FilterQuality.Medium,
                )
            }
        }

        // Play + note vector paths in the 432-unit icon box.
        val playScaleFactor = playBoxPx / 432f
        withTransform({
            translate(centreX - 216f * playScaleFactor, centreY - 216f * playScaleFactor)
            scale(
                playScaleFactor * frame.logoScale,
                playScaleFactor * frame.logoScale,
                Offset(216f, 216f),
            )
        }) {
            withTransform({
                rotate(frame.playRotationDeg, Offset(216f, 216f))
                val s = 0.58f * frame.playScale
                scale(s, s, Offset(216f, 216f))
            }) {
                withTransform({ translate(0f, 7f) }) {
                    drawPath(play, Color(0xFF424DFF), alpha = alpha * 0.22f)
                }
                drawPath(
                    play,
                    brush = Brush.linearGradient(
                        colors = listOf(Color.White, Color(0xFFB9C2FF)),
                        start = Offset(120f, 80f),
                        end = Offset(340f, 330f),
                    ),
                    alpha = alpha,
                )
                // Sheen sweep clipped to the play shape.
                val sheen = frame.sheenProgress
                if (sheen > 0f && sheen < 1f) {
                    val sheenX = 70f + sheen * 320f
                    clipPath(play) {
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.55f),
                                    Color.Transparent,
                                ),
                                start = Offset(sheenX - 80f, 340f),
                                end = Offset(sheenX + 80f, 80f),
                            ),
                            topLeft = Offset(90f, 50f),
                            size = Size(300f, 300f),
                            alpha = alpha * sin(PI * sheen).toFloat(),
                        )
                    }
                }
                withTransform({ translate(0f, -24f + frame.noteOffsetY) }) {
                    withTransform({
                        rotate(frame.noteRotationDeg, Offset(228f, 214f))
                        scale(frame.noteScale, frame.noteScale, Offset(228f, 214f))
                    }) {
                        drawPath(note, Color.Black, alpha = alpha * frame.noteAlpha)
                        drawOval(
                            color = Color.Black,
                            topLeft = Offset(180f, 248f),
                            size = Size(56f, 48f),
                            alpha = alpha * frame.noteAlpha,
                        )
                    }
                }
            }
        }

        // Loading: 5-bar equalizer over the red-yellow progress pill.
        if (frame.loadingAlpha > 0.01f) {
            val eqCentreY = min(centreY + emblemPx * 0.64f, size.height * 0.84f)
            val barWidth = 5.dp.toPx()
            val barGap = 7.dp.toPx()
            val maxBarHeight = 26.dp.toPx()
            val totalWidth = barWidth * 5 + barGap * 4
            for (i in 0 until 5) {
                val barHeight = maxBarHeight * equalizerLevelAt(i, progress.value)
                drawRoundRect(
                    color = EqualizerColors[i],
                    topLeft = Offset(
                        centreX - totalWidth / 2f + i * (barWidth + barGap),
                        eqCentreY - barHeight / 2f,
                    ),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    alpha = alpha * frame.loadingAlpha,
                )
            }
            val pillWidth = min(180.dp.toPx(), size.width * 0.52f)
            val pillHeight = 6.dp.toPx()
            val pillTop = min(eqCentreY + 30.dp.toPx(), size.height - 40.dp.toPx())
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(centreX - pillWidth / 2f, pillTop),
                size = Size(pillWidth, pillHeight),
                cornerRadius = CornerRadius(pillHeight / 2f, pillHeight / 2f),
                alpha = alpha * frame.loadingAlpha * 0.14f,
            )
            if (frame.progressFill > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFFFF3800), Color(0xFFFFCB08)),
                        startX = centreX - pillWidth / 2f,
                        endX = centreX + pillWidth / 2f,
                    ),
                    topLeft = Offset(centreX - pillWidth / 2f, pillTop),
                    size = Size(
                        maxOf(pillWidth * frame.progressFill, pillHeight),
                        pillHeight,
                    ),
                    cornerRadius = CornerRadius(pillHeight / 2f, pillHeight / 2f),
                    alpha = alpha * frame.loadingAlpha,
                )
            }
        }
    }
}
