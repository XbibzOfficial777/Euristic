package com.app.euristic.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Rich Beranda feed: real data only, assembled in stages so startup is
 * never blocked.
 *
 * Stage 0 (instant, local): Selera kamu / Belum selesai / Milik kamu are
 * derived in the UI from library flows; they need nothing from here.
 * Stage 1: InnerTube `FEmusic_home` shelves (personalised when signed in).
 * Stage 2 (seeded by the user's own top artists/songs): daily Kenalan
 * baru radio, listener playlists, new releases, covers/remixes, artist
 * stations, albums and similar artists via existing search/browse/radio.
 *
 * The remote result is cached to disk (6 h TTL, Kenalan baru keyed by
 * calendar date) so a cold start renders the last feed immediately and
 * refreshes behind it; offline falls back to that cache, then to the
 * local-only sections. Nothing here fabricates songs or counts.
 */

/** One tappable browse card (album / artist / playlist / station). */
data class HomeEntry(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String = "",
    val kind: BrowseEntry.Kind = BrowseEntry.Kind.ALBUM,
    /** Station cards only: song whose radio queue the station plays. */
    val seedSongId: String = "",
) {
    fun toBrowseEntry(): BrowseEntry = BrowseEntry(id, title, subtitle, artworkUrl, kind)

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("subtitle", subtitle)
        .put("artworkUrl", artworkUrl).put("kind", kind.name)
        .put("seedSongId", seedSongId)

    companion object {
        fun fromJson(o: JSONObject): HomeEntry? {
            val id = o.optString("id")
            if (id.isBlank()) return null
            return HomeEntry(
                id = id,
                title = o.optString("title"),
                subtitle = o.optString("subtitle"),
                artworkUrl = o.optString("artworkUrl"),
                kind = runCatching { BrowseEntry.Kind.valueOf(o.optString("kind")) }
                    .getOrDefault(BrowseEntry.Kind.ALBUM),
                seedSongId = o.optString("seedSongId"),
            )
        }

        fun fromBrowseEntry(entry: BrowseEntry): HomeEntry =
            HomeEntry(entry.id, entry.title, entry.subtitle, entry.artworkUrl, entry.kind)
    }
}

data class HomeFeedState(
    /** True while any remote stage is still running. */
    val loading: Boolean = false,
    /** Kenalan baru: daily-seeded radio, unknown to the user. */
    val kenalan: List<Song> = emptyList(),
    /** Racikan pendengar: other listeners' playlists. */
    val racikan: List<HomeEntry> = emptyList(),
    /** Rilis baru untuk kamu: newest releases of listened artists. */
    val rilis: List<HomeEntry> = emptyList(),
    /** Cover dan remix of a favourite song. */
    val cover: List<Song> = emptyList(),
    /** Dengarkan bersama: artist radio stations. */
    val stations: List<HomeEntry> = emptyList(),
    /** Album untuk kamu. */
    val albums: List<HomeEntry> = emptyList(),
    /** Mirip dengan [similarArtist]. */
    val similarArtist: String = "",
    val similar: List<HomeEntry> = emptyList(),
    /** Remaining YouTube Music home shelves, titles as served. */
    val youtubeSections: List<BrowseSection> = emptyList(),
    val offline: Boolean = false,
    /** Remote load finished (success, cache or honest failure). */
    val settled: Boolean = false,
    val fromCache: Boolean = false,
    val loadedAtMs: Long = 0L,
    /** Calendar date (ISO) the Kenalan baru pick belongs to. */
    val kenalanDate: String = "",
) {
    val hasRemoteContent: Boolean
        get() = kenalan.isNotEmpty() || racikan.isNotEmpty() ||
            rilis.isNotEmpty() || cover.isNotEmpty() || stations.isNotEmpty() ||
            albums.isNotEmpty() || similar.isNotEmpty() ||
            youtubeSections.isNotEmpty()
}

/** Snapshot of local inputs the remote stages seed from. */
data class HomeLocalInputs(
    val history: List<HistoryEntry> = emptyList(),
    val favorites: List<Song> = emptyList(),
    val downloads: List<Song> = emptyList(),
    val local: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
)

/** Pure selection logic for Beranda; unit-tested, no Android/network. */
object HomeFeedLogic {

    /** Artists ranked by total plays (history) then favourites. */
    fun topArtists(inputs: HomeLocalInputs, limit: Int = 5): List<String> {
        val score = linkedMapOf<String, Int>()
        inputs.history.forEach { entry ->
            val artist = entry.song.artist.trim()
            if (artist.isNotBlank()) {
                score[artist] = (score[artist] ?: 0) + entry.playCount.coerceAtLeast(1) * 2
            }
        }
        inputs.favorites.forEach { song ->
            val artist = song.artist.trim()
            if (artist.isNotBlank()) score[artist] = (score[artist] ?: 0) + 3
        }
        return score.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /** Most-played song per artist, for station/radio seeds. */
    fun topSongOf(inputs: HomeLocalInputs, artist: String): Song? =
        inputs.history.filter { it.song.artist.equals(artist, ignoreCase = true) }
            .maxByOrNull { it.playCount }?.song
            ?: inputs.favorites.firstOrNull { it.artist.equals(artist, ignoreCase = true) }

    data class TastePools(
        val familiar: List<Song>,
        val mixed: List<Song>,
        val fresh: List<Song>,
    )

    /**
     * Selera kamu pools from real listening: Akrab = favourites + repeat
     * plays, Baru = on-device/downloaded songs never played (+ remote
     * discoveries once loaded), Campur = the two interleaved. Counts in
     * the UI are these lists' real sizes, capped for display sanity.
     */
    fun tastePools(inputs: HomeLocalInputs, discoveries: List<Song> = emptyList()): TastePools {
        val playedIds = inputs.history.map { it.song.id }.toSet()
        val familiar = (inputs.favorites +
            inputs.history.filter { it.playCount >= 2 }.map { it.song } +
            inputs.history.take(10).map { it.song })
            .distinctBy { it.id }.take(30)
        val fresh = (inputs.local + inputs.downloads + discoveries)
            .filter { it.id !in playedIds }
            .distinctBy { it.id }.take(30)
        val mixed = interleave(familiar, fresh).take(30)
        return TastePools(familiar, mixed, fresh)
    }

    fun interleave(a: List<Song>, b: List<Song>): List<Song> {
        val out = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        var i = 0
        while (i < a.size || i < b.size) {
            a.getOrNull(i)?.let { if (seen.add(it.id)) out += it }
            b.getOrNull(i)?.let { if (seen.add(it.id)) out += it }
            i++
        }
        return out
    }

    /**
     * Daily seed: same calendar date + same seed pool always picks the
     * same seed song, so Kenalan baru is stable within a day and rotates
     * the next. Hash is FNV-1a over the ISO date and pool ids.
     */
    fun dailySeedIndex(date: LocalDate, poolSize: Int, poolKey: String = ""): Int {
        if (poolSize <= 0) return -1
        var hash = 0x811c9dc5.toInt()
        val text = date.toString() + "|" + poolKey
        for (ch in text) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return (hash and Int.MAX_VALUE) % poolSize
    }

    /** Songs the user does not know yet: new id, preferably new artist. */
    fun unknownSongs(
        candidates: List<Song>,
        inputs: HomeLocalInputs,
        limit: Int = 12,
    ): List<Song> {
        val knownIds = (inputs.history.map { it.song.id } +
            inputs.favorites.map { it.id } + inputs.local.map { it.id }).toSet()
        val knownArtists = (inputs.history.map { it.song.artist.lowercase() } +
            inputs.favorites.map { it.artist.lowercase() }).toSet()
        val fresh = candidates.filter { it.id !in knownIds && it.id.isNotBlank() }
            .distinctBy { it.id }
        val newArtists = fresh.filter { it.artist.lowercase() !in knownArtists }
        val rest = fresh.filter { it.artist.lowercase() in knownArtists }
        return (newArtists + rest).take(limit)
    }

    private val coverWords = listOf(
        "cover", "remix", "acoustic", "akustik", "live version",
        "versi akustik", "sped up", "slowed", "lofi", "lo-fi",
    )

    /** Keep real alternate versions; never the original recording. */
    fun coverRemixSongs(
        candidates: List<Song>,
        original: Song?,
        limit: Int = 12,
    ): List<Song> {
        val pool = candidates.filter { it.id.isNotBlank() && it.id != original?.id }
            .distinctBy { it.id }
        val marked = pool.filter { song ->
            val title = song.title.lowercase()
            coverWords.any { title.contains(it) }
        }
        return (marked.ifEmpty { pool }).take(limit)
    }

    /** Year mentioned in a browse subtitle ("Album • 2026"), else 0. */
    fun subtitleYear(subtitle: String): Int =
        Regex("""(19|20)\d{2}""").find(subtitle)?.value?.toIntOrNull() ?: 0

    /**
     * Split an artist's discography entries into Rilis baru (this/last
     * year, newest first) and Album untuk kamu (the rest). When years
     * are absent the server order is kept and split by position, so
     * neither section invents a release date.
     */
    fun splitReleases(
        entries: List<HomeEntry>,
        currentYear: Int,
    ): Pair<List<HomeEntry>, List<HomeEntry>> {
        val distinct = entries.distinctBy { it.id }
        val recent = distinct.filter { subtitleYear(it.subtitle) >= currentYear - 1 }
            .sortedByDescending { subtitleYear(it.subtitle) }
        if (recent.isNotEmpty()) {
            val recentIds = recent.map { it.id }.toSet()
            return recent.take(10) to distinct.filter { it.id !in recentIds }.take(10)
        }
        return distinct.take(6) to distinct.drop(6).take(10)
    }

    enum class ShelfKind { COVER, RELEASE, PLAYLIST, OTHER }

    /**
     * Known YouTube Music home-shelf titles, keyed so the UI can show
     * them in the app language. The server is asked for the app locale
     * (InnerTube hl) but still serves English shelf titles on some
     * accounts/regions and the 6 h disk cache can hold titles fetched
     * under another language, so Beranda localizes the titles it
     * recognizes instead of leaking "Song mixes" / "Trending songs
     * for you" / "Listen together" into an Indonesian UI (verdict
     * 2026-12-28). Unknown titles (a creator-named shelf) pass through
     * verbatim: [shelfTitle] returns null for them.
     */
    enum class ShelfTitleKey {
        SONG_MIXES, TRENDING, LISTEN_TOGETHER, QUICK_PICKS,
        NEW_RELEASES, COVERS_REMIXES, MUSIC_VIDEOS, NEW_MUSIC_VIDEOS,
        ALBUMS, PLAYLISTS, COMMUNITY, MIXED_FOR_YOU, YOUR_MIXES,
        DISCOVER, TOP_SONGS, CHARTS, KEEP_LISTENING, LISTEN_AGAIN,
        FORGOTTEN_FAVORITES, RECENTLY_PLAYED, FROM_LIBRARY,
        MOOD_GENRES, RECOMMENDED, SIMILAR_TO, BECAUSE_YOU_LISTENED,
        MORE_FROM,
    }

    /** [arg] carries the artist/song name for the pattern titles. */
    data class ShelfTitle(val key: ShelfTitleKey, val arg: String = "")

    // Served spellings per key: English (the leak), Indonesian and
    // Chinese (so switching the app language re-localizes cached
    // shelves too). Compared after trim/lowercase/space-collapse.
    private val shelfTitleSpellings: Map<ShelfTitleKey, List<String>> = mapOf(
        ShelfTitleKey.SONG_MIXES to listOf(
            "song mixes", "mix lagu", "歌曲混音", "歌曲混音精选",
        ),
        ShelfTitleKey.TRENDING to listOf(
            "trending songs for you", "trending", "trending songs",
            "lagu trending untuk kamu", "lagu yang sedang tren",
            "sedang tren", "为你推荐的热门歌曲", "热门歌曲推荐",
        ),
        ShelfTitleKey.LISTEN_TOGETHER to listOf(
            "listen together", "dengarkan bersama", "一起听",
        ),
        ShelfTitleKey.QUICK_PICKS to listOf(
            "quick picks", "pilihan cepat", "快速精选",
        ),
        ShelfTitleKey.NEW_RELEASES to listOf(
            "new releases", "new releases for you", "new music",
            "rilis baru", "rilis baru untuk kamu", "baru keluar",
            "新发行", "为你推荐的新发行", "新歌",
        ),
        ShelfTitleKey.COVERS_REMIXES to listOf(
            "covers and remixes", "cover and remix", "covers & remixes",
            "cover dan remix", "翻唱与混音", "翻唱和混音",
        ),
        ShelfTitleKey.MUSIC_VIDEOS to listOf(
            "music videos for you", "recommended music videos",
            "music videos", "video musik untuk kamu", "video musik",
            "为你推荐的音乐视频", "音乐视频",
        ),
        ShelfTitleKey.NEW_MUSIC_VIDEOS to listOf(
            "new music videos", "video musik baru", "新音乐视频",
        ),
        ShelfTitleKey.ALBUMS to listOf(
            "albums for you", "recommended albums", "album untuk kamu",
            "为你推荐的专辑",
        ),
        ShelfTitleKey.PLAYLISTS to listOf(
            "playlists for you", "recommended playlists",
            "playlist untuk kamu", "为你推荐的歌单",
        ),
        ShelfTitleKey.COMMUNITY to listOf(
            "from the community", "community playlists",
            "dari komunitas", "来自社区",
        ),
        ShelfTitleKey.MIXED_FOR_YOU to listOf(
            "mixed for you", "racikan untuk kamu", "为你精选混音",
        ),
        ShelfTitleKey.YOUR_MIXES to listOf(
            "your mixes", "mix kamu", "你的混音精选", "你的混音",
        ),
        ShelfTitleKey.DISCOVER to listOf(
            "discover", "daily discover", "temukan yang baru",
            "penemuan harian", "发现新歌", "每日发现",
        ),
        ShelfTitleKey.TOP_SONGS to listOf(
            "top songs", "lagu teratas", "热门歌曲",
        ),
        ShelfTitleKey.CHARTS to listOf(
            "charts", "top charts", "tangga lagu", "排行榜",
        ),
        ShelfTitleKey.KEEP_LISTENING to listOf(
            "keep listening", "lanjut dengarkan", "继续收听",
        ),
        ShelfTitleKey.LISTEN_AGAIN to listOf(
            "listen again", "dengarkan lagi", "再听一次",
        ),
        ShelfTitleKey.FORGOTTEN_FAVORITES to listOf(
            "forgotten favorites", "forgotten favourites",
            "favorit yang terlupakan", "被遗忘的收藏",
        ),
        ShelfTitleKey.RECENTLY_PLAYED to listOf(
            "recently played", "terakhir diputar", "baru diputar",
            "最近播放",
        ),
        ShelfTitleKey.FROM_LIBRARY to listOf(
            "from your library", "dari pustakamu", "dari pustaka kamu",
            "来自你的音乐库",
        ),
        ShelfTitleKey.MOOD_GENRES to listOf(
            "mood & genres", "moods & genres", "suasana & genre",
            "suasana dan genre", "心情与风格",
        ),
        ShelfTitleKey.RECOMMENDED to listOf(
            "recommended for you", "recommendations for you",
            "rekomendasi untuk kamu", "为你推荐",
        ),
    )

    private val shelfTitleBySpelling: Map<String, ShelfTitleKey> =
        shelfTitleSpellings.entries
            .flatMap { (key, spellings) -> spellings.map { it to key } }
            .toMap()

    // Pattern titles keep the served artist/song name as the argument.
    private val shelfTitlePrefixes: List<Pair<String, ShelfTitleKey>> = listOf(
        "similar to " to ShelfTitleKey.SIMILAR_TO,
        "mirip dengan " to ShelfTitleKey.SIMILAR_TO,
        "because you listened to " to ShelfTitleKey.BECAUSE_YOU_LISTENED,
        "because you listen to " to ShelfTitleKey.BECAUSE_YOU_LISTENED,
        "karena kamu mendengar " to ShelfTitleKey.BECAUSE_YOU_LISTENED,
        "karena kamu mendengarkan " to ShelfTitleKey.BECAUSE_YOU_LISTENED,
        "因为你听过" to ShelfTitleKey.BECAUSE_YOU_LISTENED,
        "more from " to ShelfTitleKey.MORE_FROM,
        "lainnya dari " to ShelfTitleKey.MORE_FROM,
    )

    /** Recognized shelf title -> localization key, else null. */
    fun shelfTitle(servedTitle: String): ShelfTitle? {
        val normalized = servedTitle.trim().lowercase()
            .replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return null
        shelfTitleBySpelling[normalized]?.let { return ShelfTitle(it) }
        for ((prefix, key) in shelfTitlePrefixes) {
            if (normalized.startsWith(prefix)) {
                // Argument from the ORIGINAL title so the artist name
                // keeps its casing; prefix length matches because
                // lowercasing is length-preserving for these scripts.
                val arg = servedTitle.trim().drop(prefix.length).trim()
                if (arg.isNotBlank()) return ShelfTitle(key, arg)
            }
        }
        return null
    }

    /** Classify a YouTube Music home shelf by its served title. */
    fun classifyShelf(title: String): ShelfKind {
        val t = title.lowercase()
        return when {
            listOf("cover", "remix", "翻唱", "混音").any { t.contains(it) } ->
                ShelfKind.COVER
            listOf(
                "new release", "rilis baru", "baru keluar", "new music",
                "新发行", "新歌",
            ).any { t.contains(it) } -> ShelfKind.RELEASE
            listOf("playlist", "歌单").any { t.contains(it) } ->
                ShelfKind.PLAYLIST
            else -> ShelfKind.OTHER
        }
    }

    /**
     * Belum selesai candidate: the current queue song when it is
     * genuinely mid-play, else the most recent history song. Returns
     * (song, isMidPlay). A finished/near-finished song is not resumed.
     */
    fun resumeCandidate(
        current: Song?,
        positionMs: Long,
        durationMs: Long,
        history: List<HistoryEntry>,
    ): Pair<Song, Boolean>? {
        if (current != null && positionMs > 10_000) {
            val knownDuration = when {
                durationMs > 0 -> durationMs
                current.durationMs > 0 -> current.durationMs
                else -> 0L
            }
            if (knownDuration == 0L || positionMs < knownDuration - 15_000) {
                return current to true
            }
        }
        return history.firstOrNull()?.let { it.song to false }
    }

    /**
     * Human queue-source label, or "" for internal codes that must not
     * leak into the UI (listen_together, fixture ids, …).
     */
    fun humanQueueSource(queueSource: String): String {
        val source = queueSource.trim()
        if (source.isBlank() || source.contains('_') || source.contains("fixture")) {
            return ""
        }
        return source
    }

    /**
     * Downsample a YouTube thumbnail URL (=w544-h544 / =s544) to the
     * size actually drawn, saving bandwidth and decode memory. Other
     * URLs pass through unchanged; Coil still caps the decode size.
     */
    fun resizedArtworkUrl(url: String, px: Int): String {
        if (url.isBlank() || px <= 0) return url
        val sized = url.replace(Regex("""=w\d+-h\d+"""), "=w$px-h$px")
        return sized.replace(Regex("""=s\d+(?=$|[-?&#])"""), "=s$px")
    }
}

/**
 * Staged remote loader + disk cache. [load] emits through [onState]:
 * cache first (instant), then stage 1, then the full stage 2 result.
 * Every remote call is individually guarded; one failing section never
 * blanks the others.
 */
class HomeFeedRepository(
    context: Context,
    private val innerTube: InnerTube,
) {
    private val cacheFile = File(context.cacheDir, "home_feed.json")

    suspend fun load(
        inputs: HomeLocalInputs,
        online: Boolean,
        force: Boolean = false,
        today: LocalDate = LocalDate.now(),
        onState: (HomeFeedState) -> Unit,
    ) {
        val cached = withContext(Dispatchers.IO) { readCache() }
        val cacheFresh = !force && cached != null &&
            System.currentTimeMillis() - cached.loadedAtMs < CACHE_TTL_MS &&
            cached.kenalanDate == today.toString()
        if (cached != null) {
            onState(cached.copy(loading = online && !cacheFresh, fromCache = true))
            if (cacheFresh || !online) {
                onState(
                    cached.copy(
                        loading = false, settled = true,
                        offline = !online, fromCache = true,
                    ),
                )
                return
            }
        } else if (!online) {
            onState(HomeFeedState(loading = false, offline = true, settled = true))
            return
        } else {
            onState(HomeFeedState(loading = true))
        }

        var state = (cached ?: HomeFeedState()).copy(
            loading = true, offline = false, fromCache = cached != null,
        )
        // Stage 1: YouTube Music home shelves.
        val shelves = runCatching { innerTube.home() }.getOrDefault(emptyList())
        if (shelves.isNotEmpty()) {
            val coverShelf = shelves.firstOrNull {
                HomeFeedLogic.classifyShelf(it.title) == HomeFeedLogic.ShelfKind.COVER
            }
            state = state.copy(
                youtubeSections = shelves
                    .filter { HomeFeedLogic.classifyShelf(it.title) == HomeFeedLogic.ShelfKind.OTHER }
                    .take(4)
                    .map { BrowseSection(it.title, it.songs.take(12), it.browseId) },
                cover = if (state.cover.isEmpty()) {
                    coverShelf?.songs.orEmpty().take(12)
                } else {
                    state.cover
                },
            )
            onState(state)
        }

        // Stage 2: seeded by the user's own listening. With no history
        // yet, seed from the home shelves so Kenalan/Cover/Stasiun are
        // still real, and skip the personal-only sections.
        val topArtists = HomeFeedLogic.topArtists(inputs)
        val shelfSongs = shelves.flatMap { it.songs }
        val seedPool = (inputs.history.take(20).map { it.song } +
            inputs.favorites.take(10)).distinctBy { it.id }
            .ifEmpty { shelfSongs.take(20) }
        val seedIndex = HomeFeedLogic.dailySeedIndex(
            today, seedPool.size, seedPool.joinToString(",") { it.id },
        )
        val dailySeed = seedPool.getOrNull(seedIndex)
        val leadArtist = topArtists.firstOrNull()
        val coverSeed = inputs.history.maxByOrNull { it.playCount }?.song
            ?: inputs.favorites.firstOrNull() ?: shelfSongs.firstOrNull()
        val ownPlaylistIds = inputs.playlists.map { it.sourcePlaylistId }
            .filter { it.isNotBlank() }.toSet()
        val ownPlaylistNames = inputs.playlists.map { it.name.lowercase() }.toSet()

        supervisorScope {
            val kenalanJob = async {
                if (dailySeed == null || dailySeed.isLocal) {
                    HomeFeedLogic.unknownSongs(shelfSongs, inputs)
                } else {
                    val radio = runCatching { innerTube.radio(dailySeed.id).items }
                        .getOrDefault(emptyList())
                    HomeFeedLogic.unknownSongs(radio, inputs)
                        .ifEmpty { HomeFeedLogic.unknownSongs(shelfSongs, inputs) }
                }
            }
            val racikanJob = async {
                if (leadArtist == null) {
                    emptyList()
                } else {
                    runCatching {
                        innerTube.searchEntries(leadArtist, InnerTube.SearchFilter.PLAYLISTS)
                    }.getOrDefault(emptyList())
                        .map { HomeEntry.fromBrowseEntry(it) }
                        .filter {
                            it.id !in ownPlaylistIds &&
                                it.title.lowercase() !in ownPlaylistNames
                        }
                        .distinctBy { it.id }.take(10)
                }
            }
            val discographyJob = async {
                if (leadArtist == null) {
                    emptyList()
                } else {
                    runCatching {
                        innerTube.searchEntries(leadArtist, InnerTube.SearchFilter.ALBUMS)
                    }.getOrDefault(emptyList())
                        .map { HomeEntry.fromBrowseEntry(it) }
                }
            }
            val coverJob = async {
                if (coverSeed == null) {
                    emptyList()
                } else {
                    val results = runCatching {
                        innerTube.search("${coverSeed.title} ${coverSeed.artist} cover remix")
                    }.getOrDefault(emptyList())
                    HomeFeedLogic.coverRemixSongs(results, coverSeed)
                }
            }
            val similarJob = async {
                if (leadArtist == null) {
                    emptyList()
                } else {
                    runCatching {
                        innerTube.searchEntries(leadArtist, InnerTube.SearchFilter.ARTISTS)
                    }.getOrDefault(emptyList())
                        .map { HomeEntry.fromBrowseEntry(it) }
                        .filter { !it.title.equals(leadArtist, ignoreCase = true) }
                        .distinctBy { it.id }.take(10)
                }
            }
            // Progressive per-section emit (2026-12-30): each section
            // appears the moment its fetch lands instead of waiting
            // for the slowest one behind skeleton rows.
            val emitLock = Any()
            fun emitSection(update: (HomeFeedState) -> HomeFeedState) {
                synchronized(emitLock) {
                    state = update(state)
                    onState(state)
                }
            }
            launch {
                val kenalan = kenalanJob.await()
                if (kenalan.isNotEmpty()) {
                    emitSection { it.copy(kenalan = kenalan) }
                }
            }
            launch {
                val racikan = racikanJob.await()
                if (racikan.isNotEmpty()) {
                    emitSection { it.copy(racikan = racikan) }
                }
            }
            launch {
                val cover = coverJob.await()
                if (cover.isNotEmpty()) {
                    emitSection { it.copy(cover = cover) }
                }
            }
            launch {
                val similar = similarJob.await()
                if (similar.isNotEmpty()) {
                    emitSection {
                        it.copy(
                            similar = similar,
                            similarArtist = leadArtist.orEmpty(),
                        )
                    }
                }
            }
            val kenalan = kenalanJob.await()
            val racikan = racikanJob.await()
            val discography = discographyJob.await()
            val cover = coverJob.await()
            val similar = similarJob.await()

            val (rilis, albums) = HomeFeedLogic.splitReleases(discography, today.year)
            val stationArtists = topArtists.take(3).ifEmpty {
                shelfSongs.map { it.artist }.filter { it.isNotBlank() }
                    .distinct().take(3)
            }
            val stations = stationArtists.mapNotNull { artist ->
                val seed = HomeFeedLogic.topSongOf(inputs, artist)
                    ?: shelfSongs.firstOrNull { it.artist == artist }
                    ?: return@mapNotNull null
                if (seed.isLocal) return@mapNotNull null
                HomeEntry(
                    id = "station:${seed.id}",
                    title = artist,
                    subtitle = seed.title,
                    artworkUrl = seed.artworkUrl,
                    kind = BrowseEntry.Kind.PLAYLIST,
                    seedSongId = seed.id,
                )
            }
            state = state.copy(
                loading = false,
                settled = true,
                fromCache = false,
                loadedAtMs = System.currentTimeMillis(),
                kenalanDate = today.toString(),
                kenalan = kenalan.ifEmpty { state.kenalan },
                racikan = racikan.ifEmpty { state.racikan },
                rilis = rilis.ifEmpty { state.rilis },
                cover = cover.ifEmpty { state.cover },
                stations = stations.ifEmpty { state.stations },
                albums = albums.ifEmpty { state.albums },
                similarArtist = if (similar.isNotEmpty()) {
                    leadArtist.orEmpty()
                } else {
                    state.similarArtist
                },
                similar = similar.ifEmpty { state.similar },
            )
        }
        if (state.hasRemoteContent) withContext(Dispatchers.IO) { writeCache(state) }
        onState(state)
    }

    // ---- disk cache (songs/entries only; never cookies or stream URLs) ----

    private fun readCache(): HomeFeedState? = runCatching {
        if (!cacheFile.exists()) return null
        val root = JSONObject(cacheFile.readText())
        fun songs(key: String): List<Song> {
            val arr = root.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length())
                .mapNotNull { arr.optJSONObject(it)?.let(Song::fromJson) }
        }
        fun entries(key: String): List<HomeEntry> {
            val arr = root.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length())
                .mapNotNull { arr.optJSONObject(it)?.let(HomeEntry::fromJson) }
        }
        val sectionsArr = root.optJSONArray("youtube") ?: JSONArray()
        val sections = (0 until sectionsArr.length()).mapNotNull { i ->
            val o = sectionsArr.optJSONObject(i) ?: return@mapNotNull null
            val arr = o.optJSONArray("songs") ?: JSONArray()
            BrowseSection(
                o.optString("title"),
                (0 until arr.length())
                    .mapNotNull { arr.optJSONObject(it)?.let(Song::fromJson) },
                o.optString("browseId"),
            )
        }
        HomeFeedState(
            loading = false,
            kenalan = songs("kenalan"),
            racikan = entries("racikan"),
            rilis = entries("rilis"),
            cover = songs("cover"),
            stations = entries("stations"),
            albums = entries("albums"),
            similarArtist = root.optString("similarArtist"),
            similar = entries("similar"),
            youtubeSections = sections,
            settled = true,
            fromCache = true,
            loadedAtMs = root.optLong("loadedAtMs"),
            kenalanDate = root.optString("kenalanDate"),
        ).takeIf { it.hasRemoteContent }
    }.getOrNull()

    private fun writeCache(state: HomeFeedState) {
        val _ = runCatching {
            fun songsJson(songs: List<Song>) =
                JSONArray().also { arr -> songs.forEach { arr.put(it.toJson()) } }
            fun entriesJson(entries: List<HomeEntry>) =
                JSONArray().also { arr -> entries.forEach { arr.put(it.toJson()) } }
            val root = JSONObject()
                .put("loadedAtMs", state.loadedAtMs)
                .put("kenalanDate", state.kenalanDate)
                .put("kenalan", songsJson(state.kenalan))
                .put("racikan", entriesJson(state.racikan))
                .put("rilis", entriesJson(state.rilis))
                .put("cover", songsJson(state.cover))
                .put("stations", entriesJson(state.stations))
                .put("albums", entriesJson(state.albums))
                .put("similarArtist", state.similarArtist)
                .put("similar", entriesJson(state.similar))
                .put(
                    "youtube",
                    JSONArray().also { arr ->
                        state.youtubeSections.forEach { section ->
                            arr.put(
                                JSONObject()
                                    .put("title", section.title)
                                    .put("browseId", section.browseId)
                                    .put("songs", songsJson(section.songs)),
                            )
                        }
                    },
                )
            val tmp = File(cacheFile.parentFile, "home_feed.json.tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(cacheFile)
        }
    }

    companion object {
        const val CACHE_TTL_MS: Long = 6L * 60 * 60 * 1000
    }
}
