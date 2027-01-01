package com.app.euristic.lyrics

enum class LyricsSync { WORD, LINE, PLAIN }

/** User-chosen lyric highlight: sweep word by word, or light the whole sentence. */
enum class LyricsHighlightMode { WORD, LINE }

fun lyricsHighlightModeOf(raw: String): LyricsHighlightMode =
    if (raw.equals("line", ignoreCase = true) || raw.equals("sentence", ignoreCase = true)) {
        LyricsHighlightMode.LINE
    } else {
        LyricsHighlightMode.WORD
    }

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    /** Background-vocal word (TTML `ttm:role="x-bg"`); rendered dimmed by the UI. */
    val isBackground: Boolean = false,
    /** A real word boundary follows this token (TTML syllable spans). */
    val spaceAfter: Boolean = false,
) {
    /** Tap-to-seek target for this word. */
    val seekMs: Long get() = startMs

    /** Karaoke sweep fraction of this word at [positionMs], 0..1. */
    fun fillFractionAt(positionMs: Long): Float = when {
        positionMs <= startMs -> 0f
        positionMs >= endMs -> 1f
        else -> (positionMs - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1)
    }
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
    /** Real chord markers carried by this line (ChordPro `[Am]`), if any. */
    val chords: List<String> = emptyList(),
) {
    /** Word active at [positionMs], for word highlight + tap-to-seek. */
    fun wordAt(positionMs: Long): LyricWord? =
        words.lastOrNull { positionMs >= it.startMs && positionMs < it.endMs }
            ?: words.lastOrNull { positionMs >= it.startMs }

    fun wordIndexAt(positionMs: Long): Int {
        val word = wordAt(positionMs) ?: return -1
        return words.indexOf(word)
    }

    /**
     * True only when the provider supplied real word timings covering the
     * line. Line-synced lyrics have none, and inventing timings split by
     * word length would claim a precision the source never gave, so the
     * highlight honestly falls back to the whole sentence instead.
     */
    val hasProviderWordTiming: Boolean
        get() {
            val main = words.count { !it.isBackground }
            return main > 1 || (main == 1 && text.trim().split(Regex("\\s+")).size <= 1)
        }

    /** The provider's own word timings, sorted; empty when line-synced. */
    fun providerWords(): List<LyricWord> =
        if (hasProviderWordTiming) words.sortedBy { it.startMs } else emptyList()

    /** Effective highlight for this line: WORD only with real word timings. */
    fun effectiveHighlight(requested: LyricsHighlightMode): LyricsHighlightMode =
        if (requested == LyricsHighlightMode.WORD && hasProviderWordTiming) {
            LyricsHighlightMode.WORD
        } else {
            LyricsHighlightMode.LINE
        }

    /** Sung fraction of the whole line at [positionMs], 0..1. */
    fun progressAt(positionMs: Long): Float = when {
        positionMs <= startMs -> 0f
        positionMs >= endMs -> 1f
        else -> (positionMs - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1)
    }
}

data class LyricsResult(
    val lines: List<LyricLine>,
    val sync: LyricsSync,
    val provider: String,
    val attribution: String = "",
    val attributionUrl: String = "",
    /**
     * Translation provenance when [LyricLine.translation] was filled by the
     * translation chain: a [LyricsTranslationSource] storage value, the
     * target language, and the caption track's language when known. Empty
     * means no translation is attached; the UI labels the source honestly
     * (real caption track vs YouTube/MyMemory machine translation).
     */
    val translationSource: String = "",
    val translationLanguage: String = "",
    val translationSourceLanguage: String = "",
) {
    val plainText: String get() = lines.joinToString("\n") { it.text }

    fun lineAt(positionMs: Long): LyricLine? {
        // Binary search to the last started line, then walk back only
        // while an earlier overlapping line could still be active. The
        // old full scan ran on every interpolated frame (karaoke) and
        // every lockscreen tick; semantics are unchanged.
        val idx = lastStartedIndex(positionMs)
        if (idx < 0) return null
        for (i in idx downTo 0) {
            val line = lines[i]
            if (line.endMs <= line.startMs || positionMs < line.endMs) return line
        }
        return lines[idx]
    }

    /** Index of the last line with startMs <= [positionMs], or -1. */
    private fun lastStartedIndex(positionMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    fun lineIndexAt(positionMs: Long): Int {
        val line = lineAt(positionMs) ?: return -1
        return lines.indexOf(line)
    }

    /**
     * Index of the line being sung at [positionMs]: -1 for plain lyrics and
     * before the first line, otherwise the last line that has started (it
     * stays active through an instrumental gap so scroll/dots anchor to it).
     */
    fun activeIndexAt(positionMs: Long): Int {
        if (sync == LyricsSync.PLAIN) return -1
        return lastStartedIndex(positionMs)
    }

    /**
     * True when the user asked for per-word highlight but this result only
     * carries line timings, so the UI must say it fell back to per-sentence
     * instead of silently faking word timings.
     */
    fun highlightFellBack(requested: LyricsHighlightMode): Boolean =
        requested == LyricsHighlightMode.WORD && sync != LyricsSync.WORD

    /**
     * Instrumental-gap dots at [positionMs]: null when no long gap is being
     * played through, otherwise 1..3 dots filling across the gap between the
     * active line's end and the next line's start.
     */
    fun pauseDotsAt(positionMs: Long): Int? {
        val active = activeIndexAt(positionMs)
        if (active < 0 || active >= lines.lastIndex) return null
        val gapStart = lines[active].endMs
        val gapEnd = lines[active + 1].startMs
        if (gapEnd - gapStart < MIN_PAUSE_GAP_MS) return null
        if (positionMs < gapStart || positionMs >= gapEnd) return null
        val fraction = (positionMs - gapStart).toFloat() / (gapEnd - gapStart)
        return (1 + (fraction * 3).toInt()).coerceIn(1, 3)
    }

    companion object {
        const val MIN_PAUSE_GAP_MS = 3_000L
    }
}

/**
 * Distance styling for the lyrics list (reference: active line white and
 * sharp, neighbours grey and increasingly dim/blurred with distance).
 * Pure so Now Playing and tests share one curve.
 */
object LyricsMotion {
    fun alphaFor(distance: Int, dimOthers: Boolean = true): Float = when {
        distance <= 0 -> 1f
        !dimOthers -> 0.72f
        distance == 1 -> 0.42f
        distance == 2 -> 0.28f
        distance == 3 -> 0.18f
        else -> 0.12f
    }

    /** Blur radius in dp; the active line and its neighbour stay sharp.
     *  Only distance 2-3 blur: every blurred line is its own
     *  RenderEffect pass re-run whenever the lyrics layer redraws
     *  (karaoke fill, scroll), and farther lines sit at alpha <= 0.20
     *  where blur is invisible -- they were ~half the blur passes on
     *  screen for no visible difference. */
    /** Continuous alpha from a fractional distance to the animated
     *  focus line: every line's dimming is driven by ONE springing
     *  focus value, so all lines brighten/dim together in a single
     *  motion instead of per-line springs racing each other
     *  (concept studied from Mochy Music's focus-driven lyrics;
     *  implementation Euristic-original). */
    fun alphaForDistance(distance: Float, dimOthers: Boolean = true): Float {
        if (distance <= 0f) return 1f
        if (!dimOthers) {
            val t = distance.coerceAtMost(1f)
            return 1f + (0.72f - 1f) * t
        }
        val stops = floatArrayOf(1f, 0.42f, 0.28f, 0.18f, 0.12f)
        val lower = distance.toInt().coerceAtMost(stops.lastIndex)
        val upper = (lower + 1).coerceAtMost(stops.lastIndex)
        val t = (distance - lower).coerceIn(0f, 1f)
        return stops[lower] + (stops[upper] - stops[lower]) * t
    }

    fun blurDpFor(distance: Int): Float = when (distance) {
        2 -> 2f
        3 -> 3f
        else -> 0f
    }

    fun scaleFor(distance: Int): Float = if (distance <= 0) 1f else 0.96f

    /** Active block centre sits at this fraction of the lyrics
     *  viewport: upper-middle, where the previous line used to sit
     *  (verdict 2026-12-29 19:12, screenshot Sal Priadi: the white
     *  active line sat far too low, the user pointed at the grey
     *  line above it). */
    const val ANCHOR_FRACTION = 0.24f

    /**
     * LazyList scroll offset that puts the active block's CENTRE
     * (wrapped lines + translation measured as one item) at
     * [ANCHOR_FRACTION] of the viewport.
     *
     * Root cause of the too-low line: `scrollToItem` offsets are
     * relative to the content-padding start, so the old centre
     * formula landed the block a full top-padding (120dp) below
     * centre. Item top = topPadding - offset, hence the padding
     * term below.
     */
    fun anchorScrollOffsetPx(
        viewportHeightPx: Int,
        itemHeightPx: Int,
        topPaddingPx: Int,
    ): Int {
        val desiredTopPx =
            (viewportHeightPx * ANCHOR_FRACTION).toInt() - itemHeightPx / 2
        return topPaddingPx - desiredTopPx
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
            val firstStart = (timeToMs(
                times.first().groupValues[1], times.first().groupValues[2],
                times.first().groupValues[3],
            ) - offsetMs).coerceAtLeast(0)
            for (time in times) {
                val start = (timeToMs(time.groupValues[1], time.groupValues[2], time.groupValues[3]) - offsetMs)
                    .coerceAtLeast(0)
                // Enhanced word timings are absolute for the first repeat;
                // shift them with each later repeat of the same line.
                val shift = start - firstStart
                val shifted = if (shift == 0L) {
                    words
                } else {
                    words.map { it.copy(startMs = it.startMs + shift, endMs = it.endMs + shift) }
                }
                lines += LyricLine(start, start + 4000, cleanText, shifted)
            }
        }
        if (lines.isEmpty()) return null
        val merged = mergeSameStart(lines)
        val sorted = merged.sortedBy { it.startMs }
        val withEnds = sorted.mapIndexed { index, line ->
            val next = sorted.getOrNull(index + 1)?.startMs
            val end = when {
                // Never bleed into the next line: an end past the next start
                // kills the instrumental-gap detection and the scroll anchor.
                next != null && next > line.startMs -> next
                line.words.isNotEmpty() -> maxOf(line.words.maxOf { it.endMs }, line.endMs)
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

    /**
     * Merge syllable tokens into whole words: providers like Better
     * Lyrics time each syllable ("Se","ri","bu") with the word boundary
     * only in the whitespace between spans. Joining tokens with spaces
     * leaked syllable spacing into the text (verdict 2026-12-28:
     * "Se ri bu ta hun"). Tokens without [LyricWord.spaceAfter] glue to
     * the next; the merged word keeps first start / last end so karaoke
     * fill sweeps the whole word.
     */
    internal fun mergeSyllables(words: List<LyricWord>): List<LyricWord> {
        if (words.none { it.spaceAfter }) return words
        val out = mutableListOf<LyricWord>()
        var acc: LyricWord? = null
        for (w in words) {
            val cur = acc
            acc = if (cur == null) w else cur.copy(
                text = cur.text + w.text,
                endMs = maxOf(cur.endMs, w.endMs),
                spaceAfter = w.spaceAfter,
            )
            if (w.spaceAfter) { out += acc; acc = null }
        }
        acc?.let { out += it }
        return out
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
            val words = mergeSyllables(mainWords.toList())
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
                    words = (words + mergeSyllables(bgWords.toList())).sortedBy { it.startMs },
                    translation = translationText.toString().replace(Regex("\\s+"), " ").trim(),
                    romanization = romanizationText.toString().replace(Regex("\\s+"), " ").trim(),
                    backgroundText = mergeSyllables(bgWords.toList()).joinToString(" ") { it.text },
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
            if (text.isBlank()) {
                // Whitespace between syllable spans IS the word boundary.
                if (text.contains(' ') || text.contains('\n')) {
                    val role0 = effectiveRole()
                    val list = if (role0.contains("x-bg") || role0.contains("background")) {
                        bgWords
                    } else {
                        mainWords
                    }
                    if (list.isNotEmpty()) {
                        list[list.lastIndex] = list.last().copy(spaceAfter = true)
                    }
                }
                return
            }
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
                        if (text.first().isWhitespace() && mainWords.isNotEmpty()) {
                            mainWords[mainWords.lastIndex] =
                                mainWords.last().copy(spaceAfter = true)
                        }
                        val parts = splitWords(trimmed, begin, end, isBackground = false)
                        parts.forEachIndexed { i, w ->
                            mainWords += if (i == parts.lastIndex && text.last().isWhitespace()) {
                                w.copy(spaceAfter = true)
                            } else {
                                w
                            }
                        }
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

/**
 * Debug/KVM lyrics fixture: deterministic word-timed, line-synced and plain
 * results so the lyrics screen (karaoke sweep, spring scroll, dim/blur by
 * distance, source label, tap-to-seek, instrumental dots) can be screenshot
 * and asserted without network or a real song. Only ever served by
 * [LyricsRepository] in debug builds for fixture song ids; release builds
 * never see it. Lines are original placeholder text, clearly labelled.
 */
object LyricsFixture {
    enum class Kind { WORD, LINE, PLAIN }

    const val PROVIDER = "Euristic fixture"

    /** Fixture song ids routed by RootScreen: euristic-fixture[-word|-line|-plain]. */
    fun kindForSongId(songId: String): Kind? = when (songId.lowercase()) {
        "euristic-fixture", "euristic-fixture-word" -> Kind.WORD
        "euristic-fixture-line" -> Kind.LINE
        "euristic-fixture-plain" -> Kind.PLAIN
        else -> null
    }

    fun result(kind: Kind): LyricsResult = when (kind) {
        Kind.WORD -> LyricsResult(
            timedLines(withWords = true), LyricsSync.WORD, PROVIDER, PROVIDER,
            translationSource = LyricsTranslationSource.EMBEDDED.storageValue,
            translationLanguage = "en", translationSourceLanguage = "id",
        )
        Kind.LINE -> LyricsResult(
            timedLines(withWords = false), LyricsSync.LINE, PROVIDER, PROVIDER,
            translationSource = LyricsTranslationSource.EMBEDDED.storageValue,
            translationLanguage = "en", translationSourceLanguage = "id",
        )
        Kind.PLAIN -> LyricsResult(
            TEXTS.map { LyricLine(0L, 0L, it) },
            LyricsSync.PLAIN, PROVIDER, PROVIDER,
        )
    }

    fun resultForSongId(songId: String): LyricsResult? =
        kindForSongId(songId)?.let(::result)

    /** Total fixture span; a fixture position clock should loop inside it. */
    val durationMs: Long get() = timedLines(withWords = false).last().endMs

    private val TEXTS = listOf(
        "Pagi datang membawa cahaya",
        "Kita berjalan tanpa ragu",
        "Suara kota mulai terdengar",
        "Langkah kecil jadi cerita",
        "Malam turun perlahan sekali",
        "Bintang muncul satu per satu",
        "Kita pulang membawa rindu",
        "Esok pagi mulai lagi",
    )

    /** Fixture translations (English) so BOTH/TRANSLATED preview + KVM render. */
    private val TRANSLATIONS = listOf(
        "Morning comes bringing light",
        "We walk without hesitation",
        "The city sounds begin to be heard",
        "Small steps become a story",
        "Night falls very slowly",
        "Stars appear one by one",
        "We go home carrying longing",
        "Tomorrow morning starts again",
    )

    /**
     * Lines every 3.2s from 0, with a 6.4s instrumental gap after line 4
     * (index 3) so the pause dots show, and one background-vocal word.
     */
    private fun timedLines(withWords: Boolean): List<LyricLine> {
        var start = 0L
        return TEXTS.mapIndexed { index, text ->
            val lineStart = start
            val lineEnd = lineStart + 2_800L
            start = lineEnd + if (index == 3) 6_400L else 400L
            val words = if (!withWords) {
                emptyList()
            } else {
                val parts = text.split(" ")
                val step = (lineEnd - lineStart) / parts.size
                parts.mapIndexed { wordIndex, part ->
                    LyricWord(
                        text = part,
                        startMs = lineStart + step * wordIndex,
                        endMs = lineStart + step * (wordIndex + 1),
                    )
                } + if (index == 1) {
                    listOf(
                        LyricWord("oh", lineStart + 400, lineStart + 900, isBackground = true),
                    )
                } else {
                    emptyList()
                }
            }
            LyricLine(
                startMs = lineStart,
                endMs = lineEnd,
                text = text,
                words = words.sortedBy { it.startMs },
                translation = TRANSLATIONS.getOrElse(index) { "" },
                backgroundText = if (index == 1) "oh" else "",
                agent = if (index % 2 == 0) "v1" else "v2",
            )
        }
    }
}


/**
 * User timing corrections + ChordPro chord markers. Pure and unit-tested.
 *
 * Offset semantics: a positive offset means the lyrics were late, so every
 * line start moves EARLIER by that amount (the line lights up sooner).
 * Per-line corrections store the same signed shift for one line only,
 * captured by "tap when this line starts".
 */
object LyricsTiming {
    private val chordMarker =
        Regex("""\[([A-G][#b]?(?:maj|min|dim|aug|sus|add|m)?\d*(?:/[A-G][#b]?)?)\]""")

    /** Chord names embedded in [text] as ChordPro markers, in order. */
    fun chordsOf(text: String): List<String> =
        chordMarker.findAll(text).map { it.groupValues[1] }.toList()

    /** [text] with ChordPro markers removed (markers are not sung words). */
    fun stripChords(text: String): String =
        text.replace(chordMarker, "").replace(Regex("[ \\t]{2,}"), " ").trim()

    /** True when the lyric letters are (mostly) Latin script. */
    fun isLatin(text: String): Boolean {
        var latin = 0
        var other = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            if (ch.code < 0x250) latin++ else other++
        }
        return other == 0 || latin >= other * 4
    }

    /** "songId=ms;songId=ms" -> map. Malformed entries are dropped. */
    fun parseOffsets(csv: String): Map<String, Long> =
        csv.split(';').mapNotNull { entry ->
            val id = entry.substringBefore('=', "").trim()
            val ms = entry.substringAfter('=', "").trim().toLongOrNull()
            if (id.isBlank() || ms == null || ms == 0L) null else id to ms
        }.toMap()

    fun encodeOffsets(map: Map<String, Long>): String =
        map.entries.filter { it.value != 0L }.takeLast(200)
            .joinToString(";") { "${it.key}=${it.value}" }

    fun withOffset(csv: String, songId: String, offsetMs: Long): String {
        val map = LinkedHashMap(parseOffsets(csv))
        if (offsetMs == 0L) map.remove(songId) else map[songId] = offsetMs
        return encodeOffsets(map)
    }

    /** "songId:index=delta;..." -> songId -> (lineIndex -> deltaMs). */
    fun parseLineCorrections(csv: String): Map<String, Map<Int, Long>> {
        val out = LinkedHashMap<String, MutableMap<Int, Long>>()
        for (entry in csv.split(';')) {
            val key = entry.substringBefore('=', "").trim()
            val delta = entry.substringAfter('=', "").trim().toLongOrNull() ?: continue
            val songId = key.substringBeforeLast(':', "")
            val index = key.substringAfterLast(':', "").toIntOrNull() ?: continue
            if (songId.isBlank() || delta == 0L) continue
            out.getOrPut(songId) { LinkedHashMap() }[index] = delta
        }
        return out
    }

    fun encodeLineCorrections(map: Map<String, Map<Int, Long>>): String =
        map.entries.flatMap { (songId, lines) ->
            lines.entries.filter { it.value != 0L }.map { "$songId:${it.key}=${it.value}" }
        }.takeLast(400).joinToString(";")

    fun withLineCorrection(
        csv: String,
        songId: String,
        lineIndex: Int,
        deltaMs: Long,
    ): String {
        val map = parseLineCorrections(csv)
            .mapValues { LinkedHashMap(it.value) }.toMutableMap()
        val lines = map.getOrPut(songId) { LinkedHashMap() }
        if (deltaMs == 0L) lines.remove(lineIndex) else lines[lineIndex] = deltaMs
        if (lines.isEmpty()) map.remove(songId)
        return encodeLineCorrections(map)
    }

    /**
     * Apply the user's global [offsetMs] + per-line [corrections] and
     * extract ChordPro chords. Lines stay sorted; word timings shift with
     * their line. A no-op adjustment returns [result] unchanged apart from
     * chord extraction when markers are present.
     */
    fun adjust(
        result: LyricsResult,
        offsetMs: Long,
        corrections: Map<Int, Long>,
    ): LyricsResult {
        val hasChords = result.lines.any { it.chords.isNotEmpty() || chordsOf(it.text).isNotEmpty() }
        if (offsetMs == 0L && corrections.isEmpty() && !hasChords) return result
        val lines = result.lines.mapIndexed { index, line ->
            val shift = -(offsetMs + (corrections[index] ?: 0L))
            val chords = line.chords.ifEmpty { chordsOf(line.text) }
            line.copy(
                startMs = (line.startMs + shift).coerceAtLeast(0),
                endMs = (line.endMs + shift).coerceAtLeast(1),
                text = if (chords.isEmpty()) line.text else stripChords(line.text),
                words = if (shift == 0L) line.words else line.words.map { word ->
                    word.copy(
                        startMs = (word.startMs + shift).coerceAtLeast(0),
                        endMs = (word.endMs + shift).coerceAtLeast(1),
                    )
                },
                chords = chords,
            )
        }.sortedBy { it.startMs }
        return result.copy(lines = lines)
    }

    /** User-written lyrics: LRC when timestamps exist, plain otherwise. */
    fun parseCustom(text: String, provider: String): LyricsResult? =
        LyricsParser.parseLrc(text, provider) ?: LyricsParser.parsePlain(text, provider)
}
