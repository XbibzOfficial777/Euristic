package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Now Playing artwork swipe math (verdict 2026-12-28, kaku fix):
 * neighbour preview selection, 1:1 visual mapping from the first
 * pixel, eased blend, release spring target/velocity. Release
 * thresholds are pinned by MiniPlayerGestureTest (shared helper).
 * Px at density 3: threshold 72dp = 216, soft 132dp = 396,
 * hard 180dp = 540.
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
    fun `visual is one to one from the first pixel past threshold`() {
        // No dead zone: even a 1px move is a 1px artwork move, and
        // 1:1 holds through the commit threshold (216) to the soft
        // limit (396) -- the finger and artwork never diverge while
        // the blend is still completing.
        assertEquals(-1f, npSwipeVisualPx(-1f, true, 396f, 540f), 0.001f)
        assertEquals(3f, npSwipeVisualPx(3f, true, 396f, 540f), 0.001f)
        assertEquals(-216f, npSwipeVisualPx(-216f, true, 396f, 540f), 0.001f)
        assertEquals(-396f, npSwipeVisualPx(-396f, true, 396f, 540f), 0.001f)
        // Resisting beyond soft, hard-capped.
        assertEquals(-427.2f, npSwipeVisualPx(-500f, true, 396f, 540f), 0.001f)
        assertEquals(-540f, npSwipeVisualPx(-4000f, true, 396f, 540f), 0.001f)
        assertEquals(540f, npSwipeVisualPx(4000f, true, 396f, 540f), 0.001f)
    }

    @Test
    fun `no previous track starts one to one then rubber bands`() {
        // First quarter of soft (99px) is still 1:1: resistance must
        // not swallow the first touch.
        assertEquals(50f, npSwipeVisualPx(50f, false, 396f, 540f), 0.001f)
        assertEquals(99f, npSwipeVisualPx(99f, false, 396f, 540f), 0.001f)
        val resisted = npSwipeVisualPx(300f, canPrevious = false, 396f, 540f)
        assertEquals(99f + 201f * 0.35f, resisted, 0.001f)
        // Leftward (next/autoplay) is never rubber-banded.
        assertEquals(-300f, npSwipeVisualPx(-300f, false, 396f, 540f), 0.001f)
    }

    @Test
    fun `progress completes at threshold and caps`() {
        assertEquals(0f, npSwipeProgress(0f, 216f), 0.001f)
        assertEquals(0.5f, npSwipeProgress(-108f, 216f), 0.001f)
        assertEquals(1f, npSwipeProgress(-216f, 216f), 0.001f)
        assertEquals(1f, npSwipeProgress(540f, 216f), 0.001f)
        assertEquals(0f, npSwipeProgress(100f, 0f), 0.001f)
    }

    @Test
    fun `blend eases endpoints and stays monotonic`() {
        assertEquals(0f, npSwipeBlend(0f), 0.001f)
        assertEquals(0.5f, npSwipeBlend(0.5f), 0.001f)
        assertEquals(1f, npSwipeBlend(1f), 0.001f)
        assertEquals(1f, npSwipeBlend(2f), 0.001f)
        // Gentle at first touch, no kink at settle.
        assertTrue(npSwipeBlend(0.1f) < 0.1f)
        assertTrue(npSwipeBlend(0.9f) > 0.9f)
        var previous = 0f
        for (step in 1..20) {
            val blend = npSwipeBlend(step / 20f)
            assertTrue(blend > previous)
            previous = blend
        }
    }

    @Test
    fun `release target springs to threshold only for previewed commit`() {
        // Commit with preview: settle at progress 1 under handoff.
        assertEquals(
            -216f,
            npSwipeReleaseTargetPx(true, hasPreview = true, -1, 216f),
            0.001f,
        )
        assertEquals(
            216f,
            npSwipeReleaseTargetPx(true, hasPreview = true, 1, 216f),
            0.001f,
        )
        // Commit without preview (shuffle/autoplay): spring home
        // under the ordinary crossfade.
        assertEquals(
            0f,
            npSwipeReleaseTargetPx(true, hasPreview = false, -1, 216f),
            0.001f,
        )
        // Cancel always springs home.
        assertEquals(
            0f,
            npSwipeReleaseTargetPx(false, hasPreview = true, -1, 216f),
            0.001f,
        )
    }

    @Test
    fun `spring velocity is visual velocity capped`() {
        // In the 1:1 zone the spring inherits finger velocity whole:
        // no velocity discontinuity at release.
        assertEquals(1f, npSwipeVisualDerivative(-100f, true, 396f, 540f), 0.001f)
        assertEquals(
            -2100f,
            npSwipeSpringVelocityPxPerSec(-2100f, 1f),
            0.001f,
        )
        // Past soft the artwork moves at 0.3x finger speed.
        assertEquals(0.3f, npSwipeVisualDerivative(-500f, true, 396f, 540f), 0.001f)
        assertEquals(
            -630f,
            npSwipeSpringVelocityPxPerSec(-2100f, 0.3f),
            0.001f,
        )
        // Rubber-band zone and hard cap.
        assertEquals(0.35f, npSwipeVisualDerivative(300f, false, 396f, 540f), 0.001f)
        assertEquals(1f, npSwipeVisualDerivative(50f, false, 396f, 540f), 0.001f)
        assertEquals(0f, npSwipeVisualDerivative(-4000f, true, 396f, 540f), 0.001f)
        // Violent flings are capped, sign preserved.
        assertEquals(9000f, npSwipeSpringVelocityPxPerSec(50_000f, 1f), 0.001f)
        assertEquals(-9000f, npSwipeSpringVelocityPxPerSec(-50_000f, 1f), 0.001f)
    }
}
