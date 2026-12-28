package com.app.euristic.lyrics

import com.app.euristic.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsFixtureTest {

    @Test
    fun `fixture ids map to word line and plain kinds`() {
        assertEquals(LyricsFixture.Kind.WORD, LyricsFixture.kindForSongId("euristic-fixture"))
        assertEquals(LyricsFixture.Kind.WORD, LyricsFixture.kindForSongId("euristic-fixture-word"))
        assertEquals(LyricsFixture.Kind.LINE, LyricsFixture.kindForSongId("euristic-fixture-line"))
        assertEquals(LyricsFixture.Kind.PLAIN, LyricsFixture.kindForSongId("euristic-fixture-plain"))
        assertNull(LyricsFixture.kindForSongId("some-real-song"))
        assertNull(LyricsFixture.resultForSongId("some-real-song"))
    }

    @Test
    fun `word fixture sweeps per word and labels its source`() {
        val result = LyricsFixture.result(LyricsFixture.Kind.WORD)
        assertEquals(LyricsSync.WORD, result.sync)
        assertEquals("Euristic fixture", result.attribution)
        assertTrue(result.lines.all { it.words.count { word -> !word.isBackground } > 1 })
        val first = result.lines.first()
        val word = first.words.first { !it.isBackground }
        assertEquals(0f, word.fillFractionAt(word.startMs))
        assertEquals(1f, word.fillFractionAt(word.endMs))
        val mid = word.fillFractionAt((word.startMs + word.endMs) / 2)
        assertTrue(mid in 0.4f..0.6f)
        assertEquals(0, result.activeIndexAt(0))
        assertEquals(-1, LyricsFixture.result(LyricsFixture.Kind.PLAIN).activeIndexAt(0))
    }

    @Test
    fun `fixture has an instrumental gap with filling dots`() {
        val result = LyricsFixture.result(LyricsFixture.Kind.WORD)
        val gapStart = result.lines[3].endMs
        val gapEnd = result.lines[4].startMs
        assertTrue(gapEnd - gapStart >= LyricsResult.MIN_PAUSE_GAP_MS)
        assertEquals(1, result.pauseDotsAt(gapStart))
        assertEquals(3, result.pauseDotsAt(gapEnd - 1))
        assertNull(result.pauseDotsAt(result.lines[0].startMs + 100))
        assertNull(result.pauseDotsAt(gapEnd))
        // The pre-gap line stays the scroll anchor through the gap.
        assertEquals(3, result.activeIndexAt(gapStart + 1_000))
    }

    @Test
    fun `line fixture has no invented word timings and falls back per sentence`() {
        val result = LyricsFixture.result(LyricsFixture.Kind.LINE)
        val line = result.lines.first()
        assertTrue(line.words.isEmpty())
        assertTrue(line.providerWords().isEmpty())
        assertEquals(
            LyricsHighlightMode.LINE,
            line.effectiveHighlight(LyricsHighlightMode.WORD),
        )
        assertTrue(result.highlightFellBack(LyricsHighlightMode.WORD))
    }

    @Test
    fun `word fixture highlights per word only when requested`() {
        val result = LyricsFixture.result(LyricsFixture.Kind.WORD)
        val line = result.lines.first()
        assertTrue(line.hasProviderWordTiming)
        assertEquals(
            LyricsHighlightMode.WORD,
            line.effectiveHighlight(LyricsHighlightMode.WORD),
        )
        assertEquals(
            LyricsHighlightMode.LINE,
            line.effectiveHighlight(LyricsHighlightMode.LINE),
        )
        assertTrue(!result.highlightFellBack(LyricsHighlightMode.WORD))
        assertEquals(LyricsHighlightMode.WORD, lyricsHighlightModeOf("word"))
        assertEquals(LyricsHighlightMode.LINE, lyricsHighlightModeOf("line"))
        assertEquals(LyricsHighlightMode.WORD, lyricsHighlightModeOf(""))
    }

    @Test
    fun `distance styling dims and blurs neighbours`() {
        assertEquals(1f, LyricsMotion.alphaFor(0))
        assertTrue(LyricsMotion.alphaFor(1) > LyricsMotion.alphaFor(2))
        assertTrue(LyricsMotion.alphaFor(2) > LyricsMotion.alphaFor(5))
        assertEquals(0.72f, LyricsMotion.alphaFor(3, dimOthers = false))
        assertEquals(0f, LyricsMotion.blurDpFor(1))
        assertTrue(LyricsMotion.blurDpFor(2) > 0f)
        assertTrue(LyricsMotion.blurDpFor(3) > LyricsMotion.blurDpFor(2))
        // Far lines are alpha-dimmed past visibility; no RenderEffect.
        assertEquals(0f, LyricsMotion.blurDpFor(4))
        assertEquals(1f, LyricsMotion.scaleFor(0))
    }

    @Test
    fun `enhanced lrc repeats shift word timings`() {
        val result = LyricsParser.parseLrc(
            "[00:05.00][00:20.00]<00:05.00>hello <00:05.50>world",
            "test",
        ) ?: throw AssertionError("expected lyrics")
        assertEquals(2, result.lines.size)
        assertEquals(5_000L, result.lines[0].words.first().startMs)
        assertEquals(20_000L, result.lines[1].words.first().startMs)
        assertEquals(20_500L, result.lines[1].words.last().startMs)
    }

    @Test
    fun `lrc line end never bleeds into the next line`() {
        val result = LyricsParser.parseLrc(
            """
            [00:00.00]<00:00.00>long <00:09.00>word
            [00:05.00]next line
            """.trimIndent(),
            "test",
        ) ?: throw AssertionError("expected lyrics")
        assertEquals(5_000L, result.lines[0].endMs)
    }

    @Test
    fun `cache key includes title artist and duration`() {
        val base = Song(id = "abc", title = "Title", artist = "Artist", durationMs = 200_000)
        assertEquals(
            LyricsRepository.cacheKey(base),
            LyricsRepository.cacheKey(base.copy(title = " title ")),
        )
        assertNotEquals(
            LyricsRepository.cacheKey(base),
            LyricsRepository.cacheKey(base.copy(title = "Other")),
        )
        assertNotEquals(
            LyricsRepository.cacheKey(base),
            LyricsRepository.cacheKey(base.copy(artist = "Other")),
        )
        assertNotEquals(
            LyricsRepository.cacheKey(base),
            LyricsRepository.cacheKey(base.copy(durationMs = 201_000)),
        )
        assertNotEquals(
            LyricsRepository.cacheKey(base),
            LyricsRepository.cacheKey(base.copy(id = "xyz")),
        )
    }

    @Test
    fun `negative cache freshness respects ttl`() {
        val ttl = LyricsRepository.NEGATIVE_TTL_MS
        assertTrue(LyricsRepository.negativeFresh(1_000, 1_000 + ttl - 1))
        assertTrue(!LyricsRepository.negativeFresh(1_000, 1_000 + ttl))
        assertTrue(!LyricsRepository.negativeFresh(0, 1_000))
        assertTrue(!LyricsRepository.negativeFresh(2_000, 1_000))
    }
}
