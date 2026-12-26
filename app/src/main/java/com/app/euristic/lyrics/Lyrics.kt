package com.app.euristic.lyrics

enum class LyricsSync { WORD, LINE, PLAIN }

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    /** Background-vocal word (TTML `ttm:role="x-bg"`); rendered dimmed by the UI. */
    val isBackground: Boolean = false,
) {
    /** Tap-to-seek target for this word. */
    val seekMs: Long get() = startMs
}

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    /** Translated line sharing this timing, when the provider supplies one. */
    val translation: String = "",
    /** Romanized line sharing this timing, when the provider supplies one. */
    val romanization: String = "",
    /** Background vocals for this line, kept out of [text]. */
    val backgroundText: String = "",
    /** Duet/agent marker from TTML (`ttm:agent`), e.g. `v1`/`v2`; empty if none. */
    val agent: String = "",
) {
    /** Word active at [positionMs], for word highlight + tap-to-seek. */
    fun wordAt(positionMs: Long): LyricWord? =
        words.lastOrNull { positionMs >= it.startMs && positionMs < it.endMs }
            ?: words.lastOrNull { positionMs >= it.startMs }

    fun wordIndexAt(positionMs: Long): Int {
        val word = wordAt(positionMs) ?: return -1
        return words.indexOf(word)
    }
}

data class LyricsResult(
    val lines: List<LyricLine>,
    val sync: LyricsSync,
    val provider: String,
    val attribution: String = "",
    val attributionUrl: String = "",
) {
    val plainText: String get() = lines.joinToString("\n") { it.text }

    fun lineAt(positionMs: Long): LyricLine? =
        lines.lastOrNull { positionMs >= it.startMs && (it.endMs <= it.startMs || positionMs < it.endMs) }
            ?: lines.lastOrNull { positionMs >= it.startMs }

    fun lineIndexAt(positionMs: Long): Int {
        val line = lineAt(positionMs) ?: return -1
        return lines.indexOf(line)
    }
}

/** Parsers for LRC, TTML (word/line timed) and plain lyrics. Pure and unit-tested. */
object LyricsParser {
    private val lrcTime = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val enhancedWord = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>\s*([^<]*)""")

    fun parseLrc(text: String, provider: String): LyricsResult? {
        val lines = mutableListOf<LyricLine>()
        var offsetMs = 0L
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[offset:", ignoreCase = true)) {
                offsetMs = line.substringAfter(":").substringBefore("]").trim().toLongOrNull() ?: 0L
                continue
            }
            val times = lrcTime.findAll(line).toList()
            if (times.isEmpty()) continue
            val content = line.substring(times.last().range.last + 1).trim()
            if (content.isBlank()) continue
            val rawWords = enhancedWord.findAll(content).mapNotNull { match ->
                val start = (timeToMs(match.groupValues[1], match.groupValues[2], match.groupValues[3]) - offsetMs)
                    .coerceAtLeast(0)
                val word = match.groupValues[4].trim()
                if (word.isBlank()) null else LyricWord(word, start, start + 400)
            }.toList()
            // Enhanced-LRC word ends chain to the next word start.
            val words = rawWords.mapIndexed { index, word ->
                val next = rawWords.getOrNull(index + 1)?.startMs
                word.copy(endMs = if (next != null && next > word.startMs) next else word.endMs)
            }
            val cleanText = if (words.isNotEmpty()) {
                words.joinToString(" ") { it.text }
            } else {
                content.replace(enhancedWord, "").trim()
            }
            if (cleanText.isBlank()) continue
            for (time in times) {
                val start = (timeToMs(time.groupValues[1], time.groupValues[2], time.groupValues[3]) - offsetMs)
                    .coerceAtLeast(0)
                lines += LyricLine(start, start + 4000, cleanText, words)
            }
        }
        if (lines.isEmpty()) return null
        val merged = mergeSameStart(lines)
        val sorted = merged.sortedBy { it.startMs }
        val withEnds = sorted.mapIndexed { index, line ->
            val next = sorted.getOrNull(index + 1)?.startMs
            val end = when {
                line.words.isNotEmpty() -> maxOf(line.words.maxOf { it.endMs }, next ?: line.endMs)
                next != null && next > line.startMs -> next
                else -> line.startMs + 4000
            }
            line.copy(endMs = maxOf(end, line.startMs + 1))
        }
        val sync = if (withEnds.any { it.words.size > 1 }) LyricsSync.WORD else LyricsSync.LINE
        return LyricsResult(withEnds, sync, provider)
    }

    /**
     * Same-timestamp duplicates: exact repeats collapse; a second, different
     * text at the same start is treated as the translation of the first
     * (common in dual-language LRC files) instead of a competing line.
     */
    internal fun mergeSameStart(lines: List<LyricLine>): List<LyricLine> {
        val byStart = LinkedHashMap<Long, LyricLine>()
        for (line in lines) {
            val existing = byStart[line.startMs]
            when {
                existing == null -> byStart[line.startMs] = line
                existing.text == line.text -> {
                    // Keep the richer copy (words/translation/background).
                    byStart[line.startMs] = richerOf(existing, line)
                }
                existing.translation.isBlank() && line.words.isEmpty() ->
                    byStart[line.startMs] = existing.copy(translation = line.text)
                line.translation.isNotBlank() || line.words.isNotEmpty() ->
                    byStart[line.startMs] = richerOf(existing, line)
                else -> Unit // extra competing text at same start: drop
            }
        }
        return byStart.values.toList()
    }

    private fun richerOf(a: LyricLine, b: LyricLine): LyricLine {
        val base = if (b.words.size > a.words.size) b else a
        val other = if (base === a) b else a
        return base.copy(
            translation = base.translation.ifBlank { other.translation },
            romanization = base.romanization.ifBlank { other.romanization },
            backgroundText = base.backgroundText.ifBlank { other.backgroundText },
            agent = base.agent.ifBlank { other.agent },
            endMs = maxOf(base.endMs, other.endMs),
        )
    }

    private fun timeToMs(minutes: String, seconds: String, fraction: String): Long {
        val fracMs = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100
            2 -> fraction.toLong() * 10
            else -> fraction.take(3).toLong()
        }
        return minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fracMs
    }

    /** TTML time: "00:01:23.456", "01:23.456", "83.456s", "83456ms", "1.5m", frames "00:00:01:12". */
    fun parseTtmlTime(value: String): Long {
        val v = value.trim()
        if (v.isBlank()) return 0L
        return when {
            v.endsWith("ms") -> v.dropLast(2).toDoubleOrNull()?.toLong() ?: 0L
            v.endsWith("s") && !v.contains(":") -> ((v.dropLast(1).toDoubleOrNull() ?: 0.0) * 1000).toLong()
            v.endsWith("m") && !v.contains(":") -> ((v.dropLast(1).toDoubleOrNull() ?: 0.0) * 60_000).toLong()
            v.endsWith("h") && !v.contains(":") -> ((v.dropLast(1).toDoubleOrNull() ?: 0.0) * 3_600_000).toLong()
            else -> {
                val parts = v.split(":")
                // HH:MM:SS:FF frame form (assume 30fps when no frame rate is known).
                if (parts.size == 4) {
                    val h = parts[0].toLongOrNull() ?: 0L
                    val m = parts[1].toLongOrNull() ?: 0L
                    val s = parts[2].toDoubleOrNull() ?: 0.0
                    val f = parts[3].toLongOrNull() ?: 0L
                    return ((h * 3600 + m * 60) * 1000) + (s * 1000).toLong() + f * 1000 / 30
                }
                var ms = 0L
                for (part in parts) {
                    ms = if (part.contains(".")) {
                        ms * 60 + (part.toDoubleOrNull()?.times(1000)?.toLong() ?: 0L)
                    } else {
                        ms * 60 + (part.toLongOrNull() ?: 0L) * 1000
                    }
                }
                ms
            }
        }.coerceAtLeast(0)
    }

    // ------------------------------------------------------------- TTML

    private data class SpanContext(
        val beginMs: Long?,
        val endMs: Long?,
        val role: String,
        val agent: String,
    )

    private val tagRegex = Regex("""<(/)?([A-Za-z][\w:.-]*)((?:\s+[\w:.-]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(/)?>""")
    private val attrRegex = Regex("""([\w:.-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    private fun attrsOf(raw: String): Map<String, String> =
        attrRegex.findAll(raw).associate { match ->
            match.groupValues[1].lowercase() to
                decodeXml(match.groupValues[2].ifBlank { match.groupValues[3] })
        }

    /**
     * Tolerant TTML reader: nested spans inherit timing, `x-bg` spans become
     * background vocals, translation/romanization roles fill their fields, and
     * malformed markup (unclosed/stray tags) degrades to the text that is
     * recoverable instead of failing the whole document.
     */
    fun parseTtml(ttml: String, provider: String): LyricsResult? {
        if (ttml.isBlank()) return null
        val lines = mutableListOf<LyricLine>()

        var inParagraph = false
        var lineStart: Long? = null
        var lineEnd: Long? = null
        var lineAgent = ""
        val mainWords = mutableListOf<LyricWord>()
        val bgWords = mutableListOf<LyricWord>()
        val plainText = StringBuilder()
        val translationText = StringBuilder()
        val romanizationText = StringBuilder()
        val stack = mutableListOf<SpanContext>()

        fun currentContext(): SpanContext? = stack.lastOrNull()
        fun effectiveRole(): String = stack.lastOrNull { it.role.isNotBlank() }?.role.orEmpty()
        fun effectiveBegin(): Long? = stack.lastOrNull { it.beginMs != null }?.beginMs ?: lineStart
        fun effectiveEnd(): Long? = stack.lastOrNull { it.endMs != null }?.endMs ?: lineEnd

        fun flushParagraph() {
            val start = lineStart ?: return
            val words = mainWords.toList()
            val text = when {
                words.isNotEmpty() -> words.joinToString(" ") { it.text }
                else -> plainText.toString().replace(Regex("\\s+"), " ").trim()
            }
            if (text.isNotBlank()) {
                val end = maxOf(
                    lineEnd ?: (start + 4000),
                    words.maxOfOrNull { it.endMs } ?: 0L,
                    start + 1,
                )
                lines += LyricLine(
                    startMs = start,
                    endMs = end,
                    text = text,
                    words = (words + bgWords.toList()).sortedBy { it.startMs },
                    translation = translationText.toString().replace(Regex("\\s+"), " ").trim(),
                    romanization = romanizationText.toString().replace(Regex("\\s+"), " ").trim(),
                    backgroundText = bgWords.joinToString(" ") { it.text },
                    agent = lineAgent,
                )
            }
            mainWords.clear()
            bgWords.clear()
            plainText.clear()
            translationText.clear()
            romanizationText.clear()
            stack.clear()
            inParagraph = false
            lineStart = null
            lineEnd = null
            lineAgent = ""
        }

        fun handleText(raw: String) {
            if (!inParagraph) return
            val text = decodeXml(raw)
            if (text.isBlank()) return
            val role = effectiveRole()
            when {
                role.contains("translation") -> {
                    if (translationText.isNotEmpty()) translationText.append(' ')
                    translationText.append(text.trim())
                }
                role.contains("roman") || role.contains("transliteration") -> {
                    if (romanizationText.isNotEmpty()) romanizationText.append(' ')
                    romanizationText.append(text.trim())
                }
                role.contains("x-bg") || role.contains("background") -> {
                    val begin = effectiveBegin()
                    val trimmed = text.trim()
                    if (begin != null && trimmed.isNotBlank()) {
                        val end = effectiveEnd()?.takeIf { it > begin } ?: (begin + 400)
                        splitWords(trimmed, begin, end, isBackground = true).forEach(bgWords::add)
                    }
                }
                else -> {
                    val begin = effectiveBegin()
                    val trimmed = text.trim()
                    if (begin != null && currentContext() != null && trimmed.isNotBlank()) {
                        val end = effectiveEnd()?.takeIf { it > begin } ?: (begin + 400)
                        splitWords(trimmed, begin, end, isBackground = false).forEach(mainWords::add)
                    }
                    if (plainText.isNotEmpty() && !plainText.endsWith(' ')) plainText.append(' ')
                    plainText.append(trimmed)
                }
            }
        }

        var cursor = 0
        for (match in tagRegex.findAll(ttml)) {
            if (match.range.first > cursor) handleText(ttml.substring(cursor, match.range.first))
            cursor = match.range.last + 1
            val closing = match.groupValues[1] == "/"
            val name = match.groupValues[2].lowercase().substringAfterLast(':')
            val attrs = attrsOf(match.groupValues[3])
            val selfClosing = match.groupValues[4] == "/"
            when (name) {
                "p" -> {
                    if (closing) {
                        flushParagraph()
                    } else {
                        if (inParagraph) flushParagraph() // malformed: previous <p> never closed
                        inParagraph = true
                        lineStart = attrs["begin"]?.let(::parseTtmlTime)
                        lineEnd = attrs["end"]?.let(::parseTtmlTime)
                            ?: attrs["dur"]?.let { dur -> lineStart?.plus(parseTtmlTime(dur)) }
                        lineAgent = attrs["ttm:agent"] ?: attrs["agent"] ?: ""
                        if (selfClosing) flushParagraph()
                    }
                }
                "span" -> {
                    if (!inParagraph) {
                        // Stray span outside a paragraph: ignore its structure.
                    } else if (closing) {
                        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                    } else if (!selfClosing) {
                        val begin = attrs["begin"]?.let(::parseTtmlTime)
                        val end = attrs["end"]?.let(::parseTtmlTime)
                            ?: attrs["dur"]?.let { dur -> begin?.plus(parseTtmlTime(dur)) }
                        stack += SpanContext(
                            beginMs = begin,
                            endMs = end,
                            role = (attrs["ttm:role"] ?: attrs["role"] ?: "").lowercase(),
                            agent = attrs["ttm:agent"] ?: attrs["agent"] ?: "",
                        )
                        val agent = stack.last().agent
                        if (lineAgent.isBlank() && agent.isNotBlank()) lineAgent = agent
                    }
                }
                "br" -> if (inParagraph && plainText.isNotEmpty()) plainText.append(' ')
                else -> Unit // div/body/tt/head/metadata: structure only
            }
        }
        if (cursor < ttml.length) handleText(ttml.substring(cursor))
        if (inParagraph) flushParagraph() // malformed: unclosed final <p>

        if (lines.isEmpty()) return null
        val sorted = mergeSameStart(lines).sortedBy { it.startMs }
        val sync = if (sorted.any { line -> line.words.count { !it.isBackground } > 1 }) {
            LyricsSync.WORD
        } else {
            LyricsSync.LINE
        }
        return LyricsResult(sorted, sync, provider)
    }

    /** A timed span may hold several words sharing one timing; split evenly. */
    private fun splitWords(text: String, start: Long, end: Long, isBackground: Boolean): List<LyricWord> {
        val parts = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.size <= 1) return listOf(LyricWord(text, start, maxOf(end, start + 1), isBackground))
        val step = ((end - start).coerceAtLeast(parts.size.toLong())) / parts.size
        return parts.mapIndexed { index, part ->
            LyricWord(part, start + step * index, start + step * (index + 1), isBackground)
        }
    }

    fun parsePlain(text: String, provider: String): LyricsResult? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }
            .map { LyricLine(0L, 0L, it) }.toList()
        if (lines.isEmpty()) return null
        return LyricsResult(lines, LyricsSync.PLAIN, provider)
    }

    fun decodeXml(text: String): String = text
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
        .replace(Regex("&#x([0-9A-Fa-f]+);")) { match ->
            match.groupValues[1].toIntOrNull(16)?.let { code ->
                runCatching { String(Character.toChars(code)) }.getOrDefault("")
            } ?: ""
        }
        .replace(Regex("&#(\\d+);")) { match ->
            match.groupValues[1].toIntOrNull()?.let { code ->
                runCatching { String(Character.toChars(code)) }.getOrDefault("")
            } ?: ""
        }
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&amp;", "&")
}

/**
 * Chorus detection fallback from lyric repetition, used when no shared
 * ChorusDetector is available. Finds the most-repeated block of 2–4
 * consecutive lines and returns the start of its first full occurrence;
 * falls back to the most-repeated single line. Pure and unit-tested.
 */
object ChorusFallback {
    fun normalize(text: String): String = text.lowercase()
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun findChorusStartMs(lines: List<LyricLine>): Long? {
        val timed = lines.filter { it.startMs > 0 || lines.firstOrNull() === it }
            .filter { normalize(it.text).length >= 3 }
        if (timed.size < 4) return null
        val normalized = timed.map { normalize(it.text) }

        var bestStart: Int? = null
        var bestScore = 0
        for (blockSize in 4 downTo 2) {
            val counts = HashMap<String, MutableList<Int>>()
            for (i in 0..normalized.size - blockSize) {
                val key = normalized.subList(i, i + blockSize).joinToString("\n")
                counts.getOrPut(key) { mutableListOf() } += i
            }
            for ((_, starts) in counts) {
                // Non-overlapping occurrences only.
                val occurrences = mutableListOf<Int>()
                for (start in starts) {
                    if (occurrences.none { kotlin.math.abs(it - start) < blockSize }) {
                        occurrences += start
                    }
                }
                if (occurrences.size < 2) continue
                val score = occurrences.size * blockSize
                if (score > bestScore) {
                    bestScore = score
                    bestStart = occurrences.min()
                }
            }
            if (bestStart != null) break
        }
        bestStart?.let { return timed[it].startMs }

        val lineCounts = normalized.groupingBy { it }.eachCount()
        val bestLine = lineCounts.entries.filter { it.value >= 2 }
            .maxByOrNull { it.value }?.key ?: return null
        val index = normalized.indexOf(bestLine)
        return timed.getOrNull(index)?.startMs
    }
}
