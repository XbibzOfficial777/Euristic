package com.app.euristic.share

import kotlinx.coroutines.CancellationException

/**
 * Pure export policy: dimension clamping, the encoder fallback ladder and
 * output-dimension acceptance. Kept Android-free so unit tests pin the
 * failure paths that used to kill exports silently on real devices
 * (MediaTek encoders rejecting a format/profile, macroblock-padded
 * dimensions reported back by the muxer, odd canvas sizes).
 */
object ExportPolicy {

    /** Longest edge an export video may have; above this encoders diverge. */
    const val MAX_VIDEO_EDGE = 1920

    /** H.264 needs even dimensions; round down, never below 16. */
    fun evenDimension(value: Int): Int = (value.coerceAtLeast(16) / 2) * 2

    /** Even dimensions, long edge capped, bitrate/fps clamped to sane ranges. */
    fun clampSpec(spec: LyricVideoSpec): LyricVideoSpec {
        var width = evenDimension(spec.width)
        var height = evenDimension(spec.height)
        val longEdge = maxOf(width, height)
        if (longEdge > MAX_VIDEO_EDGE) {
            val scale = MAX_VIDEO_EDGE.toFloat() / longEdge
            width = evenDimension((width * scale).toInt())
            height = evenDimension((height * scale).toInt())
        }
        return spec.copy(
            width = width,
            height = height,
            fps = spec.fps.coerceIn(12, 60),
            bitRate = spec.bitRate.coerceIn(400_000, 16_000_000),
        )
    }

    /**
     * Fallback ladder for one export: the requested spec first, then the
     * same canvas at a lower bitrate (baseline profile, see ShareRender),
     * then a two-thirds canvas at a lower bitrate with the semi-planar
     * byte-buffer input some MediaTek encoders require. Duration and fps
     * never change, so timestamps/duration validation stay identical.
     */
    fun fallbackSpecs(spec: LyricVideoSpec): List<LyricVideoSpec> {
        val base = clampSpec(spec)
        val lowerBitrate = base.copy(bitRate = (base.bitRate * 3 / 5).coerceAtLeast(600_000))
        val smaller = base.copy(
            width = evenDimension(base.width * 2 / 3),
            height = evenDimension(base.height * 2 / 3),
            bitRate = (base.bitRate / 2).coerceAtLeast(500_000),
        )
        return listOf(base, lowerBitrate, smaller).distinct()
    }

    /** Only encoder/muxer/invalid-output failures are worth a retry. */
    fun isRetryable(error: ShareExportError): Boolean = when (error) {
        ShareExportError.ENCODER_FAILED,
        ShareExportError.MUXER_FAILED,
        ShareExportError.INVALID_OUTPUT,
        -> true
        ShareExportError.NO_LINES,
        ShareExportError.AUDIO_UNAVAILABLE,
        ShareExportError.AUDIO_NETWORK,
        ShareExportError.AUDIO_UNSUPPORTED,
        ShareExportError.GALLERY_FAILED,
        ShareExportError.IMAGE_FAILED,
        -> false
    }

    /**
     * Run [attempt] over the fallback ladder. A retryable
     * [ShareExportException] moves to the next spec; anything else (and
     * cancellation) propagates immediately. The last failure is thrown
     * when the ladder is exhausted. [onFailure] is diagnostics only.
     */
    suspend fun <T> runWithFallback(
        spec: LyricVideoSpec,
        onFailure: (attempt: Int, spec: LyricVideoSpec, failure: ShareExportException) -> Unit =
            { _, _, _ -> },
        attempt: suspend (attempt: Int, spec: LyricVideoSpec) -> T,
    ): T {
        val specs = fallbackSpecs(spec)
        var lastFailure: ShareExportException? = null
        specs.forEachIndexed { index, candidate ->
            try {
                return attempt(index, candidate)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ShareExportException) {
                onFailure(index, candidate, failure)
                if (!isRetryable(failure.error) || index == specs.lastIndex) throw failure
                lastFailure = failure
            }
        }
        throw lastFailure ?: ShareExportException(ShareExportError.ENCODER_FAILED)
    }

    /**
     * Accept the dimensions a muxer reports for [spec]. Encoders pad to
     * macroblocks (1080 -> 1088) and report the padded size in the track
     * format, sometimes with a crop rect carrying the real size; rejecting
     * that made every 4:5 export "invalid" on such devices. A crop rect
     * must match exactly; otherwise each dimension may exceed the spec by
     * less than one macroblock (16) but never shrink or grow beyond it.
     */
    fun dimensionsAcceptable(
        actualWidth: Int,
        actualHeight: Int,
        spec: LyricVideoSpec,
        cropWidth: Int? = null,
        cropHeight: Int? = null,
    ): Boolean {
        if (cropWidth != null && cropHeight != null && cropWidth > 0 && cropHeight > 0) {
            return cropWidth == spec.width && cropHeight == spec.height
        }
        fun dimOk(actual: Int, wanted: Int): Boolean =
            actual == wanted || (actual > wanted && actual - wanted < 16)
        return dimOk(actualWidth, spec.width) && dimOk(actualHeight, spec.height)
    }

    /** Power-of-two decode sample so artwork never decodes full-res. */
    fun sampleSize(srcWidth: Int, srcHeight: Int, maxDimensionPx: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || maxDimensionPx <= 0) return 1
        var sample = 1
        while (srcWidth / (sample * 2) >= maxDimensionPx &&
            srcHeight / (sample * 2) >= maxDimensionPx
        ) {
            sample *= 2
        }
        return sample
    }

    /** Poster video quality: the short edge in pixels (720p / 1080p). */
    enum class PosterQuality(val shortEdge: Int) { P720(720), P1080(1080) }

    /** Still image format chosen in the share sheet. */
    enum class PosterImageFormat(val extension: String, val mimeType: String) {
        PNG("png", "image/png"),
        JPEG("jpg", "image/jpeg"),
    }

    /**
     * Poster video canvas for [ratio] at [quality]/[fps]/[durationMs]:
     * 9:16 at 1080p is 1080x1920, 16:9 at 720p is 1280x720, 4:5 at 1080p
     * is 1080x1350. Every option really changes the encoded file; the
     * fallback ladder still steps down from here if the encoder refuses.
     */
    fun posterVideoSpec(
        ratio: PosterRatio,
        quality: PosterQuality = PosterQuality.P720,
        fps: Int = 30,
        durationMs: Long = 10_000L,
    ): LyricVideoSpec {
        val short = quality.shortEdge
        val (width, height) = when (ratio) {
            PosterRatio.STORY_9_16 -> short to short * 16 / 9
            PosterRatio.SQUARE_1_1 -> short to short
            PosterRatio.PORTRAIT_4_5 -> short to short * 5 / 4
            PosterRatio.WIDE_16_9 -> short * 16 / 9 to short
        }
        val safeFps = fps.coerceIn(24, 60)
        // ~0.11 bits/pixel/frame, scaled with fps so 60fps is not starved.
        val bitRate = (width.toLong() * height * safeFps * 11 / 100)
            .coerceIn(1_200_000L, 16_000_000L).toInt()
        return clampSpec(
            LyricVideoSpec(
                width = width,
                height = height,
                fps = safeFps,
                bitRate = bitRate,
                durationMs = durationMs.coerceIn(3_000L, 30_000L),
            ),
        )
    }

    /**
     * Motion photo ("Foto bergerak"): a short seamless MP4 loop — one full
     * float cycle over 3 s at 720p/30fps, no audio. MP4 (not GIF/WebP)
     * because WhatsApp/gallery treat it as a real motion clip and it goes
     * through the same validated encoder ladder as poster video.
     */
    fun motionPhotoSpec(ratio: PosterRatio): LyricVideoSpec =
        posterVideoSpec(ratio, PosterQuality.P720, fps = 30, durationMs = 3_000L)

    /** Float phase for a video frame; motion loops complete one cycle. */
    fun posterPhase(positionMs: Long, durationMs: Long, seamlessLoop: Boolean): Float =
        if (seamlessLoop && durationMs > 0) {
            (positionMs.toFloat() / durationMs * Math.PI * 2).toFloat()
        } else {
            (positionMs / 5200f * Math.PI * 2).toFloat()
        }
}
