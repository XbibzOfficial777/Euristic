package com.app.euristic.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDataTest {

    // ---- download resume ----

    @Test
    fun `resume range header and decisions`() {
        assertNull(DownloadResumePolicy.rangeHeader(0))
        assertEquals("bytes=12345-", DownloadResumePolicy.rangeHeader(12345))

        assertEquals(
            DownloadResumePolicy.Action.APPEND,
            DownloadResumePolicy.decide(206, 1000, "bytes 1000-1999/5000"),
        )
        assertEquals(
            DownloadResumePolicy.Action.RESTART,
            DownloadResumePolicy.decide(206, 1000, "bytes 0-1999/5000"),
        )
        assertEquals(
            DownloadResumePolicy.Action.RESTART,
            DownloadResumePolicy.decide(200, 1000, null),
        )
        assertEquals(
            DownloadResumePolicy.Action.COMPLETE,
            DownloadResumePolicy.decide(416, 5000, null),
        )
        assertEquals(
            DownloadResumePolicy.Action.FAIL,
            DownloadResumePolicy.decide(416, 0, null),
        )
        assertEquals(
            DownloadResumePolicy.Action.FAIL,
            DownloadResumePolicy.decide(403, 1000, null),
        )
    }

    @Test
    fun `content range parsing and progress`() {
        assertEquals(Triple(1000L, 1999L, 5000L), DownloadResumePolicy.parseContentRange("bytes 1000-1999/5000"))
        assertEquals(Triple(0L, 99L, -1L), DownloadResumePolicy.parseContentRange("bytes 0-99/*"))
        assertNull(DownloadResumePolicy.parseContentRange("nonsense"))
        assertNull(DownloadResumePolicy.parseContentRange(null))
        assertEquals(0.5f, DownloadResumePolicy.progressFraction(50, 100), 0.001f)
        assertEquals(0f, DownloadResumePolicy.progressFraction(50, -1), 0.001f)
        assertEquals(1f, DownloadResumePolicy.progressFraction(150, 100), 0.001f)
    }

    @Test
    fun `download file name is filesystem safe and stable`() {
        assertEquals("abc123.audio", downloadFileName("abc123"))
        assertEquals("a_b_c.audio", downloadFileName("a/b:c"))
    }

    // ---- quality label / video policy ----

    @Test
    fun `quality label and code from mime and bitrate`() {
        assertEquals(
            "OPUS · 160 kbps · 48 kHz",
            StreamQuality.label("audio/webm; codecs=\"opus\"", 160_000, 48_000),
        )
        assertEquals("AAC · 128 kbps", StreamQuality.label("audio/mp4; codecs=\"mp4a.40.2\"", 128_000))
        assertEquals("quality_clear", StreamQuality.code("audio/webm; codecs=\"opus\"", 160_000))
        assertEquals("quality_data_saver", StreamQuality.code("audio/webm; codecs=\"opus\"", 48_000))
        assertEquals("quality_lossless", StreamQuality.code("audio/flac", 900_000))
        assertEquals("FLAC · 1411 kbps · 44.1 kHz", StreamQuality.localLabel("flac", 1_411_000, 44_100))
        assertEquals("opus", StreamQuality.codecOf("audio/webm; codecs=\"opus\""))
        assertEquals("aac", StreamQuality.codecOf("audio/mp4; codecs=\"mp4a.40.2\""))
    }

    @Test
    fun `video never auto enables on metered but user toggle wins`() {
        assertFalse(StreamQuality.videoAllowed(metered = true, userInitiated = false))
        assertTrue(StreamQuality.videoAllowed(metered = true, userInitiated = true))
        assertTrue(StreamQuality.videoAllowed(metered = false, userInitiated = false))
    }

    // ---- local file policy ----

    @Test
    fun `local audio detection and filename metadata`() {
        assertTrue(LocalFilePolicy.isAudioFile("song.flac", null))
        assertTrue(LocalFilePolicy.isAudioFile("song", "audio/flac"))
        assertFalse(LocalFilePolicy.isAudioFile("cover.jpg", "image/jpeg"))
        assertTrue(LocalFilePolicy.isFlac("song.FLAC", null))
        assertEquals("Judul Lagu", LocalFilePolicy.titleFromFileName("01 - Artis - Judul Lagu.flac"))
        assertEquals("Artis", LocalFilePolicy.artistFromFileName("01 - Artis - Judul Lagu.flac"))
        assertEquals("Plain Name", LocalFilePolicy.titleFromFileName("Plain Name.mp3"))
        assertEquals(
            LocalFilePolicy.safSongId("content://x/1"),
            LocalFilePolicy.safSongId("content://x/1"),
        )
        assertTrue(LocalFilePolicy.safSongId("content://x/1").startsWith("saf:"))
    }

    // ---- renderer parser: endpoint classification, strict songs, continuation ----

    private fun runJson(text: String, pageType: String? = null, browseId: String? = null): JSONObject {
        val run = JSONObject().put("text", text)
        if (pageType != null || browseId != null) {
            val browse = JSONObject().put("browseId", browseId ?: "")
            if (pageType != null) {
                browse.put(
                    "browseEndpointContextSupportedConfigs",
                    JSONObject().put(
                        "browseEndpointContextMusicConfig",
                        JSONObject().put("pageType", pageType),
                    ),
                )
            }
            run.put("navigationEndpoint", JSONObject().put("browseEndpoint", browse))
        }
        return run
    }

    @Test
    fun `subtitle runs classified by endpoint not position`() {
        val runs = JSONArray()
            .put(runJson("Lagu"))
            .put(runJson(" • "))
            .put(runJson("Albumku", "MUSIC_PAGE_TYPE_ALBUM", "MPREb_1"))
            .put(runJson(" • "))
            .put(runJson("Artisku", "MUSIC_PAGE_TYPE_ARTIST", "UC123"))
            .put(runJson(" • "))
            .put(runJson("3:45"))
            .put(runJson(" • "))
            .put(runJson("2024"))
        val classified = RendererParser.classifyRuns(runs)
        assertEquals("Artisku", classified.artist)
        assertEquals("Albumku", classified.album)
        assertEquals(225_000L, classified.durationMs)
        assertEquals("2024", classified.year)
        assertEquals("UC123", classified.artistBrowseId)
        assertEquals("MPREb_1", classified.albumBrowseId)
    }

    @Test
    fun `collect songs is strict about watch endpoints`() {
        val songItem = JSONObject().put(
            "musicResponsiveListItemRenderer",
            JSONObject()
                .put(
                    "flexColumns",
                    JSONArray()
                        .put(
                            JSONObject().put(
                                "musicResponsiveListItemFlexColumnRenderer",
                                JSONObject().put(
                                    "text",
                                    JSONObject().put("runs", JSONArray().put(runJson("Judul"))),
                                ),
                            ),
                        )
                        .put(
                            JSONObject().put(
                                "musicResponsiveListItemFlexColumnRenderer",
                                JSONObject().put(
                                    "text",
                                    JSONObject().put(
                                        "runs",
                                        JSONArray()
                                            .put(runJson("Artis", "MUSIC_PAGE_TYPE_ARTIST", "UC1"))
                                            .put(runJson(" • "))
                                            .put(runJson("4:00")),
                                    ),
                                ),
                            ),
                        ),
                )
                .put("playlistItemData", JSONObject().put("videoId", "vid123")),
        )
        val albumItem = JSONObject().put(
            "musicResponsiveListItemRenderer",
            JSONObject().put(
                "flexColumns",
                JSONArray().put(
                    JSONObject().put(
                        "musicResponsiveListItemFlexColumnRenderer",
                        JSONObject().put(
                            "text",
                            JSONObject().put(
                                "runs",
                                JSONArray().put(runJson("Album Saja", "MUSIC_PAGE_TYPE_ALBUM", "MPREb_2")),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val root = JSONObject().put("contents", JSONArray().put(songItem).put(albumItem))
        val songs = RendererParser.collectSongs(root)
        assertEquals(songs.toString(), 1, songs.size)
        assertEquals("vid123", songs[0].id)
        assertEquals("Artis", songs[0].artist)
        assertEquals(240_000L, songs[0].durationMs)

        val albums = RendererParser.collectEntries(root, BrowseEntry.Kind.ALBUM)
        assertEquals(1, albums.size)
        assertEquals("MPREb_2", albums[0].id)
    }

    @Test
    fun `continuation found in both wire formats`() {
        val modern = JSONObject().put(
            "continuationItemRenderer",
            JSONObject().put(
                "continuationEndpoint",
                JSONObject().put(
                    "continuationCommand",
                    JSONObject().put("token", "TOKEN_MODERN"),
                ),
            ),
        )
        assertEquals("TOKEN_MODERN", RendererParser.findContinuation(modern))

        val legacy = JSONObject().put(
            "continuations",
            JSONArray().put(
                JSONObject().put(
                    "nextContinuationData",
                    JSONObject().put("continuation", "TOKEN_LEGACY"),
                ),
            ),
        )
        assertEquals("TOKEN_LEGACY", RendererParser.findContinuation(legacy))
        assertNull(RendererParser.findContinuation(JSONObject()))
    }

    @Test
    fun `artwork resize for data saver and auto`() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w256-h256",
            RendererParser.resizeArtwork("https://lh3.googleusercontent.com/abc=w720-h720", 256),
        )
        assertEquals(
            "https://i.ytimg.com/vi/xyz/mqdefault.jpg",
            RendererParser.resizeArtwork("https://i.ytimg.com/vi/xyz/hqdefault.jpg", 256),
        )
        assertEquals(
            "https://example.com/cover.jpg",
            RendererParser.resizeArtwork("https://example.com/cover.jpg", 256),
        )
    }

    @Test
    fun `login cookie detection`() {
        assertTrue(InnerTube.isLoggedInCookie("SAPISID=abc; HSID=x"))
        assertTrue(InnerTube.isLoggedInCookie("__Secure-3PAPISID=abc"))
        assertFalse(InnerTube.isLoggedInCookie("HSID=x"))
        assertFalse(InnerTube.isLoggedInCookie(null))
        assertFalse(InnerTube.isLoggedInCookie(""))
    }
}
