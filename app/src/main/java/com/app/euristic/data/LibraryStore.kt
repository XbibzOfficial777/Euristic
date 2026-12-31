package com.app.euristic.data

import androidx.core.content.edit

import android.content.Context
import com.app.euristic.shared.AtomicCounter
import com.app.euristic.shared.StreakState
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Euristic local library: playlists, favorites, history, downloads index,
 * per-song stats/metadata overrides and the listening streak.
 *
 * Single process-wide instance (service and UI share it via the companion
 * invoke). In-memory StateFlows are the read model; every mutation is
 * serialized under a lock and persisted to Room on IO. A legacy
 * files/library/library.json from older builds is migrated into Room on
 * first launch and then renamed to library.json.migrated.
 */
class LibraryStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "library").apply { mkdirs() }
    private val legacyFile = File(dir, "library.json")
    // Lazy: Room builder + generated impl class-loading happened in
    // AppViewModel construction on the main thread before the first
    // frame. First touch is loadFromRoom on the IO scope below (or a
    // later persist, also IO), so startup never pays for it.
    private val database: EuristicDatabase by lazy {
        EuristicDatabase.create(appContext)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val generation = AtomicCounter()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    // Pinned playlists ("Disematkan" in the playlist context menu) sort
    // first in Pustaka. The id set lives in SharedPreferences rather than
    // a Room column: pinning is a view preference, and the resulting
    // order is already persisted through the playlist position column,
    // so no schema migration is needed for it to survive restarts.
    private val pinPrefs =
        appContext.getSharedPreferences("euristic_library", Context.MODE_PRIVATE)
    // Loaded on IO in init (before the legacy/Room loads that sort by
    // it): getStringSet blocks on the SharedPreferences disk load and
    // this constructor runs on the main thread at startup.
    private val _pinnedPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    val pinnedPlaylistIds: StateFlow<Set<String>> = _pinnedPlaylistIds.asStateFlow()

    fun isPlaylistPinned(id: String): Boolean = id in _pinnedPlaylistIds.value

    /** Pin/unpin a playlist; pinned playlists move to the top of Pustaka. */
    fun togglePlaylistPin(id: String): Boolean {
        val pinned = synchronized(lock) {
            if (_playlists.value.none { it.id == id }) return false
            val next = if (id in _pinnedPlaylistIds.value) {
                _pinnedPlaylistIds.value - id
            } else {
                _pinnedPlaylistIds.value + id
            }
            _pinnedPlaylistIds.value = next
            _playlists.value = sortPinnedFirst(_playlists.value, next)
            id in next
        }
        pinPrefs.edit {
            putStringSet(KEY_PINNED_PLAYLISTS, _pinnedPlaylistIds.value.toSet())
        }
        save()
        return pinned
    }

    private fun pinnedOrder(playlists: List<Playlist>): List<Playlist> =
        sortPinnedFirst(playlists, _pinnedPlaylistIds.value)

    private val _favorites = MutableStateFlow<List<Song>>(emptyList())
    val favorites: StateFlow<List<Song>> = _favorites.asStateFlow()

    // Songs explicitly saved to Pustaka (song menu "Ada di ✓ Pustaka").
    // Own collection ("library" rows in the same Room table as
    // favorites/downloads), so the toggle is real and survives
    // restarts; see LibraryCollection.kt for the rules.
    private val _librarySongs = MutableStateFlow<List<Song>>(emptyList())
    val librarySongs: StateFlow<List<Song>> = _librarySongs.asStateFlow()

    /**
     * Toggle [song] in the saved-to-Pustaka collection, returning the
     * resulting saved state so the menu can message the outcome.
     */
    fun toggleLibrarySong(song: Song): Boolean {
        val result = synchronized(lock) {
            toggleLibrarySongs(_librarySongs.value, song).also { toggle ->
                _librarySongs.value = toggle.songs
                if (toggle.saved) {
                    markAddedLocked(song.id, System.currentTimeMillis())
                }
            }
        }
        save()
        return result.saved
    }

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _downloads = MutableStateFlow<List<Song>>(emptyList())
    val downloads: StateFlow<List<Song>> = _downloads.asStateFlow()

    private val _streak = MutableStateFlow(StreakState())
    val streak: StateFlow<StreakState> = _streak.asStateFlow()

    // Followed artists (new-release notifications). Persisted in their
    // own Room table, written directly per mutation -- NOT through the
    // snapshot persist, so a library snapshot can never wipe follows
    // and the background release check can update one row at a time.
    private val _followedArtists = MutableStateFlow<List<FollowedArtist>>(emptyList())
    val followedArtists: StateFlow<List<FollowedArtist>> = _followedArtists.asStateFlow()

    // Unfollows that raced the initial Room load: the load must not
    // resurrect an artist deleted before it read the table.
    private val unfollowedIds = mutableSetOf<String>()

    fun isFollowingArtist(browseId: String): Boolean =
        _followedArtists.value.any { it.browseId == browseId }

    /**
     * Follow [artist] (baseline already captured by the caller from the
     * loaded artist page). Re-following an already-followed artist only
     * refreshes name/artwork and keeps the original baseline, so it can
     * never re-notify or swallow a release. Returns true when this is a
     * genuinely new follow.
     */
    fun followArtist(artist: FollowedArtist): Boolean {
        val isNew = synchronized(lock) {
            unfollowedIds.remove(artist.browseId)
            val existing = _followedArtists.value.firstOrNull { it.browseId == artist.browseId }
            if (existing != null) {
                _followedArtists.value = _followedArtists.value.map {
                    if (it.browseId == artist.browseId) {
                        it.copy(
                            name = artist.name.ifBlank { it.name },
                            artworkUrl = artist.artworkUrl.ifBlank { it.artworkUrl },
                        )
                    } else {
                        it
                    }
                }
                false
            } else {
                _followedArtists.value = _followedArtists.value + artist
                true
            }
        }
        val stored = _followedArtists.value.first { it.browseId == artist.browseId }
        scope.launch {
            val _ = runCatching {
                database.followedArtistDao().upsert(FollowedArtistEntity.from(stored))
            }
        }
        return isNew
    }

    /** Unfollow; returns true when the artist was followed. */
    fun unfollowArtist(browseId: String): Boolean {
        val wasFollowing = synchronized(lock) {
            unfollowedIds += browseId
            val before = _followedArtists.value.size
            _followedArtists.value =
                _followedArtists.value.filterNot { it.browseId == browseId }
            _followedArtists.value.size != before
        }
        scope.launch {
            val _ = runCatching { database.followedArtistDao().delete(browseId) }
        }
        return wasFollowing
    }

    /** Followed artists straight from Room (background check entry). */
    suspend fun followedArtistsFromDb(): List<FollowedArtist> =
        database.followedArtistDao().all().map { it.toFollowedArtist() }

    /**
     * Persist one followed-artist row and mirror it into the flow, so
     * a background check updating baselines/names is visible to the UI
     * in the same process without a reload.
     */
    suspend fun saveFollowedArtist(artist: FollowedArtist) {
        database.followedArtistDao().upsert(FollowedArtistEntity.from(artist))
        synchronized(lock) {
            if (artist.browseId in unfollowedIds) return
            _followedArtists.value =
                if (_followedArtists.value.any { it.browseId == artist.browseId }) {
                    _followedArtists.value.map {
                        if (it.browseId == artist.browseId) artist else it
                    }
                } else {
                    _followedArtists.value + artist
                }
        }
    }

    private val statsById = mutableMapOf<String, SongStats>()
    private val statsCache: Cache<String, SongStats> = CacheBuilder.newBuilder()
        .maximumSize(512)
        .expireAfterAccess(java.time.Duration.ofMinutes(10))
        .build()

    init {
        // Legacy JSON read+parse is disk IO: it ran synchronously in
        // AppViewModel construction on the main thread at startup.
        // Sequential on the IO scope, before the Room load that may
        // migrate it; the generation guard inside loadLegacyJson keeps
        // a racing early mutation from being overwritten.
        val startGeneration = generation.get()
        scope.launch {
            _pinnedPlaylistIds.value =
                pinPrefs.getStringSet(KEY_PINNED_PLAYLISTS, emptySet())?.toSet().orEmpty()
            loadLegacyJson(startGeneration)
            loadFromRoom(startGeneration)
        }
    }

    // ---- loading / migration ----

    private fun loadLegacyJson(startGeneration: Long) {
        val _ = runCatching {
            if (!legacyFile.exists()) return
            val text = FileSystem.SYSTEM.read(legacyFile.toOkioPath()) { readUtf8() }
            val root = JSONObject(text)
            synchronized(lock) {
                if (generation.get() != startGeneration) return@runCatching
                _playlists.value = pinnedOrder(root.optJSONArray("playlists").toPlaylists())
                _favorites.value = root.optJSONArray("favorites").toSongs()
                _librarySongs.value = root.optJSONArray("library").toSongs()
                _downloads.value = root.optJSONArray("downloads").toSongs()
                val hist = root.optJSONArray("history") ?: JSONArray()
                _history.value = (0 until hist.length())
                    .mapNotNull { hist.optJSONObject(it)?.let(HistoryEntry::fromJson) }
                root.optJSONArray("stats").toStats().forEach { statsById[it.songId] = it }
                root.optJSONObject("streak")?.let { _streak.value = streakFromJson(it) }
            }
        }
    }

    private suspend fun loadFromRoom(startGeneration: Long) {
        val _ = runCatching {
            // Followed artists load independently of the library
            // snapshot: a user who only follows artists (no songs or
            // playlists yet) must still get them back, and a follow
            // that raced this load wins over the stored row.
            val loadedFollowed = database.followedArtistDao().all()
                .map { it.toFollowedArtist() }
            synchronized(lock) {
                val inMemory = _followedArtists.value.associateBy { it.browseId }
                _followedArtists.value = loadedFollowed
                    .filter { it.browseId !in unfollowedIds }
                    .map { inMemory[it.browseId] ?: it } +
                    _followedArtists.value.filter { artist ->
                        loadedFollowed.none { it.browseId == artist.browseId }
                    }
            }
            val dao = database.libraryDao()
            if (dao.songCount() == 0 && dao.allPlaylists().isEmpty()) {
                // First Room launch: migrate whatever legacy JSON gave us.
                persistSnapshot(snapshot())
                if (legacyFile.exists()) {
                    legacyFile.renameTo(File(dir, "library.json.migrated"))
                }
                return
            }
            val songs = dao.allSongs().associate { it.id to it.toSong() }
            val playlistSongs = dao.allPlaylistSongs().groupBy { it.playlistId }
            val loadedPlaylists = dao.allPlaylists().map { entity ->
                Playlist(
                    id = entity.id,
                    name = entity.name,
                    createdAt = entity.createdAt,
                    origin = entity.origin,
                    sourcePlaylistId = entity.sourcePlaylistId,
                    lastSyncedAt = entity.lastSyncedAt,
                    // DAO orders by playlistId, position; groupBy keeps it.
                    songs = playlistSongs[entity.id].orEmpty()
                        .mapNotNull { songs[it.songId] },
                )
            }
            // DAO orders by position already; no re-sort allocation here.
            fun collectionSongs(rows: List<SongCollectionEntity>): List<Song> =
                rows.mapNotNull { songs[it.songId] }
            val loadedFavorites = collectionSongs(dao.collection("favorites"))
            val loadedLibrary = collectionSongs(dao.collection("library"))
            val loadedDownloads = collectionSongs(dao.collection("downloads"))
            val loadedHistory = dao.allHistory().mapNotNull { entity ->
                songs[entity.songId]?.let { HistoryEntry(it, entity.playedAt, entity.playCount) }
            }
            val loadedStats = dao.allStats().map { it.toStats() }
            val loadedStreak = dao.streak()?.let { entity ->
                runCatching {
                    ProtoBackup.streakFromProto(
                        com.app.euristic.data.proto.StreakProto.parseFrom(entity.proto),
                    )
                }.getOrNull()
            }
            synchronized(lock) {
                if (generation.get() == startGeneration) {
                    _playlists.value = pinnedOrder(loadedPlaylists)
                    _favorites.value = loadedFavorites
                    _librarySongs.value = loadedLibrary
                    _downloads.value = loadedDownloads
                    _history.value = loadedHistory
                    statsById.clear()
                    loadedStats.forEach { statsById[it.songId] = it }
                    statsCache.invalidateAll()
                    if (loadedStreak != null) _streak.value = loadedStreak
                }
            }
            if (generation.get() != startGeneration) {
                // Mutations raced the load; memory wins, persist it back.
                persistSnapshot(snapshot())
            }
        }
    }

    // ---- persistence ----

    private data class Snapshot(
        val playlists: List<Playlist>,
        val favorites: List<Song>,
        val librarySongs: List<Song>,
        val downloads: List<Song>,
        val history: List<HistoryEntry>,
        val stats: List<SongStats>,
        val streak: StreakState,
    )

    private fun snapshot(): Snapshot = synchronized(lock) {
        Snapshot(
            playlists = _playlists.value,
            favorites = _favorites.value,
            librarySongs = _librarySongs.value,
            downloads = _downloads.value,
            history = _history.value,
            stats = statsById.values.toList(),
            streak = _streak.value,
        )
    }

    /** Queue an IO persist of the latest snapshot; stale generations skip. */
    private fun save() {
        val gen = generation.increment()
        val snap = snapshot()
        scope.launch {
            if (gen == generation.get()) {
                val _ = runCatching { persistSnapshot(snap) }
            }
        }
    }

    private suspend fun persistSnapshot(snap: Snapshot) = withContext(Dispatchers.IO) {
        val dao = database.libraryDao()
        // One pass, no flatMap/concat/distinctBy intermediate lists: this
        // runs on every mutation (recordPlay included).
        val songsById = LinkedHashMap<String, Song>()
        snap.playlists.forEach { playlist ->
            playlist.songs.forEach { songsById.putIfAbsent(it.id, it) }
        }
        snap.favorites.forEach { songsById.putIfAbsent(it.id, it) }
        snap.librarySongs.forEach { songsById.putIfAbsent(it.id, it) }
        snap.downloads.forEach { songsById.putIfAbsent(it.id, it) }
        snap.history.forEach { songsById.putIfAbsent(it.song.id, it.song) }
        dao.upsertSongs(songsById.values.map { SongEntity.from(it) })
        dao.clearPlaylists()
        dao.clearPlaylistSongs()
        dao.upsertPlaylists(
            snap.playlists.mapIndexed { index, playlist ->
                PlaylistEntity(
                    id = playlist.id,
                    name = playlist.name,
                    createdAt = playlist.createdAt,
                    origin = playlist.origin,
                    position = index,
                    sourcePlaylistId = playlist.sourcePlaylistId,
                    lastSyncedAt = playlist.lastSyncedAt,
                )
            },
        )
        val playlistSongRows = ArrayList<PlaylistSongEntity>(
            snap.playlists.sumOf { it.songs.size },
        )
        snap.playlists.forEach { playlist ->
            playlist.songs.forEachIndexed { index, song ->
                playlistSongRows += PlaylistSongEntity(playlist.id, song.id, index)
            }
        }
        dao.upsertPlaylistSongs(playlistSongRows)
        dao.clearCollection("favorites")
        dao.upsertCollection(
            snap.favorites.mapIndexed { index, song ->
                SongCollectionEntity("favorites", song.id, index)
            },
        )
        dao.clearCollection("library")
        dao.upsertCollection(
            snap.librarySongs.mapIndexed { index, song ->
                SongCollectionEntity("library", song.id, index)
            },
        )
        dao.clearCollection("downloads")
        dao.upsertCollection(
            snap.downloads.mapIndexed { index, song ->
                SongCollectionEntity("downloads", song.id, index)
            },
        )
        dao.clearHistory()
        dao.upsertHistory(
            snap.history.mapIndexed { index, entry ->
                HistoryEntity(entry.song.id, entry.playedAt, entry.playCount, index)
            },
        )
        if (snap.stats.isNotEmpty()) {
            dao.upsertStats(snap.stats.map { SongStatsEntity.from(it) })
        }
        dao.upsertStreak(
            StreakEntity(proto = ProtoBackup.streakToProto(snap.streak).toByteArray()),
        )
    }

    // ---- stats helpers (call under lock) ----

    private fun statsLocked(songId: String): SongStats =
        statsById.getOrPut(songId) { SongStats(songId) }

    private fun putStatsLocked(stats: SongStats) {
        statsById[stats.songId] = stats
        statsCache.put(stats.songId, stats)
    }

    private fun markAddedLocked(songId: String, now: Long) {
        val stats = statsLocked(songId)
        if (stats.addedToLibraryAt == 0L) {
            putStatsLocked(stats.copy(addedToLibraryAt = now))
        }
    }

    /** Personal stats for [songId], or null if nothing recorded yet. */
    fun songStats(songId: String): SongStats? {
        statsCache.getIfPresent(songId)?.let { return it }
        val stats = synchronized(lock) { statsById[songId] }
        if (stats != null) statsCache.put(songId, stats)
        return stats
    }

    fun setLikedAt(songId: String, likedAtMs: Long) {
        synchronized(lock) {
            putStatsLocked(statsLocked(songId).copy(likedAt = likedAtMs))
        }
        save()
    }

    /**
     * Edit local metadata overrides. Null keeps the current override, empty
     * string clears it back to the source metadata.
     */
    fun updateLocalMetadata(
        songId: String,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        artworkUrl: String? = null,
    ) {
        synchronized(lock) {
            val stats = statsLocked(songId)
            putStatsLocked(
                stats.copy(
                    overrideTitle = title ?: stats.overrideTitle,
                    overrideArtist = artist ?: stats.overrideArtist,
                    overrideAlbum = album ?: stats.overrideAlbum,
                    overrideArtworkUrl = artworkUrl ?: stats.overrideArtworkUrl,
                ),
            )
        }
        save()
    }

    /** Record source-provided description/views (never fabricated). */
    fun updateSongInfo(song: Song) {
        if (song.description.isBlank() && song.views <= 0) return
        synchronized(lock) {
            val stats = statsLocked(song.id)
            putStatsLocked(
                stats.copy(
                    description = song.description.ifBlank { stats.description },
                    views = if (song.views > 0) song.views else stats.views,
                ),
            )
        }
        save()
    }

    fun currentStreak(todayEpochDay: Long = LocalDate.now().toEpochDay()): Int =
        _streak.value.currentStreak(todayEpochDay)

    // ---- playlists / favorites / history / downloads ----

    fun createPlaylist(
        name: String,
        songs: List<Song> = emptyList(),
        origin: String = "",
        sourcePlaylistId: String = "",
        lastSyncedAt: Long = 0L,
    ): Playlist {
        // An identified import always upserts, even via this entry point,
        // so no caller can accidentally duplicate a re-import.
        if (sourcePlaylistId.isNotBlank() && playlistOriginSource(origin) != null) {
            return upsertImportedPlaylist(name, songs, origin, sourcePlaylistId).playlist
        }
        val playlist = Playlist(
            id = newPlaylistId(),
            name = name.ifBlank { "Playlist" },
            songs = songs.distinctBy { it.id },
            origin = origin,
            sourcePlaylistId = sourcePlaylistId.trim(),
            lastSyncedAt = lastSyncedAt,
        )
        synchronized(lock) {
            // New playlists land below the pinned block, not above it.
            _playlists.value = pinnedOrder(listOf(playlist) + _playlists.value)
            val now = System.currentTimeMillis()
            playlist.songs.forEach { markAddedLocked(it.id, now) }
        }
        save()
        return playlist
    }

    private fun newPlaylistId(): String =
        "pl_${System.currentTimeMillis()}_${(1000..9999).random()}"

    /**
     * Save an imported playlist, updating the existing row in place when
     * the same (source, sourcePlaylistId) was imported before instead of
     * creating a duplicate. The whole read-modify-write runs under [lock]
     * so concurrent imports of the same playlist cannot both insert.
     */
    fun upsertImportedPlaylist(
        name: String,
        songs: List<Song>,
        origin: String,
        sourcePlaylistId: String,
        now: Long = System.currentTimeMillis(),
    ): ImportUpsertResult {
        val result = synchronized(lock) {
            upsertImportedPlaylist(
                existing = _playlists.value,
                name = name,
                songs = songs,
                origin = origin,
                sourcePlaylistId = sourcePlaylistId,
                now = now,
                createId = ::newPlaylistId,
            ).also { upsert ->
                _playlists.value = pinnedOrder(upsert.playlists)
                upsert.playlist.songs.forEach { markAddedLocked(it.id, now) }
            }
        }
        save()
        return result
    }

    /**
     * Debug-only KVM fixture: one imported playlist per provider (badge +
     * sourcePlaylistId + lastSyncedAt set) plus one local playlist without
     * a badge, so the Pustaka/detail badge states are screenshot-able.
     * Idempotent (imports upsert by fixture id; the local row is matched
     * by name) and a no-op in release builds. Names say "fixture" so the
     * rows can never be mistaken for real imports.
     */
    fun seedImportedPlaylistFixtures() {
        if (!com.app.euristic.BuildConfig.DEBUG) return
        importedPlaylistFixtures().forEach { fixture ->
            if (playlistOriginSource(fixture.origin) != null) {
                upsertImportedPlaylist(
                    name = fixture.name,
                    songs = fixture.songs,
                    origin = fixture.origin,
                    sourcePlaylistId = fixture.sourcePlaylistId,
                )
            } else {
                val exists = synchronized(lock) {
                    _playlists.value.any { it.name == fixture.name && it.origin.isBlank() }
                }
                if (!exists) createPlaylist(name = fixture.name, songs = fixture.songs)
            }
        }
    }

    fun deletePlaylist(id: String) {
        val changed = synchronized(lock) {
            val current = _playlists.value
            if (current.none { it.id == id }) {
                false
            } else {
                _playlists.value = current.filterNot { it.id == id }
                if (id in _pinnedPlaylistIds.value) {
                    _pinnedPlaylistIds.value = _pinnedPlaylistIds.value - id
                    pinPrefs.edit {
                        putStringSet(KEY_PINNED_PLAYLISTS, _pinnedPlaylistIds.value.toSet())
                    }
                }
                true
            }
        }
        if (changed) save()
    }

    fun renamePlaylist(id: String, name: String) {
        val changed = synchronized(lock) {
            val current = _playlists.value
            val index = current.indexOfFirst { it.id == id }
            if (index < 0 || current[index].name == name) {
                false
            } else {
                // Rename keeps origin/sourcePlaylistId: badge survives.
                _playlists.value = current.toMutableList()
                    .also { it[index] = current[index].copy(name = name) }
                true
            }
        }
        if (changed) save()
    }

    fun addToPlaylist(playlistId: String, song: Song) {
        val changed = synchronized(lock) {
            val current = _playlists.value
            val index = current.indexOfFirst { it.id == playlistId }
            if (index < 0 || current[index].songs.any { it.id == song.id }) {
                false
            } else {
                _playlists.value = current.toMutableList().also {
                    it[index] = current[index].copy(songs = current[index].songs + song)
                }
                markAddedLocked(song.id, System.currentTimeMillis())
                true
            }
        }
        if (changed) save()
    }

    fun removeFromPlaylist(playlistId: String, songId: String) {
        val changed = synchronized(lock) {
            val current = _playlists.value
            val index = current.indexOfFirst { it.id == playlistId }
            if (index < 0 || current[index].songs.none { it.id == songId }) {
                false
            } else {
                _playlists.value = current.toMutableList().also {
                    it[index] = current[index].copy(
                        songs = current[index].songs.filterNot { song -> song.id == songId },
                    )
                }
                true
            }
        }
        if (changed) save()
    }

    fun isFavorite(songId: String): Boolean = _favorites.value.any { it.id == songId }

    // Last accepted like/unlike per song, for the rapid-tap gate. Only
    // touched under [lock]; entries are tiny and bounded by songs the
    // user actually toggles in this process.
    private val lastFavoriteToggleMs = HashMap<String, Long>()

    /**
     * Toggle favorite, returning the resulting liked state. A repeat
     * toggle of the same song inside [LIKE_TOGGLE_GATE_MS] is ignored
     * (returns the current state unchanged) so a fast double-tap on any
     * surface -- Now Playing, mini-player, queue, lockscreen -- cannot
     * like and instantly unlike. Callers compare the result with the
     * state they showed to know whether the tap was accepted (haptic /
     * burst only fire then; the heart animation itself is driven by the
     * favorites flow, so a rejected tap animates nothing).
     */
    fun toggleFavorite(song: Song): Boolean {
        val now = System.currentTimeMillis()
        var accepted = false
        val exists = synchronized(lock) {
            if (!likeToggleAccepted(lastFavoriteToggleMs[song.id] ?: 0L, now)) {
                return isFavorite(song.id)
            }
            accepted = true
            lastFavoriteToggleMs[song.id] = now
            val found = isFavorite(song.id)
            _favorites.value = if (found) {
                _favorites.value.filterNot { it.id == song.id }
            } else {
                listOf(song) + _favorites.value
            }
            val stats = statsLocked(song.id)
            putStatsLocked(
                stats.copy(
                    likedAt = if (found) 0L else now,
                    addedToLibraryAt = if (stats.addedToLibraryAt == 0L) now else stats.addedToLibraryAt,
                ),
            )
            found
        }
        if (accepted) save()
        return !exists
    }

    /**
     * Merge account liked songs into Favorit (auto-sync). Existing order
     * is kept, only genuinely new songs are appended and counted, and
     * nothing is ever removed — unliking on the provider does not delete
     * a local favorite. Returns how many songs were added.
     */
    fun addFavorites(songs: List<Song>): Int {
        if (songs.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val added = synchronized(lock) {
            val merged = mergeFavorites(_favorites.value, songs)
            val count = merged.size - _favorites.value.size
            if (count > 0) {
                _favorites.value = merged
                merged.takeLast(count).forEach { song ->
                    val stats = statsLocked(song.id)
                    putStatsLocked(
                        stats.copy(
                            likedAt = if (stats.likedAt == 0L) now else stats.likedAt,
                            addedToLibraryAt = if (stats.addedToLibraryAt == 0L) {
                                now
                            } else {
                                stats.addedToLibraryAt
                            },
                        ),
                    )
                }
            }
            count
        }
        if (added > 0) save()
        return added
    }

    fun recordPlay(song: Song) {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val existing = _history.value.firstOrNull { it.song.id == song.id }
            val entry = HistoryEntry(song, now, (existing?.playCount ?: 0) + 1)
            _history.value = (listOf(entry) + _history.value.filterNot { it.song.id == song.id }).take(500)
            val stats = statsLocked(song.id)
            putStatsLocked(
                stats.copy(
                    playCount = stats.playCount + 1,
                    lastPlayedAt = now,
                    description = song.description.ifBlank { stats.description },
                    views = if (song.views > 0) song.views else stats.views,
                ),
            )
            _streak.value = _streak.value.recordListen(LocalDate.now().toEpochDay())
        }
        save()
    }

    fun addDownload(song: Song) {
        synchronized(lock) {
            _downloads.value = listOf(song) + _downloads.value.filterNot { it.id == song.id }
            markAddedLocked(song.id, System.currentTimeMillis())
        }
        save()
    }

    fun removeDownload(songId: String) = removeDownloads(setOf(songId))

    /** Batch variant: one state update + one save for a whole playlist. */
    fun removeDownloads(songIds: Set<String>) {
        if (songIds.isEmpty()) return
        val changed = synchronized(lock) {
            val next = _downloads.value.filterNot { it.id in songIds }
            if (next.size == _downloads.value.size) {
                false
            } else {
                _downloads.value = next
                true
            }
        }
        if (changed) save()
    }

    fun clearHistory() {
        val changed = synchronized(lock) {
            if (_history.value.isEmpty()) {
                false
            } else {
                _history.value = emptyList()
                true
            }
        }
        if (changed) save()
    }

    // ---- backup / restore ----

    /**
     * JSON backup v3: library + [settings] (audit #6 — v2 carried no
     * settings, so a restore lost every preference). Settings are passed
     * in by the caller because they live in SettingsStore, not here.
     */
    fun exportJson(settings: EuristicSettings? = null): String =
        backupRoot(settings, System.currentTimeMillis()).toString(2)

    private fun backupRoot(settings: EuristicSettings?, exportedAt: Long): JSONObject {
        val snap = snapshot()
        val root = JSONObject()
            .put("app", "Euristic").put("version", 3).put("exportedAt", exportedAt)
            .put("playlists", JSONArray().also { a -> snap.playlists.forEach { a.put(it.toJson()) } })
            .put("favorites", JSONArray().also { a -> snap.favorites.forEach { a.put(it.toJson()) } })
            .put("library", JSONArray().also { a -> snap.librarySongs.forEach { a.put(it.toJson()) } })
            .put("downloads", JSONArray().also { a -> snap.downloads.forEach { a.put(it.toJson()) } })
            .put("history", JSONArray().also { a -> snap.history.forEach { a.put(it.toJson()) } })
            .put("stats", JSONArray().also { a -> snap.stats.forEach { a.put(it.toJson()) } })
            .put("streak", streakToJson(snap.streak))
        if (settings != null) root.put("settings", SettingsBackup.toJson(settings))
        return root
    }

    /**
     * `.euristic` backup file: the v3 payload as compact JSON inside a
     * max-compression ZIP with a manifest + SHA-256 (see [BackupArchive]).
     * This is what the Data settings export writes now.
     */
    fun exportArchive(settings: EuristicSettings? = null): ByteArray {
        val exportedAt = System.currentTimeMillis()
        return BackupArchive.encode(backupRoot(settings, exportedAt).toString(), exportedAt)
    }

    /**
     * Restore a backup file of either format: a `.euristic` archive or a
     * legacy plain-JSON export from an older build. Validation (archive
     * structure, hash, payload shape) happens in [BackupArchive.decode]
     * before anything is merged.
     */
    fun importBackup(bytes: ByteArray, currentSettings: EuristicSettings): BackupImport {
        val decoded = BackupArchive.decode(bytes) ?: return BackupImport(ok = false)
        return importJson(decoded.jsonText, currentSettings)
    }

    /** Result of [importJson]: [settings] is null for pre-v3 backups. */
    data class BackupImport(val ok: Boolean, val settings: EuristicSettings? = null)

    /**
     * Restore a JSON backup. [currentSettings] is the merge base for the
     * settings section (keys absent from the file keep their current
     * value); the merged settings are returned for the caller to persist
     * via SettingsStore. Old v2 files without settings still restore.
     */
    fun importJson(text: String, currentSettings: EuristicSettings): BackupImport =
        runCatching {
            val root = JSONObject(text)
            // Reject wrong/future/malformed payloads instead of merging
            // nothing and still reporting success.
            require(BackupArchive.validatePayload(root)) { "invalid backup payload" }
            val hist = root.optJSONArray("history") ?: JSONArray()
            applyBackup(
                playlists = root.optJSONArray("playlists").toPlaylists(),
                favorites = root.optJSONArray("favorites").toSongs(),
                // Absent in pre-library-collection backups: merge of
                // nothing, existing saved songs are kept.
                librarySongs = root.optJSONArray("library").toSongs(),
                downloads = root.optJSONArray("downloads").toSongs(),
                history = (0 until hist.length())
                    .mapNotNull { hist.optJSONObject(it)?.let(HistoryEntry::fromJson) },
                stats = root.optJSONArray("stats").toStats(),
                streak = root.optJSONObject("streak")?.let(::streakFromJson),
            )
            BackupImport(
                ok = true,
                settings = root.optJSONObject("settings")
                    ?.let { SettingsBackup.fromJson(it, currentSettings) },
            )
        }.getOrDefault(BackupImport(ok = false))

    /** Binary Protocol Buffers backup (see euristic.proto). */
    fun exportProtoBytes(): ByteArray {
        val snap = snapshot()
        return ProtoBackup.backupToBytes(
            ProtoBackup.backupToProto(
                snap.playlists, snap.favorites, snap.downloads, snap.history,
                snap.stats, snap.streak, System.currentTimeMillis(),
            ),
        )
    }

    fun importProtoBytes(bytes: ByteArray): Boolean {
        val backup = ProtoBackup.backupFromBytes(bytes) ?: return false
        applyBackup(
            playlists = backup.playlistsList.map { proto ->
                Playlist(
                    id = proto.id,
                    name = proto.name,
                    createdAt = proto.createdAt,
                    origin = proto.origin,
                    songs = proto.songsList.map { ProtoBackup.songFromProto(it) },
                )
            },
            favorites = backup.favoritesList.map { ProtoBackup.songFromProto(it) },
            downloads = backup.downloadsList.map { ProtoBackup.songFromProto(it) },
            history = backup.historyList.map { proto ->
                HistoryEntry(ProtoBackup.songFromProto(proto.song), proto.playedAt, proto.playCount)
            },
            stats = backup.statsList.map { ProtoBackup.statsFromProto(it) },
            streak = if (backup.hasStreak()) ProtoBackup.streakFromProto(backup.streak) else null,
        )
        return true
    }

    /** Write the proto backup to a file via Okio. */
    fun exportProtoToFile(file: File) {
        val snap = snapshot()
        ProtoBackup.writeBackup(
            FileSystem.SYSTEM,
            file.toOkioPath(),
            ProtoBackup.backupToProto(
                snap.playlists, snap.favorites, snap.downloads, snap.history,
                snap.stats, snap.streak, System.currentTimeMillis(),
            ),
        )
    }

    /** Typed kotlinx.serialization JSON backup. */
    fun exportSerializationJson(): String {
        val snap = snapshot()
        return SerializationBackup.encodeJson(
            LibraryBackupJson(
                exportedAt = System.currentTimeMillis(),
                playlists = snap.playlists,
                favorites = snap.favorites,
                downloads = snap.downloads,
                history = snap.history,
                stats = snap.stats,
                streak = snap.streak,
            ),
        )
    }

    fun importSerializationJson(text: String): Boolean {
        val backup = SerializationBackup.decodeJson(text) ?: return false
        applyBackup(
            backup.playlists, backup.favorites, backup.downloads,
            backup.history, backup.stats, backup.streak,
        )
        return true
    }

    private fun applyBackup(
        playlists: List<Playlist>,
        favorites: List<Song>,
        downloads: List<Song>,
        history: List<HistoryEntry>,
        stats: List<SongStats>,
        streak: StreakState?,
        // Proto/serialization backups have no library field yet; the
        // default keeps the merge from wiping saved songs.
        librarySongs: List<Song> = emptyList(),
    ) {
        synchronized(lock) {
            // Identified imports merge by (source, sourcePlaylistId) so a
            // restore cannot duplicate a playlist already imported here;
            // everything else keeps the id-based merge.
            var merged = _playlists.value
            playlists.forEach { incoming ->
                merged = if (
                    incoming.sourcePlaylistId.isNotBlank() &&
                    playlistOriginSource(incoming.origin) != null &&
                    merged.none { it.id == incoming.id }
                ) {
                    upsertImportedPlaylist(
                        existing = merged,
                        name = incoming.name,
                        songs = incoming.songs,
                        origin = incoming.origin,
                        sourcePlaylistId = incoming.sourcePlaylistId,
                        now = incoming.lastSyncedAt.takeIf { it > 0 }
                            ?: System.currentTimeMillis(),
                        createId = { incoming.id },
                    ).let { result ->
                        if (result.updated) {
                            result.playlists
                        } else {
                            // Keep the backup's original creation time.
                            result.playlists.map {
                                if (it.id == incoming.id) {
                                    it.copy(createdAt = incoming.createdAt)
                                } else {
                                    it
                                }
                            }
                        }
                    }
                } else if (merged.any { it.id == incoming.id }) {
                    merged
                } else {
                    listOf(incoming) + merged
                }
            }
            _playlists.value = pinnedOrder(merged)
            _favorites.value = (favorites + _favorites.value).distinctBy { it.id }
            _librarySongs.value = mergeLibrarySongs(librarySongs, _librarySongs.value)
            _downloads.value = (downloads + _downloads.value).distinctBy { it.id }
            _history.value = (history + _history.value).distinctBy { it.song.id }.take(500)
            stats.forEach { incoming ->
                val existing = statsById[incoming.songId]
                putStatsLocked(
                    if (existing == null) {
                        incoming
                    } else {
                        existing.copy(
                            playCount = maxOf(existing.playCount, incoming.playCount),
                            lastPlayedAt = maxOf(existing.lastPlayedAt, incoming.lastPlayedAt),
                            likedAt = maxOf(existing.likedAt, incoming.likedAt),
                            addedToLibraryAt = listOf(existing.addedToLibraryAt, incoming.addedToLibraryAt)
                                .filter { it > 0 }.minOrNull() ?: 0L,
                            overrideTitle = incoming.overrideTitle.ifBlank { existing.overrideTitle },
                            overrideArtist = incoming.overrideArtist.ifBlank { existing.overrideArtist },
                            overrideAlbum = incoming.overrideAlbum.ifBlank { existing.overrideAlbum },
                            overrideArtworkUrl = incoming.overrideArtworkUrl
                                .ifBlank { existing.overrideArtworkUrl },
                            description = incoming.description.ifBlank { existing.description },
                            views = maxOf(existing.views, incoming.views),
                        )
                    },
                )
            }
            if (streak != null) {
                val current = _streak.value
                _streak.value = StreakState(
                    days = (current.days + streak.days).distinct().sorted(),
                    recoveryTokens = maxOf(current.recoveryTokens, streak.recoveryTokens),
                    recoveredDays = (current.recoveredDays + streak.recoveredDays).distinct().sorted(),
                )
            }
        }
        save()
    }

    private fun streakToJson(streak: StreakState): JSONObject = JSONObject()
        .put("days", JSONArray(streak.days))
        .put("recoveryTokens", streak.recoveryTokens)
        .put("recoveredDays", JSONArray(streak.recoveredDays))

    private fun streakFromJson(o: JSONObject): StreakState {
        fun days(key: String): List<Long> {
            val arr = o.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).map { arr.optLong(it) }
        }
        return StreakState(days("days"), o.optInt("recoveryTokens"), days("recoveredDays"))
    }

    private fun JSONArray?.toSongs(): List<Song> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it)?.let(Song::fromJson) }
    }

    private fun JSONArray?.toPlaylists(): List<Playlist> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it)?.let(Playlist::fromJson) }
    }

    private fun JSONArray?.toStats(): List<SongStats> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it)?.let(SongStats::fromJson) }
    }

    companion object {
        private const val KEY_PINNED_PLAYLISTS = "pinned_playlist_ids"

        @Volatile
        private var instance: LibraryStore? = null

        /** Process-wide singleton: service and UI share one instance. */
        operator fun invoke(context: Context): LibraryStore =
            instance ?: synchronized(this) {
                instance ?: LibraryStore(context).also { instance = it }
            }

        fun getInstance(context: Context): LibraryStore = invoke(context)
    }
}

/**
 * Stable pinned-first ordering for Pustaka: pinned playlists keep their
 * relative order at the top, everything else keeps its order below.
 * Pure so the pin behaviour is unit-testable without Android.
 */
internal fun sortPinnedFirst(
    playlists: List<Playlist>,
    pinnedIds: Set<String>,
): List<Playlist> {
    if (pinnedIds.isEmpty()) return playlists
    val (pinned, rest) = playlists.partition { it.id in pinnedIds }
    return if (pinned.isEmpty()) playlists else pinned + rest
}
