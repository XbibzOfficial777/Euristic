package com.app.euristic.ui

import com.app.euristic.shared.StreakLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreakFlameTest {

    @Test fun daysMapToFlameLevelsAtBoundaries() {
        // Tingkat api: Lilin 1, Pelita 7, Obor 14, Api unggun 30,
        // Suar 61, Api las 91, Komet 183, Matahari 365, Galaksi 730.
        val expected = mapOf(
            -3 to StreakLevel.COLD, 0 to StreakLevel.COLD,
            1 to StreakLevel.LILIN, 6 to StreakLevel.LILIN,
            7 to StreakLevel.PELITA, 13 to StreakLevel.PELITA,
            14 to StreakLevel.OBOR, 29 to StreakLevel.OBOR,
            30 to StreakLevel.API_UNGGUN, 60 to StreakLevel.API_UNGGUN,
            61 to StreakLevel.SUAR, 90 to StreakLevel.SUAR,
            91 to StreakLevel.API_LAS, 182 to StreakLevel.API_LAS,
            183 to StreakLevel.KOMET, 364 to StreakLevel.KOMET,
            365 to StreakLevel.MATAHARI, 729 to StreakLevel.MATAHARI,
            730 to StreakLevel.GALAKSI, 1500 to StreakLevel.GALAKSI,
        )
        for ((days, level) in expected) {
            assertEquals("days=$days", level, StreakLevel.forStreak(days))
        }
    }

    @Test fun particleBudgetRisesAndCapsAt24() {
        assertEquals(0, streakFlameParticleCount(StreakLevel.COLD))
        assertEquals(3, streakFlameParticleCount(StreakLevel.LILIN))
        assertEquals(7, streakFlameParticleCount(StreakLevel.OBOR))
        assertEquals(13, streakFlameParticleCount(StreakLevel.SUAR))
        assertEquals(19, streakFlameParticleCount(StreakLevel.KOMET))
        assertEquals(24, streakFlameParticleCount(StreakLevel.GALAKSI))
        val counts = StreakLevel.entries.map(::streakFlameParticleCount)
        assertEquals(counts.sorted(), counts)
        assertTrue(counts.all { it in 0..24 })
        assertEquals(0f, streakFlameSpeed(StreakLevel.COLD), 0f)
        val speeds = StreakLevel.entries.map(::streakFlameSpeed)
        assertEquals(speeds.sorted(), speeds)
    }

    @Test fun fixtureDaysCoverEveryLevelOnce() {
        assertEquals(listOf(0, 1, 7, 14, 30, 61, 91, 183, 365, 730), STREAK_FLAME_FIXTURE_DAYS)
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
        // Listened yesterday, not yet today: grey until today's song
        // (reference: 17 hari, 0 menit hari ini, api abu), streak kept.
        assertEquals(
            StreakFlameState.AT_RISK,
            streakFlameStateForDates(currentDays = 17, lastListenEpochDay = today - 1, todayEpochDay = today),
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
        // 17 hari = Obor, 13 hari lagi menuju Api unggun (reference).
        val stats = StreakStats(current = 17, listenedToday = false, daysSinceLastListen = 1)
        assertEquals(StreakLevel.OBOR.ordinal, stats.level)
        assertEquals(30, stats.nextLevelAt)
        assertEquals(13, stats.daysToNextLevel)
        assertEquals(StreakFlameState.AT_RISK, stats.flameState)
        val maxed = StreakStats(current = 730, listenedToday = true, daysSinceLastListen = 0)
        assertEquals(9, maxed.level)
        assertEquals(0, maxed.daysToNextLevel)
        assertEquals(1f, maxed.levelProgress, 0f)
        val padam = StreakStats(
            current = 0, longest = 45, listenedToday = false, daysSinceLastListen = 3,
        )
        assertEquals(StreakFlameState.EXTINGUISHED, padam.flameState)
    }

    @Test fun galleryStatusCurrentReachedLocked() {
        // 17 hari, belum dengar hari ini (grey card flame): Obor is
        // still "Api kamu sekarang", Lilin/Pelita Terbuka, Api unggun
        // and up locked (13 hari lagi to Api unggun).
        fun status(level: StreakLevel, current: Int, longest: Int, state: StreakFlameState) =
            streakGalleryStatus(level, current, longest, state)
        assertEquals(
            StreakGalleryStatus.REACHED,
            status(StreakLevel.LILIN, 17, 17, StreakFlameState.AT_RISK),
        )
        assertEquals(
            StreakGalleryStatus.REACHED,
            status(StreakLevel.PELITA, 17, 17, StreakFlameState.AT_RISK),
        )
        assertEquals(
            StreakGalleryStatus.CURRENT,
            status(StreakLevel.OBOR, 17, 17, StreakFlameState.AT_RISK),
        )
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.API_UNGGUN, 17, 17, StreakFlameState.AT_RISK),
        )
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.GALAKSI, 17, 17, StreakFlameState.AT_RISK),
        )
        // Lit today at the same streak: same current level.
        assertEquals(
            StreakGalleryStatus.CURRENT,
            status(StreakLevel.OBOR, 17, 17, StreakFlameState.LIT),
        )
        // Extinguished after a 45-day best: no current burning level,
        // levels up to Api unggun stay Terbuka, Suar+ locked.
        assertEquals(
            StreakGalleryStatus.CURRENT,
            status(StreakLevel.COLD, 0, 45, StreakFlameState.EXTINGUISHED),
        )
        assertEquals(
            StreakGalleryStatus.REACHED,
            status(StreakLevel.API_UNGGUN, 0, 45, StreakFlameState.EXTINGUISHED),
        )
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.SUAR, 0, 45, StreakFlameState.EXTINGUISHED),
        )
        // Never listened: everything burning is locked.
        assertEquals(
            StreakGalleryStatus.LOCKED,
            status(StreakLevel.LILIN, 0, 0, StreakFlameState.COLD),
        )
        // Exactly one current flame in every scenario (Cold counts
        // when out; the gallery itself lists Lilin..Galaksi only).
        for ((current, longest, state) in listOf(
            Triple(0, 0, StreakFlameState.COLD),
            Triple(3, 3, StreakFlameState.LIT),
            Triple(17, 17, StreakFlameState.AT_RISK),
            Triple(800, 800, StreakFlameState.LIT),
            Triple(0, 75, StreakFlameState.EXTINGUISHED),
        )) {
            val currents = StreakLevel.entries.count {
                status(it, current, longest, state) == StreakGalleryStatus.CURRENT
            }
            assertEquals("current=$current state=$state", 1, currents)
        }
    }

    @Test fun galleryFlamesTickSlowerThanHeroFlame() {
        // Perf contract: up to nine gallery flames burn at once, so each
        // ticks at ~20fps while the single hero flame keeps ~24fps.
        assertEquals(42L, STREAK_FLAME_FRAME_MS)
        assertTrue(STREAK_GALLERY_FRAME_MS > STREAK_FLAME_FRAME_MS)
        assertTrue(STREAK_GALLERY_FRAME_MS <= 50L)
    }
}
