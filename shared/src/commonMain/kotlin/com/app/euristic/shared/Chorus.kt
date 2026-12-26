package com.app.euristic.shared

/** One timed lyric line, as consumed by chorus detection. */
data class ChorusLine(val startMs: Long, val endMs: Long, val text: String)

/** A detected chorus span: line index range plus its time range. */
data class ChorusSpan(
    val firstLineIndex: Int,
    val lastLineIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val repetitions: Int,
)

/**
 * Chorus detection from lyrics alone (pure): the chorus is the most repeated
 * block of consecutive lines. Lines are normalized (case/punctuation/space)
 * before comparison; a block must repeat at least twice and contain at least
 * [MIN_BLOCK_LINES] lines to qualify. Ties prefer the longer block, then the
 * earliest occurrence. Returns null when nothing repeats (e.g. plain verses).
 */
object ChorusDetector {
    const val MIN_BLOCK_LINES = 2
    const val MAX_BLOCK_LINES = 12

    fun detect(lines: List<ChorusLine>): ChorusSpan? {
        if (lines.size < MIN_BLOCK_LINES * 2) return null
        val normalized = lines.map { normalize(it.text) }
        var best: ChorusSpan? = null
        var bestScore = 0
        for (blockSize in MIN_BLOCK_LINES..minOf(MAX_BLOCK_LINES, lines.size / 2)) {
            val occurrences = mutableMapOf<List<String>, MutableList<Int>>()
            for (start in 0..lines.size - blockSize) {
                val block = normalized.subList(start, start + blockSize)
                if (block.any { it.isBlank() }) continue
                occurrences.getOrPut(block) { mutableListOf() } += start
            }
            for ((_, starts) in occurrences) {
                // Non-overlapping occurrences only.
                val kept = mutableListOf<Int>()
                for (start in starts) {
                    if (kept.isEmpty() || start >= kept.last() + blockSize) kept += start
                }
                if (kept.size < 2) continue
                // Score: total repeated lines, favouring longer blocks.
                val score = kept.size * blockSize
                val first = kept.first()
                val candidate = ChorusSpan(
                    firstLineIndex = first,
                    lastLineIndex = first + blockSize - 1,
                    startMs = lines[first].startMs,
                    endMs = lines[first + blockSize - 1].endMs,
                    repetitions = kept.size,
                )
                if (score > bestScore ||
                    (score == bestScore && blockSize > (best?.let { it.lastLineIndex - it.firstLineIndex + 1 } ?: 0))
                ) {
                    best = candidate
                    bestScore = score
                }
            }
        }
        return best
    }

    /** Start time to jump to for "jump to chorus", or null if none detected. */
    fun chorusStartMs(lines: List<ChorusLine>): Long? = detect(lines)?.startMs

    private fun normalize(text: String): String = text.lowercase()
        .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
}
