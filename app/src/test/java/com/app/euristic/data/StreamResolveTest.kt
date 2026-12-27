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
            {"itag": 251, "mimeType": "audio/webm; codecs=\"opus\\"", "bitrate": 160000,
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
            {"itag": 140, "mimeType": "audio/mp4; codecs=\"mp4a.40.2\\"", "bitrate": 128000,
             "url": "https://example.invalid/a140", "contentLength": "1000"},
            {"itag": 251, "mimeType": "audio/webm; codecs=\"opus\\"", "bitrate": 128000,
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
}
