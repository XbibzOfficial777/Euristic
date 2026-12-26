package com.app.euristic.shared

import kotlinx.serialization.Serializable

/** Minimal track identity used for cross-service matching (import + lyrics). */
@Serializable
data class TrackRef(
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
)

/**
 * Cross-service track matching: normalized title + artist + duration
 * similarity. Pure logic, shared by playlist import and lyrics providers.
 */
object TrackMatch {
    private val bracketed = Regex("""\(.*?\)|\[.*?]""")
    private val featuring = Regex("""\b(featuring|feat\.?|ft\.?)\b""")
    private val nonWord = Regex("""[^a-z0-9\s]""")
    private val spaces = Regex("""\s+""")

    fun normalize(value: String): String = value.lowercase()
        .replace(bracketed, " ")
        .replace(featuring, " ")
        .replace(nonWord, " ")
        .replace(spaces, " ")
        .trim()

    private fun tokens(value: String): Set<String> =
        normalize(value).split(" ").filter { it.length > 1 }.toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return intersection / union
    }

    /** 0..100. >= 70 confident, 55..69 review, below = no match. */
    fun score(source: TrackRef, candidate: TrackRef): Int {
        val titleScore = jaccard(tokens(source.title), tokens(candidate.title))
        val artistScore = jaccard(tokens(source.artist), tokens(candidate.artist))
        val durationScore = when {
            source.durationMs <= 0 || candidate.durationMs <= 0 -> 0.5
            else -> {
                val diffSec = kotlin.math.abs(source.durationMs - candidate.durationMs) / 1000.0
                when {
                    diffSec <= 2 -> 1.0
                    diffSec <= 5 -> 0.8
                    diffSec <= 10 -> 0.5
                    diffSec <= 20 -> 0.25
                    else -> 0.0
                }
            }
        }
        val exactTitle = normalize(source.title) == normalize(candidate.title) &&
            normalize(source.title).isNotEmpty()
        var total = titleScore * 55 + artistScore * 30 + durationScore * 15
        if (exactTitle) total += 5
        return total.toInt().coerceIn(0, 100)
    }

    /** Index of the best candidate at or above [threshold], or -1. */
    fun bestIndex(source: TrackRef, candidates: List<TrackRef>, threshold: Int = 55): Int {
        var best = -1
        var bestScore = threshold - 1
        candidates.forEachIndexed { index, candidate ->
            val s = score(source, candidate)
            if (s > bestScore) {
                bestScore = s
                best = index
            }
        }
        return best
    }
}
