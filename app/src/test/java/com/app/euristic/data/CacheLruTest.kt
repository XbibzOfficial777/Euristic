package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheLruTest {
    private fun candidate(path: String, bytes: Long, modified: Long) =
        LruEviction.Candidate(path, bytes, modified)

    @Test
    fun `no eviction when under limit`() {
        val plan = LruEviction.plan(
            listOf(candidate("a", 100, 1), candidate("b", 100, 2)),
            currentBytes = 200,
            limitBytes = 500,
        )
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `evicts oldest first until limit fits`() {
        val plan = LruEviction.plan(
            listOf(
                candidate("new", 400, 30),
                candidate("old", 400, 10),
                candidate("mid", 400, 20),
            ),
            currentBytes = 1200,
            limitBytes = 500,
        )
        assertEquals(listOf("old", "mid"), plan.map { it.path })
    }

    @Test
    fun `protected paths are never evicted`() {
        val plan = LruEviction.plan(
            listOf(candidate("playing", 900, 1), candidate("other", 900, 2)),
            currentBytes = 1800,
            limitBytes = 500,
            protectedPaths = setOf("playing"),
        )
        assertEquals(listOf("other"), plan.map { it.path })
    }

    @Test
    fun `download resume decisions`() {
        assertEquals(null, DownloadResumePolicy.rangeHeader(0))
        assertEquals("bytes=100-", DownloadResumePolicy.rangeHeader(100))
        assertEquals(
            DownloadResumePolicy.Action.APPEND,
            DownloadResumePolicy.decide(206, 100, "bytes 100-199/200"),
        )
        assertEquals(
            DownloadResumePolicy.Action.RESTART,
            DownloadResumePolicy.decide(206, 100, "bytes 0-199/200"),
        )
        assertEquals(
            DownloadResumePolicy.Action.RESTART,
            DownloadResumePolicy.decide(200, 100, null),
        )
        assertEquals(
            DownloadResumePolicy.Action.COMPLETE,
            DownloadResumePolicy.decide(416, 200, null),
        )
        assertEquals(
            DownloadResumePolicy.Action.FAIL,
            DownloadResumePolicy.decide(500, 0, null),
        )
    }

    @Test
    fun `download progress and speed`() {
        assertEquals(0.5f, DownloadResumePolicy.progressFraction(50, 100), 0.001f)
        assertEquals(0f, DownloadResumePolicy.progressFraction(50, -1), 0.001f)
        assertEquals(1f, DownloadResumePolicy.progressFraction(150, 100), 0.001f)
        // 1000 bytes in 100 ms = 10_000 B/s instant, smoothed toward it.
        assertEquals(10_000L, DownloadResumePolicy.smoothedSpeed(0, 1000, 100))
        assertEquals(7_500L, DownloadResumePolicy.smoothedSpeed(10_000, 0, 100))
    }

    @Test
    fun `cache report totals and low storage`() {
        val report = CacheReport(
            entries = listOf(
                CacheEntry(CacheCategory.AUDIO, 100, 2),
                CacheEntry(CacheCategory.DOWNLOADS, 500, 3),
                CacheEntry(CacheCategory.MODELS, 50, 1),
            ),
            totalBytes = 650,
            freeBytes = 100L * 1024 * 1024,
            deviceTotalBytes = 64L * 1024 * 1024 * 1024,
            partialDownloadBytes = 40,
        )
        assertEquals(500L, report.bytes(CacheCategory.DOWNLOADS))
        assertEquals(3, report.files(CacheCategory.DOWNLOADS))
        // Temporary cache excludes downloads and models.
        assertEquals(100L, report.temporaryBytes)
        assertTrue(report.lowStorage)
        assertFalse(report.copy(freeBytes = 20L * 1024 * 1024 * 1024).lowStorage)
    }

    @Test
    fun `user data categories require confirmation`() {
        assertTrue(CacheCategory.DOWNLOADS in CacheManager.userDataCategories)
        assertTrue(CacheCategory.MODELS in CacheManager.userDataCategories)
        assertFalse(CacheCategory.DOWNLOADS in CacheManager.temporaryCategories)
        assertFalse(CacheCategory.MODELS in CacheManager.temporaryCategories)
        assertTrue(CacheCategory.AUDIO in CacheManager.temporaryCategories)
    }
}
