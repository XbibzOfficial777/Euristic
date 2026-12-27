package com.app.euristic.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
                dampingRatio = 0.92f,
                stiffness = 420f,
                visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1),
            )
            when {
                reduceMotion ->
                    (fadeIn(tween(0)) togetherWith fadeOut(tween(0))).apply {
                        targetContentZIndex = if (isForward) 1f else 0f
                        sizeTransform = SizeTransform(clip = false)
                    }
                isForward ->
                    (slideInHorizontally(slide) { it } + fadeIn(tween(180)) togetherWith
                        slideOutHorizontally(slide) { -it / 4 } + fadeOut(tween(160))).apply {
                        targetContentZIndex = 1f
                        sizeTransform = SizeTransform(clip = false)
                    }
                else ->
                    (slideInHorizontally(slide) { -it / 4 } + fadeIn(tween(160)) togetherWith
                        slideOutHorizontally(slide) { it } + fadeOut(tween(180))).apply {
                        targetContentZIndex = 0f
                        sizeTransform = SizeTransform(clip = false)
                    }
            }
        },
        contentKey = { it },
        label = label,
    ) { state ->
        content(state)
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
        enter = if (reduceMotion) {
            fadeIn(tween(0))
        } else {
            slideInVertically(spring(dampingRatio = 0.92f, stiffness = 380f)) { it } +
                fadeIn(tween(180)) +
                scaleIn(spring(dampingRatio = 0.92f, stiffness = 380f), initialScale = 0.98f)
        },
        exit = if (reduceMotion) {
            fadeOut(tween(0))
        } else {
            slideOutVertically(spring(dampingRatio = 0.94f, stiffness = 420f)) { it } +
                fadeOut(tween(160)) +
                scaleOut(spring(dampingRatio = 0.94f, stiffness = 420f), targetScale = 0.98f)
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
            scope.launch { progress.animateTo(0f, tween(220)) }
        } catch (cancelled: CancellationException) {
            scope.launch {
                progress.animateTo(
                    0f,
                    spring(dampingRatio = 0.85f, stiffness = 380f),
                )
            }
        }
    }
    if (reduceMotion) return Modifier
    return Modifier.graphicsLayer {
        val p = progress.value
        if (p > 0f) {
            val direction = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
            translationX = direction * p * size.width * 0.16f
            val scale = 1f - 0.05f * p
            scaleX = scale
            scaleY = scale
            alpha = 1f - 0.12f * p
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
            kotlinx.coroutines.delay(260)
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
fun androidx.compose.foundation.lazy.LazyItemScope.detailAnimateItem(
    reduceMotion: Boolean,
): Modifier = if (reduceMotion) {
    Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
} else {
    Modifier.animateItem(
        fadeInSpec = tween(180),
        placementSpec = spring(
            dampingRatio = 0.92f,
            stiffness = 420f,
            visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1),
        ),
        fadeOutSpec = tween(160),
    )
}
