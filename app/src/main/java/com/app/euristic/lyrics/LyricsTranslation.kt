package com.app.euristic.lyrics

import org.json.JSONObject

/**
 * Lyrics translation: what the user sees (original / translated / both),
 * where a translation honestly came from, and the pure parsers/alignment
 * behind it. Nothing here fabricates text: a line only shows a translation
 * a real source returned, aligned by the source's own timing (captions) or
 * by line identity (provider-embedded / machine translation of that line).
 */
enum class LyricsTranslationMode(val storageValue: String) {
    ORIGINAL("original"),
    TRANSLATED("translated"),
    BOTH("both"),
}

/**
 * Stored mode, defaulting to BOTH (the feature the user asked for). The
 * legacy "other language" toggle maps to BOTH when no mode was stored yet.
 */
fun lyricsTranslationModeOf(raw: String, legacyOtherLanguage: Boolean = false): LyricsTranslationMode =
    when (raw.trim().lowercase()) {
        "original", "asli" -> LyricsTranslationMode.ORIGINAL
        "translated", "translation", "terjemahan" -> LyricsTranslationMode.TRANSLATED
        "both", "keduanya" -> LyricsTranslationMode.BOTH
        else -> if (legacyOtherLanguage) LyricsTranslationMode.BOTH else LyricsTranslationMode.BOTH
    }

/** Where the shown translation came from; the UI labels it verbatim. */
enum class LyricsTranslationSource(val storageValue: String) {
    /** A real YouTube caption track already in the target language. */
    YOUTUBE_CAPTION("youtube_caption"),

    /** YouTube machine translation of a caption track (`tlang=`). */
    YOUTUBE_AUTO("youtube_auto"),

    /** Translation embedded by the lyrics provider (TTML/dual LRC). */
    EMBEDDED("embedded"),

    /** MyMemory machine translation of the provider's lines. */
    MYMEMORY("mymemory"),
    ;

    companion object {
        fun of(raw: String): LyricsTranslationSource? =
            entries.firstOrNull { it.storageValue == raw.trim().lowercase() }
    }
}

/** Target languages offered in settings/Aa; Indonesian first and default. */
object LyricsTranslationLanguages {
    const val DEFAULT = "id"

    /** Code to the language's own name (picker convention, not localized). */
    val options: List<Pair<String, String>> = listOf(
        "id" to "Bahasa Indonesia",
        "en" to "English",
        "zh-CN" to "简体中文",
        "ja" to "日本語",
        "ko" to "한국어",
        "es" to "Español",
        "pt" to "Português",
        "fr" to "Français",
        "de" to "Deutsch",
        "ar" to "العربية",
        "hi" to "हिन्दी",
        "ru" to "Русский",
    )

    fun normalize(code: String): String =
        options.firstOrNull { it.first.equals(code.trim(), ignoreCase = true) }?.first
            ?: code.trim().ifBlank { DEFAULT }

    fun displayName(code: String): String =
        options.firstOrNull { it.first.equals(code.trim(), ignoreCase = true) }?.second
            ?: code.trim()
}

/** One timed caption cue, cleaned of non-lyric annotations. */
data class TimedCaptionLine(val startMs: Long, val endMs: Long, val text: String)

object LyricsTranslation {
    /** Minimum share of original lines that must gain a translation. */
    const val MIN_COVERAGE = 0.5

    private val annotationOnly = Regex(
        """^\s*[\[\(][^\]\)]{0,40}[\]\)]\s*$""",
    )
    private val knownAnnotations = setOf(
        "music", "applause", "laughter", "cheering", "instrumental",
        "musik", "tepuk tangan", "tertawa",
    )

    /**
     * Clean one caption cue: collapse whitespace/newlines, drop music-note
     * glyphs and bracketed stage annotations (`[Music]`). Returns "" for a
     * cue that carried no sung words.
     */
    fun cleanCaptionText(raw: String): String {
        var text = raw.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        text = text.replace("♪", " ").replace("♫", " ")
            .replace(Regex("\\s+"), " ").trim()
        if (text.isBlank()) return ""
        if (annotationOnly.matches(text)) {
            val inside = text.trim('[', ']', '(', ')').trim().lowercase()
            if (inside in knownAnnotations) return ""
        }
        // Leading "[Music] actual lyric" keeps the lyric part.
        text = text.replace(Regex("""^\s*\[[^\]]{1,30}\]\s*"""), "").trim()
        return text
    }

    /**
     * Parse YouTube timedtext `fmt=json3`: events with `tStartMs`,
     * `dDurationMs` and `segs[].utf8` (segment offsets are word timing for
     * the original language only, so cues stay line-level here). Events
     * without segments are window definitions, not text.
     */
    fun parseTimedTextJson3(body: String): List<TimedCaptionLine> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val events = root.optJSONArray("events") ?: return emptyList()
        val lines = mutableListOf<TimedCaptionLine>()
        for (i in 0 until events.length()) {
            val event = events.optJSONObject(i) ?: continue
            val segs = event.optJSONArray("segs") ?: continue
            val builder = StringBuilder()
            for (j in 0 until segs.length()) {
                builder.append(segs.optJSONObject(j)?.optString("utf8").orEmpty())
            }
            val text = cleanCaptionText(builder.toString())
            if (text.isBlank()) continue
            val start = event.optLong("tStartMs", -1L)
            if (start < 0L) continue
            val duration = event.optLong("dDurationMs", 0L)
            lines += TimedCaptionLine(start, start + maxOf(duration, 1L), text)
        }
        return mergeCaptionLines(lines)
    }

    /**
     * Parse timedtext XML fallbacks: srv3 (`<p t="ms" d="ms"><s>..</s></p>`)
     * and the classic form (`<text start="s" dur="s">..</text>`), used when
     * a track answers XML despite `fmt=json3`.
     */
    fun parseTimedTextXml(body: String): List<TimedCaptionLine> {
        val lines = mutableListOf<TimedCaptionLine>()
        val srv3 = Regex("""<p\b([^>]*)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        for (match in srv3.findAll(body)) {
            val attrs = match.groupValues[1]
            val start = Regex("""\bt="(\d+)"""").find(attrs)?.groupValues?.get(1)
                ?.toLongOrNull() ?: continue
            val duration = Regex("""\bd="(\d+)"""").find(attrs)?.groupValues?.get(1)
                ?.toLongOrNull() ?: 0L
            val inner = match.groupValues[2]
                .replace(Regex("""<br\s*/?>"""), " ")
                .replace(Regex("""<[^>]+>"""), "")
            val text = cleanCaptionText(LyricsParser.decodeXml(inner))
            if (text.isBlank()) continue
            lines += TimedCaptionLine(start, start + maxOf(duration, 1L), text)
        }
        if (lines.isNotEmpty()) return mergeCaptionLines(lines)

        val classic = Regex("""<text\b([^>]*)>(.*?)</text>""", RegexOption.DOT_MATCHES_ALL)
        for (match in classic.findAll(body)) {
            val attrs = match.groupValues[1]
            val startSec = Regex("""\bstart="([\d.]+)"""").find(attrs)?.groupValues?.get(1)
                ?.toDoubleOrNull() ?: continue
            val durSec = Regex("""\bdur="([\d.]+)"""").find(attrs)?.groupValues?.get(1)
                ?.toDoubleOrNull() ?: 0.0
            val inner = match.groupValues[2].replace(Regex("""<[^>]+>"""), " ")
            val text = cleanCaptionText(LyricsParser.decodeXml(inner))
            if (text.isBlank()) continue
            val start = (startSec * 1000).toLong()
            lines += TimedCaptionLine(start, start + maxOf((durSec * 1000).toLong(), 1L), text)
        }
        return mergeCaptionLines(lines)
    }

    /** Parse either timedtext flavour by sniffing the body. */
    fun parseTimedText(body: String): List<TimedCaptionLine> {
        val trimmed = body.trimStart()
        return if (trimmed.startsWith("{")) {
            parseTimedTextJson3(body)
        } else {
            parseTimedTextXml(body)
        }
    }

    /**
     * Sort cues and collapse the rolling duplicates ASR tracks emit (the
     * same text re-sent as it grows): an exact repeat overlapping the
     * previous cue extends it instead of becoming a second line.
     */
    internal fun mergeCaptionLines(lines: List<TimedCaptionLine>): List<TimedCaptionLine> {
        val sorted = lines.sortedBy { it.startMs }
        val merged = mutableListOf<TimedCaptionLine>()
        for (line in sorted) {
            val last = merged.lastOrNull()
            if (last != null && last.text == line.text && line.startMs < last.endMs + 500L) {
                merged[merged.lastIndex] = last.copy(endMs = maxOf(last.endMs, line.endMs))
            } else {
                merged += line
            }
        }
        return merged
    }

    private fun normalizeForCompare(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    /**
     * Align timed translation cues onto the original lines by timing: each
     * cue joins the original line it overlaps most (ties: nearest start),
     * cues for one line join in order. Returns null when coverage is too
     * low to trust (different recording/version) or when the "translation"
     * is really the original language again (target == sung language), so
     * the UI can say unavailable instead of duplicating every line.
     */
    fun alignTimedTranslation(
        original: LyricsResult,
        cues: List<TimedCaptionLine>,
        source: LyricsTranslationSource,
        language: String,
        sourceLanguage: String = "",
    ): LyricsResult? {
        if (original.sync == LyricsSync.PLAIN || cues.isEmpty() || original.lines.isEmpty()) {
            return null
        }
        val assigned = Array(original.lines.size) { mutableListOf<TimedCaptionLine>() }
        for (cue in cues) {
            var bestIndex = -1
            var bestOverlap = 0L
            var bestDistance = Long.MAX_VALUE
            original.lines.forEachIndexed { index, line ->
                val overlap = minOf(line.endMs, cue.endMs) - maxOf(line.startMs, cue.startMs)
                val distance = kotlin.math.abs(line.startMs - cue.startMs)
                if (overlap > bestOverlap ||
                    (overlap == bestOverlap && overlap > 0L && distance < bestDistance)
                ) {
                    bestOverlap = overlap
                    bestDistance = distance
                    bestIndex = index
                }
            }
            // No overlap: only trust a cue starting inside a line's span
            // (covered above) — a cue in an instrumental gap is dropped,
            // never pinned to a neighbouring lyric it does not translate.
            if (bestIndex >= 0 && bestOverlap > 0L) assigned[bestIndex] += cue
        }
        val translations = assigned.map { lineCues ->
            lineCues.sortedBy { it.startMs }.joinToString(" ") { it.text }
                .replace(Regex("\\s+"), " ").trim()
        }
        return withTranslations(original, translations, source, language, sourceLanguage)
    }

    /**
     * Attach per-line translations (same order/count as the original) with
     * the coverage and same-language guards. Used by caption alignment,
     * provider-embedded text and MyMemory alike.
     */
    fun withTranslations(
        original: LyricsResult,
        translations: List<String>,
        source: LyricsTranslationSource,
        language: String,
        sourceLanguage: String = "",
    ): LyricsResult? {
        if (original.lines.isEmpty() || translations.size != original.lines.size) return null
        val filled = translations.count { it.isNotBlank() }
        if (filled.toDouble() / original.lines.size < MIN_COVERAGE) return null
        val comparable = original.lines.indices.filter { translations[it].isNotBlank() }
        val identical = comparable.count {
            normalizeForCompare(translations[it]) == normalizeForCompare(original.lines[it].text)
        }
        // Target language is the sung language: showing every line twice
        // would pretend a translation exists. Report unavailable instead.
        if (comparable.isNotEmpty() && identical.toDouble() / comparable.size >= 0.8) {
            return null
        }
        return original.copy(
            lines = original.lines.mapIndexed { index, line ->
                line.copy(translation = translations[index].ifBlank { line.translation })
            },
            translationSource = source.storageValue,
            translationLanguage = language,
            translationSourceLanguage = sourceLanguage,
        )
    }

    /** Provider-embedded translation (TTML role / dual LRC), if it covers enough lines. */
    fun embeddedTranslation(original: LyricsResult, language: String): LyricsResult? =
        withTranslations(
            original,
            original.lines.map { it.translation },
            LyricsTranslationSource.EMBEDDED,
            language,
        )

    // ------------------------------------------------------------ MyMemory

    /** MyMemory rejects `q` over 500 bytes; stay safely under it. */
    const val MYMEMORY_MAX_BYTES = 450

    /**
     * Group line indices into chunks whose newline-joined text fits the
     * MyMemory byte limit. A single over-long line forms its own chunk and
     * is skipped by the caller (never truncated into a fake translation).
     */
    fun myMemoryChunks(lines: List<String>, maxBytes: Int = MYMEMORY_MAX_BYTES): List<List<Int>> {
        val chunks = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        var currentBytes = 0
        lines.forEachIndexed { index, line ->
            val lineBytes = line.toByteArray(Charsets.UTF_8).size
            val extra = if (current.isEmpty()) lineBytes else lineBytes + 1
            if (current.isNotEmpty() && currentBytes + extra > maxBytes) {
                chunks += current
                current = mutableListOf()
                currentBytes = 0
            }
            current += index
            currentBytes += if (current.size == 1) lineBytes else lineBytes + 1
        }
        if (current.isNotEmpty()) chunks += current
        return chunks
    }

    /**
     * Translated text from a MyMemory response, or null on quota/error.
     * MyMemory reports failures inside an HTTP 200 body (`responseStatus`,
     * `quotaFinished`, warning text in `translatedText`), so all three are
     * checked and an error string is never shown as a lyric.
     */
    fun parseMyMemoryResponse(body: String): String? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (root.optBoolean("quotaFinished")) return null
        val status = root.opt("responseStatus")?.toString()?.toIntOrNull()
        if (status != null && status != 200) return null
        val text = root.optJSONObject("responseData")?.optString("translatedText")
            ?.trim().orEmpty()
        if (text.isBlank()) return null
        val upper = text.uppercase()
        if (upper.startsWith("MYMEMORY WARNING") ||
            upper.startsWith("QUERY LENGTH LIMIT") ||
            upper.startsWith("INVALID") ||
            upper.contains("YOU USED ALL AVAILABLE FREE TRANSLATIONS")
        ) {
            return null
        }
        return text
    }

    /**
     * Split a chunk translation back into lines. Exact count or nothing:
     * a merged/dropped line would misalign every following lyric, so a
     * mismatched chunk is discarded rather than guessed at.
     */
    fun splitChunkTranslation(translated: String, expectedLines: Int): List<String>? {
        val parts = translated.split("\n").map { it.trim() }
        return if (parts.size == expectedLines) parts else null
    }
}
