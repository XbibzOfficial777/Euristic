package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Video quality + Audio<->Video sync policy: OTOMATIS is the default
 * and its ABR ceiling follows the network (metered cap), fixed heights
 * pin min=max, and a mode switch preserves position/play state.
 */
class VideoQualityPolicyTest {

    @Test
    fun `default quality is otomatis`() {
        assertEquals(VideoQuality.OTOMATIS, EuristicSettings().videoQuality)
        assertTrue(VideoQuality.OTOMATIS.isAuto)
        assertEquals("", VideoQuality.OTOMATIS.label)
        assertEquals("720p", VideoQuality.P720.label)
    }

    @Test
    fun `otomatis ceiling follows network with metered cap`() {
        assertEquals(1080, VideoQualityPolicy.maxHeight(VideoQuality.OTOMATIS, metered = false))
        assertEquals(360, VideoQualityPolicy.maxHeight(VideoQuality.OTOMATIS, metered = true))
        // No floor: lag/buffer drain may drop ABR to the lowest rendition.
        assertEquals(0, VideoQualityPolicy.minHeight(VideoQuality.OTOMATIS))
    }

    @Test
    fun `fixed quality pins min and max and ignores metered cap`() {
        for (quality in VideoQuality.entries.filter { !it.isAuto }) {
            assertEquals(quality.height, VideoQualityPolicy.maxHeight(quality, metered = false))
            assertEquals(quality.height, VideoQualityPolicy.maxHeight(quality, metered = true))
            assertEquals(quality.height, VideoQualityPolicy.minHeight(quality))
        }
    }

    @Test
    fun `video never auto starts on metered but explicit tap may`() {
        assertFalse(VideoQualityPolicy.autoStartAllowed(metered = true, userInitiated = false))
        assertTrue(VideoQualityPolicy.autoStartAllowed(metered = true, userInitiated = true))
        assertTrue(VideoQualityPolicy.autoStartAllowed(metered = false, userInitiated = false))
    }

    @Test
    fun `mode switch preserves position and playWhenReady`() {
        // Mid-podcast switch while buffering: playWhenReady stays true
        // even though isPlaying would be false during the stall.
        val plan = VideoQualityPolicy.modeSwitchPlan(
            currentPositionMs = 1_834_000L,
            durationMs = 2_700_000L,
            playWhenReady = true,
        )
        assertEquals(1_834_000L, plan.positionMs)
        assertTrue(plan.playWhenReady)

        val paused = VideoQualityPolicy.modeSwitchPlan(61_000L, 214_000L, false)
        assertEquals(61_000L, paused.positionMs)
        assertFalse(paused.playWhenReady)
    }

    @Test
    fun `mode switch clamps position into duration and never negative`() {
        assertEquals(
            213_750L,
            VideoQualityPolicy.modeSwitchPlan(214_000L, 214_000L, true).positionMs,
        )
        assertEquals(
            0L,
            VideoQualityPolicy.modeSwitchPlan(-5L, 214_000L, true).positionMs,
        )
        // Unknown duration: position passes through untouched.
        assertEquals(
            500_000L,
            VideoQualityPolicy.modeSwitchPlan(500_000L, 0L, true).positionMs,
        )
    }

    @Test
    fun `quality chip only in video mode or while video resolves`() {
        // Audio mode: no stray "144p" chip beside the Audio pill.
        assertFalse(VideoQualityPolicy.qualityChipVisible(false, false))
        assertTrue(VideoQualityPolicy.qualityChipVisible(true, false))
        assertTrue(VideoQualityPolicy.qualityChipVisible(false, true))
    }

    @Test
    fun `video ui mode latches through player fallback to audio`() {
        // Tap Video: latched before the player reports anything.
        assertTrue(VideoQualityPolicy.videoUiModeVisible(false, false, latched = true))
        // Video item swapped in, then decoder fallback flips
        // isVideoEnabled back off: UI mode (chip + banner) must not
        // collapse with it -- that bounce was the flicker.
        assertTrue(VideoQualityPolicy.videoUiModeVisible(true, false, latched = true))
        assertTrue(VideoQualityPolicy.videoUiModeVisible(false, false, latched = true))
        // Only releasing the latch (Audio tap) leaves Video UI.
        assertFalse(VideoQualityPolicy.videoUiModeVisible(false, false, latched = false))
        // Real video / fixture still show without a latch.
        assertTrue(VideoQualityPolicy.videoUiModeVisible(true, false, latched = false))
        assertTrue(VideoQualityPolicy.videoUiModeVisible(false, true, latched = false))
    }

    @Test
    fun `chip height stays latched when fallback resets video height`() {
        assertEquals(720, VideoQualityPolicy.latchedVideoHeight(720, 0))
        // Fallback resets the player height to 0: label keeps 720p
        // instead of flipping "Otomatis • 720p" -> "Otomatis".
        assertEquals(720, VideoQualityPolicy.latchedVideoHeight(0, 720))
        // A newer rendition wins over the latched one.
        assertEquals(360, VideoQualityPolicy.latchedVideoHeight(360, 720))
        assertEquals(0, VideoQualityPolicy.latchedVideoHeight(0, 0))
    }

    @Test
    fun `manual menu lists only real source resolutions`() {
        val menu = VideoQualityPolicy.sourceQualities(
            listOf(
                Triple(144, "144p", 100_000),
                Triple(360, "360p", 400_000),
                Triple(468, "468p", 700_000),
                Triple(720, "720p60", 2_000_000),
                Triple(720, "720p", 1_200_000),
            ),
        )
        assertEquals(listOf(720, 468, 360, 144), menu.map { it.height })
        assertEquals("720p60", menu.first().label)
        assertEquals(emptyList(), VideoQualityPolicy.sourceQualities(emptyList()))
    }

    @Test
    fun `manual source height pins exactly, auto adapts to network`() {
        assertEquals(468, VideoQualityPolicy.maxHeight(VideoQuality.OTOMATIS, false, 468))
        assertEquals(468, VideoQualityPolicy.minHeight(VideoQuality.OTOMATIS, 468))
        assertEquals(1080, VideoQualityPolicy.maxHeight(VideoQuality.OTOMATIS, false, 0))
        assertEquals(360, VideoQualityPolicy.maxHeight(VideoQuality.OTOMATIS, true, 0))
        assertEquals(0, VideoQualityPolicy.minHeight(VideoQuality.OTOMATIS, 0))
    }
}
