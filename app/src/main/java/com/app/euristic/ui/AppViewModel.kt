package com.app.euristic.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.app.euristic.data.BrowseSection
import com.app.euristic.data.DownloadManager
import com.app.euristic.data.EuristicSettings
import com.app.euristic.data.ImportPreview
import com.app.euristic.data.InnerTube
import com.app.euristic.data.LibraryStore
import com.app.euristic.data.LocalLibrary
import com.app.euristic.data.PlaylistImporter
import com.app.euristic.data.toOrigin
import com.app.euristic.data.SettingsStore
import com.app.euristic.data.Song
import com.app.euristic.eq.EqState
import com.app.euristic.eq.applyState
import com.app.euristic.eq.EqualizerManager
import com.app.euristic.lyrics.LyricsRepository
import com.app.euristic.lyrics.LyricsResult
import com.app.euristic.playback.PlayerController
import com.app.euristic.playback.PlayerState
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.SecureStore
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isOnline
import com.app.euristic.util.isWifi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.app.euristic.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** User-facing message resolved from string resources in the UI layer. */
data class UiMessage(@StringRes val resId: Int, val args: List<Any> = emptyList(), val raw: String? = null)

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
    private val importer = PlaylistImporter(innerTube)
    val downloads = DownloadManager(appContext, innerTube, library)

    val settings: StateFlow<EuristicSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, EuristicSettings())

    val player = PlayerController(appContext, innerTube) {
        DataSaverPolicy.maxBitrateBps(
            settings.value.dataSaver,
            appContext.isMeteredNetwork(),
            settings.value.audioQuality,
        )
    }
    val playerState: StateFlow<PlayerState> = player.state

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

    private val _localSongs = MutableStateFlow<List<Song>>(emptyList())
    val localSongs: StateFlow<List<Song>> = _localSongs.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsResult?>(null)
    val lyrics: StateFlow<LyricsResult?> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _importPreview = MutableStateFlow<ImportPreview?>(null)
    val importPreview: StateFlow<ImportPreview?> = _importPreview.asStateFlow()

    private val _importProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val importProgress: StateFlow<Pair<Int, Int>?> = _importProgress.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private val _artworkSeed = MutableStateFlow<Color?>(null)
    val artworkSeed: StateFlow<Color?> = _artworkSeed.asStateFlow()

    private var searchJob: Job? = null
    private var lyricsJob: Job? = null
    private var lastLyricsSongId: String = ""

    init {
        // EQ must attach whenever the audio session changes (process
        // death / new session), not only when the EQ screen is open.
        viewModelScope.launch {
            var attachedSession = 0
            playerState.collect { state ->
                val id = state.audioSessionId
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
            loadHome()
            loadLocal()
        }
        viewModelScope.launch {
            while (true) {
                player.tick()
                // Position only moves while playing; paused/background does
                // not need a 2 Hz wakeup (and its queue-state file writes).
                delay(if (playerState.value.isPlaying) 500 else 5_000)
            }
        }
        viewModelScope.launch {
            playerState.collect { state ->
                val song = state.current
                if (song != null && song.id != lastLyricsSongId) {
                    lastLyricsSongId = song.id
                    loadLyrics(song)
                    // Prefetch the next queue song's lyrics automatically.
                    state.queue.getOrNull(state.queueIndex + 1)?.let { next ->
                        viewModelScope.launch {
                            val _ = runCatching { lyricsRepository.fetch(next) }
                        }
                    }
                    refreshArtworkSeed(song)
                }
            }
        }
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
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            _searchLocal.value = emptyList()
            _searching.value = false
            return
        }
        _searching.value = true
        searchJob = viewModelScope.launch {
            delay(350)
            val q = query.trim().lowercase()
            _searchLocal.value = _localSongs.value.filter {
                it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
            }.take(20)
            try {
                _searchResults.value = if (appContext.isOnline()) innerTube.search(query) else emptyList()
            } catch (e: Exception) {
                _message.value = UiMessage(R.string.error_generic)
                _searchResults.value = emptyList()
            } finally {
                _searching.value = false
            }
        }
    }

    fun play(songs: List<Song>, index: Int = 0) = player.play(songs, index)
    fun playSong(song: Song) = player.play(listOf(song), 0)

    fun loadLyrics(song: Song, forceProvider: String? = null) {
        lyricsJob?.cancel()
        _lyricsLoading.value = true
        if (forceProvider == null) {
            _lyrics.value = lyricsRepository.cached(song)
        }
        lyricsJob = viewModelScope.launch {
            try {
                val result = lyricsRepository.fetch(song, forceProvider)
                if (playerState.value.current?.id == song.id) {
                    _lyrics.value = result
                }
            } catch (e: Exception) {
                _message.value = UiMessage(R.string.lyrics_none)
            } finally {
                _lyricsLoading.value = false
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
                DataSaverPolicy.maxBitrateBps(current.dataSaver, appContext.isMeteredNetwork(), current.audioQuality),
            )
            result.onSuccess { _message.value = UiMessage(R.string.msg_downloaded, listOf(song.title)) }
                .onFailure { _message.value = UiMessage(R.string.msg_download_failed) }
        }
    }

    /** Sleep timer is owned by the playback service; see PlayerController. */
    fun setSleepTimer(minutes: Int) = player.setSleepTimer(minutes)

    fun updateSettings(transform: (EuristicSettings) -> EuristicSettings) {
        viewModelScope.launch {
            settingsStore.update(transform, settings.value)
        }
    }

    fun showMessage(text: String) { _message.value = UiMessage(R.string.error_generic, raw = text) }
    fun showMessageRes(@StringRes resId: Int, vararg args: Any) {
        _message.value = UiMessage(resId, args.toList())
    }
    fun clearMessage() { _message.value = null }


    /** Extract a seed color from the current artwork for dynamic theming. */
    fun refreshArtworkSeed(song: Song?) {
        if (song == null || song.artworkUrl.isBlank()) {
            _artworkSeed.value = null
            return
        }
        viewModelScope.launch {
            val color = withContext(Dispatchers.IO) {
                runCatching {
                    val request = okhttp3.Request.Builder().url(song.artworkUrl).build()
                    com.app.euristic.util.Http.cachedClient(appContext, settings.value.imageCacheLimitMb)
                        .newCall(request).execute().use { response ->
                            val bytes = response.body?.bytes() ?: return@use null
                            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                ?: return@use null
                            // MaterialKolor ranks theme-suitable colors from the
                            // artwork (quantize + score internally); the top color
                            // is the seed, normalized again by Theme.normalizeSeed.
                            ArtworkColors.seedFromBitmapOrNull(bitmap)
                        }
                }.getOrNull()
            }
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

    override fun onCleared() {
        player.release()
        equalizer.release()
        super.onCleared()
    }
}
