package com.app.euristic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Player-response fixture tests for stream resolution: the exact shapes
 * that broke playback on a real phone (LOGIN_REQUIRED on one client,
 * cipher-only formats, missing duration) must parse/fall through safely.
 */
class StreamResolveTest {
    private val innerTube = InnerTube(cookieProvider = { null }, visitorDataProvider = { null })
    private val vr = InnerTube.PLAYER_CLIENTS.first { it.name == "ANDROID_VR" }

    private fun playerJson(adaptive: String, lengthSeconds: String = "214"): JSONObject =
        JSONObject(
            """
            {
              "playabilityStatus": {"status": "OK"},
              "videoDetails": {"lengthSeconds": "$lengthSeconds", "viewCount": "12345"},
              "streamingData": {
                "expiresInSeconds": 21540,
                "adaptiveFormats": [$adaptive],
                "formats": []
              }
            }
            """.trimIndent(),
        )

    @Test
    fun `direct audio format chosen with duration persona and length`() {
        val json = playerJson(
            """
            {"itag": 251, "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 136000,
             "url": "https://example.invalid/audio251", "contentLength": "3600000",
             "audioSampleRate": "48000"},
            {"itag": 140, "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000,
             "url": "https://example.invalid/audio140", "contentLength": "3400000",
             "audioSampleRate": "44100"}
            """.trimIndent(),
        )
        val stream = innerTube.pickStream(json, targetBitrateBps = 0, capBitrateBps = 0, wantVideo = false, vr)
        assertNotNull(stream)
        assertEquals(214_000L, stream!!.durationMs)
        assertEquals("ANDROID_VR", stream.clientName)
        assertTrue(stream.userAgent.contains("vr.oculus"))
        assertEquals(3_600_000L, stream.contentLength)
        assertTrue(stream.expiresAtMs > System.currentTimeMillis())
    }

    @Test
    fun `cipher only formats yield no stream so next client is tried`() {
        val json = playerJson(
            """
            {"itag": 140, "mimeType": "audio/mp4", "bitrate": 128000,
             "signatureCipher": "s=abc&url=https://example.invalid/x"}
            """.trimIndent(),
        )
        assertNull(innerTube.pickStream(json, 0, 0, false, vr))
    }

    @Test
    fun `nearest format to target wins even above target`() {
        // 150k is nearer to the 160k JERNIH target than 128k; a cap-style
        // picker would wrongly settle for 128k.
        val json = playerJson(
            """
            {"itag": 140, "mimeType": "audio/mp4", "bitrate": 128000,
             "url": "https://example.invalid/a128", "contentLength": "1000"},
            {"itag": 251, "mimeType": "audio/webm", "bitrate": 150000,
             "url": "https://example.invalid/a150", "contentLength": "2000"},
            {"itag": 141, "mimeType": "audio/mp4", "bitrate": 256000,
             "url": "https://example.invalid/a256", "contentLength": "3000"}
            """.trimIndent(),
        )
        val jernih = innerTube.pickStream(json, 160_000, 0, false, vr)
        assertEquals(251, jernih!!.itag)
        assertEquals(150_000, jernih.bitrate)
        val seimbang = innerTube.pickStream(json, 128_000, 0, false, vr)
        assertEquals(140, seimbang!!.itag)
        val hifi = innerTube.pickStream(json, 256_000, 0, false, vr)
        assertEquals(141, hifi!!.itag)
        val hemat = innerTube.pickStream(json, 64_000, 0, false, vr)
        assertEquals(140, hemat!!.itag) // lowest available is nearest
    }

    @Test
    fun `data saver cap excludes formats above it`() {
        val json = playerJson(
            """
            {"itag": 249, "mimeType": "audio/webm", "bitrate": 64000,
             "url": "https://example.invalid/a64", "contentLength": "1000"},
            {"itag": 251, "mimeType": "audio/webm", "bitrate": 160000,
             "url": "https://example.invalid/a160", "contentLength": "2000"}
            """.trimIndent(),
        )
        val stream = innerTube.pickStream(json, targetBitrateBps = 96_000, capBitrateBps = 96_000, wantVideo = false, vr)
        assertEquals(64_000, stream!!.bitrate)
    }

    @Test
    fun `missing streaming data and duration degrade safely`() {
        val json = JSONObject("""{"playabilityStatus": {"status": "LOGIN_REQUIRED"}}""")
        assertNull(innerTube.pickStream(json, 0, 0, false, vr))
        val noDuration = playerJson(
            """{"itag": 140, "mimeType": "audio/mp4", "bitrate": 128000,
                "url": "https://example.invalid/a", "contentLength": "10"}""",
            lengthSeconds = "",
        )
        assertEquals(0L, innerTube.pickStream(noDuration, 0, 0, false, vr)!!.durationMs)
    }

    @Test
    fun `probe ranges cover head and tail for large files only`() {
        assertEquals(listOf(0L to 65_535L), innerTube.probeRanges(500_000L))
        assertEquals(listOf(0L to 65_535L), innerTube.probeRanges(0L))
        val ranges = innerTube.probeRanges(4_000_000L)
        assertEquals(2, ranges.size)
        assertEquals(4_000_000L - 65_536L to 3_999_999L, ranges[1])
    }

    @Test
    fun `client order is visionos then ios producer then gated clients`() {
        val names = InnerTube.PLAYER_CLIENTS.map { it.name }
        assertEquals("VISIONOS", names.first())
        assertEquals("IOS_PRODUCER", names[1])
        assertTrue(names.indexOf("ANDROID_VR") < names.indexOf("ANDROID_MUSIC"))
        assertEquals(names.size, names.distinct().size)
    }

    @Test
    fun `muxed itag 18 is audio fallback when no adaptive audio`() {
        val json = JSONObject(
            """
            {"playabilityStatus": {"status": "OK"},
             "videoDetails": {"lengthSeconds": "200"},
             "streamingData": {"expiresInSeconds": 21540,
               "adaptiveFormats": [],
               "formats": [{"itag": 18, "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                 "bitrate": 512000, "url": "https://example.invalid/muxed18",
                 "contentLength": "9000000", "width": 640, "height": 360}]}}
            """.trimIndent(),
        )
        val producer = InnerTube.PLAYER_CLIENTS.first { it.name == "IOS_PRODUCER" }
        val stream = innerTube.pickStream(json, 0, 0, false, producer)
        assertNotNull(stream)
        assertEquals(18, stream!!.itag)
        assertEquals("aac", stream.codec)
        // Muxed total includes video: badge must not claim 512 kbps.
        assertEquals(0, stream.bitrate)
        assertEquals("AAC", stream.qualityLabel)
        assertEquals(200_000L, stream.durationMs)
    }

    @Test
    fun `playability reasons map to human codes`() {
        assertEquals(
            "stream_login_required",
            innerTube.playabilityCode("LOGIN_REQUIRED", "Sign in to confirm you're not a bot"),
        )
        assertEquals(
            "stream_age_restricted",
            innerTube.playabilityCode("LOGIN_REQUIRED", "Sign in to confirm your age"),
        )
        assertEquals(
            "stream_unplayable",
            innerTube.playabilityCode("UNPLAYABLE", "Not available in your country"),
        )
    }

    @Test
    fun `diagnostic line carries facts but never a url`() {
        val line = InnerTube.StreamAttempt(
            atMs = 0L, videoId = "abc", client = "VISIONOS", outcome = "ok",
            playability = "OK", itag = 251, mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 136_000,
        ).toLine()
        assertTrue(line.contains("VISIONOS ok"))
        assertTrue(line.contains("itag=251"))
        assertTrue(!line.contains("http"))
    }

    @Test
    fun `cap above every format still plays the lowest available`() {
        val json = playerJson(
            """
            {"itag": 140, "mimeType": "audio/mp4", "bitrate": 128000,
             "url": "https://example.invalid/a128", "contentLength": "1000"},
            {"itag": 251, "mimeType": "audio/webm", "bitrate": 160000,
             "url": "https://example.invalid/a160", "contentLength": "2000"}
            """.trimIndent(),
        )
        // Data saver on a song with no low format: nearest under the
        // target plays instead of failing playback entirely.
        val stream = innerTube.pickStream(json, 96_000, 96_000, false, vr)
        assertEquals(140, stream!!.itag)
    }

    @Test
    fun `average bitrate is the real rate for picking and badge`() {
        val json = playerJson(
            """
            {"itag": 251, "mimeType": "audio/webm; codecs=opus", "bitrate": 160000,
             "averageBitrate": 131000,
             "url": "https://example.invalid/a251", "contentLength": "1000",
             "audioSampleRate": "48000"},
            {"itag": 140, "mimeType": "audio/mp4", "bitrate": 128000,
             "url": "https://example.invalid/a140", "contentLength": "1000"}
            """.trimIndent(),
        )
        // SEIMBANG 128k: opus really averages 131k (diff 3k) vs AAC 128k
        // exact, so AAC wins; the badge would have claimed 160k before.
        assertEquals(140, innerTube.pickStream(json, 128_000, 0, false, vr)!!.itag)
        val jernih = innerTube.pickStream(json, 160_000, 0, false, vr)!!
        assertEquals(251, jernih.itag)
        assertEquals(131_000, jernih.bitrate)
        assertEquals("OPUS \u00b7 131 kbps \u00b7 48 kHz", jernih.qualityLabel)
    }

    @Test
    fun `equal bitrate prefers opus and distance tie prefers higher`() {
        val json = playerJson(
            """
            {"itag": 140, "mimeType": "audio/mp4; codecs=mp4a.40.2", "bitrate": 128000,
             "url": "https://example.invalid/a140", "contentLength": "1000"},
            {"itag": 251, "mimeType": "audio/webm; codecs=opus", "bitrate": 128000,
             "url": "https://example.invalid/a251", "contentLength": "1000"}
            """.trimIndent(),
        )
        assertEquals(251, innerTube.pickStream(json, 128_000, 0, false, vr)!!.itag)
        // Pure picker: 112k and 144k are equidistant from 128k.
        assertEquals(1, StreamQuality.pickIndex(listOf(112_000, 144_000), 128_000))
        assertEquals(-1, StreamQuality.pickIndex(emptyList(), 128_000))
        assertEquals(0, StreamQuality.pickIndex(listOf(0, 0), 128_000))
        assertEquals(1, StreamQuality.pickIndex(listOf(64_000, 160_000), 0))
    }

    @Test
    fun `duration uses approxDurationMs with sanity fallback`() {
        // Sub-second real duration beats whole lengthSeconds.
        assertEquals(
            213_456L,
            InnerTube.streamDurationMs(214, listOf(213_456L, 213_400L)),
        )
        // No approx: whole seconds. No length: approx. Neither: 0.
        assertEquals(214_000L, InnerTube.streamDurationMs(214, listOf(0L)))
        assertEquals(213_456L, InnerTube.streamDurationMs(0, listOf(213_456L)))
        assertEquals(0L, InnerTube.streamDurationMs(0, emptyList()))
        // Wild approx (live/broken metadata) falls back.
        assertEquals(214_000L, InnerTube.streamDurationMs(214, listOf(9_999_999L)))
        // pickStream carries it into the stream (manifest duration).
        val json = playerJson(
            """
            {"itag": 251, "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 136000,
             "url": "https://example.invalid/audio251", "contentLength": "3600000",
             "audioSampleRate": "48000", "approxDurationMs": "213456"}
            """.trimIndent(),
        )
        assertEquals(
            213_456L,
            innerTube.pickStream(json, 0, 0, false, vr)!!.durationMs,
        )
    }

    @Test
    fun `ladder is mp4 only because webm indexRange is cues not sidx`() {
        fun rendition(itag: Int, height: Int, codecs: String) =
            InnerTube.AdaptiveRendition(
                itag = itag, url = "https://example.invalid/v$itag",
                mimeType = if (codecs.startsWith("vp")) "video/webm" else "video/mp4",
                codecs = codecs, width = height * 16 / 9, height = height,
                bitrate = height * 1000, fps = 30,
                initStart = 0, initEnd = 100, indexStart = 101, indexEnd = 500,
                contentLength = 1_000_000,
            )
        // Device verdict 2026-12-28 (black video, audio advancing):
        // a letterboxed AVC ladder topping at 704 lost the old
        // coverage score to VP9, whose WebM indexRange is EBML Cues
        // that Media3 DASH SegmentBase cannot parse as sidx. The
        // ladder must be the AVC one even though VP9 reaches higher.
        val letterbox = InnerTube.selectLadder(
            listOf(
                rendition(137, 704, "avc1.640028"),
                rendition(136, 468, "avc1.4d401f"),
                rendition(248, 704, "vp9"),
                rendition(271, 938, "vp9"),
                rendition(399, 704, "av01.0.08M.08"),
            ),
        )
        assertTrue(letterbox.all { it.codecs.startsWith("avc1") })
        assertEquals(listOf(468, 704), letterbox.map { it.height })
        // No H.264: AV1/MP4 (real sidx) is the ladder, never VP9.
        val noAvc = InnerTube.selectLadder(
            listOf(
                rendition(247, 720, "vp9"),
                rendition(399, 1080, "av01.0.08M.08"),
                rendition(397, 480, "av01.0.04M.08"),
            ),
        )
        assertTrue(noAvc.all { it.codecs.startsWith("av01") })
        assertEquals(listOf(480, 1080), noAvc.map { it.height })
        // VP9 only: no DASH ladder at all -> merging fallback.
        assertTrue(
            InnerTube.selectLadder(
                listOf(rendition(247, 720, "vp9"), rendition(244, 480, "vp9")),
            ).isEmpty(),
        )
        // Unranged renditions never enter the ladder.
        assertTrue(
            InnerTube.selectLadder(
                listOf(rendition(136, 720, "avc1.64001f").copy(indexEnd = -1)),
            ).isEmpty(),
        )
    }

    @Test
    fun `merging part prefers avc over av1 at same height`() {
        fun rendition(itag: Int, height: Int, codecs: String) =
            InnerTube.AdaptiveRendition(
                itag = itag, url = "https://example.invalid/v$itag",
                mimeType = if (codecs.startsWith("vp")) "video/webm" else "video/mp4",
                codecs = codecs, width = height * 16 / 9, height = height,
                bitrate = height * 1000, fps = 30,
                initStart = 0, initEnd = 100, indexStart = 101, indexEnd = 500,
                contentLength = 1_000_000,
            )
        val parts = listOf(
            rendition(136, 468, "avc1.4d401f"),
            rendition(247, 468, "vp9"),
            rendition(398, 468, "av01.0.04M.08"),
            rendition(137, 704, "avc1.640028"),
        )
        // Cap 720: tallest AVC under the cap, not the AV1 part the
        // old height-then-rank lastOrNull picked at 468.
        assertEquals(137, InnerTube.selectMergingRendition(parts, 720)!!.itag)
        // Cap 480: AVC 468 wins over same-height VP9/AV1.
        assertEquals(136, InnerTube.selectMergingRendition(parts, 480)!!.itag)
        // No AVC: MP4 (AV1) before WebM.
        assertEquals(
            398,
            InnerTube.selectMergingRendition(
                parts.filter { !it.codecs.startsWith("avc1") }, 720,
            )!!.itag,
        )
    }

    @Test
    fun `manifest audio must be mp4 aac not opus webm`() {
        fun audio(itag: Int, mime: String, codecs: String) =
            InnerTube.AdaptiveRendition(
                itag = itag, url = "https://example.invalid/a$itag",
                mimeType = mime, codecs = codecs, bitrate = 128_000,
                sampleRateHz = 48_000,
                initStart = 0, initEnd = 100, indexStart = 101, indexEnd = 500,
                contentLength = 1_000_000,
            )
        val opusOnly = InnerTube.StreamInfo(
            url = "https://example.invalid/a251",
            mimeType = "audio/webm", bitrate = 136_000,
            durationMs = 214_000, isVideo = true,
            audioRendition = audio(251, "audio/webm", "opus"),
        )
        // Opus/WebM indexRange is Cues, not sidx: no manifest audio,
        // so no adaptive ladder and merging takes over.
        assertNull(opusOnly.manifestAudioRendition)
        val withAac = opusOnly.copy(
            dashAudioRendition = audio(140, "audio/mp4", "mp4a.40.2"),
        )
        assertEquals(140, withAac.manifestAudioRendition!!.itag)
    }
}
