package com.app.euristic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixture tests for the two user reports: "podcast dicari tidak ada sama
 * sekali" (search only asked for songs and the parser dropped show /
 * episode rows) and "mau lihat video tidak ada" (only muxed formats
 * counted as video, while the working client serves adaptive audio +
 * adaptive video). Shapes mirror the served InnerTube renderers.
 */
class PodcastVideoTest {
    private val innerTube = InnerTube(cookieProvider = { null }, visitorDataProvider = { null })
    private val visionOs = InnerTube.PLAYER_CLIENTS.first { it.name == "VISIONOS" }

    private val searchJson = JSONObject(
        """
        {
          "contents": {"sectionListRenderer": {"contents": [
            {"musicShelfRenderer": {"title": {"runs": [{"text": "Podcast"}]},
              "contents": [
                {"musicResponsiveListItemRenderer": {
                  "flexColumns": [
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [
                      {"text": "Podcast Contoh", "navigationEndpoint": {"browseEndpoint": {
                        "browseId": "MPSPPLcontoh123",
                        "browseEndpointContextSupportedConfigs": {
                          "browseEndpointContextMusicConfig": {
                            "pageType": "MUSIC_PAGE_TYPE_PODCAST_SHOW"}}}}}
                    ]}}},
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [
                      {"text": "Podcast"}, {"text": " • "}, {"text": "Contoh Studio"}
                    ]}}}
                  ],
                  "thumbnail": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [
                    {"url": "https://example.invalid/show.jpg", "width": 544, "height": 544}
                  ]}}}
                }},
                {"musicResponsiveListItemRenderer": {
                  "playlistItemData": {"videoId": "episodeVid1"},
                  "flexColumns": [
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [
                      {"text": "Episode Contoh Satu"}
                    ]}}},
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [
                      {"text": "Episode"}, {"text": " • "}, {"text": "Podcast Contoh"},
                      {"text": " • "}, {"text": "12 Jan 2026"},
                      {"text": " • "}, {"text": "45 mnt"}
                    ]}}}
                  ],
                  "overlay": {"musicItemThumbnailOverlayRenderer": {"content": {
                    "musicPlayButtonRenderer": {"playNavigationEndpoint": {
                      "watchEndpoint": {"videoId": "episodeVid1",
                        "watchEndpointMusicSupportedConfigs": {
                          "watchEndpointMusicConfig": {
                            "musicVideoType": "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"}}}}}}}},
                  "thumbnail": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [
                    {"url": "https://example.invalid/ep1.jpg", "width": 544, "height": 544}
                  ]}}}
                }}
              ]}}
          ]}}
        }
        """.trimIndent(),
    )

    @Test
    fun `podcast show row is a podcast entry, never a song or album`() {
        val shows = RendererParser.collectEntries(searchJson, BrowseEntry.Kind.PODCAST)
        assertEquals(1, shows.size)
        assertEquals("MPSPPLcontoh123", shows[0].id)
        assertEquals("Podcast Contoh", shows[0].title)
        assertTrue(RendererParser.collectEntries(searchJson, BrowseEntry.Kind.ALBUM).isEmpty())
        val songs = RendererParser.collectSongs(searchJson)
        assertEquals(listOf("episodeVid1"), songs.map { it.id })
    }

    @Test
    fun `episode search row is flagged with show date and duration`() {
        val episode = RendererParser.collectSongs(searchJson).single()
        assertTrue(episode.isPodcastEpisode)
        assertEquals("Podcast Contoh", episode.artist)
        assertEquals("12 Jan 2026", episode.publishedText)
        assertEquals(45 * 60_000L, episode.durationMs)
    }

    @Test
    fun `multi row episode on show page parses`() {
        val json = JSONObject(
            """
            {"contents": [
              {"musicMultiRowListItemRenderer": {
                "title": {"runs": [{"text": "Episode Contoh Dua"}]},
                "subtitle": {"runs": [
                  {"text": "5 Jan 2026"}, {"text": " • "}, {"text": "1 jam 23 mnt"}
                ]},
                "description": {"runs": [{"text": "Deskripsi episode."}]},
                "thumbnail": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [
                  {"url": "https://example.invalid/ep2.jpg", "width": 544, "height": 544}
                ]}}},
                "onTap": {"watchEndpoint": {"videoId": "episodeVid2",
                  "watchEndpointMusicSupportedConfigs": {
                    "watchEndpointMusicConfig": {
                      "musicVideoType": "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"}}}}
              }}
            ]}
            """.trimIndent(),
        )
        val episode = RendererParser.collectSongs(json).single()
        assertTrue(episode.isPodcastEpisode)
        assertEquals("episodeVid2", episode.id)
        assertEquals("5 Jan 2026", episode.publishedText)
        assertEquals((60 + 23) * 60_000L, episode.durationMs)
        assertEquals("Deskripsi episode.", episode.description)
    }

    @Test
    fun `two row podcast card is not misclassified as album`() {
        val json = JSONObject(
            """
            {"contents": [
              {"musicTwoRowItemRenderer": {
                "title": {"runs": [{"text": "Podcast Contoh"}]},
                "subtitle": {"runs": [
                  {"text": "Podcast"}, {"text": " • "}, {"text": "Contoh Studio"}
                ]},
                "navigationEndpoint": {"browseEndpoint": {
                  "browseId": "MPSPPLcontoh123",
                  "browseEndpointContextSupportedConfigs": {
                    "browseEndpointContextMusicConfig": {
                      "pageType": "MUSIC_PAGE_TYPE_PODCAST_SHOW"}}}},
                "thumbnailRenderer": {"musicThumbnailRenderer": {"thumbnail": {
                  "thumbnails": [
                    {"url": "https://example.invalid/show.jpg", "width": 544, "height": 544}
                  ]}}}
              }}
            ]}
            """.trimIndent(),
        )
        assertEquals(
            1,
            RendererParser.collectEntries(json, BrowseEntry.Kind.PODCAST).size,
        )
        assertTrue(RendererParser.collectEntries(json, BrowseEntry.Kind.ALBUM).isEmpty())
        assertTrue(RendererParser.collectEntries(json, BrowseEntry.Kind.PLAYLIST).isEmpty())
        assertTrue(RendererParser.collectSongs(json).isEmpty())
    }

    @Test
    fun `episode duration and date text shapes`() {
        assertEquals(45 * 60_000L, RendererParser.parseEpisodeDurationText("45 mnt"))
        assertEquals(83 * 60_000L, RendererParser.parseEpisodeDurationText("1 jam 23 mnt"))
        assertEquals(65 * 60_000L, RendererParser.parseEpisodeDurationText("1 hr 5 min"))
        assertEquals(3_723_000L, RendererParser.parseEpisodeDurationText("1:02:03"))
        assertEquals(0L, RendererParser.parseEpisodeDurationText("Podcast Contoh"))
        assertTrue(RendererParser.isDateRun("12 Jan 2026"))
        assertTrue(RendererParser.isDateRun("3 hari lalu"))
        assertFalse(RendererParser.isDateRun("Contoh Studio"))
    }

    @Test
    fun `podcast search filters exist and differ from songs`() {
        val params = listOf(
            InnerTube.SearchFilter.SONGS,
            InnerTube.SearchFilter.PODCASTS,
            InnerTube.SearchFilter.EPISODES,
        ).map { it.params }
        assertTrue(params.all { !it.isNullOrBlank() })
        assertEquals(3, params.distinct().size)
    }

    @Test
    fun `episode flag survives song json roundtrip`() {
        val song = Song(
            id = "episodeVid1", title = "Episode", artist = "Studio",
            album = "Podcast Contoh", isPodcastEpisode = true,
            publishedText = "12 Jan 2026",
        )
        val restored = Song.fromJson(song.toJson())
        assertTrue(restored.isPodcastEpisode)
        assertEquals("12 Jan 2026", restored.publishedText)
    }

    private fun playerJson(adaptive: String, progressive: String = ""): JSONObject =
        JSONObject(
            """
            {
              "playabilityStatus": {"status": "OK"},
              "videoDetails": {"lengthSeconds": "214"},
              "streamingData": {
                "expiresInSeconds": 21540,
                "adaptiveFormats": [$adaptive],
                "formats": [$progressive]
              }
            }
            """.trimIndent(),
        )

    private val adaptiveAv = """
        {"itag": 140, "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 136000,
         "url": "https://example.invalid/audio140", "contentLength": "3600000",
         "audioSampleRate": "48000"},
        {"itag": 134, "mimeType": "video/mp4; codecs=\"avc1.4d401e\"", "bitrate": 300000,
         "url": "https://example.invalid/video360", "width": 640, "height": 360,
         "contentLength": "9000000"},
        {"itag": 136, "mimeType": "video/mp4; codecs=\"avc1.64001f\"", "bitrate": 1200000,
         "url": "https://example.invalid/video720", "width": 1280, "height": 720,
         "contentLength": "32000000"}
    """.trimIndent()

    @Test
    fun `adaptive audio plus video is playable video at cap`() {
        val stream = innerTube.pickStream(
            playerJson(adaptiveAv), 0, 0, wantVideo = true, visionOs,
            maxVideoHeight = 720,
        )
        assertNotNull(stream)
        assertTrue(stream!!.isVideo)
        assertEquals("https://example.invalid/audio140", stream.url)
        assertEquals("https://example.invalid/video720", stream.videoUrl)
        assertEquals(136, stream.videoItag)
        assertEquals(720, stream.height)
    }

    @Test
    fun `metered cap picks 360p video part`() {
        val stream = innerTube.pickStream(
            playerJson(adaptiveAv), 0, 0, wantVideo = true, visionOs,
            maxVideoHeight = 360,
        )
        assertNotNull(stream)
        assertTrue(stream!!.isVideo)
        assertEquals("https://example.invalid/video360", stream.videoUrl)
        assertEquals(360, stream.height)
    }

    @Test
    fun `audio only request stays audio and no-video song is honest`() {
        val audio = innerTube.pickStream(
            playerJson(adaptiveAv), 0, 0, wantVideo = false, visionOs,
        )
        assertNotNull(audio)
        assertFalse(audio!!.isVideo)

        val noVideo = innerTube.pickStream(
            playerJson(
                """
                {"itag": 140, "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                 "bitrate": 136000, "url": "https://example.invalid/audio140",
                 "contentLength": "3600000", "audioSampleRate": "48000"}
                """.trimIndent(),
            ),
            0, 0, wantVideo = true, visionOs,
        )
        assertNotNull(noVideo)
        assertFalse(noVideo!!.isVideo)
        assertFalse(noVideo.isVideoAvailable)
    }

    @Test
    fun `muxed only format still plays as video`() {
        val stream = innerTube.pickStream(
            playerJson(
                "",
                """
                {"itag": 18, "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                 "bitrate": 600000, "url": "https://example.invalid/muxed18",
                 "width": 640, "height": 360, "contentLength": "16000000",
                 "audioSampleRate": "44100"}
                """.trimIndent(),
            ),
            0, 0, wantVideo = true, visionOs,
        )
        assertNotNull(stream)
        assertTrue(stream!!.isVideo)
        assertEquals("https://example.invalid/muxed18", stream.url)
        assertEquals("", stream.videoUrl)
    }

    @Test
    fun `video height cap policy for metered networks`() {
        assertEquals(720, StreamQuality.videoHeightCap(metered = false, userInitiated = false))
        assertEquals(720, StreamQuality.videoHeightCap(metered = false, userInitiated = true))
        assertEquals(360, StreamQuality.videoHeightCap(metered = true, userInitiated = true))
        assertEquals(0, StreamQuality.videoHeightCap(metered = true, userInitiated = false))
    }

    @Test
    fun `adaptive ladder keeps ranged h264 renditions one per height`() {
        fun ranged(itag: Int, mime: String, height: Int, bitrate: Int) =
            """{"itag": $itag, "mimeType": "${mime.replace("\"", "\\\"")}", "bitrate": $bitrate,
             "url": "https://example.invalid/v$itag", "width": ${height * 16 / 9},
             "height": $height, "fps": 30, "contentLength": "9000000",
             "initRange": {"start": "0", "end": "740"},
             "indexRange": {"start": "741", "end": "2000"}}"""
        val adaptive = listOf(
            """{"itag": 140, "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
             "bitrate": 136000, "url": "https://example.invalid/audio140",
             "contentLength": "3600000", "audioSampleRate": "48000",
             "initRange": {"start": "0", "end": "200"},
             "indexRange": {"start": "201", "end": "900"}}""",
            ranged(160, "video/mp4; codecs=\"avc1.4d400c\"", 144, 100_000),
            ranged(134, "video/mp4; codecs=\"avc1.4d401e\"", 360, 300_000),
            // Same height, lower bitrate: deduped away.
            ranged(243, "video/webm; codecs=\"vp9\"", 360, 250_000),
            // VP9-only height: dropped while H.264 exists (HW decode).
            ranged(244, "video/webm; codecs=\"vp9\"", 480, 600_000),
            ranged(136, "video/mp4; codecs=\"avc1.64001f\"", 720, 1_200_000),
            ranged(137, "video/mp4; codecs=\"avc1.640028\"", 1080, 2_500_000),
            // Above the ladder ceiling.
            ranged(271, "video/mp4; codecs=\"avc1.640033\"", 1440, 6_000_000),
        ).joinToString(",")
        val stream = innerTube.pickStream(
            playerJson(adaptive), 0, 0, wantVideo = true, visionOs,
            maxVideoHeight = 1080,
        )
        assertNotNull(stream)
        stream!!
        assertTrue(stream.hasAdaptiveLadder)
        assertEquals(
            listOf(144, 360, 720, 1080),
            stream.videoRenditions.map { it.height },
        )
        assertEquals(134, stream.videoRenditions[1].itag)
        assertEquals(140, stream.audioRendition?.itag)
        assertTrue(stream.audioRendition!!.hasRanges)
    }

    @Test
    fun `unranged formats give no ladder but merging fallback remains`() {
        val stream = innerTube.pickStream(
            playerJson(adaptiveAv), 0, 0, wantVideo = true, visionOs,
            maxVideoHeight = 720,
        )
        assertNotNull(stream)
        stream!!
        assertTrue(stream.isVideo)
        assertFalse(stream.hasAdaptiveLadder)
        assertTrue(stream.videoRenditions.isEmpty())
        assertEquals("https://example.invalid/video720", stream.videoUrl)
    }

    @Test
    fun `dash manifest audio is ranged aac`() {
        fun ranged(itag: Int, mime: String, height: Int, bitrate: Int) =
            """{"itag": $itag, "mimeType": "${mime.replace("\"", "\\\"")}", "bitrate": $bitrate,
             "url": "https://example.invalid/f$itag", "width": ${height * 16 / 9},
             "height": $height, "fps": 30, "contentLength": "9000000",
             "audioSampleRate": "48000",
             "initRange": {"start": "0", "end": "740"},
             "indexRange": {"start": "741", "end": "2000"}}"""
        val adaptive = listOf(
            ranged(251, "audio/webm; codecs=\"opus\"", 0, 136_000),
            ranged(140, "audio/mp4; codecs=\"mp4a.40.2\"", 0, 128_000),
            ranged(134, "video/mp4; codecs=\"avc1.4d401e\"", 360, 300_000),
            ranged(136, "video/mp4; codecs=\"avc1.64001f\"", 720, 1_200_000),
        ).joinToString(",")
        val stream = innerTube.pickStream(
            playerJson(adaptive), 160_000, 0, wantVideo = true, visionOs,
            maxVideoHeight = 1080,
        )
        assertNotNull(stream)
        stream!!
        assertTrue(stream.isVideo)
        assertTrue(stream.hasAdaptiveLadder)
        // Chosen audio is AAC/MP4 (Opus/WebM cannot carry a DASH
        // sidx index; see verdict 17:02 video-black root cause).
        assertEquals(140, stream.itag)
        assertEquals(140, stream.audioRendition?.itag)
        // The generated DASH manifest carries AAC/MP4 instead.
        assertEquals(140, stream.dashAudioRendition?.itag)
        assertEquals(140, stream.manifestAudioRendition?.itag)
    }
}
