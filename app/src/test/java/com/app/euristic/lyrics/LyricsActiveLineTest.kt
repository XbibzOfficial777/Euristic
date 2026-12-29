package com.app.euristic.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Active-line guarantee (verdict 2026-12-28, screenshot 3:39: every
 * line blurred, no white active line): the last started line stays
 * active through the final gap and past the last timing, and the
 * distance styling keeps distance 0 fully white and sharp.
 */
class LyricsActiveLineTest {

    private val result = LyricsResult(
        lines = listOf(
            LyricLine(0L, 4_000L, "satu"),
            LyricLine(4_000L, 8_000L, "dua"),
            LyricLine(210_000L, 214_000L, "terakhir"),
        ),
        sync = LyricsSync.LINE,
        provider = "test",
    )

    @Test
    fun `last line stays active at and past the final timing`() {
        // 3:39 = 219_000ms, past the last line's end.
        assertEquals(2, result.activeIndexAt(210_000L))
        assertEquals(2, result.activeIndexAt(214_000L))
        assertEquals(2, result.activeIndexAt(219_000L))
        assertEquals(2, result.activeIndexAt(600_000L))
    }

    @Test
    fun `active line stays through instrumental gap`() {
        assertEquals(1, result.activeIndexAt(100_000L))
        assertEquals(0, result.activeIndexAt(0L))
        assertEquals(-1, result.copy(sync = LyricsSync.PLAIN).activeIndexAt(219_000L))
    }

    @Test
    fun `active line centres by measured height`() {
        // Viewport 1000px: item top lands at (1000-h)/2 so the
        // line centre is the viewport centre, tall multi-line +
        // translation items included (verdict 2026-12-29).
        assertEquals(-450, LyricsMotion.centerScrollOffsetPx(1000, 100))
        assertEquals(-350, LyricsMotion.centerScrollOffsetPx(1000, 300))
        assertEquals(-200, LyricsMotion.centerScrollOffsetPx(1000, 600))
    }

    @Test
    fun `distance zero is full white and sharp`() {
        assertEquals(1f, LyricsMotion.alphaFor(0))
        assertEquals(1f, LyricsMotion.alphaFor(0, dimOthers = false))
        assertEquals(0f, LyricsMotion.blurDpFor(0))
        assertEquals(1f, LyricsMotion.scaleFor(0))
    }
}
