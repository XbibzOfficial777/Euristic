package com.app.euristic.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for mini-player gesture arbitration (verdict HP
 * 2026-12-28: button taps also opened Now Playing; swipes dragged the
 * card unbounded off-screen). Tap ownership is structural (open tap is
 * a sibling of the buttons, not their ancestor) and needs a device;
 * the axis/clamp/release math is pinned here. Px values use density 3,
 * matching the constants in MiniPlayer. Verdict 2026-12-28 13:41:
 * the capsule container + buttons stay anchored -- the visual offset
 * below is the CONTENT's (artwork/title/artist) inside the clipped
 * capsule, capped at 56dp horizontal / 30dp up, then it snaps back.
 */
class MiniPlayerGestureTest {

    private val slop = 24f
    private val maxX = 168f // 56dp content cap
    private val maxUp = 90f // 30dp content lift cap
    private val maxDown = 18f // 6dp
    private val openPx = 168f
    private val trackPx = 168f
    private val fling = 2100f
    private val minFlingTravel = 72f

    private fun release(
        axis: MiniDragAxis,
        total: Offset,
        velocity: Offset = Offset.Zero,
    ) = miniDragReleaseAction(
        axis, total, velocity, openPx, trackPx, fling, minFlingTravel,
    )

    @Test
    fun `tap-sized movement locks no axis`() {
        assertEquals(MiniDragAxis.NONE, miniDragAxis(Offset.Zero, slop))
        assertEquals(MiniDragAxis.NONE, miniDragAxis(Offset(10f, -12f), slop))
        assertEquals(MiniDragAxis.NONE, miniDragAxis(Offset(-20f, 4f), slop))
    }

    @Test
    fun `dominant axis locks, diagonal does not`() {
        assertEquals(
            MiniDragAxis.HORIZONTAL,
            miniDragAxis(Offset(-90f, 30f), slop),
        )
        assertEquals(
            MiniDragAxis.VERTICAL,
            miniDragAxis(Offset(30f, -90f), slop),
        )
        // 45-degree drag: neither axis dominates, card must not move.
        assertEquals(MiniDragAxis.NONE, miniDragAxis(Offset(90f, -90f), slop))
        assertEquals(MiniDragAxis.NONE, miniDragAxis(Offset(-80f, -70f), slop))
    }

    @Test
    fun `horizontal visual follows finger then soft-clamps`() {
        val small = miniDragVisualOffset(
            Offset(-90f, 40f), MiniDragAxis.HORIZONTAL, maxX, maxUp, maxDown,
        )
        // 1:1 while inside the soft limit, y pinned to the locked axis.
        assertEquals(-90f, small.x, 0.001f)
        assertEquals(0f, small.y, 0.001f)

        val huge = miniDragVisualOffset(
            Offset(-4000f, 0f), MiniDragAxis.HORIZONTAL, maxX, maxUp, maxDown,
        )
        assertEquals(-maxX, huge.x, 0.001f)

        val hugeRight = miniDragVisualOffset(
            Offset(4000f, 0f), MiniDragAxis.HORIZONTAL, maxX, maxUp, maxDown,
        )
        assertEquals(maxX, hugeRight.x, 0.001f)
    }

    @Test
    fun `vertical visual follows up clamped, down only nudges`() {
        val up = miniDragVisualOffset(
            Offset(50f, -45f), MiniDragAxis.VERTICAL, maxX, maxUp, maxDown,
        )
        assertEquals(0f, up.x, 0.001f)
        assertEquals(-45f, up.y, 0.001f)

        val farUp = miniDragVisualOffset(
            Offset(0f, -5000f), MiniDragAxis.VERTICAL, maxX, maxUp, maxDown,
        )
        assertEquals(-maxUp, farUp.y, 0.001f)

        val down = miniDragVisualOffset(
            Offset(0f, 5000f), MiniDragAxis.VERTICAL, maxX, maxUp, maxDown,
        )
        assertEquals(maxDown, down.y, 0.001f)
    }

    @Test
    fun `no axis means no visual offset and no release action`() {
        assertEquals(
            Offset.Zero,
            miniDragVisualOffset(
                Offset(300f, -300f), MiniDragAxis.NONE, maxX, maxUp, maxDown,
            ),
        )
        assertEquals(
            MiniDragAction.NONE,
            release(MiniDragAxis.NONE, Offset(-500f, -500f)),
        )
    }

    @Test
    fun `release thresholds open next previous`() {
        assertEquals(
            MiniDragAction.OPEN,
            release(MiniDragAxis.VERTICAL, Offset(0f, -openPx)),
        )
        assertEquals(
            MiniDragAction.NONE,
            release(MiniDragAxis.VERTICAL, Offset(0f, -openPx + 1f)),
        )
        assertEquals(
            MiniDragAction.NEXT,
            release(MiniDragAxis.HORIZONTAL, Offset(-trackPx, 0f)),
        )
        assertEquals(
            MiniDragAction.PREVIOUS,
            release(MiniDragAxis.HORIZONTAL, Offset(trackPx, 0f)),
        )
        assertEquals(
            MiniDragAction.NONE,
            release(MiniDragAxis.HORIZONTAL, Offset(-trackPx + 1f, 0f)),
        )
        // Dragging down never opens, however far.
        assertEquals(
            MiniDragAction.NONE,
            release(MiniDragAxis.VERTICAL, Offset(0f, 600f)),
        )
    }

    @Test
    fun `same-direction fling triggers, opposite or tiny travel does not`() {
        assertEquals(
            MiniDragAction.NEXT,
            release(
                MiniDragAxis.HORIZONTAL,
                Offset(-minFlingTravel, 0f),
                Offset(-fling, 0f),
            ),
        )
        assertEquals(
            MiniDragAction.OPEN,
            release(
                MiniDragAxis.VERTICAL,
                Offset(0f, -minFlingTravel),
                Offset(0f, -fling),
            ),
        )
        // Fling back toward rest cancels the short drag.
        assertEquals(
            MiniDragAction.NONE,
            release(
                MiniDragAxis.HORIZONTAL,
                Offset(-minFlingTravel, 0f),
                Offset(fling, 0f),
            ),
        )
        // Fast but barely travelled: still a tap, not a swipe.
        assertEquals(
            MiniDragAction.NONE,
            release(
                MiniDragAxis.HORIZONTAL,
                Offset(-10f, 0f),
                Offset(-fling * 2f, 0f),
            ),
        )
    }

    @Test
    fun `soft clamp is monotonic and bounded`() {
        var previous = 0f
        for (travel in listOf(0f, 50f, 144f, 200f, 400f, 1000f, 10000f)) {
            val visual = miniDragSoftClamp(travel, 144f, 216f)
            assertTrue(visual >= previous)
            assertTrue(visual <= 216f)
            previous = visual
        }
        assertEquals(
            miniDragSoftClamp(300f, 144f, 216f),
            -miniDragSoftClamp(-300f, 144f, 216f),
            0.001f,
        )
    }

    @Test
    fun `content crossfades as it slides inside anchored capsule`() {
        // At rest fully opaque; at either cap faded but still visible.
        assertEquals(1f, miniContentAlpha(Offset.Zero, maxX, maxUp), 0.001f)
        assertEquals(
            0.55f,
            miniContentAlpha(Offset(-maxX, 0f), maxX, maxUp),
            0.001f,
        )
        assertEquals(
            0.55f,
            miniContentAlpha(Offset(0f, -maxUp), maxX, maxUp),
            0.001f,
        )
        // Half travel = half the fade, monotonic in between.
        val half = miniContentAlpha(Offset(maxX / 2f, 0f), maxX, maxUp)
        assertTrue(half in 0.55f..1f)
        assertEquals(0.775f, half, 0.001f)
    }

    @Test
    fun `incoming content enters from swipe side and settles at zero`() {
        val distance = 108f // 36dp at density 3
        // Swipe-left/next: new content starts right, springs to rest.
        assertEquals(distance, miniContentEnterOffsetPx(0f, 1, distance), 0.001f)
        assertEquals(0f, miniContentEnterOffsetPx(1f, 1, distance), 0.001f)
        // Swipe-right/previous: mirrored.
        assertEquals(-distance, miniContentEnterOffsetPx(0f, -1, distance), 0.001f)
        assertEquals(0f, miniContentEnterOffsetPx(1f, -1, distance), 0.001f)
        // No swipe (auto-advance): crossfade in place, no slide.
        assertEquals(0f, miniContentEnterOffsetPx(0f, 0, distance), 0.001f)
        // Overshoot progress is clamped, never past rest.
        assertEquals(0f, miniContentEnterOffsetPx(1.5f, 1, distance), 0.001f)
    }

    @Test
    fun `content offset never exceeds capsule caps however far finger goes`() {
        for (travel in listOf(200f, 1000f, 10000f)) {
            val left = miniDragVisualOffset(
                Offset(-travel, 0f), MiniDragAxis.HORIZONTAL,
                maxX, maxUp, maxDown,
            )
            assertTrue(left.x >= -maxX)
            val up = miniDragVisualOffset(
                Offset(0f, -travel), MiniDragAxis.VERTICAL,
                maxX, maxUp, maxDown,
            )
            assertTrue(up.y >= -maxUp)
        }
    }
}
