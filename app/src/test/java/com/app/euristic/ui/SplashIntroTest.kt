package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashIntroTest {

    @Test fun firstFrameMatchesSystemSplashExactly() {
        // Identity transforms + opaque: the overlay must start from the
        // system splash frame or the handoff visibly jumps.
        val frame = splashFrameAt(0f)
        assertEquals(0f, frame.ringRotationDeg, 0.001f)
        assertEquals(1f, frame.ringScale, 0.001f)
        assertEquals(1f, frame.playScale, 0.001f)
        assertEquals(1f, frame.overlayAlpha, 0.001f)
        assertEquals(1f, frame.logoScale, 0.001f)
    }

    @Test fun lastFrameIsFullyTransparentAndSettled() {
        val frame = splashFrameAt(1f)
        assertEquals(0f, frame.overlayAlpha, 0.001f)
        assertEquals(1f, frame.ringScale, 0.001f)
        // Spring has settled before Beranda is revealed; no mid-bounce cut.
        assertEquals(1f, frame.playScale, 0.01f)
        assertTrue(frame.ringRotationDeg in 20f..30f)
    }

    @Test fun ringBreathesAndPlaySpringsWithOvershoot() {
        var maxRing = 0f
        var maxPlay = 0f
        var minPlay = 1f
        for (i in 0..100) {
            val frame = splashFrameAt(i / 100f)
            maxRing = maxOf(maxRing, frame.ringScale)
            maxPlay = maxOf(maxPlay, frame.playScale)
            minPlay = minOf(minPlay, frame.playScale)
        }
        assertTrue("ring breathes", maxRing > 1.02f)
        assertTrue("play overshoots", maxPlay > 1.03f)
        assertTrue("play dips below 1 (spring, not a plain pulse)", minPlay < 0.995f)
    }

    @Test fun fadeIsMonotonicAndOnlyInTheLastThird() {
        var previous = 1f
        for (i in 0..100) {
            val p = i / 100f
            val alpha = splashFrameAt(p).overlayAlpha
            assertTrue(alpha <= previous + 0.001f)
            if (p <= 0.66f) assertEquals(1f, alpha, 0.001f)
            previous = alpha
        }
    }

    @Test fun progressIsClampedAndIntroStaysShort() {
        assertEquals(splashFrameAt(0f), splashFrameAt(-1f))
        assertEquals(splashFrameAt(1f), splashFrameAt(2f))
        // Singkat: the whole intro must stay well under a second so it can
        // never feel like it is holding up startup.
        assertTrue(SPLASH_INTRO_MS in 400..900)
    }
}
