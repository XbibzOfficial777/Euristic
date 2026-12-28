package com.app.euristic.shared

import kotlinx.serialization.Serializable

/**
 * Listening streak: one entry per local calendar day the user listened.
 * Days are epoch-day numbers (days since 1970-01-01 in the user's local
 * timezone); converting a timestamp to a local epoch day is the caller's job
 * (platform timezone), everything here is pure arithmetic.
 */
@Serializable
data class StreakState(
    /** Sorted, distinct local epoch days with at least one listen. */
    val days: List<Long> = emptyList(),
    /** Recovery tokens earned (one per 7-day milestone) minus tokens spent. */
    val recoveryTokens: Int = 0,
    /** Days bridged by a recovery token; count toward the current streak. */
    val recoveredDays: List<Long> = emptyList(),
) {
    val totalMusicDays: Int get() = days.size

    /** Consecutive days ending today (or yesterday, if today not yet logged). */
    fun currentStreak(todayEpochDay: Long): Int {
        val all = (days + recoveredDays).toSet()
        var cursor = when {
            todayEpochDay in all -> todayEpochDay
            todayEpochDay - 1 in all -> todayEpochDay - 1
            else -> return 0
        }
        var count = 0
        while (cursor in all) {
            count++
            cursor--
        }
        return count
    }

    fun longestStreak(): Int {
        val all = (days + recoveredDays).sorted()
        var best = 0
        var run = 0
        var previous = Long.MIN_VALUE
        for (day in all) {
            run = if (day == previous + 1) run + 1 else 1
            if (run > best) best = run
            previous = day
        }
        return best
    }

    fun level(todayEpochDay: Long): StreakLevel =
        StreakLevel.forStreak(currentStreak(todayEpochDay))

    /**
     * Record a listen on [todayEpochDay]. Idempotent per day. Crossing a
     * multiple-of-7 current streak earns one recovery token (capped at 3).
     * If exactly one day was missed and a token is available, it is spent
     * automatically to bridge the gap.
     */
    fun recordListen(todayEpochDay: Long): StreakState {
        if (todayEpochDay in days) return this
        var next = copy(days = (days + todayEpochDay).sorted())
        val missedYesterday = todayEpochDay - 1
        val dayBefore = todayEpochDay - 2
        if (missedYesterday !in next.days && missedYesterday !in next.recoveredDays &&
            dayBefore in next.days && next.recoveryTokens > 0
        ) {
            next = next.copy(
                recoveredDays = (next.recoveredDays + missedYesterday).sorted(),
                recoveryTokens = next.recoveryTokens - 1,
            )
        }
        val streak = next.currentStreak(todayEpochDay)
        if (streak > 0 && streak % 7 == 0 && next.recoveryTokens < MAX_RECOVERY_TOKENS) {
            next = next.copy(recoveryTokens = next.recoveryTokens + 1)
        }
        return next
    }

    companion object {
        const val MAX_RECOVERY_TOKENS = 3
    }
}

/**
 * Flame levels ("Tingkat api", user spec 2026-12-28): colour/shape follow
 * the active streak. COLD is the not-yet-started grey; grey because the
 * user has not listened yet today is a UI state on top of this, not a
 * level, so the streak count and its level survive the grey day.
 */
enum class StreakLevel(val minStreak: Int, val labelId: String) {
    COLD(0, "Cold"),
    LILIN(1, "Lilin"),
    PELITA(7, "Pelita"),
    OBOR(14, "Obor"),
    API_UNGGUN(30, "Api unggun"),
    SUAR(61, "Suar"),
    API_LAS(91, "Api las"),
    KOMET(183, "Komet"),
    MATAHARI(365, "Matahari"),
    GALAKSI(730, "Galaksi"),
    ;

    companion object {
        fun forStreak(streak: Int): StreakLevel =
            entries.lastOrNull { streak >= it.minStreak } ?: COLD
    }
}
