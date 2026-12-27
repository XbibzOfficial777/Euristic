package com.app.euristic.ui

import com.app.euristic.data.likeToggleAccepted

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {
    @Test fun lensMagnifiesCenterTab() {
        assertTrue(lensMagnification(1f, 1) > lensMagnification(1f, 0))
        assertEquals(1f, lensMagnification(0f, 2), 0.001f)
        assertTrue(lensLiftDp(0.5f, 0) < 0f)
    }

    @Test fun nearestAndRtlPosition() {
        assertEquals(1, nearestTab(0.6f, 3))
        assertEquals(0, nearestTab(0.4f, 3))
        assertEquals(2, nearestTab(9f, 3))
        // RTL: x at far left maps to the last tab.
        assertEquals(2f, tabPositionForX(10f, 300f, 3, rtl = true), 0.2f)
        assertEquals(0f, tabPositionForX(10f, 300f, 3, rtl = false), 0.2f)
    }

    @Test fun streakConsecutiveAndRecovery() {
        val day = 86_400_000L
        val now = 1_700_000_000_000L
        val stats = streakStats(listOf(now, now - day, now - 2 * day), now)
        assertEquals(3, stats.current)
        assertTrue(stats.listenedToday)
        // One missed day is covered by recovery.
        val recovered = streakStats(listOf(now, now - 2 * day, now - 3 * day), now)
        assertEquals(4, recovered.current)
        assertEquals(3, recovered.recoveryLeft)
        // Long gap breaks the streak.
        val broken = streakStats(listOf(now - 30 * day, now - 31 * day), now)
        assertEquals(0, broken.current)
        assertEquals(2, broken.longest)
    }

    @Test fun streakLevels() {
        val day = 86_400_000L
        val now = 1_700_000_000_000L
        val stats = streakStats((0 until 16).map { now - it * day }, now)
        assertEquals(16, stats.current)
        // 16 days = Fresh Beat (level 3); Blue Heat starts at 30.
        assertEquals(3, stats.level)
        assertEquals(14, stats.daysToNextLevel)
    }

    @Test fun likeToggleGateRejectsRapidDoubleTap() {
        // First tap always accepted; a repeat inside 350ms is ignored so a
        // fast double-tap cannot like then instantly unlike.
        assertTrue(likeToggleAccepted(0L, 1_000L))
        assertTrue(!likeToggleAccepted(1_000L, 1_100L))
        assertTrue(!likeToggleAccepted(1_000L, 1_349L))
        // A deliberate unlike after the window still works.
        assertTrue(likeToggleAccepted(1_000L, 1_350L))
        assertTrue(likeToggleAccepted(1_000L, 5_000L))
    }

    @Test fun messageDedupeWindow() {
        assertTrue(messageAccepted(0L, 1_000L))
        assertTrue(!messageAccepted(1_000L, 2_000L))
        assertTrue(messageAccepted(1_000L, 5_000L))
    }

    @Test fun queueOffsetsAndChorus() {
        assertEquals(listOf(1000L, 3000L), queueStartOffsetsMs(listOf(2000L, 5000L), 1000L))
        assertTrue(chorusSeekMs(200_000L, 0L) in 70_000L..80_000L)
    }
}
