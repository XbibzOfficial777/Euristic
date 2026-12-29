package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashIntroTest {

    @Test fun firstFramePiecesOffstage() {
        val frame = splashFrameAt(0f)
        assertEquals(20f, frame.stem.dx, 0.001f)
        assertEquals(-110f, frame.stem.dy, 0.001f)
        assertEquals(0f, frame.stem.alpha, 0.001f)
        frame.bars.forEach {
            assertEquals(-110f, it.dx, 0.001f)
            assertEquals(0f, it.alpha, 0.001f)
        }
        assertEquals(1f, frame.overlayAlpha, 0.001f)
    }

    @Test fun barsEnterInOrder() {
        val frame = splashFrameAt(0.35f)
        assertTrue(frame.bars[0].dx > frame.bars[2].dx)
        assertTrue(frame.bars[0].alpha >= frame.bars[2].alpha)
    }

    @Test fun settledFrameMatchesSvgEndState() {
        val frame = splashFrameAt(0.8f)
        assertEquals(0f, frame.stem.dx, 0.01f)
        assertEquals(0f, frame.stem.dy, 0.01f)
        frame.bars.forEach {
            assertEquals(0f, it.dx, 0.01f)
            assertEquals(1f, it.alpha, 0.01f)
        }
        assertEquals(0f, frame.ringAlpha, 0.01f)
    }

    @Test fun lastFrameIsFullyTransparent() {
        assertEquals(0f, splashFrameAt(1f).overlayAlpha, 0.001f)
    }

    @Test fun holdProgressParsing() {
        assertEquals(0.35f, splashHoldProgress(0.35f)!!, 0.001f)
        assertEquals(0.5f, splashHoldProgress(SPLASH_INTRO_MS / 2f)!!, 0.01f)
        assertNull(splashHoldProgress(-1f))
        assertNull(splashHoldProgress("nope"))
        assertEquals(0.65f, splashHoldProgress("0.65")!!, 0.001f)
    }
}
