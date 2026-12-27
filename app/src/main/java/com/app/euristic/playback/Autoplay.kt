package com.app.euristic.playback

import androidx.media3.common.Player
import com.app.euristic.data.Song

/**
 * Autoplay recommendations: when the queue runs out, similar songs keep
 * playing instead of silence. Pure policy — the controller fetches and
 * applies; everything decidable without Android/network lives here and is
 * unit-tested.
 *
 * Signal, not random: candidates come from the InnerTube radio of the
 * last song (YouTube's own theme/genre/mood matching for that seed), or,
 * for a local seed, from artist/theme searches. [pick] then ranks them
 * deterministically by session signals — seed artist/album, the dominant
 * artists already in the queue, and the queue source (playlist/theme
 * name) — while keeping the radio's own relevance order as the base and
 * spreading artists so one artist never fills the whole batch. Genre
 * metadata does not exist on [Song] yet, so no genre is ever invented;
 * the radio seed is the genre/mood signal.
 */
object AutoplayPolicy {
    /** Recommendations appended per refill. */
    const val BATCH_SIZE = 10

    /** Recently played ids kept out of a refill (newest [RECENT_WINDOW]). */
    const val RECENT_WINDOW = 30

    /** Stable PlayerState.error code for the localized failure banner. */
    const val ERROR_CODE = "autoplay_recommendations_failed"

    /**
     * Prefetch only at the true end of the queue with repeat off: repeat
     * one/all already continue on their own and must never be fought or
     * grown. [playWhenReady] keeps a restored/paused queue from fetching
     * (and spending data) before the user actually presses play.
     */
    fun shouldPrefetch(
        enabled: Boolean,
        repeatMode: Int,
        hasNext: Boolean,
        playWhenReady: Boolean,
        queueSize: Int,
    ): Boolean =
        enabled &&
            repeatMode == Player.REPEAT_MODE_OFF &&
            !hasNext &&
            playWhenReady &&
            queueSize > 0

    /** Unplayed recommendations to drop when repeat takes over. */
    fun pruneIndices(queue: List<Song>, currentIndex: Int, repeatMode: Int): List<Int> {
        if (repeatMode == Player.REPEAT_MODE_OFF) return emptyList()
        return queue.indices.filter { it > currentIndex && queue[it].isRecommended }
    }

    /** Most frequent artist in [queue] other than [excluding], or "". */
    fun dominantArtist(queue: List<Song>, excluding: String = ""): String {
        val excluded = normalizeArtist(excluding)
        return queue
            .map { it.artist.trim() }
            .filter { it.isNotBlank() && normalizeArtist(it) != excluded }
            .groupingBy { normalizeArtist(it) }
            .eachCount()
            .maxByOrNull { it.value }
            ?.let { (normalized, _) ->
                queue.first { normalizeArtist(it.artist) == normalized }.artist.trim()
            }
            .orEmpty()
    }

    /**
     * Ordered fallback searches when the radio yields nothing (local seed
     * or empty radio): the seed artist first, then artist + queue theme,
     * then the queue's other dominant artist. Internal source codes
     * (snake_case, e.g. listen_together) are not a theme and are skipped.
     */
    fun fallbackQueries(seed: Song, queueSource: String, queue: List<Song>): List<String> {
        val queries = mutableListOf<String>()
        val artist = seed.artist.trim()
        if (artist.isNotBlank()) queries += artist
        val theme = queueSource.trim()
        if (artist.isNotBlank() && theme.isNotBlank() && !theme.contains('_')) {
            queries += "$artist $theme"
        }
        val dominant = dominantArtist(queue, excluding = artist)
        if (dominant.isNotBlank()) queries += dominant
        if (queries.isEmpty() && seed.title.isNotBlank()) queries += seed.title.trim()
        return queries.distinct()
    }

    /**
     * Filter + rank [candidates] for one refill. Recently played songs
     * (newest [RECENT_WINDOW]) and anything already queued are excluded;
     * if that empties the pool (tiny radio), relax to excluding only the
     * seed, the last three played, and the still-upcoming queue, so
     * playback continues without an immediate repeat instead of dying.
     */
    fun pick(
        candidates: List<Song>,
        seed: Song,
        queue: List<Song>,
        currentIndex: Int,
        recentIds: List<String>,
        queueSource: String = "",
        limit: Int = BATCH_SIZE,
    ): List<Song> {
        val pool = candidates
            .filter { it.id.isNotBlank() && !it.isLocal }
            .distinctBy { it.id }
        if (pool.isEmpty() || limit <= 0) return emptyList()

        val queuedIds = queue.mapTo(HashSet()) { it.id }
        val recentWindow = recentIds.takeLast(RECENT_WINDOW).toSet()
        var eligible = pool.filter {
            it.id != seed.id && it.id !in recentWindow && it.id !in queuedIds
        }
        if (eligible.isEmpty()) {
            val upcomingIds = queue.drop((currentIndex + 1).coerceAtLeast(0))
                .mapTo(HashSet()) { it.id }
            val lastThree = recentIds.takeLast(3).toSet()
            eligible = pool.filter {
                it.id != seed.id && it.id !in lastThree && it.id !in upcomingIds
            }
        }
        if (eligible.isEmpty()) return emptyList()

        // Relevance gate (verdict 2026-12-28: queue filled with random
        // unrelated songs): when more candidates than the batch size
        // share the seed/queue artists, drop the unrelated rest. At
        // exactly `limit` relevant (often one artist) the gate stays
        // off so the spread penalty below can still diversify.
        val relevantArtists = (queue.map { normalizeArtist(it.artist) } +
            normalizeArtist(seed.artist)).filter { it.isNotBlank() }.toSet()
        val relevant = eligible.filter {
            normalizeArtist(it.artist) in relevantArtists
        }
        if (relevant.size > limit) eligible = relevant

        val queueArtistCounts = queue
            .map { normalizeArtist(it.artist) }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
        val seedArtist = normalizeArtist(seed.artist)
        val themeTokens = queueSource.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 && !it.contains('_') }
            .toSet()

        fun baseScore(song: Song, radioIndex: Int): Double {
            var score = -radioIndex.toDouble()
            val artist = normalizeArtist(song.artist)
            if (artist.isNotBlank() && artist == seedArtist) score += 6.0
            // Artists the session already leans on keep the theme coherent.
            score += (queueArtistCounts[artist] ?: 0).coerceAtMost(3) * 2.0
            if (seed.album.isNotBlank() &&
                song.album.equals(seed.album, ignoreCase = true)
            ) {
                score += 3.0
            }
            if (themeTokens.isNotEmpty()) {
                val haystack = "${song.title} ${song.album}".lowercase()
                score += themeTokens.count { it in haystack }.coerceAtMost(2) * 2.0
            }
            return score
        }

        val scored = eligible.mapIndexed { index, song -> song to baseScore(song, index) }
            .toMutableList()
        val picked = mutableListOf<Song>()
        val pickedArtistCounts = mutableMapOf<String, Int>()
        while (picked.size < limit && scored.isNotEmpty()) {
            // Greedy: best signal score, penalized per already-picked song
            // by the same artist so the batch stays varied. Ties keep the
            // radio's relevance order (first max wins).
            val best = scored.maxByOrNull { (song, score) ->
                score - (pickedArtistCounts[normalizeArtist(song.artist)] ?: 0) * 8.0
            } ?: break
            scored.remove(best)
            picked += best.first
            val artist = normalizeArtist(best.first.artist)
            if (artist.isNotBlank()) {
                pickedArtistCounts[artist] = (pickedArtistCounts[artist] ?: 0) + 1
            }
        }
        return picked
    }

    /** "Title" of the seed for the "because you played …" reason. */
    fun reasonSeed(seed: Song): String =
        seed.title.trim().ifBlank { seed.artist.trim() }

    private fun normalizeArtist(artist: String): String =
        artist.lowercase()
            .substringBefore(" feat")
            .substringBefore(" ft.")
            .substringBefore(',')
            .substringBefore('&')
            .trim()
}
