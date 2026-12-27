package com.app.euristic.playback

import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

/**
 * "Acak pintar": a shuffle permutation that spreads same-artist songs
 * apart instead of pure random clumping. Pure permutation logic is
 * unit-tested; this class only adapts it to Media3's [ShuffleOrder].
 * "Acak biasa" keeps ExoPlayer's default shuffle order.
 */
@androidx.media3.common.util.UnstableApi
class SmartShuffleOrder(
    private val order: IntArray,
    private val seed: Long = System.nanoTime(),
) : ShuffleOrder {
    constructor(artists: List<String>, seed: Long = System.nanoTime()) : this(
        SmartShuffleOrder.smartPermutation(artists, seed),
        seed,
    )

    override fun getNextIndex(index: Int): Int {
        val pos = order.indexOf(index)
        return if (pos in 0 until order.lastIndex) order[pos + 1] else -1
    }

    override fun getPreviousIndex(index: Int): Int {
        val pos = order.indexOf(index)
        return if (pos > 0) order[pos - 1] else -1
    }

    override fun getFirstIndex(): Int = order.firstOrNull() ?: -1
    override fun getLastIndex(): Int = order.lastOrNull() ?: -1
    override fun getLength(): Int = order.size

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val shifted = order.map { if (it >= insertionIndex) it + insertionCount else it }
        val inserted = (insertionIndex until insertionIndex + insertionCount)
            .shuffled(Random(seed + insertionIndex))
        return SmartShuffleOrder((shifted + inserted).toIntArray(), seed)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val kept = order.filter { it < indexFrom || it >= indexToExclusive }
            .map { if (it >= indexToExclusive) it - (indexToExclusive - indexFrom) else it }
        return SmartShuffleOrder(kept.toIntArray(), seed)
    }

    override fun cloneAndClear(): ShuffleOrder =
        SmartShuffleOrder(IntArray(0), seed)

    companion object {
        /**
         * Greedy spread: repeatedly take a random song from the artist
         * with the most remaining songs, never the previous artist while
         * another artist still has songs. Deterministic for [seed].
         */
        fun smartPermutation(artists: List<String>, seed: Long): IntArray {
            if (artists.isEmpty()) return IntArray(0)
            val random = Random(seed)
            val byArtist = artists.indices
                .groupBy { artists[it].trim().lowercase() }
                .mapValues { (_, indices) -> indices.shuffled(random).toMutableList() }
                .toMutableMap()
            val result = mutableListOf<Int>()
            var lastArtist: String? = null
            while (result.size < artists.size) {
                val candidates = byArtist.filterValues { it.isNotEmpty() }
                val pool = candidates.filterKeys { it != lastArtist }
                    .ifEmpty { candidates }
                val maxRemaining = pool.values.maxOf { it.size }
                val tied = pool.filterValues { it.size == maxRemaining }.keys.toList()
                val artist = tied[random.nextInt(tied.size)]
                result += byArtist.getValue(artist).removeAt(0)
                lastArtist = artist
            }
            return result.toIntArray()
        }
    }
}
