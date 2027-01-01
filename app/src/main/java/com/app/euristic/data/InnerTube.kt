package com.app.euristic.data

import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Euristic's own InnerTube client for YouTube Music, written from the public
 * behaviour of the youtubei API. No third-party client code is used.
 *
 * Error messages are stable codes (for example `stream_unavailable`) so the UI
 * can map them to localized strings; raw server text is never shown as-is.
 */
class InnerTube(
    private val cookieProvider: () -> String?,
    private val visitorDataProvider: () -> String?,
) {
    private val locale: Locale get() = Locale.getDefault()
    // AppLocale wraps Indonesian as legacy "in" for resource matching;
    // YouTube ignores hl=in and falls back to English server strings
    // (artist stats verdict 2026-12-29), so normalize to "id"/ID here.
    private val language: String
        get() = when (locale.language) {
            "in", "id" -> "id"
            "" -> "en"
            else -> locale.language
        }
    private val country: String
        get() = locale.country.ifBlank { if (language == "id") "ID" else "US" }

    @Volatile private var cachedWebVersion: String? = null
    @Volatile private var cachedWebVersionAtMs: Long = 0L
    @Volatile private var cachedVisitorData: String? = null

    /** Session cache for podcast search (mode switches re-ask the same
     *  query); bounded, never persisted. */
    private val podcastSearchCache = ConcurrentHashMap<String, PodcastSearchResult>()

    private fun context(
        clientName: String,
        clientVersion: String,
        extra: JSONObject = JSONObject(),
        includeVisitor: Boolean = true,
    ): JSONObject {
        val client = JSONObject()
            .put("clientName", clientName)
            .put("clientVersion", clientVersion)
            .put("hl", language)
            .put("gl", country)
        extra.keys().forEach { client.put(it, extra.get(it)) }
        if (includeVisitor) {
            val visitor = visitorDataProvider()?.takeIf { it.isNotBlank() } ?: cachedVisitorData
            visitor?.takeIf { it.isNotBlank() }?.let { client.put("visitorData", it) }
        }
        return JSONObject().put("context", JSONObject().put("client", client))
    }

    private fun sapisidHash(cookie: String): String? {
        val sapisid = cookie.split(";").map { it.trim() }
            .firstOrNull { it.startsWith("SAPISID=") || it.startsWith("__Secure-3PAPISID=") }
            ?.substringAfter("=")?.takeIf { it.isNotBlank() } ?: return null
        val timestamp = System.currentTimeMillis() / 1000
        val input = "$timestamp $sapisid https://music.youtube.com"
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${timestamp}_$hex"
    }

    /**
     * One youtubei POST. Web (WEB_REMIX) calls go to music.youtube.com and may
     * carry the signed-in cookie; native player clients go to www.youtube.com
     * with their own persona user-agent and never carry the web cookie.
     */
    private suspend fun post(
        endpoint: String,
        body: JSONObject,
        clientName: String = "WEB_REMIX",
        clientVersion: String = WEB_REMIX_FALLBACK_VERSION,
        host: String = "music.youtube.com",
        authenticated: Boolean = true,
        userAgent: String = WEB_USER_AGENT,
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = "https://$host/youtubei/v1/$endpoint?key=$API_KEY&prettyPrint=false"
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("User-Agent", userAgent)
            .header("X-Goog-Api-Format-Version", "1")
            .header("X-YouTube-Client-Name", clientIdFor(clientName))
            .header("X-YouTube-Client-Version", clientVersion)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        // visitorData must agree in body context, this header and the cookie
        // jar; a body-only visitor reads as a bot to the player gate.
        (visitorDataProvider()?.takeIf { it.isNotBlank() } ?: cachedVisitorData)
            ?.takeIf { it.isNotBlank() }
            ?.let { builder.header("X-Goog-Visitor-Id", it) }
        if (host == "music.youtube.com") {
            builder.header("Origin", "https://music.youtube.com")
            builder.header("Referer", "https://music.youtube.com/")
        }
        if (authenticated) {
            cookieProvider()?.takeIf { it.isNotBlank() }?.let { cookie ->
                builder.header("Cookie", cookie)
                sapisidHash(cookie)?.let { builder.header("Authorization", it) }
            }
        }
        try {
            Http.client.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw InnerTubeException(
                        when (response.code) {
                            401, 403 -> if (authenticated && isLoggedInCookie(cookieProvider())) {
                                "login_expired"
                            } else {
                                "innertube_forbidden"
                            }
                            429 -> "innertube_rate_limited"
                            in 500..599 -> "innertube_server_error"
                            else -> "innertube_http_${response.code}"
                        },
                        httpCode = response.code,
                    )
                }
                if (text.isBlank()) throw InnerTubeException("innertube_empty_response")
                runCatching { JSONObject(text) }
                    .getOrElse { throw InnerTubeException("innertube_bad_response") }
            }
        } catch (e: InnerTubeException) {
            throw e
        } catch (e: IOException) {
            throw InnerTubeException("network_unavailable")
        }
    }

    private fun clientIdFor(name: String): String = when (name) {
        "VISIONOS" -> "101"
        "IOS_PRODUCER" -> "92"
        "TVHTML5" -> "7"
        "ANDROID_MUSIC" -> "21"
        "IOS" -> "5"
        "ANDROID_VR" -> "28"
        "ANDROID" -> "3"
        else -> "67" // WEB_REMIX
    }

    /**
     * WEB_REMIX client version resolved at runtime from the music.youtube.com
     * page config (also harvests visitorData when the app has none yet), with
     * a pinned fallback so search/browse keep working offline-of-config.
     */
    suspend fun webRemixVersion(): String {
        val now = System.currentTimeMillis()
        cachedWebVersion?.let { if (now - cachedWebVersionAtMs < VERSION_CACHE_MS) return it }
        val resolved = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("https://music.youtube.com/")
                    .header("User-Agent", WEB_USER_AGENT)
                    .build()
                Http.fastClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val html = response.body?.string().orEmpty()
                    if (cachedVisitorData.isNullOrBlank()) {
                        VISITOR_DATA_REGEX.find(html)?.groupValues?.get(1)
                            ?.takeIf { it.isNotBlank() }?.let { cachedVisitorData = it }
                    }
                    CLIENT_VERSION_REGEX.find(html)?.groupValues?.get(1)
                        ?.takeIf { it.isNotBlank() }
                }
            }.getOrNull()
        }
        val version = resolved ?: WEB_REMIX_FALLBACK_VERSION
        cachedWebVersion = version
        cachedWebVersionAtMs = now
        return version
    }

    private suspend fun webBody(): JSONObject = context("WEB_REMIX", webRemixVersion())

    // ------------------------------------------------------------------ search

    enum class SearchFilter(val params: String?) {
        SONGS("EgWKAQIIAWoKEAoQAxAEEAkQBQ=="),
        ALBUMS("EgWKAQIYAWoKEAoQAxAEEAkQBQ=="),
        ARTISTS("EgWKAQIgAWoKEAoQAxAEEAkQBQ=="),
        PLAYLISTS("EgWKAQIoAWoKEAoQAxAEEAkQBQ=="),

        // Podcast show / episode chips. Without these the search request
        // only ever asked for songs, so a podcast name could never surface
        // its show or episodes ("podcast dicari tidak ada sama sekali").
        PODCASTS("EgWKAQJQAWoKEAoQAxAEEAkQBQ=="),
        EPISODES("EgWKAQJIAWoKEAoQAxAEEAkQBQ=="),
        ALL(null),
    }

    data class Page<T>(val items: List<T>, val continuation: String? = null)

    suspend fun search(query: String): List<Song> = searchPage(query).items

    /**
     * Song-chip search first; if the chip params yield nothing (params rotate
     * server-side), fall back to an unfiltered search and keep only playable
     * song items, so search never silently returns empty for a valid query.
     */
    suspend fun searchPage(query: String, continuation: String? = null): Page<Song> {
        if (query.isBlank() && continuation.isNullOrBlank()) return Page(emptyList())
        if (!continuation.isNullOrBlank()) {
            val body = webBody().put("continuation", continuation)
            val json = post("search", body, clientVersion = webRemixVersion())
            return Page(
                RendererParser.collectSongs(json).distinctBy { it.id },
                RendererParser.findContinuation(json),
            )
        }
        val body = webBody().put("query", query).put("params", SearchFilter.SONGS.params)
        val json = post("search", body, clientVersion = webRemixVersion())
        val songs = RendererParser.collectSongs(json).distinctBy { it.id }
        if (songs.isNotEmpty()) return Page(songs, RendererParser.findContinuation(json))
        return Page(searchAll(query), null)
    }

    suspend fun searchAll(query: String): List<Song> {
        if (query.isBlank()) return emptyList()
        val body = webBody().put("query", query)
        val json = post("search", body, clientVersion = webRemixVersion())
        return RendererParser.collectSongs(json).distinctBy { it.id }
    }

    /**
     * Real-time search suggestions (typing state): the same
     * music/get_search_suggestions endpoint the web client calls per
     * keystroke batch. Text queries only; entity rows come from the
     * strict chip search running beside it. Failure = empty list, the
     * typing UI keeps library matches + chip results.
     */
    suspend fun searchSuggestions(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        val body = webBody().put("input", query)
        val json = post(
            "music/get_search_suggestions", body,
            clientVersion = webRemixVersion(),
        )
        return RendererParser.parseSearchSuggestions(json)
    }

    /** Album/artist/playlist/podcast entries for browse-style search results. */
    suspend fun searchEntries(query: String, filter: SearchFilter): List<BrowseEntry> {
        if (query.isBlank() || filter == SearchFilter.SONGS ||
            filter == SearchFilter.EPISODES || filter == SearchFilter.ALL
        ) {
            return emptyList()
        }
        val body = webBody().put("query", query).put("params", filter.params)
        val json = post("search", body, clientVersion = webRemixVersion())
        val kind = when (filter) {
            SearchFilter.ALBUMS -> BrowseEntry.Kind.ALBUM
            SearchFilter.ARTISTS -> BrowseEntry.Kind.ARTIST
            SearchFilter.PODCASTS -> BrowseEntry.Kind.PODCAST
            else -> BrowseEntry.Kind.PLAYLIST
        }
        return RendererParser.collectEntries(json, kind).distinctBy { it.id }
    }

    /** Podcast shows + playable episodes for one query. */
    data class PodcastSearchResult(
        val shows: List<BrowseEntry> = emptyList(),
        val episodes: List<Song> = emptyList(),
    )

    /**
     * Search both podcast chips and merge by structural type (show page
     * type / MPSP browse id vs episode musicVideoType / multi-row row),
     * never by which chip answered. The chip params rotate server-side
     * and the two values have been seen swapped between clients, so
     * classifying the merged rows keeps search correct either way. One
     * chip failing (rotated params, transient error) still returns the
     * other chip's rows; only a total failure throws.
     */
    suspend fun searchPodcasts(query: String): PodcastSearchResult {
        if (query.isBlank()) return PodcastSearchResult()
        val cacheKey = query.trim().lowercase(Locale.ROOT)
        podcastSearchCache[cacheKey]?.let { return it }
        // Both chips in parallel: same request count, half the latency.
        val answers = coroutineScope {
            listOf(SearchFilter.PODCASTS, SearchFilter.EPISODES).map { filter ->
                async {
                    runCatching {
                        val body = webBody().put("query", query)
                            .put("params", filter.params)
                        post("search", body, clientVersion = webRemixVersion())
                    }
                }
            }.map { it.await() }
        }
        if (answers.none { it.isSuccess }) {
            throw answers.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: InnerTubeException("podcast_search_failed")
        }
        val shows = mutableListOf<BrowseEntry>()
        val episodes = mutableListOf<Song>()
        answers.forEach { answer ->
            val json = answer.getOrNull() ?: return@forEach
            shows += RendererParser.collectEntries(json, BrowseEntry.Kind.PODCAST)
            episodes += RendererParser.collectSongs(json)
                .filter { it.isPodcastEpisode }
        }
        val result = PodcastSearchResult(
            shows = shows.distinctBy { it.id },
            episodes = episodes.distinctBy { it.id },
        )
        if (podcastSearchCache.size > 24) podcastSearchCache.clear()
        podcastSearchCache[cacheKey] = result
        return result
    }

    // ------------------------------------------------------------------ browse

    suspend fun home(): List<BrowseSection> = homePage().items

    suspend fun homePage(continuation: String? = null): Page<BrowseSection> {
        val body = if (continuation.isNullOrBlank()) {
            webBody().put("browseId", "FEmusic_home")
        } else {
            webBody().put("continuation", continuation)
        }
        val json = post("browse", body, clientVersion = webRemixVersion())
        return Page(RendererParser.collectSections(json), RendererParser.findContinuation(json))
    }

    suspend fun browse(browseId: String): List<Song> = browsePage(browseId).items

    suspend fun browsePage(
        browseId: String,
        continuation: String? = null,
        params: String? = null,
    ): Page<Song> {
        val body = if (!continuation.isNullOrBlank()) {
            webBody().put("continuation", continuation)
        } else {
            val id = if (browseId.startsWith("PL") && !browseId.startsWith("VL")) "VL$browseId" else browseId
            webBody().put("browseId", id).also { if (!params.isNullOrBlank()) it.put("params", params) }
        }
        val json = post("browse", body, clientVersion = webRemixVersion())
        return Page(
            RendererParser.collectSongs(json).distinctBy { it.id },
            RendererParser.findContinuation(json),
        )
    }

    /**
     * Full playlist with continuation paging (private/library playlists work
     * when a valid login cookie is present, since browse is authenticated).
     * Paging is bounded and cycle-safe; a failed later page keeps earlier songs.
     */
    suspend fun playlistSongs(playlistId: String): List<Song> {
        val songs = mutableListOf<Song>()
        val seenTokens = mutableSetOf<String>()
        var page = browsePage(playlistId)
        songs += page.items
        var hops = 0
        while (!page.continuation.isNullOrBlank() &&
            songs.size < MAX_PLAYLIST_SONGS &&
            hops < MAX_CONTINUATION_HOPS
        ) {
            val token = page.continuation.orEmpty()
            if (token.isBlank()) break
            if (!seenTokens.add(token)) break
            hops++
            page = runCatching { browsePage(playlistId, token) }.getOrNull() ?: break
            if (page.items.isEmpty()) break
            songs += page.items
        }
        return songs.distinctBy { it.id }.take(MAX_PLAYLIST_SONGS)
    }

    /**
     * The signed-in user's library playlists (including private ones).
     * Throws `login_expired` when a cookie exists but is no longer valid,
     * and `login_required` when there is no cookie at all.
     */
    suspend fun libraryPlaylists(): List<BrowseEntry> {
        if (!isLoggedInCookie(cookieProvider())) throw InnerTubeException("login_required")
        val entries = mutableListOf<BrowseEntry>()
        for (browseId in listOf("FEmusic_liked_playlists", "FEmusic_library_landing")) {
            val body = webBody().put("browseId", browseId)
            val json = post("browse", body, clientVersion = webRemixVersion())
            entries += RendererParser.collectEntries(json, BrowseEntry.Kind.PLAYLIST)
            if (entries.isNotEmpty()) break
        }
        return entries.distinctBy { it.id }
    }

    /**
     * Artists the signed-in user subscribes to / has in their library,
     * for new-release notification sync. Subscriptions shelf first,
     * library artists as fallback; duplicates by browseId dropped.
     */
    suspend fun libraryArtists(): List<BrowseEntry> {
        if (!isLoggedInCookie(cookieProvider())) throw InnerTubeException("login_required")
        val entries = mutableListOf<BrowseEntry>()
        for (browseId in listOf(
            "FEmusic_library_corpus_artists",
            "FEmusic_library_corpus_track_artists",
        )) {
            val body = webBody().put("browseId", browseId)
            val json = post("browse", body, clientVersion = webRemixVersion())
            entries += RendererParser.collectEntries(json, BrowseEntry.Kind.ARTIST)
            if (entries.isNotEmpty()) break
        }
        return entries.filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { it.id }
    }

    data class AlbumDetail(
        val browseId: String,
        val title: String,
        val artist: String,
        val year: String,
        val artworkUrl: String,
        val songs: List<Song>,
        val continuation: String? = null,
    )

    suspend fun album(browseId: String): AlbumDetail {
        val body = webBody().put("browseId", browseId)
        val json = post("browse", body, clientVersion = webRemixVersion())
        val header = RendererParser.findHeader(json)
        val songs = RendererParser.collectSongs(json).distinctBy { it.id }
        return AlbumDetail(
            browseId = browseId,
            title = header.title.ifBlank { songs.firstOrNull()?.album.orEmpty() },
            artist = header.subtitle.ifBlank { songs.firstOrNull()?.artist.orEmpty() },
            year = header.year,
            artworkUrl = header.artworkUrl.ifBlank { songs.firstOrNull()?.artworkUrl.orEmpty() },
            songs = songs.map {
                it.copy(
                    album = it.album.ifBlank { header.title },
                    artworkUrl = it.artworkUrl.ifBlank { header.artworkUrl },
                )
            },
            continuation = RendererParser.findContinuation(json),
        )
    }

    data class PodcastDetail(
        val browseId: String,
        val title: String,
        val author: String,
        val artworkUrl: String,
        val description: String = "",
        val episodes: List<Song> = emptyList(),
    )

    /**
     * Podcast show page: browse the MPSP… show id and collect its
     * episodes (musicMultiRowListItemRenderer rows, plus responsive rows
     * the server sometimes mixes in), paging continuations with the same
     * bounds as playlists. Every collected row is an episode of this
     * show, so the show title/author fill blank album/artist fields.
     * Throws `podcast_no_episodes` when the page serves no playable
     * episode, so the UI can say so instead of showing a dead page.
     */
    suspend fun podcast(browseId: String): PodcastDetail {
        val body = webBody().put("browseId", browseId)
        val json = post("browse", body, clientVersion = webRemixVersion())
        val header = RendererParser.findHeader(json)
        val description = RendererParser.findDescription(json)
        val episodes = mutableListOf<Song>()
        episodes += RendererParser.collectSongs(json)
        var continuation = RendererParser.findContinuation(json)
        val seenTokens = mutableSetOf<String>()
        var hops = 0
        while (!continuation.isNullOrBlank() &&
            episodes.size < MAX_PLAYLIST_SONGS && hops < MAX_CONTINUATION_HOPS
        ) {
            val token = continuation.orEmpty()
            if (!seenTokens.add(token)) break
            hops++
            val pageJson = runCatching {
                post(
                    "browse",
                    webBody().put("continuation", token),
                    clientVersion = webRemixVersion(),
                )
            }.getOrNull() ?: break
            val pageEpisodes = RendererParser.collectSongs(pageJson)
            if (pageEpisodes.isEmpty()) break
            episodes += pageEpisodes
            continuation = RendererParser.findContinuation(pageJson)
        }
        val title = header.title
        val author = header.subtitle
        val marked = episodes.distinctBy { it.id }.map { episode ->
            episode.copy(
                isPodcastEpisode = true,
                album = episode.album.ifBlank { title },
                artist = episode.artist.ifBlank { author },
                artworkUrl = episode.artworkUrl.ifBlank { header.artworkUrl },
            )
        }
        if (marked.isEmpty()) throw InnerTubeException("podcast_no_episodes")
        return PodcastDetail(
            browseId = browseId,
            title = title.ifBlank { marked.firstOrNull()?.album.orEmpty() },
            author = author,
            artworkUrl = header.artworkUrl
                .ifBlank { marked.firstOrNull()?.artworkUrl.orEmpty() },
            description = description,
            episodes = marked,
        )
    }

    /** Discography sub-page endpoint (shelf "more" button), when served. */
    data class ArtistSectionRef(val browseId: String, val params: String = "")

    /**
     * Everything the artist page shows, parsed from one artist browse
     * response. Empty string/list means InnerTube did not serve that
     * part for this artist -- the UI hides it or shows an honest empty
     * state, never invented numbers. [subscribersText] and
     * [monthlyAudienceText] are the server's own localized strings
     * (request hl follows the app locale), shown verbatim.
     */
    data class ArtistDetail(
        val browseId: String,
        val name: String,
        val artworkUrl: String,
        val sections: List<BrowseSection> = emptyList(),
        val topSongs: List<Song> = emptyList(),
        val albums: List<BrowseEntry> = emptyList(),
        val description: String = "",
        val subscribersText: String = "",
        val monthlyAudienceText: String = "",
        val singles: List<BrowseEntry> = emptyList(),
        val videos: List<Song> = emptyList(),
        val livePerformances: List<Song> = emptyList(),
        val playlists: List<BrowseEntry> = emptyList(),
        val relatedArtists: List<BrowseEntry> = emptyList(),
        val latestSong: Song? = null,
        val latestEntry: BrowseEntry? = null,
        /** Header radio playlist ("Serupa"), blank when not served. */
        val radioPlaylistId: String = "",
        val radioVideoId: String = "",
        /** Discography tab name -> full-list endpoint, when served. */
        val moreEndpoints: Map<String, ArtistSectionRef> = emptyMap(),
    )

    suspend fun artist(browseId: String): ArtistDetail {
        val body = webBody().put("browseId", browseId)
        val json = post("browse", body, clientVersion = webRemixVersion())
        return RendererParser.parseArtist(json, browseId)
    }

    data class ArtistSectionPage(
        val songs: List<Song> = emptyList(),
        val entries: List<BrowseEntry> = emptyList(),
    )

    /**
     * Full discography/top-songs list behind a shelf "more" endpoint,
     * paging continuations until exhausted (verdict 2026-12-29: Raim
     * Laode showed only a handful of songs). Same bounds as playlists;
     * dedupe by id and normalized title (audio/video duplicates).
     */
    suspend fun artistSection(ref: ArtistSectionRef): ArtistSectionPage {
        val body = webBody().put("browseId", ref.browseId)
            .also { if (ref.params.isNotBlank()) it.put("params", ref.params) }
        var json = post("browse", body, clientVersion = webRemixVersion())
        val songs = mutableListOf<Song>()
        val entries = mutableListOf<BrowseEntry>()
        val seenTokens = mutableSetOf<String>()
        var hops = 0
        while (true) {
            songs += RendererParser.collectSongs(json)
            entries += BrowseEntry.Kind.entries.flatMap { kind ->
                RendererParser.collectEntries(json, kind)
            }
            val continuation = RendererParser.findContinuation(json)
            if (continuation.isNullOrBlank() || !seenTokens.add(continuation) ||
                hops >= MAX_CONTINUATION_HOPS ||
                (songs.size >= MAX_PLAYLIST_SONGS && entries.size >= MAX_PLAYLIST_SONGS)
            ) break
            hops++
            json = runCatching {
                post(
                    "browse",
                    webBody().put("continuation", continuation),
                    clientVersion = webRemixVersion(),
                )
            }.getOrNull() ?: break
        }
        return ArtistSectionPage(
            songs = songs.distinctBy { it.id }
                .distinctBy {
                    it.title.lowercase().substringBefore("(").trim() +
                        "|" + it.artist.lowercase()
                }
                .take(MAX_PLAYLIST_SONGS),
            entries = entries.distinctBy { it.id }
                .distinctBy { it.title.lowercase().trim() + "|" + it.kind },
        )
    }

    /**
     * Full "Lagu teratas": the SONGS shelf is a fixed 5-song preview
     * (verdict 2026-12-29 23:22, Raim Laode), so merge it with paged
     * artist song search and every album/single track. Sources run
     * in parallel; any one failing still returns the others. Bounded:
     * 8 search pages, 40 releases.
     */
    suspend fun artistTopSongs(detail: ArtistDetail): List<Song> = coroutineScope {
        val searchJob = async {
            runCatching {
                val songs = mutableListOf<Song>()
                var page = searchPage(detail.name)
                songs += page.items
                var hops = 0
                val seen = mutableSetOf<String>()
                while (!page.continuation.isNullOrBlank() && hops < 8 &&
                    seen.add(page.continuation.orEmpty())
                ) {
                    hops++
                    page = runCatching {
                        searchPage(detail.name, page.continuation)
                    }.getOrNull() ?: break
                    if (page.items.isEmpty()) break
                    songs += page.items
                }
                songs
            }.getOrDefault(emptyList())
        }
        val discographyJob = async {
            runCatching {
                // Full release list first (shelf previews are partial).
                var releases = (detail.albums + detail.singles)
                    .distinctBy { it.id }
                for (tab in listOf("ALBUMS", "SINGLES")) {
                    val ref = detail.moreEndpoints[tab] ?: continue
                    val page = runCatching { artistSection(ref) }
                        .getOrNull() ?: continue
                    releases = (releases + page.entries.filter {
                        it.kind == BrowseEntry.Kind.ALBUM
                    }).distinctBy { it.id }
                }
                releases.take(40).chunked(6).flatMap { chunk ->
                    chunk.map { entry ->
                        async {
                            runCatching {
                                val detail = album(entry.id)
                                detail.songs.map { song ->
                                    song.copy(
                                        artworkUrl = song.artworkUrl
                                            .ifBlank { entry.artworkUrl }
                                            .ifBlank { detail.artworkUrl },
                                        album = song.album
                                            .ifBlank { entry.title },
                                    )
                                }
                            }.getOrDefault(emptyList())
                        }
                    }.flatMap { it.await() }
                }
            }.getOrDefault(emptyList())
        }
        val shelfJob = async {
            val ref = detail.moreEndpoints["SONGS"] ?: return@async emptyList()
            runCatching { artistSection(ref).songs }.getOrDefault(emptyList())
        }
        ArtistTopSongsLogic.merge(
            shelf = detail.topSongs + shelfJob.await(),
            search = searchJob.await(),
            discography = discographyJob.await(),
            artistName = detail.name,
            artistId = detail.browseId,
            artistArtworkUrl = detail.artworkUrl,
        )
    }

    /** Watch-next queue for a playlist id (artist radio / shuffle lists). */
    suspend fun radioPlaylist(playlistId: String, videoId: String = ""): Page<Song> {
        val body = webBody().put("playlistId", playlistId).put("isAudioOnly", true)
            .also { if (videoId.isNotBlank()) it.put("videoId", videoId) }
        val json = post("next", body, clientVersion = webRemixVersion())
        return Page(
            RendererParser.collectSongs(json).distinctBy { it.id },
            RendererParser.findContinuation(json),
        )
    }

    /** Radio / similar songs for [videoId] via the watch-next queue. */
    suspend fun radio(videoId: String, continuation: String? = null): Page<Song> {
        val body = if (!continuation.isNullOrBlank()) {
            webBody().put("continuation", continuation)
        } else {
            webBody()
                .put("videoId", videoId)
                .put("playlistId", "RDAMVM$videoId")
                .put("isAudioOnly", true)
        }
        val json = post("next", body, clientVersion = webRemixVersion())
        return Page(
            RendererParser.collectSongs(json).distinctBy { it.id },
            RendererParser.findContinuation(json),
        )
    }

    suspend fun similarSongs(videoId: String, limit: Int = 25): List<Song> =
        radio(videoId).items.filterNot { it.id == videoId }.take(limit.coerceIn(1, 50))

    // ------------------------------------------------------------------ account

    data class AccountInfo(
        val name: String,
        val handle: String = "",
        val avatarUrl: String = "",
        val loggedIn: Boolean = true,
    )

    /**
     * Validates the stored cookie against account_menu. Returns null when not
     * signed in; throws `login_expired` when a cookie exists but is rejected,
     * so the UI can prompt re-login instead of pretending to be connected.
     */
    suspend fun account(): AccountInfo? {
        if (!isLoggedInCookie(cookieProvider())) return null
        val body = webBody()
        val json = post("account/account_menu", body, clientVersion = webRemixVersion())
        val name = RendererParser.findFirstString(json, "accountName")
            ?: RendererParser.findFirstString(json, "name")
        if (name.isNullOrBlank()) throw InnerTubeException("login_expired")
        val handle = RendererParser.findFirstString(json, "channelHandle").orEmpty()
        return AccountInfo(
            name = name,
            handle = handle,
            avatarUrl = RendererParser.findAvatarUrl(json),
            loggedIn = true,
        )
    }

    suspend fun accountName(): String? = runCatching { account()?.name }.getOrNull()

    // ------------------------------------------------------------------ streams

    /**
     * One adaptive format with the byte ranges a DASH SegmentBase
     * manifest needs (init + sidx index). Only formats carrying both
     * ranges become renditions; without them ABR seeking cannot map
     * time to bytes and the progressive merging fallback is used.
     */
    data class AdaptiveRendition(
        val itag: Int,
        val url: String,
        val mimeType: String,
        val codecs: String,
        val width: Int = 0,
        val height: Int = 0,
        val bitrate: Int = 0,
        val fps: Int = 0,
        val sampleRateHz: Int = 0,
        val initStart: Long = -1L,
        val initEnd: Long = -1L,
        val indexStart: Long = -1L,
        val indexEnd: Long = -1L,
        val contentLength: Long = 0L,
        /** Source qualityLabel, e.g. "720p60"; "" when absent. */
        val qualityLabel: String = "",
    ) {
        val hasRanges: Boolean
            get() = initStart >= 0 && initEnd >= initStart &&
                indexStart >= 0 && indexEnd >= indexStart

        /** ISO-BMFF container: indexRange is a real `sidx` box that
         *  Media3 DASH SegmentBase can parse (WebM Cues cannot). */
        val isMp4: Boolean
            get() = mimeType.substringBefore(';').trim()
                .endsWith("/mp4", ignoreCase = true)
    }

    data class StreamInfo(
        val url: String,
        val mimeType: String,
        val bitrate: Int,
        val durationMs: Long,
        val codec: String = "",
        val sampleRateHz: Int = 0,
        val expiresAtMs: Long = 0L,
        val isVideo: Boolean = false,
        val isVideoAvailable: Boolean = false,
        val videoUrl: String = "",
        val dashManifestUrl: String = "",
        val width: Int = 0,
        val height: Int = 0,
        val clientName: String = "",
        /** Persona user-agent the stream URL was minted for. */
        val userAgent: String = "",
        val contentLength: Long = 0L,
        val itag: Int = 0,
        /** Source loudness offset (dB) from the format, null if absent. */
        val loudnessDb: Double? = null,
        /** Adaptive video-only part paired with [url] (audio) when
         *  [isVideo] and [videoUrl] is set; 0 for muxed/audio-only. */
        val videoItag: Int = 0,
        val videoContentLength: Long = 0L,
        /**
         * Full adaptive video ladder (ascending height, one rendition
         * per height, H.264 when offered) for Media3 ABR via a locally
         * generated DASH manifest. Empty when the client served no
         * ranged adaptive video; [videoUrl] merging is the fallback.
         */
        val videoRenditions: List<AdaptiveRendition> = emptyList(),
        /** The chosen audio format as a DASH rendition, when ranged. */
        val audioRendition: AdaptiveRendition? = null,
        /**
         * AAC (mp4a) audio rendition for the DASH manifest when the
         * chosen audio format is Opus/WebM. The video ladder is H.264
         * MP4 with sidx indexes; an Opus/WebM audio set (Cues index,
         * different container family) is the fragile half of a mixed
         * manifest on device decoders, while AAC/MP4 + H.264/MP4 is
         * the combination every client persona itself plays. Audio
         * mode and the merging fallback keep the chosen (Opus) format
         * untouched — this only feeds the generated manifest.
         */
        val dashAudioRendition: AdaptiveRendition? = null,
    ) {
        /**
         * Audio rendition the DASH manifest should carry, if any.
         * MP4 only: Media3's SegmentBase support parses an ISO-BMFF
         * `sidx` box from indexRange, but a WebM/Opus indexRange
         * points at EBML Cues — the chunk source then never loads a
         * segment (black picture, endless buffering, audio from the
         * other adaptation set still playing). No AAC rendition
         * means no DASH ladder; merging progressive parts is the
         * honest fallback.
         */
        val manifestAudioRendition: AdaptiveRendition?
            get() = dashAudioRendition?.takeIf { it.hasRanges && it.isMp4 }
                ?: audioRendition?.takeIf { it.hasRanges && it.isMp4 }

        /** True when a real ABR ladder can be built for this stream. */
        val hasAdaptiveLadder: Boolean
            get() = isVideo && videoRenditions.isNotEmpty() &&
                manifestAudioRendition != null && durationMs > 0L
        val qualityCode: String get() = StreamQuality.code(mimeType, bitrate)
        // Label from the audio codec, not the container mime: a muxed
        // fallback is video/mp4 but its audio is AAC, and its bitrate
        // field stays 0 (unknown) instead of claiming the video total.
        val qualityLabel: String
            get() = StreamQuality.label(
                if (codec.isBlank()) mimeType else "audio/$codec", bitrate, sampleRateHz,
            )
        fun isFresh(nowMs: Long = System.currentTimeMillis()): Boolean =
            expiresAtMs <= 0L || nowMs < expiresAtMs - EXPIRY_SAFETY_MS
    }

    /**
     * Resolve a playable stream. Native player clients are tried in order with
     * whole personas (client name/version, user-agent and device fields agree),
     * on www.youtube.com, without the web cookie. Only formats with a plain
     * direct URL are accepted — ciphered/SABR-only responses are skipped, never
     * deciphered. The chosen URL is probed with a small Range request so a
     * 403-ing URL falls through to the next client instead of failing playback.
     *
     * With [wantVideo], a progressive (muxed audio+video) format is preferred;
     * when only separate adaptive video exists it is exposed via
     * [StreamInfo.videoUrl]/[StreamInfo.dashManifestUrl] and the audio URL
     * stays primary, so audio playback never breaks for lack of a muxer.
     */
    /**
     * Resolve a playable stream, recording one [StreamAttempt] per client for
     * the in-app diagnostics screen (never URLs/cookies/tokens).
     *
     * Client order follows the Dec 2026 reality (docs/PLAYBACK-AUDIT.md):
     * ANDROID_VR anonymous died in Aug 2026 (403 after ~1 MiB), IOS and
     * ANDROID_MUSIC are PO-token gated, WEB_REMIX is signatureCipher/SABR.
     * VISIONOS serves direct plain-URL audio with only a coherent
     * visitorData; IOS_PRODUCER serves a muxed itag 18 as last resort.
     * A LOGIN_REQUIRED wall triggers exactly one visitor rotation + retry of
     * the tokenless clients, never a hammer loop.
     */
    suspend fun resolveStream(
        videoId: String,
        targetBitrateBps: Int,
        capBitrateBps: Int = 0,
        wantVideo: Boolean = false,
        excludedClients: Set<String> = emptySet(),
        maxVideoHeight: Int = DEFAULT_MAX_VIDEO_HEIGHT,
    ): StreamInfo {
        if (excludedClients.isEmpty()) {
            cachedStream(
                videoId, targetBitrateBps, capBitrateBps, wantVideo, maxVideoHeight,
            )?.let { return it }
        }
        val _ = runCatching { webRemixVersion() }
        val errors = mutableListOf<InnerTubeException>()
        // A wantVideo resolve that only got audio from one client is
        // NOT a success: personas differ per egress (one may serve
        // SABR/cipher-only video while the next serves a plain
        // adaptive ladder), so keep trying every client and only
        // fall back to the audio-only answer when none had video.
        // Accepting the first audio-only answer is why the Video
        // toggle reported unavailable on device while other clients
        // had a playable ladder. The fallback is never cached under
        // the video key, so it cannot poison later attempts.
        var audioOnlyFallback: StreamInfo? = null
        var rotatedVisitor = false
        var clients = PLAYER_CLIENTS.filter { it.name !in excludedClients }
        while (true) {
            for (client in clients) {
                val startedAt = System.currentTimeMillis()
                try {
                    val json = playerResponse(videoId, client)
                    val playability = json.optJSONObject("playabilityStatus")
                    val status = playability?.optString("status").orEmpty()
                    if (status != "OK") {
                        val reason = playability?.optString("reason").orEmpty()
                        val code = playabilityCode(status, reason)
                        recordAttempt(
                            StreamAttempt(
                                atMs = startedAt, videoId = videoId, client = client.name,
                                outcome = code, playability = status,
                                detail = reason.take(120),
                            ),
                        )
                        throw InnerTubeException(code)
                    }
                    var stream = pickStream(
                        json, targetBitrateBps, capBitrateBps, wantVideo, client,
                        maxVideoHeight,
                    )
                    if (stream == null) {
                        recordAttempt(
                            StreamAttempt(
                                atMs = startedAt, videoId = videoId, client = client.name,
                                outcome = "stream_no_direct_format", playability = status,
                                detail = formatSummary(json),
                            ),
                        )
                        throw InnerTubeException("stream_no_direct_format")
                    }
                    // A video part that 403s would freeze the picture while
                    // audio plays; probe it too and fall through to the
                    // next client instead of enabling a broken video.
                    val videoProbeOk = !wantVideo || !stream.isVideo ||
                        stream.videoUrl.isBlank() ||
                        probe(
                            stream.copy(
                                url = stream.videoUrl,
                                contentLength = stream.videoContentLength,
                            ),
                        )
                    if (wantVideo && !stream.isVideo) {
                        recordAttempt(
                            StreamAttempt(
                                atMs = startedAt, videoId = videoId, client = client.name,
                                outcome = "video_no_direct_format", playability = status,
                                itag = stream.itag, mimeType = stream.mimeType,
                                bitrate = stream.bitrate,
                                detail = formatSummary(json),
                            ),
                        )
                        if (audioOnlyFallback == null && probe(stream)) {
                            audioOnlyFallback = stream
                        }
                        throw InnerTubeException("video_no_direct_format")
                    }
                    // Probe what DASH will actually play, not just
                    // the merging parts: the manifest audio rendition
                    // (AAC, different URL than the chosen Opus) and a
                    // ladder rendition. Either 403ing used to surface
                    // only as a DASH failure + fallback swap after
                    // the user already switched to video; degrading
                    // here keeps the controller's choice honest and
                    // the cached stream consistent with the manifest
                    // the service will generate.
                    if (wantVideo && stream.hasAdaptiveLadder) {
                        val manifestAudio = stream.manifestAudioRendition
                        if (manifestAudio != null &&
                            manifestAudio.itag != stream.itag &&
                            !probe(
                                stream.copy(
                                    url = manifestAudio.url,
                                    contentLength = manifestAudio.contentLength,
                                ),
                            )
                        ) {
                            Log.w(TAG, "dash audio probe failed " +
                                "client=${client.name} itag=${manifestAudio.itag}")
                            stream = if (stream.audioRendition?.hasRanges == true) {
                                stream.copy(dashAudioRendition = null)
                            } else {
                                stream.copy(videoRenditions = emptyList())
                            }
                        }
                    }
                    if (wantVideo && stream.hasAdaptiveLadder) {
                        val ladderProbe = stream.videoRenditions
                            .lastOrNull { it.height <= DEFAULT_MAX_VIDEO_HEIGHT }
                            ?: stream.videoRenditions.firstOrNull()
                        if (ladderProbe != null &&
                            ladderProbe.url != stream.videoUrl &&
                            !probe(
                                stream.copy(
                                    url = ladderProbe.url,
                                    contentLength = ladderProbe.contentLength,
                                ),
                            )
                        ) {
                            Log.w(TAG, "dash ladder probe failed " +
                                "client=${client.name} itag=${ladderProbe.itag} " +
                                "height=${ladderProbe.height}")
                            stream = stream.copy(videoRenditions = emptyList())
                        }
                    }
                    if (!probe(stream) || !videoProbeOk) {
                        recordAttempt(
                            StreamAttempt(
                                atMs = startedAt, videoId = videoId, client = client.name,
                                outcome = "stream_probe_failed", playability = status,
                                itag = stream.itag, mimeType = stream.mimeType,
                                bitrate = stream.bitrate,
                            ),
                        )
                        throw InnerTubeException("stream_probe_failed")
                    }
                    recordAttempt(
                        StreamAttempt(
                            atMs = startedAt, videoId = videoId, client = client.name,
                            outcome = "ok", playability = status, itag = stream.itag,
                            mimeType = stream.mimeType, bitrate = stream.bitrate,
                            durationMs = stream.durationMs,
                            videoItag = stream.videoItag,
                            videoHeight = stream.height,
                            videoCodecs = stream.videoRenditions
                                .firstOrNull { it.itag == stream.videoItag }
                                ?.codecs.orEmpty(),
                        ),
                    )
                    Log.i(TAG, "stream resolved client=${client.name} itag=${stream.itag} " +
                        "mime=${stream.mimeType} bitrate=${stream.bitrate}")
                    cacheStream(
                        videoId, targetBitrateBps, capBitrateBps, wantVideo, stream,
                        maxVideoHeight,
                    )
                    return stream
                } catch (e: Exception) {
                    val code = (e as? InnerTubeException)?.code ?: "stream_unavailable"
                    if (code !in RECORDED_CODES) {
                        recordAttempt(
                            StreamAttempt(
                                atMs = startedAt, videoId = videoId, client = client.name,
                                outcome = code,
                                httpCode = (e as? InnerTubeException)?.httpCode ?: 0,
                            ),
                        )
                    }
                    Log.w(TAG, "stream client=${client.name} failed code=$code")
                    errors += (e as? InnerTubeException) ?: InnerTubeException(code)
                }
            }
            // One visitor rotation when every tokenless client hit the bot
            // wall: a fresh server-issued visitor often clears it, hammering
            // the same visitor only extends the block.
            val botWalled = errors.any { it.code == "stream_login_required" } &&
                errors.none { it.code == "stream_probe_failed" }
            if (audioOnlyFallback != null) {
                // Every client was tried; none served direct video.
                // Hand back the honest audio-only stream (uncached
                // under the video key) so the caller can say video
                // is unavailable without touching audio playback.
                return audioOnlyFallback
            }
            if (!rotatedVisitor && botWalled && excludedClients.isEmpty()) {
                rotatedVisitor = true
                cachedVisitorData = null
                val _ = runCatching { webRemixVersion() }
                clients = PLAYER_CLIENTS.filter { it.name in TOKENLESS_CLIENTS }
                continue
            }
            break
        }
        throw errors.firstOrNull { it.code == "stream_probe_failed" }
            ?: errors.firstOrNull { it.code == "stream_login_required" }
            ?: errors.firstOrNull()
            ?: InnerTubeException("stream_unavailable")
    }

    /** Map playability status+reason to a stable, human-mappable code. */
    internal fun playabilityCode(status: String, reason: String): String {
        val r = reason.lowercase(Locale.ROOT)
        return when {
            status == "LOGIN_REQUIRED" && ("age" in r || "confirm your age" in r) ->
                "stream_age_restricted"
            status == "LOGIN_REQUIRED" -> "stream_login_required"
            status == "UNPLAYABLE" && ("private" in r || "unavailable" in r) ->
                "stream_unavailable"
            status == "UNPLAYABLE" || status == "ERROR" -> "stream_unplayable"
            else -> "stream_unavailable"
        }
    }

    /** Counts only, for diagnostics: how many formats were direct vs cipher. */
    private fun formatSummary(json: JSONObject): String {
        val streaming = json.optJSONObject("streamingData") ?: return "no streamingData"
        val adaptive = streaming.optJSONArray("adaptiveFormats")
        var direct = 0
        var cipher = 0
        var videoDirect = 0
        var videoCipher = 0
        if (adaptive != null) {
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType")
                val hasUrl = f.optString("url").isNotBlank()
                when {
                    mime.startsWith("audio/") -> if (hasUrl) direct++ else cipher++
                    mime.startsWith("video/") ->
                        if (hasUrl) videoDirect++ else videoCipher++
                }
            }
        }
        val sabr = if (streaming.optString("serverAbrStreamingUrl").isNotBlank()) " sabr=yes" else ""
        return "audioDirect=$direct audioCipher=$cipher " +
            "videoDirect=$videoDirect videoCipher=$videoCipher$sabr"
    }

    /** Song info sheet data: views/description plus best audio format facts. */
    suspend fun songInfo(videoId: String): SongAudioInfo {
        var lastError: Exception? = null
        for (client in PLAYER_CLIENTS) {
            try {
                val json = playerResponse(videoId, client)
                val details = json.optJSONObject("videoDetails")
                val stream = pickStream(json, targetBitrateBps = 0, capBitrateBps = 0, wantVideo = false, client)
                return SongAudioInfo(
                    codec = stream?.codec.orEmpty(),
                    mimeType = stream?.mimeType.orEmpty(),
                    bitrateBps = stream?.bitrate ?: 0,
                    sampleRateHz = stream?.sampleRateHz ?: 0,
                    qualityCode = stream?.qualityCode ?: "quality_unknown",
                    qualityLabel = stream?.qualityLabel.orEmpty(),
                    durationMs = stream?.durationMs ?: 0L,
                    views = details?.optString("viewCount")?.toLongOrNull() ?: -1L,
                    description = details?.optString("shortDescription").orEmpty(),
                    isVideoAvailable = stream?.isVideoAvailable ?: false,
                    itag = stream?.itag ?: 0,
                )
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: InnerTubeException("stream_unavailable")
    }

    /**
     * Caption tracks for [videoId] from the player response, or null when
     * no client could answer. Most official-audio uploads have no captions
     * section at all; that is a normal empty result, not an error, and the
     * first client that answers decides it (no per-client retry storm).
     * Clients that error (login/age gates) fall through to the next.
     * Signed baseUrls are returned for immediate use only, never stored.
     */
    suspend fun captionTracklist(videoId: String): CaptionTracklist? {
        var answered = false
        // Caption-bearing personas first: the stream-first order leads with
        // VISIONOS, whose player response may omit captions entirely.
        val captionClients = PLAYER_CLIENTS.sortedBy { client ->
            when (client.name) {
                "ANDROID" -> 0
                "WEB_REMIX" -> 1
                "IOS" -> 2
                "ANDROID_MUSIC" -> 3
                else -> 4
            }
        }
        for (client in captionClients) {
            val json = runCatching { playerResponse(videoId, client) }.getOrNull()
                ?: continue
            answered = true
            Captions.parseTracklist(json)?.let { return it }
            // Answered without a captions section: other personas would
            // see the same upload, so do not burn more player requests.
            break
        }
        return if (answered) CaptionTracklist(emptyList(), emptyList()) else null
    }

    private suspend fun playerResponse(videoId: String, client: PlayerClient): JSONObject {
        val extra = JSONObject()
        client.extra.forEach { (k, v) -> extra.put(k, v) }
        val body = context(client.name, client.version, extra, includeVisitor = true)
            .put("videoId", videoId)
            .put("racyCheckOk", true)
            .put("contentCheckOk", true)
        return post(
            endpoint = "player",
            body = body,
            clientName = client.name,
            clientVersion = client.version,
            host = client.host,
            authenticated = client.authenticated,
            userAgent = client.userAgent,
        )
    }

    internal fun pickStream(
        json: JSONObject,
        targetBitrateBps: Int,
        capBitrateBps: Int,
        wantVideo: Boolean,
        client: PlayerClient,
        maxVideoHeight: Int = DEFAULT_MAX_VIDEO_HEIGHT,
    ): StreamInfo? {
        val streaming = json.optJSONObject("streamingData") ?: return null
        val durationSec = json.optJSONObject("videoDetails")
            ?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
        val expiresInSec = streaming.optLong("expiresInSeconds", 0L)
        val dash = streaming.optString("dashManifestUrl")

        // Precise duration: lengthSeconds is whole seconds, so a
        // DASH manifest built from it ends up to ~1s early (last
        // segment clipped, seek-to-end and A/V end-sync off, worst
        // on podcast episodes). approxDurationMs on the formats is
        // the real media duration; the companion helper sanity-
        // checks it against lengthSeconds.
        fun approxMs(format: JSONObject?): Long =
            format?.optString("approxDurationMs")?.toLongOrNull() ?: 0L
        fun durationMsOf(vararg formats: JSONObject?): Long =
            streamDurationMs(durationSec, formats.map { approxMs(it) })

        fun formatsOf(key: String): List<JSONObject> {
            val arr = streaming.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                // Plain URL only: never signatureCipher/cipher formats.
                .filter { it.optString("url").isNotBlank() }
        }

        fun expiresAt(url: String): Long {
            val expire = Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
            return when {
                expire != null && expire > 0 -> expire * 1000L
                expiresInSec > 0 -> System.currentTimeMillis() + expiresInSec * 1000L
                else -> System.currentTimeMillis() + DEFAULT_STREAM_TTL_MS
            }
        }

        // averageBitrate is the format's real mean rate when present;
        // the nominal bitrate field overstates VBR audio.
        fun effectiveBitrate(format: JSONObject): Int =
            format.optInt("averageBitrate").takeIf { it > 0 } ?: format.optInt("bitrate")

        val adaptive = formatsOf("adaptiveFormats")
        val progressive = formatsOf("formats")
        val audio = adaptive.filter { it.optString("mimeType").startsWith("audio/") }
            .sortedWith(
                compareBy<JSONObject> { effectiveBitrate(it) }
                    .thenBy { if (StreamQuality.codecOf(it.optString("mimeType")) == "opus") 0 else 1 },
            )
        // Height, then codec family: at the same height H.264 wins
        // over VP9/AV1 (hardware decode everywhere; an AV1 part on a
        // phone without AV1 hardware is a black/heavy picture).
        val videoOnly = adaptive.filter { it.optString("mimeType").startsWith("video/") }
            .sortedWith(
                compareBy<JSONObject> { it.optInt("height") }
                    .thenBy { codecFamilyRank(it.optString("mimeType")) },
            )
        val muxed = progressive.filter { it.optString("mimeType").startsWith("video/") }
            .sortedBy { it.optInt("height") }
        fun renditionOf(format: JSONObject): AdaptiveRendition {
            val mime = format.optString("mimeType")
            fun range(key: String): Pair<Long, Long> {
                val obj = format.optJSONObject(key)
                val start = obj?.optString("start")?.toLongOrNull() ?: -1L
                val end = obj?.optString("end")?.toLongOrNull() ?: -1L
                return start to end
            }
            val (initStart, initEnd) = range("initRange")
            val (indexStart, indexEnd) = range("indexRange")
            return AdaptiveRendition(
                itag = format.optInt("itag"),
                url = format.optString("url"),
                mimeType = mime.substringBefore(';').trim(),
                codecs = Regex("codecs=\"([^\"]+)\"").find(mime)
                    ?.groupValues?.get(1)?.substringBefore(',')?.trim().orEmpty(),
                width = format.optInt("width"),
                height = format.optInt("height"),
                bitrate = effectiveBitrate(format),
                fps = format.optInt("fps"),
                sampleRateHz = format.optString("audioSampleRate").toIntOrNull() ?: 0,
                initStart = initStart,
                initEnd = initEnd,
                indexStart = indexStart,
                indexEnd = indexEnd,
                contentLength = format.optString("contentLength").toLongOrNull() ?: 0L,
                qualityLabel = format.optString("qualityLabel"),
            )
        }

        /**
         * ABR ladder: ranged adaptive video up to 1080p, one rendition
         * per height (highest bitrate wins). H.264 only when offered —
         * hardware decode on every target phone and no mid-stream codec
         * switch; VP9/AV1 software decode would burn battery for the
         * same heights. Quality ceilings are NOT applied here: the
         * track selector enforces them live, so changing quality or
         * network never needs a re-resolve.
         */
        fun videoLadder(): List<AdaptiveRendition> =
            selectLadder(videoOnly.map(::renditionOf))

        /**
         * Best ranged AAC audio format for the DASH manifest (see
         * [StreamInfo.dashAudioRendition]). Same target/cap policy as
         * the chosen audio format, restricted to audio/mp4 so the
         * manifest stays one container family with sidx indexes.
         * Null when the client served no ranged AAC (manifest then
         * uses the chosen audio rendition as before).
         */
        fun dashAudioRendition(
            targetBps: Int,
            capBps: Int,
        ): AdaptiveRendition? {
            val aac = audio.filter {
                it.optString("mimeType").startsWith("audio/mp4")
            }
            if (aac.isEmpty()) return null
            val picked = aac[
                StreamQuality.pickIndex(
                    aac.map { effectiveBitrate(it) }, targetBps, capBps,
                )
            ]
            return renditionOf(picked)
                .takeIf { it.hasRanges && it.url.isNotBlank() }
        }

        val videoAvailable = videoOnly.isNotEmpty() || muxed.isNotEmpty() || dash.isNotBlank()
        val heightCap = maxVideoHeight.coerceAtLeast(144)
        // Merging/progressive video part: H.264 first (hardware decode
        // everywhere), tallest at or under the cap. The old
        // lastOrNull over a height-then-codec-rank sort picked the
        // WORST codec at the tallest height (AV1 at 468p over AVC at
        // 468p) — software decode, black/heavy picture on phones
        // without AV1 hardware while audio played on.
        val mergingRendition = selectMergingRendition(
            videoOnly.map(::renditionOf), heightCap,
        )
        val adaptiveVideo = mergingRendition?.let { picked ->
            videoOnly.firstOrNull {
                it.optInt("itag") == picked.itag &&
                    it.optString("url") == picked.url
            }
        }

        if (wantVideo && audio.isNotEmpty() && adaptiveVideo != null) {
            // The normal VISIONOS answer: adaptive audio + adaptive
            // video-only, no muxed format at all. This IS playable video
            // (the service merges the two parts); treating only muxed
            // formats as video is why the Video toggle always failed.
            val chosenAudio = audio[
                StreamQuality.pickIndex(
                    audio.map { effectiveBitrate(it) }, targetBitrateBps, capBitrateBps,
                )
            ]
            val mime = chosenAudio.optString("mimeType")
            return StreamInfo(
                url = chosenAudio.optString("url"),
                mimeType = mime,
                bitrate = effectiveBitrate(chosenAudio),
                durationMs = durationMsOf(chosenAudio, adaptiveVideo),
                codec = StreamQuality.codecOf(mime),
                sampleRateHz = chosenAudio.optString("audioSampleRate").toIntOrNull() ?: 0,
                expiresAtMs = expiresAt(chosenAudio.optString("url")),
                isVideo = true,
                isVideoAvailable = true,
                videoUrl = adaptiveVideo.optString("url"),
                dashManifestUrl = dash,
                width = adaptiveVideo.optInt("width"),
                height = adaptiveVideo.optInt("height"),
                clientName = client.name,
                userAgent = client.userAgent,
                contentLength = chosenAudio.optString("contentLength").toLongOrNull() ?: 0L,
                itag = chosenAudio.optInt("itag"),
                loudnessDb = if (chosenAudio.has("loudnessDb")) {
                    chosenAudio.optDouble("loudnessDb").takeIf { !it.isNaN() }
                } else {
                    null
                },
                videoItag = adaptiveVideo.optInt("itag"),
                videoContentLength = adaptiveVideo.optString("contentLength")
                    .toLongOrNull() ?: 0L,
                videoRenditions = videoLadder(),
                audioRendition = renditionOf(chosenAudio)
                    .takeIf { it.hasRanges && it.url.isNotBlank() },
                dashAudioRendition = dashAudioRendition(
                    targetBitrateBps, capBitrateBps,
                ),
            )
        }

        if (wantVideo && muxed.isNotEmpty()) {
            // Muxed fallback (e.g. IOS_PRODUCER itag 18): tallest at or
            // under the cap to save data.
            val chosen = muxed.lastOrNull { it.optInt("height") in 1..heightCap }
                ?: muxed.first()
            val mime = chosen.optString("mimeType")
            return StreamInfo(
                url = chosen.optString("url"),
                mimeType = mime,
                bitrate = chosen.optInt("bitrate"),
                durationMs = durationMsOf(chosen),
                codec = StreamQuality.codecOf(mime),
                sampleRateHz = chosen.optString("audioSampleRate").toIntOrNull() ?: 0,
                expiresAtMs = expiresAt(chosen.optString("url")),
                isVideo = true,
                isVideoAvailable = true,
                dashManifestUrl = dash,
                width = chosen.optInt("width"),
                height = chosen.optInt("height"),
                clientName = client.name,
                userAgent = client.userAgent,
                contentLength = chosen.optString("contentLength").toLongOrNull() ?: 0L,
                itag = chosen.optInt("itag"),
            )
        }

        if (audio.isEmpty()) {
            // IOS_PRODUCER serves only a muxed progressive format (itag 18,
            // 360p video + AAC). Media3 plays its audio track, so it is a
            // valid last-resort audio source rather than no stream at all.
            val muxedAudio = muxed.firstOrNull() ?: return null
            val muxedMime = muxedAudio.optString("mimeType")
            return StreamInfo(
                url = muxedAudio.optString("url"),
                mimeType = muxedMime,
                // Total muxed bitrate includes video; the audio rate is
                // unknown, so the badge must not claim it.
                bitrate = 0,
                durationMs = durationMsOf(muxedAudio),
                codec = "aac",
                sampleRateHz = muxedAudio.optString("audioSampleRate").toIntOrNull() ?: 0,
                expiresAtMs = expiresAt(muxedAudio.optString("url")),
                isVideo = false,
                isVideoAvailable = true,
                dashManifestUrl = dash,
                width = muxedAudio.optInt("width"),
                height = muxedAudio.optInt("height"),
                clientName = client.name,
                userAgent = client.userAgent,
                contentLength = muxedAudio.optString("contentLength").toLongOrNull() ?: 0L,
                itag = muxedAudio.optInt("itag"),
            )
        }
        val chosenAudio = audio[
            StreamQuality.pickIndex(
                audio.map { effectiveBitrate(it) }, targetBitrateBps, capBitrateBps,
            )
        ]
        val mime = chosenAudio.optString("mimeType")
        val bestVideo = adaptiveVideo
        return StreamInfo(
            url = chosenAudio.optString("url"),
            mimeType = mime,
            bitrate = effectiveBitrate(chosenAudio),
            durationMs = durationMsOf(chosenAudio),
            codec = StreamQuality.codecOf(mime),
            sampleRateHz = chosenAudio.optString("audioSampleRate").toIntOrNull() ?: 0,
            expiresAtMs = expiresAt(chosenAudio.optString("url")),
            isVideo = false,
            isVideoAvailable = videoAvailable,
            videoUrl = bestVideo?.optString("url").orEmpty(),
            dashManifestUrl = dash,
            width = bestVideo?.optInt("width") ?: 0,
            height = bestVideo?.optInt("height") ?: 0,
            clientName = client.name,
            userAgent = client.userAgent,
            contentLength = chosenAudio.optString("contentLength").toLongOrNull() ?: 0L,
            itag = chosenAudio.optInt("itag"),
            loudnessDb = if (chosenAudio.has("loudnessDb")) {
                chosenAudio.optDouble("loudnessDb").takeIf { !it.isNaN() }
            } else {
                null
            },
            videoItag = bestVideo?.optInt("itag") ?: 0,
            videoContentLength = bestVideo?.optString("contentLength")?.toLongOrNull() ?: 0L,
        )
    }

    /**
     * Range probes the way ExoPlayer will read: the head (container header)
     * and, for larger files, the tail (MP4 moov often lives there). A URL
     * that 403s on either would stall playback with unknown duration, so it
     * falls through to the next client instead. Persona user-agent, because
     * googlevideo URLs are minted per client.
     */
    private suspend fun probe(stream: StreamInfo): Boolean = withContext(Dispatchers.IO) {
        val ranges = probeRanges(stream.contentLength)
        ranges.all { (start, end) ->
            runCatching {
                val request = Request.Builder()
                    .url(stream.url)
                    .header("User-Agent", stream.userAgent.ifBlank { Http.USER_AGENT })
                    .header("Range", "bytes=$start-$end")
                    .build()
                Http.fastClient.newCall(request).execute().use { response ->
                    if (response.code != 200 && response.code != 206) return@use false
                    val type = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                    type.startsWith("audio/") || type.startsWith("video/") ||
                        type.contains("octet-stream") || type.isBlank()
                }
            }.getOrDefault(false)
        }
    }

    internal fun probeRanges(contentLength: Long): List<Pair<Long, Long>> =
        if (contentLength > 1_048_576L) {
            listOf(0L to 65_535L, (contentLength - 65_536L) to (contentLength - 1L))
        } else {
            listOf(0L to 65_535L)
        }

    internal data class PlayerClient(
        val name: String,
        val version: String,
        val userAgent: String,
        val extra: Map<String, Any>,
        /** Signed-in WEB_REMIX fallback: carries the user's own cookie. */
        val authenticated: Boolean = false,
        val host: String = "www.youtube.com",
    )

    /** One resolve attempt, safe to show/copy: no URL, cookie or token. */
    data class StreamAttempt(
        val atMs: Long,
        val videoId: String,
        val client: String,
        val outcome: String,
        val playability: String = "",
        val httpCode: Int = 0,
        val itag: Int = 0,
        val mimeType: String = "",
        val bitrate: Int = 0,
        val durationMs: Long = 0L,
        val detail: String = "",
        val videoItag: Int = 0,
        val videoHeight: Int = 0,
        val videoCodecs: String = "",
    ) {
        fun toLine(): String = buildString {
            append(client).append(' ').append(outcome)
            if (playability.isNotBlank()) append(" playability=").append(playability)
            if (httpCode != 0) append(" http=").append(httpCode)
            if (itag != 0) append(" itag=").append(itag)
            if (mimeType.isNotBlank()) append(' ').append(mimeType.substringBefore(';'))
            if (bitrate > 0) append(' ').append(bitrate / 1000).append("kbps")
            if (videoItag != 0) {
                append(" video itag=").append(videoItag)
                if (videoHeight > 0) append(' ').append(videoHeight).append('p')
                if (videoCodecs.isNotBlank()) append(' ').append(videoCodecs)
            }
            if (detail.isNotBlank()) append(" (").append(detail).append(')')
        }
    }

    companion object {
        // Public web-client key shipped in music.youtube.com page config.
        private const val TAG = "EuristicStream"
        private const val API_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
        private const val WEB_REMIX_FALLBACK_VERSION = "1.20250101.01.00"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val VERSION_CACHE_MS = 6L * 60 * 60 * 1000
        private const val DEFAULT_STREAM_TTL_MS = 5L * 60 * 60 * 1000
        private const val EXPIRY_SAFETY_MS = 60_000L
        const val DEFAULT_MAX_VIDEO_HEIGHT = 720
        private const val MAX_PLAYLIST_SONGS = 1000
        private const val MAX_CONTINUATION_HOPS = 20

        private val CLIENT_VERSION_REGEX = Regex("\"INNERTUBE_CLIENT_VERSION\"\\s*:\\s*\"([^\"]+)\"")
        private val VISITOR_DATA_REGEX = Regex("\"VISITOR_DATA\"\\s*:\\s*\"([^\"]+)\"")

        // Player personas in evidence order (docs/PLAYBACK-AUDIT.md, Dec
        // 2026). Name, version, user-agent and device fields must agree.
        internal val PLAYER_CLIENTS = listOf(
            // VISIONOS: direct plain-URL audio (Opus 251 / AAC 140) with
            // only a coherent visitorData; no PO token, no decipher. The
            // legacy 0.1 persona is rejected since Sep 2026.
            PlayerClient(
                name = "VISIONOS",
                version = "1.02",
                userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
                    "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
                extra = mapOf(
                    "deviceModel" to "RealityDevice17,1",
                    "osName" to "visionOS",
                    "osVersion" to "26.5.23O471",
                ),
            ),
            // IOS_PRODUCER: muxed itag 18 only, no PO token/login; also
            // serves kids/explicit that VISIONOS refuses. Last-resort audio.
            PlayerClient(
                name = "IOS_PRODUCER",
                version = "0.147.945",
                userAgent = "com.google.ios.youtube.producer/0.147.945 " +
                    "(iPhone16,2; U; CPU iOS 18_5 like Mac OS X)",
                extra = mapOf(
                    "deviceModel" to "iPhone16,2",
                    "osName" to "iOS",
                    "osVersion" to "18.5",
                ),
            ),
            // ANDROID_VR anonymous died Aug 2026 (403 after ~1 MiB) but is
            // kept after the tokenless pair: some egresses still serve it,
            // and the head+tail probe rejects poisoned URLs.
            PlayerClient(
                name = "ANDROID_VR",
                version = "1.65.10",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; Quest 3) gzip",
                extra = mapOf(
                    "androidSdkVersion" to 32,
                    "deviceModel" to "Quest 3",
                    "osName" to "Android",
                    "osVersion" to "12L",
                ),
            ),
            PlayerClient(
                // Signed-in WEB_REMIX: the user's own session. Formats are
                // usually signatureCipher/SABR and are skipped until the
                // decipher+SABR phase lands; plain formats still play.
                name = "WEB_REMIX",
                version = WEB_REMIX_FALLBACK_VERSION,
                userAgent = WEB_USER_AGENT,
                extra = emptyMap(),
                authenticated = true,
                host = "music.youtube.com",
            ),
            PlayerClient(
                name = "ANDROID_MUSIC",
                version = "8.39.42",
                userAgent = "com.google.android.apps.youtube.music/8.39.42 (Linux; U; Android 14) gzip",
                extra = mapOf(
                    "androidSdkVersion" to 34,
                    "osName" to "Android",
                    "osVersion" to "14",
                ),
            ),
            PlayerClient(
                name = "IOS",
                version = "21.26.4",
                userAgent = "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_5 like Mac OS X)",
                extra = mapOf(
                    "deviceModel" to "iPhone16,2",
                    "osName" to "iOS",
                    "osVersion" to "18.5",
                ),
            ),
            PlayerClient(
                name = "ANDROID",
                version = "21.26.364",
                userAgent = "com.google.android.youtube/21.26.364 (Linux; U; Android 14) gzip",
                extra = mapOf(
                    "androidSdkVersion" to 34,
                    "osName" to "Android",
                    "osVersion" to "14",
                ),
            ),
        )

        // Process-wide stream cache: the playback service resolver and the UI
        // controller share entries, so a label lookup never re-probes a stream
        // the player is already using. URLs are never persisted to disk.
        private val streamCache = ConcurrentHashMap<String, StreamInfo>()

        private val RECORDED_CODES = setOf(
            "stream_login_required", "stream_age_restricted", "stream_unplayable",
            "stream_unavailable", "stream_no_direct_format", "stream_probe_failed",
            "video_no_direct_format",
        )
        private val TOKENLESS_CLIENTS = setOf("VISIONOS", "IOS_PRODUCER")

        /** Last resolve attempts, newest first, for Pengaturan > Diagnostik. */
        val streamAttempts = kotlinx.coroutines.flow.MutableStateFlow<List<StreamAttempt>>(emptyList())

        internal fun recordAttempt(attempt: StreamAttempt) {
            streamAttempts.value = (listOf(attempt) + streamAttempts.value).take(60)
        }

        private fun cacheKey(
            videoId: String,
            targetBitrateBps: Int,
            capBitrateBps: Int,
            wantVideo: Boolean,
            maxVideoHeight: Int = DEFAULT_MAX_VIDEO_HEIGHT,
        ): String =
            "$videoId|${targetBitrateBps.coerceAtLeast(0)}|${capBitrateBps.coerceAtLeast(0)}" +
                "|${if (wantVideo) "v$maxVideoHeight" else "a"}"

        fun cachedStream(
            videoId: String,
            targetBitrateBps: Int,
            capBitrateBps: Int = 0,
            wantVideo: Boolean = false,
            maxVideoHeight: Int = DEFAULT_MAX_VIDEO_HEIGHT,
        ): StreamInfo? {
            val key = cacheKey(
                videoId, targetBitrateBps, capBitrateBps, wantVideo, maxVideoHeight,
            )
            val hit = streamCache[key] ?: return null
            if (!hit.isFresh() || (wantVideo && !hit.isVideo)) {
                // An audio-only entry under a video key (older build)
                // must never satisfy a video resolve for its whole TTL.
                streamCache.remove(key, hit)
                return null
            }
            return hit
        }

        private fun cacheStream(
            videoId: String,
            targetBitrateBps: Int,
            capBitrateBps: Int,
            wantVideo: Boolean,
            info: StreamInfo,
            maxVideoHeight: Int = DEFAULT_MAX_VIDEO_HEIGHT,
        ) {
            if (streamCache.size > 256) streamCache.clear()
            streamCache[cacheKey(
                videoId, targetBitrateBps, capBitrateBps, wantVideo, maxVideoHeight,
            )] = info
        }

        /** Any fresh cached audio stream for [videoId], whatever tier
         *  resolved it (live quality switch same-format check). */
        fun cachedStreamAny(videoId: String): StreamInfo? =
            streamCache.entries.firstOrNull { (key, info) ->
                key.startsWith("$videoId|") && key.endsWith("|a") && info.isFresh()
            }?.value

        /** Drop every cached stream for [videoId] (expiry/403 recovery path). */
        fun invalidateStream(videoId: String) {
            streamCache.keys.removeAll { it.startsWith("$videoId|") }
        }

        fun isLoggedInCookie(cookie: String?): Boolean =
            !cookie.isNullOrBlank() && (cookie.contains("SAPISID=") || cookie.contains("__Secure-3PAPISID="))

        /**
         * Media duration for the DASH manifest / player timeline.
         * [approxMs] values are the formats' approxDurationMs (the
         * real duration, sub-second); [lengthSec] is whole seconds.
         * The approx value wins when it is plausible against
         * lengthSeconds (within 10% + 2s): a wild approx (live
         * edges, broken metadata) falls back to lengthSeconds, and
         * with neither the duration is honestly 0, which disables
         * the DASH ladder instead of building a broken manifest.
         */
        internal fun streamDurationMs(lengthSec: Long, approxMs: List<Long>): Long {
            val approx = approxMs.filter { it > 0L }.maxOrNull() ?: 0L
            val whole = lengthSec * 1000L
            return when {
                approx <= 0L -> whole
                whole <= 0L -> approx
                kotlin.math.abs(approx - whole) <= whole / 10 + 2_000L -> approx
                else -> whole
            }
        }

        /** Lower is more preferred: H.264 hardware-decodes everywhere. */
        internal fun codecFamilyRank(mimeOrCodecs: String): Int = when {
            "avc1" in mimeOrCodecs -> 0
            "vp09" in mimeOrCodecs || "vp9" in mimeOrCodecs -> 1
            "av01" in mimeOrCodecs -> 2
            "hev1" in mimeOrCodecs || "hvc1" in mimeOrCodecs -> 3
            else -> 4
        }

        internal fun codecFamily(codecs: String): String =
            codecs.substringBefore('.').lowercase()

        /**
         * ABR ladder from ranged adaptive video: ONE MP4 codec
         * family, one rendition per height (highest bitrate wins),
         * ascending.
         *
         * MP4 only is a hard container rule, not a preference:
         * Media3 DASH SegmentBase parses the indexRange as an
         * ISO-BMFF `sidx` box. A WebM/VP9 indexRange points at EBML
         * Cues, the segment index never parses, and the video chunk
         * source loads nothing — black picture + endless buffering
         * while the AAC audio set plays and position advances
         * (device verdict 2026-12-28, music + podcast). The old
         * coverage scoring picked VP9 in most real cases: a
         * letterboxed AVC ladder topping at 704 scored below VP9's
         * capped 720, and a 720p AVC ladder lost the rendition-count
         * tie-break to VP9 reaching 1080.
         *
         * Within MP4, H.264 wins whenever offered (hardware decode
         * on every target phone); AV1 only when no H.264 exists.
         * No MP4 video at all returns empty, which routes playback
         * to merging progressive parts instead of a broken manifest.
         */
        internal fun selectLadder(
            renditions: List<AdaptiveRendition>,
        ): List<AdaptiveRendition> {
            val ranged = renditions.filter {
                it.hasRanges && it.isMp4 &&
                    it.height in 1..VideoQualityPolicy.LADDER_MAX_HEIGHT &&
                    it.url.isNotBlank() && it.bitrate > 0
            }
            if (ranged.isEmpty()) return emptyList()
            val families = ranged.groupBy { codecFamily(it.codecs) }
            val best = families["avc1"]
                ?: families.values.minByOrNull {
                    codecFamilyRank(it.first().codecs)
                }
                ?: return emptyList()
            return best.groupBy { it.height }
                .values.map { sameHeight -> sameHeight.maxBy { it.bitrate } }
                .sortedBy { it.height }
        }

        /**
         * Single video part for the merging-progressive fallback (and
         * the stream's videoUrl): H.264 first, then other MP4, then
         * anything; tallest at or under [heightCap] within that
         * family, smallest above it only when the family offers
         * nothing lower. A playable 468p AVC part beats a 720p AV1
         * part the phone must software-decode into a black screen.
         */
        internal fun selectMergingRendition(
            renditions: List<AdaptiveRendition>,
            heightCap: Int,
        ): AdaptiveRendition? {
            val usable = renditions.filter {
                it.height > 0 && it.url.isNotBlank()
            }
            if (usable.isEmpty()) return null
            val cap = heightCap.coerceAtLeast(144)
            val families = usable.groupBy { codecFamily(it.codecs) }
            val orderedFamilies = listOfNotNull(
                families["avc1"],
                families.entries
                    .filter { it.key != "avc1" && it.value.any { r -> r.isMp4 } }
                    .minByOrNull { codecFamilyRank(it.value.first().codecs) }
                    ?.value,
                families.entries
                    .filter { it.key != "avc1" && it.value.none { r -> r.isMp4 } }
                    .minByOrNull { codecFamilyRank(it.value.first().codecs) }
                    ?.value,
            )
            for (family in orderedFamilies) {
                val sorted = family.sortedBy { it.height }
                val pick = sorted.lastOrNull { it.height <= cap }
                    ?: sorted.firstOrNull()
                if (pick != null) return pick
            }
            return null
        }
    }
}

/** Stable error codes; [message] equals [code] for UI mapping. */
class InnerTubeException(val code: String, val httpCode: Int = 0) : Exception(code)

/** Album/artist/playlist/podcast-show browse entry (not directly playable). */
data class BrowseEntry(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String = "",
    val kind: Kind = Kind.ALBUM,
    /** Release year parsed from the subtitle, blank when not served. */
    val year: String = "",
) {
    enum class Kind { ALBUM, ARTIST, PLAYLIST, PODCAST }
}

/** Audio facts for the song-info sheet; quality uses a stable code + label. */
data class SongAudioInfo(
    val codec: String = "",
    val mimeType: String = "",
    val bitrateBps: Int = 0,
    val sampleRateHz: Int = 0,
    val qualityCode: String = "quality_unknown",
    val qualityLabel: String = "",
    val durationMs: Long = 0L,
    val views: Long = -1L,
    val description: String = "",
    val fileSizeBytes: Long = -1L,
    val isVideoAvailable: Boolean = false,
    val itag: Int = 0,
    /** Concentus probe of a local .opus file actually decoded frames. */
    val opusProbeValid: Boolean = false,
    val opusChannels: Int = 0,
    val loudnessDb: Double? = null,
)

/** Pure quality labelling from mime/bitrate. Unit-tested. */
object StreamQuality {
    fun codecOf(mimeType: String): String {
        val codecs = Regex("codecs=\"([^\"]+)\"").find(mimeType)?.groupValues?.get(1).orEmpty()
        val first = codecs.split(",").firstOrNull()?.trim().orEmpty()
        return when {
            first.startsWith("opus") -> "opus"
            first.startsWith("mp4a") -> "aac"
            first.startsWith("flac") || mimeType.contains("flac") -> "flac"
            first.startsWith("vorbis") -> "vorbis"
            first.startsWith("avc") -> "h264"
            first.startsWith("vp9") || first.startsWith("vp09") -> "vp9"
            first.startsWith("av01") -> "av1"
            mimeType.contains("aac") -> "aac"
            mimeType.contains("opus") -> "opus"
            mimeType.contains("mpeg") -> "mp3"
            mimeType.contains("mp4") -> "aac"
            mimeType.contains("webm") -> "opus"
            else -> first.substringBefore(".")
        }
    }

    /** Stable code the UI maps to a localized word (Jernih/Standar/Hemat data…). */
    fun code(mimeType: String, bitrateBps: Int): String = when {
        mimeType.contains("flac") || codecOf(mimeType) == "flac" -> "quality_lossless"
        bitrateBps >= 256_000 -> "quality_high"
        bitrateBps >= 128_000 -> "quality_clear"
        bitrateBps >= 64_000 -> "quality_standard"
        bitrateBps > 0 -> "quality_data_saver"
        else -> "quality_unknown"
    }

    /** Neutral technical label, e.g. `OPUS · 160 kbps · 48 kHz`. */
    fun label(mimeType: String, bitrateBps: Int, sampleRateHz: Int = 0): String {
        val codec = codecOf(mimeType).uppercase(Locale.ROOT)
        val parts = mutableListOf<String>()
        if (codec.isNotBlank()) parts += codec
        if (bitrateBps > 0) parts += "${(bitrateBps + 500) / 1000} kbps"
        if (sampleRateHz > 0) {
            val khz = sampleRateHz / 1000.0
            parts += if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else "%.1f kHz".format(Locale.ROOT, khz)
        }
        return parts.joinToString(" · ")
    }

    fun localLabel(codec: String, bitrateBps: Int, sampleRateHz: Int): String =
        label("audio/$codec", bitrateBps, sampleRateHz)
            .ifBlank { codec.uppercase(Locale.ROOT) }

    /**
     * Index of the format nearest to [targetBps] among [bitratesBps]
     * (parallel to the caller's format list, pre-sorted so earlier wins
     * exact ties -- opus before AAC at equal bitrate). Rules:
     * - [capBps] > 0 is a hard ceiling (data saver): formats above it are
     *   excluded unless every format is above it, in which case the
     *   nearest (lowest) still plays rather than failing.
     * - [targetBps] <= 0 means best available (song-info probing).
     * - Unknown (<=0) bitrates are ignored unless all are unknown.
     * - Distance ties pick the higher bitrate.
     */
    fun pickIndex(bitratesBps: List<Int>, targetBps: Int, capBps: Int = 0): Int {
        if (bitratesBps.isEmpty()) return -1
        val known = bitratesBps.indices.filter { bitratesBps[it] > 0 }
        if (known.isEmpty()) return 0
        val pool = if (capBps > 0) {
            known.filter { bitratesBps[it] <= capBps }.ifEmpty { known }
        } else {
            known
        }
        if (targetBps <= 0) return pool.maxByOrNull { bitratesBps[it] } ?: pool.first()
        return pool.minWithOrNull(
            compareBy<Int> { kotlin.math.abs(bitratesBps[it] - targetBps) }
                .thenByDescending { bitratesBps[it] }
                .thenBy { it },
        ) ?: pool.first()
    }

    /**
     * Volume factor for a loudness target. [loudnessDb] is the source's
     * per-track offset (positive = louder than the reference the source
     * normalizes to, roughly -14 LUFS). Gain aims the track at
     * [targetLufs], clamped to [-12, +6] dB so a bad value cannot blast
     * or mute. Without source data only attenuation toward quieter
     * targets applies (never a fake boost). ORIGINAL (null target) = 1.
     */
    fun loudnessFactor(targetLufs: Int?, loudnessDb: Double?): Float {
        if (targetLufs == null) return 1f
        val gainDb = if (loudnessDb != null) {
            (targetLufs + 14.0 - loudnessDb).coerceIn(-12.0, 6.0)
        } else {
            minOf(0.0, (targetLufs + 16).toDouble())
        }
        return Math.pow(10.0, gainDb / 20.0).toFloat().coerceIn(0.1f, 2f)
    }

    /** Video may auto-enable only off metered networks; explicit user toggle always wins. */
    fun videoAllowed(metered: Boolean, userInitiated: Boolean): Boolean = userInitiated || !metered

    /**
     * Video height cap for the network: 720p normally, 360p when the
     * user explicitly asks for video on a metered network (data saver),
     * and 0 = do not auto-enable video on metered networks at all.
     */
    fun videoHeightCap(metered: Boolean, userInitiated: Boolean): Int = when {
        !metered -> 720
        userInitiated -> 360
        else -> 0
    }
}

/**
 * Generic InnerTube renderer walker: finds song items wherever they are nested.
 * Subtitle runs are classified by their navigation endpoint (artist/album page
 * type), never by position alone, so localized type labels cannot shift fields.
 */
object RendererParser {
    fun collectSongs(root: Any?): List<Song> {
        val out = mutableListOf<Song>()
        walk(root) { obj ->
            obj.optJSONObject("musicResponsiveListItemRenderer")?.let { parseListItem(it)?.let(out::add) }
            obj.optJSONObject("musicTwoRowItemRenderer")?.let { parseTwoRow(it)?.let(out::add) }
            obj.optJSONObject("playlistPanelVideoRenderer")?.let { parsePanelVideo(it)?.let(out::add) }
            // Podcast episodes on a show page / episode search arrive as
            // multi-row items, not responsive list items; without this
            // every episode was silently dropped by the parser.
            obj.optJSONObject("musicMultiRowListItemRenderer")?.let { parseMultiRow(it)?.let(out::add) }
        }
        return out.distinctBy { it.id }
    }

    /** Show/channel description shelf text, blank when not served. */
    fun findDescription(root: JSONObject): String {
        var description = ""
        walk(root) { obj ->
            if (description.isBlank()) {
                val shelf = obj.optJSONObject("musicDescriptionShelfRenderer")
                if (shelf != null) {
                    description = runsText(shelf.optJSONObject("description"))
                }
            }
        }
        return description
    }

    /**
     * Suggestion queries from a get_search_suggestions response:
     * searchSuggestionRenderer rows (suggestion runs, or the search
     * endpoint query they commit). Deduped, capped, order preserved.
     */
    fun parseSearchSuggestions(root: Any?): List<String> {
        val out = mutableListOf<String>()
        walk(root) { obj ->
            val renderer = obj.optJSONObject("searchSuggestionRenderer")
                ?: return@walk
            val text = runsText(renderer.optJSONObject("suggestion"))
                .ifBlank {
                    renderer.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("searchEndpoint")
                        ?.optString("query").orEmpty()
                }
                .trim()
            if (text.isNotBlank() && out.none { it.equals(text, true) }) {
                out += text
            }
        }
        return out.take(8)
    }

    fun collectEntries(root: Any?, kind: BrowseEntry.Kind): List<BrowseEntry> {
        val out = mutableListOf<BrowseEntry>()
        walk(root) { obj ->
            obj.optJSONObject("musicResponsiveListItemRenderer")?.let { parseEntryListItem(it, kind)?.let(out::add) }
            obj.optJSONObject("musicTwoRowItemRenderer")?.let { parseEntryTwoRow(it, kind)?.let(out::add) }
        }
        return out
    }

    fun collectSections(root: JSONObject): List<BrowseSection> {
        val sections = mutableListOf<BrowseSection>()
        walk(root) { obj ->
            val shelf = obj.optJSONObject("musicCarouselShelfRenderer")
                ?: obj.optJSONObject("musicShelfRenderer")
                ?: return@walk
            val header = shelf.optJSONObject("header")
            val title = header?.let { findFirstString(it, "text") }
                ?: findFirstString(shelf, "title")
                ?: return@walk
            val songs = collectSongs(shelf).distinctBy { it.id }
            if (songs.isNotEmpty() && sections.none { it.title == title }) {
                sections += BrowseSection(title, songs, browseIdOf(header ?: shelf))
            }
        }
        if (sections.isEmpty()) {
            val songs = collectSongs(root).distinctBy { it.id }
            if (songs.isNotEmpty()) sections += BrowseSection("", songs)
        }
        return sections
    }

    data class HeaderInfo(
        val title: String = "",
        val subtitle: String = "",
        val year: String = "",
        val artworkUrl: String = "",
    )

    fun findHeader(root: JSONObject): HeaderInfo {
        var header: JSONObject? = null
        walk(root) { obj ->
            if (header == null) {
                header = obj.optJSONObject("musicDetailHeaderRenderer")
                    ?: obj.optJSONObject("musicImmersiveHeaderRenderer")
                    ?: obj.optJSONObject("musicVisualHeaderRenderer")
                    ?: obj.optJSONObject("musicResponsiveHeaderRenderer")
            }
        }
        val h = header ?: return HeaderInfo()
        val title = runsText(h.optJSONObject("title"))
        val subtitleRuns = h.optJSONObject("subtitle")?.optJSONArray("runs")
        val classified = classifyRuns(subtitleRuns)
        val strapline = runsText(h.optJSONObject("straplineTextOne"))
        return HeaderInfo(
            title = title,
            subtitle = classified.artist.ifBlank { strapline },
            year = classified.year,
            artworkUrl = thumbnail(h),
        )
    }

    /**
     * Continuation token in either wire format: the modern
     * continuationItemRenderer/continuationCommand token, or the legacy
     * nextContinuationData/reloadContinuationData continuation string.
     */
    fun findContinuation(root: Any?): String? {
        var token: String? = null
        walk(root) { obj ->
            if (token != null) return@walk
            obj.optJSONObject("continuationItemRenderer")
                ?.optJSONObject("continuationEndpoint")
                ?.optJSONObject("continuationCommand")
                ?.optString("token")?.takeIf { it.isNotBlank() }?.let { token = it }
            if (token == null) {
                for (key in listOf("nextContinuationData", "reloadContinuationData")) {
                    obj.optJSONObject(key)?.optString("continuation")
                        ?.takeIf { it.isNotBlank() }?.let { token = it }
                }
            }
            if (token == null) {
                obj.optJSONObject("continuationCommand")?.optString("token")
                    ?.takeIf { it.isNotBlank() }?.let { token = it }
            }
        }
        return token
    }

    /** Largest account avatar thumbnail in an account_menu response. */
    fun findAvatarUrl(root: Any?): String {
        var best = ""
        var bestWidth = 0
        walk(root) { obj ->
            val photo = obj.optJSONObject("accountPhoto") ?: obj.optJSONObject("avatar")
            val thumbs = photo?.optJSONArray("thumbnails")
            if (thumbs != null) {
                for (i in 0 until thumbs.length()) {
                    val t = thumbs.optJSONObject(i) ?: continue
                    val width = t.optInt("width")
                    val url = t.optString("url")
                    if (url.isNotBlank() && width >= bestWidth) {
                        bestWidth = width
                        best = url
                    }
                }
            }
        }
        return best
    }

    fun findFirstString(root: Any?, key: String): String? {
        var found: String? = null
        walk(root) { obj ->
            if (found == null) {
                val value = obj.opt(key)
                if (value is String && value.isNotBlank()) found = value
                if (value is JSONObject) {
                    val runs = value.optJSONArray("runs")
                    if (runs != null && runs.length() > 0) {
                        found = runs.optJSONObject(0)?.optString("text")?.takeIf { it.isNotBlank() }
                    } else {
                        found = value.optString("simpleText").takeIf { it.isNotBlank() }
                    }
                }
            }
        }
        return found
    }

    /**
     * Resize a Google artwork URL to [sizePx] (data saver / Auto thumbnails).
     * Non-Google URLs are returned unchanged.
     */
    fun resizeArtwork(url: String, sizePx: Int): String {
        if (url.isBlank() || sizePx <= 0) return url
        val sized = Regex("=w\\d+-h\\d+").replace(url, "=w$sizePx-h$sizePx")
        if (sized != url) return sized
        val square = Regex("=s\\d+").replace(url, "=s$sizePx")
        if (square != url) return square
        if (url.contains("googleusercontent.com") && !url.contains("=")) {
            return "$url=w$sizePx-h$sizePx"
        }
        if (url.contains("i.ytimg.com")) {
            return when {
                sizePx <= 320 -> url.replace(Regex("/(maxresdefault|hqdefault|sddefault)\\.jpg"), "/mqdefault.jpg")
                else -> url.replace(Regex("/(default|mqdefault)\\.jpg"), "/hqdefault.jpg")
            }
        }
        return url
    }

    private fun yearOf(text: String): String =
        Regex("(19|20)\\d{2}").find(text)?.value.orEmpty()

    // ---------------------------------------------------------------- artist

    private enum class ArtistShelf {
        SONGS, ALBUMS, SINGLES, VIDEOS, LIVE, PLAYLISTS, RELATED, LATEST, ABOUT, OTHER,
    }

    /**
     * Classify an artist-page shelf by its (localized) title. Keyword sets
     * cover the three app languages; unknown shelves stay OTHER and are
     * only used as a fallback (first song shelf = popular), never guessed
     * into a labelled section.
     */
    private fun artistShelfKind(title: String): ArtistShelf {
        val t = title.lowercase(Locale.ROOT)
        fun any(vararg keys: String) = keys.any { t.contains(it) }
        return when {
            any("penggemar", "fans might", "fans also", "mungkin juga suka",
                "similar artist", "artis serupa", "粉丝", "相似艺人", "也喜欢") ->
                ArtistShelf.RELATED
            any("pertunjukan langsung", "live performance", "live show",
                "konser", "concert", "现场", "演出") -> ArtistShelf.LIVE
            any("single", "singel", "单曲") || t == "eps" || t.contains("& ep") ||
                t.contains("dan ep") -> ArtistShelf.SINGLES
            any("baru keluar", "rilis terbaru", "latest release", "new release",
                "最新发行", "最新") -> ArtistShelf.LATEST
            any("album", "专辑") -> ArtistShelf.ALBUMS
            any("video", "视频") -> ArtistShelf.VIDEOS
            any("playlist", "daftar putar", "featured on", "ditampilkan di",
                "播放列表", "精选") -> ArtistShelf.PLAYLISTS
            any("tentang", "about", "关于") -> ArtistShelf.ABOUT
            any("lagu", "song", "populer", "popular", "top track", "歌曲", "热门") ->
                ArtistShelf.SONGS
            else -> ArtistShelf.OTHER
        }
    }

    private fun shelfTitle(shelf: JSONObject): String {
        val header = shelf.optJSONObject("header")
        val basic = header?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
        val fromBasic = runsText(basic?.optJSONObject("title"))
        if (fromBasic.isNotBlank()) return fromBasic
        return runsText(shelf.optJSONObject("title"))
            .ifBlank { header?.let { findFirstString(it, "text") }.orEmpty() }
    }

    private fun shelfMoreRef(shelf: JSONObject): InnerTube.ArtistSectionRef? {
        var ref: InnerTube.ArtistSectionRef? = null
        val header = shelf.optJSONObject("header") ?: return null
        walk(header) { node ->
            if (ref != null) return@walk
            val endpoint = node.optJSONObject("moreContentButton")
                ?.optJSONObject("buttonRenderer")
                ?.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint")
            val id = endpoint?.optString("browseId").orEmpty()
            if (id.isNotBlank()) {
                ref = InnerTube.ArtistSectionRef(id, endpoint?.optString("params").orEmpty())
            }
        }
        return ref
    }

    private fun shelfItems(shelf: JSONObject): List<JSONObject> {
        val contents = shelf.optJSONArray("contents") ?: return emptyList()
        return (0 until contents.length()).mapNotNull { contents.optJSONObject(it) }
    }

    private fun entriesOf(items: List<JSONObject>, kind: BrowseEntry.Kind): List<BrowseEntry> =
        items.flatMap { collectEntries(it, kind) }
            .map { it.copy(kind = kind) }
            .distinctBy { it.id }

    private fun songsOf(items: List<JSONObject>): List<Song> =
        items.flatMap { collectSongs(it) }.distinctBy { it.id }

    /**
     * Parse a full artist browse response. Only what the response serves
     * is returned: subscriber/monthly-audience strings verbatim from the
     * header, description from the header or the about shelf, sections
     * classified by shelf title, latest release from the card shelf (or
     * the newest dated album/single when no card is served).
     */
    fun parseArtist(root: JSONObject, browseId: String): InnerTube.ArtistDetail {
        var header: JSONObject? = null
        var descriptionShelf: JSONObject? = null
        var cardShelf: JSONObject? = null
        val shelves = mutableListOf<JSONObject>()
        walk(root) { obj ->
            if (header == null) {
                header = obj.optJSONObject("musicImmersiveHeaderRenderer")
                    ?: obj.optJSONObject("musicVisualHeaderRenderer")
                    ?: obj.optJSONObject("musicDetailHeaderRenderer")
                    ?: obj.optJSONObject("musicResponsiveHeaderRenderer")
            }
            obj.optJSONObject("musicDescriptionShelfRenderer")?.let {
                if (descriptionShelf == null) descriptionShelf = it
            }
            obj.optJSONObject("musicCardShelfRenderer")?.let {
                if (cardShelf == null) cardShelf = it
            }
            (obj.optJSONObject("musicCarouselShelfRenderer")
                ?: obj.optJSONObject("musicShelfRenderer"))?.let { shelves += it }
        }
        val h = header
        val name = runsText(h?.optJSONObject("title"))
        var subscribers = ""
        var monthly = ""
        var radioPlaylistId = ""
        var radioVideoId = ""
        if (h != null) {
            walk(h) { node ->
                if (subscribers.isBlank()) {
                    subscribers = runsText(node.optJSONObject("subscriberCountText"))
                        .ifBlank {
                            runsText(node.optJSONObject("subscriberCountWithSubscribeText"))
                        }
                }
                if (monthly.isBlank()) {
                    for (key in node.keys()) {
                        if (key.contains("monthly", ignoreCase = true)) {
                            monthly = runsText(node.optJSONObject(key))
                            if (monthly.isNotBlank()) break
                        }
                    }
                }
                for (key in listOf("startRadioButton", "radioButton")) {
                    val watch = node.optJSONObject(key)
                        ?.optJSONObject("buttonRenderer")
                        ?.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("watchEndpoint")
                    if (watch != null && radioPlaylistId.isBlank()) {
                        radioPlaylistId = watch.optString("playlistId")
                        radioVideoId = watch.optString("videoId")
                    }
                }
            }
            if (monthly.isBlank()) {
                val strapline = runsText(h.optJSONObject("straplineTextOne"))
                val lower = strapline.lowercase(Locale.ROOT)
                if (listOf("monthly", "bulanan", "每月").any { lower.contains(it) }) {
                    monthly = strapline
                }
            }
        }
        val description = runsText(h?.optJSONObject("description"))
            .ifBlank { runsText(descriptionShelf?.optJSONObject("description")) }

        var topSongs: List<Song> = emptyList()
        var albums: List<BrowseEntry> = emptyList()
        var singles: List<BrowseEntry> = emptyList()
        var videos: List<Song> = emptyList()
        var live: List<Song> = emptyList()
        var playlists: List<BrowseEntry> = emptyList()
        var related: List<BrowseEntry> = emptyList()
        var latestEntry: BrowseEntry? = null
        var latestSong: Song? = null
        val more = mutableMapOf<String, InnerTube.ArtistSectionRef>()
        val seenShelfTitles = mutableSetOf<String>()

        for (shelf in shelves) {
            val title = shelfTitle(shelf)
            if (title.isNotBlank() && !seenShelfTitles.add(title)) continue
            val items = shelfItems(shelf)
            if (items.isEmpty()) continue
            val kind = artistShelfKind(title)
            val ref = shelfMoreRef(shelf)
            when (kind) {
                ArtistShelf.SONGS -> {
                    if (topSongs.isEmpty()) topSongs = songsOf(items)
                    // "Lagu teratas" full list lives behind this shelf's
                    // more endpoint; keep it like the discography tabs.
                    if (ref != null) more.putIfAbsent("SONGS", ref)
                }
                ArtistShelf.ALBUMS -> {
                    if (albums.isEmpty()) albums = entriesOf(items, BrowseEntry.Kind.ALBUM)
                    if (ref != null) more.putIfAbsent("ALBUMS", ref)
                }
                ArtistShelf.SINGLES -> {
                    if (singles.isEmpty()) singles = entriesOf(items, BrowseEntry.Kind.ALBUM)
                    if (ref != null) more.putIfAbsent("SINGLES", ref)
                }
                ArtistShelf.VIDEOS -> {
                    if (videos.isEmpty()) videos = songsOf(items)
                    if (ref != null) more.putIfAbsent("VIDEOS", ref)
                }
                ArtistShelf.LIVE -> {
                    if (live.isEmpty()) live = songsOf(items)
                    if (ref != null) more.putIfAbsent("LIVE", ref)
                }
                ArtistShelf.PLAYLISTS ->
                    if (playlists.isEmpty()) {
                        playlists = entriesOf(items, BrowseEntry.Kind.PLAYLIST)
                    }
                ArtistShelf.RELATED ->
                    if (related.isEmpty()) {
                        related = entriesOf(items, BrowseEntry.Kind.ARTIST)
                            .filter { it.id != browseId }
                    }
                ArtistShelf.LATEST -> {
                    latestSong = songsOf(items).firstOrNull()
                    if (latestSong == null) {
                        latestEntry = entriesOf(items, BrowseEntry.Kind.ALBUM).firstOrNull()
                    }
                }
                ArtistShelf.ABOUT, ArtistShelf.OTHER -> Unit
            }
        }
        // Fallbacks, still only from served data: first song shelf is the
        // popular list; newest dated album/single is the latest release.
        if (topSongs.isEmpty()) {
            topSongs = shelves.firstNotNullOfOrNull { shelf ->
                songsOf(shelfItems(shelf)).takeIf { it.isNotEmpty() }
            }.orEmpty()
        }
        if (latestSong == null && latestEntry == null) {
            latestEntry = (albums + singles)
                .filter { it.year.isNotBlank() }
                .maxByOrNull { it.year }
        }
        // Latest-release card shelf (title/subtitle/thumbnail + endpoint).
        cardShelf?.let { card ->
            val cardTitle = runsText(card.optJSONObject("title"))
            if (artistShelfKind(cardTitle) == ArtistShelf.LATEST ||
                runsText(card.optJSONObject("subtitle")).isNotBlank()
            ) {
                val subtitle = runsText(card.optJSONObject("subtitle"))
                val cardBrowseId = browseIdOf(card)
                val cardVideoId = videoIdOf(card)
                val artwork = thumbnail(card)
                // Card title is the release name on some variants, the
                // section label on others; subtitle carries the rest.
                // Subtitle segments arrive as "Title • Single • 2027"
                // or "Single • Title • 2027"; a type label is never
                // the release title.
                val segments = subtitle.split("•", "·")
                    .map { it.trim() }.filter { it.isNotBlank() }
                val releaseTitle = segments.firstOrNull {
                    it.lowercase(Locale.ROOT) !in typeLabels &&
                        !yearRegex.matches(it)
                } ?: cardTitle
                when {
                    cardVideoId.isNotBlank() && latestSong == null -> latestSong = Song(
                        id = cardVideoId,
                        title = releaseTitle,
                        artist = name,
                        artworkUrl = artwork,
                        artistId = browseId,
                    )
                    cardBrowseId.isNotBlank() && latestEntry == null -> latestEntry =
                        BrowseEntry(
                            id = cardBrowseId,
                            title = releaseTitle,
                            subtitle = subtitle,
                            artworkUrl = artwork,
                            kind = BrowseEntry.Kind.ALBUM,
                            year = yearOf(subtitle).ifBlank { yearOf(cardTitle) },
                        )
                }
            }
        }

        fun own(songs: List<Song>): List<Song> = songs.map { song ->
            song.copy(
                artist = song.artist.ifBlank { name },
                artistId = song.artistId.ifBlank { browseId },
            )
        }
        return InnerTube.ArtistDetail(
            browseId = browseId,
            name = name,
            artworkUrl = h?.let { thumbnail(it) }.orEmpty(),
            sections = collectSections(root),
            topSongs = own(topSongs).distinctBy { it.title.lowercase().substringBefore("(").trim() + "|" + it.artist.lowercase() },
            albums = albums,
            description = description,
            subscribersText = subscribers,
            monthlyAudienceText = monthly,
            singles = singles,
            videos = own(videos),
            livePerformances = own(live),
            playlists = playlists,
            relatedArtists = related,
            latestSong = latestSong?.let { own(listOf(it)).first() },
            latestEntry = latestEntry,
            radioPlaylistId = radioPlaylistId,
            radioVideoId = radioVideoId,
            moreEndpoints = more,
        )
    }

    private fun walk(node: Any?, visit: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> {
                visit(node)
                node.keys().forEach { walk(node.opt(it), visit) }
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
        }
    }

    private fun runsText(obj: JSONObject?): String {
        if (obj == null) return ""
        obj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }.trim()
    }

    private fun thumbnail(obj: JSONObject): String {
        var best = ""
        var bestWidth = 0
        walk(obj) { node ->
            val thumbs = node.optJSONArray("thumbnails")
            if (thumbs != null) {
                for (i in 0 until thumbs.length()) {
                    val t = thumbs.optJSONObject(i) ?: continue
                    val width = t.optInt("width")
                    val url = t.optString("url")
                    if (url.isNotBlank() && width >= bestWidth) {
                        bestWidth = width
                        best = url
                    }
                }
            }
        }
        return best
    }

    private fun videoIdOf(obj: JSONObject): String {
        var id = ""
        walk(obj) { node ->
            if (id.isBlank()) {
                val vid = node.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                if (vid.isNotBlank()) id = vid
            }
        }
        return id
    }

    private fun browseIdOf(obj: JSONObject): String {
        var id = ""
        walk(obj) { node ->
            if (id.isBlank()) {
                val bid = node.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                if (bid.isNotBlank()) id = bid
            }
        }
        return id
    }

    private fun pageTypeOf(run: JSONObject): String {
        val endpoint = run.optJSONObject("navigationEndpoint") ?: return ""
        val browse = endpoint.optJSONObject("browseEndpoint") ?: return ""
        return browse.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType").orEmpty()
    }

    /** Page type from the renderer's own navigation endpoint, if served. */
    private fun navigationPageType(renderer: JSONObject): String {
        val endpoint = renderer.optJSONObject("navigationEndpoint") ?: return ""
        val browse = endpoint.optJSONObject("browseEndpoint") ?: return ""
        return browse.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType").orEmpty()
    }

    private fun parseDuration(text: String): Long {
        val trimmed = text.trim()
        if (!Regex("^\\d{1,3}(:\\d{2}){1,2}$").matches(trimmed)) return 0L
        var seconds = 0L
        for (part in trimmed.split(":")) seconds = seconds * 60 + (part.toLongOrNull() ?: return 0L)
        return seconds * 1000
    }

    data class ClassifiedRuns(
        val artist: String = "",
        val album: String = "",
        val durationMs: Long = 0L,
        val year: String = "",
        val artistBrowseId: String = "",
        val albumBrowseId: String = "",
        val publishedText: String = "",
    )

    private val typeLabels = setOf(
        "song", "video", "album", "artist", "playlist", "single", "ep", "podcast",
        "episode", "lagu", "artis", "daftar putar", "歌曲", "专辑", "艺人", "播放列表", "单曲",
        "播客", "剧集",
    )

    // Publish-date runs on episode rows ("12 Jan 2026", "Jan 12, 2026",
    // "3 hari lalu", "2 days ago", "kemarin"). They must never be taken
    // for the artist/show name by position.
    private val dateRunRegex = Regex(
        """^(\d{1,2}\s+\p{L}{3,9}\.?\s+\d{4}|\p{L}{3,9}\.?\s+\d{1,2},?\s+\d{4}|""" +
            """\d{4}-\d{2}-\d{2}|\d+\s+(hari|minggu|bulan|tahun|jam|menit|days?|weeks?|""" +
            """months?|years?|hours?|minutes?)\s+(lalu|ago)|kemarin|yesterday|hari ini|today)$""",
        RegexOption.IGNORE_CASE,
    )

    internal fun isDateRun(text: String): Boolean = dateRunRegex.matches(text.trim())

    /**
     * Episode duration as served in multi-row subtitles: a colon time
     * anywhere in the text, or localized units ("1 jam 23 mnt",
     * "45 mnt", "1 hr 5 min", "32 min"). 0 when neither shape matches.
     */
    private val colonDurationRegex = Regex("(\\d{1,3}(:\\d{2}){1,2})")
    private val hoursRegex = Regex("(\\d+)\\s*(jam|hrs?|hours?)\\b")
    private val minutesRegex = Regex("(\\d+)\\s*(mnt|menit|mins?|minutes?)\\b")
    private val secondsRegex = Regex("(\\d+)\\s*(dtk|detik|secs?|seconds?)\\b")
    private val yearRegex = Regex("^(19|20)\\d{2}$")

    internal fun parseEpisodeDurationText(text: String): Long {
        val colon = colonDurationRegex.find(text)?.groupValues?.get(1)
        if (colon != null) {
            val parsed = parseDuration(colon)
            if (parsed > 0) return parsed
        }
        val lower = text.lowercase(Locale.ROOT)
        val hours = hoursRegex.find(lower)
            ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val minutes = minutesRegex.find(lower)
            ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val seconds = secondsRegex.find(lower)
            ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        if (hours == 0L && minutes == 0L && seconds == 0L) return 0L
        return ((hours * 60 + minutes) * 60 + seconds) * 1000
    }

    /** True when any watch endpoint in [renderer] is a podcast episode. */
    private fun isEpisodeRenderer(renderer: JSONObject): Boolean {
        var episode = false
        walk(renderer) { node ->
            if (!episode) {
                val type = node.optJSONObject("watchEndpoint")
                    ?.optJSONObject("watchEndpointMusicSupportedConfigs")
                    ?.optJSONObject("watchEndpointMusicConfig")
                    ?.optString("musicVideoType").orEmpty()
                if (type == "MUSIC_VIDEO_TYPE_PODCAST_EPISODE") episode = true
            }
        }
        return episode
    }

    /**
     * Classify subtitle runs by endpoint page type. Runs without an endpoint
     * fall back to shape checks (duration, year, type label, view count) and
     * only then to position among the remaining text runs.
     */
    fun classifyRuns(runs: JSONArray?): ClassifiedRuns {
        if (runs == null) return ClassifiedRuns()
        var artist = ""
        var album = ""
        var artistId = ""
        var albumId = ""
        var duration = 0L
        var year = ""
        var published = ""
        val plain = mutableListOf<String>()
        // "Artist & Co-artist" / "Artist dan Co-artist": text after a
        // separator run is a co-artist, never the album (the old plain
        // fallback produced album="&" / album=<co-artist> subtitles).
        var afterSeparator = false
        for (i in 0 until runs.length()) {
            val run = runs.optJSONObject(i) ?: continue
            val text = run.optString("text").trim()
            if (text.isBlank() || text == "•" || text == "·" || text == "-") continue
            if (text in setOf("&", "dan", "feat.", "ft.", "featuring", "x", ",")) {
                afterSeparator = true
                continue
            }
            // Localized episode durations ("45 mnt") only: a digit and
            // a letter, computed once instead of per when-branch.
            val episodeDuration = if (text.any { it.isDigit() } &&
                text.any { it.isLetter() }
            ) {
                parseEpisodeDurationText(text)
            } else {
                0L
            }
            val pageType = pageTypeOf(run)
            val browseId = run.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
            when {
                pageType.contains("ARTIST") -> {
                    if (artist.isBlank()) artist = text
                    if (artistId.isBlank()) artistId = browseId
                }
                pageType.contains("ALBUM") -> {
                    if (album.isBlank()) album = text
                    if (albumId.isBlank()) albumId = browseId
                }
                parseDuration(text) > 0 -> duration = parseDuration(text)
                episodeDuration > 0 -> duration = episodeDuration
                isDateRun(text) -> if (published.isBlank()) published = text
                yearRegex.matches(text) -> year = text
                text.lowercase(Locale.ROOT) in typeLabels -> Unit
                Regex(
                    "^[\\d.,]+\\s*[KMB]?\\s*(views|plays|listeners|ditonton|diputar|pendengar|次播放|次观看)$",
                    RegexOption.IGNORE_CASE,
                ).containsMatchIn(text) -> Unit
                else -> if (!afterSeparator) plain += text
            }
        }
        if (artist.isBlank() && plain.isNotEmpty()) artist = plain.removeAt(0)
        if (album.isBlank() && plain.isNotEmpty()) album = plain.removeAt(0)
        return ClassifiedRuns(artist, album, duration, year, artistId, albumId, published)
    }

    private fun classifySubtitleText(subtitle: String): ClassifiedRuns {
        val segments = subtitle.split("•", "·").map { it.trim() }.filter { it.isNotBlank() }
        val runs = JSONArray()
        segments.forEach { runs.put(JSONObject().put("text", it)) }
        return classifyRuns(runs)
    }

    /** Duration from musicResponsiveListItemFixedColumnRenderer cells. */
    private fun fixedColumnDuration(renderer: JSONObject): Long {
        val fixed = renderer.optJSONArray("fixedColumns") ?: return 0L
        for (i in 0 until fixed.length()) {
            val text = runsText(
                fixed.optJSONObject(i)
                    ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                    ?.optJSONObject("text"),
            )
            val parsed = parseDuration(text)
            if (parsed > 0) return parsed
        }
        return 0L
    }

    private fun parseListItem(renderer: JSONObject): Song? {
        val columns = renderer.optJSONArray("flexColumns") ?: return null
        if (columns.length() == 0) return null
        val title = runsText(
            columns.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text"),
        )
        if (title.isBlank()) return null
        // Album/artist/playlist rows carry a browse page type on the title run.
        val titleRuns = columns.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs")
        if (titleRuns != null) {
            for (i in 0 until titleRuns.length()) {
                val pageType = titleRuns.optJSONObject(i)?.let { pageTypeOf(it) }.orEmpty()
                if (pageType.contains("ALBUM") || pageType.contains("ARTIST") ||
                    pageType.contains("PLAYLIST") || pageType.contains("PODCAST")
                ) return null
            }
        }
        val subtitleObj = if (columns.length() > 1) {
            columns.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
        } else {
            null
        }
        val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: videoIdOf(renderer)
        // Strict: no watch endpoint means this is an album/artist/playlist row.
        if (videoId.isBlank()) return null
        val classified = classifyRuns(subtitleObj?.optJSONArray("runs"))
            .takeIf { it.artist.isNotBlank() || it.durationMs > 0 }
            ?: classifySubtitleText(runsText(subtitleObj))
        // Artist-page Populer rows carry the duration ONLY in
        // fixedColumns (subtitle is just the artist); search rows too.
        // Ignoring it left Populer/Lagu teratas with no duration.
        val fixedDuration = fixedColumnDuration(renderer)
        return Song(
            id = videoId,
            title = title,
            artist = classified.artist,
            album = classified.album.takeUnless {
                it.equals(title, ignoreCase = true)
            }.orEmpty(),
            durationMs = if (classified.durationMs > 0) {
                classified.durationMs
            } else {
                fixedDuration
            },
            artworkUrl = thumbnail(renderer),
            artistId = classified.artistBrowseId,
            isPodcastEpisode = isEpisodeRenderer(renderer),
            publishedText = classified.publishedText,
        )
    }

    private fun parseTwoRow(renderer: JSONObject): Song? {
        val title = runsText(renderer.optJSONObject("title"))
        if (title.isBlank()) return null
        val videoId = videoIdOf(renderer)
        if (videoId.isBlank()) return null
        val subtitleObj = renderer.optJSONObject("subtitle")
        val classified = classifyRuns(subtitleObj?.optJSONArray("runs"))
            .takeIf { it.artist.isNotBlank() || it.durationMs > 0 }
            ?: classifySubtitleText(runsText(subtitleObj))
        return Song(
            videoId, title, classified.artist,
            classified.album.takeUnless { it.equals(title, ignoreCase = true) }
                .orEmpty(),
            classified.durationMs,
            thumbnail(renderer), artistId = classified.artistBrowseId,
            isPodcastEpisode = isEpisodeRenderer(renderer),
            publishedText = classified.publishedText,
        )
    }

    private fun parsePanelVideo(renderer: JSONObject): Song? {
        val title = runsText(renderer.optJSONObject("title"))
        val videoId = renderer.optString("videoId").ifBlank { videoIdOf(renderer) }
        if (title.isBlank() || videoId.isBlank()) return null
        val bylineObj = renderer.optJSONObject("longBylineText")
        val classified = classifyRuns(bylineObj?.optJSONArray("runs"))
            .takeIf { it.artist.isNotBlank() }
            ?: classifySubtitleText(runsText(bylineObj))
        val duration = parseDuration(runsText(renderer.optJSONObject("lengthText")))
        return Song(
            videoId,
            title,
            classified.artist,
            classified.album,
            if (duration > 0) duration else classified.durationMs,
            thumbnail(renderer),
            artistId = classified.artistBrowseId,
            isPodcastEpisode = isEpisodeRenderer(renderer),
            publishedText = classified.publishedText,
        )
    }

    /**
     * Podcast episode row (show page, episode search, channel page):
     * title/subtitle/description runs plus an onTap watch endpoint.
     * Subtitle is "date • duration" on a show page and
     * "show • date • duration" in search; classifyRuns separates them.
     */
    private fun parseMultiRow(renderer: JSONObject): Song? {
        val title = runsText(renderer.optJSONObject("title"))
        if (title.isBlank()) return null
        val videoId = videoIdOf(renderer)
        if (videoId.isBlank()) return null
        val subtitleObj = renderer.optJSONObject("subtitle")
        val classified = classifyRuns(subtitleObj?.optJSONArray("runs"))
            .takeIf { it.artist.isNotBlank() || it.durationMs > 0 || it.publishedText.isNotBlank() }
            ?: classifySubtitleText(runsText(subtitleObj))
        return Song(
            id = videoId,
            title = title,
            artist = classified.artist,
            album = classified.album,
            durationMs = classified.durationMs,
            artworkUrl = thumbnail(renderer),
            description = runsText(renderer.optJSONObject("description")),
            artistId = classified.artistBrowseId,
            isPodcastEpisode = true,
            publishedText = classified.publishedText,
        )
    }

    private fun entryKindMatches(pageType: String, kind: BrowseEntry.Kind): Boolean = when (kind) {
        BrowseEntry.Kind.ALBUM -> pageType.contains("ALBUM")
        BrowseEntry.Kind.ARTIST -> pageType.contains("ARTIST")
        BrowseEntry.Kind.PLAYLIST -> pageType.contains("PLAYLIST")
        // MUSIC_PAGE_TYPE_PODCAST_SHOW / _PODCAST_SHOW_DETAIL_PAGE.
        BrowseEntry.Kind.PODCAST -> pageType.contains("PODCAST")
    }

    /** Kind implied by a browse-id prefix, null when the prefix is unknown. */
    private fun inferredEntryKind(browseId: String): BrowseEntry.Kind? = when {
        browseId.startsWith("MPSP") -> BrowseEntry.Kind.PODCAST
        browseId.startsWith("MPRE") -> BrowseEntry.Kind.ALBUM
        browseId.startsWith("UC") -> BrowseEntry.Kind.ARTIST
        browseId.startsWith("VL") || browseId.startsWith("PL") -> BrowseEntry.Kind.PLAYLIST
        else -> null
    }

    private fun parseEntryListItem(renderer: JSONObject, kind: BrowseEntry.Kind): BrowseEntry? {
        val columns = renderer.optJSONArray("flexColumns") ?: return null
        if (columns.length() == 0) return null
        val titleObj = columns.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        val title = runsText(titleObj)
        if (title.isBlank()) return null
        val titleRun = titleObj?.optJSONArray("runs")?.optJSONObject(0)
        val browseId = titleRun?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
            .ifBlank { browseIdOf(renderer) }
        if (browseId.isBlank()) return null
        val pageType = titleRun?.let(::pageTypeOf).orEmpty()
        if (pageType.isNotBlank() && !entryKindMatches(pageType, kind)) return null
        // Song rows (watch endpoint or playlistItemData) are never browse entries;
        // without a page type, infer kind from the browse id prefix.
        val isSongRow = videoIdOf(renderer).isNotBlank() ||
            renderer.optJSONObject("playlistItemData")?.optString("videoId")?.isNotBlank() == true
        if (isSongRow) return null
        if (pageType.isBlank() && inferredEntryKind(browseId) != kind) return null
        val subtitle = if (columns.length() > 1) {
            runsText(
                columns.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text"),
            )
        } else {
            ""
        }
        return BrowseEntry(browseId, title, subtitle.trim(' ', '•', '·'), thumbnail(renderer), kind, yearOf(subtitle))
    }

    private fun parseEntryTwoRow(renderer: JSONObject, kind: BrowseEntry.Kind): BrowseEntry? {
        val title = runsText(renderer.optJSONObject("title"))
        if (title.isBlank()) return null
        if (videoIdOf(renderer).isNotBlank()) return null
        val browseId = browseIdOf(renderer)
        if (browseId.isBlank()) return null
        // A podcast show card must not be collected as an album/artist/
        // playlist (tapping it then opened an empty album page). The
        // served page type decides; the MPSP prefix is the fallback.
        val titleRun = renderer.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
        val pageType = titleRun?.let(::pageTypeOf).orEmpty()
            .ifBlank { navigationPageType(renderer) }
        if (pageType.isNotBlank()) {
            if (!entryKindMatches(pageType, kind)) return null
        } else {
            val inferred = inferredEntryKind(browseId)
            if (inferred != null && inferred != kind) return null
        }
        val subtitle = runsText(renderer.optJSONObject("subtitle"))
        return BrowseEntry(
            browseId,
            title,
            subtitle.trim(' ', '•', '·'),
            thumbnail(renderer),
            kind,
            yearOf(subtitle),
        )
    }
}
