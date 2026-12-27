package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistExportTest {

    private val ytSong = Song(
        id = "abc123", title = "Matimuda", artist = "Jenny",
        album = "Manifesto", durationMs = 303_000, source = SongSource.YOUTUBE,
    )
    private val localSong = Song(
        id = "local-1", title = "Lagu Lokal", artist = "Artis",
        durationMs = 0, source = SongSource.LOCAL,
        localUri = "content://media/external/audio/media/42",
    )
    private val playlist = Playlist(
        id = "pl1", name = "berobat", songs = listOf(ytSong, localSong),
    )

    @Test
    fun `m3u export has header extinf and playable references`() {
        val m3u = playlistToM3u(playlist)
        assertTrue(m3u.startsWith("#EXTM3U\n#PLAYLIST:berobat\n"))
        assertTrue(m3u.contains("#EXTINF:303,Jenny - Matimuda"))
        assertTrue(m3u.contains("#EXTALB:Manifesto"))
        assertTrue(m3u.contains("https://music.youtube.com/watch?v=abc123"))
        // Unknown duration exports as -1; local songs keep their URI.
        assertTrue(m3u.contains("#EXTINF:-1,Artis - Lagu Lokal"))
        assertTrue(m3u.contains("content://media/external/audio/media/42"))
        assertTrue(m3u.contains("#EXT-X-EURISTIC-ID:abc123"))
    }

    @Test
    fun `m3u export flattens newlines in metadata`() {
        val messy = playlist.copy(
            name = "a\nb",
            songs = listOf(ytSong.copy(title = "x\ny", artist = "p\rq")),
        )
        val lines = playlistToM3u(messy).lines().filter { it.isNotBlank() }
        assertEquals("#PLAYLIST:a b", lines[1])
        assertTrue(lines.any { it == "#EXTINF:303,p q - x y" })
    }

    @Test
    fun `public link only for constructible origins`() {
        assertEquals(
            "https://music.youtube.com/playlist?list=PLx",
            playlistPublicLink(
                playlist.copy(origin = "YOUTUBE_MUSIC", sourcePlaylistId = "PLx"),
            ),
        )
        assertEquals(
            "https://open.spotify.com/playlist/sp1",
            playlistPublicLink(
                playlist.copy(origin = "SPOTIFY", sourcePlaylistId = "sp1"),
            ),
        )
        // Local and Apple (needs a slug we do not store) get no fake link.
        assertEquals("", playlistPublicLink(playlist))
        assertEquals(
            "",
            playlistPublicLink(
                playlist.copy(origin = "APPLE_MUSIC", sourcePlaylistId = "pl.x"),
            ),
        )
    }

    @Test
    fun `share text lists name link and numbered songs`() {
        val text = playlistShareText(
            playlist.copy(origin = "SPOTIFY", sourcePlaylistId = "sp1"),
        )
        assertEquals(
            "berobat\nhttps://open.spotify.com/playlist/sp1\n" +
                "1. Matimuda — Jenny\n2. Lagu Lokal — Artis",
            text,
        )
    }

    @Test
    fun `export file name is sanitized m3u8`() {
        assertEquals("berobat.m3u8", playlistExportFileName(playlist))
        assertEquals(
            "a b c.m3u8",
            playlistExportFileName(playlist.copy(name = "a/b:c")),
        )
        assertEquals(
            "playlist.m3u8",
            playlistExportFileName(playlist.copy(name = "///")),
        )
    }

    @Test
    fun `pinned playlists sort first stably`() {
        val a = Playlist(id = "a", name = "A")
        val b = Playlist(id = "b", name = "B")
        val c = Playlist(id = "c", name = "C")
        val d = Playlist(id = "d", name = "D")
        assertEquals(
            listOf(b, d, a, c),
            sortPinnedFirst(listOf(a, b, c, d), setOf("b", "d")),
        )
        assertEquals(
            listOf(a, b, c, d),
            sortPinnedFirst(listOf(a, b, c, d), emptySet()),
        )
        assertEquals(
            listOf(a, b, c, d),
            sortPinnedFirst(listOf(a, b, c, d), setOf("missing")),
        )
    }
}
