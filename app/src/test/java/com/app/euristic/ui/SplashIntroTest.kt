package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashIntroTest {

    @Test fun firstFrameStartsRotatedAndDim() {
        // SVG: arcs rotated -/+32deg at opacity 0, triangle scale 0.90.
        val frame = splashFrameAt(0f)
        assertEquals(-32f, frame.arcTopRotationDeg, 0.001f)
        assertEquals(32f, frame.arcBotRotationDeg, 0.001f)
        assertEquals(0f, frame.arcAlpha, 0.001f)
        assertEquals(0.90f, frame.triScale, 0.001f)
        assertEquals(0f, frame.titleAlpha, 0.001f)
        assertEquals(0f, frame.barFill, 0.001f)
        assertEquals(1f, frame.overlayAlpha, 0.001f)
    }

    @Test fun settledFrameMatchesSvgEndState() {
        val frame = splashFrameAt(0.85f)
        assertEquals(0f, frame.arcTopRotationDeg, 0.5f)
        assertEquals(0f, frame.arcBotRotationDeg, 0.5f)
        assertEquals(1f, frame.arcAlpha, 0.01f)
        assertEquals(1f, frame.triScale, 0.001f)
        assertEquals(0.92f, frame.titleAlpha, 0.01f)
        assertTrue(frame.barFill > 0.9f)
    }

    @Test fun lastFrameIsFullyTransparent() {
        val frame = splashFrameAt(1f)
        assertEquals(0f, frame.overlayAlpha, 0.001f)
        assertEquals(1f, frame.barFill, 0.001f)
    }

    @Test fun rotationsConvergeMonotonically() {
        var previousTop = splashFrameAt(0f).arcTopRotationDeg
        var previousBot = splashFrameAt(0f).arcBotRotationDeg
        for (i in 1..100) {
            val frame = splashFrameAt(i / 100f)
            assertTrue(frame.arcTopRotationDeg >= previousTop - 0.001f)
            assertTrue(frame.arcBotRotationDeg <= previousBot + 0.001f)
            previousTop = frame.arcTopRotationDeg
            previousBot = frame.arcBotRotationDeg
        }
    }

    @Test fun holdProgressParsing() {
        assertEquals(0.35f, splashHoldProgress(0.35f)!!, 0.001f)
        assertEquals(0.5f, splashHoldProgress(SPLASH_INTRO_MS / 2f)!!, 0.01f)
        assertNull(splashHoldProgress(-1f))
        assertNull(splashHoldProgress("nope"))
        assertEquals(0.65f, splashHoldProgress("0.65")!!, 0.001f)
    }
}
