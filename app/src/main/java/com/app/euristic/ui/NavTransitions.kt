package com.app.euristic.ui

import android.annotation.SuppressLint

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * One motion language (verdict 2026-12-28 13:39: transitions felt
 * stiff/kaku). Root cause: springs were very stiff (340-420) so a
 * full-width slide finished in ~200ms with maximum velocity on the
 * first frame, while the paired fade was a shorter tween on a
 * different curve -- the two desynced and the cut read as a snap.
 * Softer springs (stiffness 210-300, damping 0.94-0.95, settle
 * ~320-420ms) with the fade stretched to match and one shared
 * emphasized-decelerate easing give a glide that still never blocks
 * input. Layer-phase only (offset/alpha/scale): no layout, no blur.
 */
internal object EuristicMotion {
    /** Emphasized decelerate: fast start, long soft landing. */
    val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    const val DETAIL_STIFFNESS = 210f
    const val OVERLAY_STIFFNESS = 220f
    const val MENU_STIFFNESS = 240f
    const val DAMPING = 0.92f
}

/**
 * Shared detail navigation motion (verdict 18:52: opening Favorites had no
 * enter/exit animation at all -- every route was an instant swap).
 *
 * One motion language for every detail surface (song lists, playlist,
 * search, settings + sub-sections, feature screens, editors, Ask, Recap,
 * Guess, Listen Together, Ambient, About):
 * - Push: incoming slides in from the right on a spring (~250-300 ms
 *   settle, reference playlist timing), outgoing parallaxes to -1/4 width
 *   and fades. Incoming is on top and touchable immediately; the
 *   animation never blocks input and a second navigation interrupts it.
 * - Pop: mirrored; the outgoing screen slides right over the revealed
 *   parent (parent already composed underneath, so no blank frame).
 * - Only layer-phase transforms (offset/alpha): no layout, no blur, no
 *   backdrop re-record beyond the screens themselves. The outgoing
 *   screen leaves composition when the spring settles, so nothing keeps
 *   animating (or collecting flows) while invisible.
 * - Reduce-motion: instant swap, zero-duration fades.
 *
 * [forward] overrides the depth heuristic when the caller knows the
 * direction (explicit back stack pop between equal-depth screens).
 */
@Composable
fun <T> AnimatedDetailNav(
    targetState: T,
    depth: (T) -> Int,
    modifier: Modifier = Modifier,
    forward: Boolean? = null,
    label: String = "detailNav",
    predictiveBackEnabled: Boolean = false,
    onPredictiveBack: (() -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    // Predictive back needs the page UNDERNEATH composed while the
    // gesture runs (verdict 2026-12-30: back from Pengaturan shrank
    // into a stiff box over empty brown -- only the current page was
    // transformed, the previous page was never rendered). Track the
    // last distinct state and reveal it behind the foreground card.
    var previousState by remember { mutableStateOf<T?>(null) }
    var seenState by remember { mutableStateOf(targetState) }
    if (seenState != targetState) {
        previousState = seenState
        seenState = targetState
    }
    val predictive = rememberPredictiveBackState(
        enabled = predictiveBackEnabled && onPredictiveBack != null,
        onBack = { onPredictiveBack?.invoke() },
    )
    Box(modifier) {
        val behind = previousState
        if (predictive.active && behind != null && behind != targetState) {
            PredictiveBehind(predictive) {
                Box(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    content(behind)
                }
            }
        }
        AnimatedContent(
        targetState = targetState,
        transitionSpec = {
            val isForward = forward ?: (depth(targetState) >= depth(initialState))
            val slide = spring(
                dampingRatio = EuristicMotion.DAMPING,
                stiffness = EuristicMotion.DETAIL_STIFFNESS,
                visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1),
            )
            when {
                reduceMotion ->
                    (fadeIn(tween(0)) togetherWith fadeOut(tween(0))).apply {
                        targetContentZIndex = if (isForward) 1f else 0f
                    }
                // Opaque slide, no crossfade: verdict 17:02 showed
                // double-exposure with both screens' text readable
                // stacked. Incoming sheet is opaque (below) and
                // covers the parallaxing parent cleanly.
                isForward ->
                    (slideInHorizontally(slide) { it } togetherWith
                        slideOutHorizontally(slide) { -it / 6 }).apply {
                        targetContentZIndex = 1f
                    }
                else ->
                    (slideInHorizontally(slide) { -it / 6 } togetherWith
                        slideOutHorizontally(slide) { it }).apply {
                        targetContentZIndex = 0f
                    }
            }
        },
            contentKey = { it },
            label = label,
            modifier = Modifier.fillMaxSize().then(predictive.foregroundModifier()),
        ) { state ->
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                content(state)
            }
        }
    }
}

/**
 * Full-screen editor/detail opened over a sheet (poster editor over the
 * share sheet, Listen Together over the output panel, Recap story):
 * slides up like a modal page and slides back down on close, revealing
 * the sheet underneath instead of destroying/recreating it. Content
 * leaves composition after the exit spring, so its animations stop.
 */
@Composable
fun AnimatedDetailOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        // Opaque slide only, NO fade/scale: the content box below
        // is opaque, but the old fadeIn/fadeOut made the whole
        // editor translucent mid-transition, so editor text and
        // the sheet/page text under it were readable stacked
        // (double-exposure). Sliding opaque keeps the two texts
        // side by side, never superimposed.
        enter = if (reduceMotion) {
            fadeIn(tween(0))
        } else {
            slideInVertically(
                spring(EuristicMotion.DAMPING, EuristicMotion.OVERLAY_STIFFNESS),
            ) { it }
        },
        exit = if (reduceMotion) {
            fadeOut(tween(0))
        } else {
            slideOutVertically(spring(0.95f, 290f)) { it }
        },
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            content()
        }
    }
}

/**
 * True while rendering the page UNDER a predictive-back gesture.
 * That copy is a visual preview only: it must not register its own
 * back handlers or steal the gesture from the foreground page.
 */
val LocalPredictivePreview = compositionLocalOf { false }

/** Pure transform math (unit-tested): foreground card + revealed page. */
internal object PredictiveBackMath {
    /** Foreground travel at full progress, fraction of width. */
    const val TRAVEL = 0.22f
    const val MIN_SCALE = 0.94f
    const val MAX_RADIUS_DP = 32f
    /** Revealed page starts offset this fraction, settles to 0. */
    const val BEHIND_OFFSET = 0.14f
    const val BEHIND_MIN_SCALE = 0.97f
    const val BEHIND_MAX_DIM = 0.38f

    fun direction(edge: Int): Float =
        if (edge == BackEventCompat.EDGE_RIGHT) -1f else 1f

    /** Eased progress: the card tracks the finger early, then the
     *  last stretch softens instead of slamming into the edge. */
    fun eased(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return 1f - (1f - p) * (1f - p)
    }

    fun foregroundTranslationX(progress: Float, edge: Int, width: Float): Float =
        direction(edge) * eased(progress) * width * TRAVEL

    fun foregroundScale(progress: Float): Float =
        1f - (1f - MIN_SCALE) * eased(progress)

    fun foregroundRadiusDp(progress: Float): Float =
        MAX_RADIUS_DP * eased(progress)

    fun behindTranslationX(progress: Float, edge: Int, width: Float): Float =
        -direction(edge) * (1f - eased(progress)) * width * BEHIND_OFFSET

    fun behindScale(progress: Float): Float =
        BEHIND_MIN_SCALE + (1f - BEHIND_MIN_SCALE) * eased(progress)

    fun behindDim(progress: Float): Float =
        BEHIND_MAX_DIM * (1f - eased(progress))
}

/**
 * Shared predictive-back state: one handler drives BOTH the
 * foreground card (slides/shrinks/rounds, following the gesture)
 * and the revealed previous page (parallaxes in, undims). Progress
 * is read only in graphicsLayer, so gesture frames never recompose
 * either screen; [active] flips once per gesture to compose the
 * page underneath, and back off when the settle finishes.
 */
internal class PredictiveBackState {
    val progress = Animatable(0f)
    var edge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
    var active by mutableStateOf(false)

    /** Debug fixture: freeze the gesture mid-flight for screenshots
     *  (tinydroid is API 30, no real predictive gesture there). */
    var forcedProgress: Float? = null

    @SuppressLint("ModifierFactoryExtensionFunction")
    fun foregroundModifier(): Modifier = Modifier.graphicsLayer {
        val p = forcedProgress ?: progress.value
        if (p > 0.001f) {
            translationX = PredictiveBackMath.foregroundTranslationX(p, edge, size.width)
            val scale = PredictiveBackMath.foregroundScale(p)
            scaleX = scale
            scaleY = scale
            shape = RoundedCornerShape(PredictiveBackMath.foregroundRadiusDp(p).dp)
            clip = true
            shadowElevation = 28.dp.toPx() * PredictiveBackMath.eased(p)
        }
    }

    @SuppressLint("ModifierFactoryExtensionFunction")
    fun behindModifier(): Modifier = Modifier.graphicsLayer {
        val p = forcedProgress ?: progress.value
        translationX = PredictiveBackMath.behindTranslationX(p, edge, size.width)
        val scale = PredictiveBackMath.behindScale(p)
        scaleX = scale
        scaleY = scale
    }

    @SuppressLint("ModifierFactoryExtensionFunction")
    fun dimModifier(): Modifier = Modifier.graphicsLayer {
        alpha = PredictiveBackMath.behindDim(forcedProgress ?: progress.value)
    }
}

@Composable
internal fun rememberPredictiveBackState(
    enabled: Boolean,
    onBack: () -> Unit,
    forcedProgress: Float? = null,
    forcedEdge: Int = BackEventCompat.EDGE_RIGHT,
): PredictiveBackState {
    val reduceMotion = LocalReduceMotion.current
    val preview = LocalPredictivePreview.current
    val scope = rememberCoroutineScope()
    val state = remember { PredictiveBackState() }
    state.forcedProgress = forcedProgress
    if (forcedProgress != null) {
        state.edge = forcedEdge
        state.active = true
    }
    PredictiveBackHandler(enabled = enabled && !preview) { events ->
        try {
            events.collect { event ->
                state.edge = event.swipeEdge
                if (!reduceMotion) {
                    state.active = true
                    state.progress.snapTo(event.progress.coerceIn(0f, 1f))
                }
            }
            onBack()
            // Ease the preview transform out while the pop transition
            // runs, so commit does not jump from shrunken to full size.
            scope.launch {
                state.progress.animateTo(0f, spring(EuristicMotion.DAMPING, 260f))
                state.active = false
            }
        } catch (cancelled: CancellationException) {
            scope.launch {
                state.progress.animateTo(
                    0f,
                    spring(dampingRatio = 0.86f, stiffness = 320f),
                )
                state.active = false
            }
        }
    }
    return state
}

/** The revealed previous page: parallax + dim, input/semantics off. */
@Composable
internal fun PredictiveBehind(
    state: PredictiveBackState,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.fillMaxSize()
            .then(state.behindModifier())
            .clearAndSetSemantics { }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
    ) {
        CompositionLocalProvider(LocalPredictivePreview provides true) {
            content()
        }
        Box(
            Modifier.fillMaxSize()
                .then(state.dimModifier())
                .background(Color.Black),
        )
    }
}

/**
 * Predictive back for a surface whose underneath is already composed
 * (Now Playing card over the route, recap story, dialogs): the card
 * follows the finger -- sliding toward the swipe edge, shrinking,
 * corners rounding -- then either commits or springs back on cancel.
 * Surfaces with a nav stack should use AnimatedDetailNav's
 * predictive params instead, so the previous page is revealed too.
 */
@SuppressLint("ModifierFactoryExtensionFunction")
@Composable
fun predictiveBackModifier(enabled: Boolean, onBack: () -> Unit): Modifier {
    val state = rememberPredictiveBackState(enabled = enabled, onBack = onBack)
    return state.foregroundModifier()
}

/**
 * Full-screen detail opened from a bottom sheet (poster editor from the
 * share sheet, Listen Together from the output panel). The sheet lives
 * in its own dialog window, so the detail needs its own full-screen
 * dialog to slide over it; the sheet stays composed underneath and is
 * revealed again on close instead of being destroyed and recreated.
 * [content] receives the animated close action for its back button.
 */
@Composable
fun AnimatedDetailDialog(
    visible: Boolean,
    onCloseRequest: () -> Unit,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    if (!visible) return
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    var shown by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    var closing by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { shown = true }
    fun close() {
        if (reduceMotion) {
            onCloseRequest()
            return
        }
        if (closing) return
        closing = true
        shown = false
        scope.launch {
            kotlinx.coroutines.delay(320)
            onCloseRequest()
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { close() },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
        ),
    ) {
        val predictiveBack = predictiveBackModifier(enabled = true) { close() }
        AnimatedDetailOverlay(
            visible = shown,
            modifier = Modifier.fillMaxSize().then(predictiveBack),
        ) {
            content { close() }
        }
    }
}

/**
 * List item enter/exit/reorder (sort change, favorite removed, queue
 * reorder, search results): spring placement + short fade, layer-phase
 * only, no effect while scrolling. Reduce-motion disables all three.
 */
@SuppressLint("ModifierFactoryExtensionFunction")
fun androidx.compose.foundation.lazy.LazyItemScope.detailAnimateItem(
    reduceMotion: Boolean,
): Modifier = if (reduceMotion) {
    Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
} else {
    Modifier.animateItem(
        fadeInSpec = tween(220, easing = EuristicMotion.easing),
        placementSpec = spring(
            dampingRatio = EuristicMotion.DAMPING,
            stiffness = 300f,
            visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1),
        ),
        fadeOutSpec = tween(180, easing = EuristicMotion.easing),
    )
}
