package com.app.euristic.data

/**
 * Single stable video state machine (verdict 2026-12-30: the error
 * Lottie + "sedang disiapkan" text flickered over the artwork while
 * the song sat paused at 0:01).
 *
 * Root cause of that flicker: the overlay was derived from three
 * independent booleans (isVideoEnabled / videoPending / resolving),
 * each toggled by a different subsystem, and the settings collector
 * re-applied video on every emission after a failure. Every toggle
 * crossfaded the overlay in or out, so a failing video blinked
 * forever instead of settling.
 *
 * The fix is one phase per song+attempt, owned by the controller:
 *
 *   OFF --tap/auto--> LOADING --first frame--> PLAYING
 *                        |
 *                        +--real failure--> ERROR (latched)
 *   ERROR --explicit user retry / new track--> LOADING
 *   any --Audio tap--> OFF
 *
 * Buffering/resolving blips are NOT inputs to the overlay: LOADING
 * shows once, PLAYING shows nothing over the picture, ERROR shows
 * the error art once and stays until the user retries or the track
 * changes. Pure logic, unit-tested; the controller and the video
 * session map these decisions onto the player.
 */
enum class VideoPhase { OFF, LOADING, PLAYING, ERROR }

/** What, if anything, covers the video area. Exactly one at a time. */
enum class VideoOverlay { NONE, LOADING, ERROR }

object VideoPlaybackPolicy {

    /**
     * Overlay for [phase] alone. Deliberately takes no buffering /
     * resolving / pending flags: those toggle during normal playback
     * and must never move the overlay (that was the flicker).
     */
    fun overlay(phase: VideoPhase): VideoOverlay = when (phase) {
        VideoPhase.LOADING -> VideoOverlay.LOADING
        VideoPhase.ERROR -> VideoOverlay.ERROR
        VideoPhase.OFF, VideoPhase.PLAYING -> VideoOverlay.NONE
    }

    /**
     * May a video apply start for [songId]?
     *
     * - An apply already in flight for the same song always wins:
     *   double taps and settings re-emits never start a second one.
     * - A song whose last attempt failed is latched: settings
     *   emissions and auto-apply must not retry it (that loop was
     *   the other half of the flicker). Only an explicit user tap
     *   (Video pill / "Coba lagi") or a new track retries.
     * - Already loading/playing the same song: nothing to start.
     */
    fun shouldStart(
        songId: String,
        userInitiated: Boolean,
        inFlightSongId: String?,
        failedSongId: String?,
        phase: VideoPhase,
        phaseSongId: String?,
    ): Boolean {
        if (songId.isBlank()) return false
        if (inFlightSongId == songId) return false
        val sameSongPhase = phaseSongId == songId
        if (sameSongPhase && (phase == VideoPhase.LOADING ||
                phase == VideoPhase.PLAYING)
        ) {
            return false
        }
        if (!userInitiated) {
            if (failedSongId == songId) return false
            if (sameSongPhase && phase == VideoPhase.ERROR) return false
        }
        return true
    }

    /**
     * The persisted "video on" setting may auto-apply only when it
     * turns on (including the first emission after process start).
     * Re-emitting the same value for any other settings edit must
     * not re-apply video: after a failure that re-apply looped, and
     * after an Audio tap it fought the user's explicit choice.
     * Track changes are handled by the video intent, not by this.
     */
    fun settingsAutoApply(previousEnabled: Boolean?, enabled: Boolean): Boolean =
        enabled && previousEnabled != true

    /**
     * Height caps tried, in order, before giving up to audio-only:
     * the requested cap, then two steps down the standard ladder
     * (1080 -> 720 -> 480, 720 -> 480 -> 360, ...). A decoder that
     * cannot start 1080p usually starts 720p; retrying the same
     * height (the old DASH -> merging at the same cap) just repeated
     * the black screen.
     */
    fun fallbackCaps(initialCap: Int): List<Int> {
        val cap = initialCap.coerceAtLeast(144)
        val steps = HEIGHT_STEPS.filter { it < cap }.takeLast(2)
        return (listOf(cap) + steps.reversed()).distinct()
    }

    /** Next lower cap after [currentCap] within [initialCap]'s
     *  fallback chain, or null when the chain is exhausted. */
    fun nextCap(currentCap: Int, initialCap: Int): Int? =
        fallbackCaps(initialCap).firstOrNull { it < currentCap }

    /** Media3 decoding error range: deterministic for a codec/size,
     *  so the answer is a smaller size, not a re-resolve. */
    fun isDecoderError(errorCode: Int): Boolean = errorCode in 4000..4999

    // ------------------------------------------------------------ sync
    // The picture runs on its own muted player (audio is never
    // swapped, so the working audio path cannot regress); these
    // decisions keep it in step with the song.

    enum class SyncAction { NONE, NUDGE, SEEK }

    /**
     * Drift handling between the audio position and the picture:
     * far off -> seek the picture to the song; slightly off ->
     * nudge its speed so it glides back without a stall; while the
     * picture is buffering, never seek (that throws away the data
     * already on its way and was a freeze source in every client
     * that syncs two players).
     */
    fun syncAction(driftMs: Long, pictureBuffering: Boolean, playing: Boolean): SyncAction {
        val abs = kotlin.math.abs(driftMs)
        return when {
            abs <= SETTLED_MS -> SyncAction.NONE
            pictureBuffering -> SyncAction.NONE
            abs > HARD_SYNC_MS -> SyncAction.SEEK
            playing -> SyncAction.NUDGE
            else -> SyncAction.SEEK
        }
    }

    /** Playback-speed factor closing [driftMs] gradually (±12% max,
     *  imperceptible on a muted picture). */
    fun nudgeFactor(driftMs: Long): Float =
        (1f + (-driftMs / CATCH_UP_MS).coerceIn(-MAX_NUDGE, MAX_NUDGE))

    private val HEIGHT_STEPS = listOf(144, 240, 360, 480, 720, 1080)
    private const val SETTLED_MS = 40L
    private const val HARD_SYNC_MS = 1_200L
    private const val CATCH_UP_MS = 2_500f
    private const val MAX_NUDGE = 0.12f
}
