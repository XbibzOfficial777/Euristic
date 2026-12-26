package com.app.euristic.util

import com.app.euristic.shared.TrackMatch
import com.app.euristic.shared.TrackRef
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import com.google.common.collect.HashMultimap
import com.google.common.collect.ImmutableList
import com.google.common.collect.Lists
import java.util.concurrent.TimeUnit

/**
 * Guava-backed import matcher: candidates are grouped by normalized title
 * token in a Multimap, scores are memoized in a bounded Cache, and large
 * imports are processed in partitions. Results are AutoValue [ImportMatch]es.
 */
object GuavaMatcher {
    private const val BATCH_SIZE = 50

    private val scoreCache: Cache<String, Int> = CacheBuilder.newBuilder()
        .maximumSize(4096)
        .expireAfterAccess(15, TimeUnit.MINUTES)
        .build()

    fun score(source: TrackRef, candidate: TrackRef): Int {
        val key = TrackMatch.normalize("${source.title} ${source.artist}") +
            "|" + TrackMatch.normalize("${candidate.title} ${candidate.artist}") +
            "|" + source.durationMs + "|" + candidate.durationMs
        return scoreCache.get(key) { TrackMatch.score(source, candidate) }
    }

    /**
     * For each track, pick the best candidate from its candidate list.
     * [candidatesPerTrack] aligns by index with [tracks].
     */
    fun match(
        tracks: List<TrackRef>,
        candidatesPerTrack: List<List<TrackRef>>,
        threshold: Int = 55,
    ): ImmutableList<ImportMatch> {
        val results = ImmutableList.builder<ImportMatch>()
        val batches = Lists.partition(tracks.indices.toList(), BATCH_SIZE)
        for (batch in batches) {
            for (trackIndex in batch) {
                val track = tracks[trackIndex]
                val candidates = candidatesPerTrack.getOrElse(trackIndex) { emptyList() }
                // Group candidates by first normalized title token so exact
                // title-token candidates are scored first.
                val byToken = HashMultimap.create<String, Int>()
                candidates.forEachIndexed { index, candidate ->
                    val token = TrackMatch.normalize(candidate.title)
                        .substringBefore(' ')
                    byToken.put(token, index)
                }
                val firstToken = TrackMatch.normalize(track.title).substringBefore(' ')
                val ordered = (byToken.get(firstToken) + candidates.indices.toSet()).distinct()
                var bestIndex = -1
                var bestScore = threshold - 1
                for (candidateIndex in ordered) {
                    val s = score(track, candidates[candidateIndex])
                    if (s > bestScore) {
                        bestScore = s
                        bestIndex = candidateIndex
                    }
                }
                results.add(
                    ImportMatch.create(
                        trackIndex,
                        bestIndex,
                        if (bestIndex >= 0) bestScore else 0,
                    ),
                )
            }
        }
        return results.build()
    }

    fun cacheStats(): String = scoreCache.stats().toString()
}
