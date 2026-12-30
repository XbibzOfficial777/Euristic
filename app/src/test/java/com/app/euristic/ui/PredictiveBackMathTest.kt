package com.app.euristic.ui

import androidx.activity.BackEventCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Predictive back verdict 2026-12-30: back from Pengaturan shrank
 * into a stiff sharp box over empty brown. The foreground card must
 * travel toward the swipe edge, shrink a little and round its
 * corners, while the previous page parallaxes in from the opposite
 * side and undims -- never a sharp box over nothing.
 */
class PredictiveBackMathTest {
    private val width = 1080f

    @Test
    fun restIsIdentity() {
        assertEquals(0f, PredictiveBackMath.foregroundTranslationX(0f, BackEventCompat.EDGE_LEFT, width), 0.001f)
        assertEquals(1f, PredictiveBackMath.foregroundScale(0f), 0.001f)
        assertEquals(0f, PredictiveBackMath.foregroundRadiusDp(0f), 0.001f)
        assertEquals(0f, PredictiveBackMath.behindDim(1f), 0.001f)
        assertEquals(0f, PredictiveBackMath.behindTranslationX(1f, BackEventCompat.EDGE_LEFT, width), 0.001f)
        assertEquals(1f, PredictiveBackMath.behindScale(1f), 0.001f)
    }

    @Test
    fun foregroundFollowsSwipeEdgeAndRounds() {
        val left = PredictiveBackMath.foregroundTranslationX(0.55f, BackEventCompat.EDGE_LEFT, width)
        val right = PredictiveBackMath.foregroundTranslationX(0.55f, BackEventCompat.EDGE_RIGHT, width)
        assertTrue(left > 0f)
        assertEquals(-left, right, 0.001f)
        // Mid-gesture: clearly moved, clearly rounded, barely shrunk.
        assertTrue(left > width * 0.10f)
        assertTrue(PredictiveBackMath.foregroundRadiusDp(0.55f) > 16f)
        assertTrue(PredictiveBackMath.foregroundScale(0.55f) > 0.95f)
        assertEquals(
            PredictiveBackMath.MAX_RADIUS_DP,
            PredictiveBackMath.foregroundRadiusDp(1f),
            0.001f,
        )
    }

    @Test
    fun behindPageParallaxesOppositeAndUndims() {
        // Left-edge swipe: previous page starts shifted left, dimmed,
        // and settles to identity as the gesture completes.
        val start = PredictiveBackMath.behindTranslationX(0f, BackEventCompat.EDGE_LEFT, width)
        val mid = PredictiveBackMath.behindTranslationX(0.55f, BackEventCompat.EDGE_LEFT, width)
        assertTrue(start < mid && mid < 0f)
        assertTrue(PredictiveBackMath.behindDim(0f) > PredictiveBackMath.behindDim(0.55f))
        assertTrue(PredictiveBackMath.behindScale(0f) < PredictiveBackMath.behindScale(0.55f))
        // Right-edge swipe mirrors it.
        assertEquals(
            -start,
            PredictiveBackMath.behindTranslationX(0f, BackEventCompat.EDGE_RIGHT, width),
            0.001f,
        )
    }

    @Test
    fun progressIsMonotonicAndClamped() {
        var last = -1f
        for (i in 0..20) {
            val p = i / 20f
            val x = PredictiveBackMath.foregroundTranslationX(p, BackEventCompat.EDGE_LEFT, width)
            assertTrue(x >= last)
            last = x
        }
        assertEquals(
            PredictiveBackMath.foregroundTranslationX(1f, BackEventCompat.EDGE_LEFT, width),
            PredictiveBackMath.foregroundTranslationX(2f, BackEventCompat.EDGE_LEFT, width),
            0.001f,
        )
    }
}
