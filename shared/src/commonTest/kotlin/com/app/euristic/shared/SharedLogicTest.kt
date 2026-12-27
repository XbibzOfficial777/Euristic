package com.app.euristic.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedLogicTest {

    @Test
    fun streakCountsCurrentLongestAndTotal() {
        var state = StreakState()
        for (day in listOf(100L, 101L, 102L, 104L, 105L)) {
            state = state.recordListen(day)
        }
        assertEquals(5, state.totalMusicDays)
        assertEquals(3, state.longestStreak())
        assertEquals(2, state.currentStreak(105L))
        assertEquals(2, state.currentStreak(106L))
        assertEquals(0, state.currentStreak(107L))
    }

    @Test
    fun streakRecoveryBridgesOneMissedDay() {
        var state = StreakState()
        for (day in 200L..206L) state = state.recordListen(day)
        assertEquals(1, state.recoveryTokens)
        state = state.recordListen(208L)
        assertEquals(listOf(207L), state.recoveredDays)
        assertEquals(0, state.recoveryTokens)
        assertEquals(9, state.currentStreak(208L))
    }

    @Test
    fun streakLevelsFollowFlameSpec() {
        assertEquals(StreakLevel.COLD, StreakLevel.forStreak(0))
        assertEquals(StreakLevel.TORCH, StreakLevel.forStreak(1))
        assertEquals(StreakLevel.TORCH, StreakLevel.forStreak(7))
        assertEquals(StreakLevel.WARM_VIBE, StreakLevel.forStreak(8))
        assertEquals(StreakLevel.FRESH_BEAT, StreakLevel.forStreak(15))
        assertEquals(StreakLevel.BLUE_HEAT, StreakLevel.forStreak(30))
        assertEquals(StreakLevel.BLUE_HEAT, StreakLevel.forStreak(45))
        assertEquals(StreakLevel.MYTHIC_VIBE, StreakLevel.forStreak(60))
        assertEquals(StreakLevel.PRISM_LEGEND, StreakLevel.forStreak(100))
    }

    @Test
    fun listenTogetherExtrapolatesAndResyncs() {
        val state = ListenTogetherState(
            roomCode = "ABC234",
            songId = "song1",
            positionMs = 10_000L,
            durationMs = 200_000L,
            playing = true,
            sentAtMs = 1_000_000L,
        )
        assertEquals(15_000L, state.extrapolatedPositionMs(1_005_000L))
        assertFalse(state.needsResync(15_400L, 1_005_000L))
        assertTrue(state.needsResync(20_000L, 1_005_000L))
        assertEquals(state, ListenTogetherState.fromJson(state.toJson()))
        assertTrue(ListenTogetherRoom.isValidCode("ABC234"))
        assertEquals("ABC234", ListenTogetherRoom.codeFromLink("euristic://listen-together/ABC234"))
        assertTrue(ListenTogetherRoom.isValidCode(ListenTogetherRoom.codeForSeed(42L)))
    }

    @Test
    fun chorusFindsRepeatedBlock() {
        val lines = listOf(
            ChorusLine(0L, 1_000L, "verse one"),
            ChorusLine(1_000L, 2_000L, "we sing together"),
            ChorusLine(2_000L, 3_000L, "under neon lights"),
            ChorusLine(3_000L, 4_000L, "verse two"),
            ChorusLine(4_000L, 5_000L, "We sing together!"),
            ChorusLine(5_000L, 6_000L, "under neon lights"),
        )
        val span = ChorusDetector.detect(lines)
        assertEquals(1, span?.firstLineIndex)
        assertEquals(1_000L, span?.startMs)
        assertEquals(2, span?.repetitions)
        assertNull(ChorusDetector.detect(lines.take(3)))
    }

    @Test
    fun trackMatchScoresExactAboveThreshold() {
        val source = TrackRef("Midnight City (Official Video)", "The Band", 240_000L)
        val exact = TrackRef("Midnight City", "The Band", 241_000L)
        val other = TrackRef("Other Song", "Someone Else", 100_000L)
        assertTrue(TrackMatch.score(source, exact) >= 70)
        assertEquals(0, TrackMatch.bestIndex(source, listOf(exact, other)))
        assertEquals("midnight city", TrackMatch.normalize("Midnight City [Remix]"))
    }

    @Test
    fun atomicCounterAndLatest() {
        val counter = AtomicCounter()
        counter.increment()
        assertEquals(3L, counter.add(2L))
        val latest = AtomicLatest("a")
        latest.set("b")
        assertEquals("b", latest.get())
        assertEquals(1L, latest.changeCount())
    }
}
