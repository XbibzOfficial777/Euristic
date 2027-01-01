package com.app.euristic.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.app.euristic.auth.AccountSessions
import com.app.euristic.auth.MusicService
import com.app.euristic.data.AccountSyncEngine
import com.app.euristic.data.BrowseSection
import com.app.euristic.data.DownloadManager
import com.app.euristic.data.EuristicSettings
import com.app.euristic.data.FollowedArtist
import com.app.euristic.data.ImportPreview
import com.app.euristic.data.ImportSource
import com.app.euristic.data.InnerTube
import com.app.euristic.data.LibraryStore
import com.app.euristic.data.LocalLibrary
import com.app.euristic.data.PlaylistImporter
import com.app.euristic.data.ProviderSyncState
import com.app.euristic.data.SyncStatus
import com.app.euristic.data.playlistOriginSource
import com.app.euristic.data.shouldAutoSync
import com.app.euristic.data.syncErrorCode
import com.app.euristic.data.toOrigin
import com.app.euristic.data.SettingsStore
import com.app.euristic.data.Song
import com.app.euristic.eq.EqState
import com.app.euristic.eq.applyState
import com.app.euristic.eq.EqualizerManager
import com.app.euristic.lyrics.LyricsFixture
import com.app.euristic.lyrics.LyricsRepository
import com.app.euristic.lyrics.LyricsTranslationLanguages
import com.app.euristic.lyrics.LyricsTranslationMode
import com.app.euristic.lyrics.LyricsTranslationRepository
import com.app.euristic.lyrics.lyricsTranslationModeOf
import com.app.euristic.lyrics.LyricsResult
import com.app.euristic.lyrics.LyricsTiming
import com.app.euristic.listen.ListenTogetherClient
import com.app.euristic.listen.TasteProfile
import com.app.euristic.playback.PlayerController
import com.app.euristic.releases.ReleaseCandidate
import com.app.euristic.releases.ReleaseKind
import com.app.euristic.releases.ReleaseLogic
import com.app.euristic.releases.ReleaseScheduler
import com.app.euristic.releases.ReleaseType
import com.app.euristic.playback.PlayerState
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.SecureStore
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isOnline
import com.app.euristic.util.isWifi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.app.euristic.BuildConfig
import com.app.euristic.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** User-facing message resolved from string resources in the UI layer. */
data class UiMessage(@StringRes val resId: Int, val args: List<Any> = emptyList(), val raw: String? = null)

/**
 * What the lyrics/prefetch collector reads from PlayerState.
 * [queue] compares by reference first (same list instance on every
 * position tick), so distinctUntilChanged stays O(1) per tick.
 */
private data class LyricsTrigger(
    val current: Song?,
    val queue: List<Song>,
    val queueIndex: Int,
    val repeatMode: Int,
    val shuffle: Boolean,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    val library = LibraryStore(appContext)
    val settingsStore = SettingsStore(appContext)
    val secureStore = SecureStore(appContext)
    val lyricsRepository = LyricsRepository(appContext)
    val equalizer = EqualizerManager()

    val innerTube = InnerTube(
        cookieProvider = { secureStore.get("ytm_cookie") },
        visitorDataProvider = { secureStore.get("ytm_visitor") },
    )
    /** Caption/embedded/MyMemory translation chain, cached per song+language. */
    val lyricsTranslationRepository = LyricsTranslationRepository(appContext, innerTube)
    private val importer = PlaylistImporter(innerTube)
    val downloads = DownloadManager(appContext, innerTube, library)

    val settings: StateFlow<EuristicSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, EuristicSettings())

    /**
     * False until DataStore has emitted once. The initial [settings]
     * value is a default (languageTag blank), so language application
     * must wait for this or it would apply the Indonesian default over
     * a manual choice and then never re-apply (locale verdicts).
     */
    val settingsLoaded: StateFlow<Boolean> = settingsStore.settings
        .map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val player = PlayerController(appContext, innerTube) {
        DataSaverPolicy.qualityRequest(
            settings.value,
            appContext.isMeteredNetwork(),
            appContext.isWifi(),
        )
    }
    val playerState: StateFlow<PlayerState> = player.state

    /**
     * Online Titik Temu / Dengar Bersama session (euristic.xbibzsubdo
     * backend). Owned here so host broadcast / guest sync keep running
     * while browsing; taste comes from the real Room play history and is
     * only sent after the explicit opt-in toggle in the screen.
     */
    val listenTogether = ListenTogetherClient(
        context = appContext,
        scope = viewModelScope,
        player = player,
        displayNameProvider = {
            com.app.euristic.data.YouLocalStore.profile(appContext).name
                .ifBlank { secureStore.get("ytm_cookie_name").orEmpty() }
                .ifBlank { secureStore.get("apple_cookie_name").orEmpty() }
        },
        tasteProvider = { TasteProfile.fromHistory(library.history.value) },
        searchSongs = { query -> innerTube.search(query) },
    )

    private val _homeSections = MutableStateFlow<List<BrowseSection>>(emptyList())
    val homeSections: StateFlow<List<BrowseSection>> = _homeSections.asStateFlow()

    private val _homeLoading = MutableStateFlow(false)
    val homeLoading: StateFlow<Boolean> = _homeLoading.asStateFlow()

    private val _homeError = MutableStateFlow<String?>(null)
    val homeError: StateFlow<String?> = _homeError.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Song>>(emptyList())
    val searchResults: StateFlow<List<Song>> = _searchResults.asStateFlow()

    private val _searchLocal = MutableStateFlow<List<Song>>(emptyList())
    val searchLocal: StateFlow<List<Song>> = _searchLocal.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    /**
     * Search category chips, strict by kind (verdict video Ajeng:
     * chip Lagu showed a Podcast section on top). Lagu = songs +
     * related artist cards only, never podcast shows/episodes;
     * Podcast = shows + episodes; Episode = episodes; Artis/Album/
     * Playlist = that entry kind only. Suggestions + "Di Pustaka
     * kamu" follow the same chip.
     */
    enum class SearchMode { SONGS, PODCASTS, EPISODES, ARTISTS, ALBUMS, PLAYLISTS }

    private val _searchMode = MutableStateFlow(SearchMode.SONGS)
    val searchMode: StateFlow<SearchMode> = _searchMode.asStateFlow()

    private val _searchPodcasts =
        MutableStateFlow<List<com.app.euristic.data.BrowseEntry>>(emptyList())
    val searchPodcasts: StateFlow<List<com.app.euristic.data.BrowseEntry>> =
        _searchPodcasts.asStateFlow()

    /** Entry results for the chip: artist cards under Lagu, the
     *  artist/album/playlist lists under their own chips. */
    private val _searchEntries =
        MutableStateFlow<List<com.app.euristic.data.BrowseEntry>>(emptyList())
    val searchEntries: StateFlow<List<com.app.euristic.data.BrowseEntry>> =
        _searchEntries.asStateFlow()

    /** Real-time suggestion queries for the typing state. */
    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions: StateFlow<List<String>> =
        _searchSuggestions.asStateFlow()

    private var lastSearchQuery: String = ""
    private var suggestJob: Job? = null

    fun setSearchMode(mode: SearchMode) {
        if (_searchMode.value == mode) return
        _searchMode.value = mode
        // Suggestions + library section follow the chip too: re-ask
        // both for the current query instead of leaving Lagu rows
        // under a Podcast chip (or the reverse).
        if (lastSearchQuery.isNotBlank()) {
            suggest(lastSearchQuery)
            search(lastSearchQuery)
        }
    }

    /** Typing: real-time suggestions + strict chip preview together. */
    fun onSearchTyping(query: String) {
        suggest(query)
        search(query)
    }

    fun suggest(query: String) {
        suggestJob?.cancel()
        if (query.isBlank()) {
            _searchSuggestions.value = emptyList()
            return
        }
        suggestJob = viewModelScope.launch {
            delay(180)
            if (!appContext.isOnline()) {
                _searchSuggestions.value = emptyList()
                return@launch
            }
            val suggestions = runCatching {
                innerTube.searchSuggestions(query)
            }.getOrDefault(emptyList())
            // Stale guard: a slower earlier keystroke must not
            // overwrite the current query's suggestions.
            if (lastSearchQuery == query) {
                _searchSuggestions.value = suggestions
                    .filter { !it.equals(query.trim(), ignoreCase = true) }
            }
        }
    }

    /** Persisted search history (audit #17); recorded on explicit commits. */
    val searchHistoryStore = com.app.euristic.data.SearchHistoryStore(appContext)
    val searchHistory: StateFlow<List<String>> = searchHistoryStore.history

    fun recordSearch(query: String) = searchHistoryStore.record(query)
    fun removeSearchHistory(query: String) = searchHistoryStore.remove(query)
    fun clearSearchHistory() = searchHistoryStore.clear()

    private val _localSongs = MutableStateFlow<List<Song>>(emptyList())
    val localSongs: StateFlow<List<Song>> = _localSongs.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsResult?>(null)
    val lyrics: StateFlow<LyricsResult?> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    /** Translation fetch in flight for the current song (label only). */
    private val _lyricsTranslationLoading = MutableStateFlow(false)
    val lyricsTranslationLoading: StateFlow<Boolean> =
        _lyricsTranslationLoading.asStateFlow()

    /**
     * True when the chain honestly found no translation for the current
     * song+language, so the UI labels it instead of silently showing the
     * original as if it were translated.
     */
    /** Real per-provider versions for the Versi tab (empty until loaded). */
    private val _lyricsVersions = MutableStateFlow<List<LyricsResult>>(emptyList())
    val lyricsVersions: StateFlow<List<LyricsResult>> = _lyricsVersions.asStateFlow()
    private val _lyricsVersionsLoading = MutableStateFlow(false)
    val lyricsVersionsLoading: StateFlow<Boolean> = _lyricsVersionsLoading.asStateFlow()
    private var lyricsVersionsJob: Job? = null

    private val _lyricsTranslationUnavailable = MutableStateFlow(false)
    val lyricsTranslationUnavailable: StateFlow<Boolean> =
        _lyricsTranslationUnavailable.asStateFlow()

    private val _importPreview = MutableStateFlow<ImportPreview?>(null)
    val importPreview: StateFlow<ImportPreview?> = _importPreview.asStateFlow()

    private val _importProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val importProgress: StateFlow<Pair<Int, Int>?> = _importProgress.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private val _artworkSeed = MutableStateFlow<Color?>(null)
    val artworkSeed: StateFlow<Color?> = _artworkSeed.asStateFlow()

    // ---- account playlist auto-sync (TASK G, verdict 18:22) ----

    private val syncEngine = AccountSyncEngine(
        innerTube = innerTube,
        importer = importer,
        library = library,
        secureStore = secureStore,
        favoritesPlaylistName = { appContext.getString(R.string.library_favorites) },
    )

    // Persisted lastSyncAt loads on IO in init: reading it here ran
    // SecureStore (file IO + AndroidKeyStore + cipher) three times on
    // the main thread inside ViewModel construction, before the first
    // frame could leave the system splash.
    private val _syncStates = MutableStateFlow<Map<ImportSource, ProviderSyncState>>(
        ImportSource.entries.filter { it != ImportSource.UNKNOWN }
            .associateWith { source -> ProviderSyncState(source = source) },
    )
    val syncStates: StateFlow<Map<ImportSource, ProviderSyncState>> =
        _syncStates.asStateFlow()

    private val _connectedSources = MutableStateFlow<Set<ImportSource>>(emptySet())
    val connectedSources: StateFlow<Set<ImportSource>> = _connectedSources.asStateFlow()

    private val syncJobs = mutableMapOf<ImportSource, Job>()

    private var searchJob: Job? = null
    private var lyricsJob: Job? = null

    companion object { const val CUSTOM_LYRICS_PROVIDER = "Tulis sendiri" }
    private var lyricsTranslationJob: Job? = null
    private var lastLyricsSongId: String = ""
    private var lyricsPrefetchJob: Job? = null
    private var lastPrefetchedLyricsKey: String = ""
    /** Provider result without any translation overlay, per current song. */
    private var baseLyrics: LyricsResult? = null
    private var baseLyricsSongId: String = ""
    private var baseLyricsLoaded: Boolean = false
    /** songId|language|provider already resolved (applied or unavailable). */
    private var translationResolvedKey: String = ""

    init {
        viewModelScope.launch {
            val persisted = withContext(Dispatchers.IO) {
                ImportSource.entries.filter { it != ImportSource.UNKNOWN }
                    .associateWith { source ->
                        secureStore.get(syncPersistKey(source))?.toLongOrNull() ?: 0L
                    }
            }
            _syncStates.update { states ->
                states.mapValues { (source, state) ->
                    val at = persisted[source] ?: 0L
                    if (at > state.lastSyncAt) state.copy(lastSyncAt = at) else state
                }
            }
        }
        // EQ must attach whenever the audio session changes (process
        // death / new session), not only when the EQ screen is open.
        viewModelScope.launch {
            var attachedSession = 0
            // Session id only: whole-state collection woke this on
            // every 500ms position tick for a value that changes
            // once per process.
            playerState.map { it.audioSessionId }.distinctUntilChanged()
                .collect { id ->
                    if (id > 0 && id != attachedSession) {
                        attachedSession = id
                        equalizer.attach(id)
                        val current = settings.value
                        equalizer.applyState(
                            EqState(
                                enabled = current.eqEnabled,
                                preset = current.eqPreset,
                                bandsMb = EqState.parseBands(current.eqBandsCsv),
                                bassBoost = current.bassBoost,
                                virtualizer = current.virtualizer,
                                loudnessMb = current.loudnessMb,
                            ),
                        )
                    }
                }
        }
        // Defer service connect + network/MediaStore loads past first frame:
        // doing them in init blocks the main thread on cold start (ANR
        // FocusEvent on slow devices/emulators).
        viewModelScope.launch {
            delay(600)
            player.connect()
            // Beranda feed loads staged from RichHomeScreen
            // (HomeFeedRepository cache-first); no duplicate home() here.
            loadLocal()
            // App start: pull account playlists for connected services
            // when never synced or stale (>6h). First connect syncs
            // immediately via onAccountConnected; this covers the
            // already-connected case from the 18:22 verdict.
            refreshConnectedSources()
            syncAllAccounts(force = false)
        }
        viewModelScope.launch {
            // Periodic refresh while the app lives: hourly check, the
            // 6h staleness gate inside decides whether anything runs.
            while (true) {
                delay(60L * 60 * 1000)
                refreshConnectedSources()
                syncAllAccounts(force = false)
            }
        }
        viewModelScope.launch {
            while (true) {
                player.tick()
                // Position only moves while playing (100ms anchor for
                // mini-player progress + lyric interpolation; 250ms
                // left lyrics a beat late). Paused,
                // tick() changes nothing and redraws nothing -- player
                // listener events drive state -- so it is only a 10s
                // safety net, matching the lockscreen-lyrics idle poll.
                delay(if (playerState.value.isPlaying) 100 else 10_000)
            }
        }
        viewModelScope.launch {
            // Project to what lyrics/prefetch actually read and
            // distinct it: whole-state collection ran this (plus
            // maybePrefetchNextLyrics' next-song lookup) on every
            // 500ms position tick. Queue identity is by reference in
            // the projection tuple, so a tick with the same queue
            // list compares O(1) instead of walking every Song.
            playerState.map { state ->
                LyricsTrigger(
                    current = state.current,
                    queue = state.queue,
                    queueIndex = state.queueIndex,
                    repeatMode = state.repeatMode,
                    shuffle = state.shuffle,
                )
            }.distinctUntilChanged().collect { trigger ->
                val song = trigger.current
                if (song != null && song.id != lastLyricsSongId) {
                    lastLyricsSongId = song.id
                    loadLyrics(song)
                    refreshArtworkSeed(song)
                }
                // Prefetch the next song's lyrics (audit #18). Queue
                // edits that change the successor re-prefetch;
                // position ticks no longer reach here at all.
                maybePrefetchNextLyrics(trigger)
            }
        }
    }

    /**
     * Warm the lyrics cache for the deterministic next queue song.
     * Shuffle/repeat-one have no knowable successor, data saver and
     * offline skip entirely, and a short delay keeps the prefetch from
     * competing with the current song's resolve/lyrics (see
     * LyricsPrefetchPolicy). A newer pairing cancels the pending one.
     */
    private fun maybePrefetchNextLyrics(state: LyricsTrigger) {
        val next = com.app.euristic.lyrics.LyricsPrefetchPolicy.nextSong(
            state.queue, state.queueIndex, state.repeatMode, state.shuffle,
        )
        val currentId = state.current?.id
        // Cheap dedupe first: ConnectivityManager checks below must
        // not run when the pairing is unchanged.
        if (currentId.isNullOrBlank() || next == null || next.id == currentId ||
            com.app.euristic.lyrics.LyricsPrefetchPolicy.key(currentId, next.id) ==
            lastPrefetchedLyricsKey
        ) {
            return
        }
        val dataSaverActive = DataSaverPolicy.isActive(
            settings.value.dataSaver, appContext.isMeteredNetwork(),
        )
        if (!com.app.euristic.lyrics.LyricsPrefetchPolicy.shouldPrefetch(
                currentId, next, dataSaverActive, appContext.isOnline(),
                lastPrefetchedLyricsKey,
            )
        ) {
            return
        }
        val target = next // non-null: guarded above
        val key = com.app.euristic.lyrics.LyricsPrefetchPolicy.key(
            currentId.orEmpty(), target.id,
        )
        lastPrefetchedLyricsKey = key
        lyricsPrefetchJob?.cancel()
        lyricsPrefetchJob = viewModelScope.launch {
            delay(com.app.euristic.lyrics.LyricsPrefetchPolicy.PREFETCH_DELAY_MS)
            // Queue may have moved on during the delay; only warm the
            // song that is still next.
            val now = playerState.value
            val stillNext = com.app.euristic.lyrics.LyricsPrefetchPolicy.nextSong(
                now.queue, now.queueIndex, now.repeatMode, now.shuffle,
            )
            if (now.current?.id != currentId || stillNext?.id != target.id) {
                return@launch
            }
            syncLyricsRepositoryFlags()
            lyricsRepository.prefetch(target)
        }
    }

    /**
     * LyricsRepository's data-saver/Japanese flags were never set from
     * settings, so provider timeouts never shortened under data saver.
     * Sync them before every fetch/prefetch.
     */
    private fun syncLyricsRepositoryFlags() {
        lyricsRepository.dataSaverActive = DataSaverPolicy.isActive(
            settings.value.dataSaver, appContext.isMeteredNetwork(),
        )
        lyricsRepository.japaneseEnabled = settings.value.japaneseLyricsEnabled
    }

    fun loadHome() {
        if (_homeLoading.value) return
        _homeLoading.value = true
        _homeError.value = null
        viewModelScope.launch {
            try {
                if (!appContext.isOnline()) {
                    _homeError.value = "offline"
                } else {
                    _homeSections.value = innerTube.home()
                }
            } catch (e: Exception) {
                _homeError.value = e.message ?: "error"
            } finally {
                _homeLoading.value = false
            }
        }
    }

    fun loadLocal() {
        viewModelScope.launch {
            _localSongs.value = LocalLibrary.load(appContext)
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        lastSearchQuery = query
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            _searchLocal.value = emptyList()
            _searchPodcasts.value = emptyList()
            _searchEntries.value = emptyList()
            _searchSuggestions.value = emptyList()
            _searching.value = false
            return
        }
        _searching.value = true
        val mode = _searchMode.value
        searchJob = viewModelScope.launch {
            delay(300)
            val q = query.trim().lowercase()
            // "Di Pustaka kamu" pool: everything the user already has
            // (favorites/downloads/history/playlists/local), matched
            // per chip in the UI; here the song rows for Lagu/Episode.
            val libraryPool = (
                library.favorites.value + library.downloads.value +
                    library.history.value.map { it.song } +
                    library.playlists.value.flatMap { it.songs } +
                    _localSongs.value
                ).distinctBy { it.id }
            _searchLocal.value = when (mode) {
                SearchMode.SONGS -> libraryPool.filter { song ->
                    !song.isPodcastEpisode && (
                        song.title.lowercase().contains(q) ||
                            song.artist.lowercase().contains(q) ||
                            song.album.lowercase().contains(q)
                        )
                }.take(20)
                SearchMode.EPISODES -> libraryPool.filter { song ->
                    song.isPodcastEpisode && (
                        song.title.lowercase().contains(q) ||
                            song.artist.lowercase().contains(q) ||
                            song.album.lowercase().contains(q)
                        )
                }.take(20)
                else -> emptyList()
            }
            try {
                if (!appContext.isOnline()) {
                    _searchResults.value = emptyList()
                    _searchPodcasts.value = emptyList()
                    _searchEntries.value = emptyList()
                    return@launch
                }
                when (mode) {
                    SearchMode.SONGS -> coroutineScope {
                        // Songs + related artist cards in parallel.
                        // Podcast shows/episodes NEVER enter Lagu:
                        // episodes are filtered even when the song
                        // chip params rotate and the unfiltered
                        // fallback answers.
                        val songs = async {
                            runCatching { innerTube.search(query) }
                        }
                        val artists = async {
                            runCatching {
                                innerTube.searchEntries(
                                    query, InnerTube.SearchFilter.ARTISTS,
                                )
                            }.getOrDefault(emptyList())
                        }
                        val songResult = songs.await()
                            .map { list ->
                                list.filter { !it.isPodcastEpisode }
                            }
                        val foundSongs = songResult.getOrElse { throw it }
                        if (lastSearchQuery != query) return@coroutineScope
                        _searchPodcasts.value = emptyList()
                        _searchResults.value = foundSongs
                        _searchEntries.value = relatedArtists(
                            query, artists.await(), foundSongs,
                        )
                    }
                    SearchMode.PODCASTS -> {
                        val result = innerTube.searchPodcasts(query)
                        if (lastSearchQuery != query) return@launch
                        _searchEntries.value = emptyList()
                        _searchPodcasts.value = result.shows
                        _searchResults.value = result.episodes
                    }
                    SearchMode.EPISODES -> {
                        val result = innerTube.searchPodcasts(query)
                        if (lastSearchQuery != query) return@launch
                        _searchEntries.value = emptyList()
                        _searchPodcasts.value = emptyList()
                        _searchResults.value = result.episodes
                    }
                    SearchMode.ARTISTS, SearchMode.ALBUMS,
                    SearchMode.PLAYLISTS -> {
                        val filter = when (mode) {
                            SearchMode.ARTISTS -> InnerTube.SearchFilter.ARTISTS
                            SearchMode.ALBUMS -> InnerTube.SearchFilter.ALBUMS
                            else -> InnerTube.SearchFilter.PLAYLISTS
                        }
                        val entries = innerTube.searchEntries(query, filter)
                        if (lastSearchQuery != query) return@launch
                        _searchResults.value = emptyList()
                        _searchPodcasts.value = emptyList()
                        _searchEntries.value = entries
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Chip switch / retype cancels the previous search job;
                // that is not a failure and must never snackbar
                // "gagal" over the new search (podcast verdict).
                throw e
            } catch (e: Exception) {
                if (lastSearchQuery == query) {
                    _message.value = UiMessage(
                        if (mode == SearchMode.PODCASTS ||
                            mode == SearchMode.EPISODES
                        ) {
                            R.string.error_podcast_search
                        } else {
                            R.string.error_generic
                        },
                    )
                    _searchResults.value = emptyList()
                    _searchPodcasts.value = emptyList()
                    _searchEntries.value = emptyList()
                }
            } finally {
                if (lastSearchQuery == query) _searching.value = false
            }
        }
    }

    /**
     * Artist cards that belong under Lagu for [query]: the artist the
     * user named (name match either way, or a shared name token), or
     * the artist behind the top songs. Unrelated artist rows the
     * artist chip returns for a song-title query stay out.
     */
    private fun relatedArtists(
        query: String,
        artists: List<com.app.euristic.data.BrowseEntry>,
        songs: List<Song>,
    ): List<com.app.euristic.data.BrowseEntry> {
        val q = query.trim().lowercase()
        val qTokens = q.split(Regex("\\s+")).filter { it.length > 2 }
        val songArtists = songs.take(10)
            .map { it.artist.lowercase() }.toSet()
        return artists.filter { entry ->
            val name = entry.title.lowercase()
            name.contains(q) || q.contains(name) ||
                name in songArtists ||
                qTokens.any { token ->
                    name.split(Regex("\\s+")).any { it == token }
                }
        }.take(3)
    }

    // ---- podcast page ----

    data class PodcastUiState(
        val browseId: String = "",
        val detail: InnerTube.PodcastDetail? = null,
        val loading: Boolean = false,
        val error: String? = null,
    )

    private val _podcastState = MutableStateFlow(PodcastUiState())
    val podcastState: StateFlow<PodcastUiState> = _podcastState.asStateFlow()
    private var podcastJob: Job? = null

    fun loadPodcast(browseId: String, force: Boolean = false) {
        if (browseId.isBlank()) return
        val current = _podcastState.value
        if (!force && current.browseId == browseId &&
            (current.loading || current.detail != null)
        ) return
        podcastJob?.cancel()
        _podcastState.value = PodcastUiState(browseId = browseId, loading = true)
        podcastJob = viewModelScope.launch {
            try {
                if (!appContext.isOnline()) {
                    _podcastState.value = PodcastUiState(browseId, error = "offline")
                } else {
                    val detail = innerTube.podcast(browseId)
                    if (_podcastState.value.browseId == browseId) {
                        _podcastState.value = PodcastUiState(browseId, detail = detail)
                    }
                }
            } catch (e: Exception) {
                if (_podcastState.value.browseId == browseId) {
                    _podcastState.value =
                        PodcastUiState(browseId, error = e.message ?: "error")
                }
            }
        }
    }

    /** KVM fixture only: clearly-labelled sample podcast (never real data). */
    fun seedPodcastFixture() {
        podcastJob?.cancel()
        val show = appContext.getString(R.string.podcast_fixture_name)
        fun episode(id: String, title: String, durationMs: Long, published: String) = Song(
            id = id, title = title, artist = "Contoh Studio", album = show,
            durationMs = durationMs,
            source = com.app.euristic.data.SongSource.LOCAL,
            description = "Deskripsi episode contoh untuk pratinjau tampilan.",
            isPodcastEpisode = true, publishedText = published,
        )
        _podcastState.value = PodcastUiState(
            browseId = "fixture-podcast",
            detail = InnerTube.PodcastDetail(
                browseId = "fixture-podcast",
                title = show,
                author = "Contoh Studio",
                artworkUrl = "",
                description = "Podcast contoh untuk pratinjau tampilan Euristic.",
                episodes = listOf(
                    episode("fixture-episode-1", "Episode Contoh Satu", 2_730_000, "12 Jan 2026"),
                    episode("fixture-episode-2", "Episode Contoh Dua", 3_540_000, "5 Jan 2026"),
                    episode("fixture-episode-3", "Episode Contoh Tiga", 1_860_000, "29 Des 2025"),
                ),
            ),
        )
    }

    fun play(songs: List<Song>, index: Int = 0) = player.play(songs, index)
    // ---- artist page ----

    /** Artist page state; [detail] null while loading or after an error. */
    data class ArtistUiState(
        val browseId: String = "",
        val detail: InnerTube.ArtistDetail? = null,
        val loading: Boolean = false,
        val error: String? = null,
        /** Discography tab key currently expanding via its more endpoint. */
        val expandingTab: String? = null,
    )

    private val _artistState = MutableStateFlow(ArtistUiState())
    val artistState: StateFlow<ArtistUiState> = _artistState.asStateFlow()
    private var artistJob: Job? = null
    private val expandedArtistTabs = mutableSetOf<String>()

    /**
     * Load (or reload) an artist page. Same-artist reloads are skipped
     * unless [force] (retry); a different artist replaces the state so a
     * related-artist tap never shows the previous artist's sections.
     */
    fun loadArtist(browseId: String, force: Boolean = false) {
        if (browseId.isBlank()) return
        val current = _artistState.value
        if (!force && current.browseId == browseId &&
            (current.loading || current.detail != null)
        ) return
        artistJob?.cancel()
        expandedArtistTabs.clear()
        _artistState.value = ArtistUiState(browseId = browseId, loading = true)
        artistJob = viewModelScope.launch {
            try {
                if (!appContext.isOnline()) {
                    _artistState.value = ArtistUiState(browseId, error = "offline")
                } else {
                    val detail = innerTube.artist(browseId)
                    if (_artistState.value.browseId == browseId) {
                        _artistState.value =
                            ArtistUiState(browseId, detail = detail)
                        // Full counts, not shelf previews: page every
                        // section continuation in the background.
                        detail.moreEndpoints.keys.forEach { expandArtistTab(it) }
                        expandArtistTopSongs()
                    }
                }
            } catch (e: Exception) {
                if (_artistState.value.browseId == browseId) {
                    _artistState.value =
                        ArtistUiState(browseId, error = e.message ?: "error")
                }
            }
        }
    }

    /** KVM fixture only: clearly-labelled sample artist (never real data). */
    fun seedArtistFixture() {
        artistJob?.cancel()
        expandedArtistTabs.clear()
        val name = appContext.getString(R.string.artist_fixture_name)
        fun fixtureSong(id: String, title: String, durationMs: Long) = Song(
            id = id, title = title, artist = name, album = "Album Contoh",
            durationMs = durationMs, source = com.app.euristic.data.SongSource.LOCAL,
            artistId = "fixture-artist",
        )
        // 24 songs: Lagu teratas fixture proves the long numbered
        // list (real merge count is unit-tested in ArtistTopSongsTest).
        val top = (1..24).map { n ->
            fixtureSong(
                "fixture-artist-$n", "Lagu Populer $n",
                150_000L + n * 7_000L,
            )
        }
        _artistState.value = ArtistUiState(
            browseId = "fixture-artist",
            detail = InnerTube.ArtistDetail(
                browseId = "fixture-artist",
                name = name,
                artworkUrl = "",
                topSongs = top,
                albums = listOf(
                    com.app.euristic.data.BrowseEntry(
                        "fixture-album-1", "Album Contoh", "Album • 2026",
                        kind = com.app.euristic.data.BrowseEntry.Kind.ALBUM, year = "2026",
                    ),
                    com.app.euristic.data.BrowseEntry(
                        "fixture-album-2", "Album Lama", "Album • 2020",
                        kind = com.app.euristic.data.BrowseEntry.Kind.ALBUM, year = "2020",
                    ),
                ),
                description = appContext.getString(R.string.artist_fixture_about),
                subscribersText = appContext.getString(
                    R.string.artist_fixture_subscribers,
                ),
                monthlyAudienceText = appContext.getString(
                    R.string.artist_fixture_monthly,
                ),
                singles = listOf(
                    com.app.euristic.data.BrowseEntry(
                        "fixture-single-1", "Single Contoh", "Single • 2025",
                        kind = com.app.euristic.data.BrowseEntry.Kind.ALBUM, year = "2025",
                    ),
                ),
                videos = listOf(fixtureSong("fixture-video-1", "Video Contoh", 240_000)),
                playlists = listOf(
                    com.app.euristic.data.BrowseEntry(
                        "fixture-playlist-1", "Playlist Contoh", name,
                        kind = com.app.euristic.data.BrowseEntry.Kind.PLAYLIST,
                    ),
                ),
                relatedArtists = listOf(
                    com.app.euristic.data.BrowseEntry(
                        "fixture-related-1",
                        appContext.getString(R.string.artist_fixture_related),
                        kind = com.app.euristic.data.BrowseEntry.Kind.ARTIST,
                    ),
                ),
                latestEntry = com.app.euristic.data.BrowseEntry(
                    "fixture-album-1", "Album Contoh", "Album • 2026",
                    kind = com.app.euristic.data.BrowseEntry.Kind.ALBUM, year = "2026",
                ),
            ),
        )
    }

    /**
     * Full Lagu teratas (shelf is only 5): merge search + discography
     * in the background once per artist. Runs on load so Populer's
     * arrow opens an already-growing list, never a 5-song page.
     */
    fun expandArtistTopSongs() {
        val detail = _artistState.value.detail ?: return
        if (detail.browseId.startsWith("fixture")) return
        if (!expandedArtistTabs.add("${detail.browseId}:TOP_FULL")) return
        viewModelScope.launch {
            val songs = runCatching {
                if (appContext.isOnline()) innerTube.artistTopSongs(detail)
                else emptyList()
            }.getOrDefault(emptyList())
            if (songs.isEmpty()) return@launch
            val latest = _artistState.value
            val current = latest.detail ?: return@launch
            if (current.browseId != detail.browseId) return@launch
            // Keep whichever list is longer; merge logic already
            // deduped and ordered by popularity.
            if (songs.size >= current.topSongs.size) {
                _artistState.value = latest.copy(
                    detail = current.copy(topSongs = songs),
                )
            }
        }
    }

    /** Expand a discography tab through its shelf "more" endpoint, once. */
    fun expandArtistTab(tab: String) {
        if (tab == "SONGS") expandArtistTopSongs()
        val state = _artistState.value
        val detail = state.detail ?: return
        val ref = detail.moreEndpoints[tab] ?: return
        if (!expandedArtistTabs.add("${detail.browseId}:$tab")) return
        _artistState.value = state.copy(expandingTab = tab)
        viewModelScope.launch {
            val page = runCatching {
                if (appContext.isOnline()) innerTube.artistSection(ref)
                else InnerTube.ArtistSectionPage()
            }.getOrDefault(InnerTube.ArtistSectionPage())
            val latest = _artistState.value
            val current = latest.detail
            if (current == null || current.browseId != detail.browseId) return@launch
            val merged = when (tab) {
                "ALBUMS" -> current.copy(
                    albums = (current.albums + page.entries)
                        .distinctBy { it.id },
                )
                "SINGLES" -> current.copy(
                    singles = (current.singles + page.entries)
                        .distinctBy { it.id },
                )
                "SONGS" -> current.copy(
                    topSongs = (current.topSongs + page.songs.map { song ->
                        song.copy(
                            artist = song.artist.ifBlank { current.name },
                            artistId = song.artistId.ifBlank { current.browseId },
                        )
                    }).distinctBy { it.id }
                        .distinctBy {
                            it.title.lowercase().substringBefore("(").trim() +
                                "|" + it.artist.lowercase()
                        },
                )
                "VIDEOS" -> current.copy(
                    videos = (current.videos + page.songs).distinctBy { it.id },
                )
                "LIVE" -> current.copy(
                    livePerformances = (current.livePerformances + page.songs)
                        .distinctBy { it.id },
                )
                else -> current
            }
            _artistState.value = latest.copy(detail = merged, expandingTab = null)
        }
    }

    /** Putar/Acak on the artist page: the popular list is the queue. */
    fun playArtist(detail: InnerTube.ArtistDetail, shuffle: Boolean) {
        val songs = detail.topSongs.ifEmpty {
            listOfNotNull(detail.latestSong) + detail.videos
        }
        if (songs.isEmpty()) {
            showMessageRes(R.string.artist_no_songs)
            return
        }
        if (shuffle) {
            player.play(songs.shuffled(), 0)
            if (!playerState.value.shuffle) player.toggleShuffle()
        } else {
            player.play(songs, 0)
        }
    }

    /** Serupa: header artist radio when served, else radio of the top song. */
    fun playArtistRadio(detail: InnerTube.ArtistDetail) {
        viewModelScope.launch {
            val songs = runCatching {
                if (!appContext.isOnline()) return@runCatching emptyList<Song>()
                when {
                    detail.radioPlaylistId.isNotBlank() ->
                        innerTube.radioPlaylist(
                            detail.radioPlaylistId, detail.radioVideoId,
                        ).items
                    detail.topSongs.isNotEmpty() ->
                        innerTube.radio(detail.topSongs.first().id).items
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
            if (songs.isEmpty()) {
                showMessageRes(R.string.error_generic)
            } else {
                player.play(songs, 0)
            }
        }
    }

    /** Album/single/playlist card: fetch its songs and play them. */
    fun playBrowseEntry(entry: com.app.euristic.data.BrowseEntry) {
        viewModelScope.launch {
            val songs = runCatching {
                if (!appContext.isOnline()) return@runCatching emptyList<Song>()
                when (entry.kind) {
                    com.app.euristic.data.BrowseEntry.Kind.ALBUM ->
                        innerTube.album(entry.id).songs
                    com.app.euristic.data.BrowseEntry.Kind.PLAYLIST ->
                        innerTube.playlistSongs(entry.id)
                    com.app.euristic.data.BrowseEntry.Kind.PODCAST ->
                        innerTube.podcast(entry.id).episodes
                    com.app.euristic.data.BrowseEntry.Kind.ARTIST -> emptyList()
                }
            }.getOrDefault(emptyList())
            if (songs.isEmpty()) {
                showMessageRes(R.string.error_generic)
            } else {
                player.play(songs, 0)
            }
        }
    }

    // ---- followed artists / new-release notifications ----

    val followedArtists: StateFlow<List<FollowedArtist>> = library.followedArtists

    enum class FollowToggleResult { FOLLOWED_FIRST, FOLLOWED, UNFOLLOWED }

    /**
     * Ikuti/Diikuti on the artist page. Following captures the current
     * latest release as the baseline (never notified), so only releases
     * after this moment announce themselves. The caller asks for the
     * notification permission on [FollowToggleResult.FOLLOWED_FIRST]
     * (first follow ever), never at app open.
     */
    fun toggleFollowArtist(detail: InnerTube.ArtistDetail): FollowToggleResult {
        if (library.isFollowingArtist(detail.browseId)) {
            library.unfollowArtist(detail.browseId)
            ReleaseScheduler.refreshAsync(appContext)
            showMessageRes(R.string.msg_artist_unfollowed, detail.name)
            return FollowToggleResult.UNFOLLOWED
        }
        val wasEmpty = library.followedArtists.value.isEmpty()
        val baseline = ReleaseLogic.candidateOf(detail)
        library.followArtist(
            FollowedArtist(
                browseId = detail.browseId,
                name = detail.name,
                artworkUrl = detail.artworkUrl,
                followedAt = System.currentTimeMillis(),
                lastSeenReleaseId = baseline?.id.orEmpty(),
                lastSeenReleaseTitle = baseline?.title.orEmpty(),
                baselineSet = true,
            ),
        )
        ReleaseScheduler.refreshAsync(appContext)
        showMessageRes(R.string.msg_artist_followed, detail.name)
        return if (wasEmpty) {
            FollowToggleResult.FOLLOWED_FIRST
        } else {
            FollowToggleResult.FOLLOWED
        }
    }

    /**
     * Settings toggle for new-release notifications. Persist first,
     * then refresh the periodic work: ON schedules (when an artist is
     * followed), OFF cancels it outright.
     */
    fun setReleaseNotifications(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.update({ it.copy(releaseNotifications = enabled) }, settings.value)
            ReleaseScheduler.refresh(appContext)
        }
    }

    // ---- release page (album/single from a notification or card) ----

    data class ReleaseUiState(
        val releaseId: String = "",
        val title: String = "",
        val artist: String = "",
        val artworkUrl: String = "",
        val year: String = "",
        val type: ReleaseType = ReleaseType.UNKNOWN,
        val songs: List<Song> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null,
    )

    private val _releaseState = MutableStateFlow(ReleaseUiState())
    val releaseState: StateFlow<ReleaseUiState> = _releaseState.asStateFlow()
    private var releaseJob: Job? = null

    /**
     * Load an album/single page. [candidate] carries what the
     * notification already knew (title/artist/artwork/type) so the
     * header renders instantly; the song list comes from the album
     * browse. A lone-song release needs no fetch. Fixture ids seed
     * labelled local songs for the KVM notification proof.
     */
    fun loadRelease(candidate: ReleaseCandidate, force: Boolean = false) {
        val current = _releaseState.value
        if (!force && current.releaseId == candidate.id &&
            (current.loading || current.songs.isNotEmpty())
        ) return
        releaseJob?.cancel()
        val header = ReleaseUiState(
            releaseId = candidate.id,
            title = candidate.title,
            artist = candidate.artistName,
            artworkUrl = candidate.artworkUrl,
            year = candidate.year,
            type = candidate.type,
            loading = true,
        )
        _releaseState.value = header
        if (candidate.kind == ReleaseKind.SONG) {
            _releaseState.value = header.copy(
                loading = false,
                songs = listOf(
                    Song(
                        id = candidate.id,
                        title = candidate.title,
                        artist = candidate.artistName,
                        album = candidate.title,
                        artworkUrl = candidate.artworkUrl,
                    ),
                ),
            )
            return
        }
        if (candidate.id.startsWith("fixture-")) {
            val artist = candidate.artistName.ifBlank {
                appContext.getString(R.string.artist_fixture_name)
            }
            _releaseState.value = header.copy(
                loading = false,
                artist = artist,
                songs = listOf(
                    Song(
                        id = "fixture-release-song-1",
                        title = candidate.title,
                        artist = artist,
                        album = candidate.title,
                        durationMs = 214_000,
                        source = com.app.euristic.data.SongSource.LOCAL,
                        artistId = "fixture-artist",
                    ),
                ),
            )
            return
        }
        releaseJob = viewModelScope.launch {
            try {
                if (!appContext.isOnline()) {
                    _releaseState.value = header.copy(loading = false, error = "offline")
                } else {
                    val album = innerTube.album(candidate.id)
                    if (_releaseState.value.releaseId == candidate.id) {
                        _releaseState.value = header.copy(
                            loading = false,
                            title = album.title.ifBlank { candidate.title },
                            artist = album.artist.ifBlank { candidate.artistName },
                            artworkUrl = album.artworkUrl.ifBlank { candidate.artworkUrl },
                            year = album.year.ifBlank { candidate.year },
                            songs = album.songs,
                            error = if (album.songs.isEmpty()) "empty" else null,
                        )
                    }
                }
            } catch (e: Exception) {
                if (_releaseState.value.releaseId == candidate.id) {
                    _releaseState.value =
                        header.copy(loading = false, error = e.message ?: "error")
                }
            }
        }
    }

    /**
     * KVM fixture only (debug deep link): seed a followed fixture
     * artist with an old baseline, then run the real checker engine
     * against a fake artist page whose latest release is new, so the
     * posted notification is the production path end to end.
     */
    fun seedReleaseNotificationFixture() {
        viewModelScope.launch {
            com.app.euristic.releases.ReleaseFixture.run(appContext, library)
        }
    }

    /**
     * Resolve a song's artist page target. Uses the served artistId when
     * present; otherwise one artist search by exact name (local/imported
     * songs). [onResolved] receives (browseId, name, artworkUrl); a
     * failed resolve shows an honest message instead of opening a guess.
     */
    fun resolveArtist(song: Song, onResolved: (String, String, String) -> Unit) {
        if (song.artistId.isNotBlank()) {
            onResolved(song.artistId, song.artist, "")
            return
        }
        val name = song.artist.trim()
        if (name.isBlank()) {
            showMessageRes(R.string.artist_not_found)
            return
        }
        viewModelScope.launch {
            val entries = runCatching {
                if (appContext.isOnline()) {
                    innerTube.searchEntries(
                        name, InnerTube.SearchFilter.ARTISTS,
                    )
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
            val match = entries.firstOrNull {
                it.title.equals(name, ignoreCase = true)
            } ?: entries.firstOrNull()
            if (match == null) {
                showMessageRes(R.string.artist_not_found)
            } else {
                onResolved(match.id, match.title, match.artworkUrl)
            }
        }
    }

    /**
     * Resolve an artist entry (search/library/home) to a real browseId.
     * Library-derived artists often carry no artistId; tapping them must
     * open the artist page (user verdict 2026-12-29: tap played a song
     * instead), so resolve by exact-name artist search, never by
     * committing a search or playing a representative song.
     */
    fun resolveArtistEntry(
        entry: com.app.euristic.data.BrowseEntry,
        onResolved: (com.app.euristic.data.BrowseEntry) -> Unit,
    ) {
        if (entry.id.isNotBlank()) {
            onResolved(entry)
            return
        }
        val name = entry.title.trim()
        if (name.isBlank()) {
            showMessageRes(R.string.artist_not_found)
            return
        }
        viewModelScope.launch {
            val entries = runCatching {
                if (appContext.isOnline()) {
                    innerTube.searchEntries(
                        name, InnerTube.SearchFilter.ARTISTS,
                    )
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
            val match = entries.firstOrNull {
                it.title.equals(name, ignoreCase = true)
            } ?: entries.firstOrNull()
            if (match == null) {
                showMessageRes(R.string.artist_not_found)
            } else {
                onResolved(
                    match.copy(
                        artworkUrl = match.artworkUrl
                            .ifBlank { entry.artworkUrl },
                    ),
                )
            }
        }
    }

    /** Putar lagu teratas / Acak from an artist entry (long-press menu). */
    fun playArtistEntry(
        entry: com.app.euristic.data.BrowseEntry,
        shuffle: Boolean,
        localSongs: List<Song> = emptyList(),
    ) {
        if (localSongs.isNotEmpty() && entry.id.isBlank()) {
            if (shuffle) {
                player.play(localSongs.shuffled(), 0)
                if (!playerState.value.shuffle) player.toggleShuffle()
            } else {
                player.play(localSongs, 0)
            }
            return
        }
        resolveArtistEntry(entry) { resolved ->
            viewModelScope.launch {
                val detail = runCatching {
                    if (appContext.isOnline()) {
                        innerTube.artist(resolved.id)
                    } else {
                        null
                    }
                }.getOrNull()
                if (detail == null) {
                    if (localSongs.isNotEmpty()) {
                        player.play(
                            if (shuffle) localSongs.shuffled()
                            else localSongs,
                            0,
                        )
                    } else {
                        showMessageRes(R.string.artist_no_songs)
                    }
                } else {
                    playArtist(detail, shuffle)
                }
            }
        }
    }

    /** Ikuti/berhenti ikuti from an artist entry (long-press menu). */
    fun toggleFollowArtistEntry(
        entry: com.app.euristic.data.BrowseEntry,
    ) {
        resolveArtistEntry(entry) { resolved ->
            if (library.isFollowingArtist(resolved.id)) {
                library.unfollowArtist(resolved.id)
                ReleaseScheduler.refreshAsync(appContext)
                showMessageRes(R.string.msg_artist_unfollowed, resolved.title)
                return@resolveArtistEntry
            }
            viewModelScope.launch {
                // Fetch the detail so the new-release baseline is the
                // real latest release, same as following from the page.
                val detail = runCatching {
                    if (appContext.isOnline()) {
                        innerTube.artist(resolved.id)
                    } else {
                        null
                    }
                }.getOrNull() ?: InnerTube.ArtistDetail(
                    browseId = resolved.id,
                    name = resolved.title,
                    artworkUrl = resolved.artworkUrl,
                )
                toggleFollowArtist(detail)
            }
        }
    }

    /** Library album row tap: resolve + open the album page, not play. */
    fun resolveAlbumEntry(
        album: String,
        artist: String,
        onResolved: (com.app.euristic.data.BrowseEntry) -> Unit,
    ) {
        viewModelScope.launch {
            val query = listOf(album, artist)
                .filter { it.isNotBlank() }.joinToString(" ")
            val entries = runCatching {
                if (appContext.isOnline()) {
                    innerTube.searchEntries(
                        query, InnerTube.SearchFilter.ALBUMS,
                    )
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
            val match = entries.firstOrNull {
                it.title.equals(album, ignoreCase = true)
            } ?: entries.firstOrNull()
            if (match == null) {
                showMessageRes(R.string.artist_not_found)
            } else {
                onResolved(match)
            }
        }
    }

    /** Fetch songs/episodes behind an album/playlist/podcast entry. */
    fun fetchEntrySongs(
        entry: com.app.euristic.data.BrowseEntry,
        onSongs: (List<Song>) -> Unit,
    ) {
        viewModelScope.launch {
            val songs = runCatching {
                if (!appContext.isOnline()) return@runCatching emptyList()
                when (entry.kind) {
                    com.app.euristic.data.BrowseEntry.Kind.ALBUM ->
                        innerTube.album(entry.id).songs
                    com.app.euristic.data.BrowseEntry.Kind.PLAYLIST ->
                        innerTube.playlistSongs(entry.id)
                    com.app.euristic.data.BrowseEntry.Kind.PODCAST ->
                        innerTube.podcast(entry.id).episodes
                    com.app.euristic.data.BrowseEntry.Kind.ARTIST ->
                        innerTube.artist(entry.id).topSongs
                }
            }.getOrDefault(emptyList())
            if (songs.isEmpty()) {
                showMessageRes(R.string.error_generic)
            } else {
                onSongs(songs)
            }
        }
    }

    fun playSong(song: Song) = player.play(listOf(song), 0)

    fun loadLyrics(song: Song, forceProvider: String? = null) {
        if (song.isPodcastEpisode) {
            // Episodes have no song lyrics; searching by episode title
            // only wastes requests and can attach a wrong song's text.
            lyricsJob?.cancel()
            _lyrics.value = null
            _lyricsLoading.value = false
            return
        }
        syncLyricsRepositoryFlags()
        lyricsJob?.cancel()
        lyricsTranslationJob?.cancel()
        _lyricsTranslationLoading.value = false
        _lyricsTranslationUnavailable.value = false
        translationResolvedKey = ""
        baseLyricsSongId = song.id
        baseLyricsLoaded = false
        _lyricsLoading.value = true
        if (forceProvider == null) {
            baseLyrics = lyricsRepository.cached(song)
            _lyrics.value = baseLyrics
        } else {
            baseLyrics = null
        }
        lyricsJob = viewModelScope.launch {
            try {
                val result = lyricsRepository.fetch(song, forceProvider)
                if (playerState.value.current?.id == song.id) {
                    baseLyrics = result
                    baseLyricsLoaded = true
                    _lyrics.value = result
                }
            } catch (e: Exception) {
                if (playerState.value.current?.id == song.id) {
                    baseLyricsLoaded = true
                }
                _message.value = UiMessage(R.string.lyrics_none)
            } finally {
                _lyricsLoading.value = false
            }
        }
    }

    /** Load every provider version for the Versi tab (real answers only). */
    fun loadLyricsVersions(titleOverride: String = "", artistOverride: String = "") {
        val song = playerState.value.current ?: return
        syncLyricsRepositoryFlags()
        lyricsVersionsJob?.cancel()
        _lyricsVersionsLoading.value = true
        lyricsVersionsJob = viewModelScope.launch {
            try {
                val versions = lyricsRepository.fetchAllVersions(
                    song, titleOverride.trim(), artistOverride.trim(),
                )
                if (playerState.value.current?.id == song.id) {
                    _lyricsVersions.value = versions
                }
            } finally {
                _lyricsVersionsLoading.value = false
            }
        }
    }

    /** Make [version] the lyrics for the current song and persist it. */
    fun applyLyricsVersion(version: LyricsResult) {
        val song = playerState.value.current ?: return
        lyricsJob?.cancel()
        lyricsTranslationJob?.cancel()
        baseLyrics = version
        baseLyricsSongId = song.id
        baseLyricsLoaded = true
        translationResolvedKey = ""
        _lyrics.value = version
        _lyricsLoading.value = false
        viewModelScope.launch { lyricsRepository.saveVersion(song, version) }
    }

    /**
     * Save user-written lyrics (LRC / plain / ChordPro) for the current
     * song. Returns false when the text carries no lyric lines at all.
     */
    fun saveCustomLyrics(text: String): Boolean {
        val song = playerState.value.current ?: return false
        val parsed = LyricsTiming.parseCustom(text, CUSTOM_LYRICS_PROVIDER)
            ?: return false
        applyLyricsVersion(parsed)
        _lyricsVersions.value = listOf(parsed) +
            _lyricsVersions.value.filter { it.provider != CUSTOM_LYRICS_PROVIDER }
        return true
    }

    /**
     * Lazily resolve the translation for the current song. Called when the
     * lyrics view (or lyrics settings) is actually open, so songs never
     * burn caption/MyMemory requests nobody looks at. Mode ORIGINAL with
     * provider lyrics needs nothing; with no provider lyrics at all, a
     * caption track may still serve as the labelled lyric source.
     */
    fun ensureLyricsTranslation() {
        val song = playerState.value.current ?: return
        if (baseLyricsSongId != song.id || !baseLyricsLoaded) return
        val currentSettings = settings.value
        val mode = lyricsTranslationModeOf(
            currentSettings.lyricsTranslationMode,
            currentSettings.lyricsOtherLanguage,
        )
        val original = baseLyrics
        if (mode == LyricsTranslationMode.ORIGINAL && original != null) {
            if (_lyrics.value !== original) _lyrics.value = original
            _lyricsTranslationUnavailable.value = false
            // Re-resolve (from cache) if the user switches back to a
            // translation mode; the overlay was just removed above.
            translationResolvedKey = ""
            return
        }
        // Debug fixture already carries its labelled sample translation;
        // never send fixture ids to caption/MyMemory endpoints.
        if (original?.provider == LyricsFixture.PROVIDER) return
        val language = LyricsTranslationLanguages.normalize(
            currentSettings.lyricsTranslationLanguage,
        )
        val key = song.id + "|" + language + "|" + (original?.provider ?: "none")
        if (key == translationResolvedKey) return
        if (lyricsTranslationJob?.isActive == true) return
        _lyricsTranslationLoading.value = true
        lyricsTranslationJob = viewModelScope.launch {
            try {
                val result = lyricsTranslationRepository.fetch(song, original, language)
                if (playerState.value.current?.id != song.id) return@launch
                // Settings may have moved on while fetching; the view's
                // effect re-runs ensure for the new choice.
                val latest = settings.value
                if (LyricsTranslationLanguages.normalize(
                        latest.lyricsTranslationLanguage,
                    ) != language
                ) {
                    return@launch
                }
                translationResolvedKey = key
                if (result != null) {
                    _lyrics.value = result
                    _lyricsTranslationUnavailable.value =
                        mode != LyricsTranslationMode.ORIGINAL &&
                            result.translationSource.isBlank()
                } else {
                    _lyricsTranslationUnavailable.value =
                        mode != LyricsTranslationMode.ORIGINAL
                }
            } catch (e: Exception) {
                if (playerState.value.current?.id == song.id) {
                    translationResolvedKey = key
                    _lyricsTranslationUnavailable.value =
                        mode != LyricsTranslationMode.ORIGINAL
                }
            } finally {
                _lyricsTranslationLoading.value = false
            }
        }
    }

    fun importPlaylist(link: String) {
        viewModelScope.launch {
            _importPreview.value = null
            _importProgress.value = 0 to 0
            try {
                val fetched = importer.fetchImport(link)
                val name = fetched.name
                val tracks = fetched.tracks
                val matched = importer.matchTracks(tracks) { done, total ->
                    _importProgress.value = done to total
                }
                _importPreview.value = ImportPreview(
                    name = name,
                    source = importer.detectSource(link),
                    tracks = tracks,
                    matched = matched,
                    duplicates = importer.countDuplicates(tracks),
                    sourcePlaylistId = fetched.sourcePlaylistId,
                )
            } catch (e: Exception) {
                _message.value = UiMessage(R.string.msg_import_failed)
            } finally {
                _importProgress.value = null
            }
        }
    }

    fun saveImport() {
        val preview = _importPreview.value ?: return
        val songs = preview.matched.mapNotNull { it.second }.distinctBy { it.id }
        library.upsertImportedPlaylist(preview.name, songs, preview.source.toOrigin(), preview.sourcePlaylistId)
        _importPreview.value = null
        _message.value = UiMessage(R.string.msg_import_saved, listOf(preview.name))
    }

    fun download(song: Song) {
        val current = settings.value
        if (!DataSaverPolicy.canDownload(
                current.dataSaver,
                appContext.isMeteredNetwork(),
                current.downloadWifiOnly,
                appContext.isWifi(),
            )
        ) {
            _message.value = UiMessage(R.string.msg_download_deferred)
            return
        }
        viewModelScope.launch {
            val result = downloads.download(
                song,
                // Separate download tier, not the streaming tier.
                DataSaverPolicy.downloadTargetBps(current.downloadQuality),
            )
            result.onSuccess { _message.value = UiMessage(R.string.msg_downloaded, listOf(song.title)) }
                .onFailure { _message.value = UiMessage(R.string.msg_download_failed) }
        }
    }

    /**
     * Download a whole playlist (audit #14): one data-saver/Wi-Fi gate
     * check for the batch (not per song), then DownloadManager queues
     * the eligible songs. Returns via message how many were queued.
     */
    fun downloadPlaylist(songs: List<Song>) {
        val current = settings.value
        if (!DataSaverPolicy.canDownload(
                current.dataSaver,
                appContext.isMeteredNetwork(),
                current.downloadWifiOnly,
                appContext.isWifi(),
            )
        ) {
            _message.value = UiMessage(R.string.msg_download_deferred)
            return
        }
        val queued = downloads.downloadAll(
            songs, DataSaverPolicy.downloadTargetBps(current.downloadQuality),
        )
        _message.value = if (queued > 0) {
            UiMessage(R.string.menu_download_started, listOf(queued))
        } else {
            UiMessage(R.string.msg_playlist_all_downloaded)
        }
    }

    /** Remove every download belonging to a playlist, in one batch. */
    fun removePlaylistDownloads(songs: List<Song>) {
        val removed = downloads.deleteSongs(songs)
        _message.value = UiMessage(R.string.msg_playlist_downloads_removed, listOf(removed))
    }

    /** Sleep timer is owned by the playback service; see PlayerController. */
    fun setSleepTimer(minutes: Int) = player.setSleepTimer(minutes)

    fun updateSettings(transform: (EuristicSettings) -> EuristicSettings) {
        viewModelScope.launch {
            settingsStore.update(transform, settings.value)
        }
    }

    // Anti-spam: the same message repeated inside MESSAGE_DEDUPE_MS is
    // dropped instead of queueing toast after toast over the content
    // (screenshot verdict: repeated "Video is off..." over the lyrics).
    private var lastMessageKey: String = ""
    private var lastMessageMs: Long = 0L

    private fun acceptMessage(key: String): Boolean {
        val now = System.currentTimeMillis()
        if (key == lastMessageKey && !messageAccepted(lastMessageMs, now)) return false
        lastMessageKey = key
        lastMessageMs = now
        return true
    }

    fun showMessage(text: String) {
        if (acceptMessage("raw:$text")) {
            _message.value = UiMessage(R.string.error_generic, raw = text)
        }
    }

    fun showMessageRes(@StringRes resId: Int, vararg args: Any) {
        if (acceptMessage("res:$resId:${args.joinToString()}")) {
            _message.value = UiMessage(resId, args.toList())
        }
    }
    fun clearMessage() { _message.value = null }


    // Seed colors by song id, so the Now Playing swipe can blend the
    // background tint toward the NEIGHBOUR's seed with drag progress
    // instead of only animating after the track change lands. Bounded:
    // a long session must not accumulate one entry per song forever.
    // Main-thread confined (viewModelScope + withContext resume).
    private val artworkSeedCache = LinkedHashMap<String, Color?>()
    private val artworkSeedInFlight = mutableSetOf<String>()

    /** Cached seed for [song] without fetching, or null if unknown. */
    fun cachedArtworkSeed(song: Song?): Color? =
        song?.let { artworkSeedCache[it.id] }

    /** True once a seed fetch for [song] has settled (color or null). */
    fun hasCachedArtworkSeed(song: Song?): Boolean =
        song != null && song.id in artworkSeedCache

    /**
     * Warm the seed cache for swipe neighbours (previous/next) while
     * Now Playing is open, so the tint blend is ready at first touch.
     * Two small cached-image fetches at most; already-cached or
     * in-flight songs are skipped.
     */
    fun prewarmArtworkSeeds(songs: List<Song?>) {
        songs.forEach { song ->
            if (song == null || song.artworkUrl.isBlank()) return@forEach
            if (song.id in artworkSeedCache || !artworkSeedInFlight.add(song.id)) {
                return@forEach
            }
            viewModelScope.launch {
                try {
                    cacheArtworkSeed(song, fetchArtworkSeed(song))
                } finally {
                    artworkSeedInFlight.remove(song.id)
                }
            }
        }
    }

    private fun cacheArtworkSeed(song: Song, color: Color?) {
        artworkSeedCache[song.id] = color
        while (artworkSeedCache.size > 24) {
            artworkSeedCache.remove(artworkSeedCache.keys.first())
        }
    }

    private suspend fun fetchArtworkSeed(song: Song): Color? =
        withContext(Dispatchers.IO) {
            runCatching {
                // Seed color needs a thumbnail, not the cover: the
                // old path downloaded the full artworkUrl and decoded
                // it full-res (1200px+ = ~6MB bitmap) per song plus
                // both swipe neighbours.
                val url = com.app.euristic.data.RendererParser
                    .resizeArtwork(song.artworkUrl, 128)
                val request = okhttp3.Request.Builder().url(url).build()
                com.app.euristic.util.Http.cachedClient(appContext, settings.value.imageCacheLimitMb)
                    .newCall(request).execute().use { response ->
                        val bytes = response.body?.bytes() ?: return@use null
                        val bounds = android.graphics.BitmapFactory.Options()
                            .apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory
                            .decodeByteArray(bytes, 0, bytes.size, bounds)
                        val options = android.graphics.BitmapFactory.Options()
                            .apply {
                                inSampleSize = artworkSampleSize(
                                    bounds.outWidth, bounds.outHeight, 128,
                                )
                            }
                        val bitmap = android.graphics.BitmapFactory
                            .decodeByteArray(bytes, 0, bytes.size, options)
                            ?: return@use null
                        // MaterialKolor ranks theme-suitable colors from the
                        // artwork (quantize + score internally); the top color
                        // is the seed, normalized again by Theme.normalizeSeed.
                        ArtworkColors.seedFromBitmapOrNull(bitmap)
                    }
            }.getOrNull()
        }

    /** Extract a seed color from the current artwork for dynamic theming. */
    fun refreshArtworkSeed(song: Song?) {
        if (song == null || song.artworkUrl.isBlank()) {
            _artworkSeed.value = null
            return
        }
        artworkSeedCache[song.id]?.let { cached ->
            _artworkSeed.value = cached
            return
        }
        viewModelScope.launch {
            val color = fetchArtworkSeed(song)
            cacheArtworkSeed(song, color)
            if (playerState.value.current?.id == song.id) _artworkSeed.value = color
        }
    }

    fun jumpToChorus() {
        val state = playerState.value
        val duration = state.durationMs.takeIf { it > 0 } ?: state.current?.durationMs ?: 0L
        player.seekTo(chorusSeekMs(duration, state.positionMs))
    }

    /** Play similar songs: search by artist, queue results after current. */
    fun playSimilar(song: Song) {
        viewModelScope.launch {
            val results = runCatching {
                if (appContext.isOnline()) innerTube.search(song.artist) else emptyList()
            }.getOrDefault(emptyList()).filter { it.id != song.id }
            if (results.isEmpty()) {
                showMessageRes(R.string.error_generic)
            } else {
                player.play(listOf(song) + results, 0)
            }
        }
    }

    fun removeDownload(song: Song) {
        downloads.delete(song)
        library.removeDownload(song.id)
        showMessageRes(R.string.msg_removed_download)
    }

    /** Bulk queue removal using the existing single-item player API. */
    fun removeQueueIndices(indices: Collection<Int>) {
        indices.sortedDescending().forEach { player.removeFromQueue(it) }
    }

    fun clearQueueKeepingCurrent() {
        val state = playerState.value
        val remove = state.queue.indices.filter { it != state.queueIndex }
        removeQueueIndices(remove)
    }

    fun playAfterCurrent(songs: List<Song>) {
        // playNext inserts right after current, so reverse to keep order.
        songs.asReversed().forEach { player.playNext(it) }
        if (songs.isNotEmpty()) showMessageRes(R.string.msg_play_next)
    }

    fun addSongsToQueueEnd(songs: List<Song>) {
        songs.forEach { player.addToQueue(it) }
        if (songs.isNotEmpty()) showMessageRes(R.string.msg_added_queue)
    }

    fun addSongsToPlaylist(playlistId: String, songs: List<Song>) {
        songs.forEach { library.addToPlaylist(playlistId, it) }
        val name = library.playlists.value.firstOrNull { it.id == playlistId }?.name.orEmpty()
        showMessageRes(R.string.msg_added_playlist, name)
    }

    // ---- account playlist auto-sync ----

    private fun syncPersistKey(source: ImportSource): String =
        "sync_${source.name.lowercase()}_at"

    private fun serviceFor(source: ImportSource): MusicService? = when (source) {
        ImportSource.YOUTUBE -> MusicService.YOUTUBE_MUSIC
        ImportSource.SPOTIFY -> null // URL import only, no login
        ImportSource.APPLE -> MusicService.APPLE_MUSIC
        ImportSource.UNKNOWN -> null
    }

    fun sourceFor(service: MusicService): ImportSource = when (service) {
        MusicService.YOUTUBE_MUSIC -> ImportSource.YOUTUBE
        MusicService.APPLE_MUSIC -> ImportSource.APPLE
    }

    /**
     * Re-read which providers currently hold a session cookie.
     * SecureStore reads are file IO + Keystore decrypt: they ran on the
     * main thread at startup (600ms into the splash) and on every sync
     * entry point. Now the reads happen on IO; only the StateFlow
     * write lands on main.
     */
    fun refreshConnectedSources() {
        viewModelScope.launch { refreshConnectedSourcesIo() }
    }

    private suspend fun refreshConnectedSourcesIo() {
        _connectedSources.value = withContext(Dispatchers.IO) {
            // Spotify login removed: purge any stored session/profile.
            secureStore.remove("spotify_cookie")
            secureStore.remove("spotify_cookie_name")
            secureStore.remove("spotify_cookie_avatar")
            MusicService.entries
                .filter { AccountSessions.hasSession(it, secureStore.get(it.secureKey)) }
                .map { sourceFor(it) }
                .toSet()
        }
    }

    /** Called right after a login session is captured/verified. */
    fun onAccountConnected(service: MusicService) {
        refreshConnectedSources()
        syncAccount(sourceFor(service), force = true, manual = false)
    }

    /** Disconnect keeps synced playlists (user data); only state resets. */
    fun onAccountDisconnected(service: MusicService) {
        refreshConnectedSources()
        val source = sourceFor(service)
        syncJobs.remove(source)?.cancel()
        _syncStates.update { states ->
            states + (source to ProviderSyncState(source = source))
        }
        viewModelScope.launch(Dispatchers.IO) {
            secureStore.remove(syncPersistKey(source))
        }
    }

    /** "Sinkronkan sekarang" for every connected provider. */
    fun syncAllAccounts(force: Boolean, manual: Boolean = false) {
        viewModelScope.launch {
            refreshConnectedSourcesIo()
            _connectedSources.value.forEach { source ->
                syncAccount(source, force = force, manual = manual)
            }
        }
    }

    /**
     * Sync one provider. Automatic runs respect the 6h staleness gate
     * (last success persisted across restarts, with the newest synced
     * playlist row as fallback); [force] is the manual/connect path.
     * State always lands in [syncStates] so Asal musik and Pustaka can
     * show progress, result, or a localized error with Coba lagi.
     */
    fun syncAccount(source: ImportSource, force: Boolean, manual: Boolean = false) {
        val service = serviceFor(source) ?: return
        if (syncJobs[source]?.isActive == true) return
        // The whole decision prelude (session-cookie decrypt + persisted
        // lastSyncAt read) is IO; it used to run synchronously on the
        // caller's (main) thread. The tracked job starts immediately so
        // the isActive guard above still dedupes concurrent calls.
        syncJobs[source] = viewModelScope.launch {
        refreshConnectedSourcesIo()
        val connected = source in _connectedSources.value
        val persistedAt = withContext(Dispatchers.IO) {
            secureStore.get(syncPersistKey(source))?.toLongOrNull() ?: 0L
        }
        val playlistAt = library.playlists.value
            .filter { playlistOriginSource(it.origin) == source }
            .maxOfOrNull { it.lastSyncedAt } ?: 0L
        val lastSyncAt = maxOf(
            persistedAt, playlistAt,
            _syncStates.value[source]?.lastSyncAt ?: 0L,
        )
        if (!connected) {
            if (force) {
                _syncStates.update { states ->
                    states + (source to ProviderSyncState(
                        source = source,
                        status = SyncStatus.UNAVAILABLE,
                        lastSyncAt = lastSyncAt,
                        errorCode = "not_connected",
                    ))
                }
            }
            return@launch
        }
        if (!shouldAutoSync(connected = true, lastSyncAt, System.currentTimeMillis(), force)) {
            return@launch
        }
        if (!appContext.isOnline()) {
            _syncStates.update { states ->
                states + (source to ProviderSyncState(
                    source = source,
                    status = SyncStatus.ERROR,
                    lastSyncAt = lastSyncAt,
                    errorCode = "offline",
                ))
            }
            if (manual) showMessageRes(R.string.sync_error_offline)
            return@launch
        }
        _syncStates.update { states ->
            states + (source to ProviderSyncState(
                source = source,
                status = SyncStatus.SYNCING,
                lastSyncAt = lastSyncAt,
                playlistCount = states[source]?.playlistCount ?: 0,
                songCount = states[source]?.songCount ?: 0,
            ))
        }
        try {
            val outcome = syncEngine.sync(source)
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                secureStore.put(syncPersistKey(source), now.toString())
            }
            _syncStates.update { states ->
                states + (source to ProviderSyncState(
                    source = source,
                    status = SyncStatus.SUCCESS,
                    lastSyncAt = now,
                    playlistCount = outcome.playlists,
                    songCount = outcome.songs,
                    failedPlaylists = outcome.failedPlaylists,
                ))
            }
            if (manual) {
                showMessageRes(
                    R.string.msg_sync_done,
                    service.displayName, outcome.playlists, outcome.songs,
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            _syncStates.update { states ->
                states + (source to ProviderSyncState(
                    source = source,
                    status = SyncStatus.IDLE,
                    lastSyncAt = lastSyncAt,
                ))
            }
            throw e
        } catch (e: Exception) {
            val code = syncErrorCode(e)
            val unavailable = e is com.app.euristic.data.SyncUnavailableException
            _syncStates.update { states ->
                states + (source to ProviderSyncState(
                    source = source,
                    status = if (unavailable) SyncStatus.UNAVAILABLE else SyncStatus.ERROR,
                    lastSyncAt = lastSyncAt,
                    errorCode = code,
                ))
            }
            if (manual) showMessageRes(syncErrorMessageRes(code))
            }
        }
    }

    /**
     * Debug-only KVM fixture (euristic://fixture/playlist-badges): the
     * sync card must show a connected, already-synced state next to the
     * seeded provider playlists. No-op in release.
     */
    fun seedSyncFixture() {
        if (!BuildConfig.DEBUG) return
        val now = System.currentTimeMillis()
        _connectedSources.value = setOf(
            ImportSource.YOUTUBE, ImportSource.APPLE,
        )
        _syncStates.value = _syncStates.value + mapOf(
            ImportSource.YOUTUBE to ProviderSyncState(
                ImportSource.YOUTUBE, SyncStatus.SUCCESS, now,
                playlistCount = 1, songCount = 1,
            ),
            ImportSource.APPLE to ProviderSyncState(
                ImportSource.APPLE, SyncStatus.UNAVAILABLE, 0L,
                errorCode = "apple_needs_developer_token",
            ),
        )
    }

    override fun onCleared() {
        player.release()
        equalizer.release()
        super.onCleared()
    }
}
