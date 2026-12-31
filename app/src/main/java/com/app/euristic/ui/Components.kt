package com.app.euristic.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.app.euristic.R
import com.app.euristic.data.RendererParser
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.data.formatDuration
import com.kyant.backdrop.Backdrop
import com.app.euristic.BuildConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Backdrop AGSL effects need API 31+ (lens refraction API 33+); below that
 *  every glass surface falls back to a translucent tint + chromatic edge. */
// SPOOF_SDK_INT is 0 in every normal build. The tinydroid CI trial
// (-PspoofSdk=35) forces these gates open on an AOSP 11 framework to
// measure whether the AGSL path crashes there; it is not Android 15.
val glassEffectsSupported: Boolean
    get() = BuildConfig.SPOOF_SDK_INT >= Build.VERSION_CODES.S ||
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
val lensEffectsSupported: Boolean
    get() = BuildConfig.SPOOF_SDK_INT >= Build.VERSION_CODES.TIRAMISU ||
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Faint chromatic fringe brush: two opposing, heavily desaturated arcs
 * (cool vs warm, ~80% toward white) fading through near-transparent white,
 * the way a real lens edge splits light. NEVER a saturated full-spectrum
 * ring (verdict KVM id_ID_30_settings: "kok ada pelangi pelanginya sih?").
 * When [tint] (artwork/content colour behind the glass) is known, the warm
 * arc follows it instead of a fixed hue, so the fringe belongs to the
 * content behind the surface. Colour/alpha only -- no extra blur pass.
 */
private fun fringeBrush(
    center: Offset,
    alpha: Float,
    tint: Color? = null,
    strength: Float = 0.20f,
    // Navbar lens only: extra saturation+alpha for the NORTH (top)
    // arc while pressed, where the reference prism splits hardest.
    // Default 0 keeps every static surface's fringe unchanged.
    topBoost: Float = 0f,
): Brush {
    val cool = lerp(
        Color.White, Color(0xFF0A84FF), (strength + topBoost).coerceAtMost(1f),
    ).copy(alpha = (alpha + topBoost * 0.55f).coerceAtMost(1f))
    val warmBase = if (tint != null && tint != Color.Unspecified) tint else Color(0xFFFF6482)
    // Bottom pink muted (Gemini ronde 4): the SOUTH arc is only a
    // faint warm reflection, never a pink band competing with the
    // top prism. Artwork tint still follows content colour.
    val warm = if (tint != null && tint != Color.Unspecified) {
        lerp(Color.White, warmBase, strength + 0.02f).copy(alpha = alpha)
    } else {
        lerp(Color.White, warmBase, strength * 0.45f).copy(alpha = alpha * 0.55f)
    }
    val clear = Color.White.copy(alpha = alpha * 0.30f)
    // Prism multi-stop on the NORTH arc only (Gemini audit ronde 3):
    // a real lens edge does not split into one flat blue -- the top
    // rim runs violet -> blue -> cyan into a bright white meniscus
    // line at the very top (where the glass surface curves away),
    // then back out cyan -> blue. Stops stay tight around 0.75 so
    // the sides remain clear; this is a rim highlight, never a
    // saturated full-spectrum ring. Saturation/alpha still scale
    // with strength/topBoost exactly like the single-stop version.
    val prism = (strength + topBoost).coerceAtMost(1f)
    val prismAlpha = (alpha + topBoost * 0.55f).coerceAtMost(1f)
    // Saturation raised + warm shoulders (Gemini ronde 4): the
    // reference split is vivid at the rim and warms toward the
    // shoulders where the curve turns away.
    val violet = lerp(Color.White, Color(0xFFBF5AF2), prism * 0.98f)
        .copy(alpha = prismAlpha * 0.92f)
    val cyan = lerp(Color.White, Color(0xFF64D2FF), prism)
        .copy(alpha = prismAlpha)
    val warmShoulder = lerp(Color.White, Color(0xFFFF9F0A), prism * 0.85f)
        .copy(alpha = prismAlpha * 0.60f)
    // White meniscus: the bright surface-tension line at the top
    // edge. Alpha follows the fringe alpha so idle stays faint.
    val meniscus = Color.White.copy(alpha = prismAlpha)
    // Sweep angle 0 = east, clockwise: strong arcs land on the
    // SOUTH (0.25) and NORTH (0.75) rim -- the reference lens splits
    // light at its top/bottom edges, sides stay clear. The old
    // east/west arcs read as a coloured ring around the oval.
    // Top prism widened 0.56..0.94 (Gemini ronde 4): the split
    // spans most of the upper rim like the reference, not a tight
    // notch at 0.75. Sides (0/0.5) stay clear.
    return Brush.sweepGradient(
        0f to clear,
        0.25f to warm,
        0.44f to clear,
        0.56f to warmShoulder,
        0.62f to violet,
        0.68f to cool,
        0.72f to cyan,
        0.75f to meniscus,
        0.78f to cyan,
        0.82f to cool,
        0.88f to violet,
        0.94f to warmShoulder,
        1f to clear,
        center = center,
    )
}

/**
 * Specular rim + chromatic fringe for the navbar lens. [press] is
 * read inside the draw phase so press/drag frames never recompose the bar.
 * ONE ring only: fringe + top/bottom specular share the same stroke
 * geometry; the old inset white hairline drew a second concentric ring
 * inside it (double-ring verdict). Idle the fringe is barely there
 * (alpha 0.05); pressed it rises (alpha 0.55, top arc saturated via
 * topBoost) and settles back with the press spring. The rim is inset
 * by half its stroke so the full band stays inside the layer bounds.
 */
private fun Modifier.lensRim(press: () -> Float): Modifier = drawWithCache {
    // Zero-alloc while dragging: brushes/strokes are built ONCE per
    // size here; press is read only inside onDrawWithContent, so a
    // press change invalidates the draw without rebuilding the cache
    // (reading press in this cache block re-allocated every gradient
    // on every drag frame). Press-varying alpha goes through the
    // draw alpha parameter; the fringe strength ramp (0.16 -> 0.54)
    // crossfades two cached fringe brushes with weights (1-p)/p of
    // the same total alpha 0.05 + 0.50p, so idle/pressed endpoints
    // are identical to the old single-brush ramp.
    val center = Offset(size.width / 2f, size.height / 2f)
    val fringeIdle = fringeBrush(center = center, alpha = 1f, strength = 0.16f)
    // Pressed top prism near-pure blue (strength 0.54->0.92 via
    // topBoost); bottom warm arc stays muted, never a rainbow ring.
    val fringePressed = fringeBrush(
        center = center, alpha = 1f, strength = 0.54f, topBoost = 0.38f,
    )
    val topSpecular = Brush.verticalGradient(
        listOf(Color.White, Color.Transparent),
        startY = 0f, endY = size.height * 0.5f,
    )
    val bottomSpecular = Brush.verticalGradient(
        listOf(Color.Transparent, Color.White),
        startY = size.height * 0.55f, endY = size.height,
    )
    // White meniscus pill (Gemini ronde 4), cached: a short bright
    // pill hugging the top-centre rim -- the surface-tension
    // highlight of the reference lens. Brush + geometry built once
    // per size; draw only scales alpha with press.
    val meniscusPillWidth = size.width * 0.46f
    val meniscusPillHeight = 3.dp.toPx()
    val meniscusPillTopLeft = Offset(
        (size.width - meniscusPillWidth) / 2f,
        1.5.dp.toPx(),
    )
    val meniscusPillBrush = Brush.horizontalGradient(
        listOf(Color.Transparent, Color.White, Color.Transparent),
        startX = meniscusPillTopLeft.x,
        endX = meniscusPillTopLeft.x + meniscusPillWidth,
    )
    // Cached strokes (Gemini audit ronde 3): Stroke is immutable and
    // its width follows press continuously, so allocating three per
    // draw put GC pressure on every drag frame. Press is quantised
    // to 1/32 steps for stroke WIDTH only (sub-pixel difference,
    // alpha/geometry still read the exact press) and all 33 widths
    // are built once per size here -- zero Stroke allocation in draw.
    val fringeStrokes = Array(33) { i ->
        Stroke(width = (0.8f + 1.6f * (i / 32f)).dp.toPx())
    }
    val topStrokes = Array(33) { i ->
        Stroke(width = (1.1f + 0.4f * (i / 32f)).dp.toPx())
    }
    val bottomStrokes = Array(33) { i ->
        Stroke(width = (1.0f + 0.4f * (i / 32f)).dp.toPx())
    }
    onDrawWithContent {
        drawContent()
        val p = press().coerceIn(0f, 1f)
        val rimWidth = (0.8f + 1.6f * p).dp.toPx()
        val inset = rimWidth / 2f
        val rimSize = Size(size.width - rimWidth, size.height - rimWidth)
        val radius = rimSize.minDimension / 2f
        val fringeAlpha = 0.06f + 0.78f * p
        val strokeStep = (p * 32f).toInt().coerceIn(0, 32)
        val fringeStroke = fringeStrokes[strokeStep]
        if (p < 1f) {
            drawRoundRect(
                brush = fringeIdle,
                topLeft = Offset(inset, inset),
                size = rimSize,
                cornerRadius = CornerRadius(radius, radius),
                style = fringeStroke,
                alpha = fringeAlpha * (1f - p),
            )
        }
        if (p > 0f) {
            drawRoundRect(
                brush = fringePressed,
                topLeft = Offset(inset, inset),
                size = rimSize,
                cornerRadius = CornerRadius(radius, radius),
                style = fringeStroke,
                alpha = fringeAlpha * p,
            )
        }
        // Specular highlight sweeping the top edge, faint refraction at
        // bottom -- same geometry as the fringe, so it brightens the
        // single ring instead of drawing a second one inside it.
        val topStroke = topStrokes[strokeStep]
        drawRoundRect(
            brush = topSpecular,
            topLeft = Offset(inset, inset),
            size = rimSize,
            cornerRadius = CornerRadius(radius, radius),
            style = topStroke,
            // Alpha diturunkan (Gemini ronde 3): the white meniscus
            // in fringeBrush now carries the top-edge highlight, so
            // this specular only needs to soften it -- at the old
            // 0.32+0.24p it stacked into a milky white band.
            // Sheen 0.08+0.06p (Gemini ronde 4): meniscus pill +
            // prism carry the top highlight now.
            alpha = 0.08f + 0.06f * p,
        )
        drawRoundRect(
            brush = meniscusPillBrush,
            topLeft = meniscusPillTopLeft,
            size = Size(meniscusPillWidth, meniscusPillHeight),
            cornerRadius = CornerRadius(
                meniscusPillHeight / 2f, meniscusPillHeight / 2f,
            ),
            alpha = 0.10f + 0.55f * p,
        )
        val bottomStroke = bottomStrokes[strokeStep]
        drawRoundRect(
            brush = bottomSpecular,
            topLeft = Offset(inset, inset),
            size = rimSize,
            cornerRadius = CornerRadius(radius, radius),
            style = bottomStroke,
            alpha = 0.12f + 0.14f * p,
        )
    }
}

/**
 * Near-white glass edge with a barely-there chromatic fringe for static
 * surfaces (pills, sheets, dialogs without a backdrop). [alpha] caps the
 * fringe only; the defining edge is the white specular hairline.
 * [fringeTint] lets the fringe follow the artwork/content behind.
 */
fun Modifier.chromaticEdge(
    shape: Shape,
    alpha: Float = 0.10f,
    fringeTint: Color? = null,
): Modifier = this.drawWithCache {
    // Cached brushes: static edge, rebuilt only on size change.
    val radius = size.minDimension / 2f
    val fringe = fringeBrush(
        center = Offset(size.width / 2f, size.height / 2f),
        alpha = alpha,
        tint = fringeTint,
    )
    val specular = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.35f), Color.Transparent),
        startY = 0f, endY = size.height * 0.45f,
    )
    val fringeStroke = 1.2.dp.toPx()
    val specularStroke = 1.1.dp.toPx()
    onDrawWithContent {
        drawContent()
        drawRoundRect(
            brush = fringe,
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = fringeStroke),
        )
        // Specular highlight along the top edge.
        drawRoundRect(
            brush = specular,
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = specularStroke),
        )
    }
}

/**
 * Liquid-glass surface. With a [backdrop] on API 31+ this is real Kyant0
 * blur/vibrancy/lens refraction of the content behind; otherwise a dark
 * translucent capsule with a near-white edge (readable in light and dark).
 *
 * The glass surface must be a sibling ABOVE the `layerBackdrop` content,
 * never inside it: drawing a backdrop from within its own recorded layer
 * makes that GraphicsLayer contain a draw of itself, and the cyclic
 * RenderNode tree stack-overflows RenderThread in libhwui prepareTreeImpl.
 * Surfaces inside the recorded layer must pass `backdrop = null`.
 */

/**
 * Play<->pause shape morph (user tegas 2026-12-29: "JANGAN KAKU"):
 * the triangle literally splits into the two pause bars (and merges
 * back) on a bouncy spring, with a squash scale through the morph.
 */
@Composable
fun PlayPauseMorphIcon(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    // State (not a delegate): read ONLY in the graphicsLayer and
    // Canvas draw lambdas below, never in composition, so morph
    // frames invalidate layer+draw without recomposing.
    val progressState = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = if (reduceMotion) {
            androidx.compose.animation.core.tween(0)
        } else {
            androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 320f)
        },
        label = "playPauseMorph",
    )
    // Reused paths: morph frames rewound, never re-allocated
    // (Gemini audit 2027-01-01: Path+list alloc per animation frame).
    val leftPath = remember { androidx.compose.ui.graphics.Path() }
    val rightPath = remember { androidx.compose.ui.graphics.Path() }
    Canvas(
        modifier.graphicsLayer {
            val squash = 1f - 0.16f * kotlin.math.sin(
                progressState.value.coerceIn(0f, 1f) * Math.PI.toFloat(),
            )
            scaleX = squash
            scaleY = 2f - squash
        },
    ) {
        val w = size.width; val h = size.height
        val progress = progressState.value
        fun lerp(a: Float, b: Float) = a + (b - a) * progress
        // Left half: play flank -> left pause bar.
        leftPath.rewind()
        leftPath.moveTo(lerp(0.34f, 0.30f) * w, lerp(0.24f, 0.26f) * h)
        leftPath.lineTo(lerp(0.54f, 0.44f) * w, lerp(0.37f, 0.26f) * h)
        leftPath.lineTo(lerp(0.54f, 0.44f) * w, lerp(0.63f, 0.74f) * h)
        leftPath.lineTo(lerp(0.34f, 0.30f) * w, lerp(0.76f, 0.74f) * h)
        leftPath.close()
        drawPath(leftPath, tint)
        // Right half: play tip -> right pause bar.
        rightPath.rewind()
        rightPath.moveTo(lerp(0.54f, 0.56f) * w, lerp(0.37f, 0.26f) * h)
        rightPath.lineTo(lerp(0.80f, 0.70f) * w, lerp(0.50f, 0.26f) * h)
        rightPath.lineTo(lerp(0.80f, 0.70f) * w, lerp(0.50f, 0.74f) * h)
        rightPath.lineTo(lerp(0.54f, 0.56f) * w, lerp(0.63f, 0.74f) * h)
        rightPath.close()
        drawPath(rightPath, tint)
    }
}

/**
 * Prev/next icon: triangle + bar that slides toward its direction
 * and elastically scales whenever THIS button is pressed. [trigger]
 * is the button's own press counter, incremented only in its own
 * onClick (user tegas 2026-12-30: "animasi nya satu satu, bukan
 * kalo dipencet satu tombol semuanya ikut beranimasi"). It must
 * NEVER be keyed on the song id: a song change would lunge prev
 * AND next together. Press stretch comes from liquidStretch.
 */
@Composable
fun SkipMorphIcon(
    next: Boolean,
    trigger: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    val lunge = remember { androidx.compose.animation.core.Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(trigger) {
        if (first) { first = false; return@LaunchedEffect }
        if (!reduceMotion) {
            lunge.snapTo(1f)
            lunge.animateTo(
                0f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.45f, stiffness = 300f,
                ),
            )
        }
    }
    val triPath = remember { androidx.compose.ui.graphics.Path() }
    Canvas(
        modifier.graphicsLayer {
            val dir = if (next) 1f else -1f
            translationX = dir * lunge.value * size.width * 0.22f
            val scale = 1f + 0.18f * kotlin.math.abs(lunge.value)
            scaleX = scale
            scaleY = 2f - scale
        },
    ) {
        val w = size.width; val h = size.height
        triPath.rewind()
        if (next) {
            triPath.moveTo(w * 0.22f, h * 0.26f)
            triPath.lineTo(w * 0.62f, h * 0.50f)
            triPath.lineTo(w * 0.22f, h * 0.74f)
        } else {
            triPath.moveTo(w * 0.78f, h * 0.26f)
            triPath.lineTo(w * 0.38f, h * 0.50f)
            triPath.lineTo(w * 0.78f, h * 0.74f)
        }
        triPath.close()
        drawPath(triPath, tint)
        val barX = if (next) w * 0.68f else w * 0.24f
        drawRoundRect(
            tint,
            topLeft = androidx.compose.ui.geometry.Offset(barX, h * 0.26f),
            size = androidx.compose.ui.geometry.Size(w * 0.09f, h * 0.48f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.045f),
        )
    }
}

@Composable
fun Modifier.liquidGlass(
    backdrop: Backdrop?,
    shape: Shape = LensShape,
    tint: Color = Color.Unspecified,
    lensAmountDp: Float = 18f,
    chromatic: Boolean = true,
    fringeTint: Color? = null,
    // Refraction (lens SDF shader) is the expensive half of the effect.
    // Only the moving navbar lens needs it (it does not use this
    // modifier); static chrome (bar, search, mini-player, island,
    // icon buttons) keeps blur+highlight+chromatic edge, which reads
    // the same at pill size but drops one lens shader pass per
    // surface from every frame the backdrop layer re-records
    // (scroll, flame, navbar drag). Default OFF so a new static
    // caller cannot silently re-add the pass; opting in is still
    // tier-gated by staticChromeRefraction below.
    refract: Boolean = false,
    blurCapDp: Float = Float.MAX_VALUE,
    // Menu background only: one static full-screen blur at a fixed
    // large radius (reference background is artwork colour blobs).
    // A single pass while the menu is open replaces the per-panel
    // backdrop passes; radius cost is sublinear (downsampled).
    blurDpOverride: Float? = null,
): Modifier {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    val fallbackTint = if (tint != Color.Unspecified) tint
        else Color(0xFF101214).copy(alpha = 0.72f)
    val density = LocalDensity.current
    // Device-class adaptation: weak devices get a smaller blur radius,
    // no vibrancy pass and no lens refraction shader automatically
    // (see DeviceTierPolicy); capable devices keep the full glass.
    val tier = DeviceTierDetector.tier(LocalContext.current)
    val blurPx = with(density) {
        (blurDpOverride ?: minOf(
            DeviceTierPolicy.glassBlurDp(
                tier, DeviceTierDetector.refreshHz(LocalContext.current),
            ),
            blurCapDp,
        )).dp.toPx()
    }
    val lensHeightPx = with(density) { (lensAmountDp * 0.75f).dp.toPx() }
    val lensAmountPx = with(density) { lensAmountDp.dp.toPx() }
    // Cached across draws: allocating a gradient brush + highlight
    // copy inside onDrawSurface ran on every backdrop re-record
    // (scroll/flame/drag frames) for every glass surface.
    val specularBrush = remember(dark) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (dark) 0.16f else 0.38f),
            0.45f to Color.Transparent,
            1f to Color.Black.copy(alpha = if (dark) 0.08f else 0.06f),
        )
    }
    val glassHighlight = remember { Highlight.Default.copy(alpha = 0.85f) }
    var result = this
    result = if (backdrop != null && glassEffectsSupported) {
        result.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                if (DeviceTierPolicy.glassVibrancy(tier)) vibrancy()
                blur(blurPx)
                if (refract && lensEffectsSupported &&
                    DeviceTierPolicy.staticChromeRefraction(tier)
                ) {
                    lens(lensHeightPx, lensAmountPx, depthEffect = false, chromaticAberration = chromatic)
                }
            },
            highlight = { glassHighlight },
            shadow = {
                Shadow(
                    radius = DeviceTierPolicy.chromeShadowDp(tier).dp,
                    color = Color.Black.copy(alpha = 0.45f),
                )
            },
            // Inner shadow only on FULL: one SDF pass fewer per chrome
            // surface on G99-class GPUs (see DeviceTierPolicy).
            innerShadow = if (DeviceTierPolicy.glassInnerShadow(tier)) {
                { InnerShadow(radius = 5.dp) }
            } else {
                null
            },
            onDrawSurface = {
                drawRect(fallbackTint.copy(alpha = fallbackTint.alpha * 0.35f))
                // Specular depth in the same pass (flat-UI verdict
                // 2026-12-30): light falls from the top edge and
                // settles into a soft bottom shade, so the surface
                // reads as thick glass, not a flat tint. No extra
                // blur/SDF pass: two gradient rects in onDrawSurface.
                drawRect(specularBrush)
            },
        )
    } else {
        result
            .shadow(DeviceTierPolicy.chromeShadowDp(tier).dp, shape)
            .clip(shape)
            .background(fallbackTint)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = if (dark) 0.14f else 0.35f), Color.Transparent),
                ),
            )
    }
    if (chromatic && !(backdrop != null && refract && lensEffectsSupported)) {
        result = result.chromaticEdge(shape, alpha = 0.10f, fringeTint = fringeTint)
    }
    return result
}

fun Color.luminanceIsDark(): Boolean =
    (0.299f * red + 0.587f * green + 0.114f * blue) < 0.5f

/**
 * Liquid-glass stretch for EVERY button (verdict HP 2026-12-27 18:29:
 * reference glass buttons are pulled and stretched by the finger, then
 * spring back; the old Kamu header buttons were white-filled circles with
 * a thin rainbow outline and did not move at all).
 *
 * [liquidStretch] is observation-only: it watches the pointer in the
 * Initial pass and never consumes moves, so it can wrap Material
 * Button/IconButton/TextButton/Chip, custom clickables, rows and pills
 * alike without breaking scrolling (a scroll takeover is detected via the
 * Final pass and the stretch springs back) or TalkBack (semantics are
 * untouched). The one thing it does consume is the UP event after a big
 * drag released inside the bounds, so a wide button dragged far does not
 * fire a wrong click; a small drag never cancels the tap, and releasing
 * outside the bounds is already cancelled by the inner clickable.
 *
 * Motion: press grows the surface a little with a spring, dragging
 * stretches it asymmetrically from the touch point (transform origin =
 * where the finger landed, perpendicular squash, slight follow
 * translation, rubber-band resistance), release springs back with
 * overshoot. Absolute growth is capped in dp, so small round buttons
 * stretch dramatically while full-width rows only breathe a few percent.
 * All animation state is read inside graphicsLayer, so drag frames never
 * recompose. Reduce-motion removes the layer entirely (tap accuracy and
 * the light haptic stay). Put it FIRST in a modifier chain so the whole
 * surface (background, clip, content) stretches, not just the content.
 */
@Composable
fun Modifier.liquidStretch(
    enabled: Boolean = true,
    maxStretch: Float = 0.24f,
): Modifier {
    val reduceMotion = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    // Drag/origin are plain float state, NOT Animatable: following the
    // finger used to scope.launch { snapTo } twice per move event (plus
    // four launches on down) in EVERY stretched surface -- rows under a
    // scrolling finger paid coroutine dispatch + Animatable mutex
    // queueing at input rate before scroll takeover cancelled them.
    // Direct state writes are read in the graphicsLayer below, so the
    // motion is identical; only the spring-back animates, via one
    // Animatable proxy job like the mini-player snap.
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var originX by remember { mutableFloatStateOf(0.5f) }
    var originY by remember { mutableFloatStateOf(0.5f) }
    var dragJob by remember { mutableStateOf<Job?>(null) }
    if (!enabled) return this
    val observed = this.pointerInput(reduceMotion) {
        val cancelPx = maxOf(viewConfiguration.touchSlop * 3f, 44.dp.toPx())
        val releasePx = 118.dp.toPx()
        var tracked: PointerId? = null
        var down = Offset.Zero
        var maxExcursion = 0f
        var cancelled = false
        var crossedCancel = false
        fun springBack() {
            scope.launch { press.animateTo(0f, spring(0.52f, 330f)) }
            val from = Offset(dragX, dragY)
            if (from == Offset.Zero) return
            dragJob?.cancel()
            dragJob = scope.launch {
                Animatable(from, Offset.VectorConverter).animateTo(
                    Offset.Zero, spring(0.42f, 270f),
                ) {
                    dragX = value.x
                    dragY = value.y
                }
            }
        }
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = if (tracked != null) {
                    event.changes.firstOrNull { it.id == tracked }
                } else {
                    event.changes.firstOrNull { it.pressed && !it.previousPressed }
                }
                if (change != null) {
                    when {
                        tracked == null && change.pressed -> {
                            tracked = change.id
                            down = change.position
                            maxExcursion = 0f
                            cancelled = false
                            crossedCancel = false
                            if (!reduceMotion) {
                                dragJob?.cancel()
                                dragJob = null
                                originX = (change.position.x /
                                    size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                originY = (change.position.y /
                                    size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                dragX = 0f
                                dragY = 0f
                                scope.launch { press.animateTo(1f, spring(0.58f, 430f)) }
                            }
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                        change.pressed -> {
                            val delta = change.position - down
                            maxExcursion = maxOf(maxExcursion, delta.getDistance())
                            if (!crossedCancel && maxExcursion > cancelPx) {
                                crossedCancel = true
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                            if (!cancelled && maxExcursion > releasePx) {
                                // Dragged far away: let go visually instead
                                // of stretching across the screen (also the
                                // scroll-away case the Final pass missed).
                                cancelled = true
                                if (!reduceMotion) springBack()
                            }
                            if (!cancelled && !reduceMotion) {
                                // Rubber band: 1:1 near the button, resisting
                                // as the finger pulls away from it.
                                dragX = liquidRubber(delta.x, size.width.toFloat())
                                dragY = liquidRubber(delta.y, size.height.toFloat())
                            }
                        }
                        else -> {
                            // UP / cancel of the tracked pointer. A big drag
                            // released inside must not click; consuming the
                            // UP in Initial stops the inner clickable (and
                            // any parent clickable) from firing. Outside the
                            // bounds the clickable already cancelled itself,
                            // and consuming there would kill scroll fling.
                            val margin = 8.dp.toPx()
                            val inside = change.position.x in -margin..(size.width + margin) &&
                                change.position.y in -margin..(size.height + margin)
                            if (maxExcursion > cancelPx && inside && !cancelled) {
                                change.consume()
                            }
                            tracked = null
                            if (!reduceMotion) springBack()
                        }
                    }
                }
                // Final pass of the SAME event: if a move was consumed by
                // someone else (scrollable ancestor, child drag), the
                // gesture is no longer a button press — spring back and
                // stop stretching while the list scrolls away.
                val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                if (tracked != null && !cancelled) {
                    val finalChange = finalEvent.changes.firstOrNull { it.id == tracked }
                    if (finalChange != null && finalChange.pressed &&
                        finalChange.isConsumed && maxExcursion > viewConfiguration.touchSlop
                    ) {
                        cancelled = true
                        if (!reduceMotion) springBack()
                    }
                }
            }
        }
    }
    if (reduceMotion) return observed
    return observed.graphicsLayer {
        // Layer phase only: press/drag frames never recompose the button.
        val p = press.value
        val dx = dragX
        val dy = dragY
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        // Cap absolute growth (~34dp) so wide rows stay subtle.
        val capX = liquidCap(maxStretch, w, 34.dp.toPx())
        val capY = liquidCap(maxStretch, h, 34.dp.toPx())
        scaleX = liquidScale(p, dx, capX, dy, capY)
        scaleY = liquidScale(p, dy, capY, dx, capX)
        translationX = dx * minOf(10.dp.toPx(), w * 0.10f)
        translationY = dy * minOf(10.dp.toPx(), h * 0.10f)
        transformOrigin = TransformOrigin(originX, originY)
    }
}

/** Rubber-band drag normalization: 1:1 near the button, resisting far away.
 *  Result is in (-1, 1); dragging one button-width gives ~0.64. */
internal fun liquidRubber(deltaPx: Float, sizePx: Float): Float =
    deltaPx / (abs(deltaPx) + sizePx.coerceAtLeast(1f) * 0.55f)

/** Absolute growth cap: small buttons may stretch [maxStretch], wide rows
 *  are limited to [capPx] of growth so they only breathe. */
internal fun liquidCap(maxStretch: Float, sizePx: Float, capPx: Float): Float =
    minOf(maxStretch, capPx / sizePx.coerceAtLeast(1f))

/** One axis of the stretch: press grow + drag stretch - perpendicular squash. */
internal fun liquidScale(
    press: Float,
    drag: Float,
    cap: Float,
    perpendicularDrag: Float,
    perpendicularCap: Float,
): Float = (1f + 0.045f * press + abs(drag) * cap -
    abs(perpendicularDrag) * perpendicularCap * 0.38f).coerceAtLeast(0.90f)

/**
 * Tap handling for custom glass buttons, replacing `.clickable` (no Material
 * ripple on glass). Pair with [liquidStretch] first in the chain, or use
 * [liquidStretchClickable]. Same accuracy contract: small drag still taps,
 * big drag / scroll takeover / release outside never fires. TalkBack gets
 * Role + onClick semantics, keyboard/DPAD gets focus + Enter/Space with a
 * visible focus ring.
 */
@Composable
fun Modifier.glassTap(
    enabled: Boolean = true,
    role: Role = Role.Button,
    contentDescription: String? = null,
    onClick: () -> Unit,
): Modifier {
    val currentOnClick by rememberUpdatedState(onClick)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusColor = MaterialTheme.colorScheme.primary
    var result = this
        .semantics {
            this.role = role
            if (contentDescription != null) this.contentDescription = contentDescription
            if (!enabled) disabled()
            onClick {
                if (!enabled) false else {
                    currentOnClick()
                    true
                }
            }
        }
        .focusable(enabled = enabled, interactionSource = interaction)
        .onKeyEvent { event ->
            val confirm = event.key == Key.Enter || event.key == Key.NumPadEnter ||
                event.key == Key.Spacebar || event.key == Key.DirectionCenter
            when {
                !enabled || !confirm -> false
                event.type == KeyEventType.KeyUp -> {
                    currentOnClick()
                    true
                }
                else -> true // swallow key-down so Space does not scroll
            }
        }
        .drawWithContent {
            drawContent()
            if (focused) {
                val inset = 1.5.dp.toPx()
                drawRoundRect(
                    color = focusColor,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2f, size.height - inset * 2f),
                    cornerRadius = CornerRadius(size.minDimension / 2f, size.minDimension / 2f),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
    if (enabled) {
        result = result.pointerInput(Unit) {
            val cancelPx = maxOf(viewConfiguration.touchSlop * 3f, 44.dp.toPx())
            awaitPointerEventScope {
                while (true) {
                    val downEvent = awaitPointerEvent(PointerEventPass.Main)
                    val downChange = downEvent.changes
                        .firstOrNull { it.pressed && !it.previousPressed }
                        ?: continue
                    // A nested clickable (e.g. the X on a search-history
                    // row) already consumed this down in the Main pass
                    // (children run before parents there). Firing anyway
                    // ran BOTH actions: remove + re-search, and the
                    // re-search re-recorded the entry being deleted.
                    if (downChange.isConsumed) continue
                    downChange.consume()
                    val id = downChange.id
                    val downPos = downChange.position
                    var maxExcursion = 0f
                    var cancelled = false
                    var upPos: Offset? = null
                    while (upPos == null) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == id } ?: continue
                        maxExcursion = maxOf(
                            maxExcursion,
                            (change.position - downPos).getDistance(),
                        )
                        if (change.pressed) {
                            // Do not consume moves: an ancestor scrollable
                            // may still take over, which cancels the tap.
                            val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                            val finalChange = finalEvent.changes
                                .firstOrNull { it.id == id }
                            if (finalChange != null && finalChange.isConsumed &&
                                maxExcursion > viewConfiguration.touchSlop
                            ) {
                                cancelled = true
                            }
                        } else {
                            upPos = change.position
                            if (!cancelled && !change.isConsumed &&
                                maxExcursion <= cancelPx
                            ) {
                                val margin = 8.dp.toPx()
                                val inside = upPos.x in -margin..(size.width + margin) &&
                                    upPos.y in -margin..(size.height + margin)
                                if (inside) {
                                    change.consume()
                                    currentOnClick()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    return result
}

/** [liquidStretch] + [glassTap] for custom buttons built from scratch. */
@Composable
fun Modifier.liquidStretchClickable(
    enabled: Boolean = true,
    role: Role = Role.Button,
    contentDescription: String? = null,
    onClick: () -> Unit,
): Modifier = this
    .liquidStretch(enabled = enabled)
    .glassTap(enabled = enabled, role = role, contentDescription = contentDescription, onClick = onClick)

/**
 * Glass button surface WITHOUT the rainbow chromatic rim and without a
 * white fill (verdict 18:29): translucent tint, specular top gradient,
 * hairline light border. With a real [backdrop] it blurs like the
 * navbar bar (static chrome: no lens refraction pass); inside a
 * recorded backdrop layer pass null (see [liquidGlass]).
 */
@Composable
fun Modifier.glassButtonSurface(
    shape: Shape = CircleShape,
    backdrop: Backdrop? = null,
): Modifier {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    if (backdrop != null && glassEffectsSupported) {
        return this.liquidGlass(backdrop, shape = shape, lensAmountDp = 16f, chromatic = false, refract = false)
    }
    val fill = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.05f)
    val borderColor = if (dark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.12f)
    return this
        .shadow(8.dp, shape)
        .clip(shape)
        .background(fill)
        .background(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = if (dark) 0.16f else 0.45f), Color.Transparent),
            ),
        )
        .border(1.dp, borderColor, shape)
}

/**
 * The shared round glass icon button (Kamu header help/settings, Recap
 * share, ...): outline Cupertino glyph on translucent glass, stretchy.
 * Pass a [glyph] for the hand-drawn outline icons or any [icon] vector
 * (Lucide outline icons fit; filled Material icons do not).
 */
@Composable
fun GlassIconButton(
    description: String,
    testTag: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    glyph: ImageVector? = null,
    size: Dp = 48.dp,
    backdrop: Backdrop? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .liquidStretch()
            .size(size)
            .glassButtonSurface(CircleShape, backdrop)
            .glassTap(contentDescription = description) { onClick() }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        val vector = glyph ?: icon
        if (vector != null) {
            Icon(
                vector,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(size * 0.48f),
            )
        }
    }
}

/** Stroke-only Cupertino-style chrome icons, drawn as vectors so they can
 *  drop into any Icon() slot. 24dp viewport, 1.9 stroke, round caps —
 *  matching the navbar glyphs. Filled Material icons stay only where the
 *  reference itself is filled (play/pause/skip, active heart). */
private fun cupertinoIcon(name: String, block: PathBuilderScope.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) { block(PathBuilderScope(this)) }
    }.build()

/** Thin wrapper so [cupertinoIcon] blocks read like the Canvas glyph code. */
private class PathBuilderScope(private val builder: androidx.compose.ui.graphics.vector.PathBuilder) {
    fun moveTo(x: Float, y: Float) = builder.moveTo(x, y)
    fun lineTo(x: Float, y: Float) = builder.lineTo(x, y)
    fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
        builder.curveTo(x1, y1, x2, y2, x3, y3)
    fun arcTo(rx: Float, ry: Float, theta: Float, large: Boolean, sweep: Boolean, x: Float, y: Float) =
        builder.arcTo(rx, ry, theta, large, sweep, x, y)
    fun close() = builder.close()
    fun circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        close()
    }
}

val CupertinoHelpIcon: ImageVector = cupertinoIcon("cupertino_help") {
    circle(12f, 12f, 8.6f)
    // Question mark: open arc into a short stem, dot below.
    moveTo(9.4f, 9.2f)
    curveTo(9.6f, 7.6f, 11f, 6.8f, 12.2f, 6.9f)
    curveTo(13.8f, 7f, 14.8f, 8.1f, 14.6f, 9.5f)
    curveTo(14.4f, 10.9f, 12.2f, 11.2f, 12.1f, 13.2f)
    moveTo(12.1f, 16.4f)
    lineTo(12.1f, 16.5f)
}

val CupertinoSettingsIcon: ImageVector = cupertinoIcon("cupertino_settings") {
    // Gear outline: 8 teeth as a smoothed alternating-radius polygon.
    val teeth = 8
    val steps = teeth * 12
    for (i in 0..steps) {
        val angle = i.toFloat() / steps * (2f * Math.PI.toFloat())
        val wave = sin(angle * teeth)
        val radius = 7.9f + 1.5f * wave / (0.35f + abs(wave))
        val x = 12f + radius * kotlin.math.cos(angle)
        val y = 12f + radius * sin(angle)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
    circle(12f, 12f, 3.1f)
}

val CupertinoShareIcon: ImageVector = cupertinoIcon("cupertino_share") {
    // Box with an arrow rising out of it (iOS share).
    moveTo(12f, 3.4f)
    lineTo(12f, 14.6f)
    moveTo(7.6f, 7.4f)
    lineTo(12f, 3.2f)
    lineTo(16.4f, 7.4f)
    moveTo(5.4f, 10.4f)
    lineTo(5.4f, 19.4f)
    curveTo(5.4f, 20.2f, 6f, 20.8f, 6.9f, 20.8f)
    lineTo(17.1f, 20.8f)
    curveTo(18f, 20.8f, 18.6f, 20.2f, 18.6f, 19.4f)
    lineTo(18.6f, 10.4f)
}

val CupertinoBackIcon: ImageVector = cupertinoIcon("cupertino_back") {
    moveTo(14.6f, 4.8f)
    lineTo(7.8f, 12f)
    lineTo(14.6f, 19.2f)
}

val CupertinoChevronRightIcon: ImageVector = cupertinoIcon("cupertino_chevron_right") {
    moveTo(9.4f, 4.8f)
    lineTo(16.2f, 12f)
    lineTo(9.4f, 19.2f)
}

val CupertinoChevronLeftIcon: ImageVector = cupertinoIcon("cupertino_chevron_left") {
    moveTo(14.6f, 4.8f)
    lineTo(7.8f, 12f)
    lineTo(14.6f, 19.2f)
}

val CupertinoChevronDownIcon: ImageVector = cupertinoIcon("cupertino_chevron_down") {
    moveTo(4.8f, 9.4f)
    lineTo(12f, 16.2f)
    lineTo(19.2f, 9.4f)
}

val CupertinoChevronUpIcon: ImageVector = cupertinoIcon("cupertino_chevron_up") {
    moveTo(4.8f, 14.6f)
    lineTo(12f, 7.8f)
    lineTo(19.2f, 14.6f)
}

val CupertinoCloseIcon: ImageVector = cupertinoIcon("cupertino_close") {
    moveTo(6.2f, 6.2f)
    lineTo(17.8f, 17.8f)
    moveTo(17.8f, 6.2f)
    lineTo(6.2f, 17.8f)
}

val CupertinoPlusIcon: ImageVector = cupertinoIcon("cupertino_plus") {
    moveTo(12f, 5f)
    lineTo(12f, 19f)
    moveTo(5f, 12f)
    lineTo(19f, 12f)
}

val CupertinoSearchIcon: ImageVector = cupertinoIcon("cupertino_search") {
    circle(10.6f, 10.6f, 6.4f)
    moveTo(15.4f, 15.4f)
    lineTo(20.4f, 20.4f)
}

val CupertinoCheckIcon: ImageVector = cupertinoIcon("cupertino_check") {
    moveTo(4.6f, 12.6f)
    lineTo(9.6f, 17.4f)
    lineTo(19.4f, 6.8f)
}

val CupertinoMoreIcon: ImageVector = cupertinoIcon("cupertino_more") {
    // Three outline dots (ellipsis), horizontal.
    circle(5f, 12f, 1.7f)
    circle(12f, 12f, 1.7f)
    circle(19f, 12f, 1.7f)
}

/**
 * Output/cast outline (screen + arcs from the bottom-left corner),
 * drawn in the same Cupertino stroke style as share/more so the three
 * Now Playing pill glyphs read as three different actions. The filled
 * Material cast glyph next to the outline share box read as two
 * identical cast icons at pill size (screenshot verdict 18:47).
 */
val CupertinoCastIcon: ImageVector = cupertinoIcon("cupertino_cast") {
    // Screen outline.
    moveTo(6.2f, 5.2f)
    lineTo(17.8f, 5.2f)
    curveTo(19.4f, 5.2f, 20.8f, 6.6f, 20.8f, 8.2f)
    lineTo(20.8f, 15.8f)
    curveTo(20.8f, 17.4f, 19.4f, 18.8f, 17.8f, 18.8f)
    lineTo(10.4f, 18.8f)
    // Broadcast arcs + dot, bottom-left.
    moveTo(3.4f, 14.6f)
    arcTo(4.2f, 4.2f, 0f, false, true, 7.6f, 18.8f)
    moveTo(3.4f, 11f)
    arcTo(7.8f, 7.8f, 0f, false, true, 11.2f, 18.8f)
    circle(4.1f, 18.1f, 0.8f)
}

val CupertinoSendIcon: ImageVector = cupertinoIcon("cupertino_send") {
    // Paper plane outline.
    moveTo(20.6f, 3.6f)
    lineTo(10.8f, 13.4f)
    moveTo(20.6f, 3.6f)
    lineTo(14.2f, 20.4f)
    lineTo(10.8f, 13.4f)
    lineTo(3.6f, 10f)
    close()
}

/**
 * Poster-editor toolbar glyphs (reference 2026-12-27): eight outline
 * Cupertino icons — Latar, Susun, Kaca, Cahaya, Film, Teks, Stiker,
 * Lagu — plus the shuffle mark on the Acak ready-style thumbnail.
 * Same 1.9 stroke as the rest of the chrome set above.
 */
val CupertinoPosterBackgroundIcon: ImageVector = cupertinoIcon("cupertino_poster_background") {
    // Photo frame: mountain + sun.
    moveTo(4.2f, 6.2f)
    lineTo(19.8f, 6.2f)
    curveTo(20.6f, 6.2f, 21.2f, 6.8f, 21.2f, 7.6f)
    lineTo(21.2f, 16.4f)
    curveTo(21.2f, 17.2f, 20.6f, 17.8f, 19.8f, 17.8f)
    lineTo(4.2f, 17.8f)
    curveTo(3.4f, 17.8f, 2.8f, 17.2f, 2.8f, 16.4f)
    lineTo(2.8f, 7.6f)
    curveTo(2.8f, 6.8f, 3.4f, 6.2f, 4.2f, 6.2f)
    close()
    circle(8.2f, 10f, 1.6f)
    moveTo(3.4f, 17.2f)
    lineTo(9.4f, 12.4f)
    lineTo(13.2f, 15.2f)
    lineTo(16.4f, 12.8f)
    lineTo(20.6f, 16.6f)
}

val CupertinoPosterArrangeIcon: ImageVector = cupertinoIcon("cupertino_poster_arrange") {
    // Four rounded tiles (layout grid).
    fun tile(x: Float, y: Float) {
        moveTo(x + 1.2f, y)
        lineTo(x + 6.2f, y)
        curveTo(x + 6.9f, y, x + 7.4f, y + 0.5f, x + 7.4f, y + 1.2f)
        lineTo(x + 7.4f, y + 6.2f)
        curveTo(x + 7.4f, y + 6.9f, x + 6.9f, y + 7.4f, x + 6.2f, y + 7.4f)
        lineTo(x + 1.2f, y + 7.4f)
        curveTo(x + 0.5f, y + 7.4f, x, y + 6.9f, x, y + 6.2f)
        lineTo(x, y + 1.2f)
        curveTo(x, y + 0.5f, x + 0.5f, y, x + 1.2f, y)
        close()
    }
    tile(3.4f, 3.4f)
    tile(13.2f, 3.4f)
    tile(3.4f, 13.2f)
    tile(13.2f, 13.2f)
}

val CupertinoPosterGlassIcon: ImageVector = cupertinoIcon("cupertino_poster_glass") {
    // Droplet outline.
    moveTo(12f, 3.2f)
    curveTo(12f, 3.2f, 5.8f, 10.2f, 5.8f, 14.2f)
    curveTo(5.8f, 17.6f, 8.6f, 20.4f, 12f, 20.4f)
    curveTo(15.4f, 20.4f, 18.2f, 17.6f, 18.2f, 14.2f)
    curveTo(18.2f, 10.2f, 12f, 3.2f, 12f, 3.2f)
    close()
    moveTo(9.2f, 14.6f)
    curveTo(9.2f, 16.4f, 10.4f, 17.8f, 12f, 18f)
}

val CupertinoPosterLightIcon: ImageVector = cupertinoIcon("cupertino_poster_light") {
    // Sun: circle + eight rays.
    circle(12f, 12f, 4.2f)
    moveTo(12f, 2.8f); lineTo(12f, 5f)
    moveTo(12f, 19f); lineTo(12f, 21.2f)
    moveTo(2.8f, 12f); lineTo(5f, 12f)
    moveTo(19f, 12f); lineTo(21.2f, 12f)
    moveTo(5.5f, 5.5f); lineTo(7.1f, 7.1f)
    moveTo(16.9f, 16.9f); lineTo(18.5f, 18.5f)
    moveTo(18.5f, 5.5f); lineTo(16.9f, 7.1f)
    moveTo(7.1f, 16.9f); lineTo(5.5f, 18.5f)
}

val CupertinoPosterFilmIcon: ImageVector = cupertinoIcon("cupertino_poster_film") {
    // Film strip: frame, sprocket columns, frame lines.
    moveTo(5.2f, 3.4f)
    lineTo(18.8f, 3.4f)
    curveTo(19.6f, 3.4f, 20.2f, 4f, 20.2f, 4.8f)
    lineTo(20.2f, 19.2f)
    curveTo(20.2f, 20f, 19.6f, 20.6f, 18.8f, 20.6f)
    lineTo(5.2f, 20.6f)
    curveTo(4.4f, 20.6f, 3.8f, 20f, 3.8f, 19.2f)
    lineTo(3.8f, 4.8f)
    curveTo(3.8f, 4f, 4.4f, 3.4f, 5.2f, 3.4f)
    close()
    moveTo(7.6f, 3.8f); lineTo(7.6f, 20.2f)
    moveTo(16.4f, 3.8f); lineTo(16.4f, 20.2f)
    moveTo(3.8f, 8.6f); lineTo(7.6f, 8.6f)
    moveTo(3.8f, 15.4f); lineTo(7.6f, 15.4f)
    moveTo(16.4f, 8.6f); lineTo(20.2f, 8.6f)
    moveTo(16.4f, 15.4f); lineTo(20.2f, 15.4f)
}

val CupertinoPosterTextIcon: ImageVector = cupertinoIcon("cupertino_poster_text") {
    // Capital T with serifs.
    moveTo(4.6f, 5.4f)
    lineTo(19.4f, 5.4f)
    moveTo(12f, 5.4f)
    lineTo(12f, 18.8f)
    moveTo(8.8f, 18.8f)
    lineTo(15.2f, 18.8f)
}

val CupertinoPosterStickerIcon: ImageVector = cupertinoIcon("cupertino_poster_sticker") {
    // Sticker square with the bottom-right corner peeling up.
    moveTo(5.2f, 3.8f)
    lineTo(18.8f, 3.8f)
    curveTo(19.6f, 3.8f, 20.2f, 4.4f, 20.2f, 5.2f)
    lineTo(20.2f, 13.6f)
    lineTo(13.6f, 20.2f)
    lineTo(5.2f, 20.2f)
    curveTo(4.4f, 20.2f, 3.8f, 19.6f, 3.8f, 18.8f)
    lineTo(3.8f, 5.2f)
    curveTo(3.8f, 4.4f, 4.4f, 3.8f, 5.2f, 3.8f)
    close()
    moveTo(20.2f, 13.6f)
    lineTo(14.8f, 13.6f)
    curveTo(14.1f, 13.6f, 13.6f, 14.1f, 13.6f, 14.8f)
    lineTo(13.6f, 20.2f)
    // Smile inside.
    circle(9.6f, 9.4f, 0.9f)
    circle(14.6f, 9.4f, 0.9f)
    moveTo(8.4f, 12.6f)
    curveTo(9.6f, 14.2f, 12.2f, 14.6f, 13.8f, 13.4f)
}

val CupertinoPosterSongsIcon: ImageVector = cupertinoIcon("cupertino_poster_songs") {
    // Music note outline.
    moveTo(9.4f, 18.2f)
    lineTo(9.4f, 5.8f)
    lineTo(19f, 3.8f)
    lineTo(19f, 16.2f)
    circle(6.6f, 18.2f, 2.8f)
    circle(16.2f, 16.2f, 2.8f)
}

val CupertinoShuffleIcon: ImageVector = cupertinoIcon("cupertino_shuffle") {
    // Two crossing arrows (Acak ready style).
    moveTo(3.6f, 6.4f)
    lineTo(7.4f, 6.4f)
    curveTo(11f, 6.4f, 13f, 17.6f, 16.6f, 17.6f)
    lineTo(20.4f, 17.6f)
    moveTo(17.2f, 14.4f)
    lineTo(20.6f, 17.6f)
    lineTo(17.2f, 20.8f)
    moveTo(3.6f, 17.6f)
    lineTo(7.4f, 17.6f)
    curveTo(9.2f, 17.6f, 10.4f, 15.4f, 11.6f, 12.6f)
    moveTo(14.2f, 8.6f)
    curveTo(15f, 7.2f, 15.8f, 6.4f, 16.6f, 6.4f)
    lineTo(20.4f, 6.4f)
    moveTo(17.2f, 3.2f)
    lineTo(20.6f, 6.4f)
    lineTo(17.2f, 9.6f)
}

/**
 * Song artwork at a bounded decode size. [requestPx] caps BOTH the
 * server-side thumbnail (Google URLs are rewritten to that size, so a
 * 52dp list row no longer downloads/decodes the 1200px cover) and the
 * Coil decode; the default covers surfaces up to ~85dp at 3x (list
 * rows pass 192, ~64dp at 3x -- the old 384 default decoded 4x the
 * pixels a 52dp row can show, ~590KB vs ~150KB per cover in the Coil
 * memory cache). Larger cards/full-bleed callers pass a larger cap.
 * No crossfade: the surfaceVariant placeholder is already behind it,
 * and a fade animation per row is pure draw cost while scrolling.
 */
@Composable
fun Artwork(
    song: Song,
    modifier: Modifier = Modifier,
    corner: Int = 14,
    requestPx: Int = 256,
) {
    val context = LocalContext.current
    // Placeholder painter, not a background modifier: the old
    // surfaceVariant fill was drawn under every loaded cover on every
    // scroll frame (one extra full-tile draw per visible row). Coil
    // only draws the placeholder while loading / on error, so the
    // loading look is identical and the steady state draws the image
    // alone. The no-URL branch keeps its explicit fill below.
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant
    val placeholder = remember(placeholderColor) { ColorPainter(placeholderColor) }
    Box(
        modifier = modifier
            .clip(RoundedRectangle(corner.dp))
            .then(
                if (song.artworkUrl.isBlank()) {
                    Modifier.background(placeholderColor)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (song.artworkUrl.isNotBlank()) {
            AsyncImage(
                model = remember(song.artworkUrl, requestPx) {
                    ImageRequest.Builder(context)
                        .data(RendererParser.resizeArtwork(song.artworkUrl, requestPx))
                        .size(requestPx, requestPx)
                        .crossfade(false)
                        .build()
                },
                contentDescription = song.title,
                placeholder = placeholder,
                error = placeholder,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                Icons.Rounded.MusicNote, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isFavorite: Boolean = false,
    isDownloaded: Boolean = false,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    /** Tap on the artist name (playlist/song lists); null = plain text. */
    onArtistClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .liquidStretch()
            .fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            // Tap plays; long-press opens the context menu and the same
            // finger can slide into it (ContextDrag.kt). Rows without a
            // menu keep the plain glass tap.
            .then(
                if (onMore != null) {
                    Modifier.longPressDragMenu(
                        longClickLabel = stringResource(R.string.more_options),
                        onClick = onClick,
                        onOpenMenu = onMore,
                    )
                } else {
                    Modifier.glassTap { onClick() }
                },
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("song_row_${song.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song, Modifier.size(52.dp), requestPx = 192)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (song.artist.isNotBlank()) {
                    Text(
                        song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = if (onArtistClick != null) {
                            // No nested liquidStretch: the row itself
                            // already stretches, so this was a second
                            // graphicsLayer + pointer observer per row
                            // double-transforming the artist text.
                            Modifier.clip(RoundedRectangle(8.dp))
                                .glassTap { onArtistClick() }
                                .padding(vertical = 2.dp)
                                .testTag("song_artist_${song.id}")
                        } else {
                            Modifier
                        },
                    )
                }
                // Subtitle = artist • album/duration. A single's
                // album is the song title itself ("Keong Racun /
                // Ajeng Febria • Keong Racun") and legacy saves can
                // carry album="&"; both are suppressed so the
                // duration shows instead of a duplicated title.
                val albumLabel = song.album.trim().takeUnless {
                    it.isBlank() ||
                        it.equals(song.title, ignoreCase = true) ||
                        it.equals(song.artist, ignoreCase = true) ||
                        it.none { ch -> ch.isLetterOrDigit() }
                }
                val rest = buildString {
                    // Duration first: album names truncated it away.
                    if (song.durationMs > 0) append(" • ${formatDuration(song.durationMs)}")
                    if (albumLabel != null) append(" • $albumLabel")
                }
                if (rest.isNotBlank()) {
                    Text(
                        rest,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (song.source == SongSource.LOCAL) {
            Badge(stringResource(R.string.local_badge)); Spacer(Modifier.width(6.dp))
        }
        if (isDownloaded) {
            Icon(Icons.Rounded.DownloadDone, stringResource(R.string.downloaded),
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        if (isFavorite) {
            Icon(Icons.Rounded.Favorite, stringResource(R.string.favorite),
                tint = EmberRed, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        if (onMore != null) {
            IconButton(onClick = onMore, modifier = Modifier.liquidStretch().testTag("song_more_${song.id}")) {
                Icon(CupertinoMoreIcon, contentDescription = stringResource(R.string.more_options))
            }
        }
    }
}

@Composable
fun Badge(text: String, modifier: Modifier = Modifier) {
    Surface(shape = Capsule(), color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}

enum class Tab(val labelRes: Int, val icon: ImageVector, val testTag: String, val symbolGlyph: String) {
    HOME(R.string.tab_home, Icons.Rounded.Home, "tab_home", ""),
    LIBRARY(R.string.tab_library, Icons.Rounded.LibraryMusic, "tab_library", ""),
    YOU(R.string.tab_you, Icons.Rounded.Person, "tab_you", ""),
}

/**
 * Liquid-glass navbar per the user reference (Auvalys video
 * 2026-12-31, frame-measured at 864px wide ~= 2.2px/dp): floating dark
 * translucent capsule (61dp) whose tint follows the page behind it, a
 * rest lens pill as wide as its tab and inset ~3dp top/bottom inside
 * the bar holding a FILLED white icon + label, and a separate circular
 * glass search button. Pressing grows the lens to ~1.08x wide and
 * ~1.44x tall (protruding ~10dp above and below the bar, measured
 * from the Auvalys drag frame; 1.20x read as a flat pill, verdict
 * 2026-12-31), turns it
 * clear glass with a thin specular rim and a faint chromatic edge,
 * and magnifies the filled icon + label beneath it ~1.16x
 * (side-by-side verdict 2026-12-31: giant icon / oval ring / double
 * label was wrong); dragging tracks the finger 1:1 with
 * rubber-band overshoot past the end tabs, release springs/snap.
 *
 * [pagerPosition] reads currentPage + pageOffsetFraction from the
 * HorizontalPager so swiping the content moves the lens in sync. It is a
 * lambda read via snapshotFlow (not during composition) because the offset
 * fraction changes every frame. Dragging the lens springs with
 * squash/stretch and snaps with haptics. No animation runs while idle.
 */
@Composable
fun LiquidGlassNavbar(
    backdrop: Backdrop?,
    pagerPosition: () -> Float,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onSearch: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    fixturePosition: Float? = null,
) {
    val tabs = Tab.entries
    val density = LocalDensity.current
    val navContext = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentPager by rememberUpdatedState(pagerPosition)
    // Lens/squash are float state, not Animatable: following the finger
    // (and the pager sync) used to launch a coroutine + Animatable
    // snapTo per move/frame between finger and lens at 120Hz input.
    // Direct writes are read in layer phase only; the release spring
    // animates through a one-shot Animatable proxy (same spec, same
    // zero initial velocity snapTo left behind).
    var lens by remember { mutableFloatStateOf(fixturePosition ?: 0f) }
    val press = remember { Animatable(if (fixturePosition != null) 1f else 0f) }
    var dragging by remember { mutableStateOf(false) }
    // Release snap owns the lens until it settles: the pager sync below
    // must not snapTo() over it (releasing back on the SAME tab left the
    // pager unmoved, so the sync teleported the lens home instantly
    // instead of springing -- ref9 snap spring).
    var snapping by remember { mutableStateOf(false) }
    // Finger down on the bar (before drag slop): lens already grows and
    // the tab under the finger highlights, iOS-style.
    var pressing by remember { mutableStateOf(false) }
    var dragNearest by remember {
        mutableIntStateOf(if (fixturePosition != null) 1 else selectedIndex)
    }
    // Squash springs back with overshoot on release (proxy below);
    // the fixture pose freezes a mid-drag stretch.
    var squash by remember {
        mutableFloatStateOf(if (fixturePosition != null) 0.10f else 0f)
    }
    suspend fun animateLensTo(
        target: Float,
        spec: androidx.compose.animation.core.AnimationSpec<Float>,
        initialVelocity: Float = 0f,
    ) {
        Animatable(lens).animateTo(target, spec, initialVelocity) { lens = value }
    }
    suspend fun animateSquashTo(
        target: Float,
        spec: androidx.compose.animation.core.AnimationSpec<Float>,
    ) {
        Animatable(squash).animateTo(target, spec) { squash = value }
    }
    var grabOffset by remember { mutableFloatStateOf(0f) }
    // Drag velocity (tabs/sec) handed to the snap spring on release so
    // the lens keeps the finger's momentum instead of restarting from 0.
    var dragVelocity by remember { mutableFloatStateOf(0f) }
    val searchLabel = stringResource(R.string.tab_search)
    val fontScale = density.fontScale
    val barHeight = if (fontScale > 1.3f) 72.dp else 64.dp
    // Lens glass is independent of the page backdrop: it samples
    // only the bar-sized tabs layer (cheap), so MEDIUM/LOW keep the
    // protruding lens even when chrome no longer samples the
    // full-screen recorded layer (40fps verdict 2027-01-01).
    // barGlass = the bar/search actually blur the page behind.
    val glass = glassEffectsSupported
    val barGlass = backdrop != null && glassEffectsSupported
    val tabsBackdrop = rememberLayerBackdrop { drawContent() }

    LaunchedEffect(dragging, snapping, reduceMotion, fixturePosition) {
        if (dragging || snapping || fixturePosition != null) return@LaunchedEffect
        snapshotFlow { currentPager() }.collect { position ->
            lens = position
        }
    }
    LaunchedEffect(fixturePosition) {
        if (fixturePosition != null) {
            lens = fixturePosition
            press.snapTo(1f)
            squash = 0.10f
        }
    }

    @Composable
    fun TabRow(accent: Boolean, interactive: Boolean, itemWidth: androidx.compose.ui.unit.Dp) {
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { index, tab ->
                val label = stringResource(tab.labelRes)
                val active = index == selectedIndex ||
                    ((dragging || pressing) && index == dragNearest)
                val tint = when {
                    accent -> Color.White
                    glass -> Color(0xFF9A9AA2)
                    active -> Color.White
                    else -> Color(0xFF9A9AA2)
                }
                var column = Modifier
                    .width(itemWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        // Read in the layer phase: no recomposition per frame.
                        val distance = abs(lens - index)
                        val near = (1f - distance).coerceIn(0f, 1f)
                        if (accent) {
                            // The copy the lens refracts: filled glyph
                            // already ~1.02x at rest, ~1.10x while the
                            // lens is pressed/dragged (reference press
                            // frames), centred on its tab so the moving
                            // lens warps it at the rim mid-drag.
                            val scale = 1f + near * (0.02f + 0.14f * press.value)
                            scaleX = scale
                            scaleY = scale
                            translationY = -1.dp.toPx() * near * press.value
                        } else if (glass) {
                            // Base glyph fades out under the lens so the
                            // clear lens shows ONE magnified glyph, not
                            // the gray outline doubled beneath it.
                            alpha = 1f - near
                        } else {
                            // No-backdrop fallback: this row is the only
                            // copy, so it magnifies under the pill.
                            val scale = 1f + near * (0.02f + 0.08f * press.value)
                            scaleX = scale
                            scaleY = scale
                        }
                    }
                // Bright-glass wash on the tab the lens is passing over
                // while pressed/dragged (alpha only, no extra blur). The
                // accent copy under the lens stays clean.
                // No bright wash capsule on the nearest tab: verdict
                // 17:23 read it as a ghost/double lens beside the
                // real lens. The lens alone marks the target.
                if (interactive) {
                    column = column
                        .clip(Capsule())
                        .clickable(role = Role.Tab) { currentOnSelect(index) }
                        .semantics {
                            role = Role.Tab
                            selected = index == selectedIndex
                            contentDescription = label
                        }
                        .testTag(tab.testTag)
                }
                Column(
                    modifier = column,
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    NavIcon(tab, tint, filled = accent || (!glass && active))
                    Text(
                        label,
                        color = tint,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = if (active || accent) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val barWidth = maxWidth
            val itemWidth = barWidth / tabs.size
            // Rest lens = reference pill: as wide as its tab, inset
            // inside the bar top/bottom. It only becomes the oversized
            // protruding oval while pressed (press scale below), which
            // is what the API29 "giant oval" verdict actually objected
            // to at rest. Overflow draws because no ancestor clips; the
            // column padding/gap absorb the press overhang.
            val lensWidth = itemWidth * 0.97f
            val lensHeight = barHeight - 6.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .testTag("navbar")
                    .pointerInput(tabs.size, rtl, reduceMotion) {
                        // Press-and-slide lens (iOS): the lens grows the
                        // moment the finger lands, then follows it 1:1
                        // from the grab point (no jump to the touch),
                        // the tab under it highlights with a haptic tick
                        // per tab crossed, and release snaps to that tab.
                        // A plain tap still belongs to the tab clickable
                        // underneath: moves are only consumed once the
                        // slide passes touch slop horizontally.
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Main,
                            )
                            val downPos = down.position
                            // Keep the grab point: lens follows the finger
                            // from where it was, never jumps to the touch.
                            grabOffset = lens - tabPositionForX(
                                downPos.x, size.width.toFloat(), tabs.size, rtl,
                            )
                            dragNearest = nearestTab(lens, tabs.size)
                            pressing = true
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            scope.launch {
                                if (reduceMotion) press.snapTo(1f)
                                else press.animateTo(1f, spring(0.52f, 340f))
                            }
                            dragVelocity = 0f
                            var lastMoveTime = down.uptimeMillis
                            var lastLensPos = lens
                            var dragStarted = false
                            var verticalTakeover = false
                            var lastX = downPos.x
                            var cancelled = false
                            var released = false
                            try {
                                while (!released) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes
                                        .firstOrNull { it.id == down.id } ?: continue
                                    if (!change.pressed) {
                                        cancelled = false /* no cancel flag in this Compose version; release path handles it */
                                        released = true
                                        break
                                    }
                                    val dx = change.position.x - downPos.x
                                    val dy = change.position.y - downPos.y
                                    if (!dragStarted && !verticalTakeover) {
                                        when {
                                            abs(dx) > viewConfiguration.touchSlop &&
                                                abs(dx) >= abs(dy) -> {
                                                dragStarted = true
                                                dragging = true
                                            }
                                            abs(dy) > viewConfiguration.touchSlop * 2f &&
                                                abs(dy) > abs(dx) -> verticalTakeover = true
                                        }
                                    }
                                    if (dragStarted) {
                                        change.consume()
                                        // 1:1 with the finger from the grab
                                        // point; past the end tabs the lens
                                        // rubber-bands (0.22x, capped) and
                                        // the release spring pulls it back,
                                        // instead of stopping dead.
                                        val itemPx = size.width.toFloat() / tabs.size
                                        val rawX = change.position.x / itemPx - 0.5f
                                        val raw = (if (rtl) {
                                            (tabs.size - 1) - rawX
                                        } else {
                                            rawX
                                        }) + grabOffset
                                        val last = tabs.lastIndex.toFloat()
                                        val pos = when {
                                            raw < 0f -> (raw * 0.22f).coerceAtLeast(-0.16f)
                                            raw > last -> last +
                                                ((raw - last) * 0.22f).coerceAtMost(0.16f)
                                            else -> raw
                                        }
                                        val stretch = ((change.position.x - lastX) / 120f)
                                            .coerceIn(-0.08f, 0.08f)
                                        // Direct state write in the gesture
                                        // coroutine: no launch, no Animatable
                                        // mutex between finger and lens.
                                        squash = squash * 0.55f + stretch * 0.45f
                                        val nearest = nearestTab(pos, tabs.size)
                                        if (nearest != dragNearest) {
                                            dragNearest = nearest
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.SegmentTick,
                                            )
                                        }
                                        val nowMs = change.uptimeMillis
                                        val dtMs = (nowMs - lastMoveTime).coerceAtLeast(1L)
                                        val instantVelocity =
                                            (pos - lastLensPos) * 1000f / dtMs
                                        dragVelocity = dragVelocity * 0.6f +
                                            instantVelocity * 0.4f
                                        lastMoveTime = nowMs
                                        lastLensPos = pos
                                        lens = pos
                                    }
                                    lastX = change.position.x
                                }
                                pressing = false
                                scope.launch {
                                    if (reduceMotion) squash = 0f
                                    else animateSquashTo(0f, spring(0.45f, 300f))
                                }
                                scope.launch {
                                    if (reduceMotion) press.snapTo(0f)
                                    else press.animateTo(0f, spring(0.58f, 300f))
                                }
                                if (dragStarted) {
                                    dragging = false
                                    if (cancelled) {
                                        scope.launch {
                                            snapping = true
                                            try {
                                                animateLensTo(
                                                    currentPager(),
                                                    spring(0.92f, 260f),
                                                )
                                            } finally {
                                                snapping = false
                                            }
                                        }
                                    } else {
                                        val target = dragNearest
                                            .coerceIn(0, tabs.lastIndex)
                                        haptics.performHapticFeedback(
                                            HapticFeedbackType.Confirm,
                                        )
                                        currentOnSelect(target)
                                        scope.launch {
                                            if (reduceMotion) {
                                                lens = target.toFloat()
                                            } else {
                                                snapping = true
                                                try {
                                                    animateLensTo(
                                                        target.toFloat(),
                                                        spring(0.84f, 320f),
                                                        initialVelocity = dragVelocity
                                                            .coerceIn(-6f, 6f),
                                                    )
                                                } finally {
                                                    snapping = false
                                                }
                                            }
                                        }
                                    }
                                }
                                // Tap / vertical takeover: the tab clickable (or
                                // nothing) already handled it; the pager sync
                                // moves the lens.
                            } finally {
                                // Gesture cancelled (navigation / pager takeover): the
                                // release path above never runs, press stayed at 1 and
                                // the lens stayed giant over the neighbouring tabs.
                                pressing = false
                                dragging = false
                                if (fixturePosition == null) {
                                    scope.launch {
                                        if (reduceMotion) {
                                            press.snapTo(0f)
                                            squash = 0f
                                        } else {
                                            press.animateTo(0f, spring(0.6f, 260f))
                                        }
                                    }
                                }
                            }
                        }
                    },
            ) {
                // 1) Glass bar with the neutral tab row. Tint 0.40 on
                // the glass path (liquidGlass draws it at x0.55, so
                // ~0.22 effective over the blurred backdrop: clear
                // enough to take the page colour like the reference,
                // blur 10-32dp by tier keeps text behind unreadable
                // smear, not fragments). The no-backdrop fallback has
                // NO blur, so it keeps 0.80 -- 0.40 there would let
                // sharp page text read straight through the bar.
                Box(
                    Modifier.fillMaxSize()
                        .liquidGlass(
                            backdrop, shape = LensShape, lensAmountDp = 26f,
                            chromatic = true, refract = false,
                            tint = Color(0xFF101214)
                                .copy(alpha = if (barGlass) 0.40f else 0.80f),
                        ),
                ) {
                    TabRow(accent = false, interactive = true, itemWidth = itemWidth)
                }
                if (glass) {
                    // 2) Hidden accent copy recorded into its own backdrop, so
                    //    the lens above can refract the white icon + label.
                    //    Plain tint, NOT liquidGlass: this copy re-records on
                    //    every drag frame (tab magnification reads the lens),
                    //    and a second blur+lens pass here was pure waste.
                    //    The fill stays near-transparent: the reference lens
                    //    is clear glass, so the real bar (with the page
                    //    colour refracted into it) must show through the
                    //    lens interior; an opaque fill here turned the
                    //    dragged lens into a milky blob with the glyph
                    //    lost inside it (video 2026-12-31, Euristic half).
                    Box(
                        Modifier.fillMaxSize()
                            .alpha(0f)
                            .clearAndSetSemantics { }
                            .layerBackdrop(tabsBackdrop)
                            .clip(LensShape)
                            // Transparent + light wash ONLY (Gemini
                            // audit ronde 3): the old dark slab
                            // (0xFF23272C @0.20) plus black vertical
                            // gradient WAS the flat gray oval -- the
                            // lens samples only this layer, so any
                            // fill here becomes its interior and kills
                            // the clear-glass look. No slab, no black
                            // gradient: a barely-there white wash
                            // (0.05) keeps the white glyph readable
                            // over bright artwork while the real bar
                            // + page colour show through the lens.
                            // Page text behind the protruding caps is
                            // handled by the bar tint/blur below the
                            // lens, not by darkening this layer.
                            .background(Color.White.copy(alpha = 0.05f)),
                    ) {
                        TabRow(accent = true, interactive = false, itemWidth = itemWidth)
                    }
                    // 3) Lens indicator on top, refracting ONLY the accent
                    // tab copy. It used to sample a combined backdrop
                    // (full page + tabs): the lens refraction displaces
                    // sampling 11-22dp past the lens bounds and inverts
                    // near the rim, so artwork/text sitting above the
                    // bar (Kamu header, mini-player) appeared inside the
                    // lens as flipped fragments (verdict 2026-12-28).
                    // Sampling the bar-sized tab layer magnifies just
                    // the icon + label, can never pull in page content,
                    // and drops the full-screen layer from every drag
                    // frame's lens pass.
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(lensWidth)
                            .height(lensHeight)
                            .drawBackdrop(
                                backdrop = tabsBackdrop,
                                shape = { LensShape },
                                effects = {
                                    // Refraction never fully off: the idle
                                    // lens still bends the tab beneath it.
                                    // Reference press frames show a wide
                                    // rim band warping the label at the
                                    // lens edge plus saturated chromatic
                                    // splitting comes from fringeBrush's
                                    // prism rim, NOT the shader: this is
                                    // a TEXT pass (the accent icon+label
                                    // layer), and chromaticAberration on
                                    // glyphs splits the label into RGB
                                    // ghosts (Gemini audit ronde 3).
                                    // Displacement 18dp -> 12dp: 18 bent
                                    // the label past the rim into flipped
                                    // fragments; 12 keeps the warp at the
                                    // edge band like the reference.
                                    // Both stay CONSTANT per gesture (only
                                    // eff scales) so the shader program
                                    // never switches mid-drag.
                                    val eff = 0.45f + 0.55f * press.value
                                    if (lensEffectsSupported &&
                                        DeviceTierPolicy.lensRefraction(
                                            DeviceTierDetector.tier(navContext),
                                        )
                                    ) {
                                        lens(
                                            16.dp.toPx() * eff,
                                            12.dp.toPx() * eff,
                                            depthEffect = true,
                                            chromaticAberration = false,
                                        )
                                    }
                                },
                                highlight = {
                                    Highlight.Default.copy(alpha = 0.30f + 0.35f * press.value)
                                },
                                shadow = {
                                    Shadow(
                                        radius = DeviceTierPolicy.lensShadowDp(
                                            DeviceTierDetector.tier(navContext),
                                        ).dp,
                                        color = Color.Black.copy(
                                            alpha = 0.18f + 0.22f * press.value,
                                        ),
                                    )
                                },
                                // Inner shadow only on FULL, like every
                                // other glass surface: the lens hardcoded
                                // it, so MEDIUM (G99) paid the SDF pass
                                // DeviceTierPolicy meant to drop, on the
                                // one surface that moves every drag frame.
                                innerShadow = if (
                                    DeviceTierPolicy.glassInnerShadow(
                                        DeviceTierDetector.tier(navContext),
                                    )
                                ) {
                                    { InnerShadow(radius = 8.dp) }
                                } else {
                                    null
                                },
                                layerBlock = {
                                    val p = press.value
                                    val visual = if (rtl) (tabs.size - 1) - lens else lens
                                    val centerX = itemWidth.toPx() * (visual + 0.5f)
                                    translationX = centerX - size.width / 2f
                                    // Explicit centre origin + zero Y
                                    // offset: the lens is centre-aligned
                                    // in the bar, so scaleY protrudes
                                    // symmetrically (58dp lens x1.44 =
                                    // 83.5dp in a 64dp bar, ~9.8dp above
                                    // AND below). Never rely on the
                                    // layer default staying centred.
                                    transformOrigin = TransformOrigin.Center
                                    translationY = 0f
                                    scaleX = (1f + 0.08f * p) * (1f + squash * 0.5f)
                                    scaleY = (1f + 0.44f * p) * (1f - squash * 0.3f)
                                },
                                onDrawSurface = {
                                    // Clear convex glass sheen: slightly
                                    // brighter while pressed so the lens
                                    // lifts visually above the bar with
                                    // zero extra blur or allocation.
                                    val p = press.value
                                    drawRect(Color.White.copy(alpha = 0.08f + 0.06f * p))
                                },
                            )
                            .lensRim { press.value }
                            .testTag("navbar_lens"),
                    )
                } else {
                    // Fallback (no backdrop / API < 31): soft pill, still
                    // protruding slightly, no fake rainbow outline.
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(lensWidth)
                            .height(lensHeight)
                            .graphicsLayer {
                                val visual = if (rtl) (tabs.size - 1) - lens else lens
                                val centerX = itemWidth.toPx() * (visual + 0.5f)
                                translationX = centerX - size.width / 2f
                                // Same symmetric protrusion as the
                                // glass lens: centre origin, no Y drift.
                                transformOrigin = TransformOrigin.Center
                                translationY = 0f
                                scaleX = (1f + 0.08f * press.value) * (1f + squash * 0.5f)
                                scaleY = (1f + 0.44f * press.value) *
                                    (1f - squash * 0.3f)
                            }
                            .shadow(12.dp, LensShape)
                            .clip(LensShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .lensRim { press.value }
                            .testTag("navbar_lens"),
                    )
                }
            }
        }
        // Separate circular glass search button, diameter = bar height.
        // ANCHORED (ref9): the circle never translates/scales; only the
        // magnifier glyph inside follows/distorts with the gesture and
        // springs back (AnchoredSearchIcon). No liquidStretch here.
        Box(
            modifier = Modifier
                .size(barHeight)
                // Same tint rule as the bar so the pair matches:
                // 0.40 clear glass, 0.80 unblurred fallback.
                .liquidGlass(
                    backdrop, shape = CircleShape, lensAmountDp = 20f,
                    chromatic = true, refract = false,
                    tint = Color(0xFF101214)
                        .copy(alpha = if (barGlass) 0.40f else 0.80f),
                )
                .clip(CircleShape)
                .glassTap(contentDescription = searchLabel) { onSearch() }
                .testTag("navbar_search"),
            contentAlignment = Alignment.Center,
        ) {
            AnchoredSearchIcon(
                tint = Color.White,
                fixturePose = fixturePosition != null,
            )
        }
    }
}

/**
 * Wide-landscape navigation rail (reference frames): icon-only tabs
 * stacked on the left, selected tab on a flat oval pill, search below.
 * Deliberately NO backdrop blur/lens (perf priority): one animated
 * flat tint per item, nothing samples the recorded layer, and the
 * portrait navbar's three glass surfaces are not composed at all.
 * Labels stay in semantics (TalkBack) and testTags match the navbar.
 */
@Composable
fun LandscapeNavRail(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onSearch: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val searchLabel = stringResource(R.string.tab_search)
    Column(
        modifier = modifier.width(LANDSCAPE_RAIL_WIDTH_DP.dp)
            .testTag("navbar_rail"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Tab.entries.forEachIndexed { index, tab ->
            val label = stringResource(tab.labelRes)
            val selected = index == selectedIndex
            val pill by animateColorAsState(
                targetValue = if (selected) {
                    Color.White.copy(alpha = 0.16f)
                } else {
                    Color.Transparent
                },
                animationSpec = tween(if (reduceMotion) 0 else 180),
                label = "railPill",
            )
            Box(
                modifier = Modifier.size(width = 56.dp, height = 48.dp)
                    .clip(Capsule())
                    .background(pill)
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .semantics {
                        role = Role.Tab
                        this.selected = selected
                        contentDescription = label
                    }
                    .testTag(tab.testTag),
                contentAlignment = Alignment.Center,
            ) {
                NavIcon(tab, if (selected) Color.White else Color(0xFF9A9AA2), filled = selected)
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            modifier = Modifier.size(width = 56.dp, height = 48.dp)
                .clip(Capsule())
                .clickable(role = Role.Button) { onSearch() }
                .semantics { contentDescription = searchLabel }
                .testTag("navbar_search"),
            contentAlignment = Alignment.Center,
        ) {
            AnchoredSearchIcon(tint = Color.White, fixturePose = false)
        }
    }
}

/** Cupertino-style tab glyphs drawn as strokes; [filled] is the solid
 *  variant the reference shows for the tab inside the lens (outline
 *  gray for the tabs outside it). Original paths. */
@Composable
private fun NavIcon(tab: Tab, tint: Color, filled: Boolean = false) {
    // One reused path for every glyph part (drawn sequentially):
    // backdrop re-records during navbar drag must not re-allocate.
    val path = remember { Path() }
    Canvas(
        Modifier.size(22.dp)
            .semantics { contentDescription = "" },
    ) {
        val w = size.width
        val h = size.height
        val stroke = DrawStroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round)
        when (tab) {
            Tab.HOME -> if (filled) {
                // Solid house silhouette, corners rounded by stroking
                // the same path in the fill colour.
                path.rewind()
                path.apply {
                    moveTo(w * 0.50f, h * 0.10f)
                    lineTo(w * 0.90f, h * 0.44f)
                    lineTo(w * 0.78f, h * 0.44f)
                    lineTo(w * 0.78f, h * 0.90f)
                    lineTo(w * 0.22f, h * 0.90f)
                    lineTo(w * 0.22f, h * 0.44f)
                    lineTo(w * 0.10f, h * 0.44f)
                    close()
                }
                drawPath(path, tint)
                drawPath(
                    path, tint,
                    style = DrawStroke(
                        width = 2.4.dp.toPx(), cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            } else {
                // Outline house: roof, walls and door as round strokes.
                val outline = DrawStroke(
                    width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                )
                path.rewind()
                path.apply {
                    moveTo(w * 0.12f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.88f, h * 0.46f)
                }
                drawPath(path, tint, style = outline)
                path.rewind()
                path.apply {
                    moveTo(w * 0.24f, h * 0.36f)
                    lineTo(w * 0.24f, h * 0.88f)
                    lineTo(w * 0.76f, h * 0.88f)
                    lineTo(w * 0.76f, h * 0.36f)
                }
                drawPath(path, tint, style = outline)
                path.rewind()
                path.apply {
                    moveTo(w * 0.41f, h * 0.88f)
                    lineTo(w * 0.41f, h * 0.66f)
                    quadraticTo(w * 0.41f, h * 0.57f, w * 0.50f, h * 0.57f)
                    quadraticTo(w * 0.59f, h * 0.57f, w * 0.59f, h * 0.66f)
                    lineTo(w * 0.59f, h * 0.88f)
                }
                drawPath(path, tint, style = outline)
            }
            Tab.LIBRARY -> if (filled) {
                // Solid eighth note: filled flag + head, thick stem.
                path.rewind()
                path.apply {
                    moveTo(w * 0.64f, h * 0.12f)
                    quadraticTo(w * 0.94f, h * 0.22f, w * 0.90f, h * 0.48f)
                    quadraticTo(w * 0.82f, h * 0.30f, w * 0.64f, h * 0.28f)
                    close()
                }
                drawPath(path, tint)
                drawLine(
                    tint, Offset(w * 0.66f, h * 0.14f), Offset(w * 0.66f, h * 0.76f),
                    3.0.dp.toPx(), StrokeCap.Round,
                )
                drawOval(
                    tint,
                    topLeft = Offset(w * 0.22f, h * 0.64f),
                    size = Size(w * 0.46f, h * 0.30f),
                )
            } else {
                // Eighth note: stem, flag curve, elliptical head outline.
                drawLine(tint, Offset(w * 0.66f, h * 0.14f), Offset(w * 0.66f, h * 0.74f), stroke.width, StrokeCap.Round)
                path.rewind()
                path.apply {
                    moveTo(w * 0.66f, h * 0.14f)
                    quadraticTo(w * 0.92f, h * 0.24f, w * 0.88f, h * 0.46f)
                }
                drawPath(path, tint, style = stroke)
                drawOval(
                    tint,
                    topLeft = Offset(w * 0.24f, h * 0.66f),
                    size = Size(w * 0.44f, h * 0.28f),
                    style = stroke,
                )
            }
            Tab.YOU -> if (filled) {
                // Solid person: filled head + filled shoulders.
                drawCircle(tint, radius = w * 0.20f, center = Offset(w * 0.50f, h * 0.31f))
                path.rewind()
                path.apply {
                    moveTo(w * 0.14f, h * 0.92f)
                    quadraticTo(w * 0.16f, h * 0.60f, w * 0.50f, h * 0.60f)
                    quadraticTo(w * 0.84f, h * 0.60f, w * 0.86f, h * 0.92f)
                    close()
                }
                drawPath(path, tint)
            } else {
                drawCircle(tint, radius = w * 0.19f, center = Offset(w * 0.50f, h * 0.32f), style = stroke)
                path.rewind()
                path.apply {
                    moveTo(w * 0.16f, h * 0.90f)
                    quadraticTo(w * 0.18f, h * 0.62f, w * 0.50f, h * 0.62f)
                    quadraticTo(w * 0.82f, h * 0.62f, w * 0.84f, h * 0.90f)
                }
                drawPath(path, tint, style = stroke)
            }
        }
    }
}

/**
 * Anchored search glyph (ref9 "referensi button pencari gerak"): the
 * round button stays exactly in place; only this magnifier moves and
 * distorts inside it -- pulled toward the finger (rubber-banded,
 * capped well inside the circle), handle rotating with the drag
 * direction, lens elongating along the pull and squashing across it --
 * then springs back to rest on release. Observation-only Initial pass
 * like [liquidStretch]: never consumes moves, tap stays with the
 * button's glassTap/clickable, and a big drag released inside consumes
 * the UP so it cannot fire a wrong search. All state is read in the
 * icon's graphicsLayer, so gesture frames recompose nothing and add
 * no blur/layout -- one layer transform on a 27dp canvas (Redmi tier).
 * [fixturePose] freezes a mid-gesture pose for the KVM navbar fixture
 * screenshot (button anchored, glyph displaced/distorted).
 */
@Composable
private fun AnchoredSearchIcon(tint: Color, fixturePose: Boolean) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(if (fixturePose) 1f else 0f) }
    // Float state like liquidStretch: no coroutine per move event.
    var dragX by remember { mutableFloatStateOf(if (fixturePose) 0.55f else 0f) }
    var dragY by remember { mutableFloatStateOf(if (fixturePose) -0.30f else 0f) }
    var dragJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(fixturePose) {
        if (fixturePose) {
            press.snapTo(1f)
            dragX = 0.55f
            dragY = -0.30f
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(reduceMotion, fixturePose) {
                if (fixturePose) return@pointerInput
                val cancelPx = maxOf(viewConfiguration.touchSlop * 3f, 44.dp.toPx())
                var tracked: PointerId? = null
                var down = Offset.Zero
                var maxExcursion = 0f
                fun springBack() {
                    scope.launch { press.animateTo(0f, spring(0.55f, 330f)) }
                    val from = Offset(dragX, dragY)
                    if (from == Offset.Zero) return
                    dragJob?.cancel()
                    dragJob = scope.launch {
                        Animatable(from, Offset.VectorConverter).animateTo(
                            Offset.Zero, spring(0.48f, 290f),
                        ) {
                            dragX = value.x
                            dragY = value.y
                        }
                    }
                }
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = if (tracked != null) {
                            event.changes.firstOrNull { it.id == tracked }
                        } else {
                            event.changes.firstOrNull {
                                it.pressed && !it.previousPressed
                            }
                        }
                        if (change != null) {
                            when {
                                tracked == null && change.pressed -> {
                                    tracked = change.id
                                    down = change.position
                                    maxExcursion = 0f
                                    if (!reduceMotion) {
                                        dragJob?.cancel()
                                        dragJob = null
                                        dragX = 0f
                                        dragY = 0f
                                        scope.launch {
                                            press.animateTo(1f, spring(0.58f, 430f))
                                        }
                                    }
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.SegmentTick,
                                    )
                                }
                                change.pressed -> {
                                    val delta = change.position - down
                                    maxExcursion = maxOf(
                                        maxExcursion, delta.getDistance(),
                                    )
                                    if (!reduceMotion) {
                                        // Glyph follows the finger inside
                                        // the anchored circle; the button
                                        // itself never moves.
                                        dragX = liquidRubber(
                                            delta.x, size.width.toFloat(),
                                        )
                                        dragY = liquidRubber(
                                            delta.y, size.height.toFloat(),
                                        )
                                    }
                                }
                                else -> {
                                    val margin = 8.dp.toPx()
                                    val inside = change.position.x in
                                        -margin..(size.width + margin) &&
                                        change.position.y in
                                        -margin..(size.height + margin)
                                    if (maxExcursion > cancelPx && inside) {
                                        change.consume()
                                    }
                                    tracked = null
                                    if (!reduceMotion) springBack()
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.graphicsLayer {
                if (!reduceMotion || fixturePose) {
                    val dx = dragX
                    val dy = dragY
                    translationX = dx * 8.dp.toPx()
                    translationY = dy * 8.dp.toPx()
                    rotationZ = searchIconRotation(dx, dy)
                    scaleX = searchIconScaleX(press.value, dx, dy)
                    scaleY = searchIconScaleY(press.value, dx, dy)
                }
            },
        ) {
            NavSearchIcon(tint)
        }
    }
}

/** Handle rotation following the pull: right/up tilts one way, left/down
 *  the other, capped so the glyph never spins inside its circle. */
internal fun searchIconRotation(dragX: Float, dragY: Float): Float =
    ((dragX - dragY) * 16f).coerceIn(-22f, 22f)

/** Glyph distortion: press grows it slightly, a horizontal pull
 *  elongates the lens sideways, a vertical pull squashes it. */
internal fun searchIconScaleX(press: Float, dragX: Float, dragY: Float): Float =
    (1f + 0.08f * press + abs(dragX) * 0.14f - abs(dragY) * 0.05f)
        .coerceIn(0.92f, 1.24f)

internal fun searchIconScaleY(press: Float, dragX: Float, dragY: Float): Float =
    (1f + 0.08f * press + abs(dragY) * 0.12f - abs(dragX) * 0.05f)
        .coerceIn(0.92f, 1.22f)

@Composable
private fun NavSearchIcon(tint: Color) {
    Canvas(Modifier.size(23.dp)) {
        val stroke = DrawStroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(
            tint,
            radius = size.width * 0.30f,
            center = Offset(size.width * 0.44f, size.height * 0.44f),
            style = stroke,
        )
        drawLine(
            tint,
            Offset(size.width * 0.66f, size.height * 0.66f),
            Offset(size.width * 0.86f, size.height * 0.86f),
            stroke.width,
            StrokeCap.Round,
        )
    }
}

/**
 * The one global toggle for the whole app (Figma iOS 26 Toggle /
 * Kyant0 LiquidToggle concept, original implementation): bright-green
 * track when ON / gray when OFF. Proportions measured from the
 * iOS 26 reference switch: 63x28 track, 37x24 capsule thumb at
 * rest inset 2dp inside the track (travel 22dp), swelling to
 * ~58x38 clear glass while pressed. The previous 44x38 resting
 * thumb was the reference's PRESSED size worn at rest, which is
 * why it read as a giant white oval filling the track on device
 * (verdict 2026-12-29, layar Tampilan).
 * iOS 26 contract (verdict 2026-12-29): at REST the thumb is solid
 * opaque white; while PRESSED/DRAGGED it grows and turns BENING
 * (clear glass, interior alpha <= 0.10, see switchThumbFillAlpha),
 * so the track refracts through it and protruding parts show the
 * card behind. Definition while clear comes from the rim-light
 * gradient, a thin refraction band hugging the perimeter and a
 * faint specular.
 * (Device verdict 2026-12-28: the previous "refracted core" -- a
 * track-coloured capsule at alpha 0.25 inset 2.5dp inside the thumb,
 * taller/wider than the track -- composited over the same-colour
 * track into a solid green/gray oval with a hard inner edge, and
 * painted track colour onto the dark card where the thumb protrudes.
 * A full-size shadow capsule behind the thumb likewise showed
 * through as a dark crescent. Both are gone; never re-add an
 * interior fill or a behind-thumb shadow capsule.)
 *
 * Press/drag (reference): the thumb GROWS to ~58x38 (scaleX
 * x1.57, scaleY x1.60 at full press, overhanging the track), the
 * perimeter refraction band and
 * chromatic fringe brighten, and pulling stretches it toward the finger
 * (squash-stretch); release snaps with a ~300ms spring (damping
 * 0.72, stiffness 420) carrying fling velocity, overshooting a
 * little before settling. Tap toggles, drag follows the finger with
 * rubber-band overshoot past both ends, vertical scroll takeover
 * cancels without toggling. Haptic on change, 81x52dp touch target
 * (room for the pressed thumb to overhang without clipping),
 * TalkBack Role.Switch + toggleable state, keyboard focus + Enter.
 *
 * Aesthetic (patokan user, audit visual global): clear liquid
 * glass, soft lighting, subtle gradients, layered depth
 * (track < refraction band < rim-light/specular), clear hierarchy,
 * enough contrast to read state at a glance, no harsh shadows /
 * clutter / excessive brightness. Rim/specular stay below full
 * white; the only shadow is a contact strip under the thumb.
 *
 * Cost (MEDIUM tier = Redmi Note 13 class): ONE drawBehind pass, no
 * backdrop blur/lens shader, no shadow layer, no child boxes.
 * fraction/press/squash are read only in the draw phase, so spring
 * and drag frames never recompose. Every tier draws the SAME clear
 * thumb (same silhouette, same alpha caps); FULL only swaps the flat
 * fill for a vertical gradient. The filled-oval look was therefore
 * never a MEDIUM fallback -- the core/rim/specular paint was shared
 * by all tiers, which is why it appeared unchanged on the phone.
 */
// Switch geometry (dp), shared by the composable and its unit test.
internal const val SWITCH_CONTAINER_W = 81f
internal const val SWITCH_TRACK_W = 63f
internal const val SWITCH_TRACK_H = 28f
internal const val SWITCH_THUMB_W = 37f
internal const val SWITCH_THUMB_H = 24f
// Track is centred in the container; thumb rests inset 2dp inside
// the track end, exactly like the reference.
internal const val SWITCH_THUMB_X_OFF =
    (SWITCH_CONTAINER_W - SWITCH_TRACK_W) / 2f + 2f
internal const val SWITCH_THUMB_TRAVEL =
    SWITCH_TRACK_W - SWITCH_THUMB_W - 4f

/** Snap decision on drag release: a fling wins over position. */
internal fun switchSnapTarget(fraction: Float, velocityPerSec: Float): Boolean = when {
    velocityPerSec > 1.2f -> true
    velocityPerSec < -1.2f -> false
    else -> fraction >= 0.5f
}

/** Rubber-band past the ends while dragging: 25% of the excess,
 *  capped, so the thumb strains against the end instead of stopping
 *  dead or flying off the track. */
internal fun switchRubberFraction(raw: Float): Float = when {
    raw < 0f -> (raw * 0.25f).coerceAtLeast(-0.10f)
    raw > 1f -> 1f + ((raw - 1f) * 0.25f).coerceAtMost(0.10f)
    else -> raw
}

/** Thumb growth under the finger: press inflates both axes (taller
 *  than wide, like the reference), drag squash stretches X and
 *  pinches Y. */
internal fun switchThumbScaleX(press: Float, squash: Float): Float =
    1f + 0.57f * press + squash

internal fun switchThumbScaleY(press: Float, squash: Float): Float =
    1f + 0.60f * press - squash * 0.5f

/**
 * iOS 26 liquid-glass toggle contract (Figma/Framer reference,
 * verdict 2026-12-29): at REST the thumb is a solid opaque white
 * capsule (normal size); while PRESSED/DRAGGED it grows and turns
 * BENING (clear glass, the track refracts through it). [press] is
 * spring-animated, so opacity and size transition together smoothly
 * in both directions -- never a jump. Unit-tested: rest >= 0.95,
 * full press <= 0.10, monotonic in between.
 */
internal fun switchThumbFillAlpha(press: Float, rich: Boolean): Float {
    val clear = if (rich) 0.10f else 0.07f
    // Lerp from the clear end so full press lands exactly on [clear]:
    // 0.97f + (0.10f - 0.97f) is 0.100000024f in float32, above the
    // unit-tested 0.10 cap (CI 52405479658).
    return clear + (0.97f - clear) * (1f - press.coerceIn(0f, 1f))
}

/** Refraction lives ONLY in a thin band hugging the thumb perimeter
 *  (stroke, never a filled capsule): faint at rest, stronger while
 *  pressed/dragging, like the Kyant0 lens edge. */
internal fun switchRefractionAlpha(press: Float): Float = 0.10f + 0.22f * press

/** Specular highlight alpha: a faint sheen, not a solid white pill
 *  (the old 0.36-alpha 5.5dp pill read as a grey/green bar). */
internal fun switchSpecularAlpha(press: Float): Float = 0.20f + 0.14f * press

@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String = "liquid_switch",
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentChecked by rememberUpdatedState(checked)
    val currentOnChange by rememberUpdatedState(onCheckedChange)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    val focusColor = MaterialTheme.colorScheme.primary
    // FULL swaps the flat near-zero fill for a gradient; MEDIUM
    // (weak-GPU cap, e.g. Helio G99) and LOW draw the identical clear
    // thumb with the flat fill. Silhouette/alphas never differ by tier.
    val rich = DeviceTierDetector.tier(LocalContext.current) == DeviceTier.FULL
    val fraction = remember { Animatable(if (checked) 1f else 0f) }
    val press = remember { Animatable(0f) }
    // Reused clip path: toggle/drag frames rewind, never re-allocate.
    val thumbPath = remember { Path() }
    var dragging by remember { mutableStateOf(false) }
    var dragSquash by remember { mutableFloatStateOf(0f) }
    var focused by remember { mutableStateOf(false) }
    // ~300ms settle with a slight overshoot (reference toggle timing).
    val settle = spring<Float>(dampingRatio = 0.72f, stiffness = 420f)

    LaunchedEffect(checked) {
        // External/tap change: spring to the new side. Drag release
        // animates itself (with fling velocity) and sets dragging
        // false only after onCheckedChange, so this effect sees the
        // drag still active and does not steal that animation.
        if (!dragging) {
            val target = if (checked) 1f else 0f
            if (reduceMotion) fraction.snapTo(target) else fraction.animateTo(target, settle)
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val isFocused by interaction.collectIsFocusedAsState()
    LaunchedEffect(isFocused) { focused = isFocused }

    Box(
        modifier = modifier
            .size(width = SWITCH_CONTAINER_W.dp, height = 52.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .semantics {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                if (!enabled) disabled()
                onClick {
                    if (!enabled) false
                    else {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        currentOnChange(!currentChecked)
                        true
                    }
                }
            }
            .focusable(enabled = enabled, interactionSource = interaction)
            .onKeyEvent { event ->
                val confirm = event.key == Key.Enter || event.key == Key.NumPadEnter ||
                    event.key == Key.Spacebar || event.key == Key.DirectionCenter
                when {
                    !enabled || !confirm -> false
                    event.type == KeyEventType.KeyUp -> {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        currentOnChange(!currentChecked)
                        true
                    }
                    else -> true
                }
            }
            .testTag(testTag)
            .pointerInput(enabled, rtl, reduceMotion) {
                if (!enabled) return@pointerInput
                val travelPx = SWITCH_THUMB_TRAVEL.dp.toPx()
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    // Reduce-motion still gets the pressed pose, just
                    // instantly (navbar pattern): opaque rest thumb
                    // turns clear + grows while held, no spring. KVM
                    // runs animator scale 0, which proved the old
                    // skip left the thumb opaque under the finger.
                    if (reduceMotion) {
                        scope.launch { press.snapTo(1f) }
                    } else {
                        scope.launch { press.animateTo(1f, spring(0.62f, 520f)) }
                    }
                    val startFraction = fraction.value
                    var decided = false
                    var cancelled = false
                    var upPosition: Offset? = null
                    while (upPosition == null) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: continue
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!change.pressed) {
                            upPosition = change.position
                            break
                        }
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!decided && !dragging) {
                            when {
                                abs(dx) > slop && abs(dx) > abs(dy) * 1.2f -> {
                                    decided = true
                                    dragging = true
                                }
                                // Vertical scroll takeover: let go
                                // without consuming or toggling.
                                abs(dy) > slop && abs(dy) > abs(dx) -> {
                                    cancelled = true
                                    break
                                }
                            }
                        }
                        if (dragging) {
                            change.consume()
                            val signedDx = if (rtl) -dx else dx
                            val next = switchRubberFraction(
                                startFraction + signedDx / travelPx,
                            )
                            scope.launch { fraction.snapTo(next) }
                            // Stretch toward the finger when it pulls
                            // ahead of the thumb centre.
                            val thumbCenterX = SWITCH_THUMB_X_OFF +
                                fraction.value * SWITCH_THUMB_TRAVEL +
                                SWITCH_THUMB_W / 2f
                            val fingerDp = change.position.x / density
                            val finger = if (rtl) SWITCH_CONTAINER_W - fingerDp else fingerDp
                            dragSquash = if (reduceMotion) 0f else
                                ((finger - thumbCenterX) / SWITCH_THUMB_TRAVEL * 0.26f)
                                    .coerceIn(-0.22f, 0.22f)
                        }
                    }
                    if (reduceMotion) {
                        scope.launch { press.snapTo(0f) }
                    } else {
                        scope.launch { press.animateTo(0f, spring(0.55f, 380f)) }
                    }
                    dragSquash = 0f
                    when {
                        cancelled -> Unit
                        dragging -> {
                            val velocityPx = tracker.calculateVelocity().x
                            val velocity = (if (rtl) -velocityPx else velocityPx) / travelPx
                            val target = switchSnapTarget(fraction.value, velocity)
                            if (target != currentChecked) {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                            scope.launch {
                                if (reduceMotion) {
                                    fraction.snapTo(if (target) 1f else 0f)
                                } else {
                                    fraction.animateTo(
                                        if (target) 1f else 0f,
                                        settle,
                                        initialVelocity = velocity.coerceIn(-6f, 6f),
                                    )
                                }
                            }
                            // onCheckedChange while dragging is still
                            // true: the checked effect must not restart
                            // this spring without its fling velocity.
                            if (target != currentChecked) currentOnChange(target)
                            dragging = false
                        }
                        upPosition != null -> {
                            val up = upPosition
                            val margin = 10.dp.toPx()
                            val inside = up.x in -margin..(size.width + margin) &&
                                up.y in -margin..(size.height + margin)
                            if (inside) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                currentOnChange(!currentChecked)
                            }
                        }
                    }
                    dragging = false
                }
            }
            .drawBehind {
                // Draw phase only: fraction/press/dragSquash reads here
                // invalidate drawing, never recomposition.
                val f = fraction.value
                val p = press.value
                val squash = dragSquash
                val trackW = SWITCH_TRACK_W.dp.toPx()
                val trackH = SWITCH_TRACK_H.dp.toPx()
                val trackLeft = (size.width - trackW) / 2f
                val trackTop = (size.height - trackH) / 2f
                val trackRadius = CornerRadius(trackH / 2f, trackH / 2f)
                val offTrack = if (dark) Color(0xFF3A3A3C) else Color(0xFFD6D6DB)
                val trackColor = lerp(offTrack, GlassGreen, f.coerceIn(0f, 1f))
                // Track: green ON / gray OFF, sheen + inner rim.
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(trackLeft, trackTop),
                    size = Size(trackW, trackH),
                    cornerRadius = trackRadius,
                )
                if (rich) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.14f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.14f),
                            ),
                            startY = trackTop,
                            endY = trackTop + trackH,
                        ),
                        topLeft = Offset(trackLeft, trackTop),
                        size = Size(trackW, trackH),
                        cornerRadius = trackRadius,
                    )
                }
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.12f),
                    topLeft = Offset(trackLeft + 0.5.dp.toPx(), trackTop + 0.5.dp.toPx()),
                    size = Size(trackW - 1.dp.toPx(), trackH - 1.dp.toPx()),
                    cornerRadius = trackRadius,
                    style = Stroke(width = 1.dp.toPx()),
                )
                // Thumb geometry: grows + stretches under the finger.
                val thumbW = SWITCH_THUMB_W.dp.toPx() * switchThumbScaleX(p, squash)
                val thumbH = SWITCH_THUMB_H.dp.toPx() * switchThumbScaleY(p, squash)
                val centerDp = SWITCH_THUMB_X_OFF + f * SWITCH_THUMB_TRAVEL +
                    SWITCH_THUMB_W / 2f
                val centerX = (if (rtl) SWITCH_CONTAINER_W - centerDp else centerDp).dp.toPx()
                val thumbLeft = centerX - thumbW / 2f
                val thumbTop = (size.height - thumbH) / 2f
                val thumbRadius = CornerRadius(thumbH / 2f, thumbH / 2f)
                thumbPath.rewind()
                thumbPath.addRoundRect(
                    RoundRect(
                        left = thumbLeft,
                        top = thumbTop,
                        right = thumbLeft + thumbW,
                        bottom = thumbTop + thumbH,
                        cornerRadius = thumbRadius,
                    ),
                )
                // Contact shadow ONLY under the bottom edge: a
                // full-size shadow capsule behind a clear thumb
                // shows through its interior as a dark crescent
                // (device screenshot), so the shadow stays below
                // the silhouette.
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.16f - 0.06f * p),
                    topLeft = Offset(
                        centerX - thumbW * 0.39f,
                        thumbTop + thumbH - 3.5.dp.toPx(),
                    ),
                    size = Size(thumbW * 0.78f, 7.dp.toPx()),
                    cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
                )
                clipPath(thumbPath) {
                    // Interior: opaque white at rest, BENING clear
                    // glass while pressed (switchThumbFillAlpha).
                    // No track-coloured core capsule -- that
                    // composited into a solid filled oval on device.
                    if (rich) {
                        val topAlpha = switchThumbFillAlpha(p, rich = true)
                        drawRect(
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = topAlpha),
                                    Color.White.copy(
                                        alpha = topAlpha * (0.92f - 0.75f * p),
                                    ),
                                    Color.White.copy(
                                        alpha = topAlpha * (0.88f - 0.45f * p),
                                    ),
                                ),
                                startY = thumbTop,
                                endY = thumbTop + thumbH,
                            ),
                            topLeft = Offset(thumbLeft, thumbTop),
                            size = Size(thumbW, thumbH),
                        )
                    } else {
                        drawRect(
                            color = Color.White.copy(
                                alpha = switchThumbFillAlpha(p, rich = false),
                            ),
                            topLeft = Offset(thumbLeft, thumbTop),
                            size = Size(thumbW, thumbH),
                        )
                    }
                    // Refraction band: a thin perimeter stroke tinted
                    // by the track colour (lens edge), brightening
                    // under the finger. Stroke only -- the interior
                    // stays clear at rest and while pressed.
                    val inset = 1.6.dp.toPx()
                    drawRoundRect(
                        color = lerp(trackColor, Color.White, 0.35f)
                            .copy(alpha = switchRefractionAlpha(p)),
                        topLeft = Offset(thumbLeft + inset, thumbTop + inset),
                        size = Size(thumbW - inset * 2f, thumbH - inset * 2f),
                        cornerRadius = CornerRadius(
                            (thumbH - inset * 2f) / 2f,
                            (thumbH - inset * 2f) / 2f,
                        ),
                        style = Stroke(width = 2.4.dp.toPx()),
                    )
                    // Specular sheen along the top of the glass:
                    // thin and faint, not a solid pill.
                    drawRoundRect(
                        color = Color.White.copy(alpha = switchSpecularAlpha(p)),
                        topLeft = Offset(
                            centerX - thumbW * 0.18f,
                            thumbTop + 4.dp.toPx(),
                        ),
                        size = Size(thumbW * 0.36f, 3.5.dp.toPx()),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    )
                    // Bottom inner sheen: glass thickness.
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.10f + 0.08f * p),
                        topLeft = Offset(
                            centerX - thumbW * 0.20f,
                            thumbTop + thumbH - 7.dp.toPx(),
                        ),
                        size = Size(thumbW * 0.40f, 3.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                    )
                }
                if (p > 0.02f) {
                    // Chromatic fringe at the capsule ends while
                    // pressed/dragging. Two arcs in the draw phase
                    // are cheap enough for MEDIUM/LOW too -- press
                    // refraction must not be a FULL-only look.
                    drawArc(
                        color = Color(0xFF64D2FF).copy(alpha = 0.16f * p),
                        startAngle = 105f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(thumbLeft, thumbTop),
                        size = Size(thumbW, thumbH),
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                    drawArc(
                        color = Color(0xFFFF6482).copy(alpha = 0.13f * p),
                        startAngle = -75f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(thumbLeft, thumbTop),
                        size = Size(thumbW, thumbH),
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }
                // Rim light, not a uniform white outline: bright on
                // top, faint at the sides, softer return at the
                // bottom (iOS 26 glass edge). Brightens on press.
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.60f + 0.20f * p),
                            Color.White.copy(alpha = 0.16f + 0.10f * p),
                            Color.White.copy(alpha = 0.38f + 0.14f * p),
                        ),
                        startY = thumbTop,
                        endY = thumbTop + thumbH,
                    ),
                    topLeft = Offset(thumbLeft, thumbTop),
                    size = Size(thumbW, thumbH),
                    cornerRadius = thumbRadius,
                    style = Stroke(width = 1.1.dp.toPx()),
                )
                if (focused) {
                    drawRoundRect(
                        color = focusColor,
                        topLeft = Offset(trackLeft - 4.dp.toPx(), trackTop - 4.dp.toPx()),
                        size = Size(trackW + 8.dp.toPx(), trackH + 8.dp.toPx()),
                        cornerRadius = CornerRadius(
                            (trackH + 8.dp.toPx()) / 2f,
                            (trackH + 8.dp.toPx()) / 2f,
                        ),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            },
    )
}

/**
 * Animated heart shared by Now Playing, mini-player and the queue row,
 * so like/unlike feel identical (and stay in sync through the one
 * LibraryStore favorites flow) on every surface.
 *
 * Motion, both directions:
 * - like: squash to 0.62, spring overshoot to 1.28, settle to 1, plus
 *   an 8-particle burst flying outward (Now Playing only).
 * - unlike: shrink to 0.70 with a counter-tilt, rebound past 1.08,
 *   settle, plus the same particles converging back inward -- the
 *   reverse is clearly felt, not a silent icon swap.
 *
 * Cost (resource verdict): the burst Canvas is composed only while the
 * ~420ms burst runs and removed right after (zero idle cost, no
 * infinite transition); scale/rotation are read in graphicsLayer and
 * particle progress in the Canvas draw phase, so animation frames
 * never recompose the heart, let alone the screen. No blur, shadow or
 * backdrop. Reduce-motion = instant state, no particles. First
 * composition and song changes (keyed by [songId]) never animate.
 * Frame-cost target for the coordinator's KVM pass: p90 frame
 * <= 16.7ms during the burst, no jank frame > 32ms, idle PSS delta 0
 * after the burst leaves composition. Not yet measured -- do not claim
 * "light" until those numbers exist.
 */
@Composable
fun AnimatedLikeHeart(
    liked: Boolean,
    modifier: Modifier = Modifier,
    songId: String = "",
    iconSize: Dp = 24.dp,
    burst: Boolean = false,
    hideWhenUnliked: Boolean = false,
    likedTint: Color = Color(0xFFFF453A),
    unlikedTint: Color = Color.White,
) {
    key(songId) {
        AnimatedLikeHeartInner(
            liked, modifier, iconSize, burst, hideWhenUnliked, likedTint, unlikedTint,
        )
    }
}

@Composable
private fun AnimatedLikeHeartInner(
    liked: Boolean,
    modifier: Modifier,
    iconSize: Dp,
    burst: Boolean,
    hideWhenUnliked: Boolean,
    likedTint: Color,
    unlikedTint: Color,
) {
    val reduceMotion = LocalReduceMotion.current
    val heartScaleX = remember { Animatable(1f) }
    val heartScaleY = remember { Animatable(1f) }
    val rotation = remember { Animatable(0f) }
    val burstProgress = remember { Animatable(0f) }
    var burstActive by remember { mutableStateOf(false) }
    var burstOutward by remember { mutableStateOf(true) }
    var present by remember { mutableStateOf(liked || !hideWhenUnliked) }
    var seen by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(liked, reduceMotion) {
        if (seen == null) {
            // First show / new song: render the state, never animate it.
            seen = liked
            present = liked || !hideWhenUnliked
            return@LaunchedEffect
        }
        if (seen == liked) return@LaunchedEffect
        seen = liked
        if (reduceMotion) {
            heartScaleX.snapTo(1f)
            heartScaleY.snapTo(1f)
            rotation.snapTo(0f)
            burstActive = false
            present = liked || !hideWhenUnliked
            return@LaunchedEffect
        }
        present = true
        burstOutward = liked
        coroutineScope {
            launch {
                if (burst) {
                    burstActive = true
                    burstProgress.snapTo(0f)
                    // Emphasized-decelerate, never linear: particles
                    // leave fast and land soft (linear travel read
                    // as kaku/stiff in the phone verdict).
                    burstProgress.animateTo(
                        1f, tween(560, easing = EuristicMotion.easing),
                    )
                    burstActive = false
                }
            }
            launch {
                // Squash-stretch springs (scaleX != scaleY briefly)
                // so the heart feels elastic, not a rigid icon
                // zooming. Springs run on the vsync frame clock:
                // 120Hz panels get 120fps, no fixed-rate tween.
                if (liked) {
                    rotation.snapTo(-7f)
                    launch { rotation.animateTo(0f, spring(0.45f, 300f)) }
                    launch {
                        heartScaleY.animateTo(0.90f, tween(60))
                        heartScaleY.animateTo(1.14f, spring(0.48f, 380f))
                        heartScaleY.animateTo(1f, spring(0.60f, 320f))
                    }
                    heartScaleX.animateTo(0.76f, tween(60))
                    heartScaleX.animateTo(1.24f, spring(0.48f, 380f))
                    heartScaleX.animateTo(1f, spring(0.60f, 320f))
                } else {
                    rotation.snapTo(11f)
                    launch { rotation.animateTo(0f, spring(0.5f, 340f)) }
                    launch {
                        heartScaleY.animateTo(0.80f, spring(0.7f, 560f))
                        heartScaleY.animateTo(1.07f, spring(0.5f, 420f))
                        heartScaleY.animateTo(1f, spring(0.62f, 360f))
                    }
                    heartScaleX.animateTo(0.66f, spring(0.7f, 560f))
                    heartScaleX.animateTo(1.10f, spring(0.5f, 420f))
                    heartScaleX.animateTo(1f, spring(0.62f, 360f))
                }
            }
        }
        if (!liked && hideWhenUnliked) present = false
    }

    if (!present) {
        // Reserved slot so queue rows do not shift when the heart leaves.
        Box(modifier.size(iconSize))
        return
    }
    Box(modifier.size(iconSize), contentAlignment = Alignment.Center) {
        if (burstActive) {
            Canvas(Modifier.size(iconSize * 2.6f).testTag("like_burst")) {
                val p = burstProgress.value
                if (p <= 0f || p >= 1f) return@Canvas
                val center = Offset(size.width / 2f, size.height / 2f)
                // Expanding ring under the particles (like only):
                // one stroked circle, alpha dies with the burst.
                if (burstOutward) {
                    drawCircle(
                        color = likedTint,
                        radius = size.minDimension * (0.15f + 0.30f * p),
                        center = center,
                        alpha = (1f - p) * (1f - p) * 0.55f,
                        style = Stroke(width = (1f - p) * 3f + 0.8f),
                    )
                }
                repeat(10) { i ->
                    // Deterministic per-particle stagger/spread so
                    // the burst is organic, not a rigid ring of
                    // identical dots moving in lockstep.
                    val local = ((p - i * 0.022f) / 0.82f).coerceIn(0f, 1f)
                    if (local <= 0f || local >= 1f) return@repeat
                    val spread = 0.72f + ((i * 37) % 10) / 10f * 0.55f
                    val travel = if (burstOutward) local else 1f - local
                    val distance = size.minDimension *
                        (0.13f + 0.33f * travel) * spread
                    val angle = (i / 10f) * Math.PI.toFloat() * 2f +
                        0.35f + ((i * 53) % 7) * 0.045f
                    val alpha = if (burstOutward) {
                        (1f - local) * (1f - local)
                    } else {
                        sin(local * Math.PI.toFloat())
                    }
                    // Slight gravity droop on the way out.
                    val droop = if (burstOutward) {
                        travel * travel * size.minDimension * 0.07f
                    } else {
                        0f
                    }
                    drawCircle(
                        color = if (i % 3 == 0) Color.White else likedTint,
                        radius = ((1f - travel) * 3.4f + 1.3f) *
                            (0.75f + ((i * 29) % 5) * 0.14f),
                        center = Offset(
                            center.x + cos(angle) * distance,
                            center.y + sin(angle) * distance + droop,
                        ),
                        alpha = alpha.coerceIn(0f, 1f),
                    )
                }
            }
        }
        Icon(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = stringResource(
                if (liked) R.string.unfavorite else R.string.favorite,
            ),
            tint = if (liked) likedTint else unlikedTint,
            modifier = Modifier.size(iconSize).graphicsLayer {
                scaleX = heartScaleX.value
                scaleY = heartScaleY.value
                rotationZ = rotation.value
            },
        )
    }
}

/**
 * Heart button (Now Playing / mini-player). [onToggle] returns the
 * resulting liked state from LibraryStore; haptic fires only when the
 * tap was accepted, so a rapid double-tap rejected by the central gate
 * neither toggles back nor buzzes/bursts a second time.
 */
@Composable
fun LikeHeartButton(
    liked: Boolean,
    songId: String,
    onToggle: () -> Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    burst: Boolean = false,
    testTag: String = "like_button",
    background: Color = Color.Transparent,
    // Mini-player (ref9): transport buttons stay anchored during the
    // content slide -- no stretch/translation, only the heart's own
    // outline->red animation inside the fixed button.
    anchored: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    IconButton(
        onClick = {
            val after = onToggle()
            if (after != liked) {
                haptics.performHapticFeedback(
                    if (after) HapticFeedbackType.Confirm
                    else HapticFeedbackType.SegmentTick,
                )
            }
        },
        modifier = (if (anchored) modifier else modifier.liquidStretch())
            .drawBehind {
                if (background != Color.Transparent) {
                    drawCircle(background, radius = size.minDimension / 2f)
                }
            }
            .testTag(testTag),
    ) {
        AnimatedLikeHeart(
            liked = liked, songId = songId, iconSize = iconSize, burst = burst,
        )
    }
}

/**
 * Mini-player gesture arbitration (verdict HP 2026-12-28). The old pill
 * had a whole-card tap + stretch AND a raw-offset drag: tapping
 * play/next/heart also opened Now Playing, and a swipe translated the
 * card by the unbounded finger delta (off-screen, diagonal, jittery).
 * Now: taps belong to exactly the surface under the finger (transport
 * buttons, or artwork/title to open), and a drag only starts once one
 * axis clearly dominates past touch slop, then stays locked to that
 * axis with a soft-clamped visual offset and a spring snap-back.
 * Pure helpers below so the arbitration math is unit-testable.
 */
internal enum class MiniDragAxis { NONE, HORIZONTAL, VERTICAL }

internal enum class MiniDragAction { NONE, OPEN, NEXT, PREVIOUS }

/** Axis lock: past slop AND clearly dominant (diagonal = no drag). */
internal fun miniDragAxis(total: Offset, touchSlopPx: Float): MiniDragAxis {
    val ax = abs(total.x)
    val ay = abs(total.y)
    return when {
        ax > touchSlopPx && ax > ay * 1.2f -> MiniDragAxis.HORIZONTAL
        ay > touchSlopPx && ay > ax * 1.2f -> MiniDragAxis.VERTICAL
        else -> MiniDragAxis.NONE
    }
}

/** 1:1 until [softLimitPx], then resisting, never past [hardLimitPx]. */
internal fun miniDragSoftClamp(
    valuePx: Float,
    softLimitPx: Float,
    hardLimitPx: Float,
): Float {
    val magnitude = abs(valuePx)
    val visual = if (magnitude <= softLimitPx) {
        magnitude
    } else {
        softLimitPx + (magnitude - softLimitPx) * 0.3f
    }
    val clamped = visual.coerceAtMost(hardLimitPx)
    return if (valuePx < 0f) -clamped else clamped
}

/**
 * Visual CONTENT offset for a locked drag (verdict 2026-12-28 13:41:
 * the capsule container + transport buttons stay anchored and never
 * translate; only the song content -- artwork/title/artist -- slides
 * and crossfades INSIDE the clipped capsule, then snaps back).
 * Horizontal follows the finger soft-clamped to [maxXPx]; vertical
 * follows upward soft-clamped to [maxUpPx] (a short lift toward the
 * open threshold, content stays inside the capsule), with only a
 * resisting nudge downward.
 */
internal fun miniDragVisualOffset(
    total: Offset,
    axis: MiniDragAxis,
    maxXPx: Float,
    maxUpPx: Float,
    maxDownPx: Float,
): Offset = when (axis) {
    MiniDragAxis.NONE -> Offset.Zero
    MiniDragAxis.HORIZONTAL -> Offset(
        miniDragSoftClamp(total.x, maxXPx * 2f / 3f, maxXPx),
        0f,
    )
    MiniDragAxis.VERTICAL -> Offset(
        0f,
        if (total.y < 0f) {
            -miniDragSoftClamp(-total.y, maxUpPx * 0.65f, maxUpPx)
        } else {
            (total.y * 0.15f).coerceAtMost(maxDownPx)
        },
    )
}

/**
 * Content crossfade while sliding inside the anchored capsule: fully
 * opaque at rest, fading as it approaches either travel cap so the
 * swap to the next song reads as a crossfade, never a hard cut.
 */
internal fun miniContentAlpha(
    offset: Offset,
    maxXPx: Float,
    maxUpPx: Float,
): Float {
    val travel = maxOf(
        if (maxXPx > 0f) abs(offset.x) / maxXPx else 0f,
        if (maxUpPx > 0f) abs(offset.y) / maxUpPx else 0f,
    ).coerceIn(0f, 1f)
    return 1f - travel * 0.65f
}

/**
 * Enter offset for the incoming song's content after a swipe track
 * change: starts [distancePx] to the side the swipe came from
 * ([direction] +1 = from the right after swipe-left/next, -1 = from
 * the left after swipe-right/previous, 0 = crossfade in place) and
 * springs to 0 as [progress] goes 0 -> 1. Capsule never moves.
 */
internal fun miniContentEnterOffsetPx(
    progress: Float,
    direction: Int,
    distancePx: Float,
): Float = (1f - progress.coerceIn(0f, 1f)) * direction * distancePx

/**
 * Release decision from finger travel (not the clamped visual) plus a
 * same-direction fling. Swipe left = next, right = previous, up = open.
 */
internal fun miniDragReleaseAction(
    axis: MiniDragAxis,
    total: Offset,
    velocity: Offset,
    openThresholdPx: Float,
    trackThresholdPx: Float,
    flingThresholdPxPerSec: Float,
    minFlingTravelPx: Float,
): MiniDragAction = when (axis) {
    MiniDragAxis.VERTICAL -> if (
        total.y <= -openThresholdPx ||
        (total.y <= -minFlingTravelPx && velocity.y <= -flingThresholdPxPerSec)
    ) {
        MiniDragAction.OPEN
    } else {
        MiniDragAction.NONE
    }
    MiniDragAxis.HORIZONTAL -> when {
        total.x <= -trackThresholdPx ||
            (total.x <= -minFlingTravelPx &&
                velocity.x <= -flingThresholdPxPerSec) ->
            MiniDragAction.NEXT
        total.x >= trackThresholdPx ||
            (total.x >= minFlingTravelPx &&
                velocity.x >= flingThresholdPxPerSec) ->
            MiniDragAction.PREVIOUS
        else -> MiniDragAction.NONE
    }
    MiniDragAxis.NONE -> MiniDragAction.NONE
}

@Composable
fun MiniPlayer(
    backdrop: Backdrop?,
    song: Song,
    isPlaying: Boolean,
    resolving: Boolean,
    // Lambda read in the layer phase: position ticks update the bar
    // without recomposing/re-laying-out the whole pill.
    progress: () -> Float,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    onPrevious: () -> Unit = {},
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Boolean = { false },
) {
    // Gesture arbitration (verdict HP 2026-12-28): NO whole-card tap
    // or stretch here -- that is what made play/next/heart also open
    // Now Playing and dragged the whole pill around on a button press.
    // Tap-open lives only on artwork/title below; transport buttons
    // own their taps. This handler only arbitrates drags: it observes
    // in Initial without consuming down/move, so a tap (or a scroll
    // starting on the content behind, which never enters this hit
    // path) is untouched. Once one axis locks past slop it consumes
    // every move + the up in Initial, which cancels the child button/
    // title press and keeps the gesture from any scrollable ancestor.
    // pointerInput(Unit) + updated-state callbacks: a track change
    // mid-swipe must not restart the detector and lose the up event
    // (the old song.id key could strand the card offset).
    val currentOnOpen by rememberUpdatedState(onOpen)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val currentReduceMotion by rememberUpdatedState(LocalReduceMotion.current)
    // Read only inside graphicsLayer below: drag frames move the layer
    // without recomposing the pill.
    // Content-only drag offset: applied to the artwork/title row's
    // graphicsLayer below, NEVER to this capsule container or the
    // transport buttons (anchored, verdict 2026-12-28 13:41).
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var snapJob by remember { mutableStateOf<Job?>(null) }
    // Incoming-song content slide/crossfade after a track change.
    var pendingEnterDirection by remember { mutableIntStateOf(0) }
    val enterProgress = remember { Animatable(1f) }
    var firstSong by remember { mutableStateOf(true) }
    LaunchedEffect(song.id) {
        if (firstSong) {
            firstSong = false
            return@LaunchedEffect
        }
        if (currentReduceMotion) {
            enterProgress.snapTo(1f)
            pendingEnterDirection = 0
            return@LaunchedEffect
        }
        enterProgress.snapTo(0f)
        enterProgress.animateTo(1f, spring(dampingRatio = 0.92f, stiffness = 340f))
        pendingEnterDirection = 0
    }
    val dragScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    fun snapBack() {
        snapJob?.cancel()
        snapJob = null
        val from = dragOffset
        if (from == Offset.Zero) return
        if (currentReduceMotion) {
            dragOffset = Offset.Zero
            return
        }
        snapJob = dragScope.launch {
            val anim = Animatable(from, Offset.VectorConverter)
            anim.animateTo(
                Offset.Zero,
                spring(dampingRatio = 0.92f, stiffness = 380f),
            ) { dragOffset = value }
        }
    }
    Column(
        // pointerInput BEFORE graphicsLayer: pointer positions then stay
        // in untranslated card coordinates. The old order (layer first)
        // fed the card's own translation back into change.position,
        // so the offset chased itself -- the messy jitter/overlap.
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                // Hard visual cap for the CONTENT inside the anchored
                // capsule: it can slide/crossfade, never leave the
                // capsule or move the container/buttons.
                val maxXPx = 72.dp.toPx()
                val maxUpPx = 30.dp.toPx()
                val maxDownPx = 6.dp.toPx()
                val openPx = 56.dp.toPx()
                val trackPx = 56.dp.toPx()
                val flingPxPerSec = 700.dp.toPx()
                val minFlingTravelPx = 24.dp.toPx()
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent(PointerEventPass.Initial)
                            .changes.firstOrNull { it.pressed && !it.previousPressed }
                            ?: continue
                        // Grabbing mid-snap: follow from where the card
                        // is, release decision still uses finger travel.
                        snapJob?.cancel()
                        snapJob = null
                        val id = down.id
                        val downPos = down.position
                        val baseOffset = dragOffset
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var axis = MiniDragAxis.NONE
                        var total = Offset.Zero
                        var armed = false
                        var cancelled = false
                        var cancelHandled = false
                        var released = false
                        while (!released) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == id }
                                ?: continue
                            if (event.changes.any {
                                    it.id != id && it.pressed && !it.previousPressed
                                }
                            ) {
                                cancelled = true
                            }
                            total = change.position - downPos
                            if (change.pressed) {
                                tracker.addPosition(
                                    change.uptimeMillis,
                                    change.position,
                                )
                                if (!cancelled && axis == MiniDragAxis.NONE) {
                                    axis = miniDragAxis(
                                        total,
                                        viewConfiguration.touchSlop,
                                    )
                                }
                                if (axis != MiniDragAxis.NONE) {
                                    change.consume()
                                    if (cancelled) {
                                        if (!cancelHandled) {
                                            cancelHandled = true
                                            snapBack()
                                        }
                                    } else {
                                        val delta = miniDragVisualOffset(
                                            total, axis, maxXPx, maxUpPx, maxDownPx,
                                        )
                                        dragOffset = Offset(
                                            (baseOffset.x + delta.x)
                                                .coerceIn(-maxXPx, maxXPx),
                                            (baseOffset.y + delta.y)
                                                .coerceIn(-maxUpPx, maxDownPx),
                                        )
                                        val nowArmed = miniDragReleaseAction(
                                            axis, total, Offset.Zero,
                                            openPx, trackPx,
                                            flingPxPerSec, minFlingTravelPx,
                                        ) != MiniDragAction.NONE
                                        if (nowArmed && !armed) {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.SegmentTick,
                                            )
                                        }
                                        armed = nowArmed
                                    }
                                }
                            } else {
                                released = true
                                if (axis != MiniDragAxis.NONE) {
                                    change.consume()
                                    val action = if (
                                        cancelled ||
                                        event.type != PointerEventType.Release
                                    ) {
                                        MiniDragAction.NONE
                                    } else {
                                        tracker.addPosition(
                                            change.uptimeMillis,
                                            change.position,
                                        )
                                        val velocity = tracker.calculateVelocity()
                                        miniDragReleaseAction(
                                            axis, total,
                                            Offset(velocity.x, velocity.y),
                                            openPx, trackPx,
                                            flingPxPerSec, minFlingTravelPx,
                                        )
                                    }
                                    when (action) {
                                        MiniDragAction.OPEN -> {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.Confirm,
                                            )
                                            currentOnOpen()
                                        }
                                        MiniDragAction.NEXT -> {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.SegmentTick,
                                            )
                                            // New content enters from the
                                            // right, inside the capsule.
                                            pendingEnterDirection = 1
                                            currentOnNext()
                                        }
                                        MiniDragAction.PREVIOUS -> {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.SegmentTick,
                                            )
                                            pendingEnterDirection = -1
                                            currentOnPrevious()
                                        }
                                        MiniDragAction.NONE -> Unit
                                    }
                                    snapBack()
                                } else if (cancelled) {
                                    // Second finger landed: not a tap.
                                    change.consume()
                                    snapBack()
                                } else if (baseOffset != Offset.Zero) {
                                    // Plain tap while grabbed mid-snap:
                                    // tap belongs to the child under the
                                    // finger (nothing consumed), card
                                    // resumes snapping home.
                                    snapBack()
                                }
                                // Axis NONE + not cancelled: consume
                                // nothing -- the tap is solely the
                                // button's, or solely artwork/title's.
                            }
                        }
                    }
                }
            }
            // NO graphicsLayer translation/scale on the capsule:
            // container + buttons stay anchored in portrait and
            // landscape; only the content row below moves, clipped
            // by this capsule shape.
            .liquidGlass(backdrop, shape = LensShape, lensAmountDp = 20f, chromatic = false, refract = false, tint = Color(0xFF101214).copy(alpha = 0.62f))
            .clip(Capsule())
            .testTag("mini_player"),
    ) {
        Row(
            modifier = Modifier.padding(start = 7.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Tap-to-open is ONLY this artwork+title area. It is a
            // sibling of the transport buttons, not their ancestor, so
            // a heart/play/next tap can never also fire onOpen. A drag
            // that locks an axis consumes moves in Initial (above),
            // which cancels this tap via glassTap's Final-pass check.
            val contentDensity = LocalDensity.current
            Row(
                modifier = Modifier.weight(1f)
                    .graphicsLayer {
                        // Layer-phase reads only: drag/enter frames
                        // never recompose the capsule or buttons.
                        val enterPx = with(contentDensity) { 64.dp.toPx() }
                        translationX = dragOffset.x + miniContentEnterOffsetPx(
                            enterProgress.value,
                            pendingEnterDirection,
                            enterPx,
                        )
                        translationY = dragOffset.y
                        alpha = miniContentAlpha(
                            dragOffset,
                            with(contentDensity) { 72.dp.toPx() },
                            with(contentDensity) { 30.dp.toPx() },
                        ) * (0.15f + 0.85f * enterProgress.value)
                    }
                    // No liquidStretch: the slide above is the only
                    // content transform (ref9); stretch double-moved it.
                    .glassTap { onOpen() }
                    .testTag("mini_player_open"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(
                    song, Modifier.size(40.dp), corner = 12,
                    requestPx = DeviceTierPolicy.miniArtworkPx(
                        DeviceTierDetector.tier(LocalContext.current),
                    ),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        song.artist, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = Color(0xFF98989F),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            LikeHeartButton(
                liked = isFavorite,
                songId = song.id,
                onToggle = onToggleFavorite,
                iconSize = 24.dp,
                burst = true,
                testTag = "mini_player_favorite",
                anchored = true,
            )
            if (resolving) {
                CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
            } else {
                IconButton(
                    onClick = onToggle,
                    modifier = Modifier.liquidStretch().testTag("mini_player_toggle"),
                ) {
                    PlayPauseMorphIcon(
                        isPlaying = isPlaying, tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            // Own press counter only: song changes must not animate
            // this glyph (user 2026-12-30, per-button animation).
            var nextPresses by remember { mutableIntStateOf(0) }
            IconButton(
                onClick = { nextPresses++; onNext() },
                modifier = Modifier.liquidStretch().testTag("mini_player_next"),
            ) {
                SkipMorphIcon(
                    next = true, trigger = nextPresses, tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        // Seekbar tucked neatly inside the capsule: inset from the
        // capsule curve, clear of the bottom edge.
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 7.dp).height(3.dp)
                .clip(Capsule())
                .background(Color.White.copy(alpha = 0.18f)),
        ) {
            Box(
                Modifier.fillMaxWidth().height(3.dp)
                    .graphicsLayer {
                        scaleX = progress().coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .background(Color.White.copy(alpha = 0.92f)),
            )
        }
    }
}

/** Mini equalizer bars; animates only while playing and motion is allowed. */
@Composable
fun EqBars(isPlaying: Boolean, modifier: Modifier = Modifier, color: Color = EmberOrange) {
    val reduceMotion = LocalReduceMotion.current
    // Phase is a State read only in the draw phase below: reading it in
    // composition recomposed this Canvas every frame while playing.
    // 30fps clock, not display rate: the bars cycle in 900ms, so updating
    // at 120Hz only re-drew this Canvas (and woke the island layer) 4x
    // more often for no visible difference.
    val phaseState = remember { mutableFloatStateOf(0f) }
    // Visibility + lifecycle gate (same as StreakFlame): the Kamu page
    // stays composed as a pager neighbour, so without this the bars
    // kept redrawing inside the recorded backdrop layer -- re-running
    // every glass blur above it -- while Beranda was on screen.
    var onScreen by remember { mutableStateOf(true) }
    val windowSize = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    var resumed by remember { mutableStateOf(true) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState
                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        resumed = lifecycleOwner.lifecycle.currentState
            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val eqContext = LocalContext.current
    val eqTickMs = DeviceTierPolicy.eqTickMs(
        DeviceTierDetector.tier(eqContext),
        DeviceTierDetector.refreshHz(eqContext),
    )
    LaunchedEffect(isPlaying, reduceMotion, onScreen, resumed, eqTickMs) {
        if (!isPlaying || reduceMotion || !onScreen || !resumed) {
            if (!isPlaying || reduceMotion) phaseState.floatValue = 0f
            return@LaunchedEffect
        }
        var startMs = -1L
        var lastMs = -1L
        while (true) {
            val frame = androidx.compose.runtime.withFrameMillis { it }
            if (startMs < 0L) startMs = frame
            if (lastMs < 0L || frame - lastMs >= eqTickMs) {
                lastMs = frame
                phaseState.floatValue =
                    ((frame - startMs) % 900L) / 900f * (2 * Math.PI).toFloat()
            }
            // Sleep until just before the next 33ms tick instead of
            // waking on every vsync (120/s on a 120Hz panel) to compare
            // timestamps -- same pattern as the flame clock.
            val remainingMs = eqTickMs - (frame - lastMs)
            if (remainingMs > 17L) {
                kotlinx.coroutines.delay(remainingMs - 16L)
            }
        }
    }
    Canvas(
        modifier.size(width = 22.dp, height = 16.dp)
            .onGloballyPositioned { coords ->
                val b = coords.boundsInWindow()
                val visible = coords.isAttached &&
                    b.right > 0f && b.bottom > 0f &&
                    b.left < windowSize.width && b.top < windowSize.height
                if (visible != onScreen) onScreen = visible
            }
            .testTag("eq_bars"),
    ) {
        val phase = phaseState.floatValue
        val barWidth = size.width / 5f
        for (i in 0 until 4) {
            val level = if (isPlaying) 0.35f + 0.6f * abs(sin(phase + i * 1.3f)) else 0.25f
            val h = size.height * level
            drawRoundRect(
                color = color,
                topLeft = Offset(i * barWidth * 1.25f, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

/** Dynamic Island pill: current lyric line + mini equalizer, tap opens player. */
@Composable
fun DynamicIslandPill(
    backdrop: Backdrop?,
    lyricLine: String,
    isPlaying: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.liquidStretch()
            // Flat tint, NO backdrop blur: the pill is 88% black, so
            // the blur behind it was invisible -- but it re-ran on
            // every karaoke frame (the island sits over Now Playing
            // lyrics), sampling the full-screen recorded layer each
            // time. That was a whole blur pass per frame for nothing.
            .liquidGlass(
                null, shape = LensShape, lensAmountDp = 14f,
                tint = Color.Black.copy(alpha = 0.88f), chromatic = false,
                refract = false,
            )
            .clip(Capsule())
            .glassTap { onOpen() }
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .testTag("dynamic_island"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        EqBars(isPlaying, color = Color(0xFF64D2FF))
        Text(
            lyricLine,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
                .semantics { contentDescription = lyricLine },
        )
    }
}

@Composable
fun EmptyState(title: String, body: String) {
    // Empty/error states fade+rise in once (200 ms, layer-phase only);
    // reduce-motion shows them instantly. No loop, nothing idle.
    val reduceMotion = LocalReduceMotion.current
    var appeared by remember { mutableStateOf(reduceMotion) }
    LaunchedEffect(Unit) { appeared = true }
    val enter = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = if (reduceMotion) {
            androidx.compose.animation.core.tween(0)
        } else {
            androidx.compose.animation.core.spring(dampingRatio = 0.92f, stiffness = 380f)
        },
        label = "emptyStateEnter",
    )
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp)
            .graphicsLayer {
                alpha = enter.value
                translationY = (1f - enter.value) * 24f
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote, contentDescription = null,
            modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
