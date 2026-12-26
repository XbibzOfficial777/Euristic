package com.app.euristic.data

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class ModelsTest {

    // formatBytes uses the default locale for its decimal separator; pin it so
    // the assertions hold on any CI/device locale.
    private lateinit var previousLocale: Locale

    @Before
    fun pinLocale() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }

    // ---- formatDuration ----

    @Test
    fun `formatDuration shows placeholder for zero and negative durations`() {
        assertEquals("--:--", formatDuration(0))
        assertEquals("--:--", formatDuration(-5_000))
    }

    @Test
    fun `formatDuration formats minutes and seconds`() {
        assertEquals("0:00", formatDuration(999))
        assertEquals("0:01", formatDuration(1_000))
        assertEquals("0:59", formatDuration(59_999))
        assertEquals("1:00", formatDuration(60_000))
        assertEquals("3:07", formatDuration(187_000))
        assertEquals("59:59", formatDuration(3_599_000))
    }

    @Test
    fun `formatDuration adds hours when needed`() {
        assertEquals("1:00:00", formatDuration(3_600_000))
        assertEquals("1:01:01", formatDuration(3_661_000))
        assertEquals("10:00:00", formatDuration(36_000_000))
    }

    // ---- formatBytes ----

    @Test
    fun `formatBytes formats bytes below one kibibyte`() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1023 B", formatBytes(1023))
    }

    @Test
    fun `formatBytes formats kibibytes and mebibytes`() {
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("1024.0 KB", formatBytes(1024L * 1024 - 1))
        assertEquals("1.0 MB", formatBytes(1024L * 1024))
        assertEquals("1.5 MB", formatBytes(1536L * 1024))
    }

    @Test
    fun `formatBytes formats gibibytes with two decimals`() {
        assertEquals("1.00 GB", formatBytes(1024L * 1024 * 1024))
        assertEquals("2.50 GB", formatBytes(2684354560L))
    }

    // ---- Song ----

    @Test
    fun `song json round trip preserves every field`() {
        val song = Song(
            id = "abc123",
            title = "Hello World",
            artist = "The Artist",
            album = "The Album",
            durationMs = 187_000,
            artworkUrl = "https://example.com/art.jpg",
            source = SongSource.DOWNLOAD,
            localUri = "file:///music/hello.mp3",
            isrc = "USRC12345678",
        )

        assertEquals(song, Song.fromJson(song.toJson()))
        assertEquals(song, Song.fromJson(JSONObject(song.toJson().toString())))
    }

    @Test
    fun `song from empty json falls back to defaults`() {
        val song = Song.fromJson(JSONObject("{}"))

        assertEquals("", song.id)
        assertEquals("", song.title)
        assertEquals("", song.artist)
        assertEquals(0L, song.durationMs)
        assertEquals(SongSource.YOUTUBE, song.source)
        assertFalse(song.isLocal)
    }

    @Test
    fun `song with unknown source falls back to youtube`() {
        val song = Song.fromJson(JSONObject("""{"id": "x", "source": "SPOTIFY"}"""))
        assertEquals(SongSource.YOUTUBE, song.source)
    }

    @Test
    fun `only youtube songs are not local`() {
        val base = Song(id = "x", title = "T", artist = "A")
        assertFalse(base.copy(source = SongSource.YOUTUBE).isLocal)
        assertTrue(base.copy(source = SongSource.LOCAL).isLocal)
        assertTrue(base.copy(source = SongSource.DOWNLOAD).isLocal)
    }

    // ---- Playlist / HistoryEntry ----

    @Test
    fun `playlist json round trip preserves songs and metadata`() {
        val playlist = Playlist(
            id = "pl1",
            name = "Favourites",
            songs = listOf(
                Song(id = "a", title = "One", artist = "Artist"),
                Song(id = "b", title = "Two", artist = "Artist", source = SongSource.LOCAL),
            ),
            createdAt = 1_700_000_000_000,
            origin = "spotify",
        )

        assertEquals(playlist, Playlist.fromJson(JSONObject(playlist.toJson().toString())))
    }

    @Test
    fun `playlist artwork is the first non blank song artwork`() {
        val playlist = Playlist(
            id = "pl1",
            name = "Mix",
            songs = listOf(
                Song(id = "a", title = "One", artist = "Artist"),
                Song(id = "b", title = "Two", artist = "Artist", artworkUrl = "https://example.com/b.jpg"),
                Song(id = "c", title = "Three", artist = "Artist", artworkUrl = "https://example.com/c.jpg"),
            ),
        )
        assertEquals("https://example.com/b.jpg", playlist.artworkUrl)
        assertEquals("", Playlist(id = "empty", name = "Empty").artworkUrl)
    }

    @Test
    fun `history entry json round trip and missing song handling`() {
        val entry = HistoryEntry(
            song = Song(id = "a", title = "One", artist = "Artist"),
            playedAt = 1_700_000_000_000,
            playCount = 3,
        )
        assertEquals(entry, HistoryEntry.fromJson(JSONObject(entry.toJson().toString())))

        assertNull(HistoryEntry.fromJson(JSONObject("{}")))

        val defaultCount = HistoryEntry.fromJson(
            JSONObject("""{"song": {"id": "a"}, "playedAt": 42}"""),
        )
        assertEquals(1, defaultCount?.playCount)
        assertEquals(42L, defaultCount?.playedAt)
    }
}
