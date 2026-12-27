package com.app.euristic.data

import com.app.euristic.shared.TrackMatch
import com.app.euristic.shared.TrackRef
import com.app.euristic.util.GuavaMatcher
import com.app.euristic.util.Http
import com.app.euristic.util.readTextLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder

enum class ImportSource { SPOTIFY, APPLE, YOUTUBE, UNKNOWN }

data class ImportPreview(
    val name: String,
    val source: ImportSource,
    val tracks: List<ImportTrack>,
    val matched: List<Pair<ImportTrack, Song?>>,
    val duplicates: Int,
    /** External playlist id from the link/parser; empty when unknown. */
    val sourcePlaylistId: String = "",
) {
    val matchedCount: Int get() = matched.count { it.second != null }
}

/** Result of fetching a remote playlist: name + tracks + external id. */
data class FetchedImport(
    val name: String,
    val tracks: List<ImportTrack>,
    val sourcePlaylistId: String = "",
)

/** Canonical [Playlist.origin] value stored for an import source. */
fun ImportSource.toOrigin(): String = if (this == ImportSource.UNKNOWN) "" else name

/**
 * Map a stored [Playlist.origin] (including legacy aliases such as
 * "YOUTUBE_MUSIC"/"APPLE_MUSIC"/lowercase) back to its import source, or
 * null for local/queue/unknown origins (those never show a provider badge
 * and never dedupe against an import).
 */
fun playlistOriginSource(origin: String): ImportSource? = when (origin.trim().uppercase()) {
    "SPOTIFY" -> ImportSource.SPOTIFY
    "APPLE", "APPLE_MUSIC" -> ImportSource.APPLE
    "YOUTUBE", "YOUTUBE_MUSIC", "YTMUSIC" -> ImportSource.YOUTUBE
    else -> null
}

/** Outcome of [upsertImportedPlaylist]: new list + row + created/updated. */
data class ImportUpsertResult(
    val playlists: List<Playlist>,
    val playlist: Playlist,
    val updated: Boolean,
)

/**
 * Pure dedupe/upsert for a (re-)imported playlist. Identity is
 * (canonical source, [sourcePlaylistId]); a blank id can never match, so
 * legacy imports without an id and local playlists are never merged by
 * name. On update the local id, createdAt and list position survive, the
 * song list is replaced by the freshly matched one (sync semantics), and
 * origin/sourcePlaylistId/lastSyncedAt are refreshed so the source badge
 * stays. Callers must run this under their mutation lock.
 */
fun upsertImportedPlaylist(
    existing: List<Playlist>,
    name: String,
    songs: List<Song>,
    origin: String,
    sourcePlaylistId: String,
    now: Long,
    createId: () -> String,
): ImportUpsertResult {
    val source = playlistOriginSource(origin)
    val externalId = sourcePlaylistId.trim()
    val distinctSongs = songs.distinctBy { it.id }
    val index = if (source == null || externalId.isEmpty()) {
        -1
    } else {
        existing.indexOfFirst {
            playlistOriginSource(it.origin) == source &&
                it.sourcePlaylistId.trim() == externalId
        }
    }
    if (index < 0) {
        val playlist = Playlist(
            id = createId(),
            name = name.ifBlank { "Playlist" },
            songs = distinctSongs,
            createdAt = now,
            origin = source?.toOrigin() ?: origin,
            sourcePlaylistId = externalId,
            lastSyncedAt = if (source == null) 0L else now,
        )
        return ImportUpsertResult(listOf(playlist) + existing, playlist, updated = false)
    }
    val previous = existing[index]
    val updated = previous.copy(
        name = name.ifBlank { previous.name },
        songs = distinctSongs,
        // index >= 0 implies source != null (see match condition above).
        origin = checkNotNull(source).toOrigin(),
        sourcePlaylistId = externalId,
        lastSyncedAt = now,
    )
    val playlists = existing.toMutableList().also { it[index] = updated }
    return ImportUpsertResult(playlists, updated, updated = true)
}

/**
 * Debug-fixture rows for KVM badge screenshots: one imported playlist per
 * provider plus one local playlist (no badge). Pure data; the only caller
 * is LibraryStore.seedImportedPlaylistFixtures(), which is gated on
 * BuildConfig.DEBUG. Names/ids say "fixture" on purpose.
 */
fun importedPlaylistFixtures(): List<Playlist> {
    fun fixtureSong(id: String, title: String) = Song(
        id = id, title = title, artist = "Euristic fixture",
        durationMs = 214_000, source = SongSource.LOCAL,
    )
    return listOf(
        Playlist(
            id = "fixture-yt", name = "Euristic fixture YouTube Music",
            songs = listOf(fixtureSong("euristic-fixture-yt-1", "Euristic fixture YT")),
            origin = ImportSource.YOUTUBE.toOrigin(),
            sourcePlaylistId = "PLfixture-euristic",
        ),
        Playlist(
            id = "fixture-spotify", name = "Euristic fixture Spotify",
            songs = listOf(fixtureSong("euristic-fixture-sp-1", "Euristic fixture Spotify")),
            origin = ImportSource.SPOTIFY.toOrigin(),
            sourcePlaylistId = "fixture-spotify-playlist",
        ),
        Playlist(
            id = "fixture-apple", name = "Euristic fixture Apple Music",
            songs = listOf(fixtureSong("euristic-fixture-ap-1", "Euristic fixture Apple")),
            origin = ImportSource.APPLE.toOrigin(),
            sourcePlaylistId = "pl.fixture-euristic",
        ),
        Playlist(
            id = "fixture-local", name = "Euristic fixture lokal",
            songs = listOf(fixtureSong("euristic-fixture-local-1", "Euristic fixture lokal")),
        ),
    )
}

/**
 * Playlist import from public Spotify / Apple Music / YouTube Music links.
 * Hosts are validated exactly, bodies are size-capped, redirects are checked
 * hop by hop, and matching is cancellable. Private playlists need the
 * in-app login (AccountsImportScreen); nothing here reads another app.
 */
class PlaylistImporter(private val innerTube: InnerTube) {

    fun detectSource(link: String): ImportSource {
        val trimmed = link.trim()
        if (trimmed.startsWith("spotify:playlist:")) return ImportSource.SPOTIFY
        val host = runCatching { java.net.URI(trimmed).host?.lowercase() }.getOrNull()
            ?: return ImportSource.UNKNOWN
        return when (host) {
            "open.spotify.com", "spotify.link" -> ImportSource.SPOTIFY
            "music.apple.com" -> ImportSource.APPLE
            "music.youtube.com", "www.youtube.com", "youtube.com", "m.youtube.com", "youtu.be" ->
                ImportSource.YOUTUBE
            else -> ImportSource.UNKNOWN
        }
    }

    /** Exact-host allowlist; lookalike hosts (spotify.com.evil.example) fail. */
    fun isAllowedImportHost(host: String?): Boolean = host?.lowercase() in setOf(
        "open.spotify.com", "spotify.link", "music.apple.com",
        "music.youtube.com", "www.youtube.com", "youtube.com", "m.youtube.com", "youtu.be",
    )

    /**
     * External playlist id readable directly from [link], or "" when the
     * link does not carry one (e.g. a spotify.link short link, whose id is
     * only known after resolving — [fetchImport] returns it then).
     */
    fun extractSourcePlaylistId(link: String): String {
        val trimmed = link.trim()
        return when (detectSource(trimmed)) {
            ImportSource.SPOTIFY -> spotifyPlaylistId(trimmed).orEmpty()
            ImportSource.APPLE -> applePlaylistId(trimmed).orEmpty()
            ImportSource.YOUTUBE -> youtubePlaylistId(trimmed).orEmpty()
            ImportSource.UNKNOWN -> ""
        }
    }

    suspend fun fetchTracks(link: String): Pair<String, List<ImportTrack>> =
        fetchImport(link).let { it.name to it.tracks }

    /** Fetch + keep the external id so re-imports can dedupe/upsert. */
    suspend fun fetchImport(link: String): FetchedImport = when (detectSource(link)) {
        ImportSource.SPOTIFY -> fetchSpotify(link)
        ImportSource.APPLE -> fetchApple(link)
        ImportSource.YOUTUBE -> fetchYouTube(link)
        ImportSource.UNKNOWN -> throw IllegalArgumentException("Link tidak dikenali. Tempel link playlist Spotify, Apple Music, atau YouTube Music.")
    }

    private suspend fun getHtml(url: String): String = withContext(Dispatchers.IO) {
        // Follow redirects manually so every hop stays on an allowed host
        // (spotify.link short links resolve to open.spotify.com).
        var current = url
        repeat(5) {
            val host = runCatching { java.net.URI(current).host }.getOrNull()
            if (!isAllowedImportHost(host)) error("Host tidak diizinkan: $host")
            val request = Request.Builder().url(current)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9,id;q=0.8")
                .build()
            val noRedirect = Http.client.newBuilder().followRedirects(false).build()
            noRedirect.newCall(request).execute().use { response ->
                when {
                    response.isRedirect -> {
                        val location = response.header("Location")
                            ?: error("Redirect tanpa tujuan")
                        current = response.request.url.resolve(location)?.toString()
                            ?: error("Redirect tidak valid")
                    }
                    response.isSuccessful -> {
                        return@withContext response.body?.readTextLimited(MAX_BODY_BYTES).orEmpty()
                    }
                    response.code == 401 || response.code == 403 ->
                        error("Playlist privat: masuk dulu di Accounts & import, lalu coba lagi (HTTP ${response.code})")
                    else -> error("Gagal membuka link: HTTP ${response.code}")
                }
            }
        }
        error("Terlalu banyak redirect")
    }

    private fun spotifyPlaylistId(link: String): String? {
        val patterns = listOf(
            Regex("""spotify\.com/(?:intl-[a-z-]+/)?playlist/([A-Za-z0-9]+)"""),
            Regex("""spotify:playlist:([A-Za-z0-9]+)"""),
        )
        return patterns.firstNotNullOfOrNull { it.find(link)?.groupValues?.get(1) }
    }

    private suspend fun fetchSpotify(link: String): FetchedImport {
        // spotify.link short URLs redirect to the canonical playlist URL;
        // getHtml validates every hop, then the id is read from the embed page.
        val resolved = if (link.contains("spotify.link")) {
            val html = getHtml(link)
            Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?playlist/([A-Za-z0-9]+)""")
                .find(html)?.value?.let { "https://$it" } ?: link
        } else {
            link
        }
        val id = spotifyPlaylistId(resolved) ?: throw IllegalArgumentException("ID playlist Spotify tidak ditemukan di link")
        val html = getHtml("https://open.spotify.com/embed/playlist/$id")
        val jsonText = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?: throw IllegalStateException("Playlist Spotify tidak bisa dibaca (mungkin privat)")
        val root = JSONObject(jsonText)
        val entity = findObjectWithKey(root, "trackList") ?: root
        val name = findString(entity, "name") ?: "Playlist Spotify"
        val trackList = entity.optJSONArray("trackList") ?: findArrayWithKey(root, "trackList")
            ?: throw IllegalStateException("Daftar lagu Spotify kosong")
        val tracks = mutableListOf<ImportTrack>()
        for (i in 0 until trackList.length()) {
            val item = trackList.optJSONObject(i) ?: continue
            val title = item.optString("title").ifBlank { item.optString("name") }
            if (title.isBlank()) continue
            tracks += ImportTrack(
                title = title,
                artist = item.optString("subtitle").ifBlank { item.optString("artist") },
                durationMs = item.optLong("duration"),
            )
        }
        if (tracks.isEmpty()) throw IllegalStateException("Daftar lagu Spotify kosong atau privat")
        // The public embed exposes at most 100 tracks; say so via the cap.
        return FetchedImport(name, tracks.take(MAX_SPOTIFY_EMBED_TRACKS), id)
    }

    private suspend fun fetchApple(link: String): FetchedImport {
        val html = getHtml(link)
        val name = Regex("""<meta property="og:title" content="([^"]+)"""").find(html)
            ?.groupValues?.get(1)?.let(::decodeHtml)?.substringBefore(" by ") ?: "Playlist Apple Music"
        val tracks = mutableListOf<ImportTrack>()
        // Apple embeds a JSON-LD / serialized state blob with track names.
        val jsonLd = Regex("""<script type="application/ld\+json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(html).map { it.groupValues[1] }.toList()
        for (blob in jsonLd) {
            val _ = runCatching {
                val root = JSONObject(blob)
                collectAppleTracks(root, tracks)
            }
        }
        if (tracks.isEmpty()) {
            // Fallback: serialized server data contains "name"/"artistName" pairs.
            val pattern = Regex(""""name":"([^"]+)","artistName":"([^"]+)"""")
            for (match in pattern.findAll(html)) {
                val title = decodeJsonString(match.groupValues[1])
                val artist = decodeJsonString(match.groupValues[2])
                if (title.isNotBlank() && tracks.none { it.title == title && it.artist == artist }) {
                    tracks += ImportTrack(title, artist)
                }
            }
        }
        if (tracks.isEmpty()) throw IllegalStateException(
            "Playlist Apple Music tidak bisa dibaca (mungkin privat). " +
                "amp-api pagination needs a user token, so only the public page is read.",
        )
        return FetchedImport(name, tracks, applePlaylistId(link).orEmpty())
    }

    private fun collectAppleTracks(node: Any?, out: MutableList<ImportTrack>) {
        when (node) {
            is JSONObject -> {
                val type = node.optString("@type")
                if (type == "MusicRecording" || node.has("byArtist")) {
                    val title = node.optString("name")
                    val artist = node.optJSONObject("byArtist")?.optString("name").orEmpty()
                    if (title.isNotBlank()) {
                        out += ImportTrack(
                            title, artist,
                            isrc = node.optString("isrcCode").ifBlank { node.optString("isrc") },
                        )
                    }
                }
                node.keys().forEach { collectAppleTracks(node.opt(it), out) }
            }
            is org.json.JSONArray -> for (i in 0 until node.length()) collectAppleTracks(node.opt(i), out)
        }
    }

    private suspend fun fetchYouTube(link: String): FetchedImport {
        val playlistId = youtubePlaylistId(link)
            ?: throw IllegalArgumentException("ID playlist YouTube tidak ditemukan di link")
        val songs = innerTube.playlistSongs(playlistId)
        if (songs.isEmpty()) throw IllegalStateException("Playlist YouTube Music kosong atau privat")
        return FetchedImport(
            name = "Playlist YouTube Music",
            tracks = songs.map { ImportTrack(it.title, it.artist, it.album, it.durationMs, it.isrc) },
            sourcePlaylistId = playlistId,
        )
    }

    private fun youtubePlaylistId(link: String): String? =
        Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(link)?.groupValues?.get(1)
            ?: Regex("""playlist\?list=([A-Za-z0-9_-]+)""").find(link)?.groupValues?.get(1)

    /** Apple ids look like pl.u-xxxx (user) or pl.xxxx (catalog). */
    private fun applePlaylistId(link: String): String? =
        Regex("""(?:^|/)(pl(?:\.u)?-[A-Za-z0-9_-]+|pl\.[A-Za-z0-9_-]+)(?:[/?#]|$)""")
            .find(link)?.groupValues?.get(1)

    /**
     * Match imported tracks against YouTube Music search (Redomi-style scoring).
     * Sequential with a small delay budget; reports progress for large playlists.
     */
    suspend fun matchTracks(
        tracks: List<ImportTrack>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<Pair<ImportTrack, Song?>> {
        val candidatesPerTrack = mutableListOf<List<Song>>()
        tracks.forEachIndexed { index, track ->
            val candidates = runCatching {
                innerTube.search("${track.title} ${track.artist}")
            }.getOrDefault(emptyList())
            candidatesPerTrack += candidates
            onProgress(index + 1, tracks.size)
        }
        val matches = GuavaMatcher.match(
            tracks = tracks.map { TrackRef(it.title, it.artist, it.durationMs) },
            candidatesPerTrack = candidatesPerTrack.map { songs ->
                songs.map { TrackRef(it.title, it.artist, it.durationMs) }
            },
        )
        return tracks.mapIndexed { index, track ->
            val match = matches[index]
            val song = if (match.matched()) {
                candidatesPerTrack[index].getOrNull(match.candidateIndex())
            } else {
                null
            }
            track to song
        }
    }

    fun countDuplicates(tracks: List<ImportTrack>): Int {
        val seen = mutableSetOf<String>()
        var duplicates = 0
        for (track in tracks) {
            val key = TrackMatch.normalize("${track.title} ${track.artist}")
            if (!seen.add(key)) duplicates++
        }
        return duplicates
    }

    private fun findObjectWithKey(node: Any?, key: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                if (node.has(key)) return node
                node.keys().forEach { k -> findObjectWithKey(node.opt(k), key)?.let { return it } }
            }
            is org.json.JSONArray -> for (i in 0 until node.length()) {
                findObjectWithKey(node.opt(i), key)?.let { return it }
            }
        }
        return null
    }

    private fun findArrayWithKey(node: Any?, key: String): org.json.JSONArray? =
        findObjectWithKey(node, key)?.optJSONArray(key)

    private fun findString(node: JSONObject, key: String): String? =
        node.optString(key).takeIf { it.isNotBlank() }

    private fun decodeHtml(text: String): String = text
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">")

    private fun decodeJsonString(text: String): String = runCatching {
        JSONObject("{\"v\":\"$text\"}").optString("v")
    }.getOrDefault(text)
}

/** Kurl-style share resolver: build a link for the same song on other services. */
object ShareLinks {
    fun youtube(song: Song): String =
        if (song.isLocal) searchUrl("music.youtube.com/search?q=", song)
        else "https://music.youtube.com/watch?v=${song.id}"

    fun spotify(song: Song): String = searchUrl("open.spotify.com/search/", song)
    fun apple(song: Song): String = searchUrl("music.apple.com/search?term=", song)
    fun deezer(song: Song): String = searchUrl("deezer.com/search/", song)
    fun tidal(song: Song): String = searchUrl("tidal.com/search?q=", song)

    private fun searchUrl(prefix: String, song: Song): String {
        val query = java.net.URLEncoder.encode("${song.title} ${song.artist}", "UTF-8")
        return "https://$prefix$query"
    }

    fun shareText(song: Song): String =
        "${song.title} — ${song.artist}\n${youtube(song)}"

    /** Extract a music link from shared text, if any. */
    fun extractLink(text: String): String? =
        Regex("""https?://[^\s]+""").findAll(text).map { it.value.trimEnd('.', ',', ')') }
            .firstOrNull { link ->
                link.contains("spotify") || link.contains("music.apple") ||
                    link.contains("youtube") || link.contains("youtu.be")
            }

    fun decode(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}

private const val MAX_BODY_BYTES: Long = 4L * 1024 * 1024
const val MAX_SPOTIFY_EMBED_TRACKS: Int = 100
