package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Now Playing artwork swipe math (verdict 2026-12-28): neighbour
 * preview selection, visual cap/rubber-band and crossfade progress.
 * Axis arbitration + release thresholds are pinned by
 * MiniPlayerGestureTest (shared helpers). Px at density 3:
 * threshold 72dp = 216, soft 96dp = 288, hard 168dp = 504.
 */
class NowPlayingSwipeTest {

    @Test
    fun `neighbour preview follows queue order`() {
        assertEquals(3, npSwipeNeighbourIndex(2, 5, repeatAll = false, shuffle = false, next = true))
        assertEquals(1, npSwipeNeighbourIndex(2, 5, repeatAll = false, shuffle = false, next = false))
    }

    @Test
    fun `no preview at queue ends without repeat all`() {
        assertNull(npSwipeNeighbourIndex(4, 5, repeatAll = false, shuffle = false, next = true))
        assertNull(npSwipeNeighbourIndex(0, 5, repeatAll = false, shuffle = false, next = false))
    }

    @Test
    fun `repeat all wraps preview both ways`() {
        assertEquals(0, npSwipeNeighbourIndex(4, 5, repeatAll = true, shuffle = false, next = true))
        assertEquals(4, npSwipeNeighbourIndex(0, 5, repeatAll = true, shuffle = false, next = false))
    }

    @Test
    fun `shuffle and single song never preview a guessed neighbour`() {
        assertNull(npSwipeNeighbourIndex(2, 5, repeatAll = true, shuffle = true, next = true))
        assertNull(npSwipeNeighbourIndex(2, 5, repeatAll = true, shuffle = true, next = false))
        assertNull(npSwipeNeighbourIndex(0, 1, repeatAll = true, shuffle = false, next = true))
        assertNull(npSwipeNeighbourIndex(-1, 5, repeatAll = true, shuffle = false, next = true))
    }

    @Test
    fun `previous commit only when a previous track exists`() {
        assertTrue(npSwipeCanPrevious(1, 5, repeatAll = false))
        assertFalse(npSwipeCanPrevious(0, 5, repeatAll = false))
        assertTrue(npSwipeCanPrevious(0, 5, repeatAll = true))
        assertFalse(npSwipeCanPrevious(0, 1, repeatAll = true))
    }

    @Test
    fun `visual follows finger then soft caps`() {
        assertEquals(-150f, npSwipeVisualPx(-150f, true, 288f, 504f), 0.001f)
        assertEquals(150f, npSwipeVisualPx(150f, true, 288f, 504f), 0.001f)
        assertEquals(-504f, npSwipeVisualPx(-4000f, true, 288f, 504f), 0.001f)
        assertEquals(504f, npSwipeVisualPx(4000f, true, 288f, 504f), 0.001f)
    }

    @Test
    fun `no previous track rubber bands rightward drag`() {
        val resisted = npSwipeVisualPx(300f, canPrevious = false, 288f, 504f)
        assertTrue(resisted < 300f * 0.4f)
        // Leftward (next/autoplay) is never rubber-banded, only
        // soft-clamped past the soft limit like any drag.
        assertEquals(-291.6f, npSwipeVisualPx(-300f, false, 288f, 504f), 0.001f)
    }

    @Test
    fun `progress completes at threshold and caps`() {
        assertEquals(0f, npSwipeProgress(0f, 216f), 0.001f)
        assertEquals(0.5f, npSwipeProgress(-108f, 216f), 0.001f)
        assertEquals(1f, npSwipeProgress(-216f, 216f), 0.001f)
        assertEquals(1f, npSwipeProgress(504f, 216f), 0.001f)
        assertEquals(0f, npSwipeProgress(100f, 0f), 0.001f)
    }
}
