package com.app.euristic.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareAudioPolicyTest {

    @Test
    fun `cache file name is sanitized and prefixed by song`() {
        assertEquals("abc-DEF_123_251.audio", ShareAudioPolicy.cacheFileName("abc-DEF_123", 251))
        assertEquals("a_b_c_140.audio", ShareAudioPolicy.cacheFileName("a/b:c", 140))
        assertTrue(
            ShareAudioPolicy.cacheFileName("xyz", 251)
                .startsWith(ShareAudioPolicy.cachePrefix("xyz")),
        )
    }

    @Test
    fun `cache usable only when complete and fresh`() {
        assertTrue(ShareAudioPolicy.isCacheUsable(1_000L, 0L))
        assertTrue(ShareAudioPolicy.isCacheUsable(1_000L, ShareAudioPolicy.CACHE_TTL_MS))
        assertFalse(ShareAudioPolicy.isCacheUsable(0L, 0L))
        assertFalse(
            ShareAudioPolicy.isCacheUsable(1_000L, ShareAudioPolicy.CACHE_TTL_MS + 1),
        )
        assertFalse(ShareAudioPolicy.isCacheUsable(1_000L, -1L))
    }

    @Test
    fun `progress fraction clamps and unknown total stays zero`() {
        assertEquals(0f, ShareAudioPolicy.progressFraction(0L, 100L), 0.001f)
        assertEquals(0.5f, ShareAudioPolicy.progressFraction(50L, 100L), 0.001f)
        assertEquals(1f, ShareAudioPolicy.progressFraction(150L, 100L), 0.001f)
        assertEquals(0f, ShareAudioPolicy.progressFraction(50L, -1L), 0.001f)
        assertEquals(0f, ShareAudioPolicy.progressFraction(50L, 0L), 0.001f)
    }

    @Test
    fun `segment must start inside the song`() {
        assertTrue(ShareAudioPolicy.segmentFits(15_000L, 10_000L, 180_000L))
        assertTrue(ShareAudioPolicy.segmentFits(0L, 10_000L, 180_000L))
        // Unknown stream duration is not a refusal.
        assertTrue(ShareAudioPolicy.segmentFits(15_000L, 10_000L, 0L))
        assertFalse(ShareAudioPolicy.segmentFits(180_000L, 10_000L, 180_000L))
        assertFalse(ShareAudioPolicy.segmentFits(-1L, 10_000L, 180_000L))
        assertFalse(ShareAudioPolicy.segmentFits(0L, 0L, 180_000L))
    }

    @Test
    fun `resolver failures map to honest errors`() {
        // Connectivity / bot-wall / probe failures: retry can help.
        assertEquals(
            ShareExportError.AUDIO_NETWORK,
            ShareAudioPolicy.errorForResolverCode("network_unavailable"),
        )
        assertEquals(
            ShareExportError.AUDIO_NETWORK,
            ShareAudioPolicy.errorForResolverCode("stream_login_required"),
        )
        assertEquals(
            ShareExportError.AUDIO_NETWORK,
            ShareAudioPolicy.errorForResolverCode("stream_probe_failed"),
        )
        // The service will not serve this song at all.
        assertEquals(
            ShareExportError.AUDIO_UNAVAILABLE,
            ShareAudioPolicy.errorForResolverCode("stream_age_restricted"),
        )
        assertEquals(
            ShareExportError.AUDIO_UNAVAILABLE,
            ShareAudioPolicy.errorForResolverCode("stream_unplayable"),
        )
        assertEquals(
            ShareExportError.AUDIO_UNAVAILABLE,
            ShareAudioPolicy.errorForResolverCode("stream_no_direct_format"),
        )
    }

    @Test
    fun `network audio failure does not enter encoder fallback ladder`() {
        assertFalse(ExportPolicy.isRetryable(ShareExportError.AUDIO_NETWORK))
        assertFalse(ExportPolicy.isRetryable(ShareExportError.AUDIO_UNAVAILABLE))
    }
}
