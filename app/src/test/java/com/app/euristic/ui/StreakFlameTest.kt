package com.app.euristic.ui

import com.app.euristic.shared.StreakLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreakFlameTest {

    @Test fun daysMapToFlameLevelsAtBoundaries() {
        val expected = mapOf(
            -3 to StreakLevel.COLD, 0 to StreakLevel.COLD,
            1 to StreakLevel.TORCH, 7 to StreakLevel.TORCH,
            8 to StreakLevel.WARM_VIBE, 14 to StreakLevel.WARM_VIBE,
            15 to StreakLevel.FRESH_BEAT, 29 to StreakLevel.FRESH_BEAT,
            30 to StreakLevel.BLUE_HEAT, 59 to StreakLevel.BLUE_HEAT,
            60 to StreakLevel.MYTHIC_VIBE, 99 to StreakLevel.MYTHIC_VIBE,
            100 to StreakLevel.PRISM_LEGEND, 365 to StreakLevel.PRISM_LEGEND,
        )
        for ((days, level) in expected) {
            assertEquals("days=$days", level, StreakLevel.forStreak(days))
        }
    }

    @Test fun particleBudgetRisesAndCapsAt24() {
        assertEquals(0, streakFlameParticleCount(StreakLevel.COLD))
        assertEquals(4, streakFlameParticleCount(StreakLevel.TORCH))
        assertEquals(7, streakFlameParticleCount(StreakLevel.WARM_VIBE))
        assertEquals(10, streakFlameParticleCount(StreakLevel.FRESH_BEAT))
        assertEquals(14, streakFlameParticleCount(StreakLevel.BLUE_HEAT))
        assertEquals(19, streakFlameParticleCount(StreakLevel.MYTHIC_VIBE))
        assertEquals(24, streakFlameParticleCount(StreakLevel.PRISM_LEGEND))
        val counts = StreakLevel.entries.map(::streakFlameParticleCount)
        assertEquals(counts.sorted(), counts)
        assertTrue(counts.all { it in 0..24 })
        assertEquals(0f, streakFlameSpeed(StreakLevel.COLD), 0f)
        val speeds = StreakLevel.entries.map(::streakFlameSpeed)
        assertEquals(speeds.sorted(), speeds)
    }

    @Test fun fixtureDaysCoverEveryLevelOnce() {
        assertEquals(listOf(0, 3, 10, 20, 45, 75, 120), STREAK_FLAME_FIXTURE_DAYS)
        assertEquals(
            StreakLevel.entries,
            STREAK_FLAME_FIXTURE_DAYS.map(StreakLevel::forStreak),
        )
    }

    @Test fun flameStateFromListeningDates() {
        val today = 20_000L
        // Listened today: lit at the streak's level colour.
        assertEquals(
            StreakFlameState.LIT,
            streakFlameStateForDates(currentDays = 45, lastListenEpochDay = today, todayEpochDay = today),
        )
        // Listened yesterday, not yet today: still burning, at risk.
        assertEquals(
            StreakFlameState.AT_RISK,
            streakFlameStateForDates(currentDays = 45, lastListenEpochDay = today - 1, todayEpochDay = today),
        )
        // A full day without music: grey extinguished, streak reset to 0
        // by StreakState.currentStreak; recovery does not relight it.
        assertEquals(
            StreakFlameState.EXTINGUISHED,
            streakFlameStateForDates(currentDays = 0, lastListenEpochDay = today - 2, todayEpochDay = today),
        )
        assertEquals(
            StreakFlameState.EXTINGUISHED,
            streakFlameStateForDates(currentDays = 0, lastListenEpochDay = today - 30, todayEpochDay = today),
        )
        // Never listened: Cold, not extinguished.
        assertEquals(
            StreakFlameState.COLD,
            streakFlameStateForDates(currentDays = 0, lastListenEpochDay = null, todayEpochDay = today),
        )
    }

    @Test fun streakStatsLevelProgressUsesNewThresholds() {
        val stats = StreakStats(current = 16, listenedToday = true, daysSinceLastListen = 0)
        assertEquals(StreakLevel.FRESH_BEAT.ordinal, stats.level)
        assertEquals(30, stats.nextLevelAt)
        assertEquals(14, stats.daysToNextLevel)
        assertEquals(StreakFlameState.LIT, stats.flameState)
        val maxed = StreakStats(current = 120, listenedToday = true, daysSinceLastListen = 0)
        assertEquals(6, maxed.level)
        assertEquals(0, maxed.daysToNextLevel)
        assertEquals(1f, maxed.levelProgress, 0f)
        val padam = StreakStats(
            current = 0, longest = 45, listenedToday = false, daysSinceLastListen = 3,
        )
        assertEquals(StreakFlameState.EXTINGUISHED, padam.flameState)
    }

    @Test fun galleryStatusCurrentReachedLocked() {
        // Lit at 20 days (Fresh Beat), longest also 20: lower levels
        // reached, Fresh Beat current, Blue Heat and up locked.
        fun status(level: StreakLevel, current: Int, longest: Int, state: StreakFlameState) =
            streakGalleryStatus(level, current, longest, state)
        assertEquals(
            StreakGalleryStatus.REACHED,
            status(StreakLevel.COLD, 20, 20, StreakFlameState.LIT),
        )
        assertEquals(
            StreakGalleryStatus.REACHED,
            status(StreakLevel.WARM_VIBE, 20, 20, StreakFlameState.LIT),
        )
        assertEquals(
            StreakGalleryStatus.CURRENT,
            status(StreakLevel.FRESH_BEAT, 20, 20, StreakFlameState.LIT),
        )
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.BLUE_HEAT, 20, 20, StreakFlameState.LIT),
        )
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.PRISM_LEGEND, 20, 20, StreakFlameState.LIT),
        )
        // At-risk keeps the burning level current.
        assertEquals(
            StreakGalleryStatus.CURRENT,
            status(StreakLevel.BLUE_HEAT, 45, 45, StreakFlameState.AT_RISK),
        )
        // Extinguished after a 45-day best: grey is current, levels up
        // to Blue Heat stay reached/unlocked, Mythic+ locked.
        assertEquals(
            StreakGalleryStatus.CURRENT,
            status(StreakLevel.COLD, 0, 45, StreakFlameState.EXTINGUISHED),
        )
        assertEquals(
            StreakGalleryStatus.REACHED,
            status(StreakLevel.BLUE_HEAT, 0, 45, StreakFlameState.EXTINGUISHED),
        )
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.MYTHIC_VIBE, 0, 45, StreakFlameState.EXTINGUISHED),
        )
        // Never listened: grey current, everything else locked.
        assertEquals(
            StreakGalleryStatus.CURRENT,
            status(StreakLevel.COLD, 0, 0, StreakFlameState.COLD),
        )
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.TORCH, 0, 0, StreakFlameState.COLD),
        )
        // Exactly one current flame in every scenario.
        for ((current, longest, state) in listOf(
            Triple(0, 0, StreakFlameState.COLD),
            Triple(3, 3, StreakFlameState.LIT),
            Triple(120, 120, StreakFlameState.LIT),
            Triple(0, 75, StreakFlameState.EXTINGUISHED),
            Triple(10, 60, StreakFlameState.AT_RISK),
        )) {
            val currents = StreakLevel.entries.count {
                status(it, current, longest, state) == StreakGalleryStatus.CURRENT
            }
            assertEquals("current=$current state=$state", 1, currents)
        }
    }


    @Test fun galleryFlamesTickSlowerThanHeroFlame() {
        // Perf contract: up to six gallery flames burn at once, so each
        // ticks at ~20fps while the single hero flame keeps ~24fps.
        assertEquals(42L, STREAK_FLAME_FRAME_MS)
        assertTrue(STREAK_GALLERY_FRAME_MS > STREAK_FLAME_FRAME_MS)
        assertTrue(STREAK_GALLERY_FRAME_MS <= 50L)
    }
}
