package com.app.euristic.playback

import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.content.Intent
import android.media.MediaRouter
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.app.euristic.data.InnerTube
import com.app.euristic.data.LocalLibrary
import com.app.euristic.data.SettingsStore
import com.app.euristic.data.Song
import com.app.euristic.data.StreamQuality
import com.app.euristic.data.downloadFileName
import com.app.euristic.lyrics.ChorusFallback
import com.app.euristic.lyrics.LyricLine
import com.app.euristic.util.isMeteredNetwork
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PlayerState(
    val current: Song? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queue: List<Song> = emptyList(),
    val queueIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    /** Stable error code for UI mapping (never raw server text). */
    val error: String? = null,
    val resolving: Boolean = false,
    val buffering: Boolean = false,
    val streamQualityLabel: String = "",
    val streamQualityCode: String = "",
    /** Duration reported by the resolved stream, before the player knows it. */
    val streamDurationMs: Long = 0L,
    val isVideoAvailable: Boolean = false,
    val isVideoEnabled: Boolean = false,
    /** User volume level (0..1), independent of sleep/crossfade fades. */
    val volume: Float = 1f,
    val outputRouteLabel: String = "",
    /** Where the queue came from (playlist name, "search", …), for the queue header. */
    val queueSource: String = "",
    val audioSessionId: Int = 0,
    val sleepTimerEndMs: Long? = null,
    /** Estimated start offset (ms from now) per queue index; null = unknown/history. */
    val estimatedStartTimesMs: List<Long?> = emptyList(),
) {
    /** Index where the already-played history portion ends (== current index). */
    val historyPortionIndex: Int get() = queueIndex.coerceAtLeast(0)
}

/** Pure queue-order planning. Unit-tested; the controller applies the plan. */
object QueueOps {
    /** Move one element; returns the new order of indices. */
    fun movedOrder(size: Int, from: Int, to: Int): List<Int> {
        if (size <= 0 || from !in 0 until size || to !in 0 until size || from == to) {
            return (0 until size).toList()
        }
        val order = (0 until size).toMutableList()
        val item = order.removeAt(from)
        order.add(to, item)
        return order
    }

    /** Order after moving [selected] (excluding [currentIndex]) right after current. */
    fun playNextOrder(size: Int, currentIndex: Int, selected: Collection<Int>): List<Int> {
        val picked = selected.filter { it in 0 until size && it != currentIndex }.distinct().sorted()
        if (picked.isEmpty() || currentIndex !in 0 until size) return (0 until size).toList()
        val rest = (0 until size).filter { it !in picked }
        val insertAt = rest.indexOf(currentIndex) + 1
        return rest.subList(0, insertAt) + picked + rest.subList(insertAt, rest.size)
    }

    /** Order after moving [selected] (excluding [currentIndex]) to the end. */
    fun moveLaterOrder(size: Int, currentIndex: Int, selected: Collection<Int>): List<Int> {
        val picked = selected.filter { it in 0 until size && it != currentIndex }.distinct().sorted()
        if (picked.isEmpty()) return (0 until size).toList()
        val rest = (0 until size).filter { it !in picked }
        return rest + picked
    }

    /**
     * Plan a sequence of single-item moves that transforms the current order
     * into [targetOrder] (a permutation of 0 until size). Applying the moves
     * with Player.moveMediaItem never rebuilds the queue, so the current item
     * keeps playing and placeholder items stay placeholders.
     */
    fun planMoves(targetOrder: List<Int>): List<Pair<Int, Int>> {
        val current = targetOrder.indices.toMutableList()
        val moves = mutableListOf<Pair<Int, Int>>()
        for (position in targetOrder.indices) {
            val wanted = targetOrder[position]
            val at = current.indexOf(wanted)
            if (at != position) {
                moves += at to position
                val item = current.removeAt(at)
                current.add(position, item)
            }
        }
        return moves
    }

    /** Current index after removing [removed] indices (for tests/state checks). */
    fun currentIndexAfterRemoval(size: Int, currentIndex: Int, removed: Collection<Int>): Int {
        val removedSet = removed.filter { it in 0 until size }.toSet()
        if (currentIndex !in 0 until size) return -1
        if (currentIndex in removedSet) {
            // Player advances to the next surviving item, or the previous one.
            val next = (currentIndex + 1 until size).firstOrNull { it !in removedSet }
            val survivingBefore = (0 until currentIndex).count { it !in removedSet }
            return if (next != null) survivingBefore else survivingBefore - 1
        }
        return currentIndex - removedSet.count { it < currentIndex }
    }
}

/** Pure estimated-start-time logic for the queue screen. Unit-tested. */
object QueueEstimates {
    /**
     * Estimated start offset from now for each queue index. History (before
     * current) and unknown durations yield null; shuffle and repeat-one make
     * future starts unknowable, so they yield null beyond the current item.
     * Speed divides remaining time.
     */
    fun startTimesMs(
        durationsMs: List<Long>,
        currentIndex: Int,
        positionMs: Long,
        speed: Float,
        repeatMode: Int,
        shuffle: Boolean,
    ): List<Long?> {
        if (durationsMs.isEmpty() || currentIndex !in durationsMs.indices) {
            return List(durationsMs.size) { null }
        }
        val factor = if (speed > 0f) speed else 1f
        val result = MutableList<Long?>(durationsMs.size) { null }
        result[currentIndex] = 0L
        if (shuffle || repeatMode == Player.REPEAT_MODE_ONE) return result
        val currentDuration = durationsMs[currentIndex]
        if (currentDuration <= 0) return result
        var cursor = ((currentDuration - positionMs).coerceAtLeast(0) / factor).toLong()
        for (index in currentIndex + 1 until durationsMs.size) {
            result[index] = cursor
            val duration = durationsMs[index]
            if (duration <= 0) {
                // Everything after an unknown duration is unknown too.
                for (rest in index + 1 until durationsMs.size) result[rest] = null
                break
            }
            cursor += (duration / factor).toLong()
        }
        return result
    }
}

/** Pure crossfade volume policy. Unit-tested. */
object CrossfadePolicy {
    /** Volume factor while fading out over the last [crossfadeMs] of a track. */
    fun fadeOutFactor(remainingMs: Long, crossfadeMs: Long): Float {
        if (crossfadeMs <= 0) return 1f
        if (remainingMs >= crossfadeMs) return 1f
        if (remainingMs <= 0) return 0f
        return (remainingMs.toFloat() / crossfadeMs).coerceIn(0f, 1f)
    }

    fun shouldTrigger(remainingMs: Long, crossfadeMs: Long, hasNext: Boolean, repeatOne: Boolean): Boolean =
        crossfadeMs > 0 && hasNext && !repeatOne && remainingMs in 1..crossfadeMs
}

/** Listen-together room payload. Pure (de)serialization + apply decision. */
data class ListenTogetherPayload(
    val songId: String,
    val positionMs: Long,
    val timestampMs: Long,
    val playing: Boolean,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String = "",
) {
    fun toJson(): String = JSONObject()
        .put("songId", songId).put("positionMs", positionMs)
        .put("timestampMs", timestampMs).put("playing", playing)
        .put("title", title).put("artist", artist).put("album", album)
        .put("durationMs", durationMs).put("artworkUrl", artworkUrl)
        .toString()

    fun toSong(): Song = Song(
        id = songId,
        title = title.ifBlank { songId },
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
    )

    companion object {
        fun fromJson(text: String): ListenTogetherPayload? = runCatching {
            val o = JSONObject(text)
            val songId = o.optString("songId").takeIf { it.isNotBlank() } ?: return null
            ListenTogetherPayload(
                songId = songId,
                positionMs = o.optLong("positionMs").coerceAtLeast(0),
                timestampMs = o.optLong("timestampMs"),
                playing = o.optBoolean("playing"),
                title = o.optString("title"),
                artist = o.optString("artist"),
                album = o.optString("album"),
                durationMs = o.optLong("durationMs"),
                artworkUrl = o.optString("artworkUrl"),
            )
        }.getOrNull()
    }
}

object ListenTogetherPolicy {
    enum class Action { LOAD_SONG, SEEK_AND_SYNC, SYNC_PLAY_STATE, IGNORE_STALE }

    /** Position the room is at now, compensating for payload age while playing. */
    fun compensatedPositionMs(payload: ListenTogetherPayload, nowMs: Long): Long {
        val age = (nowMs - payload.timestampMs).coerceAtLeast(0)
        return if (payload.playing) payload.positionMs + age else payload.positionMs
    }

    fun decide(
        currentSongId: String?,
        currentPositionMs: Long,
        payload: ListenTogetherPayload,
        nowMs: Long,
        driftToleranceMs: Long = 1500L,
    ): Action {
        if (payload.timestampMs > 0 && nowMs - payload.timestampMs > 5 * 60_000L) {
            return Action.IGNORE_STALE
        }
        if (currentSongId != payload.songId) return Action.LOAD_SONG
        val target = compensatedPositionMs(payload, nowMs)
        return if (kotlin.math.abs(target - currentPositionMs) > driftToleranceMs) {
            Action.SEEK_AND_SYNC
        } else {
            Action.SYNC_PLAY_STATE
        }
    }
}

/**
 * Persisted queue for process-death restore. Contains song metadata only —
 * never stream URLs or secrets. Pure (de)serialization, unit-tested.
 */
data class PersistedQueue(
    val songs: List<Song> = emptyList(),
    val index: Int = -1,
    val positionMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val queueSource: String = "",
    val savedAtMs: Long = 0L,
) {
    fun toJson(): String = JSONObject()
        .put("version", 1)
        .put("songs", JSONArray().also { arr -> songs.forEach { arr.put(it.toJson()) } })
        .put("index", index)
        .put("positionMs", positionMs)
        .put("shuffle", shuffle)
        .put("repeatMode", repeatMode)
        .put("speed", speed.toDouble())
        .put("pitch", pitch.toDouble())
        .put("queueSource", queueSource)
        .put("savedAtMs", savedAtMs)
        .toString()

    companion object {
        fun fromJson(text: String): PersistedQueue? = runCatching {
            val o = JSONObject(text)
            val arr = o.optJSONArray("songs") ?: JSONArray()
            val songs = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let(Song::fromJson)
            }.filter { it.id.isNotBlank() }
            if (songs.isEmpty()) return null
            PersistedQueue(
                songs = songs,
                index = o.optInt("index", 0).coerceIn(0, songs.lastIndex),
                positionMs = o.optLong("positionMs").coerceAtLeast(0),
                shuffle = o.optBoolean("shuffle"),
                repeatMode = o.optInt("repeatMode", Player.REPEAT_MODE_OFF)
                    .takeIf { it == Player.REPEAT_MODE_OFF || it == Player.REPEAT_MODE_ONE || it == Player.REPEAT_MODE_ALL }
                    ?: Player.REPEAT_MODE_OFF,
                speed = o.optDouble("speed", 1.0).toFloat().coerceIn(0.5f, 2f),
                pitch = o.optDouble("pitch", 1.0).toFloat().coerceIn(0.5f, 2f),
                queueSource = o.optString("queueSource"),
                savedAtMs = o.optLong("savedAtMs"),
            )
        }.getOrNull()
    }
}

/** File-backed queue state shared by controller (save/restore) and service (resumption). */
object QueueStateStore {
    private fun file(context: Context): File = File(context.filesDir, "queue_state.json")

    fun save(context: Context, state: PersistedQueue) {
        val _ = runCatching {
            val target = file(context)
            val tmp = File(context.filesDir, "queue_state.json.tmp")
            tmp.writeText(state.copy(savedAtMs = System.currentTimeMillis()).toJson())
            if (!tmp.renameTo(target)) {
                target.writeText(state.toJson())
                tmp.delete()
            }
        }
    }

    fun load(context: Context): PersistedQueue? = runCatching {
        val target = file(context)
        if (!target.exists()) null else PersistedQueue.fromJson(target.readText())
    }.getOrNull()

    fun clear(context: Context) {
        val _ = runCatching { file(context).delete() }
    }
}

/** Simple playback flags file the service reads (lockscreen lyrics etc.). */
object PlaybackFlags {
    private fun file(context: Context): File = File(context.filesDir, "playback_flags.json")

    fun lyricsLockscreen(context: Context): Boolean = read(context).optBoolean("lyricsLockscreen", false)

    fun setLyricsLockscreen(context: Context, enabled: Boolean) {
        val json = read(context).put("lyricsLockscreen", enabled)
        val _ = runCatching { file(context).writeText(json.toString()) }
    }

    private fun read(context: Context): JSONObject = runCatching {
        val target = file(context)
        if (target.exists()) JSONObject(target.readText()) else JSONObject()
    }.getOrDefault(JSONObject())
}

/**
 * UI-side controller. The queue is handed to the service as placeholder items
 * (`euristic://stream/<id>` for YouTube songs); the service resolves streams
 * just-in-time, so skipping, expiry and process-death restore never depend on
 * a URL resolved earlier. Local/downloaded songs play from their file URI.
 */
class PlayerController(
    private val context: Context,
    private val innerTube: InnerTube,
    private val maxBitrateProvider: () -> Int,
) {
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var connecting = false
    private val pendingActions = mutableListOf<(MediaController) -> Unit>()
    private var playGeneration = 0L

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var queueSource: String = ""
    private var baseVolume = 1f
    private var sleepFadeFactor = 1f
    private var crossfadeFactor = 1f
    private var crossfadeSeconds = 0
    private var crossfadeJob: Job? = null
    private var crossfadedItemKey: String = ""
    private var lastSavedAtMs = 0L
    private var lastRouteCheckMs = 0L
    private var lastQualitySongId: String = ""
    private var settingsJob: Job? = null
    private var lastPersistedSpeed: Float? = null
    private var latestSettings: com.app.euristic.data.EuristicSettings? = null

    private data class RemovedSnapshot(
        val items: List<Pair<Int, Song>>,
        val wasCurrentRemoved: Boolean,
        val positionMs: Long,
        val wasPlaying: Boolean,
    )

    private var undoSnapshot: RemovedSnapshot? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh(player, structural = events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_PLAYLIST_METADATA_CHANGED,
            ))
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w("EuristicPlayback", "controller error code=${error.errorCode} " +
                "song=${_state.value.current?.id}")
            _state.value = _state.value.copy(
                error = "playback_error_${error.errorCode}",
                resolving = false,
                buffering = false,
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                _state.value = _state.value.copy(resolving = false, buffering = false, error = null)
            } else if (playbackState == Player.STATE_BUFFERING) {
                _state.value = _state.value.copy(buffering = true)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            crossfadeFactor = 1f
            crossfadedItemKey = ""
            applyEffectiveVolume()
            mediaItem?.let { item ->
                val song = SongMediaItem.toSong(item)
                refreshQuality(song)
                if (_state.value.isVideoEnabled && !song.isLocal) {
                    applyVideoForCurrent(song, userInitiated = false)
                }
            }
            controller?.let { saveQueueState(it, force = true) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            controller?.let { saveQueueState(it, force = !isPlaying) }
            if (isPlaying) _state.value.current?.let(::refreshQuality)
        }
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (this@PlayerController.controller === controller) {
                this@PlayerController.controller = null
                connecting = false
                _state.value = _state.value.copy(isPlaying = false, buffering = false)
            }
        }

        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            val sessionId = extras.getInt("audioSessionId", 0)
            if (sessionId != 0 && sessionId != _state.value.audioSessionId) {
                _state.value = _state.value.copy(audioSessionId = sessionId)
            }
            val sleepEnd = extras.getLong("sleepTimerEndMs", 0L)
            _state.value = _state.value.copy(
                sleepTimerEndMs = sleepEnd.takeIf { it > System.currentTimeMillis() },
            )
        }
    }

    // Service class is marked @UnstableApi for its internal Media3 use;
    // referencing it by class literal here is safe.
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        if (!scope.isActive()) scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        observeSettings()
        val token = SessionToken(context, ComponentName(context, EuristicPlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(controllerListener)
            .buildAsync()
        future.addListener({
            connecting = false
            runCatching {
                val connected = future.get()
                controller = connected.also { it.addListener(listener) }
                onConnected(connected)
            }.onFailure { e ->
                Log.w("EuristicPlayback", "controller connect failed: ${e.javaClass.simpleName}")
                _state.value = _state.value.copy(error = "playback_connect_failed")
            }
        }, MoreExecutors.directExecutor())
    }

    private fun CoroutineScope.isActive(): Boolean =
        coroutineContext[Job]?.isActive == true

    private fun onConnected(player: MediaController) {
        // Restore after process death only when the service has no queue;
        // a surviving service queue always wins.
        if (player.mediaItemCount == 0) {
            QueueStateStore.load(context)?.let { persisted ->
                queueSource = persisted.queueSource
                val items = persisted.songs.map { SongMediaItem.fromSong(it) }
                player.setMediaItems(items, persisted.index, persisted.positionMs)
                player.shuffleModeEnabled = persisted.shuffle
                player.repeatMode = persisted.repeatMode
                player.playbackParameters = PlaybackParameters(persisted.speed, persisted.pitch)
                player.prepare()
                // Restored paused: never auto-play after process death.
                player.pause()
            }
        }
        applyEffectiveVolume()
        refresh(player, structural = true)
        val actions = pendingActions.toList()
        pendingActions.clear()
        actions.forEach { val _ = runCatching { it(player) } }
        startCrossfadeLoop()
        _state.value.current?.let(::refreshQuality)
    }

    fun release() {
        controller?.let { saveQueueState(it, force = true) }
        crossfadeJob?.cancel()
        settingsJob?.cancel()
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        connecting = false
        pendingActions.clear()
        scope.cancel()
    }

    private fun observeSettings() {
        if (settingsJob?.isActive == true) return
        settingsJob = scope.launch {
            val _ = runCatching {
                SettingsStore(context).settings.collect { settings ->
                    latestSettings = settings
                    crossfadeSeconds = settings.crossfadeSeconds.coerceIn(0, 12)
                    // Apply persisted speed once, without fighting setSpeed().
                    val player = controller
                    if (player != null && lastPersistedSpeed == null &&
                        player.mediaItemCount == 0 &&
                        kotlin.math.abs(player.playbackParameters.speed - settings.playbackSpeed) > 0.01f
                    ) {
                        player.playbackParameters =
                            PlaybackParameters(settings.playbackSpeed.coerceIn(0.5f, 2f), 1f)
                    }
                    if (lastPersistedSpeed == null) lastPersistedSpeed = settings.playbackSpeed
                    if (settings.videoEnabled && !_state.value.isVideoEnabled) {
                        _state.value.current?.takeIf { !it.isLocal }?.let { song ->
                            if (StreamQuality.videoAllowed(context.isMeteredNetwork(), false)) {
                                applyVideoForCurrent(song, userInitiated = false)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Run [action] now if connected, otherwise queue it until connected. */
    private fun withPlayer(action: (MediaController) -> Unit) {
        val player = controller
        if (player != null && player.isConnected) {
            action(player)
        } else {
            pendingActions += action
            connect()
        }
    }

    private var cachedQueueSongs: List<Song> = emptyList()
    private var cachedQueueSignature: String = ""

    private fun refresh(player: Player, structural: Boolean = false) {
        val signature = if (structural) {
            (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId }
        } else {
            cachedQueueSignature
        }
        if (structural || signature != cachedQueueSignature || cachedQueueSongs.size != player.mediaItemCount) {
            cachedQueueSignature = signature
            cachedQueueSongs = (0 until player.mediaItemCount).map {
                SongMediaItem.toSong(player.getMediaItemAt(it))
            }
        }
        val current = player.currentMediaItem?.let { SongMediaItem.toSong(it) }
        val duration = player.duration.takeIf { it > 0 } ?: (current?.durationMs ?: 0L)
        val position = player.currentPosition.coerceAtLeast(0)
        val speed = player.playbackParameters.speed
        _state.value = _state.value.copy(
            current = current,
            isPlaying = player.isPlaying,
            positionMs = position,
            durationMs = duration,
            queue = cachedQueueSongs,
            queueIndex = player.currentMediaItemIndex,
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            speed = speed,
            pitch = player.playbackParameters.pitch,
            volume = baseVolume,
            queueSource = queueSource,
            audioSessionId = audioSessionId().takeIf { it != 0 } ?: _state.value.audioSessionId,
            buffering = player.playbackState == Player.STATE_BUFFERING,
            estimatedStartTimesMs = QueueEstimates.startTimesMs(
                durationsMs = cachedQueueSongs.mapIndexed { index, song ->
                    if (index == player.currentMediaItemIndex && duration > 0) duration else song.durationMs
                },
                currentIndex = player.currentMediaItemIndex,
                positionMs = position,
                speed = speed,
                repeatMode = player.repeatMode,
                shuffle = player.shuffleModeEnabled,
            ),
        )
        maybeUpdateRoute()
        saveQueueState(player, force = false)
    }

    /** Cheap position tick; structural refresh happens via listener events. */
    fun tick() {
        val player = controller ?: return
        if (!player.isConnected) return
        val position = player.currentPosition.coerceAtLeast(0)
        val duration = player.duration.takeIf { it > 0 } ?: _state.value.durationMs
        if (position != _state.value.positionMs || player.isPlaying != _state.value.isPlaying) {
            _state.value = _state.value.copy(
                positionMs = position,
                durationMs = duration,
                isPlaying = player.isPlaying,
                estimatedStartTimesMs = QueueEstimates.startTimesMs(
                    durationsMs = cachedQueueSongs.mapIndexed { index, song ->
                        if (index == player.currentMediaItemIndex && duration > 0) {
                            duration
                        } else {
                            song.durationMs
                        }
                    },
                    currentIndex = player.currentMediaItemIndex,
                    positionMs = position,
                    speed = player.playbackParameters.speed,
                    repeatMode = player.repeatMode,
                    shuffle = player.shuffleModeEnabled,
                ),
            )
        }
        maybeUpdateRoute()
        saveQueueState(player, force = false)
    }

    private fun maybeUpdateRoute() {
        val now = System.currentTimeMillis()
        if (now - lastRouteCheckMs < 2000) return
        lastRouteCheckMs = now
        val label = outputRouteLabel()
        if (label != _state.value.outputRouteLabel) {
            _state.value = _state.value.copy(outputRouteLabel = label)
        }
    }

    /** Current output route name via MediaRouter; empty on emulator/no route. */
    fun outputRouteLabel(): String = runCatching {
        val router = context.getSystemService(MediaRouter::class.java) ?: return ""
        @Suppress("DEPRECATION")
        val route = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
        route?.name?.toString().orEmpty()
    }.getOrDefault("")

    private fun saveQueueState(player: Player, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSavedAtMs < 5000) return
        if (player.mediaItemCount == 0) return
        lastSavedAtMs = now
        val songs = (0 until player.mediaItemCount).map { SongMediaItem.toSong(player.getMediaItemAt(it)) }
        val persisted = PersistedQueue(
            songs = songs,
            index = player.currentMediaItemIndex.coerceAtLeast(0),
            positionMs = player.currentPosition.coerceAtLeast(0),
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            speed = player.playbackParameters.speed,
            pitch = player.playbackParameters.pitch,
            queueSource = queueSource,
        )
        scope.launch(Dispatchers.IO) { QueueStateStore.save(context, persisted) }
    }

    // ------------------------------------------------------------------ play

    /** Play [songs] starting at [startIndex]; streams resolve just-in-time in the service. */
    fun play(songs: List<Song>, startIndex: Int = 0, source: String = "") {
        if (songs.isEmpty()) return
        val generation = ++playGeneration
        Log.i("EuristicPlayback", "play requested count=${songs.size} index=$startIndex " +
            "first=${songs.getOrNull(startIndex)?.id} local=${songs.getOrNull(startIndex)?.isLocal}")
        queueSource = source
        undoSnapshot = null
        _state.value = _state.value.copy(resolving = true, error = null, queueSource = source)
        withPlayer { player ->
            if (generation != playGeneration) return@withPlayer // superseded by a newer play()
            val items = songs.map { SongMediaItem.fromSong(it) }
            player.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), 0L)
            player.prepare()
            player.play()
            refresh(player, structural = true)
            saveQueueState(player, force = true)
            songs.getOrNull(startIndex.coerceIn(0, songs.lastIndex))?.let(::refreshQuality)
        }
    }

    fun playSong(song: Song, source: String = "") = play(listOf(song), 0, source)

    fun addToQueue(song: Song) {
        withPlayer { player ->
            val item = SongMediaItem.fromSong(song)
            if (player.mediaItemCount == 0) {
                player.setMediaItem(item)
                player.prepare()
                player.play()
            } else {
                player.addMediaItem(item)
            }
            refresh(player, structural = true)
        }
    }

    fun playNext(song: Song) {
        withPlayer { player ->
            val item = SongMediaItem.fromSong(song)
            if (player.mediaItemCount == 0) {
                player.setMediaItem(item)
                player.prepare()
                player.play()
            } else {
                val nextIndex = (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount)
                player.addMediaItem(nextIndex, item)
            }
            refresh(player, structural = true)
        }
    }

    // ------------------------------------------------------------------ queue ops

    fun clearQueueKeepCurrent() {
        withPlayer { player ->
            val count = player.mediaItemCount
            if (count <= 1) return@withPlayer
            val current = player.currentMediaItemIndex
            val removed = (0 until count).filter { it != current }
                .map { it to SongMediaItem.toSong(player.getMediaItemAt(it)) }
            undoSnapshot = RemovedSnapshot(removed, false, player.currentPosition, player.isPlaying)
            if (current + 1 < count) player.removeMediaItems(current + 1, count)
            if (current > 0) player.removeMediaItems(0, current)
            refresh(player, structural = true)
            saveQueueState(player, force = true)
        }
    }

    fun moveQueueItem(from: Int, to: Int) {
        withPlayer { player ->
            if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount && from != to) {
                player.moveMediaItem(from, to)
                refresh(player, structural = true)
                saveQueueState(player, force = true)
            }
        }
    }

    fun removeFromQueue(index: Int) = removeQueueItems(listOf(index))

    fun removeQueueItems(indices: Collection<Int>) {
        withPlayer { player ->
            val valid = indices.filter { it in 0 until player.mediaItemCount }.distinct().sorted()
            if (valid.isEmpty()) return@withPlayer
            val current = player.currentMediaItemIndex
            undoSnapshot = RemovedSnapshot(
                items = valid.map { it to SongMediaItem.toSong(player.getMediaItemAt(it)) },
                wasCurrentRemoved = current in valid,
                positionMs = player.currentPosition.coerceAtLeast(0),
                wasPlaying = player.isPlaying,
            )
            // Descending order keeps earlier indices valid while removing.
            valid.sortedDescending().forEach { player.removeMediaItem(it) }
            refresh(player, structural = true)
            saveQueueState(player, force = true)
        }
    }

    /** Restore the last removal (items + original indices). */
    fun undoRemove() {
        val snapshot = undoSnapshot ?: return
        undoSnapshot = null
        withPlayer { player ->
            snapshot.items.sortedBy { it.first }.forEach { (index, song) ->
                player.addMediaItem(index.coerceAtMost(player.mediaItemCount), SongMediaItem.fromSong(song))
            }
            if (snapshot.wasCurrentRemoved) {
                val target = snapshot.items.firstOrNull()?.first
                if (target != null && target in 0 until player.mediaItemCount) {
                    player.seekTo(target, snapshot.positionMs)
                    if (snapshot.wasPlaying) player.play() else player.pause()
                }
            }
            refresh(player, structural = true)
            saveQueueState(player, force = true)
        }
    }

    fun playSelectedNext(indices: Collection<Int>) {
        withPlayer { player ->
            val order = QueueOps.playNextOrder(player.mediaItemCount, player.currentMediaItemIndex, indices)
            QueueOps.planMoves(order).forEach { (from, to) -> player.moveMediaItem(from, to) }
            refresh(player, structural = true)
            saveQueueState(player, force = true)
        }
    }

    fun moveSelectedLater(indices: Collection<Int>) {
        withPlayer { player ->
            val order = QueueOps.moveLaterOrder(player.mediaItemCount, player.currentMediaItemIndex, indices)
            QueueOps.planMoves(order).forEach { (from, to) -> player.moveMediaItem(from, to) }
            refresh(player, structural = true)
            saveQueueState(player, force = true)
        }
    }

    // ------------------------------------------------------------------ transport

    fun togglePlayPause() {
        withPlayer { player ->
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.mediaItemCount > 0 &&
                    (player.playbackState == Player.STATE_IDLE || player.playerError != null)
                ) {
                    // After an error the player sits IDLE; play() alone does
                    // nothing, which read as a dead play button in v1.0.0.
                    _state.value.current?.let { InnerTube.invalidateStream(it.id) }
                    _state.value = _state.value.copy(error = null, resolving = true)
                    player.prepare()
                }
                player.play()
            }
            refresh(player)
        }
    }

    /** Retry the current song from scratch (error banner action). */
    fun retryPlayback() {
        val song = _state.value.current ?: return
        InnerTube.invalidateStream(song.id)
        lastQualitySongId = ""
        _state.value = _state.value.copy(error = null, resolving = true)
        withPlayer { player ->
            if (player.mediaItemCount == 0) {
                play(listOf(song), 0, queueSource)
            } else {
                player.seekTo(player.currentMediaItemIndex, 0L)
                player.prepare()
                player.play()
                refresh(player, structural = true)
            }
        }
        refreshQuality(song)
    }

    fun next() = withPlayer { it.seekToNextMediaItem() }
    fun previous() = withPlayer { it.seekToPreviousMediaItem() }
    fun seekTo(positionMs: Long) = withPlayer { it.seekTo(positionMs.coerceAtLeast(0)) }

    fun seekToQueueIndex(index: Int) {
        withPlayer { player ->
            if (index in 0 until player.mediaItemCount) {
                player.seekTo(index, 0L)
                player.play()
                refresh(player, structural = true)
            }
        }
    }

    fun toggleShuffle() {
        withPlayer { player ->
            player.shuffleModeEnabled = !player.shuffleModeEnabled
            refresh(player)
            saveQueueState(player, force = true)
        }
    }

    fun cycleRepeat() {
        withPlayer { player ->
            player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            refresh(player)
            saveQueueState(player, force = true)
        }
    }

    /** Speed change keeps pitch at 1 unless [setPitch] was used explicitly. */
    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2f)
        withPlayer { player ->
            player.playbackParameters = PlaybackParameters(clamped, player.playbackParameters.pitch)
            refresh(player)
            saveQueueState(player, force = true)
        }
        lastPersistedSpeed = clamped
        scope.launch {
            val current = latestSettings ?: return@launch
            val _ = runCatching {
                SettingsStore(context).update({ it.copy(playbackSpeed = clamped) }, current)
            }
        }
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2f)
        withPlayer { player ->
            player.playbackParameters = PlaybackParameters(player.playbackParameters.speed, clamped)
            refresh(player)
            saveQueueState(player, force = true)
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        crossfadeSeconds = seconds.coerceIn(0, 12)
        scope.launch {
            val current = latestSettings ?: return@launch
            val _ = runCatching {
                SettingsStore(context).update({ it.copy(crossfadeSeconds = crossfadeSeconds) }, current)
            }
        }
        startCrossfadeLoop()
    }

    // ------------------------------------------------------------------ volume

    /** User volume level; sleep fade and crossfade multiply on top of this. */
    fun setVolumeLevel(volume: Float) {
        baseVolume = volume.coerceIn(0f, 1f)
        applyEffectiveVolume()
        _state.value = _state.value.copy(volume = baseVolume)
    }

    /** Legacy sleep-timer fade hook: a multiplier, not the user level. */
    fun setVolume(volume: Float) {
        sleepFadeFactor = volume.coerceIn(0f, 1f)
        applyEffectiveVolume()
    }

    private fun applyEffectiveVolume() {
        val effective = (baseVolume * sleepFadeFactor * crossfadeFactor).coerceIn(0f, 1f)
        controller?.volume = effective
    }

    /**
     * Crossfade: ramp volume down over the last seconds of a track, advance,
     * ramp back up. With crossfade = 0, ExoPlayer's gapless transition for
     * same-format streams applies unchanged.
     */
    private fun startCrossfadeLoop() {
        if (crossfadeJob?.isActive == true) return
        crossfadeJob = scope.launch {
            while (true) {
                val player = controller
                if (player == null || crossfadeSeconds <= 0 || !player.isPlaying) {
                    // Idle: wake rarely instead of 10x/second forever.
                    delay(2_000)
                    continue
                }
                delay(100)
                val duration = player.duration
                if (duration <= 0) continue
                val remaining = duration - player.currentPosition
                val crossfadeMs = crossfadeSeconds * 1000L
                val itemKey = "${player.currentMediaItemIndex}:${player.currentMediaItem?.mediaId}"
                val hasNext = player.hasNextMediaItem()
                if (CrossfadePolicy.shouldTrigger(
                        remaining,
                        crossfadeMs,
                        hasNext,
                        player.repeatMode == Player.REPEAT_MODE_ONE,
                    ) && crossfadedItemKey != itemKey
                ) {
                    crossfadedItemKey = itemKey
                    // Ramp down across the remaining window, then advance.
                    val steps = (remaining / 50).coerceIn(1, 40)
                    for (step in 1..steps) {
                        if (!player.isPlaying) break
                        crossfadeFactor = 1f - step.toFloat() / steps
                        applyEffectiveVolume()
                        delay(remaining / steps)
                    }
                    if (player.isPlaying && player.currentMediaItem?.mediaId ==
                        itemKey.substringAfter(':')
                    ) {
                        player.seekToNextMediaItem()
                    }
                    // Ramp back up on the new track.
                    val upSteps = 20
                    for (step in 1..upSteps) {
                        crossfadeFactor = step.toFloat() / upSteps
                        applyEffectiveVolume()
                        delay(crossfadeMs / upSteps)
                    }
                    crossfadeFactor = 1f
                    applyEffectiveVolume()
                } else if (remaining > crossfadeMs + 1000 && crossfadedItemKey == itemKey) {
                    crossfadedItemKey = "" // user seeked back: allow crossfade again
                }
            }
        }
    }

    // ------------------------------------------------------------------ quality / video

    private fun downloadedFile(song: Song): File? =
        File(File(context.filesDir, "downloads"), downloadFileName(song.id))
            .takeIf { it.exists() && it.length() > 0 }

    /** Quality label from the actual stream/file, refreshed per song. */
    private fun refreshQuality(song: Song) {
        if (song.id == lastQualitySongId && _state.value.streamQualityLabel.isNotBlank()) return
        if (!song.isLocal && downloadedFile(song) == null &&
            InnerTube.cachedStream(song.id, maxBitrateProvider()) == null &&
            !_state.value.isPlaying && !_state.value.resolving
        ) {
            // Paused/restored queue: label fills in once playback resolves.
            lastQualitySongId = ""
            return
        }
        lastQualitySongId = song.id
        scope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching {
                    val local = when {
                        song.isLocal -> song
                        else -> downloadedFile(song)?.let {
                            song.copy(
                                source = com.app.euristic.data.SongSource.DOWNLOAD,
                                localUri = it.toURI().toString(),
                            )
                        }
                    }
                    if (local != null) {
                        LocalLibrary.audioInfo(context, local)
                    } else {
                        val stream = InnerTube.cachedStream(song.id, maxBitrateProvider())
                            ?: innerTube.resolveStream(song.id, maxBitrateProvider())
                        com.app.euristic.data.SongAudioInfo(
                            codec = stream.codec,
                            mimeType = stream.mimeType,
                            bitrateBps = stream.bitrate,
                            sampleRateHz = stream.sampleRateHz,
                            qualityCode = stream.qualityCode,
                            qualityLabel = stream.qualityLabel,
                            durationMs = stream.durationMs,
                            isVideoAvailable = stream.isVideoAvailable,
                        )
                    }
                }.getOrNull()
            }
            if (_state.value.current?.id == song.id) {
                if (info != null) {
                    _state.value = _state.value.copy(
                        streamQualityLabel = info.qualityLabel,
                        streamQualityCode = info.qualityCode,
                        isVideoAvailable = info.isVideoAvailable,
                        streamDurationMs = info.durationMs,
                        durationMs = _state.value.durationMs.takeIf { it > 0 }
                            ?: info.durationMs,
                    )
                } else if (!song.isLocal && !_state.value.isPlaying) {
                    // Resolve failed while the player also is not playing:
                    // say so instead of sitting on --:-- forever.
                    _state.value = _state.value.copy(
                        error = _state.value.error ?: "stream_unavailable",
                        resolving = false,
                    )
                }
            }
        }
    }

    /** Full song-info for the info sheet (codec/bitrate/views/size…). */
    suspend fun songAudioInfo(song: Song): com.app.euristic.data.SongAudioInfo =
        withContext(Dispatchers.IO) {
            val local = when {
                song.isLocal -> song
                else -> downloadedFile(song)?.let {
                    song.copy(
                        source = com.app.euristic.data.SongSource.DOWNLOAD,
                        localUri = it.toURI().toString(),
                    )
                }
            }
            if (local != null) {
                LocalLibrary.audioInfo(context, local)
            } else {
                runCatching { innerTube.songInfo(song.id) }
                    .getOrDefault(com.app.euristic.data.SongAudioInfo())
            }
        }

    /**
     * Toggle video for the current song. Video is off by default and never
     * auto-enables on a metered network; an explicit user toggle always wins.
     * Only a progressive (muxed) stream can replace the audio item in place;
     * adaptive-only video stays available-but-disabled rather than breaking
     * audio (no DASH module is bundled).
     */
    /**
     * Sleep timer lives in the playback service (fade-out + pause survive
     * the UI process); the UI only sends the custom command. State is set
     * optimistically and confirmed by the service session extras.
     */
    fun setSleepTimer(minutes: Int) {
        _state.value = _state.value.copy(
            sleepTimerEndMs = if (minutes > 0) {
                System.currentTimeMillis() + minutes.coerceIn(1, 24 * 60) * 60_000L
            } else {
                null
            },
        )
        withPlayer { player ->
            player.sendCustomCommand(
                SessionCommand("com.app.euristic.SLEEP_TIMER", Bundle.EMPTY),
                Bundle().apply { putInt("minutes", minutes) },
            )
        }
    }

    /** Attach the Now Playing video surface to the session player. */
    fun attachVideoSurface(view: android.view.SurfaceView) {
        withPlayer { it.setVideoSurfaceView(view) }
    }

    fun detachVideoSurface(view: android.view.SurfaceView) {
        withPlayer { it.clearVideoSurfaceView(view) }
    }

    fun setVideoEnabled(enabled: Boolean, userInitiated: Boolean = true) {
        if (!enabled) {
            _state.value = _state.value.copy(isVideoEnabled = false)
            val song = _state.value.current ?: return
            withPlayer { player ->
                val index = player.currentMediaItemIndex
                if (index in 0 until player.mediaItemCount &&
                    player.getMediaItemAt(index).mediaId == song.id
                ) {
                    val position = player.currentPosition
                    val wasPlaying = player.isPlaying
                    player.replaceMediaItem(index, SongMediaItem.fromSong(song))
                    player.seekTo(index, position)
                    if (wasPlaying) player.play()
                }
            }
            return
        }
        if (!StreamQuality.videoAllowed(context.isMeteredNetwork(), userInitiated)) {
            _state.value = _state.value.copy(isVideoEnabled = false, error = "video_metered_disabled")
            return
        }
        val song = _state.value.current ?: return
        if (song.isLocal) {
            _state.value = _state.value.copy(isVideoEnabled = false, isVideoAvailable = false)
            return
        }
        applyVideoForCurrent(song, userInitiated)
    }

    private fun applyVideoForCurrent(song: Song, userInitiated: Boolean) {
        scope.launch {
            val stream = runCatching {
                withContext(Dispatchers.IO) {
                    innerTube.resolveStream(song.id, maxBitrateProvider(), wantVideo = true)
                }
            }.getOrNull()
            if (stream == null) {
                _state.value = _state.value.copy(isVideoEnabled = false, error = "video_unavailable")
                return@launch
            }
            _state.value = _state.value.copy(isVideoAvailable = stream.isVideoAvailable)
            if (!stream.isVideo) {
                _state.value = _state.value.copy(
                    isVideoEnabled = false,
                    error = if (userInitiated) "video_mux_unavailable" else _state.value.error,
                )
                return@launch
            }
            withPlayer { player ->
                val index = player.currentMediaItemIndex
                if (index in 0 until player.mediaItemCount &&
                    player.getMediaItemAt(index).mediaId == song.id
                ) {
                    val position = player.currentPosition
                    val wasPlaying = player.isPlaying
                    player.replaceMediaItem(index, SongMediaItem.fromSong(song, stream.url))
                    player.seekTo(index, position)
                    if (wasPlaying) player.play()
                    _state.value = _state.value.copy(
                        isVideoEnabled = true,
                        streamQualityLabel = stream.qualityLabel,
                        streamQualityCode = stream.qualityCode,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ extras

    fun audioSessionId(): Int =
        controller?.sessionExtras?.getInt("audioSessionId", 0) ?: _state.value.audioSessionId

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    /** Jump to the chorus using lyric repetition (shared detector fallback). */
    fun seekToChorus(lines: List<LyricLine>): Boolean {
        val start = ChorusFallback.findChorusStartMs(lines) ?: return false
        seekTo(start)
        return true
    }

    fun exportListenTogether(): ListenTogetherPayload? {
        val song = _state.value.current ?: return null
        return ListenTogetherPayload(
            songId = song.id,
            positionMs = _state.value.positionMs,
            timestampMs = System.currentTimeMillis(),
            playing = _state.value.isPlaying,
            title = song.title,
            artist = song.artist,
            album = song.album,
            durationMs = _state.value.durationMs,
            artworkUrl = song.artworkUrl,
        )
    }

    fun applyListenTogether(payload: ListenTogetherPayload) {
        val now = System.currentTimeMillis()
        when (ListenTogetherPolicy.decide(
            _state.value.current?.id,
            _state.value.positionMs,
            payload,
            now,
        )) {
            ListenTogetherPolicy.Action.IGNORE_STALE -> Unit
            ListenTogetherPolicy.Action.LOAD_SONG -> {
                play(listOf(payload.toSong()), 0, source = "listen_together")
                val target = ListenTogetherPolicy.compensatedPositionMs(payload, now)
                withPlayer { player ->
                    if (target > 0) player.seekTo(0, target)
                    if (payload.playing) player.play() else player.pause()
                }
            }
            ListenTogetherPolicy.Action.SEEK_AND_SYNC -> withPlayer { player ->
                player.seekTo(ListenTogetherPolicy.compensatedPositionMs(payload, now))
                if (payload.playing) player.play() else player.pause()
            }
            ListenTogetherPolicy.Action.SYNC_PLAY_STATE -> withPlayer { player ->
                if (payload.playing) player.play() else player.pause()
            }
        }
    }

    /** Lockscreen-lyrics flag shared with the service (metadata subtitle). */
    @androidx.media3.common.util.UnstableApi
    fun setLockscreenLyricsEnabled(enabled: Boolean) {
        PlaybackFlags.setLyricsLockscreen(context, enabled)
        scope.launch {
            val current = latestSettings ?: return@launch
            val _ = runCatching {
                SettingsStore(context).update({ it.copy(lyricsLockscreen = enabled) }, current)
            }
        }
        controller?.sendCustomCommand(
            SessionCommand(EuristicPlaybackService.COMMAND_REFRESH_LOCKSCREEN_LYRICS, Bundle.EMPTY),
            Bundle.EMPTY,
        )
    }

    fun lockscreenLyricsEnabled(): Boolean = PlaybackFlags.lyricsLockscreen(context)

    /** Battery-optimization prompt hook for the UI. */
    fun shouldPromptBatteryOptimization(): Boolean = runCatching {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        !pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    /** Opens the system battery-optimization list (no special permission needed). */
    fun batteryOptimizationIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
