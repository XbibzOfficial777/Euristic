package com.app.euristic.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Score bands documented on [TrackMatch.score]: >= 70 confident,
 * 55..69 review, below 55 no match.
 */
class TrackMatchTest {

    private fun track(title: String, artist: String, durationMs: Long = 0L) =
        ImportTrackLike(title, artist, durationMs)

    // ---- normalize ----

    @Test
    fun `normalize lowercases and strips parenthesised and bracketed parts`() {
        assertEquals("midnight city", TrackMatch.normalize("Midnight City (Official Video)"))
        assertEquals("midnight city", TrackMatch.normalize("Midnight City [Remix]"))
        assertEquals("song", TrackMatch.normalize("Song (feat. Guest)"))
        assertEquals("song title", TrackMatch.normalize("  Song   Title  "))
    }

    @Test
    fun `normalize removes feat markers but keeps the featured name`() {
        assertEquals("song guest", TrackMatch.normalize("Song feat. Guest"))
        assertEquals("song guest", TrackMatch.normalize("Song feat Guest"))
        assertEquals("song guest", TrackMatch.normalize("Song ft. Guest"))
        assertEquals("song guest", TrackMatch.normalize("Song Featuring Guest"))
    }

    @Test
    fun `normalize turns punctuation into spaces`() {
        assertEquals("don t stop", TrackMatch.normalize("Don't Stop!"))
        assertEquals("rock roll", TrackMatch.normalize("Rock & Roll"))
        assertEquals("", TrackMatch.normalize("!!!"))
        assertEquals("", TrackMatch.normalize(""))
    }

    // ---- confident matches ----

    @Test
    fun `identical title artist and duration scores 100`() {
        val score = TrackMatch.score(
            track("Midnight City", "The Band", 180_000),
            track("Midnight City", "The Band", 180_000),
        )
        assertEquals(100, score)
    }

    @Test
    fun `parenthesised suffixes do not hurt an exact match`() {
        val score = TrackMatch.score(
            track("Midnight City (Official Audio)", "The Band", 180_000),
            track("midnight city", "the band", 181_000),
        )
        assertEquals(100, score)
        assertTrue(score >= 70)
    }

    @Test
    fun `feat credit in the title still matches confidently`() {
        // Title tokens {song,title,guest} vs {song,title}: 2/3 * 55 = 36.67,
        // + 30 artist + 15 duration, no exact-title bonus -> 81.
        val score = TrackMatch.score(
            track("Song Title feat. Guest", "The Band", 180_000),
            track("Song Title", "The Band", 180_000),
        )
        assertEquals(81, score)
        assertTrue(score >= 70)
    }

    @Test
    fun `partial title with same artist and duration is confident`() {
        // Title jaccard 2/3 * 55 = 36.67 + 30 + 15 = 81.67 -> 81.
        val score = TrackMatch.score(
            track("Midnight City Lights", "The Band", 180_000),
            track("Midnight City", "The Band", 180_000),
        )
        assertEquals(81, score)
    }

    @Test
    fun `exact match with unknown duration loses only the duration share`() {
        // 55 title + 30 artist + 7.5 unknown-duration + 5 exact bonus = 97.5 -> 97.
        val score = TrackMatch.score(
            track("Midnight City", "The Band"),
            track("Midnight City", "The Band", 180_000),
        )
        assertEquals(97, score)
    }

    // ---- review band (55..69) ----

    @Test
    fun `exact title with different artist and far duration lands in review`() {
        // 55 title + 5 exact bonus, no artist or duration points -> 60.
        val score = TrackMatch.score(
            track("Midnight City Lights", "Artist One", 180_000),
            track("Midnight City Lights", "Other Person", 240_000),
        )
        assertEquals(60, score)
        assertTrue(score in 55..69)
    }

    @Test
    fun `exact title with different artist and unknown duration lands in review`() {
        // 60 as above + 7.5 unknown-duration points = 67.5 -> 67.
        val score = TrackMatch.score(
            track("Midnight City Lights", "Artist One"),
            track("Midnight City Lights", "Other Person"),
        )
        assertEquals(67, score)
        assertTrue(score in 55..69)
    }

    // ---- no match ----

    @Test
    fun `completely different tracks score zero`() {
        val score = TrackMatch.score(
            track("Alpha Beta", "Artist One", 180_000),
            track("Gamma Delta", "Other Person", 300_000),
        )
        assertEquals(0, score)
        assertTrue(score < 55)
    }

    @Test
    fun `same artist alone is not a match`() {
        // Title jaccard 1/5 * 55 = 11 + 30 artist + 7.5 unknown duration = 48.5 -> 48.
        val score = TrackMatch.score(
            track("Alpha Beta Gamma", "The Band"),
            track("Alpha Delta Epsilon", "The Band"),
        )
        assertEquals(48, score)
        assertTrue(score < 55)
    }

    @Test
    fun `empty titles and artists do not match`() {
        val score = TrackMatch.score(track("", ""), track("Midnight City", "The Band"))
        assertTrue(score < 55)
    }

    // ---- duration weighting, isolated via exact title + different artist (base 60) ----

    @Test
    fun `duration difference boundaries`() {
        val source = track("Midnight City Lights", "Artist One", 180_000)
        fun scoreWith(candidateDurationMs: Long) =
            TrackMatch.score(source, track("Midnight City Lights", "Other Person", candidateDurationMs))

        assertEquals(75, scoreWith(182_000)) // <= 2s: full 15 points
        assertEquals(72, scoreWith(185_000)) // <= 5s: 0.8 * 15 = 12
        assertEquals(67, scoreWith(190_000)) // <= 10s: 0.5 * 15 = 7.5
        assertEquals(63, scoreWith(200_000)) // <= 20s: 0.25 * 15 = 3.75
        assertEquals(60, scoreWith(201_000)) // > 20s: no duration points
        assertEquals(67, scoreWith(0)) // unknown duration: half points
    }

    @Test
    fun `duration just past a boundary drops to the next tier`() {
        val source = track("Midnight City Lights", "Artist One", 180_000)
        fun scoreWith(candidateDurationMs: Long) =
            TrackMatch.score(source, track("Midnight City Lights", "Other Person", candidateDurationMs))

        assertEquals(72, scoreWith(182_001))
        assertEquals(67, scoreWith(185_001))
        assertEquals(63, scoreWith(190_001))
        assertEquals(60, scoreWith(200_001))
    }

    @Test
    fun `score is clamped to 100 even with every bonus`() {
        val score = TrackMatch.score(
            track("Song", "Artist", 100_000),
            track("Song", "Artist", 100_000),
        )
        assertEquals(100, score)
    }
}
