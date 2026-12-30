package com.app.euristic.playback

import com.app.euristic.data.InnerTube
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Generated DASH manifest + segment cache identity. */
class VideoManifestTest {

    private fun rendition(
        itag: Int,
        height: Int,
        mime: String = "video/mp4",
        codecs: String = "avc1.64001f",
    ) = InnerTube.AdaptiveRendition(
        itag = itag,
        url = "https://rr1.googlevideo.com/videoplayback?id=abc&itag=$itag&sig=x%3D",
        mimeType = mime,
        codecs = codecs,
        width = height * 16 / 9,
        height = height,
        bitrate = height * 1000,
        fps = 30,
        sampleRateHz = if (height == 0) 48_000 else 0,
        initStart = 0,
        initEnd = 740,
        indexStart = 741,
        indexEnd = 2000,
        contentLength = 10_000_000,
    )

    private fun stream(
        ladder: List<InnerTube.AdaptiveRendition>,
        // Manifest audio is AAC/MP4 (real sidx); Opus/WebM indexRange
        // is EBML Cues and must never enter a SegmentBase manifest.
        audio: InnerTube.AdaptiveRendition? = rendition(
            140, 0, mime = "audio/mp4", codecs = "mp4a.40.2",
        ),
    ) = InnerTube.StreamInfo(
        url = "https://example.invalid/audio",
        mimeType = "audio/mp4",
        bitrate = 128_000,
        durationMs = 214_000,
        isVideo = true,
        isVideoAvailable = true,
        videoRenditions = ladder,
        audioRendition = audio,
    )

    @Test
    fun `manifest carries whole ladder and audio with segment ranges`() {
        val mpd = VideoManifest.build(
            stream(listOf(rendition(136, 720), rendition(134, 360), rendition(160, 144))),
        )
        assertNotNull(mpd)
        mpd!!
        assertTrue(mpd.contains("mediaPresentationDuration=\"PT214.0S\""))
        // Ascending height order regardless of input order.
        assertTrue(mpd.indexOf("height=\"144\"") < mpd.indexOf("height=\"360\""))
        assertTrue(mpd.indexOf("height=\"360\"") < mpd.indexOf("height=\"720\""))
        assertTrue(mpd.contains("<AdaptationSet id=\"2\" contentType=\"audio\""))
        assertTrue(mpd.contains("codecs=\"mp4a.40.2\""))
        assertTrue(mpd.contains("indexRange=\"741-2000\""))
        assertTrue(mpd.contains("<Initialization range=\"0-740\"/>"))
        // URLs are XML-escaped.
        assertTrue(mpd.contains("id=abc&amp;itag=136"))
        assertTrue(!mpd.contains("id=abc&itag"))
    }

    @Test
    fun `manifest is null without ladder audio ranges or duration`() {
        assertNull(VideoManifest.build(stream(emptyList())))
        assertNull(
            VideoManifest.build(
                stream(listOf(rendition(134, 360)), audio = null),
            ),
        )
        val unranged = rendition(134, 360).copy(initStart = -1, indexEnd = -1)
        assertNull(VideoManifest.build(stream(listOf(unranged))))
        assertNull(
            VideoManifest.build(
                stream(listOf(rendition(134, 360))).copy(durationMs = 0),
            ),
        )
    }

    @Test
    fun `googlevideo cache key is stable per video and itag`() {
        assertEquals(
            "euristic:yt:abc123:136",
            VideoManifest.googleVideoCacheKey(
                "https://rr2---sn.googlevideo.com/videoplayback" +
                    "?expire=1&id=abc123&itag=136&sig=zzz",
            ),
        )
        assertNull(VideoManifest.googleVideoCacheKey("https://example.invalid/x?id=a&itag=1"))
        assertNull(
            VideoManifest.googleVideoCacheKey(
                "https://rr1.googlevideo.com/videoplayback?expire=1",
            ),
        )
        // Segment persona lookup key: the song the segment belongs to.
        assertEquals(
            "abc123",
            VideoManifest.googleVideoVideoId(
                "https://rr2---sn.googlevideo.com/videoplayback" +
                    "?expire=1&id=abc123&itag=136",
            ),
        )
        assertNull(
            VideoManifest.googleVideoVideoId("https://example.invalid/x?id=a"),
        )
    }

    @Test
    fun `manifest representations carry mime type and sap`() {
        val mpd = VideoManifest.build(
            stream(listOf(rendition(136, 720), rendition(160, 144))),
        )!!
        assertTrue(mpd.contains("startWithSAP=\"1\""))
        assertTrue(mpd.contains("mimeType=\"video/mp4\" codecs=\"avc1"))
        assertTrue(mpd.contains("mimeType=\"audio/mp4\" codecs=\"mp4a.40.2\""))
    }

    @Test
    fun `manifest refuses webm ladder and opus audio`() {
        // The 2026-12-28 black-video root cause: VP9/WebM and
        // Opus/WebM indexRanges are EBML Cues, not sidx boxes, so a
        // SegmentBase manifest carrying them loads no segments.
        val webmLadder = stream(
            listOf(
                rendition(247, 720, mime = "video/webm", codecs = "vp9"),
                rendition(244, 480, mime = "video/webm", codecs = "vp9"),
            ),
        )
        assertNull(VideoManifest.build(webmLadder))
        // Mixed ladder: WebM renditions are dropped, MP4 remains.
        val mixed = VideoManifest.build(
            stream(
                listOf(
                    rendition(136, 468),
                    rendition(247, 720, mime = "video/webm", codecs = "vp9"),
                ),
            ),
        )
        assertNotNull(mixed)
        assertTrue(!mixed!!.contains("vp9"))
        assertTrue(mixed.contains("height=\"468\""))
        // Opus-only audio: no manifest, merging fallback instead.
        val opusAudio = stream(
            listOf(rendition(136, 720)),
            audio = rendition(251, 0, mime = "audio/webm", codecs = "opus"),
        )
        assertNull(VideoManifest.build(opusAudio))
    }

    @Test
    fun `manifest prefers aac dash audio over opus chosen audio`() {
        val aac = rendition(140, 0, mime = "audio/mp4", codecs = "mp4a.40.2")
        val opusChosen = stream(
            listOf(rendition(136, 720), rendition(160, 144)),
            audio = rendition(251, 0, mime = "audio/webm", codecs = "opus"),
        )
        val mpd = VideoManifest.build(
            opusChosen.copy(dashAudioRendition = aac),
        )
        assertNotNull(mpd)
        mpd!!
        assertTrue(mpd.contains("contentType=\"audio\" mimeType=\"audio/mp4\""))
        assertTrue(mpd.contains("codecs=\"mp4a.40.2\""))
        assertTrue(!mpd.contains("opus"))
    }

    @Test
    fun `video-only manifest has ladder and no audio set`() {
        // The muted picture player must not carry an audio set: the
        // song's audio stays on its own path, and a fragile AAC set
        // can no longer take the picture down with it. Even an
        // Opus-only audio answer still yields a picture manifest.
        val mpd = VideoManifest.buildVideoOnly(
            stream(
                listOf(rendition(137, 1080), rendition(136, 720), rendition(134, 360)),
                audio = rendition(251, 0, mime = "audio/webm", codecs = "opus"),
            ),
        )
        assertNotNull(mpd)
        mpd!!
        assertTrue(mpd.contains("contentType=\"video\""))
        assertTrue(mpd.contains("height=\"1080\""))
        assertTrue(mpd.contains("height=\"720\""))
        assertTrue(mpd.contains("height=\"360\""))
        assertTrue(!mpd.contains("contentType=\"audio\""))
        assertTrue(!mpd.contains("opus"))
        // No ranged MP4 ladder: null, progressive part instead.
        assertNull(VideoManifest.buildVideoOnly(stream(emptyList())))
        assertNull(
            VideoManifest.buildVideoOnly(
                stream(listOf(rendition(247, 720, mime = "video/webm", codecs = "vp9"))),
            ),
        )
    }
}
