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
    fun `active block anchors near top by measured height`() {
        // Verdict 2026-12-29 19:12: active line far too low.
        // scrollToItem offsets are relative to the content-padding
        // start, so item top = topPadding - offset. Anchor centre
        // = 20% of a 1000px viewport = 200px (reference 2027-01-01:
        // active line syncs near the TOP, not middle/bottom).
        // h=100: top 150, offset = 312 - 150 = 162 (312 = 120dp
        // at density 2.6, the user's Redmi class).
        assertEquals(162, LyricsMotion.anchorScrollOffsetPx(1000, 100, 312))
        // h=300 (multi-line + translation block): top 50.
        assertEquals(262, LyricsMotion.anchorScrollOffsetPx(1000, 300, 312))
        // h=600: top -100.
        assertEquals(412, LyricsMotion.anchorScrollOffsetPx(1000, 600, 312))
        // No padding: offset is just -desiredTop.
        assertEquals(-150, LyricsMotion.anchorScrollOffsetPx(1000, 100, 0))
    }

    @Test
    fun `distance zero is full white and sharp`() {
        assertEquals(1f, LyricsMotion.alphaFor(0))
        assertEquals(1f, LyricsMotion.alphaFor(0, dimOthers = false))
        assertEquals(0f, LyricsMotion.blurDpFor(0))
        assertEquals(1f, LyricsMotion.scaleFor(0))
    }
}
