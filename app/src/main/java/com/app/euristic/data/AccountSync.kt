package com.app.euristic.data

import com.app.euristic.auth.SpotifyProfile
import com.app.euristic.util.Http
import com.app.euristic.util.SecureStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.UnknownHostException

/**
 * Auto-sync of the connected account's own playlists into Pustaka
 * (verdict HP user 2026-12-27 18:22: YouTube Music connected with name +
 * profile photo, but Favorit 0 lagu and account playlists were never
 * fetched — [InnerTube.libraryPlaylists] existed with zero callers).
 *
 * Triggers (AppViewModel): right after connect, on app start when a
 * session exists, hourly while running when the last sync is older than
 * [SYNC_STALE_MS], and manually via "Sinkronkan sekarang".
 *
 * Every synced playlist is stored through
 * [LibraryStore.upsertImportedPlaylist] keyed by (source,
 * sourcePlaylistId), so re-sync updates in place with the provider badge
 * and lastSyncedAt — never duplicates. Liked songs additionally merge
 * into Favorit. Spotify/Apple tracks are matched to playable streams
 * with the existing import matcher. Failures surface as stable error
 * codes the UI maps to id/en/zh strings; nothing fails silently.
 */

enum class SyncStatus { IDLE, SYNCING, SUCCESS, ERROR, UNAVAILABLE }

data class ProviderSyncState(
    val source: ImportSource,
    val status: SyncStatus = SyncStatus.IDLE,
    val lastSyncAt: Long = 0L,
    val playlistCount: Int = 0,
    val songCount: Int = 0,
    /** Playlists that failed while others succeeded (partial sync). */
    val failedPlaylists: Int = 0,
    /** Stable code for ERROR/UNAVAILABLE, mapped to strings in the UI. */
    val errorCode: String = "",
)

/** Result of one provider sync run. */
data class SyncOutcome(
    val playlists: Int,
    val songs: Int,
    val failedPlaylists: Int = 0,
    val favoritesAdded: Int = 0,
)

/** Sync cannot run for a reason retrying will not fix (shown honestly). */
class SyncUnavailableException(val code: String) : Exception(code)

/** A provider API answered with an HTTP error; [code] is UI-mappable. */
class SyncHttpException(val code: String, val httpCode: Int) : Exception(code)

/** Auto-sync again once the last successful sync is older than this. */
const val SYNC_STALE_MS: Long = 6L * 60 * 60 * 1000

/** Bounds so a huge account cannot turn sync into an unbounded crawl. */
const val MAX_SYNC_PLAYLISTS: Int = 100
const val MAX_SYNC_TRACKS_PER_PLAYLIST: Int = 500

/**
 * Pure trigger decision: manual [force] always runs (when connected);
 * automatic runs only when connected and never synced or stale. A
 * lastSyncAt far in the future (clock moved backwards) counts as stale
 * so sync is not suppressed forever.
 */
fun shouldAutoSync(
    connected: Boolean,
    lastSyncAt: Long,
    now: Long,
    force: Boolean = false,
): Boolean {
    if (!connected) return false
    if (force) return true
    if (lastSyncAt <= 0L) return true
    val age = now - lastSyncAt
    return age > SYNC_STALE_MS || age < -SYNC_STALE_MS
}

/**
 * Canonical YouTube playlist id from a library browse entry, or "" for
 * entries that are not user playlists (FE* library shelves, RD* radio,
 * blank). Browse ids carry a VL prefix ("VLPL…", "VLLM") that the stored
 * sourcePlaylistId must not, so re-import from a link (list=PL…) dedupes
 * against the synced row.
 */
fun youtubeSourcePlaylistId(entryId: String): String {
    val id = entryId.trim().removePrefix("VL")
    if (id.isBlank()) return ""
    if (id.startsWith("FE") || id.startsWith("RD")) return ""
    return id
}

/** Liked-songs pseudo-playlist on YouTube Music. */
fun isYoutubeLikedPlaylistId(sourcePlaylistId: String): Boolean =
    sourcePlaylistId.trim().removePrefix("VL") == "LM"

/**
 * Pure favorites merge: existing order is kept (local likes never get
 * reshuffled by a sync), newly liked songs append in provider order,
 * duplicates by id are dropped.
 */
fun mergeFavorites(existing: List<Song>, liked: List<Song>): List<Song> {
    val seen = existing.mapTo(mutableSetOf()) { it.id }
    return existing + liked.filter { seen.add(it.id) }
}

/** Stable UI error code for a sync failure. Raw server text never shows. */
fun syncErrorCode(error: Throwable): String = when (error) {
    is SyncUnavailableException -> error.code
    is SyncHttpException -> error.code
    is InnerTubeException -> when (error.code) {
        "login_required", "login_expired" -> "login_expired"
        "innertube_rate_limited" -> "rate_limited"
        "innertube_forbidden" -> "forbidden"
        else -> "generic"
    }
    is UnknownHostException -> "offline"
    is IOException -> "offline"
    else -> "generic"
}

/** HTTP status -> stable UI error code for provider APIs. */
fun syncHttpErrorCode(httpCode: Int): String = when (httpCode) {
    401 -> "login_expired"
    403 -> "forbidden"
    429 -> "rate_limited"
    else -> "generic"
}

// ------------------------------------------------------------------ parsing

/** One remote playlist header (id + name) before tracks are fetched. */
data class RemotePlaylistRef(val id: String, val name: String)

/** Spotify /v1/me/playlists page: refs + absolute next-page URL. */
fun parseSpotifyPlaylistsPage(json: JSONObject): Pair<List<RemotePlaylistRef>, String?> {
    val items = json.optJSONArray("items") ?: return emptyList<RemotePlaylistRef>() to null
    val refs = mutableListOf<RemotePlaylistRef>()
    for (i in 0 until items.length()) {
        val item = items.optJSONObject(i) ?: continue
        val id = item.optString("id").trim()
        if (id.isBlank()) continue
        refs += RemotePlaylistRef(id, item.optString("name").ifBlank { "Playlist Spotify" })
    }
    return refs to json.optString("next").takeIf { it.isNotBlank() }
}

/**
 * Spotify playlist-tracks / saved-tracks page. Both shapes wrap the track
 * in an item object ({"track": {...}}); local files and episodes (null or
 * non-track) are skipped because they can never match a stream.
 */
fun parseSpotifyTracksPage(json: JSONObject): Pair<List<ImportTrack>, String?> {
    val items = json.optJSONArray("items") ?: return emptyList<ImportTrack>() to null
    val tracks = mutableListOf<ImportTrack>()
    for (i in 0 until items.length()) {
        val item = items.optJSONObject(i) ?: continue
        val track = item.optJSONObject("track") ?: item
        if (track.optBoolean("is_local")) continue
        val type = track.optString("type")
        if (type.isNotBlank() && type != "track") continue
        val title = track.optString("name").trim()
        if (title.isBlank()) continue
        val artists = track.optJSONArray("artists")
        val artist = buildString {
            if (artists != null) {
                for (a in 0 until artists.length()) {
                    val name = artists.optJSONObject(a)?.optString("name").orEmpty()
                    if (name.isNotBlank()) {
                        if (isNotEmpty()) append(", ")
                        append(name)
                    }
                }
            }
        }
        tracks += ImportTrack(
            title = title,
            artist = artist,
            album = track.optJSONObject("album")?.optString("name").orEmpty(),
            durationMs = track.optLong("duration_ms"),
            isrc = track.optJSONObject("external_ids")?.optString("isrc").orEmpty(),
        )
    }
    return tracks to json.optString("next").takeIf { it.isNotBlank() }
}

/** Apple Music library playlists page (amp-api / MusicKit shape). */
fun parseApplePlaylistsPage(json: JSONObject): Pair<List<RemotePlaylistRef>, String?> {
    val data = json.optJSONArray("data") ?: return emptyList<RemotePlaylistRef>() to null
    val refs = mutableListOf<RemotePlaylistRef>()
    for (i in 0 until data.length()) {
        val item = data.optJSONObject(i) ?: continue
        val id = item.optString("id").trim()
        if (id.isBlank()) continue
        val name = item.optJSONObject("attributes")?.optString("name").orEmpty()
        refs += RemotePlaylistRef(id, name.ifBlank { "Playlist Apple Music" })
    }
    val next = json.optString("next").takeIf { it.isNotBlank() }
        ?.let { if (it.startsWith("http")) it else "https://amp-api.music.apple.com$it" }
    return refs to next
}

/** Apple Music library playlist tracks page. */
fun parseAppleTracksPage(json: JSONObject): Pair<List<ImportTrack>, String?> {
    val data = json.optJSONArray("data") ?: return emptyList<ImportTrack>() to null
    val tracks = mutableListOf<ImportTrack>()
    for (i in 0 until data.length()) {
        val attributes = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
        val title = attributes.optString("name").trim()
        if (title.isBlank()) continue
        tracks += ImportTrack(
            title = title,
            artist = attributes.optString("artistName"),
            album = attributes.optString("albumName"),
            durationMs = attributes.optLong("durationInMillis"),
            isrc = attributes.optString("isrc"),
        )
    }
    val next = json.optString("next").takeIf { it.isNotBlank() }
        ?.let { if (it.startsWith("http")) it else "https://amp-api.music.apple.com$it" }
    return tracks to next
}

/** media-user-token value from an Apple cookie header, or null. */
fun appleMediaUserToken(cookieHeader: String?): String? =
    cookieHeader.orEmpty().split(";")
        .map { it.trim() }
        .firstOrNull { it.startsWith("media-user-token=") }
        ?.substringAfter("=")?.takeIf { it.isNotBlank() }

// ------------------------------------------------------------------ engine

/**
 * Runs one provider sync. [favoritesPlaylistName] is the localized
 * "Favorit" label for the liked-songs playlist row. Cookies/tokens are
 * read from [secureStore] per run and never logged or persisted.
 */
class AccountSyncEngine(
    private val innerTube: InnerTube,
    private val importer: PlaylistImporter,
    private val library: LibraryStore,
    private val secureStore: SecureStore,
    private val favoritesPlaylistName: () -> String,
) {
    suspend fun sync(source: ImportSource): SyncOutcome = when (source) {
        ImportSource.YOUTUBE -> syncYouTube()
        ImportSource.SPOTIFY -> syncSpotify()
        ImportSource.APPLE -> syncApple()
        ImportSource.UNKNOWN -> throw SyncUnavailableException("not_connected")
    }

    // -------------------------------------------------------------- YouTube

    private suspend fun syncYouTube(): SyncOutcome {
        val entries = innerTube.libraryPlaylists()
        val refs = entries.mapNotNull { entry ->
            val id = youtubeSourcePlaylistId(entry.id)
            if (id.isBlank()) null else RemotePlaylistRef(id, entry.title)
        }.distinctBy { it.id }.take(MAX_SYNC_PLAYLISTS)

        var playlists = 0
        var songs = 0
        var failed = 0
        var favoritesAdded = 0
        var firstError: Throwable? = null
        var sawLiked = false

        for (ref in refs) {
            try {
                val fetched = innerTube.playlistSongs(ref.id)
                if (isYoutubeLikedPlaylistId(ref.id)) {
                    sawLiked = true
                    favoritesAdded += applyLiked(
                        name = favoritesPlaylistName(),
                        songs = fetched,
                        origin = ImportSource.YOUTUBE.toOrigin(),
                        sourcePlaylistId = "LM",
                    )
                } else {
                    storePlaylist(ref.name, fetched, ImportSource.YOUTUBE, ref.id)
                }
                playlists++
                songs += fetched.size
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                if (firstError == null) firstError = e
            }
        }

        if (!sawLiked) {
            // Liked songs often do not appear as a library playlist entry;
            // fetch the LM pseudo-playlist directly. An account with no
            // liked songs legitimately returns empty — that is success
            // with 0, but a rejected session must surface.
            try {
                val liked = innerTube.playlistSongs("VLLM")
                if (liked.isNotEmpty()) {
                    favoritesAdded += applyLiked(
                        name = favoritesPlaylistName(),
                        songs = liked,
                        origin = ImportSource.YOUTUBE.toOrigin(),
                        sourcePlaylistId = "LM",
                    )
                    playlists++
                    songs += liked.size
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (syncErrorCode(e) == "login_expired") throw e
                if (playlists == 0 && refs.isEmpty()) {
                    // Nothing else synced and liked failed too: report it
                    // instead of pretending the account is empty.
                    throw e
                }
                failed++
            }
        }

        if (playlists == 0 && failed > 0 && firstError != null) throw firstError
        return SyncOutcome(playlists, songs, failed, favoritesAdded)
    }

    // -------------------------------------------------------------- Spotify

    private suspend fun syncSpotify(): SyncOutcome {
        val cookie = secureStore.get("spotify_cookie")
        if (SpotifyProfile.spDc(cookie) == null) {
            throw SyncUnavailableException("spotify_no_token")
        }
        // Classified exchange: a session Spotify no longer honours
        // is login_expired (re-login fixes it), an endpoint/network
        // failure is spotify_no_token (retry later). Conflating them
        // told users with a dead session to just retry forever.
        val token = when (val outcome = SpotifyProfile.accessTokenResult(cookie)) {
            is SpotifyProfile.TokenResult.Success -> outcome.token
            SpotifyProfile.TokenResult.Expired ->
                throw SyncUnavailableException("login_expired")
            is SpotifyProfile.TokenResult.Unavailable ->
                throw SyncUnavailableException("spotify_no_token")
        }

        val refs = mutableListOf<RemotePlaylistRef>()
        var next: String? = "https://api.spotify.com/v1/me/playlists?limit=50"
        while (next != null && refs.size < MAX_SYNC_PLAYLISTS) {
            val (page, pageNext) = parseSpotifyPlaylistsPage(spotifyGet(next, token))
            refs += page
            next = pageNext
        }

        var playlists = 0
        var songs = 0
        var failed = 0
        var firstError: Throwable? = null

        for (ref in refs.distinctBy { it.id }.take(MAX_SYNC_PLAYLISTS)) {
            try {
                val tracks = spotifyTracks(
                    "https://api.spotify.com/v1/playlists/${ref.id}/tracks?limit=100",
                    token,
                )
                val matched = matchToSongs(tracks)
                storePlaylist(ref.name, matched, ImportSource.SPOTIFY, ref.id)
                playlists++
                songs += matched.size
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (syncErrorCode(e) == "login_expired") throw e
                failed++
                if (firstError == null) firstError = e
            }
        }

        var favoritesAdded = 0
        try {
            val likedTracks = spotifyTracks(
                "https://api.spotify.com/v1/me/tracks?limit=50",
                token,
            )
            if (likedTracks.isNotEmpty()) {
                val matched = matchToSongs(likedTracks)
                favoritesAdded += applyLiked(
                    name = favoritesPlaylistName(),
                    songs = matched,
                    origin = ImportSource.SPOTIFY.toOrigin(),
                    sourcePlaylistId = "spotify-liked",
                )
                playlists++
                songs += matched.size
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (syncErrorCode(e) == "login_expired") throw e
            if (playlists == 0 && refs.isEmpty()) throw e
            failed++
        }

        if (playlists == 0 && failed > 0 && firstError != null) throw firstError
        return SyncOutcome(playlists, songs, failed, favoritesAdded)
    }

    private suspend fun spotifyTracks(firstUrl: String, token: String): List<ImportTrack> {
        val tracks = mutableListOf<ImportTrack>()
        var next: String? = firstUrl
        while (next != null && tracks.size < MAX_SYNC_TRACKS_PER_PLAYLIST) {
            val (page, pageNext) = parseSpotifyTracksPage(spotifyGet(next, token))
            tracks += page
            next = pageNext
        }
        return tracks.take(MAX_SYNC_TRACKS_PER_PLAYLIST)
    }

    private suspend fun spotifyGet(url: String, token: String): JSONObject =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", SpotifyProfile.WEB_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            Http.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw SyncHttpException(syncHttpErrorCode(response.code), response.code)
                }
                JSONObject(response.body?.string().orEmpty())
            }
        }

    // ---------------------------------------------------------------- Apple

    private suspend fun syncApple(): SyncOutcome {
        val cookie = secureStore.get("apple_cookie")
        val userToken = appleMediaUserToken(cookie)
            ?: throw SyncUnavailableException("apple_no_token")
        // amp-api library endpoints normally require a MusicKit developer
        // token in addition to the media user token; Euristic has no
        // developer token, so this attempt usually ends in 401/403. Try
        // anyway with the user's own session, and report the real reason
        // honestly instead of pretending Apple playlists synced.
        val firstPage = try {
            appleGet(
                "https://amp-api.music.apple.com/v1/me/library/playlists?limit=100",
                userToken,
            )
        } catch (e: SyncHttpException) {
            if (e.httpCode == 401 || e.httpCode == 403) {
                throw SyncUnavailableException("apple_needs_developer_token")
            }
            throw e
        }
        val refs = mutableListOf<RemotePlaylistRef>()
        var (page, next) = parseApplePlaylistsPage(firstPage)
        refs += page
        while (next != null && refs.size < MAX_SYNC_PLAYLISTS) {
            val parsed = parseApplePlaylistsPage(appleGet(next, userToken))
            page = parsed.first
            next = parsed.second
            refs += page
        }

        var playlists = 0
        var songs = 0
        var failed = 0
        var firstError: Throwable? = null
        for (ref in refs.distinctBy { it.id }.take(MAX_SYNC_PLAYLISTS)) {
            try {
                val tracks = mutableListOf<ImportTrack>()
                var trackNext: String? =
                    "https://amp-api.music.apple.com/v1/me/library/playlists/${ref.id}/tracks?limit=100"
                while (trackNext != null && tracks.size < MAX_SYNC_TRACKS_PER_PLAYLIST) {
                    val parsed = parseAppleTracksPage(appleGet(trackNext, userToken))
                    tracks += parsed.first
                    trackNext = parsed.second
                }
                val matched = matchToSongs(tracks.take(MAX_SYNC_TRACKS_PER_PLAYLIST))
                storePlaylist(ref.name, matched, ImportSource.APPLE, ref.id)
                playlists++
                songs += matched.size
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                if (firstError == null) firstError = e
            }
        }
        if (playlists == 0 && failed > 0 && firstError != null) throw firstError
        return SyncOutcome(playlists, songs, failed)
    }

    private suspend fun appleGet(url: String, userToken: String): JSONObject =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $userToken")
                .header("Music-User-Token", userToken)
                .header("Origin", "https://music.apple.com")
                .header("User-Agent", Http.USER_AGENT)
                .header("Accept", "application/json")
                .build()
            Http.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw SyncHttpException(syncHttpErrorCode(response.code), response.code)
                }
                JSONObject(response.body?.string().orEmpty())
            }
        }

    // -------------------------------------------------------------- helpers

    /** Match provider tracks to playable streams with the import matcher. */
    private suspend fun matchToSongs(tracks: List<ImportTrack>): List<Song> {
        if (tracks.isEmpty()) return emptyList()
        return importer.matchTracks(tracks)
            .mapNotNull { it.second }
            .distinctBy { it.id }
    }

    /**
     * Store one synced playlist. An empty fetch never wipes a playlist
     * that already has songs (a parse hiccup must not delete the user's
     * library); a genuinely empty new playlist is still created so it is
     * visible in Pustaka with its badge.
     */
    private fun storePlaylist(
        name: String,
        songs: List<Song>,
        source: ImportSource,
        sourcePlaylistId: String,
    ) {
        if (songs.isEmpty()) {
            val existing = library.playlists.value.firstOrNull {
                playlistOriginSource(it.origin) == source &&
                    it.sourcePlaylistId.trim() == sourcePlaylistId.trim()
            }
            if (existing != null && existing.songs.isNotEmpty()) return
        }
        library.upsertImportedPlaylist(name, songs, source.toOrigin(), sourcePlaylistId)
    }

    /** Liked songs: badge playlist row + merge into Favorit. Returns added. */
    private fun applyLiked(
        name: String,
        songs: List<Song>,
        origin: String,
        sourcePlaylistId: String,
    ): Int {
        storePlaylist(
            name, songs,
            playlistOriginSource(origin) ?: ImportSource.UNKNOWN,
            sourcePlaylistId,
        )
        return library.addFavorites(songs)
    }
}
