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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
    content: @Composable (T) -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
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
    ) { state ->
        Box(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            content(state)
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
 * Predictive back (Android 14+ gesture): the current screen follows the
 * finger -- shifting toward the swipe edge, shrinking and dimming --
 * then either commits into the normal pop transition or springs back
 * when the gesture is cancelled. Button/3-button back completes the
 * progress flow immediately and commits with no transform.
 *
 * Returns the modifier to apply to the screen container. Progress is
 * read only inside graphicsLayer, so gesture frames never recompose
 * the screen. Register this AFTER (inside) any parent back handler so
 * the innermost surface wins the gesture.
 */
@SuppressLint("ModifierFactoryExtensionFunction")
@Composable
fun predictiveBackModifier(enabled: Boolean, onBack: () -> Unit): Modifier {
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            events.collect { event ->
                swipeEdge = event.swipeEdge
                progress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            onBack()
            // Ease the preview transform out while the pop transition
            // runs, so commit does not jump from shrunken to full size.
            scope.launch {
                progress.animateTo(0f, spring(EuristicMotion.DAMPING, 260f))
            }
        } catch (cancelled: CancellationException) {
            scope.launch {
                progress.animateTo(
                    0f,
                    spring(dampingRatio = 0.88f, stiffness = 300f),
                )
            }
        }
    }
    if (reduceMotion) return Modifier
    return Modifier.graphicsLayer {
        val p = progress.value
        if (p > 0f) {
            val direction = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
            translationX = direction * p * size.width * 0.28f
            val scale = 1f - 0.08f * p
            scaleX = scale
            scaleY = scale
            // Opaque: no alpha dimming. Fading the sheet made the
            // parent text read through the child text mid-gesture
            // (double-exposure on Cari/artis back); the sheet now
            // slides/shrinks as a solid card over the parent.
            alpha = 1f
        }
    }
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
