package com.app.euristic.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTimingTest {
    private fun result() = LyricsResult(
        lines = listOf(
            LyricLine(10_000, 14_000, "[Am]Menari-nari [G]tawamu",
                listOf(LyricWord("Menari-nari", 10_000, 12_000))),
            LyricLine(14_000, 18_000, "Mengisi hari"),
        ),
        sync = LyricsSync.LINE,
        provider = "Test",
    )

    @Test fun chordsExtractedAndStripped() {
        assertEquals(listOf("Am", "G"), LyricsTiming.chordsOf("[Am]Menari [G]tawamu"))
        assertEquals("Menari tawamu", LyricsTiming.stripChords("[Am]Menari [G]tawamu"))
        // LRC timestamps / metadata are not chords.
        assertTrue(LyricsTiming.chordsOf("[00:10.00][ti:Judul]halo").isEmpty())
    }

    @Test fun positiveOffsetLightsLineEarlier() {
        val adjusted = LyricsTiming.adjust(result(), 500, emptyMap())
        assertEquals(9_500, adjusted.lines[0].startMs)
        assertEquals(9_500, adjusted.lines[0].words[0].startMs)
        assertEquals(listOf("Am", "G"), adjusted.lines[0].chords)
        assertEquals("Menari-nari tawamu", adjusted.lines[0].text)
    }

    @Test fun perLineCorrectionOnlyMovesThatLine() {
        val adjusted = LyricsTiming.adjust(result(), 0, mapOf(1 to 1_000L))
        assertEquals(10_000, adjusted.lines.first { it.text.contains("Menari") }.startMs)
        assertEquals(13_000, adjusted.lines.first { it.text.contains("Mengisi") }.startMs)
    }

    @Test fun offsetCsvRoundTrip() {
        var csv = LyricsTiming.withOffset("", "song1", 350)
        csv = LyricsTiming.withOffset(csv, "song2", -200)
        assertEquals(mapOf("song1" to 350L, "song2" to -200L), LyricsTiming.parseOffsets(csv))
        csv = LyricsTiming.withOffset(csv, "song1", 0)
        assertEquals(mapOf("song2" to -200L), LyricsTiming.parseOffsets(csv))
    }

    @Test fun lineCorrectionCsvRoundTrip() {
        var csv = LyricsTiming.withLineCorrection("", "song1", 3, 420)
        csv = LyricsTiming.withLineCorrection(csv, "song1", 4, -100)
        assertEquals(
            mapOf("song1" to mapOf(3 to 420L, 4 to -100L)),
            LyricsTiming.parseLineCorrections(csv),
        )
        csv = LyricsTiming.withLineCorrection(csv, "song1", 3, 0)
        assertEquals(mapOf("song1" to mapOf(4 to -100L)), LyricsTiming.parseLineCorrections(csv))
    }

    @Test fun latinDetection() {
        assertTrue(LyricsTiming.isLatin("Menari-nari tawamu kembali"))
        assertFalse(LyricsTiming.isLatin("こんにちは世界これは歌です"))
    }

    @Test fun customLyricsLrcAndPlain() {
        val lrc = LyricsTiming.parseCustom("[00:10.00][Am]Halo dunia", "Tulis sendiri")
        assertEquals(LyricsSync.LINE, lrc?.sync)
        val plain = LyricsTiming.parseCustom("Halo\ndunia", "Tulis sendiri")
        assertEquals(LyricsSync.PLAIN, plain?.sync)
        assertEquals(null, LyricsTiming.parseCustom("   ", "Tulis sendiri"))
    }
}
