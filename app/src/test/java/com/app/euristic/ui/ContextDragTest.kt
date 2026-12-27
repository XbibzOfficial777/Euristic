package com.app.euristic.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextDragTest {

    @Test fun releaseWithoutSlideKeepsMenuOpen() {
        // Even with a row under the stationary finger.
        assertEquals(
            ContextDragRelease.KEEP_OPEN,
            contextDragRelease(hasHighlight = true, excursionPx = 4f, keepOpenThresholdPx = 60f),
        )
        assertEquals(
            ContextDragRelease.KEEP_OPEN,
            contextDragRelease(hasHighlight = false, excursionPx = 60f, keepOpenThresholdPx = 60f),
        )
    }

    @Test fun releaseAfterSlideRunsOrCancels() {
        assertEquals(
            ContextDragRelease.RUN,
            contextDragRelease(hasHighlight = true, excursionPx = 200f, keepOpenThresholdPx = 60f),
        )
        assertEquals(
            ContextDragRelease.CANCEL,
            contextDragRelease(hasHighlight = false, excursionPx = 200f, keepOpenThresholdPx = 60f),
        )
    }

    @Test fun hitTestPicksSmallestContainingRow() {
        val bounds = mapOf(
            "panel" to Rect(0f, 0f, 800f, 1600f),
            "row_a" to Rect(0f, 100f, 800f, 220f),
            "row_b" to Rect(0f, 220f, 800f, 340f),
            "empty" to Rect.Zero,
        )
        assertEquals("row_a", contextDragHit(bounds, Offset(400f, 150f)))
        assertEquals("row_b", contextDragHit(bounds, Offset(400f, 300f)))
        assertEquals("panel", contextDragHit(bounds, Offset(400f, 900f)))
        assertNull(contextDragHit(bounds, Offset(900f, 150f)))
    }

    @Test fun panelSitsBelowFingerInTopHalfAndAboveInBottomHalf() {
        val window = IntSize(1080, 2400)
        val panel = IntSize(830, 1500)
        val top = contextMenuPanelOffset(
            anchor = Offset(540f, 400f), panel = panel, window = window,
            marginPx = 30, topMarginPx = 90, bottomMarginPx = 90, gapPx = 35,
        )
        // Below the finger, clamped so the panel stays on screen.
        assertEquals(435, top.y)
        assertEquals(125, top.x)
        val bottom = contextMenuPanelOffset(
            anchor = Offset(540f, 2100f), panel = panel, window = window,
            marginPx = 30, topMarginPx = 90, bottomMarginPx = 90, gapPx = 35,
        )
        // Above the finger: 2100 - 35 - 1500.
        assertEquals(565, bottom.y)
    }

    @Test fun panelClampsToSafeMargins() {
        val window = IntSize(1080, 2400)
        val panel = IntSize(830, 1500)
        val corner = contextMenuPanelOffset(
            anchor = Offset(1060f, 2380f), panel = panel, window = window,
            marginPx = 30, topMarginPx = 90, bottomMarginPx = 90, gapPx = 35,
        )
        assertEquals(1080 - 830 - 30, corner.x)
        assertTrue(corner.y >= 90)
        assertTrue(corner.y + panel.height <= 2400 - 90)
        val tallPanel = contextMenuPanelOffset(
            anchor = Offset(540f, 1200f), panel = IntSize(830, 2600), window = window,
            marginPx = 30, topMarginPx = 90, bottomMarginPx = 90, gapPx = 35,
        )
        assertEquals(IntOffset(125, 90), tallPanel)
    }

    @Test fun dragSessionHighlightsRunsAndCancels() {
        val state = ContextMenuDragState()
        var ran = 0
        state.updateTarget("share", enabled = true) { ran++ }
        state.updateBounds("share", Rect(100f, 1000f, 900f, 1120f))
        state.updateTarget("disabled", enabled = false) { ran += 100 }
        state.updateBounds("disabled", Rect(100f, 1120f, 900f, 1240f))

        state.begin(Offset(500f, 500f))
        assertTrue(state.dragging)
        // Stationary finger over a row: highlight not armed yet.
        assertFalse(state.updatePointer(Offset(500f, 1060f), excursionPx = 2f, armExcursionPx = 24f))
        assertNull(state.highlightedKey)
        // Slide onto the row: highlight + change signal for the tick.
        assertTrue(state.updatePointer(Offset(500f, 1060f), excursionPx = 560f, armExcursionPx = 24f))
        assertEquals("share", state.highlightedKey)
        // Same row again: no change, no extra tick.
        assertFalse(state.updatePointer(Offset(520f, 1070f), excursionPx = 570f, armExcursionPx = 24f))
        // Disabled row never highlights.
        assertTrue(state.updatePointer(Offset(500f, 1180f), excursionPx = 680f, armExcursionPx = 24f))
        assertNull(state.highlightedKey)
        // Back to share and release: runs exactly that action.
        state.updatePointer(Offset(500f, 1060f), excursionPx = 560f, armExcursionPx = 24f)
        val release = state.finish(keepOpenThresholdPx = 60f)
        assertTrue(release is ContextMenuDragState.Release.Run)
        (release as ContextMenuDragState.Release.Run).action()
        assertEquals(1, ran)
        assertFalse(state.dragging)
        assertNull(state.highlightedKey)
    }

    @Test fun dragSessionKeepOpenAndCancel() {
        val state = ContextMenuDragState()
        state.updateTarget("share", enabled = true) {}
        state.updateBounds("share", Rect(100f, 1000f, 900f, 1120f))

        // Long press, release without sliding: menu stays for a tap.
        state.begin(Offset(500f, 500f))
        state.updatePointer(Offset(505f, 505f), excursionPx = 7f, armExcursionPx = 24f)
        assertEquals(
            ContextMenuDragState.Release.KeepOpen,
            state.finish(keepOpenThresholdPx = 60f),
        )

        // Slide far away from every row and release: cancel.
        state.begin(Offset(500f, 500f))
        state.updatePointer(Offset(60f, 300f), excursionPx = 480f, armExcursionPx = 24f)
        assertEquals(
            ContextMenuDragState.Release.Cancel,
            state.finish(keepOpenThresholdPx = 60f),
        )

        state.reset()
        assertNull(state.anchor)
        assertFalse(state.dragging)
    }
}
