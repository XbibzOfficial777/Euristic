package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistImportTest {

    // Construction is pure (two provider lambdas); detectSource/countDuplicates
    // never touch the network or Android.
    private val importer = PlaylistImporter(InnerTube({ null }, { null }))

    private val remoteSong = Song(id = "abc123", title = "Hello World", artist = "The Artist")

    // ---- detectSource ----

    @Test
    fun `detectSource recognises spotify links`() {
        assertEquals(
            ImportSource.SPOTIFY,
            importer.detectSource("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertEquals(ImportSource.SPOTIFY, importer.detectSource("https://spotify.link/abc123"))
        assertEquals(ImportSource.SPOTIFY, importer.detectSource("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))
    }

    @Test
    fun `detectSource recognises apple and youtube links`() {
        assertEquals(
            ImportSource.APPLE,
            importer.detectSource("https://music.apple.com/id/playlist/top/pl.u-abc123"),
        )
        assertEquals(
            ImportSource.YOUTUBE,
            importer.detectSource("https://music.youtube.com/playlist?list=PLabc123"),
        )
        assertEquals(
            ImportSource.YOUTUBE,
            importer.detectSource("https://www.youtube.com/playlist?list=PLabc123"),
        )
        assertEquals(ImportSource.YOUTUBE, importer.detectSource("https://youtu.be/abc123"))
    }

    @Test
    fun `detectSource returns unknown for other text`() {
        assertEquals(ImportSource.UNKNOWN, importer.detectSource("https://example.com/playlist/1"))
        assertEquals(ImportSource.UNKNOWN, importer.detectSource("bukan link sama sekali"))
        assertEquals(ImportSource.UNKNOWN, importer.detectSource(""))
    }

    // ---- countDuplicates ----

    @Test
    fun `countDuplicates counts exact repeats`() {
        val tracks = listOf(
            ImportTrack("Song One", "Artist"),
            ImportTrack("Song Two", "Artist"),
            ImportTrack("Song One", "Artist"),
            ImportTrack("Song One", "Artist"),
        )
        assertEquals(2, importer.countDuplicates(tracks))
    }

    @Test
    fun `countDuplicates matches through case punctuation and parenthesised suffixes`() {
        val tracks = listOf(
            ImportTrack("Song One (Official Audio)", "The Artist"),
            ImportTrack("song one!", "the artist"),
        )
        assertEquals(1, importer.countDuplicates(tracks))
    }

    @Test
    fun `countDuplicates keeps same title by different artists apart`() {
        val tracks = listOf(
            ImportTrack("Song One", "Artist A"),
            ImportTrack("Song One", "Artist B"),
            ImportTrack("Song One feat. Guest", "Artist A"),
        )
        assertEquals(0, importer.countDuplicates(tracks))
        assertEquals(0, importer.countDuplicates(emptyList()))
    }

    // ---- ImportPreview ----

    @Test
    fun `import preview counts only matched tracks`() {
        val preview = ImportPreview(
            name = "My Playlist",
            source = ImportSource.SPOTIFY,
            tracks = listOf(ImportTrack("A", "X"), ImportTrack("B", "Y"), ImportTrack("C", "Z")),
            matched = listOf(
                ImportTrack("A", "X") to remoteSong,
                ImportTrack("B", "Y") to null,
                ImportTrack("C", "Z") to remoteSong,
            ),
            duplicates = 1,
        )
        assertEquals(2, preview.matchedCount)
        assertEquals(1, preview.duplicates)
        assertEquals(ImportSource.SPOTIFY, preview.source)
    }

    // ---- ShareLinks: direct and search URLs ----

    @Test
    fun `youtube share link uses the video id for remote songs`() {
        assertEquals("https://music.youtube.com/watch?v=abc123", ShareLinks.youtube(remoteSong))
    }

    @Test
    fun `youtube share link falls back to search for local and downloaded songs`() {
        val local = remoteSong.copy(source = SongSource.LOCAL)
        val downloaded = remoteSong.copy(source = SongSource.DOWNLOAD)
        val expected = "https://music.youtube.com/search?q=Hello+World+The+Artist"
        assertEquals(expected, ShareLinks.youtube(local))
        assertEquals(expected, ShareLinks.youtube(downloaded))
    }

    @Test
    fun `search urls for other services encode title and artist`() {
        assertEquals(
            "https://open.spotify.com/search/Hello+World+The+Artist",
            ShareLinks.spotify(remoteSong),
        )
        assertEquals(
            "https://music.apple.com/search?term=Hello+World+The+Artist",
            ShareLinks.apple(remoteSong),
        )
        assertEquals(
            "https://deezer.com/search/Hello+World+The+Artist",
            ShareLinks.deezer(remoteSong),
        )
        assertEquals(
            "https://tidal.com/search?q=Hello+World+The+Artist",
            ShareLinks.tidal(remoteSong),
        )
    }

    @Test
    fun `search urls percent encode special characters`() {
        val song = Song(id = "x", title = "Rock & Roll + Soul", artist = "A/B")
        assertEquals(
            "https://open.spotify.com/search/Rock+%26+Roll+%2B+Soul+A%2FB",
            ShareLinks.spotify(song),
        )
    }

    @Test
    fun `share text contains title artist and the youtube link`() {
        assertEquals(
            "Hello World — The Artist\nhttps://music.youtube.com/watch?v=abc123",
            ShareLinks.shareText(remoteSong),
        )
    }

    // ---- ShareLinks: extracting a link from shared text ----

    @Test
    fun `extractLink finds a music link inside shared text`() {
        assertEquals(
            "https://open.spotify.com/playlist/abc123?si=xyz",
            ShareLinks.extractLink("Dengerin ini https://open.spotify.com/playlist/abc123?si=xyz ya!"),
        )
        assertEquals(
            "https://music.apple.com/id/playlist/top/pl.u-abc",
            ShareLinks.extractLink("cek https://music.apple.com/id/playlist/top/pl.u-abc"),
        )
        assertEquals(
            "https://youtu.be/abc123",
            ShareLinks.extractLink("https://youtu.be/abc123"),
        )
    }

    @Test
    fun `extractLink skips non music links and trims trailing punctuation`() {
        assertEquals(
            "https://music.youtube.com/playlist?list=PLabc",
            ShareLinks.extractLink(
                "lihat https://example.com/post lalu (https://music.youtube.com/playlist?list=PLabc).",
            ),
        )
        assertEquals(
            "https://open.spotify.com/playlist/abc",
            ShareLinks.extractLink("playlistnya: https://open.spotify.com/playlist/abc,"),
        )
    }

    @Test
    fun `extractLink returns null without a music link`() {
        assertNull(ShareLinks.extractLink("tidak ada link di sini"))
        assertNull(ShareLinks.extractLink("https://example.com/playlist/1"))
        assertNull(ShareLinks.extractLink(""))
    }

    @Test
    fun `decode reverses url encoding and leaves invalid input untouched`() {
        assertEquals("hello world!", ShareLinks.decode("hello+world%21"))
        assertEquals("%zz", ShareLinks.decode("%zz"))
    }
}
