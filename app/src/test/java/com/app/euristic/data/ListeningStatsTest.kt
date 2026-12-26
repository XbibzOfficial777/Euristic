package com.app.euristic.data

import com.app.euristic.shared.StreakState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ListeningStatsTest {

    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")

    private fun entry(
        id: String,
        artist: String = "Artist $id",
        durationMinutes: Long = 4,
        playedAt: LocalDateTime,
        playCount: Int = 1,
        source: SongSource = SongSource.YOUTUBE,
    ): HistoryEntry = HistoryEntry(
        song = Song(
            id = id,
            title = "Song $id",
            artist = artist,
            album = "Album $id",
            durationMs = durationMinutes * 60_000L,
            source = source,
        ),
        playedAt = playedAt.atZone(zone).toInstant().toEpochMilli(),
        playCount = playCount,
    )

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): LocalDateTime =
        LocalDateTime.of(year, month, day, hour, 0)

    // ---- windows ----

    @Test
    fun `month quarter year windows honour offsets`() {
        val today = LocalDate.of(2026, 12, 27)
        val month = ListeningStats.window(RecapPeriod.MONTH, 0, today)
        assertEquals(LocalDate.of(2026, 12, 1), month.start)
        assertEquals(LocalDate.of(2027, 1, 1), month.endExclusive)
        assertTrue(month.contains(today))
        assertFalse(month.contains(LocalDate.of(2026, 11, 30)))

        val quarter = ListeningStats.window(RecapPeriod.QUARTER, 0, today)
        assertEquals(LocalDate.of(2026, 10, 1), quarter.start)
        assertEquals(LocalDate.of(2027, 1, 1), quarter.endExclusive)
        assertEquals(4, quarter.quarter)

        val previousQuarter = ListeningStats.window(RecapPeriod.QUARTER, -1, today)
        assertEquals(LocalDate.of(2026, 7, 1), previousQuarter.start)
        assertEquals(3, previousQuarter.quarter)

        val year = ListeningStats.window(RecapPeriod.YEAR, -1, today)
        assertEquals(LocalDate.of(2025, 1, 1), year.start)
        assertEquals(LocalDate.of(2026, 1, 1), year.endExclusive)

        val all = ListeningStats.window(RecapPeriod.ALL, -5, today)
        assertEquals(0, all.offset)
        assertTrue(all.contains(LocalDate.of(1999, 1, 1)))
    }

    // ---- today / week minutes ----

    @Test
    fun `today minutes count distinct songs once and unknown duration as zero`() {
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("a", durationMinutes = 4, playedAt = at(2026, 12, 27, 9), playCount = 10),
            entry("b", durationMinutes = 6, playedAt = at(2026, 12, 27, 10), playCount = 3),
            entry("c", durationMinutes = 0, playedAt = at(2026, 12, 27, 11), playCount = 2),
            entry("d", durationMinutes = 30, playedAt = at(2026, 12, 26, 11), playCount = 1),
        )
        val summary = ListeningStats.today(history, zone, today)
        // 4 + 6 minutes, not multiplied by lifetime play counts.
        assertEquals(10L, summary.minutes)
        assertEquals(3, summary.songCount)
        assertEquals(1, summary.unknownDurationSongs)
        assertEquals("c", summary.lastEntry?.song?.id)
    }

    @Test
    fun `week chart is monday to sunday with per day minutes`() {
        // 2026-12-27 is a Sunday; its week starts Monday 2026-12-21.
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("mon", durationMinutes = 10, playedAt = at(2026, 12, 21)),
            entry("sun", durationMinutes = 5, playedAt = at(2026, 12, 27)),
            entry("old", durationMinutes = 99, playedAt = at(2026, 12, 20)),
        )
        val week = ListeningStats.week(history, zone, today)
        assertEquals(7, week.size)
        assertEquals(LocalDate.of(2026, 12, 21), week.first().date)
        assertEquals(LocalDate.of(2026, 12, 27), week.last().date)
        assertEquals(10L, week.first().minutes)
        assertEquals(5L, week.last().minutes)
        assertEquals(15L, week.sumOf { it.minutes })
    }

    // ---- recap aggregation ----

    @Test
    fun `all time minutes multiply duration by recorded plays`() {
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("a", artist = "Sari", durationMinutes = 4, playedAt = at(2026, 12, 27), playCount = 10),
            entry("b", artist = "Sari", durationMinutes = 3, playedAt = at(2025, 5, 1), playCount = 2),
            entry("c", artist = "Bima", durationMinutes = 0, playedAt = at(2024, 1, 1), playCount = 7),
        )
        val summary = ListeningStats.summarize(
            history, ListeningStats.window(RecapPeriod.ALL, 0, today), zone, today = today,
        )
        assertEquals(46L, summary.minutes) // 4*10 + 3*2 + 0
        assertEquals(3, summary.songCount)
        assertEquals(2, summary.artistCount)
        assertEquals(19, summary.totalPlays)
        assertEquals(1, summary.unknownDurationSongs)
        assertEquals("a", summary.topSongs.first().entry.song.id)
        assertEquals("Sari", summary.topArtists.first().name)
        assertEquals(12, summary.topArtists.first().totalPlays)
    }

    @Test
    fun `windowed recap excludes outside entries and counts songs once`() {
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("in", artist = "Sari", durationMinutes = 4, playedAt = at(2026, 12, 2), playCount = 50),
            entry("out", artist = "Bima", durationMinutes = 4, playedAt = at(2026, 11, 30), playCount = 50),
        )
        val summary = ListeningStats.summarize(
            history, ListeningStats.window(RecapPeriod.MONTH, 0, today), zone, today = today,
        )
        assertEquals(1, summary.songCount)
        assertEquals(4L, summary.minutes)
        assertEquals(1, summary.musicDays)
    }

    @Test
    fun `music days prefer streak day records inside the window`() {
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("a", playedAt = at(2026, 12, 27), playCount = 1),
        )
        val streak = StreakState(
            days = listOf(
                LocalDate.of(2026, 12, 25).toEpochDay(),
                LocalDate.of(2026, 12, 26).toEpochDay(),
                LocalDate.of(2026, 12, 27).toEpochDay(),
                LocalDate.of(2026, 11, 1).toEpochDay(),
            ),
        )
        val summary = ListeningStats.summarize(
            history, ListeningStats.window(RecapPeriod.MONTH, 0, today), zone,
            streak = streak, today = today,
        )
        assertEquals(3, summary.musicDays)
    }

    // ---- genre ----

    @Test
    fun `genre shares use real metadata with unknown bucket`() {
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("a", playedAt = at(2026, 12, 27), playCount = 6),
            entry("b", playedAt = at(2026, 12, 26), playCount = 2),
            entry("c", playedAt = at(2026, 12, 25), playCount = 2),
        )
        val summary = ListeningStats.summarize(
            history, ListeningStats.window(RecapPeriod.ALL, 0, today), zone,
            genreBySongId = mapOf("a" to "Pop", "b" to "Jazz"),
            today = today,
        )
        assertTrue(summary.genresAreReal)
        assertEquals(GenreLabel.Known("Pop"), summary.genres[0].label)
        assertEquals(60, summary.genres[0].percent)
        assertTrue(summary.genres.any { it.label == GenreLabel.Unknown && it.percent == 20 })
    }

    @Test
    fun `without genre metadata the real source mix is reported`() {
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("a", playedAt = at(2026, 12, 27), playCount = 3, source = SongSource.YOUTUBE),
            entry("b", playedAt = at(2026, 12, 26), playCount = 1, source = SongSource.LOCAL),
        )
        val summary = ListeningStats.summarize(
            history, ListeningStats.window(RecapPeriod.ALL, 0, today), zone, today = today,
        )
        assertFalse(summary.genresAreReal)
        assertEquals(
            GenreLabel.SourceCategory(SongSource.YOUTUBE), summary.genres[0].label,
        )
        assertEquals(75, summary.genres[0].percent)
        assertEquals(25, summary.genres[1].percent)
    }

    // ---- pattern / moments / persona ----

    @Test
    fun `pattern finds dominant hour percent and days`() {
        val history = listOf(
            entry("a", playedAt = at(2026, 12, 25, 21)),
            entry("b", playedAt = at(2026, 12, 26, 21)),
            entry("c", playedAt = at(2026, 12, 27, 21)),
            entry("d", playedAt = at(2026, 12, 27, 9)),
        )
        val pattern = ListeningStats.pattern(history, zone)
        assertEquals(21, pattern.dominantHour)
        assertEquals(75, pattern.dominantPercent)
        assertEquals(3, pattern.dominantDays)
        assertEquals(3, pattern.totalDays)
        assertEquals(3, pattern.hourCounts[21])
        assertEquals(24, pattern.hourCounts.size)
    }

    @Test
    fun `moments come from real entries and omit unsupported kinds`() {
        val history = listOf(
            entry("open", artist = "Sari", playedAt = at(2026, 10, 2, 10), playCount = 5),
            entry("find", artist = "Bima", playedAt = at(2026, 12, 20, 15), playCount = 1),
            entry("repeat", artist = "Sari", playedAt = at(2026, 12, 21, 16), playCount = 9),
            entry("night", artist = "Rara", playedAt = at(2026, 12, 22, 1), playCount = 2),
        )
        val moments = ListeningStats.moments(history, zone)
        val byKind = moments.associateBy { it.kind }
        assertEquals("open", byKind[MomentKind.OPENING]?.entry?.song?.id)
        assertEquals("find", byKind[MomentKind.DISCOVERY]?.entry?.song?.id)
        assertEquals("repeat", byKind[MomentKind.REPEAT]?.entry?.song?.id)
        assertEquals("night", byKind[MomentKind.LATE_NIGHT]?.entry?.song?.id)
        assertEquals("Sari", byKind[MomentKind.LOYAL_FRIEND]?.artist)

        val daytimeOnly = listOf(
            entry("x", playedAt = at(2026, 12, 27, 12), playCount = 1),
        )
        val kinds = ListeningStats.moments(daytimeOnly, zone).map { it.kind }
        assertFalse(MomentKind.LATE_NIGHT in kinds)
        assertFalse(MomentKind.REPEAT in kinds)
    }

    @Test
    fun `persona reflects repeat explorer and night patterns`() {
        val repeatHistory = (1..4).map {
            entry("r$it", playedAt = at(2026, 12, 20 + it, 20), playCount = 5)
        }
        val repeatPersona = ListeningStats.persona(
            repeatHistory, ListeningStats.pattern(repeatHistory, zone), currentStreak = 2,
        )
        assertEquals(PersonaKind.REPEAT_LOVER, repeatPersona.kind)

        val explorerHistory = (1..24).map {
            entry("e$it", playedAt = at(2026, 12, 1 + (it % 20), 14), playCount = 1)
        }
        val explorerPersona = ListeningStats.persona(
            explorerHistory, ListeningStats.pattern(explorerHistory, zone), currentStreak = 1,
        )
        assertEquals(PersonaKind.EXPLORER, explorerPersona.kind)

        val nightHistory = (1..5).map {
            entry("n$it", playedAt = at(2026, 12, 20 + it, 23), playCount = 2)
        }
        val nightPersona = ListeningStats.persona(
            nightHistory, ListeningStats.pattern(nightHistory, zone), currentStreak = 3,
        )
        assertEquals(PersonaKind.NIGHT_OWL, nightPersona.kind)
    }

    // ---- streak ----

    @Test
    fun `streak summary merges history days and recovery`() {
        val today = LocalDate.of(2026, 12, 27)
        val history = listOf(
            entry("a", playedAt = at(2026, 12, 27, 9)),
            entry("b", playedAt = at(2026, 12, 25, 9)),
        )
        val streak = StreakState(
            days = listOf(LocalDate.of(2026, 12, 24).toEpochDay()),
            recoveryTokens = 1,
            recoveredDays = listOf(LocalDate.of(2026, 12, 26).toEpochDay()),
        )
        val summary = ListeningStats.streakSummary(history, streak, zone, today)
        // 24, 25, 26 (recovered), 27 = 4 consecutive days.
        assertEquals(4, summary.current)
        assertEquals(4, summary.longest)
        assertEquals(3, summary.musicDays)
        assertEquals(1, summary.recoveryTokens)
        assertTrue(summary.listenedToday)
    }

    @Test
    fun `empty history yields empty summary without invented numbers`() {
        val today = LocalDate.of(2026, 12, 27)
        val summary = ListeningStats.summarize(
            emptyList(), ListeningStats.window(RecapPeriod.QUARTER, 0, today), zone,
            today = today,
        )
        assertTrue(summary.isEmpty)
        assertEquals(0L, summary.minutes)
        assertEquals(0, summary.songCount)
        assertTrue(summary.genres.isEmpty())
        assertTrue(summary.moments.isEmpty())
        assertNull(summary.pattern.dominantHour)
    }

    // ---- Titik Temu blend ----

    @Test
    fun `blend link and code round trip liked ids`() {
        val ids = listOf("abc123", "local,uri with space", "xyz")
        val link = BlendPayload.encodeLink(ids, "Sari")
        val fromLink = BlendPayload.decode(link)
        assertEquals("Sari", fromLink?.name)
        assertEquals(ids, fromLink?.likedIds)

        val code = BlendPayload.encodeCode(ids)
        assertTrue(code.startsWith("EUR1."))
        assertEquals(ids, BlendPayload.decode(code)?.likedIds)

        assertNull(BlendPayload.decode("not a blend"))
        assertNull(BlendPayload.decode(""))
    }

    @Test
    fun `blend match counts common songs and percent of smaller`() {
        val match = BlendPayload.match(
            ownLikedIds = listOf("a", "b", "c", "d"),
            theirLikedIds = listOf("b", "d", "e"),
        )
        assertEquals(listOf("b", "d"), match.commonIds)
        assertEquals(67, match.percentOfSmaller)
        assertEquals(0, BlendPayload.match(emptyList(), listOf("a")).percentOfSmaller)
    }

    // ---- Tebak Lagu ----

    @Test
    fun `daily challenge is deterministic with distinct choices`() {
        val pool = (1..12).map {
            Song(id = "s$it", title = "Song $it", artist = "Artist $it", durationMs = 200_000)
        }
        val date = LocalDate.of(2026, 12, 27)
        val first = GuessGame.dailyRounds(pool, date)
        val second = GuessGame.dailyRounds(pool, date)
        assertEquals(GuessGame.DAILY_ROUNDS, first.size)
        assertEquals(first.map { it.answer.id }, second.map { it.answer.id })
        assertEquals(first.size, first.map { it.answer.id }.distinct().size)
        first.forEach { round ->
            assertEquals(GuessGame.CHOICES, round.choices.size)
            assertEquals(round.choices.size, round.choices.map { it.id }.distinct().size)
            assertTrue(round.choices.any { it.id == round.answer.id })
        }
        assertTrue(GuessGame.dailyRounds(pool.take(1), date).isEmpty())
    }

    @Test
    fun `guess round excludes previous answer and snippet start is bounded`() {
        val pool = (1..8).map {
            Song(id = "s$it", title = "Song $it", artist = "Artist $it", durationMs = 240_000)
        }
        repeat(20) { seed ->
            val round = GuessGame.round(pool, seed.toLong(), excludeId = "s1")
            assertTrue(round != null && round.answer.id != "s1")
        }
        val start = GuessGame.snippetStartMs(240_000, seed = 42)
        assertTrue(start in 72_000..132_000)
        assertEquals(0L, GuessGame.snippetStartMs(0, seed = 42))
        assertEquals(0L, GuessGame.snippetStartMs(10_000, seed = 42))
    }

    @Test
    fun `handle sanitizing strips at sign and spaces`() {
        assertEquals("sari.music", YouLocalStore.sanitizeHandle(" @sari.music "))
        assertEquals("sarimusic", YouLocalStore.sanitizeHandle("sari music"))
        assertEquals("", YouLocalStore.sanitizeHandle("  "))
    }
}
