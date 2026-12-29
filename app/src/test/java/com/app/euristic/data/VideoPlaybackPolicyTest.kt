package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Video state machine (verdict 2026-12-30 flicker): one stable phase
 * per song+attempt, latched error, no settings-driven retry loop,
 * height step-down fallback, and two-player sync decisions.
 */
class VideoPlaybackPolicyTest {

    @Test
    fun `overlay is a function of phase only`() {
        assertEquals(VideoOverlay.LOADING, VideoPlaybackPolicy.overlay(VideoPhase.LOADING))
        assertEquals(VideoOverlay.ERROR, VideoPlaybackPolicy.overlay(VideoPhase.ERROR))
        // Playing: nothing over the picture, whatever buffering or
        // resolving do underneath.
        assertEquals(VideoOverlay.NONE, VideoPlaybackPolicy.overlay(VideoPhase.PLAYING))
        assertEquals(VideoOverlay.NONE, VideoPlaybackPolicy.overlay(VideoPhase.OFF))
    }

    @Test
    fun `in-flight apply for same song blocks every duplicate start`() {
        // Double tap, settings re-emit, auto-apply racing the tap:
        // none may start a second apply for the song in flight.
        for (user in listOf(true, false)) {
            assertFalse(
                VideoPlaybackPolicy.shouldStart(
                    songId = "abc", userInitiated = user,
                    inFlightSongId = "abc", failedSongId = null,
                    phase = VideoPhase.LOADING, phaseSongId = "abc",
                ),
            )
        }
        // A different song is a new attempt, not a duplicate.
        assertTrue(
            VideoPlaybackPolicy.shouldStart(
                songId = "xyz", userInitiated = false,
                inFlightSongId = "abc", failedSongId = null,
                phase = VideoPhase.LOADING, phaseSongId = "abc",
            ),
        )
    }

    @Test
    fun `failed song is latched against auto retry but user tap retries`() {
        // Settings collector / auto-apply after a failure: no retry.
        assertFalse(
            VideoPlaybackPolicy.shouldStart(
                songId = "abc", userInitiated = false,
                inFlightSongId = null, failedSongId = "abc",
                phase = VideoPhase.ERROR, phaseSongId = "abc",
            ),
        )
        // Explicit tap ("Coba lagi" / Video pill): real retry.
        assertTrue(
            VideoPlaybackPolicy.shouldStart(
                songId = "abc", userInitiated = true,
                inFlightSongId = null, failedSongId = "abc",
                phase = VideoPhase.ERROR, phaseSongId = "abc",
            ),
        )
        // New track: not the failed song, auto-apply may run.
        assertTrue(
            VideoPlaybackPolicy.shouldStart(
                songId = "xyz", userInitiated = false,
                inFlightSongId = null, failedSongId = "abc",
                phase = VideoPhase.ERROR, phaseSongId = "abc",
            ),
        )
    }

    @Test
    fun `already playing same song never restarts`() {
        for (user in listOf(true, false)) {
            assertFalse(
                VideoPlaybackPolicy.shouldStart(
                    songId = "abc", userInitiated = user,
                    inFlightSongId = null, failedSongId = null,
                    phase = VideoPhase.PLAYING, phaseSongId = "abc",
                ),
            )
        }
    }

    @Test
    fun `settings auto apply only on turning on`() {
        // First emission after process start with video on: apply.
        assertTrue(VideoPlaybackPolicy.settingsAutoApply(null, enabled = true))
        // Off -> on in Settings: apply (explicit user action).
        assertTrue(VideoPlaybackPolicy.settingsAutoApply(false, enabled = true))
        // Same value re-emitted by an unrelated settings edit: the
        // old collector re-applied here and looped after failures.
        assertFalse(VideoPlaybackPolicy.settingsAutoApply(true, enabled = true))
        assertFalse(VideoPlaybackPolicy.settingsAutoApply(true, enabled = false))
        assertFalse(VideoPlaybackPolicy.settingsAutoApply(null, enabled = false))
    }

    @Test
    fun `fallback caps step down height before giving up`() {
        assertEquals(listOf(1080, 720, 480), VideoPlaybackPolicy.fallbackCaps(1080))
        assertEquals(listOf(720, 480, 360), VideoPlaybackPolicy.fallbackCaps(720))
        assertEquals(listOf(480, 360, 240), VideoPlaybackPolicy.fallbackCaps(480))
        assertEquals(listOf(360, 240, 144), VideoPlaybackPolicy.fallbackCaps(360))
        // A manual source height (e.g. 468p) steps to the steps below.
        assertEquals(listOf(468, 360, 240), VideoPlaybackPolicy.fallbackCaps(468))
        assertEquals(listOf(144), VideoPlaybackPolicy.fallbackCaps(144))
    }

    @Test
    fun `next cap walks the chain then exhausts`() {
        assertEquals(720, VideoPlaybackPolicy.nextCap(1080, 1080))
        assertEquals(480, VideoPlaybackPolicy.nextCap(720, 1080))
        assertNull(VideoPlaybackPolicy.nextCap(480, 1080))
        assertNull(VideoPlaybackPolicy.nextCap(144, 144))
    }

    @Test
    fun `decoder errors are the deterministic range`() {
        assertTrue(VideoPlaybackPolicy.isDecoderError(4001))
        assertTrue(VideoPlaybackPolicy.isDecoderError(4999))
        assertFalse(VideoPlaybackPolicy.isDecoderError(2000))
        assertFalse(VideoPlaybackPolicy.isDecoderError(0))
    }

    @Test
    fun `sync seeks only when far off and never while buffering`() {
        // In step: nothing.
        assertEquals(
            VideoPlaybackPolicy.SyncAction.NONE,
            VideoPlaybackPolicy.syncAction(20, pictureBuffering = false, playing = true),
        )
        // Small drift while playing: speed nudge, no stall.
        assertEquals(
            VideoPlaybackPolicy.SyncAction.NUDGE,
            VideoPlaybackPolicy.syncAction(400, pictureBuffering = false, playing = true),
        )
        // Far off: seek the picture to the song.
        assertEquals(
            VideoPlaybackPolicy.SyncAction.SEEK,
            VideoPlaybackPolicy.syncAction(5_000, pictureBuffering = false, playing = true),
        )
        // Buffering picture: seeking discards in-flight data.
        assertEquals(
            VideoPlaybackPolicy.SyncAction.NONE,
            VideoPlaybackPolicy.syncAction(5_000, pictureBuffering = true, playing = true),
        )
        // Paused with drift (user seeked): snap to the song.
        assertEquals(
            VideoPlaybackPolicy.SyncAction.SEEK,
            VideoPlaybackPolicy.syncAction(400, pictureBuffering = false, playing = false),
        )
    }

    @Test
    fun `video button hidden until availability checked`() {
        // Song/episode not checked yet, not in Video mode: no button
        // (never show it and then error).
        assertFalse(
            VideoPlaybackPolicy.videoButtonVisible(
                VideoAvailability.UNKNOWN, isLocal = false,
                videoModeLatched = false, fixture = false,
            ),
        )
        // Checked and playable: button shows (song and podcast
        // episode take the same path).
        assertTrue(
            VideoPlaybackPolicy.videoButtonVisible(
                VideoAvailability.AVAILABLE, isLocal = false,
                videoModeLatched = false, fixture = false,
            ),
        )
        // Checked, no video: button never shows, even if Video mode
        // was latched from the previous track.
        assertFalse(
            VideoPlaybackPolicy.videoButtonVisible(
                VideoAvailability.UNAVAILABLE, isLocal = false,
                videoModeLatched = true, fixture = false,
            ),
        )
        // Local file: no stream video, no button.
        assertFalse(
            VideoPlaybackPolicy.videoButtonVisible(
                VideoAvailability.AVAILABLE, isLocal = true,
                videoModeLatched = true, fixture = false,
            ),
        )
        // Already in Video mode while the next track checks: pill
        // stays put instead of blinking out per track change.
        assertTrue(
            VideoPlaybackPolicy.videoButtonVisible(
                VideoAvailability.UNKNOWN, isLocal = false,
                videoModeLatched = true, fixture = false,
            ),
        )
        // Fixture layout preview always shows it.
        assertTrue(
            VideoPlaybackPolicy.videoButtonVisible(
                VideoAvailability.UNKNOWN, isLocal = true,
                videoModeLatched = false, fixture = true,
            ),
        )
    }

    @Test
    fun `availability only counts directly playable video`() {
        assertEquals(
            VideoAvailability.AVAILABLE,
            VideoPlaybackPolicy.availabilityFor(true),
        )
        assertEquals(
            VideoAvailability.UNAVAILABLE,
            VideoPlaybackPolicy.availabilityFor(false),
        )
        // Check itself failed (offline): unknown, re-check later
        // instead of hiding the button forever.
        assertEquals(
            VideoAvailability.UNKNOWN,
            VideoPlaybackPolicy.availabilityFor(null),
        )
    }

    @Test
    fun `nudge factor is bounded and directional`() {
        // Picture ahead (positive drift): slow down a touch.
        assertTrue(VideoPlaybackPolicy.nudgeFactor(400) < 1f)
        // Picture behind: speed up a touch.
        assertTrue(VideoPlaybackPolicy.nudgeFactor(-400) > 1f)
        assertEquals(0.88f, VideoPlaybackPolicy.nudgeFactor(100_000), 0.001f)
        assertEquals(1.12f, VideoPlaybackPolicy.nudgeFactor(-100_000), 0.001f)
        assertEquals(1f, VideoPlaybackPolicy.nudgeFactor(0), 0.001f)
    }
}
