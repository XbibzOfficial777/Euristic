package com.app.euristic.lyrics

import android.content.Context
import com.app.euristic.data.Song
import com.app.euristic.japanese.JapaneseLyrics
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.Http
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * Tiered lyrics chain: word-timed -> line-synced -> plain.
 * Providers are queried sequentially with short timeouts and the search stops
 * at the first word-timed hit, which keeps data use small. Results are cached
 * on disk per song. Attribution required by each provider is carried through.
 */
class LyricsRepository(context: Context) {
    private val cacheDir = File(context.cacheDir, "lyrics").apply { mkdirs() }

    /** Set from settings by the UI layer; shortens provider timeouts. */
    @Volatile var dataSaverActive: Boolean = false

    /** Set from settings; enables the Japanese furigana/romaji hook. */
    @Volatile var japaneseEnabled: Boolean = false

    private fun cacheFile(song: Song): File =
        File(cacheDir, song.id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")

    fun cached(song: Song): LyricsResult? = runCatching {
        val file = cacheFile(song)
        if (!file.exists()) return null
        val root = JSONObject(file.readText())
        val linesArray = root.optJSONArray("lines") ?: return null
        val lines = (0 until linesArray.length()).mapNotNull { i ->
            val o = linesArray.optJSONObject(i) ?: return@mapNotNull null
            val wordsArray = o.optJSONArray("words") ?: JSONArray()
            val words = (0 until wordsArray.length()).mapNotNull { j ->
                val w = wordsArray.optJSONObject(j) ?: return@mapNotNull null
                LyricWord(w.optString("t"), w.optLong("s"), w.optLong("e"))
            }
            LyricLine(o.optLong("s"), o.optLong("e"), o.optString("t"), words)
        }
        if (lines.isEmpty()) return null
        LyricsResult(
            lines = lines,
            sync = runCatching { LyricsSync.valueOf(root.optString("sync")) }.getOrDefault(LyricsSync.PLAIN),
            provider = root.optString("provider"),
            attribution = root.optString("attribution"),
            attributionUrl = root.optString("attributionUrl"),
        )
    }.getOrNull()

    private fun store(song: Song, result: LyricsResult) {
        val _ = runCatching {
            val root = JSONObject()
                .put("sync", result.sync.name)
                .put("provider", result.provider)
                .put("attribution", result.attribution)
                .put("attributionUrl", result.attributionUrl)
                .put("lines", JSONArray().also { arr ->
                    result.lines.forEach { line ->
                        arr.put(
                            JSONObject().put("s", line.startMs).put("e", line.endMs).put("t", line.text)
                                .put("words", JSONArray().also { w ->
                                    line.words.forEach { word ->
                                        w.put(JSONObject().put("t", word.text).put("s", word.startMs).put("e", word.endMs))
                                    }
                                }),
                        )
                    }
                })
            cacheFile(song).writeText(root.toString())
        }
    }

    fun cacheSizeBytes(): Long = cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearCache() {
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    suspend fun fetch(song: Song, forceProvider: String? = null): LyricsResult? {
        if (forceProvider == null) cached(song)?.let { return it }
        val providers: List<suspend () -> LyricsResult?> = listOf(
            { unison(song) },
            { lrcRed(song) },
            { betterLyrics(song) },
            { lyricsPlus(song) },
            { simpMusic(song) },
            { lrcLib(song) },
        )
        val names = listOf("Unison", "lrc.red", "Better Lyrics", "LyricsPlus", "SimpMusic", "LRCLib")
        var bestLine: LyricsResult? = null
        var bestPlain: LyricsResult? = null
        for ((index, provider) in providers.withIndex()) {
            if (forceProvider != null && names[index] != forceProvider) continue
            val result = runCatching {
                withTimeoutOrNull(DataSaverPolicy.lyricsTimeoutMs(dataSaverActive)) { provider() }
            }.getOrNull() ?: continue
            when (result.sync) {
                LyricsSync.WORD -> {
                    store(song, result)
                    return result
                }
                LyricsSync.LINE -> if (bestLine == null) bestLine = result
                LyricsSync.PLAIN -> if (bestPlain == null) bestPlain = result
            }
            if (forceProvider != null) break
        }
        val chosen = bestLine ?: bestPlain
        if (chosen != null && forceProvider == null) store(song, chosen)
        return chosen?.let(::withJapaneseHook)
    }

    private suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String? =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url).header("User-Agent", Http.USER_AGENT)
            headers.forEach { (k, v) -> builder.header(k, v) }
            runCatching {
                Http.fastClient.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }
            }.getOrNull()
        }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Unison (Better Lyrics): word-timed TTML keyed by YouTube video id. Attribution required. */
    private suspend fun unison(song: Song): LyricsResult? {
        if (song.isLocal) return null
        val body = get("https://unison.betterlyrics.org/lyrics?v=${enc(song.id)}") ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val data = root.optJSONObject("data") ?: root
        val submitter = root.optJSONObject("submitter")?.optString("name").orEmpty()
            .ifBlank { data.optJSONObject("submitter")?.optString("name").orEmpty() }
        val attribution = if (submitter.isNotBlank()) {
            "Lyrics from Unison, submitted by $submitter"
        } else {
            "Lyrics from Unison"
        }
        val ttml = data.optString("ttml").ifBlank { data.optString("lyrics") }
        val parsed = when {
            ttml.contains("<tt") || ttml.contains("<p ") -> LyricsParser.parseTtml(ttml, "Unison")
            ttml.contains("[") -> LyricsParser.parseLrc(ttml, "Unison")
            ttml.isNotBlank() -> LyricsParser.parsePlain(ttml, "Unison")
            else -> null
        } ?: return null
        return parsed.copy(attribution = attribution, attributionUrl = "https://unison.betterlyrics.org")
    }

    /** lrc.red: word-timed TTML by ISRC. Identity User-Agent + credit link required. */
    private suspend fun lrcRed(song: Song): LyricsResult? {
        var isrc = song.isrc
        if (isrc.isBlank()) {
            val query = enc("${song.title} ${song.artist}")
            val body = get("https://lrc.red/search.json?q=$query") ?: return null
            val array = runCatching { JSONArray(body) }.getOrNull()
                ?: runCatching { JSONObject(body).optJSONArray("results") }.getOrNull()
                ?: return null
            var bestScore = -1
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val candidateIsrc = item.optString("isrc")
                if (candidateIsrc.isBlank()) continue
                val title = item.optString("title").ifBlank { item.optString("name") }
                val artist = item.optString("artist").ifBlank { item.optString("artistName") }
                val duration = item.optLong("durationMs", item.optLong("duration") * 1000)
                val score = TrackMatch.score(
                    ImportTrackLike(song.title, song.artist, song.durationMs),
                    ImportTrackLike(title, artist, duration),
                )
                if (score > bestScore) {
                    bestScore = score
                    isrc = candidateIsrc
                }
            }
            if (bestScore < 55) return null
        }
        val ttml = get("https://lrc.red/s/${enc(isrc)}.ttml") ?: return null
        val parsed = LyricsParser.parseTtml(ttml, "lrc.red") ?: return null
        return parsed.copy(attribution = "Lyrics from lrc.red", attributionUrl = "https://lrc.red")
    }

    /** Better Lyrics API: cache hits only (no key embedded); 401/429 is treated as a miss. */
    private suspend fun betterLyrics(song: Song): LyricsResult? {
        val durationSec = (song.durationMs / 1000).toString()
        val url = "https://api.betterlyrics.org/getLyrics?s=${enc(song.title)}&a=${enc(song.artist)}" +
            "&al=${enc(song.album)}&d=$durationSec"
        val body = get(url) ?: return null
        val parsed = when {
            body.contains("<tt") || body.contains("<p ") -> LyricsParser.parseTtml(body, "Better Lyrics")
            body.trimStart().startsWith("{") -> {
                val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
                val ttml = root.optString("ttml").ifBlank { root.optString("lyrics") }
                when {
                    ttml.contains("<") -> LyricsParser.parseTtml(ttml, "Better Lyrics")
                    ttml.contains("[") -> LyricsParser.parseLrc(ttml, "Better Lyrics")
                    ttml.isNotBlank() -> LyricsParser.parsePlain(ttml, "Better Lyrics")
                    else -> null
                }
            }
            body.contains("[") -> LyricsParser.parseLrc(body, "Better Lyrics")
            else -> null
        } ?: return null
        return parsed.copy(attribution = "Lyrics from Better Lyrics", attributionUrl = "https://betterlyrics.org")
    }

    /** LyricsPlus community instance: word-timed JSON. Optional, lower priority. */
    private suspend fun lyricsPlus(song: Song): LyricsResult? {
        val durationSec = (song.durationMs / 1000).toString()
        val url = "https://lyricsplus.prjktla.my.id/v2/lyrics/get?title=${enc(song.title)}" +
            "&artist=${enc(song.artist)}&album=${enc(song.album)}&duration=$durationSec"
        val body = get(url) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val linesArray = root.optJSONArray("lyrics") ?: root.optJSONArray("data") ?: return null
        val lines = mutableListOf<LyricLine>()
        for (i in 0 until linesArray.length()) {
            val item = linesArray.optJSONObject(i) ?: continue
            val start = item.optLong("time", item.optLong("startTime"))
            val end = item.optLong("endTime", start + 4000)
            val syllabus = item.optJSONArray("syllabus")
            val words = mutableListOf<LyricWord>()
            if (syllabus != null) {
                for (j in 0 until syllabus.length()) {
                    val w = syllabus.optJSONObject(j) ?: continue
                    val text = w.optString("text").trim()
                    if (text.isBlank()) continue
                    val wStart = w.optLong("time", w.optLong("startTime", start))
                    val wEnd = w.optLong("endTime", wStart + 400)
                    words += LyricWord(text, wStart, wEnd)
                }
            }
            val text = item.optString("text").ifBlank { words.joinToString(" ") { it.text } }
            if (text.isBlank()) continue
            lines += LyricLine(start, maxOf(end, words.maxOfOrNull { it.endMs } ?: end), text, words)
        }
        if (lines.isEmpty()) return null
        val sync = if (lines.any { it.words.size > 1 }) LyricsSync.WORD else LyricsSync.LINE
        return LyricsResult(
            lines.sortedBy { it.startMs }, sync, "LyricsPlus",
            attribution = "Lyrics from LyricsPlus", attributionUrl = "https://github.com/ibratabian17/LyricsPlus",
        )
    }

    /** SimpMusic lyrics by video id (read-only public endpoint). */
    private suspend fun simpMusic(song: Song): LyricsResult? {
        if (song.isLocal) return null
        val body = get("https://api-lyrics.simpmusic.org/v1/${enc(song.id)}") ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull()
        val text = root?.optString("lyrics")?.ifBlank { root.optString("syncedLyrics") }
            ?: body.takeIf { it.contains("[") }
            ?: return null
        val parsed = LyricsParser.parseLrc(text, "SimpMusic")
            ?: LyricsParser.parsePlain(text, "SimpMusic")
            ?: return null
        return parsed.copy(attribution = "Lyrics from SimpMusic", attributionUrl = "https://simpmusic.org")
    }

    /** LRCLib: stable line-synced / plain fallback with strict duration matching. */
    private suspend fun lrcLib(song: Song): LyricsResult? {
        val durationSec = (song.durationMs / 1000).toString()
        val url = "https://lrclib.net/api/get?track_name=${enc(song.title)}&artist_name=${enc(song.artist)}" +
            "&album_name=${enc(song.album)}&duration=$durationSec"
        var body = get(url)
        if (body == null) {
            val searchUrl = "https://lrclib.net/api/search?track_name=${enc(song.title)}&artist_name=${enc(song.artist)}"
            val searchBody = get(searchUrl) ?: return null
            val array = runCatching { JSONArray(searchBody) }.getOrNull() ?: return null
            var best: JSONObject? = null
            var bestScore = -1
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val score = TrackMatch.score(
                    ImportTrackLike(song.title, song.artist, song.durationMs),
                    ImportTrackLike(
                        item.optString("trackName"),
                        item.optString("artistName"),
                        (item.optDouble("duration") * 1000).toLong(),
                    ),
                )
                if (score > bestScore) {
                    bestScore = score
                    best = item
                }
            }
            if (best == null || bestScore < 55) return null
            body = best.toString()
        }
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val synced = root.optString("syncedLyrics")
        val plain = root.optString("plainLyrics")
        val parsed = when {
            synced.isNotBlank() -> LyricsParser.parseLrc(synced, "LRCLib")
            plain.isNotBlank() -> LyricsParser.parsePlain(plain, "LRCLib")
            else -> null
        } ?: return null
        return parsed.copy(attribution = "Lyrics from LRCLib", attributionUrl = "https://lrclib.net")
    }

    /**
     * Japanese hook: when enabled and the lyrics are Japanese, append a
     * romaji rendering to the attribution line so Now Playing can show it
     * without mutating the synced lines themselves.
     */
    fun withJapaneseHook(result: LyricsResult): LyricsResult {
        if (!japaneseEnabled || !JapaneseLyrics.containsJapanese(result.plainText)) return result
        val romaji = result.lines.take(4)
            .joinToString(" / ") { JapaneseLyrics.annotateLine(it.text).romajiText }
            .takeIf { it.isNotBlank() } ?: return result
        val attribution = listOf(result.attribution, "Romaji: $romaji")
            .filter { it.isNotBlank() }.joinToString(" · ")
        return result.copy(attribution = attribution)
    }

    companion object {
        val providerNames = listOf("Unison", "lrc.red", "Better Lyrics", "LyricsPlus", "SimpMusic", "LRCLib")

        /** Attribution shown in Licenses / Now Playing for each provider. */
        val providerAttribution: Map<String, String> = mapOf(
            "Unison" to "https://unison.betterlyrics.org",
            "lrc.red" to "https://lrc.red",
            "Better Lyrics" to "https://betterlyrics.org",
            "LyricsPlus" to "https://github.com/ibratabian17/LyricsPlus",
            "SimpMusic" to "https://simpmusic.org",
            "LRCLib" to "https://lrclib.net",
        )
    }
}

data class ImportTrackLike(val title: String, val artist: String, val durationMs: Long = 0L)

/**
 * Cross-service track matching, delegated to the shared module
 * (com.app.euristic.shared.TrackMatch) so import and lyrics score identically.
 */
object TrackMatch {
    fun normalize(value: String): String =
        com.app.euristic.shared.TrackMatch.normalize(value)

    /** 0..100. >= 70 confident, 55..69 review, below = no match. */
    fun score(source: ImportTrackLike, candidate: ImportTrackLike): Int =
        com.app.euristic.shared.TrackMatch.score(
            com.app.euristic.shared.TrackRef(source.title, source.artist, source.durationMs),
            com.app.euristic.shared.TrackRef(candidate.title, candidate.artist, candidate.durationMs),
        )
}
