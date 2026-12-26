package com.app.euristic.data

import com.app.euristic.shared.TrackMatch
import com.app.euristic.shared.TrackRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixture parser/matcher checks for the three import services. */
class ImportMatcherFixtureTest {
    private val importer = PlaylistImporter(InnerTube({ null }, { null }))

    @Test
    fun `exact host validation rejects lookalikes`() {
        assertTrue(importer.isAllowedImportHost("open.spotify.com"))
        assertTrue(importer.isAllowedImportHost("music.apple.com"))
        assertTrue(importer.isAllowedImportHost("music.youtube.com"))
        assertEquals(false, importer.isAllowedImportHost("open.spotify.com.evil.example"))
        assertEquals(false, importer.isAllowedImportHost("spotify.com"))
        assertEquals(false, importer.isAllowedImportHost(null))
    }

    @Test
    fun `matcher scores title artist duration`() {
        val source = TrackRef("Hello World (Official Audio)", "The Artist", 200_000L)
        val exact = TrackRef("Hello World", "The Artist", 201_000L)
        val wrong = TrackRef("Completely Different", "Someone Else", 90_000L)
        assertTrue(TrackMatch.score(source, exact) >= 70)
        assertTrue(TrackMatch.score(source, wrong) < 55)
    }

    @Test
    fun `duplicates across services normalize`() {
        val tracks = listOf(
            ImportTrack("Hello World", "The Artist", "", 200_000L, "USRC12345678"),
            ImportTrack("hello world!", "the artist", "", 200_000L, "USRC12345678"),
            ImportTrack("Other Song", "The Artist"),
        )
        assertEquals(1, importer.countDuplicates(tracks))
    }
}
