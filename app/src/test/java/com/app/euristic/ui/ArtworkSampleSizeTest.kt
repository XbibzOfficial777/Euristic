package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Perf verdict 18:32: artwork bitmaps must decode downsampled, not full-res. */
class ArtworkSampleSizeTest {

    @Test
    fun `large cover for color seed samples down hard`() {
        // 1200x1200 cover, 256px seed: 1200/4=300 >= 256, 1200/8=150 < 256.
        assertEquals(4, artworkSampleSize(1200, 1200, 256))
    }

    @Test
    fun `preview size keeps at least the target`() {
        assertEquals(2, artworkSampleSize(1200, 1200, 512))
        assertEquals(1, artworkSampleSize(1200, 1200, 1024))
    }

    @Test
    fun `small or unknown artwork is never upscaled or crashed`() {
        assertEquals(1, artworkSampleSize(300, 300, 512))
        assertEquals(1, artworkSampleSize(0, 0, 512))
        assertEquals(1, artworkSampleSize(-1, -1, 256))
    }

    @Test
    fun `non-square uses both dimensions`() {
        // Height is the limiting side: 400/2=200 < 256, so no sampling.
        assertEquals(1, artworkSampleSize(2400, 400, 256))
        assertEquals(2, artworkSampleSize(2400, 800, 256))
    }
}
