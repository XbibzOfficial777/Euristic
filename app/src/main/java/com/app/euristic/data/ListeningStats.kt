package com.app.euristic.data

import android.content.Context
import androidx.core.content.edit
import com.app.euristic.shared.StreakState
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Listening statistics for the Kamu tab and Kilas Balik, derived only from
 * the real local history ([HistoryEntry] rows from Room via LibraryStore).
 *
 * Honesty model, because history is aggregated per song: [HistoryEntry]
 * stores the *last* time a song was played plus its lifetime play count,
 * not one row per play event. Therefore:
 * - All-time minutes estimate every recorded play:
 *   sum of `durationMs * playCount`.
 * - A bounded window (today / this week / month / quarter / year) counts
 *   each distinct song whose last play falls inside the window once
 *   (`durationMs * 1`). Repeats of the same song inside the window are
 *   not recorded separately, so windowed minutes are a lower-bound
 *   estimate and the UI labels them as such.
 * - Songs with unknown duration (`durationMs <= 0`) contribute 0 minutes
 *   and are counted in [ListeningSummary.unknownDurationSongs] so the UI
 *   can say so instead of inventing a duration.
 * - Music days and the streak come from [StreakState] day records when
 *   available (real per-day data), falling back to distinct last-play
 *   dates from history.
 *
 * Genre metadata does not exist on [Song] yet. [summarize] accepts an
 * optional genre map so the Genre Teratas card works unchanged once
 * metadata is added; until then it groups by the real source category
 * (YouTube / local / download) and the UI labels that basis honestly.
 */

enum class RecapPeriod { MONTH, QUARTER, YEAR, ALL }

/** A calendar window in the user's local timezone. Null bounds = all time. */
data class PeriodWindow(
    val period: RecapPeriod,
    /** 0 = current period, -1 = previous, and so on. Always 0 for ALL. */
    val offset: Int,
    val start: LocalDate?,
    val endExclusive: LocalDate?,
) {
    val isCurrent: Boolean get() = offset == 0

    fun contains(date: LocalDate): Boolean =
        (start == null || !date.isBefore(start)) &&
            (endExclusive == null || date.isBefore(endExclusive))

    /** Quarter number 1..4 for QUARTER windows, null otherwise. */
    val quarter: Int? get() = start?.let { (it.monthValue - 1) / 3 + 1 }
}

enum class MomentKind { OPENING, DISCOVERY, REPEAT, LATE_NIGHT, LOYAL_FRIEND }

enum class PersonaKind {
    NIGHT_OWL, DAWN_CHORUS, DAYTIME_DRIVER, EVENING_WIND_DOWN,
    REPEAT_LOVER, EXPLORER, STEADY_FLAME, CASUAL_LISTENER,
}

sealed interface GenreLabel {
    data class Known(val name: String) : GenreLabel
    data class SourceCategory(val source: SongSource) : GenreLabel
    data object Unknown : GenreLabel
}

data class GenreShare(
    val label: GenreLabel,
    /** Whole percent of recorded plays, 0..100. */
    val percent: Int,
    val plays: Int,
    val songCount: Int,
)

data class RankedSong(
    val entry: HistoryEntry,
    /** Estimated listening time on the same basis as the summary. */
    val estimatedMs: Long,
    /** 0..1 relative to the top song, for the ranking bar. */
    val barFraction: Float,
)

data class RankedArtist(
    val name: String,
    val songCount: Int,
    /** Lifetime plays of this artist's songs in the window. */
    val totalPlays: Int,
    val estimatedMs: Long,
    val lastPlayedAt: Long,
    val representative: Song,
    val barFraction: Float,
)

data class Moment(
    val kind: MomentKind,
    val entry: HistoryEntry,
    /** For LOYAL_FRIEND: the artist name; empty otherwise. */
    val artist: String = "",
)

data class ListeningPattern(
    /** Last-play events per local hour 0..23. */
    val hourCounts: List<Int>,
    val dominantHour: Int?,
    /** Whole percent of last-play events in the dominant hour. */
    val dominantPercent: Int,
    /** Distinct dates with a last play inside the dominant hour. */
    val dominantDays: Int,
    /** Distinct dates with any last play in the window. */
    val totalDays: Int,
)

data class Persona(
    val kind: PersonaKind,
    val dominantHour: Int?,
    /** Lifetime plays per distinct song in the window. */
    val playsPerSong: Float,
    val currentStreak: Int,
)

data class ListeningSummary(
    val window: PeriodWindow,
    /** Entries in the window, most recently played first. */
    val entries: List<HistoryEntry>,
    val estimatedMs: Long,
    val songCount: Int,
    val artistCount: Int,
    val musicDays: Int,
    /** Lifetime plays of the songs in the window. */
    val totalPlays: Int,
    val unknownDurationSongs: Int,
    val topSongs: List<RankedSong>,
    val topArtists: List<RankedArtist>,
    val genres: List<GenreShare>,
    /** True when [genres] are real genre metadata, false for source mix. */
    val genresAreReal: Boolean,
    val moments: List<Moment>,
    val pattern: ListeningPattern,
    val persona: Persona,
) {
    val minutes: Long get() = estimatedMs / 60_000L
    val isEmpty: Boolean get() = entries.isEmpty()
}

data class DayListening(
    val date: LocalDate,
    val estimatedMs: Long,
    val songCount: Int,
) {
    val minutes: Long get() = estimatedMs / 60_000L
}

data class TodaySummary(
    val date: LocalDate,
    val estimatedMs: Long,
    val songCount: Int,
    val unknownDurationSongs: Int,
    val lastEntry: HistoryEntry?,
) {
    val minutes: Long get() = estimatedMs / 60_000L
}

data class StreakSummary(
    val current: Int,
    val longest: Int,
    val musicDays: Int,
    val recoveryTokens: Int,
    val listenedToday: Boolean,
    /** Whole days since the last listen; null = never listened. Drives
     *  the flame state (lit / at-risk / grey extinguished). */
    val daysSinceLastListen: Int? = null,
)

object ListeningStats {

    fun window(period: RecapPeriod, offset: Int, today: LocalDate): PeriodWindow =
        when (period) {
            RecapPeriod.ALL -> PeriodWindow(period, 0, null, null)
            RecapPeriod.MONTH -> {
                val start = today.withDayOfMonth(1).plusMonths(offset.toLong())
                PeriodWindow(period, offset, start, start.plusMonths(1))
            }
            RecapPeriod.QUARTER -> {
                val firstMonth = ((today.monthValue - 1) / 3) * 3 + 1
                val start = LocalDate.of(today.year, firstMonth, 1)
                    .plusMonths(offset.toLong() * 3)
                PeriodWindow(period, offset, start, start.plusMonths(3))
            }
            RecapPeriod.YEAR -> {
                val start = LocalDate.of(today.year, 1, 1).plusYears(offset.toLong())
                PeriodWindow(period, offset, start, start.plusYears(1))
            }
        }

    fun localDateTime(epochMs: Long, zone: ZoneId): LocalDateTime =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDateTime()

    /**
     * Estimated listening time for one entry. [countAllPlays] multiplies by
     * the lifetime play count (all-time basis); otherwise the song counts
     * once (windowed basis). Unknown duration contributes 0.
     */
    fun estimatedMs(entry: HistoryEntry, countAllPlays: Boolean): Long {
        val duration = entry.song.durationMs.coerceAtLeast(0L)
        val plays = if (countAllPlays) entry.playCount.coerceAtLeast(1) else 1
        return duration * plays
    }

    /** Entries whose last play falls in [window], newest first. */
    fun entriesIn(
        history: List<HistoryEntry>,
        window: PeriodWindow,
        zone: ZoneId,
    ): List<HistoryEntry> = history
        .filter { entry ->
            when {
                window.period == RecapPeriod.ALL -> true
                entry.playedAt <= 0L -> false
                else -> window.contains(localDateTime(entry.playedAt, zone).toLocalDate())
            }
        }
        .sortedByDescending { it.playedAt }

    fun today(history: List<HistoryEntry>, zone: ZoneId, today: LocalDate): TodaySummary {
        val entries = history
            .filter { it.playedAt > 0L && localDateTime(it.playedAt, zone).toLocalDate() == today }
            .sortedByDescending { it.playedAt }
        return TodaySummary(
            date = today,
            estimatedMs = entries.sumOf { estimatedMs(it, countAllPlays = false) },
            songCount = entries.size,
            unknownDurationSongs = entries.count { it.song.durationMs <= 0L },
            lastEntry = entries.firstOrNull(),
        )
    }

    /** Monday..Sunday of the week containing [today]. */
    fun week(history: List<HistoryEntry>, zone: ZoneId, today: LocalDate): List<DayListening> {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val byDate = history
            .filter { it.playedAt > 0L }
            .groupBy { localDateTime(it.playedAt, zone).toLocalDate() }
        return (0L..6L).map { delta ->
            val date = monday.plusDays(delta)
            val entries = byDate[date].orEmpty()
            DayListening(
                date = date,
                estimatedMs = entries.sumOf { estimatedMs(it, countAllPlays = false) },
                songCount = entries.size,
            )
        }
    }

    /**
     * Streak from the persisted [StreakState] merged with distinct
     * last-play dates, so imported history without a streak record still
     * shows its real consecutive days. Recovery days count toward the
     * current streak exactly as [StreakState.currentStreak] defines.
     */
    fun streakSummary(
        history: List<HistoryEntry>,
        streak: StreakState,
        zone: ZoneId,
        today: LocalDate,
    ): StreakSummary {
        val historyDays = history
            .filter { it.playedAt > 0L }
            .map { localDateTime(it.playedAt, zone).toLocalDate().toEpochDay() }
        val merged = StreakState(
            days = (streak.days + historyDays).distinct().sorted(),
            recoveryTokens = streak.recoveryTokens,
            recoveredDays = streak.recoveredDays,
        )
        val todayEpoch = today.toEpochDay()
        return StreakSummary(
            current = merged.currentStreak(todayEpoch),
            longest = merged.longestStreak(),
            musicDays = merged.totalMusicDays,
            recoveryTokens = merged.recoveryTokens,
            listenedToday = todayEpoch in merged.days,
            daysSinceLastListen = merged.days.maxOrNull()?.let { (todayEpoch - it).toInt() },
        )
    }

    fun summarize(
        history: List<HistoryEntry>,
        window: PeriodWindow,
        zone: ZoneId,
        streak: StreakState = StreakState(),
        genreBySongId: Map<String, String> = emptyMap(),
        today: LocalDate = LocalDate.now(zone),
    ): ListeningSummary {
        val entries = entriesIn(history, window, zone)
        val countAllPlays = window.period == RecapPeriod.ALL
        val estimated = entries.sumOf { estimatedMs(it, countAllPlays) }

        val historyDays = entries
            .filter { it.playedAt > 0L }
            .map { localDateTime(it.playedAt, zone).toLocalDate() }
            .distinct()
        val streakDaysInWindow = streak.days
            .map { LocalDate.ofEpochDay(it) }
            .filter { window.contains(it) }
            .distinct()
        val musicDays = maxOf(historyDays.size, streakDaysInWindow.size)

        val rankedSongs = rankSongs(entries, countAllPlays)
        val rankedArtists = rankArtists(entries, countAllPlays)
        val (genres, genresAreReal) = genreShares(entries, genreBySongId)
        val pattern = pattern(entries, zone)
        val streakInfo = streakSummary(history, streak, zone, today)

        return ListeningSummary(
            window = window,
            entries = entries,
            estimatedMs = estimated,
            songCount = entries.map { it.song.id }.distinct().size,
            artistCount = entries.map { it.song.artist.trim() }
                .filter { it.isNotEmpty() }.distinct().size,
            musicDays = musicDays,
            totalPlays = entries.sumOf { it.playCount.coerceAtLeast(1) },
            unknownDurationSongs = entries.count { it.song.durationMs <= 0L },
            topSongs = rankedSongs,
            topArtists = rankedArtists,
            genres = genres,
            genresAreReal = genresAreReal,
            moments = moments(entries, zone),
            pattern = pattern,
            persona = persona(entries, pattern, streakInfo.current),
        )
    }

    private fun rankSongs(entries: List<HistoryEntry>, countAllPlays: Boolean): List<RankedSong> {
        val sorted = entries.sortedWith(
            compareByDescending<HistoryEntry> { it.playCount }
                .thenByDescending { estimatedMs(it, countAllPlays = true) }
                .thenByDescending { it.playedAt },
        )
        val topPlays = sorted.firstOrNull()?.playCount?.coerceAtLeast(1) ?: 1
        return sorted.map { entry ->
            RankedSong(
                entry = entry,
                estimatedMs = estimatedMs(entry, countAllPlays),
                barFraction = (entry.playCount.toFloat() / topPlays).coerceIn(0f, 1f),
            )
        }
    }

    private fun rankArtists(
        entries: List<HistoryEntry>,
        countAllPlays: Boolean,
    ): List<RankedArtist> {
        val grouped = entries
            .filter { it.song.artist.isNotBlank() }
            .groupBy { it.song.artist.trim() }
        val artists = grouped.map { (name, artistEntries) ->
            val representative = artistEntries.maxWithOrNull(
                compareBy<HistoryEntry> { it.playCount }.thenBy { it.playedAt },
            )!!.song
            RankedArtist(
                name = name,
                songCount = artistEntries.size,
                totalPlays = artistEntries.sumOf { it.playCount.coerceAtLeast(1) },
                estimatedMs = artistEntries.sumOf { estimatedMs(it, countAllPlays) },
                lastPlayedAt = artistEntries.maxOf { it.playedAt },
                representative = representative,
                barFraction = 0f,
            )
        }.sortedWith(
            compareByDescending<RankedArtist> { it.totalPlays }
                .thenByDescending { it.estimatedMs }
                .thenByDescending { it.lastPlayedAt },
        )
        val topPlays = artists.firstOrNull()?.totalPlays?.coerceAtLeast(1) ?: 1
        return artists.map {
            it.copy(barFraction = (it.totalPlays.toFloat() / topPlays).coerceIn(0f, 1f))
        }
    }

    /**
     * Genre shares weighted by recorded plays. With real genre metadata
     * for at least one song, songs without metadata fall into
     * [GenreLabel.Unknown]; with no metadata at all, the real source mix
     * is reported instead of an invented genre.
     */
    private fun genreShares(
        entries: List<HistoryEntry>,
        genreBySongId: Map<String, String>,
    ): Pair<List<GenreShare>, Boolean> {
        if (entries.isEmpty()) return emptyList<GenreShare>() to false
        val hasRealGenre = entries.any { !genreBySongId[it.song.id].isNullOrBlank() }
        val grouped: Map<GenreLabel, List<HistoryEntry>> = if (hasRealGenre) {
            entries.groupBy { entry ->
                val genre = genreBySongId[entry.song.id]?.trim().orEmpty()
                if (genre.isEmpty()) GenreLabel.Unknown else GenreLabel.Known(genre)
            }
        } else {
            entries.groupBy { GenreLabel.SourceCategory(it.song.source) }
        }
        val totalPlays = entries.sumOf { it.playCount.coerceAtLeast(1) }.coerceAtLeast(1)
        val shares = grouped.map { (label, group) ->
            val plays = group.sumOf { it.playCount.coerceAtLeast(1) }
            GenreShare(
                label = label,
                percent = (plays * 100f / totalPlays).roundToInt(),
                plays = plays,
                songCount = group.size,
            )
        }.sortedWith(
            compareByDescending<GenreShare> { it.plays }
                .thenBy { it.label.toString() },
        )
        return shares to hasRealGenre
    }

    fun pattern(entries: List<HistoryEntry>, zone: ZoneId): ListeningPattern {
        val dated = entries.filter { it.playedAt > 0L }
        val hourCounts = MutableList(24) { 0 }
        val datesByHour = Array(24) { mutableSetOf<LocalDate>() }
        val allDates = mutableSetOf<LocalDate>()
        for (entry in dated) {
            val dateTime = localDateTime(entry.playedAt, zone)
            hourCounts[dateTime.hour]++
            datesByHour[dateTime.hour] += dateTime.toLocalDate()
            allDates += dateTime.toLocalDate()
        }
        val dominantHour = if (dated.isEmpty()) null
            else hourCounts.indices.maxByOrNull { hourCounts[it] }
        return ListeningPattern(
            hourCounts = hourCounts,
            dominantHour = dominantHour,
            dominantPercent = if (dominantHour == null || dated.isEmpty()) 0
                else (hourCounts[dominantHour] * 100f / dated.size).roundToInt(),
            dominantDays = dominantHour?.let { datesByHour[it].size } ?: 0,
            totalDays = allDates.size,
        )
    }

    /**
     * Timeline moments from real entries only; a moment is omitted when
     * the data cannot support it (for example no late-night play).
     */
    fun moments(entries: List<HistoryEntry>, zone: ZoneId): List<Moment> {
        val dated = entries.filter { it.playedAt > 0L }
        if (dated.isEmpty()) return emptyList()
        val out = mutableListOf<Moment>()

        // Pembuka: earliest last play inside the window.
        out += Moment(MomentKind.OPENING, dated.minByOrNull { it.playedAt }!!)

        // Temuan: a song played exactly once so far, most recent first.
        dated.filter { it.playCount <= 1 }
            .maxByOrNull { it.playedAt }
            ?.let { out += Moment(MomentKind.DISCOVERY, it) }

        // Diulang: the most repeated song, only when it really repeated.
        dated.filter { it.playCount >= 2 }
            .maxWithOrNull(compareBy<HistoryEntry> { it.playCount }.thenBy { it.playedAt })
            ?.let { out += Moment(MomentKind.REPEAT, it) }

        // Larut Malam: latest play starting at 23:00-04:59 local.
        dated.filter { entry ->
            val hour = localDateTime(entry.playedAt, zone).hour
            hour >= 23 || hour < 5
        }.maxByOrNull { it.playedAt }
            ?.let { out += Moment(MomentKind.LATE_NIGHT, it) }

        // Teman Setia: artist with the most recorded plays in the window.
        val loyal = dated.filter { it.song.artist.isNotBlank() }
            .groupBy { it.song.artist.trim() }
            .maxByOrNull { (_, group) -> group.sumOf { it.playCount.coerceAtLeast(1) } }
        if (loyal != null) {
            val representative = loyal.value.maxWithOrNull(
                compareBy<HistoryEntry> { it.playCount }.thenBy { it.playedAt },
            )!!
            out += Moment(MomentKind.LOYAL_FRIEND, representative, artist = loyal.key)
        }
        return out
    }

    /**
     * Original Euristic persona from the dominant hour, repeat behaviour
     * and streak. Priority: strong repeat/explorer signals first, then
     * time-of-day, then streak steadiness.
     */
    fun persona(
        entries: List<HistoryEntry>,
        pattern: ListeningPattern,
        currentStreak: Int,
    ): Persona {
        val playsPerSong = if (entries.isEmpty()) 0f
            else entries.sumOf { it.playCount.coerceAtLeast(1) }.toFloat() / entries.size
        val hour = pattern.dominantHour
        val kind = when {
            entries.isEmpty() -> PersonaKind.CASUAL_LISTENER
            playsPerSong >= 3f -> PersonaKind.REPEAT_LOVER
            entries.size >= 20 && playsPerSong < 1.5f -> PersonaKind.EXPLORER
            hour != null && (hour >= 23 || hour < 5) -> PersonaKind.NIGHT_OWL
            hour != null && hour in 5..8 -> PersonaKind.DAWN_CHORUS
            hour != null && hour in 9..16 -> PersonaKind.DAYTIME_DRIVER
            hour != null && hour in 17..22 -> PersonaKind.EVENING_WIND_DOWN
            currentStreak >= 7 -> PersonaKind.STEADY_FLAME
            else -> PersonaKind.CASUAL_LISTENER
        }
        return Persona(
            kind = kind,
            dominantHour = hour,
            playsPerSong = playsPerSong,
            currentStreak = currentStreak,
        )
    }
}

/** Titik Temu (blend): match liked songs with a friend without a server. */
object BlendPayload {
    private const val CODE_PREFIX = "EUR1."
    private const val MAX_LIKED = 500

    data class BlendData(val name: String, val likedIds: List<String>)

    data class BlendMatch(
        val commonIds: List<String>,
        val ownCount: Int,
        val theirCount: Int,
        /** Common songs as a whole percent of the smaller collection. */
        val percentOfSmaller: Int,
    )

    fun encodeLink(likedIds: List<String>, name: String = ""): String {
        fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
        val ids = likedIds.distinct().take(MAX_LIKED)
        val namePart = if (name.isBlank()) "" else "&name=${enc(name)}"
        return "euristic://blend?v=1$namePart&liked=" +
            ids.joinToString(",") { enc(it) }
    }

    /** Compact paste-able code: deflated liked ids, Base64 URL-safe. */
    fun encodeCode(likedIds: List<String>): String {
        val ids = likedIds.distinct().take(MAX_LIKED)
        val raw = ids.joinToString("\n").toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(raw)
        deflater.finish()
        val buffer = ByteArray(raw.size + 64)
        val length = deflater.deflate(buffer)
        deflater.end()
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(buffer.copyOf(length))
        return CODE_PREFIX + encoded
    }

    /** Accepts a blend link, an EUR1. code, or a bare comma list of ids. */
    fun decode(text: String): BlendData? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return when {
            trimmed.startsWith(CODE_PREFIX) -> decodeCode(trimmed)
            trimmed.contains("blend") && trimmed.contains("liked=") -> decodeLink(trimmed)
            trimmed.contains(',') -> BlendData(
                name = "",
                likedIds = trimmed.split(',').map { it.trim() }.filter { it.isNotEmpty() },
            ).takeIf { it.likedIds.isNotEmpty() }
            else -> null
        }
    }

    private fun decodeLink(link: String): BlendData? = runCatching {
        val query = link.substringAfter('?', "")
        val params = query.split('&').mapNotNull { part ->
            val key = part.substringBefore('=', "")
            val value = part.substringAfter('=', "")
            if (key.isEmpty()) null else key to URLDecoder.decode(value, "UTF-8")
        }.toMap()
        val likedRaw = params["liked"].orEmpty()
        // Ids were URL-encoded before joining, so decode each piece from
        // the still-encoded query to keep commas inside ids intact.
        val likedEncoded = query.split('&')
            .firstOrNull { it.startsWith("liked=") }
            ?.substringAfter("liked=").orEmpty()
        val ids = likedEncoded.split(',')
            .map { URLDecoder.decode(it, "UTF-8").trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty {
                likedRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            }
        BlendData(name = params["name"].orEmpty(), likedIds = ids.distinct())
            .takeIf { it.likedIds.isNotEmpty() }
    }.getOrNull()

    private fun decodeCode(code: String): BlendData? = runCatching {
        val compressed = Base64.getUrlDecoder().decode(code.removePrefix(CODE_PREFIX))
        val inflater = Inflater()
        inflater.setInput(compressed)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            if (count == 0) {
                if (inflater.needsInput() || inflater.needsDictionary()) break
            } else {
                out.write(buffer, 0, count)
            }
            if (out.size() > 1_000_000) break
        }
        inflater.end()
        val ids = out.toString(Charsets.UTF_8.name())
            .split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        BlendData(name = "", likedIds = ids.distinct())
            .takeIf { it.likedIds.isNotEmpty() }
    }.getOrNull()

    fun match(ownLikedIds: List<String>, theirLikedIds: List<String>): BlendMatch {
        val own = ownLikedIds.distinct()
        val theirs = theirLikedIds.distinct()
        val theirSet = theirs.toSet()
        val common = own.filter { it in theirSet }
        val smaller = minOf(own.size, theirs.size)
        return BlendMatch(
            commonIds = common,
            ownCount = own.size,
            theirCount = theirs.size,
            percentOfSmaller = if (smaller == 0) 0
                else (common.size * 100f / smaller).roundToInt(),
        )
    }
}

/** Pure Tebak Lagu round generation; playback lives in the UI layer. */
object GuessGame {
    const val DAILY_ROUNDS = 5
    const val CHOICES = 4
    const val POINTS_PER_CORRECT = 100

    data class Round(val answer: Song, val choices: List<Song>)

    fun dailySeed(date: LocalDate): Long = date.toEpochDay() * 1_000_003L + 17L

    /** One round; choices are distinct songs including the answer. */
    fun round(pool: List<Song>, seed: Long, excludeId: String? = null): Round? {
        val distinct = pool.distinctBy { it.id }
        if (distinct.size < 2) return null
        val random = Random(seed)
        val candidates = distinct.filter { it.id != excludeId }
            .ifEmpty { distinct }
        val answer = candidates[random.nextInt(candidates.size)]
        val distractors = distinct.filter { it.id != answer.id }
            .shuffled(random)
            .take(CHOICES - 1)
        val choices = (distractors + answer).shuffled(random)
        return Round(answer, choices)
    }

    /** Deterministic daily challenge: same songs for everyone that day. */
    fun dailyRounds(pool: List<Song>, date: LocalDate): List<Round> {
        val distinct = pool.distinctBy { it.id }
        if (distinct.size < 2) return emptyList()
        val seed = dailySeed(date)
        val answers = distinct.shuffled(Random(seed)).take(DAILY_ROUNDS)
        return answers.mapIndexed { index, answer ->
            val random = Random(seed + index * 131L)
            val distractors = distinct.filter { it.id != answer.id }
                .shuffled(random)
                .take(CHOICES - 1)
            Round(answer, (distractors + answer).shuffled(random))
        }
    }

    /**
     * Deterministic snippet start inside the song (30%-55%), so the
     * 1-second clip is recognisable but not always the intro. Unknown or
     * very short durations start at 0.
     */
    fun snippetStartMs(durationMs: Long, seed: Long): Long {
        if (durationMs < 20_000L) return 0L
        val fraction = 0.30 + Random(seed).nextDouble() * 0.25
        return (durationMs * fraction).toLong()
            .coerceIn(0L, (durationMs - 2_000L).coerceAtLeast(0L))
    }
}

data class LocalProfile(val name: String = "", val handle: String = "")

data class GuessProgress(
    val totalScore: Int = 0,
    val totalRounds: Int = 0,
    val correct: Int = 0,
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val dailyEpochDay: Long = 0L,
    val dailyScore: Int = 0,
    val dailyRounds: Int = 0,
    val dailyCorrect: Int = 0,
)

/**
 * Small local persistence for the Kamu tab: editable profile and Tebak
 * Lagu score/streak. SharedPreferences, same pattern as EqProfiles;
 * nothing here leaves the device unless the user shares a blend code.
 */
object YouLocalStore {
    private const val PREFS = "euristic_you"

    fun profile(context: Context): LocalProfile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return LocalProfile(
            name = prefs.getString("profile_name", "").orEmpty(),
            handle = prefs.getString("profile_handle", "").orEmpty(),
        )
    }

    fun saveProfile(context: Context, profile: LocalProfile) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString("profile_name", profile.name.trim())
            putString("profile_handle", sanitizeHandle(profile.handle))
        }
    }

    /** Handles are stored without '@' and without spaces. */
    fun sanitizeHandle(raw: String): String =
        raw.trim().removePrefix("@").replace(Regex("\\s+"), "").take(30)

    fun guessProgress(context: Context): GuessProgress {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return GuessProgress(
            totalScore = prefs.getInt("guess_score", 0),
            totalRounds = prefs.getInt("guess_rounds", 0),
            correct = prefs.getInt("guess_correct", 0),
            currentStreak = prefs.getInt("guess_streak", 0),
            bestStreak = prefs.getInt("guess_best_streak", 0),
            dailyEpochDay = prefs.getLong("guess_daily_day", 0L),
            dailyScore = prefs.getInt("guess_daily_score", 0),
            dailyRounds = prefs.getInt("guess_daily_rounds", 0),
            dailyCorrect = prefs.getInt("guess_daily_correct", 0),
        )
    }

    fun recordGuess(
        context: Context,
        correct: Boolean,
        points: Int,
        daily: Boolean,
        todayEpochDay: Long,
    ): GuessProgress {
        val current = guessProgress(context)
        val streak = if (correct) current.currentStreak + 1 else 0
        val sameDay = current.dailyEpochDay == todayEpochDay
        val next = current.copy(
            totalScore = current.totalScore + points,
            totalRounds = current.totalRounds + 1,
            correct = current.correct + if (correct) 1 else 0,
            currentStreak = streak,
            bestStreak = maxOf(current.bestStreak, streak),
            dailyEpochDay = if (daily) todayEpochDay else current.dailyEpochDay,
            dailyScore = when {
                !daily -> current.dailyScore
                sameDay -> current.dailyScore + points
                else -> points
            },
            dailyRounds = when {
                !daily -> current.dailyRounds
                sameDay -> current.dailyRounds + 1
                else -> 1
            },
            dailyCorrect = when {
                !daily -> current.dailyCorrect
                sameDay -> current.dailyCorrect + if (correct) 1 else 0
                else -> if (correct) 1 else 0
            },
        )
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putInt("guess_score", next.totalScore)
            putInt("guess_rounds", next.totalRounds)
            putInt("guess_correct", next.correct)
            putInt("guess_streak", next.currentStreak)
            putInt("guess_best_streak", next.bestStreak)
            putLong("guess_daily_day", next.dailyEpochDay)
            putInt("guess_daily_score", next.dailyScore)
            putInt("guess_daily_rounds", next.dailyRounds)
            putInt("guess_daily_correct", next.dailyCorrect)
        }
        return next
    }
}
