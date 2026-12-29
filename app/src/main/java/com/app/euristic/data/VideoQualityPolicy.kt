package com.app.euristic.data

/**
 * Video quality choice (Settings + Now Playing card share this one
 * persisted value). [OTOMATIS] is the default: Media3 adaptive track
 * selection (ABR) moves between the real renditions as bandwidth and
 * buffer health change. A fixed height pins the selection to that
 * rendition when the source offers it (nearest below otherwise, never
 * a fabricated upscale).
 */
enum class VideoQuality(val height: Int) {
    OTOMATIS(0),
    P144(144),
    P240(240),
    P360(360),
    P480(480),
    P720(720),
    P1080(1080),
    ;

    val isAuto: Boolean get() = this == OTOMATIS

    /** "720p" for a fixed choice; "" for OTOMATIS (UI localizes it). */
    val label: String get() = if (isAuto) "" else "${height}p"
}

/**
 * Pure video-quality + mode-switch logic. Unit-tested; the service maps
 * [maxHeight]/[minHeight] onto Media3 TrackSelectionParameters and the
 * controller maps [ModeSwitchPlan] onto replace+seek.
 */
object VideoQualityPolicy {
    /** OTOMATIS ceiling on an unmetered network (perf/data balance). */
    const val AUTO_MAX_HEIGHT_WIFI = 1080

    /** OTOMATIS ceiling on a metered network: ABR may still go lower
     *  when the link lags, it just never climbs past this. */
    const val AUTO_MAX_HEIGHT_METERED = 360

    /** Tallest rendition ever put in the adaptive ladder. */
    const val LADDER_MAX_HEIGHT = 1080

    /**
     * Highest rendition ABR may select for [quality]. OTOMATIS is
     * capped by the network (metered = [AUTO_MAX_HEIGHT_METERED]); an
     * explicit fixed choice is the user's own call and is respected
     * even on metered data.
     */
    fun maxHeight(quality: VideoQuality, metered: Boolean): Int =
        maxHeight(quality, metered, customHeight = 0)

    /**
     * [customHeight] is a manual pick from the REAL source ladder of
     * the current song/episode (user 2026-12-30: daftar resolusi
     * hasil cek format source dulu, bisa dipilih manual). It pins
     * exactly that rendition height, even when it is not one of the
     * fixed enum heights (468p, 720p60, ...). 0 = no manual pick.
     */
    fun maxHeight(quality: VideoQuality, metered: Boolean, customHeight: Int): Int = when {
        customHeight > 0 -> customHeight
        quality.isAuto && metered -> AUTO_MAX_HEIGHT_METERED
        quality.isAuto -> AUTO_MAX_HEIGHT_WIFI
        else -> quality.height
    }

    /**
     * Lowest rendition ABR may select. OTOMATIS has no floor (lag or a
     * draining buffer must be free to drop to 144p); a fixed choice
     * floors at its own height so the selector prefers exactly that
     * rendition and only falls below when the source lacks it.
     */
    fun minHeight(quality: VideoQuality): Int =
        minHeight(quality, customHeight = 0)

    fun minHeight(quality: VideoQuality, customHeight: Int): Int = when {
        customHeight > 0 -> customHeight
        quality.isAuto -> 0
        else -> quality.height
    }

    /** One real rendition of the current source, for the manual menu. */
    data class SourceQuality(
        val height: Int,
        val label: String,
        val bitrate: Int = 0,
        val fps: Int = 0,
    )

    /**
     * Menu daftar resolusi dari format source lagu/episode ini saja:
     * hanya height yang benar-benar ada, label dari source
     * (qualityLabel, mis. "720p60"), urut menurun, dedupe per height
     * (bitrate tertinggi menang). Tidak ada tebakan enum.
     */
    fun sourceQualities(
        renditions: List<Triple<Int, String, Int>>,
    ): List<SourceQuality> = renditions
        .filter { it.first > 0 }
        .groupBy { it.first }
        .map { (height, group) ->
            val best = group.maxByOrNull { it.third }!!
            SourceQuality(
                height = height,
                label = best.second.ifBlank { "${height}p" },
                bitrate = best.third,
            )
        }
        .sortedByDescending { it.height }

    /**
     * Whether video may start without an explicit tap (settings
     * auto-enable / next track). Metered data never auto-starts video,
     * whatever the quality choice; an explicit tap always may.
     */
    fun autoStartAllowed(metered: Boolean, userInitiated: Boolean): Boolean =
        userInitiated || !metered

    /**
     * The quality chip belongs to Video mode only: in Audio mode it
     * read as a stray "144p" badge next to the Audio pill (user
     * verdict). Visible while video plays or is still resolving
     * after the tap, so the choice can be changed mid-switch.
     */
    fun qualityChipVisible(videoMode: Boolean, videoPending: Boolean): Boolean =
        videoMode || videoPending

    /**
     * Video-mode UI visibility (verdict video 2026-12-29: the quality
     * chip flickered Otomatis -> Otomatis • 720p -> gone every ~1s).
     * Root cause: the UI mode was the player's raw isVideoEnabled,
     * which flips true when the video item swaps in and false again
     * ~250ms later when the decoder/service fallback returns to
     * audio, so chip, banner and pill all collapsed and the user
     * tapped Video again. The UI mode therefore latches on the
     * user's Video tap (or on real video starting) and only the
     * Audio tap releases it; a player-side fallback keeps audio
     * playing under the stable Video UI (Coming Soon banner)
     * instead of bouncing the whole mode.
     */
    fun videoUiModeVisible(
        isVideoEnabled: Boolean,
        fixtureVideo: Boolean,
        latched: Boolean,
    ): Boolean = isVideoEnabled || fixtureVideo || latched

    /**
     * Rendition height shown on the quality chip. The player resets
     * videoHeight to 0 on fallback, which flipped the chip label
     * "Otomatis • 720p" -> "Otomatis" (width jump) in the same
     * flicker; the last real height for this song stays latched
     * until a newer rendition reports or the song changes.
     */
    fun latchedVideoHeight(currentHeight: Int, latchedHeight: Int): Int =
        if (currentHeight > 0) currentHeight else latchedHeight

    /**
     * One Audio<->Video (or quality) item swap, planned from the live
     * player facts. Position is preserved exactly (clamped into the
     * known duration), and play state follows playWhenReady — not
     * isPlaying, which is false while buffering and used to leave the
     * song paused after a switch made during a stall. Speed/pitch are
     * player-level parameters and survive replaceMediaItem untouched,
     * so podcast speed needs no restoring here.
     */
    data class ModeSwitchPlan(
        val positionMs: Long,
        val playWhenReady: Boolean,
    )

    fun modeSwitchPlan(
        currentPositionMs: Long,
        durationMs: Long,
        playWhenReady: Boolean,
    ): ModeSwitchPlan {
        val position = currentPositionMs.coerceAtLeast(0L)
        val clamped = if (durationMs > 0L) {
            // Seeking to the exact end would end the track instead of
            // continuing it in the other mode.
            position.coerceAtMost((durationMs - END_GUARD_MS).coerceAtLeast(0L))
        } else {
            position
        }
        return ModeSwitchPlan(clamped, playWhenReady)
    }

    private const val END_GUARD_MS = 250L
}
