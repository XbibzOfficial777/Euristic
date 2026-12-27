package com.app.euristic.lyrics

import android.content.Context
import com.app.euristic.data.CaptionChoiceKind
import com.app.euristic.data.Captions
import com.app.euristic.data.InnerTube
import com.app.euristic.data.Song
import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches a lyrics translation for one song + target language, best source
 * first, and caches it on disk per song+language:
 *
 * 1. YouTube caption track already in the target language (real track),
 *    aligned onto the provider lines by caption timing.
 * 2. YouTube machine translation of a caption track (`tlang=`).
 * 3. Translation embedded by the lyrics provider (TTML/dual LRC).
 * 4. MyMemory machine translation of the provider lines (free, no key,
 *    small daily quota — hence the cache and last-place ranking).
 *
 * When no provider found lyrics at all, a caption track can also serve as
 * the (honestly labelled) lyric lines themselves with the translation
 * aligned under them. Unavailable is a cached, labelled outcome — text is
 * never invented to fill the gap.
 */
class LyricsTranslationRepository(
    context: Context,
    private val innerTube: InnerTube,
) {
    // Under cacheDir/lyrics so the existing lyrics cache category
    // (size/clear/evict in CacheManager) covers translations too.
    private val cacheDir = File(context.cacheDir, "lyrics/translation").apply { mkdirs() }
    // Bounded: a long session must not retain every translated song's full
    // line list forever (disk cache below is the durable layer). Caps are
    // enforced on insert via IdlePollPolicy.trimToMax.
    private val memory = ConcurrentHashMap<String, LyricsResult>()
    private val negativeUntil = ConcurrentHashMap<String, Long>()

    companion object {
        /** "No translation from any source" is trusted this long. */
        const val NEGATIVE_TTL_MS = 6L * 60 * 60 * 1000
        private const val CAPTION_TIMEOUT_MS = 15_000L
        private const val MYMEMORY_TIMEOUT_MS = 30_000L

        /** In-memory translated results kept; disk holds the rest. */
        const val MAX_MEMORY_ENTRIES = 24
        const val MAX_NEGATIVE_ENTRIES = 128

        fun cacheKey(song: Song, language: String): String =
            LyricsRepository.cacheKey(song) + "-" +
                language.trim().lowercase().replace(Regex("[^a-z0-9-]"), "")
    }

    /**
     * [original] with translations attached, a caption-derived result when
     * [original] is null and captions exist, or null when no source has a
     * translation for [language]. Safe to call repeatedly: cache first.
     */
    suspend fun fetch(
        song: Song,
        original: LyricsResult?,
        language: String,
    ): LyricsResult? {
        val target = LyricsTranslationLanguages.normalize(language)
        val key = cacheKey(song, target)
        memory[key]?.let { cached ->
            // A cached overlay only applies to the same original lines it
            // was aligned against; a different provider result re-fetches.
            if (original == null || sameLines(cached, original)) return cached
        }
        if (System.currentTimeMillis() < (negativeUntil[key] ?: 0L)) return null
        readDisk(song, target, original)?.let { disk ->
            com.app.euristic.playback.IdlePollPolicy.trimToMax(memory, MAX_MEMORY_ENTRIES)
            memory[key] = disk
            return disk
        }
        if (System.currentTimeMillis() < (negativeUntil[key] ?: 0L)) return null

        val result = captionTranslation(song, original, target)
            ?: original?.let { LyricsTranslation.embeddedTranslation(it, target) }
            ?: original?.let { myMemoryTranslation(it, target) }

        if (result != null) {
            com.app.euristic.playback.IdlePollPolicy.trimToMax(memory, MAX_MEMORY_ENTRIES)
            memory[key] = result
            negativeUntil.remove(key)
            store(song, target, result)
        } else {
            pruneNegative()
            negativeUntil[key] = System.currentTimeMillis() + NEGATIVE_TTL_MS
            storeNegative(song, target)
        }
        return result
    }

    /** Drop expired negative entries, then bound what is left. */
    private fun pruneNegative() {
        val now = System.currentTimeMillis()
        negativeUntil.entries.removeAll { it.value <= now }
        com.app.euristic.playback.IdlePollPolicy.trimToMax(
            negativeUntil, MAX_NEGATIVE_ENTRIES,
        )
    }

    private fun sameLines(a: LyricsResult, b: LyricsResult): Boolean =
        a.lines.size == b.lines.size &&
            a.lines.zip(b.lines).all { (x, y) -> x.startMs == y.startMs && x.text == y.text }

    // ------------------------------------------------------------ captions

    private suspend fun captionTranslation(
        song: Song,
        original: LyricsResult?,
        target: String,
    ): LyricsResult? {
        if (song.isLocal) return null
        // Plain lyrics have no timing to align captions against; aligning
        // by index would misplace lines, so captions only serve timed
        // originals (or stand alone when there is no original at all).
        if (original != null && original.sync == LyricsSync.PLAIN) return null
        return withTimeoutOrNull(CAPTION_TIMEOUT_MS) {
            val tracklist = runCatching { innerTube.captionTracklist(song.id) }
                .getOrNull() ?: return@withTimeoutOrNull null
            if (tracklist.isEmpty) return@withTimeoutOrNull null
            val choice = Captions.chooseTrack(tracklist, target)
                ?: return@withTimeoutOrNull null
            val translateTo = if (choice.kind == CaptionChoiceKind.AUTO_TRANSLATE) {
                target
            } else {
                null
            }
            val translatedCues = fetchTimedText(
                Captions.timedTextUrl(choice.track, translateTo),
            ) ?: return@withTimeoutOrNull null
            if (translatedCues.isEmpty()) return@withTimeoutOrNull null
            val source = if (choice.kind == CaptionChoiceKind.DIRECT) {
                LyricsTranslationSource.YOUTUBE_CAPTION
            } else {
                LyricsTranslationSource.YOUTUBE_AUTO
            }

            if (original != null) {
                return@withTimeoutOrNull LyricsTranslation.alignTimedTranslation(
                    original, translatedCues, source, target,
                    sourceLanguage = choice.track.languageCode,
                )
            }

            // No provider lyrics: the caption track itself is the lyric
            // source, labelled as such (ASR tracks say so in attribution).
            val originalTrack = if (choice.kind == CaptionChoiceKind.AUTO_TRANSLATE) {
                choice.track
            } else {
                Captions.chooseOriginalTrack(tracklist, avoidLanguage = target)
            } ?: return@withTimeoutOrNull null
            val originalCues = if (originalTrack.baseUrl == choice.track.baseUrl &&
                choice.kind == CaptionChoiceKind.DIRECT
            ) {
                // Only track is already in the target language: it is the
                // lyric, and there is no separate translation to show.
                translatedCues
            } else {
                fetchTimedText(Captions.timedTextUrl(originalTrack))
                    ?: return@withTimeoutOrNull null
            }
            if (originalCues.isEmpty()) return@withTimeoutOrNull null
            val captionLyrics = LyricsResult(
                lines = originalCues.map { cue ->
                    LyricLine(cue.startMs, cue.endMs, cue.text)
                },
                sync = LyricsSync.LINE,
                provider = "YouTube",
                attribution = if (originalTrack.isAsr) {
                    "YouTube caption (auto)"
                } else {
                    "YouTube caption"
                },
                attributionUrl = "https://www.youtube.com/watch?v=" + song.id,
            )
            if (originalCues === translatedCues) {
                captionLyrics
            } else {
                LyricsTranslation.alignTimedTranslation(
                    captionLyrics, translatedCues, source, target,
                    sourceLanguage = originalTrack.languageCode,
                ) ?: captionLyrics
            }
        }
    }

    /**
     * One timedtext GET. YouTube commonly answers the first `tlang=`
     * request with 429 and the retry with 200, so exactly one delayed
     * retry is made; a second failure is a miss, not a loop.
     */
    private suspend fun fetchTimedText(url: String): List<TimedCaptionLine>? {
        repeat(2) { attempt ->
            val (code, body) = getWithCode(url)
            if (code == 200 && body != null) {
                return LyricsTranslation.parseTimedText(body)
            }
            if (code == 429 && attempt == 0) delay(1_500L) else return null
        }
        return null
    }

    // ------------------------------------------------------------ MyMemory

    private suspend fun myMemoryTranslation(
        original: LyricsResult,
        target: String,
    ): LyricsResult? = withTimeoutOrNull(MYMEMORY_TIMEOUT_MS) {
        val texts = original.lines.map { it.text }
        val translations = MutableList(texts.size) { "" }
        var anyChunk = false
        for (chunk in LyricsTranslation.myMemoryChunks(texts)) {
            val joined = chunk.joinToString("\n") { texts[it] }
            if (joined.toByteArray(Charsets.UTF_8).size >
                LyricsTranslation.MYMEMORY_MAX_BYTES
            ) {
                continue // single over-long line: skip, never truncate
            }
            val url = "https://api.mymemory.translated.net/get?q=" +
                URLEncoder.encode(joined, "UTF-8") +
                "&langpair=" + URLEncoder.encode("Autodetect|$target", "UTF-8")
            val body = get(url) ?: continue
            val translated = LyricsTranslation.parseMyMemoryResponse(body) ?: continue
            val parts = LyricsTranslation.splitChunkTranslation(translated, chunk.size)
                ?: continue
            chunk.forEachIndexed { offset, lineIndex ->
                translations[lineIndex] = parts[offset]
            }
            anyChunk = true
        }
        if (!anyChunk) {
            null
        } else {
            LyricsTranslation.withTranslations(
                original, translations, LyricsTranslationSource.MYMEMORY, target,
            )
        }
    }

    // ---------------------------------------------------------------- http

    private suspend fun get(url: String): String? = getWithCode(url).second

    private suspend fun getWithCode(url: String): Pair<Int, String?> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url)
                .header("User-Agent", Http.USER_AGENT)
                .build()
            runCatching {
                Http.fastClient.newCall(request).execute().use { response ->
                    response.code to if (response.isSuccessful) {
                        response.body?.string()
                    } else {
                        null
                    }
                }
            }.getOrDefault(0 to null)
        }

    // --------------------------------------------------------------- cache

    private fun cacheFile(song: Song, language: String): File =
        File(cacheDir, cacheKey(song, language) + ".json")

    /**
     * Disk cache: the aligned pairs (start, original text, translation)
     * plus provenance. Reuse requires the current original lines to match
     * the cached ones, so a provider change cannot inherit stale alignment.
     * Caption-only results (no provider original) rebuild from the pairs.
     */
    private suspend fun readDisk(
        song: Song,
        language: String,
        original: LyricsResult?,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        runCatching {
            val file = cacheFile(song, language)
            if (!file.exists()) return@runCatching null
            val root = JSONObject(file.readText())
            if (root.optBoolean("negative")) {
                val at = root.optLong("at")
                if (LyricsRepository.negativeFresh(
                        at, System.currentTimeMillis(), NEGATIVE_TTL_MS,
                    )
                ) {
                    negativeUntil[cacheKey(song, language)] = at + NEGATIVE_TTL_MS
                } else {
                    file.delete()
                }
                return@runCatching null
            }
            val pairs = root.optJSONArray("pairs") ?: return@runCatching null
            val cachedLines = (0 until pairs.length()).mapNotNull { i ->
                val o = pairs.optJSONObject(i) ?: return@mapNotNull null
                LyricLine(
                    startMs = o.optLong("s"),
                    endMs = o.optLong("e"),
                    text = o.optString("t"),
                    translation = o.optString("tr"),
                )
            }
            if (cachedLines.isEmpty()) return@runCatching null
            val source = root.optString("source")
            val sourceLanguage = root.optString("sourceLanguage")
            if (original != null) {
                val matches = cachedLines.size == original.lines.size &&
                    cachedLines.zip(original.lines).all { (cached, line) ->
                        cached.startMs == line.startMs && cached.text == line.text
                    }
                if (!matches) return@runCatching null
                original.copy(
                    lines = original.lines.mapIndexed { index, line ->
                        line.copy(
                            translation = cachedLines[index].translation
                                .ifBlank { line.translation },
                        )
                    },
                    translationSource = source,
                    translationLanguage = language,
                    translationSourceLanguage = sourceLanguage,
                )
            } else {
                LyricsResult(
                    lines = cachedLines,
                    sync = LyricsSync.LINE,
                    provider = root.optString("provider", "YouTube"),
                    attribution = root.optString("attribution"),
                    attributionUrl = root.optString("attributionUrl"),
                    translationSource = source,
                    translationLanguage = language,
                    translationSourceLanguage = sourceLanguage,
                )
            }
        }.getOrNull()
    }

    private suspend fun store(song: Song, language: String, result: LyricsResult) {
        withContext(Dispatchers.IO) {
            val _ = runCatching {
                val root = JSONObject()
                    .put("at", System.currentTimeMillis())
                    .put("source", result.translationSource)
                    .put("sourceLanguage", result.translationSourceLanguage)
                    .put("provider", result.provider)
                    .put("attribution", result.attribution)
                    .put("attributionUrl", result.attributionUrl)
                    .put("pairs", JSONArray().also { arr ->
                        result.lines.forEach { line ->
                            arr.put(
                                JSONObject()
                                    .put("s", line.startMs).put("e", line.endMs)
                                    .put("t", line.text).put("tr", line.translation),
                            )
                        }
                    })
                writeAtomically(cacheFile(song, language), root.toString())
            }
        }
    }

    private suspend fun storeNegative(song: Song, language: String) {
        withContext(Dispatchers.IO) {
            val _ = runCatching {
                writeAtomically(
                    cacheFile(song, language),
                    JSONObject().put("negative", true)
                        .put("at", System.currentTimeMillis()).toString(),
                )
            }
        }
    }

    private fun writeAtomically(target: File, content: String) {
        val tmp = File(target.parentFile, target.name + ".tmp-" + System.nanoTime())
        try {
            tmp.writeText(content)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun cacheSizeBytes(): Long =
        cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearCache() {
        memory.clear()
        negativeUntil.clear()
        Thread {
            cacheDir.listFiles()?.forEach { it.delete() }
        }.start()
    }
}
