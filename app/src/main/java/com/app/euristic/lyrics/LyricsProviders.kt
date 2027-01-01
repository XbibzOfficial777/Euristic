package com.app.euristic.lyrics

import android.content.Context
import com.app.euristic.BuildConfig
import com.app.euristic.data.Song
import com.app.euristic.japanese.JapaneseLyrics
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * Pure next-song lyrics prefetch planning (audit #18). Unit-tested.
 *
 * The next song is only knowable when playback order is deterministic:
 * shuffle picks an unknown successor (prefetching queueIndex+1 would
 * usually warm the wrong song and burn data), repeat-one replays the
 * current song (its lyrics are already loading), repeat-all wraps to
 * the first queue song. Prefetch also respects data saver and offline,
 * and never repeats for the same current->next pair.
 *
 * Repeat values mirror Media3 Player.REPEAT_MODE_* (OFF=0, ONE=1,
 * ALL=2) so this layer needs no Media3 dependency.
 */
object LyricsPrefetchPolicy {
    const val REPEAT_OFF = 0
    const val REPEAT_ONE = 1
    const val REPEAT_ALL = 2

    /** Delay before prefetching so it never competes with the current
     *  song's stream resolve / lyrics fetch. */
    const val PREFETCH_DELAY_MS = 3_000L

    fun nextSong(
        queue: List<Song>,
        queueIndex: Int,
        repeatMode: Int,
        shuffle: Boolean,
    ): Song? {
        if (queue.isEmpty() || queueIndex !in queue.indices) return null
        if (shuffle || repeatMode == REPEAT_ONE) return null
        queue.getOrNull(queueIndex + 1)?.let { return it }
        return if (repeatMode == REPEAT_ALL && queue.size > 1) queue.first() else null
    }

    /** Dedupe key for one current->next pairing. */
    fun key(currentId: String, nextId: String): String = "$currentId>$nextId"

    fun shouldPrefetch(
        currentId: String?,
        next: Song?,
        dataSaverActive: Boolean,
        online: Boolean,
        lastPrefetchedKey: String,
    ): Boolean {
        if (currentId.isNullOrBlank() || next == null) return false
        if (next.id == currentId) return false
        if (dataSaverActive || !online) return false
        return key(currentId, next.id) != lastPrefetchedKey
    }
}

/**
 * Tiered lyrics chain: word-timed -> line-synced -> plain.
 * Providers are queried sequentially with short timeouts and the search stops
 * at the first word-timed hit, which keeps data use small. Results are cached
 * on disk per song. Attribution required by each provider is carried through.
 */
class LyricsRepository(context: Context) {
    private val cacheDir = File(context.cacheDir, "lyrics").apply { mkdirs() }

    // Disk reads/writes never run on the caller's thread: cached() serves
    // memory only and warms it from disk in the background, fetch() does its
    // disk work on IO. Negative results are remembered for a TTL so a song
    // with no lyrics does not re-hit every provider on every play.
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val memory = ConcurrentHashMap<String, LyricsResult>()
    private val negativeUntil = ConcurrentHashMap<String, Long>()
    private val warming = ConcurrentHashMap.newKeySet<String>()

    /** Set from settings by the UI layer; shortens provider timeouts. */
    @Volatile var dataSaverActive: Boolean = false

    /** Set from settings; enables the Japanese furigana/romaji hook. */
    @Volatile var japaneseEnabled: Boolean = false

    private fun cacheFile(song: Song): File = File(cacheDir, cacheKey(song) + ".json")

    companion object {
        /** How long a "no lyrics anywhere" answer is trusted. */
        const val NEGATIVE_TTL_MS = 60L * 60 * 1000

        fun negativeFresh(storedAtMs: Long, nowMs: Long, ttlMs: Long = NEGATIVE_TTL_MS): Boolean =
            storedAtMs > 0 && nowMs - storedAtMs in 0 until ttlMs

        /**
         * Cache identity includes title/artist/duration, not just the id:
         * the same video id re-uploaded or a local file reusing an id must
         * not inherit another recording's lyrics.
         */
        val providerNames = listOf("Unison", "lrc.red", "Better Lyrics", "Paxsenix", "LyricsPlus", "SimpMusic", "LRCLib")

        /** Attribution shown in Licenses / Now Playing for each provider. */
        val providerAttribution: Map<String, String> = mapOf(
            "Unison" to "https://unison.betterlyrics.org",
            "lrc.red" to "https://lrc.red",
            "Better Lyrics" to "https://betterlyrics.org",
            "Paxsenix" to "https://lyrics.paxsenix.org",
            "LyricsPlus" to "https://github.com/ibratabian17/LyricsPlus",
            "SimpMusic" to "https://simpmusic.org",
            "LRCLib" to "https://lrclib.net",
        )

        fun cacheKey(song: Song): String {
            val identity = listOf(
                song.id.trim().lowercase(),
                song.title.trim().lowercase(),
                song.artist.trim().lowercase(),
                (song.durationMs / 1000).toString(),
            ).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(identity.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    /**
     * Instant, IO-free lookup for UI/lockscreen callers: memory hit or null.
     * A miss warms memory from disk in the background so the next call hits.
     */
    fun cached(song: Song): LyricsResult? {
        val key = cacheKey(song)
        memory[key]?.let { return it }
        if (warming.add(key)) {
            ioScope.launch {
                try {
                    readDisk(song)?.let { memory[key] = it }
                } finally {
                    warming.remove(key)
                }
            }
        }
        return null
    }

    private suspend fun cachedFromDisk(song: Song): LyricsResult? {
        val key = cacheKey(song)
        memory[key]?.let { return it }
        val result = withContext(Dispatchers.IO) { readDisk(song) }
        if (result != null) memory[key] = result
        return result
    }

    private fun readDisk(song: Song): LyricsResult? = runCatching {
        val file = cacheFile(song)
        if (!file.exists()) return null
        val root = JSONObject(file.readText())
        if (root.optBoolean("negative")) {
            val at = root.optLong("at")
            if (negativeFresh(at, System.currentTimeMillis())) {
                negativeUntil[cacheKey(song)] = at + NEGATIVE_TTL_MS
            } else {
                file.delete() // stale negative marker: providers get a retry
            }
            return null
        }
        val linesArray = root.optJSONArray("lines") ?: return null
        val lines = (0 until linesArray.length()).mapNotNull { i ->
            val o = linesArray.optJSONObject(i) ?: return@mapNotNull null
            val wordsArray = o.optJSONArray("words") ?: JSONArray()
            val words = (0 until wordsArray.length()).mapNotNull { j ->
                val w = wordsArray.optJSONObject(j) ?: return@mapNotNull null
                LyricWord(
                    w.optString("t"), w.optLong("s"), w.optLong("e"),
                    isBackground = w.optBoolean("bg"),
                )
            }
            LyricLine(
                o.optLong("s"), o.optLong("e"), o.optString("t"), words,
                translation = o.optString("tr"),
                romanization = o.optString("ro"),
                backgroundText = o.optString("bg"),
                agent = o.optString("ag"),
                chords = o.optJSONArray("ch")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).ifBlank { null } }
                } ?: emptyList(),
            )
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

    private suspend fun store(song: Song, result: LyricsResult) {
        memory[cacheKey(song)] = result
        negativeUntil.remove(cacheKey(song))
        withContext(Dispatchers.IO) {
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
                                .put("tr", line.translation).put("ro", line.romanization)
                                .put("bg", line.backgroundText).put("ag", line.agent)
                                .put("ch", JSONArray(line.chords))
                                .put("words", JSONArray().also { w ->
                                    line.words.forEach { word ->
                                        w.put(
                                            JSONObject().put("t", word.text)
                                                .put("s", word.startMs).put("e", word.endMs)
                                                .put("bg", word.isBackground),
                                        )
                                    }
                                }),
                        )
                    }
                })
                writeAtomically(cacheFile(song), root.toString())
            }
        }
    }

    private suspend fun storeNegative(song: Song) {
        val now = System.currentTimeMillis()
        negativeUntil[cacheKey(song)] = now + NEGATIVE_TTL_MS
        withContext(Dispatchers.IO) {
            val _ = runCatching {
                writeAtomically(
                    cacheFile(song),
                    JSONObject().put("negative", true).put("at", now).toString(),
                )
            }
        }
    }

    /** tmp file in the same directory + rename: readers never see a torn file. */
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

    fun cacheSizeBytes(): Long = cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearCache() {
        memory.clear()
        negativeUntil.clear()
        ioScope.launch {
            cacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    /** Warm the cache for the next queue song; failures are silent by design. */
    suspend fun prefetch(song: Song) {
        val _ = runCatching { fetch(song) }
    }

    private fun providerCalls(song: Song): List<Pair<String, suspend () -> LyricsResult?>> =
        listOf(
            "Unison" to { unison(song) },
            "lrc.red" to { lrcRed(song) },
            "Better Lyrics" to { betterLyrics(song) },
            "Paxsenix" to { paxsenix(song) },
            "LyricsPlus" to { lyricsPlus(song) },
            "SimpMusic" to { simpMusic(song) },
            "LRCLib" to { lrcLib(song) },
        )

    /**
     * Every version the chain can find for [song], one per provider that
     * answered, best sync first. Powers the Versi tab: the count and the
     * chips are the real answers, never placeholders. [titleOverride] /
     * [artistOverride] implement "cari dengan kata lain".
     */
    suspend fun fetchAllVersions(
        song: Song,
        titleOverride: String = "",
        artistOverride: String = "",
    ): List<LyricsResult> {
        val query = song.copy(
            title = titleOverride.ifBlank { song.title },
            artist = artistOverride.ifBlank { song.artist },
        )
        val timeout = DataSaverPolicy.lyricsTimeoutMs(dataSaverActive)
        val results = coroutineScope {
            providerCalls(query).map { (_, call) ->
                async {
                    runCatching { withTimeoutOrNull(timeout) { call() } }.getOrNull()
                }
            }.awaitAll()
        }.filterNotNull().filter { it.lines.isNotEmpty() }
        return results.sortedWith(
            compareBy<LyricsResult> {
                when (it.sync) {
                    LyricsSync.WORD -> 0
                    LyricsSync.LINE -> 1
                    LyricsSync.PLAIN -> 2
                }
            }.thenByDescending { it.lines.size },
        ).map(::withJapaneseHook)
    }

    /** Persist a user-chosen version (Versi tab / written lyrics) as THE cache. */
    suspend fun saveVersion(song: Song, result: LyricsResult) = store(song, result)

    suspend fun fetch(song: Song, forceProvider: String? = null): LyricsResult? {
        // KVM fixture (debug builds only, same gate as MainActivity fixture
        // routing): deterministic word/line/plain lyrics, never cached and
        // never reachable in release, where fixture ids are just songs.
        if (BuildConfig.DEBUG) {
            LyricsFixture.resultForSongId(song.id)?.let { return it }
        }
        if (forceProvider == null) {
            cachedFromDisk(song)?.let { return it }
            val negativeExpiry = negativeUntil[cacheKey(song)] ?: 0L
            if (System.currentTimeMillis() < negativeExpiry) return null
        }
        var bestLine: LyricsResult? = null
        var bestPlain: LyricsResult? = null
        for ((name, provider) in providerCalls(song)) {
            if (forceProvider != null && name != forceProvider) continue
            val result = runCatching {
                withTimeoutOrNull(DataSaverPolicy.lyricsTimeoutMs(dataSaverActive)) { provider() }
            }.getOrNull() ?: continue
            when (result.sync) {
                LyricsSync.WORD -> {
                    store(song, result)
                    return withJapaneseHook(result)
                }
                LyricsSync.LINE -> if (bestLine == null) bestLine = result
                LyricsSync.PLAIN -> if (bestPlain == null) bestPlain = result
            }
            if (forceProvider != null) break
        }
        val chosen = bestLine ?: bestPlain
        if (chosen != null && forceProvider == null) store(song, chosen)
        if (chosen == null && forceProvider == null) storeNegative(song)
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
            "Unison · $submitter"
        } else {
            "Unison"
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
        if (isrc.isBlank()) isrc = deezerIsrc(song)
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
        return parsed.copy(attribution = "lrc.red", attributionUrl = "https://lrc.red")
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
        return parsed.copy(attribution = "Better Lyrics", attributionUrl = "https://betterlyrics.org")
    }

    /**
     * Deezer catalog search (public, no key) purely to resolve an ISRC,
     * which unlocks lrc.red word-timed TTML for songs whose YouTube
     * metadata carries none. Verified live 2027-01-01: Menari-nari ->
     * ISRC -> lrc.red Word TTML, first word 25.096s vs LRCLib line
     * 24.97s. Strict title/artist/duration match only.
     */
    private suspend fun deezerIsrc(song: Song): String {
        val query = enc("${song.artist} ${song.title}")
        val body = get("https://api.deezer.com/search?limit=5&q=$query") ?: return ""
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return ""
        var bestIsrc = ""
        var bestScore = -1
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val candidateIsrc = item.optString("isrc")
            if (candidateIsrc.isBlank()) continue
            val score = TrackMatch.score(
                ImportTrackLike(song.title, song.artist, song.durationMs),
                ImportTrackLike(
                    item.optString("title"),
                    item.optJSONObject("artist")?.optString("name").orEmpty(),
                    item.optLong("duration") * 1000,
                ),
            )
            if (score > bestScore) {
                bestScore = score
                bestIsrc = candidateIsrc
            }
        }
        return if (bestScore >= 70) bestIsrc else ""
    }

    /**
     * Paxsenix NetEase proxy: word-timed karaoke rows. Public routes
     * (lyrics.paxsenix.org/netease/search + /netease/lyrics?word=true);
     * a miss/403 is just a miss and the chain falls through. Strict
     * title/artist/duration match before fetching.
     */
    private suspend fun paxsenix(song: Song): LyricsResult? {
        val query = enc("${song.title} ${song.artist}")
        val searchBody = get("https://lyrics.paxsenix.org/netease/search?q=$query") ?: return null
        val songs = runCatching {
            JSONObject(searchBody).optJSONObject("result")?.optJSONArray("songs")
        }.getOrNull() ?: return null
        var bestId = 0L
        var bestScore = -1
        for (i in 0 until songs.length()) {
            val item = songs.optJSONObject(i) ?: continue
            val artists = item.optJSONArray("artists")?.let { arr ->
                (0 until arr.length()).joinToString(" ") {
                    arr.optJSONObject(it)?.optString("name").orEmpty()
                }
            }.orEmpty()
            val score = TrackMatch.score(
                ImportTrackLike(song.title, song.artist, song.durationMs),
                ImportTrackLike(item.optString("name"), artists, item.optLong("duration")),
            )
            if (score > bestScore) {
                bestScore = score
                bestId = item.optLong("id")
            }
        }
        if (bestId == 0L || bestScore < 70) return null
        val body = get("https://lyrics.paxsenix.org/netease/lyrics?id=$bestId&word=true")
            ?: return null
        return PaxsenixParser.parse(body)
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
            attribution = "LyricsPlus", attributionUrl = "https://github.com/ibratabian17/LyricsPlus",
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
        return parsed.copy(attribution = "SimpMusic", attributionUrl = "https://simpmusic.org")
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
        return parsed.copy(attribution = "LRCLib", attributionUrl = "https://lrclib.net")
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

/** Pure parser for Paxsenix NetEase word rows; unit-tested. */
object PaxsenixParser {
    fun parse(body: String): LyricsResult? {
        val rows = runCatching { JSONArray(body) }.getOrNull() ?: return null
        val lines = mutableListOf<LyricLine>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optBoolean("background")) continue
            val start = row.optLong("timestamp")
            val wordsArray = row.optJSONArray("text") ?: continue
            val rawWords = mutableListOf<LyricWord>()
            for (j in 0 until wordsArray.length()) {
                val w = wordsArray.optJSONObject(j) ?: continue
                val text = w.optString("text")
                if (text.isBlank()) continue
                rawWords += LyricWord(text.trim(), w.optLong("timestamp", start), 0L)
            }
            if (rawWords.isEmpty()) continue
            val words = rawWords.mapIndexed { index, word ->
                val next = rawWords.getOrNull(index + 1)?.startMs
                word.copy(endMs = if (next != null && next > word.startMs) next else word.startMs + 400)
            }
            lines += LyricLine(
                start,
                words.maxOf { it.endMs },
                words.joinToString(" ") { it.text },
                words,
            )
        }
        if (lines.isEmpty()) return null
        val ordered = lines.sortedBy { it.startMs }
        val sorted = ordered.mapIndexed { index, line ->
            val next = ordered.getOrNull(index + 1)?.startMs
            if (next != null && next > line.startMs) line.copy(endMs = next) else line
        }
        val sync = if (sorted.any { it.words.size > 1 }) LyricsSync.WORD else LyricsSync.LINE
        return LyricsResult(
            sorted, sync, "Paxsenix",
            attribution = "Paxsenix", attributionUrl = "https://lyrics.paxsenix.org",
        )
    }
}
