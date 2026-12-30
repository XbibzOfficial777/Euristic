package com.app.euristic.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Double-tap love flight math (verdict 2026-12-30): pop at the tap
 * point with elastic overshoot, arc into the like button, merge
 * exactly on the button, ring pulse after landing. The flight is
 * ensure-like only; state sync lives in the overlay callback.
 */
class LoveFlightTest {

    private val start = Offset(540f, 900f)
    private val target = Offset(950f, 1650f)

    @Test
    fun `pop starts invisible at tap point and overshoots`() {
        val first = loveFlightPose(0f, start, target)
        assertEquals(0f, first.alpha, 0.001f)
        assertEquals(start.x, first.center.x, 0.001f)
        // Mid-pop scale overshoots past 1 (elastic, not linear zoom).
        val mid = loveFlightPose(LOVE_POP_END * 0.75f, start, target)
        assertTrue("scale=${mid.scale}", mid.scale > 1f)
        assertTrue(mid.alpha > 0.9f)
        assertTrue(mid.burstProgress in 0f..1f)
        assertEquals(0f, mid.ringProgress, 0.001f)
    }

    @Test
    fun `flight leaves tap point and lands exactly on button`() {
        val early = loveFlightPose(LOVE_POP_END + 0.02f, start, target)
        assertTrue(early.center.y > start.y - 20f)
        val landed = loveFlightPose(LOVE_LAND_AT - 0.001f, start, target)
        assertEquals(target.x, landed.center.x, 6f)
        assertEquals(target.y, landed.center.y, 6f)
        // Shrunk to button-icon scale and merged (near invisible).
        assertTrue("scale=${landed.scale}", landed.scale in 0.3f..0.45f)
        assertTrue("alpha=${landed.alpha}", landed.alpha < 0.2f)
    }

    @Test
    fun `flight path arcs off the straight line`() {
        val mid = loveFlightPose(
            (LOVE_POP_END + LOVE_LAND_AT) / 2f, start, target,
        )
        val straightMid = Offset(
            (start.x + target.x) / 2f,
            (start.y + target.y) / 2f,
        )
        val deviation = kotlin.math.hypot(
            mid.center.x - straightMid.x,
            mid.center.y - straightMid.y,
        )
        assertTrue("deviation=$deviation", deviation > 40f)
    }

    @Test
    fun `ring pulses after landing with heart gone`() {
        val ring = loveFlightPose(0.95f, start, target)
        assertEquals(target, ring.center)
        assertEquals(0f, ring.alpha, 0.001f)
        assertTrue(ring.ringProgress in 0.4f..0.7f)
        val done = loveFlightPose(1f, start, target)
        assertEquals(1f, done.ringProgress, 0.001f)
    }

    @Test
    fun `pose is continuous across phase boundaries`() {
        val beforePop = loveFlightPose(LOVE_POP_END - 0.001f, start, target)
        val afterPop = loveFlightPose(LOVE_POP_END + 0.001f, start, target)
        assertEquals(beforePop.center.x, afterPop.center.x, 4f)
        assertEquals(beforePop.center.y, afterPop.center.y, 4f)
        assertEquals(beforePop.scale, afterPop.scale, 0.05f)
    }

    @Test
    fun `easeOutBack endpoints and overshoot`() {
        assertEquals(0f, loveEaseOutBack(0f), 0.001f)
        assertEquals(1f, loveEaseOutBack(1f), 0.001f)
        assertTrue(loveEaseOutBack(0.75f) > 1f)
    }
}
