package com.app.euristic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * iOS-style long-press-drag context menus ("tekan lama lalu digeser"):
 * press and hold a song/playlist, the menu appears next to the finger
 * while it is still down, sliding the finger over a row highlights it
 * (haptic tick per row), releasing on a row runs it, releasing outside
 * cancels, and releasing without sliding leaves the menu open for a
 * normal tap.
 *
 * Mechanism: the menu is an in-window overlay (NOT a Dialog — a second
 * window would steal/cancel the ongoing touch stream), and the source
 * item keeps owning the pointer for the whole gesture, forwarding the
 * finger position (window coordinates) into [ContextMenuDragState].
 * Menu rows register their window bounds + action as drag targets;
 * highlight is a single state read in draw/layer phase only, so moving
 * the finger never recomposes the menu and adds no blur pass.
 */
class ContextMenuDragState {
    /** Window position of the long press; null = menu opened by tap. */
    var anchor by mutableStateOf<Offset?>(null)
        private set

    /** True while the finger that opened the menu is still down. */
    var dragging by mutableStateOf(false)
        private set

    /** Key (testTag) of the row currently under the finger, if any. */
    var highlightedKey by mutableStateOf<String?>(null)
        private set

    /** Set by the open menu so a drag-cancel can animate it closed. */
    var onCancelRequest: (() -> Unit)? = null

    private class DragTarget(
        var bounds: Rect = Rect.Zero,
        var enabled: Boolean = true,
        var action: () -> Unit = {},
    )

    private val targets = mutableMapOf<String, DragTarget>()
    private var maxExcursionPx = 0f

    fun updateTarget(key: String, enabled: Boolean, action: () -> Unit) {
        val target = targets.getOrPut(key) { DragTarget() }
        target.enabled = enabled
        target.action = action
    }

    fun updateBounds(key: String, bounds: Rect) {
        targets.getOrPut(key) { DragTarget() }.bounds = bounds
    }

    fun unregister(key: String) {
        targets.remove(key)
        if (highlightedKey == key) highlightedKey = null
    }

    fun begin(anchor: Offset) {
        this.anchor = anchor
        dragging = true
        highlightedKey = null
        maxExcursionPx = 0f
    }

    /**
     * Finger went down ON an already-open (tap-opened) menu panel and
     * starts sliding over its rows — verdict HP 2026-12-28: "option nya
     * bisa mengikuti jari yang digeser, dan dimana jarinya itu berhenti
     * di contoh View Artist itu ya membuka view artist". Same selection
     * session as [begin] but the anchor stays null so the panel does
     * not jump/reposition under the finger.
     */
    fun beginPanelSelection() {
        dragging = true
        highlightedKey = null
        maxExcursionPx = 0f
    }

    /**
     * Forward the finger position. Highlight only arms once the finger
     * has actually slid ([armExcursionPx]), so the row that happens to
     * sit under the stationary finger never lights up. Returns true when
     * the highlighted row changed (caller fires the haptic tick).
     */
    fun updatePointer(windowPos: Offset, excursionPx: Float, armExcursionPx: Float): Boolean {
        if (excursionPx > maxExcursionPx) maxExcursionPx = excursionPx
        val hit = if (maxExcursionPx > armExcursionPx) {
            contextDragHit(
                targets.filterValues { it.enabled }.mapValues { it.value.bounds },
                windowPos,
            )
        } else {
            null
        }
        val changed = hit != highlightedKey
        highlightedKey = hit
        return changed
    }

    sealed interface Release {
        data class Run(val action: () -> Unit) : Release
        data object KeepOpen : Release
        data object Cancel : Release
    }

    /** Finger lifted: decide run / keep-open / cancel (see pure helper). */
    fun finish(keepOpenThresholdPx: Float): Release {
        dragging = false
        val key = highlightedKey
        highlightedKey = null
        return when (contextDragRelease(key != null, maxExcursionPx, keepOpenThresholdPx)) {
            ContextDragRelease.RUN -> {
                val action = key?.let { targets[it]?.action }
                if (action != null) Release.Run(action) else Release.KeepOpen
            }
            ContextDragRelease.KEEP_OPEN -> Release.KeepOpen
            ContextDragRelease.CANCEL -> Release.Cancel
        }
    }

    /** System cancelled the touch: keep the menu, drop the drag. */
    fun cancelDrag() {
        dragging = false
        highlightedKey = null
    }

    /** Menu left composition: forget anchor/drag so the next open is clean. */
    fun reset() {
        anchor = null
        dragging = false
        highlightedKey = null
        onCancelRequest = null
        maxExcursionPx = 0f
    }
}

val LocalContextDrag = compositionLocalOf<ContextMenuDragState?> { null }

enum class ContextDragRelease { RUN, KEEP_OPEN, CANCEL }

/**
 * Release decision: no real slide = menu stays open for a tap (even if a
 * row sits under the finger); slid onto a row = run it; slid elsewhere
 * = cancel.
 */
internal fun contextDragRelease(
    hasHighlight: Boolean,
    excursionPx: Float,
    keepOpenThresholdPx: Float,
): ContextDragRelease = when {
    excursionPx <= keepOpenThresholdPx -> ContextDragRelease.KEEP_OPEN
    hasHighlight -> ContextDragRelease.RUN
    else -> ContextDragRelease.CANCEL
}

/** Smallest registered bounds containing [point] wins (nested rows). */
internal fun contextDragHit(bounds: Map<String, Rect>, point: Offset): String? =
    bounds.entries
        .filter { it.value != Rect.Zero && it.value.contains(point) }
        .minByOrNull { it.value.width * it.value.height }
        ?.key

/**
 * Panel placement next to the finger: horizontally centred on the touch
 * (clamped to the window), below the finger in the top half and above
 * it in the bottom half, always inside the safe margins. The panel does
 * not chase the finger afterwards — it appears at the touch point and
 * stays put while the finger slides into it.
 */
internal fun contextMenuPanelOffset(
    anchor: Offset,
    panel: IntSize,
    window: IntSize,
    marginPx: Int,
    topMarginPx: Int,
    bottomMarginPx: Int,
    gapPx: Int,
): IntOffset {
    val maxX = (window.width - panel.width - marginPx).coerceAtLeast(marginPx)
    val x = (anchor.x - panel.width / 2f).roundToInt().coerceIn(marginPx, maxX)
    val preferredY = if (anchor.y < window.height / 2f) {
        anchor.y + gapPx
    } else {
        anchor.y - gapPx - panel.height
    }
    val maxY = (window.height - panel.height - bottomMarginPx).coerceAtLeast(topMarginPx)
    val y = preferredY.roundToInt().coerceIn(topMarginPx, maxY)
    return IntOffset(x, y)
}

/**
 * Source side: tap = [onClick], long-press = [onOpenMenu] plus the
 * drag session above. Replaces combinedClickable/glassTap on items that
 * own a context menu. Scroll/pager takeover before the long press
 * cancels cleanly (moves are not consumed until the menu is open, then
 * they are, so the list cannot scroll under the open menu). TalkBack
 * gets onClick + onLongClick semantics (long-press opens the menu in
 * tap mode); keyboard gets focus + Enter/Space, Menu key opens it.
 */
@Composable
fun Modifier.longPressDragMenu(
    longClickLabel: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onOpenMenu: () -> Unit,
): Modifier {
    val state = LocalContextDrag.current
    val haptics = LocalHapticFeedback.current
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnOpenMenu by rememberUpdatedState(onOpenMenu)
    var itemWindowPos by remember { mutableStateOf(Offset.Zero) }

    var result = this
        .onGloballyPositioned { itemWindowPos = it.positionInWindow() }
        .semantics {
            role = Role.Button
            onClick {
                if (!enabled) false else {
                    currentOnClick()
                    true
                }
            }
            onLongClick(label = longClickLabel) {
                if (!enabled) false else {
                    currentOnOpenMenu()
                    true
                }
            }
        }
        .focusable(enabled = enabled)
        .onKeyEvent { event ->
            when {
                !enabled -> false
                event.type != KeyEventType.KeyUp -> event.key == Key.Spacebar
                event.key == Key.Enter || event.key == Key.NumPadEnter ||
                    event.key == Key.Spacebar || event.key == Key.DirectionCenter -> {
                    currentOnClick()
                    true
                }
                event.key == Key.Menu -> {
                    currentOnOpenMenu()
                    true
                }
                else -> false
            }
        }
    if (!enabled) return result
    result = result.pointerInput(state) {
        val cancelPx = maxOf(viewConfiguration.touchSlop * 3f, 44.dp.toPx())
        val keepOpenPx = 24.dp.toPx()
        awaitPointerEventScope {
            while (true) {
                val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
                val id: PointerId = down.id
                val downPos = down.position
                var lastPos = downPos
                var maxExcursion = 0f
                var scrollTookOver = false
                var upPos: Offset? = null
                var cancelled = false

                // Phase 1: race the long-press timeout against up/scroll.
                // Nothing is consumed here, so an ancestor scrollable or
                // pager can still take the gesture over.
                val timedOut = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (upPos == null && !scrollTookOver && !cancelled) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == id } ?: continue
                        lastPos = change.position
                        maxExcursion = maxOf(maxExcursion, (change.position - downPos).getDistance())
                        when {
                            false /* no cancel flag in this Compose version; release path handles it */ -> cancelled = true
                            !change.pressed -> upPos = change.position
                            event.changes.any { it.pressed && it.id != id } -> cancelled = true
                            else -> {
                                // Final pass of the same event: consumption
                                // by a scrollable ancestor means it won.
                                val finalChange = awaitPointerEvent(PointerEventPass.Final)
                                    .changes.firstOrNull { it.id == id }
                                if (finalChange != null && finalChange.isConsumed &&
                                    maxExcursion > viewConfiguration.touchSlop
                                ) {
                                    scrollTookOver = true
                                }
                            }
                        }
                    }
                    true
                } == null

                if (!timedOut) {
                    // Tap (or scroll/cancel, which fire nothing). Same
                    // accuracy contract as glassTap: small drag still
                    // taps, release outside never does.
                    val up = upPos
                    if (up != null && !cancelled && !scrollTookOver &&
                        maxExcursion <= cancelPx
                    ) {
                        val margin = 8.dp.toPx()
                        val inside = up.x in -margin..(size.width + margin) &&
                            up.y in -margin..(size.height + margin)
                        if (inside) currentOnClick()
                    }
                    continue
                }

                if (maxExcursion > viewConfiguration.touchSlop * 1.5f) {
                    // Held after a real drag that no scrollable claimed:
                    // not a long press. Wait for release, tap rules apply.
                    var released: Offset? = null
                    while (released == null) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == id } ?: continue
                        maxExcursion = maxOf(
                            maxExcursion,
                            (change.position - downPos).getDistance(),
                        )
                        if (!change.pressed) released = change.position
                    }
                    if (maxExcursion <= cancelPx) {
                        val margin = 8.dp.toPx()
                        val inside = released.x in -margin..(size.width + margin) &&
                            released.y in -margin..(size.height + margin)
                        if (inside) currentOnClick()
                    }
                    continue
                }

                // Phase 2: long press fired. Open the menu at the finger
                // and keep owning the pointer; moves are consumed from
                // here so the list/pager cannot scroll under the menu.
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                state?.begin(itemWindowPos + lastPos)
                currentOnOpenMenu()
                var released = false
                while (!released) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == id } ?: continue
                    lastPos = change.position
                    val excursion = (change.position - downPos).getDistance()
                    maxExcursion = maxOf(maxExcursion, excursion)
                    if (change.pressed) {
                        change.consume()
                        val changed = state?.updatePointer(
                            windowPos = itemWindowPos + change.position,
                            excursionPx = excursion,
                            armExcursionPx = viewConfiguration.touchSlop,
                        ) ?: false
                        if (changed && state.highlightedKey != null) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    } else {
                        released = true
                        change.consume()
                        if (false /* no cancel flag in this Compose version; release path handles it */ || state == null) {
                            state?.cancelDrag()
                        } else {
                            when (val release = state.finish(keepOpenPx)) {
                                is ContextMenuDragState.Release.Run -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                    release.action()
                                }
                                ContextMenuDragState.Release.KeepOpen -> Unit
                                ContextMenuDragState.Release.Cancel ->
                                    state.onCancelRequest?.invoke() ?: state.reset()
                            }
                        }
                    }
                }
            }
        }
    }
    return result
}

/**
 * Menu-row side: register this row's window bounds + [action] as a drag
 * target under [key] (its testTag) and paint the highlight. The
 * highlight state is read only in draw/layer phase — a bright glass
 * wash plus a slight scale, no recomposition, no extra blur. The row's
 * normal tap handling stays untouched for tap-opened menus/TalkBack.
 */
@Composable
fun Modifier.contextDragTarget(
    key: String,
    enabled: Boolean = true,
    action: () -> Unit,
): Modifier {
    val state = LocalContextDrag.current ?: return this
    val reduceMotion = LocalReduceMotion.current
    val currentAction by rememberUpdatedState(action)
    SideEffect { state.updateTarget(key, enabled) { currentAction() } }
    DisposableEffect(state, key) {
        onDispose { state.unregister(key) }
    }
    return this
        .onGloballyPositioned { state.updateBounds(key, it.boundsInWindow()) }
        .graphicsLayer {
            val highlighted = state.highlightedKey == key
            val scale = if (highlighted && !reduceMotion) 1.015f else 1f
            scaleX = scale
            scaleY = scale
        }
        .drawBehind {
            if (state.highlightedKey == key) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.20f),
                    cornerRadius = CornerRadius(14.dp.toPx()),
                )
            }
        }
}

/**
 * Panel side of the drag-select gesture for tap-opened menus: press on
 * the panel, slide over rows (highlight follows the finger, haptic per
 * row), release on a row runs it, release outside the rows cancels the
 * selection but keeps the menu open. A plain tap (no slide) is left
 * completely untouched so row taps/TalkBack keep working: nothing is
 * consumed until the finger has slid past touch slop, then moves+up
 * are consumed in the Initial pass so the row under the finger cannot
 * also fire its tap. When the menu was opened by long-press-drag the
 * source item already owns the pointer ([ContextMenuDragState.dragging])
 * and this handler stands down to avoid a double finish.
 */
@Composable
fun Modifier.contextMenuDragSelect(): Modifier {
    val state = LocalContextDrag.current ?: return this
    val haptics = LocalHapticFeedback.current
    var panelWindowPos by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { panelWindowPos = it.positionInWindow() }
        .pointerInput(state) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial)
                        .changes.firstOrNull { it.pressed && !it.previousPressed }
                        ?: continue
                    if (state.dragging) continue // source item owns it
                    val id = down.id
                    val downPos = down.position
                    var slid = false
                    var released = false
                    while (!released) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == id }
                            ?: continue
                        val excursion = (change.position - downPos).getDistance()
                        if (!slid && excursion > viewConfiguration.touchSlop) {
                            slid = true
                            state.beginPanelSelection()
                        }
                        if (change.pressed) {
                            if (slid) {
                                change.consume()
                                val changed = state.updatePointer(
                                    windowPos = panelWindowPos + change.position,
                                    excursionPx = excursion,
                                    armExcursionPx = viewConfiguration.touchSlop,
                                )
                                if (changed && state.highlightedKey != null) {
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.SegmentTick,
                                    )
                                }
                            }
                        } else {
                            released = true
                            if (slid) {
                                change.consume()
                                // Quick tap with finger drift: the
                                // excursion crossed touch slop only
                                // on the UP event itself, so no move
                                // ever registered a highlight and
                                // finish() cancelled -- while this
                                // consume also killed the row's own
                                // tap. Dead button (HP verdict
                                // 2026-12-31, Masukkan ke playlist /
                                // Pustaka). Hit-test the release
                                // point first so the row under the
                                // finger runs.
                                state.updatePointer(
                                    windowPos = panelWindowPos + change.position,
                                    excursionPx = excursion,
                                    armExcursionPx = 0f,
                                )
                                when (val release = state.finish(0f)) {
                                    is ContextMenuDragState.Release.Run -> {
                                        haptics.performHapticFeedback(
                                            HapticFeedbackType.Confirm,
                                        )
                                        release.action()
                                    }
                                    // Released off-row: selection cancels,
                                    // menu stays open for a normal tap.
                                    else -> state.cancelDrag()
                                }
                            }
                        }
                    }
                }
            }
        }
}

/**
 * In-window overlay shell for the context menus (replaces Dialog so the
 * long-press-drag touch stream survives): dim scrim that follows the
 * panel fade, tap-outside + Back to dismiss, panel placed next to the
 * long-press anchor when there is one and right-centred (the existing
 * look) when the menu was opened by tap. [content] receives the panel
 * placement modifier; panel size is measured once for the placement.
 */
@Composable
fun ContextMenuOverlay(
    onDismissRequest: () -> Unit,
    scrimAlpha: () -> Float,
    // Only the Favorit kamu long-press preview uses the fully
    // blurred/dimmed background (user correction 2026-12-28).
    strongScrim: Boolean = false,
    // Now Playing titik-tiga menu: panel anchors under the top-right
    // header button instead of right-centred, so its scale+fade can
    // grow out of (and shrink back into) that button's point.
    anchorTopRight: Boolean = false,
    // Reference menu (Auvalys screenshot 2027-01-01): the whole
    // background is heavily blurred artwork colour, panel is dark
    // translucent glass over it. ONE static full-screen backdrop
    // blur while the menu is open (content behind is paused by
    // the overlay; HWUI caches the layer), and the panels drop
    // their own backdrop passes (cheapPanelGlass tint-only), so
    // total blur passes go down, not up.
    backdrop: com.kyant.backdrop.Backdrop? = null,
    content: @Composable BoxScope.(Modifier) -> Unit,
) {
    val state = LocalContextDrag.current
    val density = LocalDensity.current
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    BackHandler { currentOnDismiss() }
    SideEffect { state?.onCancelRequest = { currentOnDismiss() } }
    DisposableEffect(state) {
        onDispose { state?.reset() }
    }
    var windowSize by remember { mutableStateOf(IntSize.Zero) }
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    val anchor = state?.anchor
    val statusTop = WindowInsets.statusBars.getTop(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { windowSize = it }
            .semantics { dialog() },
    ) {
        // Lightweight tier-gated overlay background:
        // FULL uses a single capped 16dp static backdrop blur; LOW/MEDIUM
        // skip the full-screen GPU blur pass completely and use a crisp
        // frosted dark scrim so menus open smoothly with zero jank.
        val tier = DeviceTierDetector.tier(LocalContext.current)
        val useBackdropBlur = backdrop != null && tier == DeviceTier.FULL
        if (useBackdropBlur) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { alpha = scrimAlpha() }
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = RectangleShape,
                        tint = Color.Black.copy(alpha = 0.48f),
                        chromatic = false,
                        refract = false,
                        blurDpOverride = 24f,
                    )
                    .clickable(
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = null,
                    ) { currentOnDismiss() },
            )
        } else {
            Box(
                Modifier.fillMaxSize()
                    .drawBehind {
                        drawRect(
                            NocturnalSurfaceLowest.copy(
                                alpha = (if (strongScrim) 0.84f else 0.78f) *
                                    scrimAlpha(),
                            ),
                        )
                    }
                    .clickable(
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = null,
                    ) { currentOnDismiss() },
            )
        }
        val placement = if (anchor != null) {
            Modifier.align(Alignment.TopStart)
                .offset {
                    with(density) {
                        contextMenuPanelOffset(
                            anchor = anchor,
                            panel = panelSize,
                            window = windowSize,
                            marginPx = 12.dp.roundToPx(),
                            topMarginPx = statusTop + 12.dp.roundToPx(),
                            // Reserve mini-player + navbar chrome so the panel
                            // never slides under them (2026-12-29).
                            bottomMarginPx = navBottom + 148.dp.roundToPx(),
                            gapPx = 14.dp.roundToPx(),
                        )
                    }
                }
                .onSizeChanged { panelSize = it }
        } else if (anchorTopRight) {
            // Below the NP header row (status bar + header), right
            // edge near the actions capsule; clamped so a tall panel
            // on a short screen shifts up instead of overflowing.
            Modifier.align(Alignment.TopEnd)
                .offset {
                    with(density) {
                        val wantedTop = statusTop + 64.dp.roundToPx()
                        val maxTop = if (panelSize.height == 0 ||
                            windowSize.height == 0
                        ) {
                            wantedTop
                        } else {
                            windowSize.height - panelSize.height -
                                navBottom - 12.dp.roundToPx()
                        }
                        IntOffset(
                            x = -12.dp.roundToPx(),
                            y = wantedTop.coerceAtMost(maxTop)
                                .coerceAtLeast(statusTop + 8.dp.roundToPx()),
                        )
                    }
                }
                .onSizeChanged { panelSize = it }
        } else {
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)
        }
        content(placement)
    }
}

/**
 * Menu header/panel order by touch point (reference 2026-12-29):
 * item low on screen -> panel above it, header card below the panel;
 * item high -> header first, panel below.
 */
@Composable
fun MenuHeaderPanel(
    aboveAnchor: Boolean,
    header: @Composable () -> Unit,
    panel: @Composable () -> Unit,
) {
    if (aboveAnchor) {
        panel()
        androidx.compose.foundation.layout.Spacer(
            Modifier.height(12.dp),
        )
        header()
    } else {
        header()
        androidx.compose.foundation.layout.Spacer(
            Modifier.height(12.dp),
        )
        panel()
    }
}

/** True when the long-press anchor sits in the lower half. */
@Composable
fun menuAboveAnchor(): Boolean {
    val anchor = LocalContextDrag.current?.anchor ?: return false
    val height = androidx.compose.ui.platform.LocalWindowInfo.current
        .containerSize.height.toFloat()
    return height > 0f && anchor.y > height / 2f
}
