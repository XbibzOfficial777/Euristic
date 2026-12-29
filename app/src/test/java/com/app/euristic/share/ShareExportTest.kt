package com.app.euristic.share

import com.app.euristic.lyrics.LyricLine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareExportTest {

    @Test
    fun `video spec matches aspect ratios with even dimensions`() {
        val expected = mapOf(
            ShareAspect.STATUS_9_16 to (720 to 1280),
            ShareAspect.POST_4_5 to (864 to 1080),
            ShareAspect.SQUARE_1_1 to (960 to 960),
            ShareAspect.WIDE_16_9 to (1280 to 720),
        )
        expected.forEach { (aspect, size) ->
            val spec = ShareRender.videoSpec(LyricShareConfig(aspect = aspect))
            assertEquals(size.first, spec.width)
            assertEquals(size.second, spec.height)
            assertEquals(0, spec.width % 2)
            assertEquals(0, spec.height % 2)
            // Exported ratio must equal the editor ratio.
            assertEquals(
                aspect.imageWidth.toFloat() / aspect.imageHeight,
                spec.width.toFloat() / spec.height,
                0.01f,
            )
        }
    }

    @Test
    fun `frame timestamps are exact and monotonic`() {
        val spec = ShareRender.videoSpec(LyricShareConfig(durationMs = 12_000L))
        assertEquals(24, spec.fps)
        assertEquals(288, spec.frames)
        assertEquals(0L, spec.framePtsUs(0))
        assertEquals(41_666L, spec.framePtsUs(1))
        assertEquals(12_000_000L, spec.framePtsUs(spec.frames))
        val pts = (0 until spec.frames).map { spec.framePtsUs(it) }
        assertTrue(pts.zipWithNext().all { (a, b) -> b > a })
        assertEquals(12_000L, spec.framePositionMs(spec.frames))
    }

    @Test
    fun `config normalization clamps duration clip and highlight`() {
        val config = LyricShareConfig(
            highlightIndex = 99, clipStartMs = -5, durationMs = 999_000, textScale = 9f,
        ).normalized(lineCount = 3)
        assertEquals(2, config.highlightIndex)
        assertEquals(0L, config.clipStartMs)
        assertEquals(LyricShareConfig.MAX_DURATION_MS, config.durationMs)
        assertEquals(1.4f, config.textScale)
        assertEquals(
            LyricShareConfig.MIN_DURATION_MS,
            LyricShareConfig(durationMs = 10).normalized(1).durationMs,
        )
    }

    @Test
    fun `active line follows clip timings`() {
        val lines = listOf(
            LyricLine(10_000, 13_000, "one"),
            LyricLine(13_000, 16_000, "two"),
            LyricLine(20_000, 23_000, "three"),
        )
        assertEquals(-1, ShareRender.activeLineIndex(lines, 5_000))
        assertEquals(0, ShareRender.activeLineIndex(lines, 10_000))
        assertEquals(1, ShareRender.activeLineIndex(lines, 15_999))
        assertEquals(1, ShareRender.activeLineIndex(lines, 19_000)) // gap keeps anchor
        assertEquals(2, ShareRender.activeLineIndex(lines, 99_000))
        assertEquals(-1, ShareRender.activeLineIndex(emptyList(), 0))
    }

    @Test
    fun `lyric window scrolls with the active line and full song fits`() {
        val lines = (0 until 40).map { LyricLine(it * 3000L, it * 3000L + 2800, "l$it") }
        assertEquals(0, ShareRender.lyricWindow(lines, 0, 8).first)
        val mid = ShareRender.lyricWindow(lines, 20, 8)
        assertTrue(20 in mid && mid.first > 0)
        val end = ShareRender.lyricWindow(lines, 39, 8)
        assertEquals(39, end.last)
        // A 4-minute song is a legal export duration (no 30s cap), and
        // long exports drop fps so encoding stays feasible.
        val full = ShareRender.videoSpec(LyricShareConfig(durationMs = 240_000L))
        assertEquals(240_000L, full.durationMs)
        assertEquals(12, full.fps)
    }

    @Test
    fun `synthesized timings spread plain lines over the clip`() {
        val lines = ShareRender.synthesizeTimings(listOf("a", "", "b", "c"), 5_000, 12_000)
        assertEquals(3, lines.size)
        assertEquals(5_000L, lines.first().startMs)
        assertEquals(17_000L, lines.last().endMs)
        assertTrue(ShareRender.synthesizeTimings(emptyList(), 0, 12_000).isEmpty())
    }

    @Test
    fun `rgb to yuv limited range anchors`() {
        val black = ShareRender.rgbToYuv(0, 0, 0)
        assertEquals(16, black[0])
        assertEquals(128, black[1])
        assertEquals(128, black[2])
        val white = ShareRender.rgbToYuv(255, 255, 255)
        assertEquals(235, white[0])
        assertEquals(128, white[1])
        assertEquals(128, white[2])
        val red = ShareRender.rgbToYuv(255, 0, 0)
        assertTrue(red[0] in 60..90)
        assertTrue(red[2] > 200) // strong V for red
    }

    @Test
    fun `file provider paths cover the share export directory`() {
        // Regression: exports are written to cacheDir/share, so file_paths.xml
        // must declare that cache-path or getUriForFile throws on share.
        val candidates = listOf(
            File("src/main/res/xml/file_paths.xml"),
            File("app/src/main/res/xml/file_paths.xml"),
        )
        val xml = candidates.firstOrNull { it.isFile }?.readText()
            ?: throw AssertionError("file_paths.xml not found from ${File(".").absolutePath}")
        assertTrue(xml.contains("<cache-path"))
        assertTrue(xml.contains("path=\"share/\""))
    }
}
