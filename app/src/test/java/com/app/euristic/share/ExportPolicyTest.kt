package com.app.euristic.share

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ExportPolicyTest {

    @Test
    fun `odd and oversized dimensions are evened and capped`() {
        assertEquals(1080, ExportPolicy.evenDimension(1081))
        assertEquals(16, ExportPolicy.evenDimension(3))
        val clamped = ExportPolicy.clampSpec(
            LyricVideoSpec(4001, 3001, fps = 120, bitRate = 99_000_000, durationMs = 10_000),
        )
        assertEquals(0, clamped.width % 2)
        assertEquals(0, clamped.height % 2)
        assertTrue(maxOf(clamped.width, clamped.height) <= ExportPolicy.MAX_VIDEO_EDGE)
        assertEquals(60, clamped.fps)
        assertTrue(clamped.bitRate <= 16_000_000)
    }

    @Test
    fun `fallback ladder lowers bitrate then canvas, keeps duration and fps`() {
        val spec = ExportPolicy.posterVideoSpec(
            PosterRatio.STORY_9_16, ExportPolicy.PosterQuality.P1080, fps = 30,
            durationMs = 10_000,
        )
        val ladder = ExportPolicy.fallbackSpecs(spec)
        assertEquals(3, ladder.size)
        assertEquals(spec, ladder[0])
        assertEquals(spec.width, ladder[1].width)
        assertTrue(ladder[1].bitRate < ladder[0].bitRate)
        assertTrue(ladder[2].width < ladder[1].width)
        assertTrue(ladder[2].height < ladder[1].height)
        assertEquals(0, ladder[2].width % 2)
        assertEquals(0, ladder[2].height % 2)
        ladder.forEach {
            assertEquals(10_000L, it.durationMs)
            assertEquals(30, it.fps)
        }
    }

    @Test
    fun `encoder failure falls back, audio failure does not retry`() = runBlocking {
        val spec = ExportPolicy.motionPhotoSpec(PosterRatio.STORY_9_16)
        var attempts = 0
        val result = ExportPolicy.runWithFallback(spec) { attempt, _ ->
            attempts++
            if (attempt < 2) {
                throw ShareExportException(ShareExportError.ENCODER_FAILED)
            }
            "ok-$attempt"
        }
        assertEquals("ok-2", result)
        assertEquals(3, attempts)

        attempts = 0
        try {
            ExportPolicy.runWithFallback(spec) { _, _ ->
                attempts++
                throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE)
            }
            fail("expected AUDIO_UNAVAILABLE")
        } catch (failure: ShareExportException) {
            assertEquals(ShareExportError.AUDIO_UNAVAILABLE, failure.error)
        }
        assertEquals(1, attempts)
    }

    @Test
    fun `exhausted ladder throws the last failure`() = runBlocking {
        val spec = ExportPolicy.motionPhotoSpec(PosterRatio.SQUARE_1_1)
        var failures = 0
        try {
            ExportPolicy.runWithFallback(
                spec,
                onFailure = { _, _, _ -> failures++ },
            ) { _, _ -> throw ShareExportException(ShareExportError.INVALID_OUTPUT) }
            fail("expected INVALID_OUTPUT")
        } catch (failure: ShareExportException) {
            assertEquals(ShareExportError.INVALID_OUTPUT, failure.error)
        }
        assertEquals(3, failures)
    }

    @Test
    fun `macroblock padded dimensions accepted, wrong canvas rejected`() {
        val spec = LyricVideoSpec(864, 1080, fps = 24, bitRate = 2_000_000, durationMs = 10_000)
        assertTrue(ExportPolicy.dimensionsAcceptable(864, 1080, spec))
        // MediaTek-style padded height 1080 -> 1088 must not fail export.
        assertTrue(ExportPolicy.dimensionsAcceptable(864, 1088, spec))
        assertTrue(
            ExportPolicy.dimensionsAcceptable(864, 1088, spec, cropWidth = 864, cropHeight = 1080),
        )
        assertFalse(
            ExportPolicy.dimensionsAcceptable(864, 1088, spec, cropWidth = 864, cropHeight = 720),
        )
        assertFalse(ExportPolicy.dimensionsAcceptable(720, 1280, spec))
        assertFalse(ExportPolicy.dimensionsAcceptable(864, 720, spec))
        assertFalse(ExportPolicy.dimensionsAcceptable(880, 1080, spec))
    }

    @Test
    fun `poster quality fps duration options change the spec`() {
        val story1080 = ExportPolicy.posterVideoSpec(
            PosterRatio.STORY_9_16, ExportPolicy.PosterQuality.P1080, fps = 30,
            durationMs = 10_000,
        )
        assertEquals(1080, story1080.width)
        assertEquals(1920, story1080.height)
        assertEquals(30, story1080.fps)
        assertEquals(300, story1080.frames)

        val story720 = ExportPolicy.posterVideoSpec(
            PosterRatio.STORY_9_16, ExportPolicy.PosterQuality.P720, fps = 24,
            durationMs = 8_000,
        )
        assertEquals(720, story720.width)
        assertEquals(1280, story720.height)
        assertTrue(story720.bitRate < story1080.bitRate)

        val wide60 = ExportPolicy.posterVideoSpec(
            PosterRatio.WIDE_16_9, ExportPolicy.PosterQuality.P1080, fps = 60,
            durationMs = 15_000,
        )
        assertEquals(1920, wide60.width)
        assertEquals(1080, wide60.height)
        assertEquals(60, wide60.fps)
        assertEquals(900, wide60.frames)

        val portrait = ExportPolicy.posterVideoSpec(
            PosterRatio.PORTRAIT_4_5, ExportPolicy.PosterQuality.P1080, fps = 30,
            durationMs = 12_000,
        )
        assertEquals(1080, portrait.width)
        assertEquals(1350, portrait.height)
    }

    @Test
    fun `motion photo is a short seamless loop spec`() {
        val motion = ExportPolicy.motionPhotoSpec(PosterRatio.STORY_9_16)
        assertEquals(720, motion.width)
        assertEquals(1280, motion.height)
        assertEquals(3_000L, motion.durationMs)
        assertEquals(30, motion.fps)
        // Phase completes exactly one cycle so the loop is seamless.
        assertEquals(0f, ExportPolicy.posterPhase(0, 3_000, seamlessLoop = true), 0.001f)
        assertEquals(
            (Math.PI * 2).toFloat(),
            ExportPolicy.posterPhase(3_000, 3_000, seamlessLoop = true),
            0.001f,
        )
    }

    @Test
    fun `artwork sample size is power of two and bounded`() {
        assertEquals(1, ExportPolicy.sampleSize(800, 800, 1024))
        assertEquals(2, ExportPolicy.sampleSize(2400, 2400, 1024))
        assertEquals(4, ExportPolicy.sampleSize(4800, 4800, 1024))
        assertEquals(1, ExportPolicy.sampleSize(0, 0, 1024))
        assertEquals(1, ExportPolicy.sampleSize(4000, 100, 1024))
    }

    @Test
    fun `image format extensions and mime types`() {
        assertEquals("png", ExportPolicy.PosterImageFormat.PNG.extension)
        assertEquals("image/png", ExportPolicy.PosterImageFormat.PNG.mimeType)
        assertEquals("jpg", ExportPolicy.PosterImageFormat.JPEG.extension)
        assertEquals("image/jpeg", ExportPolicy.PosterImageFormat.JPEG.mimeType)
    }
}
