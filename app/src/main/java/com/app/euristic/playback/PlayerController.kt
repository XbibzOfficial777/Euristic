package com.app.euristic.playback

import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.content.Intent
import android.media.MediaRouter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import com.app.euristic.data.StreamBitrateRequest
import com.app.euristic.data.StreamQuality
import com.app.euristic.data.VideoQuality
import com.app.euristic.data.VideoAvailability
import com.app.euristic.data.VideoPlaybackPolicy
import com.app.euristic.data.VideoPhase
import com.app.euristic.data.VideoQualityPolicy
import com.app.euristic.data.downloadFileName
import com.app.euristic.lyrics.ChorusFallback
import com.app.euristic.lyrics.LyricLine
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isWifi
import com.app.euristic.util.isOnline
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
    /** Actual resolved format facts for the badge/live quality switch. */
    val streamBitrateBps: Int = 0,
    val streamItag: Int = 0,
    /** Duration reported by the resolved stream, before the player knows it. */
    val streamDurationMs: Long = 0L,
    val isVideoAvailable: Boolean = false,
    val isVideoEnabled: Boolean = false,
    /** A real video frame reached the surface for the current item.
     *  The Now Playing spinner keys off this + buffering, so a black
     *  box with audio advancing never reads as "playing fine". */
    val videoFrameRendered: Boolean = false,
    /** Actual video frame size once known (0 = unknown yet). */
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    /** Stable notice code (e.g. metered low-res video), not an error. */
    val videoNotice: String? = null,
    /**
     * The ONE video state machine (see VideoPlaybackPolicy): the
     * overlay derives from this alone, never from resolving /
     * buffering / pending booleans toggling underneath it.
     */
    val videoPhase: VideoPhase = VideoPhase.OFF,
    /** Latched video failure code for the current song+attempt.
     *  Separate from [error]: the audio player reaching READY (or
     *  any settings emission) must never clear it. Only an explicit
     *  retry, an Audio tap, or a new track does. */
    val videoError: String? = null,
    /** Attempt counter for the current song; increments per real
     *  apply so the UI can key one-shot effects per attempt. */
    val videoAttempt: Int = 0,
    /** Checked video availability for the current song/episode;
     *  the Video button is hidden until this is AVAILABLE (or
     *  Video mode is already latched for the queue). */
    val videoAvailability: VideoAvailability = VideoAvailability.UNKNOWN,
    /** Persisted video-quality choice (OTOMATIS = ABR default). */
    val videoQuality: VideoQuality = VideoQuality.OTOMATIS,
    /** Real source ladder of the current song/episode (manual menu). */
    val availableVideoQualities: List<VideoQualityPolicy.SourceQuality> = emptyList(),
    /** Manual source-height pick; 0 = Otomatis/enum. */
    val videoQualityHeight: Int = 0,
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

/**
 * Simple playback flags file the service reads (lockscreen lyrics etc.).
 * Reads are cached on (mtime, length): the service polls this flag in its
 * lockscreen loop, and re-reading + JSON-parsing a file from disk on the
 * main thread every tick is pure idle cost. A stat() per poll still sees
 * writes from any process; our own writes update the cache directly.
 */
object PlaybackFlags {
    private fun file(context: Context): File = File(context.filesDir, "playback_flags.json")

    @Volatile private var cachedStamp: Pair<Long, Long>? = null
    @Volatile private var cachedLyricsLockscreen: Boolean = false

    fun lyricsLockscreen(context: Context): Boolean {
        val target = file(context)
        val stamp = target.lastModified() to target.length()
        if (stamp == cachedStamp) return cachedLyricsLockscreen
        val value = read(context).optBoolean("lyricsLockscreen", false)
        cachedStamp = stamp
        cachedLyricsLockscreen = value
        return value
    }

    fun setLyricsLockscreen(context: Context, enabled: Boolean) {
        val json = read(context).put("lyricsLockscreen", enabled)
        val _ = runCatching { file(context).writeText(json.toString()) }
        val target = file(context)
        cachedStamp = target.lastModified() to target.length()
        cachedLyricsLockscreen = enabled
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
// VideoSession is @UnstableApi for its internal Media3 use;
// referencing it inside this class is safe (same pattern as the
// service class reference in connect()).
@android.annotation.SuppressLint("UnsafeOptInUsageError")
class PlayerController(
    private val context: Context,
    private val innerTube: InnerTube,
    private val streamRequestProvider: () -> StreamBitrateRequest,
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
    private var loudnessFactor = 1f
    private var currentLoudnessDb: Double? = null
    /** Queue restored paused, waiting for the app-open choice. */
    private var restoredAwaitingOpenChoice = false
    private var crossfadeSeconds = 0
    private var crossfadeJob: Job? = null
    private var crossfadedItemKey: String = ""
    private var lastSavedAtMs = 0L
    private var lastEstimatesAtMs = 0L
    private var lastSavedSignature: String = ""
    private var lastSavedPositionMs = -1L
    private var lastSavedIndex = -1
    private var lastRouteCheckMs = 0L
    private var lastQualitySongId: String = ""
    private var settingsJob: Job? = null
    private var lastPersistedSpeed: Float? = null
    private var latestSettings: com.app.euristic.data.EuristicSettings? = null
    private var lastStreamRequest: StreamBitrateRequest? = null
    private var pendingStreamRequest: StreamBitrateRequest? = null
    private var qualitySwitchJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var autoplayJob: Job? = null
    private var autoplayPlayOnAppend = false
    private var autoplayFailedKey: String = ""
    private var autoplayEndRetryKey: String = ""
    private var lastAutoplayEnabled: Boolean? = null
    /** Bumped on every video on/off/apply so a slow resolve can never
     *  resurrect video after the user already switched back to audio
     *  (or to another track). */
    private var videoApplyGeneration = 0L
    /**
     * The user's video-mode INTENT, separate from
     * state.isVideoEnabled (video actually playing on this track).
     * One track without video, a local track, or a metered network
     * used to flip isVideoEnabled off and video mode was lost for
     * every following track until the user tapped Video again;
     * intent survives those and the next playable track resumes
     * video at its position. Only an explicit Audio tap clears it.
     */
    private var videoWanted = false
    /** Last Now Playing surface, re-attached after a reconnect. */
    private var videoSurfaceRef: java.lang.ref.WeakReference<android.view.TextureView>? =
        null
    /**
     * Video apply bookkeeping for the state machine: which song an
     * apply is in flight for (duplicates never start), which song
     * last failed (auto/settings never retry it; only a user tap or
     * a new track does), and which song [PlayerState.videoPhase]
     * belongs to.
     */
    private var videoInFlightSongId: String? = null
    private var videoFailedSongId: String? = null
    private var videoPhaseSongId: String? = null
    private var lastVideoQuality: VideoQuality? = null
    private var lastEffectiveVideoCap: Int = 0
    private var lastSettingsVideoEnabled: Boolean? = null
    /** Per-song availability cache + in-flight check guard, so
     *  reopening Now Playing or revisiting a song never re-resolves
     *  just to decide whether the Video button exists. */
    private val videoAvailabilityBySong = LinkedHashMap<String, VideoAvailability>()
    private var videoAvailabilityCheckSongId: String? = null

    /**
     * The muted picture player, created on first video use so
     * audio-only listening allocates no second player/decoder. The
     * service audio item is never swapped for video, so the proven
     * audio path cannot regress and Audio<->Video is seamless.
     */
    private var videoSession: VideoSession? = null

    private fun videoSession(): VideoSession =
        videoSession ?: VideoSession(context, videoSessionListener)
            .also { session ->
                videoSession = session
                videoSurfaceRef?.get()?.let { session.attachSurface(it) }
            }

    private val videoSessionListener = object : VideoSession.Listener {
        override fun onFirstFrame(songId: String) {
            if (videoPhaseSongId != songId) return
            videoInFlightSongId = null
            videoFailedSongId = null
            _state.value = _state.value.copy(
                videoPhase = VideoPhase.PLAYING,
                videoError = null,
                isVideoEnabled = true,
                videoFrameRendered = true,
            )
        }

        override fun onVideoSize(songId: String, width: Int, height: Int) {
            if (_state.value.current?.id != songId) return
            _state.value = _state.value.copy(
                videoWidth = width, videoHeight = height,
            )
        }

        override fun onExhausted(songId: String, errorCode: Int) {
            if (videoPhaseSongId != songId) return
            // Latched ERROR for this song+attempt: stays until the
            // user taps Coba lagi / Video again or the track
            // changes. Settings emissions must not retry it.
            videoInFlightSongId = null
            videoFailedSongId = songId
            Log.w("EuristicPlayback", "video exhausted song=$songId " +
                "code=$errorCode; latched error")
            _state.value = _state.value.copy(
                videoPhase = VideoPhase.ERROR,
                videoError = "video_unavailable",
                isVideoEnabled = false,
                videoFrameRendered = false,
            )
        }
    }

    /** Sync the picture to the song (position, play state, speed).
     *  No surface (background/mini-player) pauses the decoder. */
    private fun syncVideoSession(
        targetMs: Long? = null,
        playing: Boolean? = null,
    ) {
        val session = videoSession ?: return
        val player = controller ?: return
        if (!session.isActive) return
        session.sync(
            targetMs = targetMs ?: player.currentPosition.coerceAtLeast(0L),
            playing = (playing ?: player.playWhenReady) && session.hasSurface,
            speed = player.playbackParameters.speed,
        )
    }
    /** Recently played song ids, oldest first; feeds autoplay exclusion. */
    private val recentPlayedIds = ArrayDeque<String>()

    private data class RemovedSnapshot(
        val items: List<Pair<Int, Song>>,
        val wasCurrentRemoved: Boolean,
        val positionMs: Long,
        val wasPlaying: Boolean,
    )

    private var undoSnapshot: RemovedSnapshot? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED) &&
                player.repeatMode != Player.REPEAT_MODE_OFF
            ) {
                // Repeat takes over: unplayed recommendations would break
                // the loop the user just asked for.
                scope.launch { pruneRecommendations() }
            }
            refresh(player, structural = events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_PLAYLIST_METADATA_CHANGED,
            ))
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w("EuristicPlayback", "controller error code=${error.errorCode} " +
                "song=${_state.value.current?.id}")
            // This is the AUDIO player; the picture runs on its own
            // muted session and reports through its own listener, so
            // an error here is a real playback error.
            _state.value = _state.value.copy(
                error = "playback_error_${error.errorCode}",
                resolving = false,
                buffering = false,
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                // Clears the AUDIO error only. The latched video
                // error (videoError/videoPhase) is untouched: audio
                // reaching READY after a picture failure used to
                // clear the video error and restart the flicker.
                _state.value = _state.value.copy(resolving = false, buffering = false, error = null)
            } else if (playbackState == Player.STATE_BUFFERING) {
                _state.value = _state.value.copy(buffering = true)
            } else if (playbackState == Player.STATE_ENDED) {
                onQueueEnded()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            crossfadeFactor = 1f
            crossfadedItemKey = ""
            applyEffectiveVolume()
            mediaItem?.let { item ->
                val song = SongMediaItem.toSong(item)
                // PLAYLIST_CHANGED with the SAME song is our own
                // quality swap of the current track, not a new track:
                // re-applying video there looped replace->transition.
                // But play() also lands here (setMediaItems) with a
                // DIFFERENT song -- blanket-returning kept the old
                // song's picture playing over the new song (verdict
                // 2027-01-01: video sama padahal sudah ganti lagu).
                // A different id falls through as a new track below.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                    song.id == videoPhaseSongId
                ) {
                    return@let
                }
                recordRecent(song.id)
                refreshQuality(song)
                // Repeat-one / restart of the SAME song: the picture
                // session just re-syncs to position 0; tearing it
                // down would flash the loading overlay every loop.
                if (song.id == videoPhaseSongId &&
                    (_state.value.videoPhase == VideoPhase.PLAYING ||
                        _state.value.videoPhase == VideoPhase.LOADING)
                ) {
                    syncVideoSession()
                    return@let
                }
                // New track: a fresh attempt is allowed even if the
                // previous song failed; its frame size, phase and
                // latched error must not carry over.
                videoApplyGeneration++
                videoInFlightSongId = null
                videoFailedSongId = null
                videoPhaseSongId = null
                videoSession?.stop()
                _state.value = _state.value.copy(
                    videoWidth = 0, videoHeight = 0,
                    videoFrameRendered = false,
                    isVideoEnabled = false,
                    videoPhase = VideoPhase.OFF,
                    videoError = null,
                    videoNotice = null,
                    videoAvailability = if (song.isLocal) {
                        VideoAvailability.UNAVAILABLE
                    } else {
                        videoAvailabilityBySong[song.id]
                            ?: VideoAvailability.UNKNOWN
                    },
                    availableVideoQualities = emptyList(),
                )
                if (videoWanted && !song.isLocal) {
                    applyVideoForCurrent(song, userInitiated = false)
                }
                // Local track plays audio; intent survives so the
                // next streamable track resumes video.
            }
            controller?.let { saveQueueState(it, force = true) }
            maybeAutoplayPrefetch()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            controller?.let { saveQueueState(it, force = !isPlaying) }
            if (isPlaying) {
                _state.value.current?.let(::refreshQuality)
                // A quality change made while paused applies on resume,
                // so a paused song never buffers a new format needlessly.
                pendingStreamRequest?.let { pending ->
                    pendingStreamRequest = null
                    switchCurrentQuality(pending)
                }
                maybeAutoplayPrefetch()
            }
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
                // "Saat aplikasi dibuka": never autoplay on start. The
                // restored queue stays paused until the user presses
                // play; only an explicitly picked Lanjutkan antrean
                // (AppOpenPolicy — the default is Tunggu) resumes it.
                // Unknown-yet settings also stay paused, then the first
                // settings emission decides via restoredAwaitingOpenChoice.
                if (com.app.euristic.data.AppOpenPolicy.shouldResumeOnOpen(
                        latestSettings?.appOpenAction,
                    )
                ) {
                    player.play()
                } else {
                    player.pause()
                    if (latestSettings == null) restoredAwaitingOpenChoice = true
                }
            }
        }
        // The picture session is controller-owned; a reconnect only
        // needs the surface re-attached to it (never to the audio
        // player, which renders no video anymore).
        videoSurfaceRef?.get()?.let { surface ->
            videoSession?.attachSurface(surface)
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
        qualitySwitchJob?.cancel()
        autoplayJob?.cancel()
        networkCallback?.let { callback ->
            val _ = runCatching {
                context.getSystemService(ConnectivityManager::class.java)
                    ?.unregisterNetworkCallback(callback)
            }
        }
        networkCallback = null
        videoSession?.release()
        videoSession = null
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        connecting = false
        pendingActions.clear()
        scope.cancel()
    }

    private fun observeSettings() {
        if (settingsJob?.isActive == true) return
        registerNetworkCallback()
        settingsJob = scope.launch {
            val _ = runCatching {
                SettingsStore(context).settings.collect { settings ->
                    latestSettings = settings
                    onStreamRequestChanged(
                        DataSaverPolicy.qualityRequest(
                            settings,
                            context.isMeteredNetwork(),
                            context.isWifi(),
                        ),
                    )
                    crossfadeSeconds = if (
                        settings.betweenSongs ==
                        com.app.euristic.data.BetweenSongs.BLEND
                    ) {
                        settings.crossfadeSeconds.coerceIn(1, 12)
                    } else {
                        0
                    }
                    loudnessFactor = StreamQuality.loudnessFactor(
                        settings.loudnessMode.targetLufs, currentLoudnessDb,
                    )
                    applyEffectiveVolume()
                    if (restoredAwaitingOpenChoice) {
                        restoredAwaitingOpenChoice = false
                        if (com.app.euristic.data.AppOpenPolicy.shouldResumeOnOpen(
                                settings.appOpenAction,
                            )
                        ) {
                            controller?.let { if (it.mediaItemCount > 0) it.play() }
                        }
                    }
                    val autoplayWas = lastAutoplayEnabled
                    lastAutoplayEnabled = settings.autoplayRecommendations
                    if (autoplayWas == false && settings.autoplayRecommendations) {
                        // Explicitly switched on at the end of the queue:
                        // fill it now, even while paused.
                        maybeAutoplayPrefetch(force = true)
                    } else if (autoplayWas == true && !settings.autoplayRecommendations) {
                        autoplayJob?.cancel()
                        autoplayPlayOnAppend = false
                        pruneRecommendations(force = true)
                    } else if (settings.autoplayRecommendations) {
                        maybeAutoplayPrefetch()
                    }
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
                    // Video quality: one persisted choice for Settings
                    // and the Now Playing card. The picture session
                    // re-constrains ABR live (DASH) or reloads its
                    // single part at position (progressive); the
                    // audio item is never swapped for quality.
                    val qualityWas = lastVideoQuality
                    val heightWas = _state.value.videoQualityHeight
                    lastVideoQuality = settings.videoQuality
                    if (_state.value.videoQuality != settings.videoQuality ||
                        _state.value.videoQualityHeight != settings.videoQualityHeight
                    ) {
                        _state.value = _state.value.copy(
                            videoQuality = settings.videoQuality,
                            videoQualityHeight = settings.videoQualityHeight,
                        )
                    }
                    if (qualityWas != null &&
                        (qualityWas != settings.videoQuality ||
                            heightWas != settings.videoQualityHeight) &&
                        videoSession?.isActive == true
                    ) {
                        val cap = VideoQualityPolicy.maxHeight(
                            settings.videoQuality,
                            context.isMeteredNetwork(),
                            settings.videoQualityHeight,
                        )
                        lastEffectiveVideoCap = cap
                        videoSession?.setCap(
                            cap,
                            autoQuality = settings.videoQuality.isAuto &&
                                settings.videoQualityHeight == 0,
                        )
                    }
                    // Auto-apply ONLY when the persisted switch turns
                    // on (or first emission). The old collector
                    // re-applied on EVERY emission while video was
                    // off: after a failure that looped forever
                    // (overlay flicker), and after an Audio tap it
                    // fought the user. Track changes use videoWanted.
                    val videoEnabledWas = lastSettingsVideoEnabled
                    lastSettingsVideoEnabled = settings.videoEnabled
                    if (settings.videoEnabled) videoWanted = true
                    if (VideoPlaybackPolicy.settingsAutoApply(
                            videoEnabledWas, settings.videoEnabled,
                        ) && !_state.value.isVideoEnabled
                    ) {
                        _state.value.current?.takeIf { !it.isLocal }?.let { song ->
                            if (VideoQualityPolicy.autoStartAllowed(
                                    context.isMeteredNetwork(), userInitiated = false,
                                )
                            ) {
                                applyVideoForCurrent(song, userInitiated = false)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Metered-state flips (Wi-Fi <-> mobile) re-derive the effective
     * request so AUTO data saver engages/releases live, not only on the
     * next settings edit.
     */
    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                recomputeStreamRequest()
            }

            override fun onLost(network: Network) {
                recomputeStreamRequest()
            }
        }
        networkCallback = callback
        // Main handler for consistency with the playback service:
        // recomputeStreamRequest ultimately touches player state.
        val _ = runCatching {
            cm.registerDefaultNetworkCallback(
                callback, Handler(Looper.getMainLooper()),
            )
        }
    }

    private fun recomputeStreamRequest() {
        val settings = latestSettings ?: return
        scope.launch {
            onStreamRequestChanged(
                DataSaverPolicy.qualityRequest(
                    settings,
                    context.isMeteredNetwork(),
                    context.isWifi(),
                ),
            )
            // OTOMATIS ceiling flips with metered state: the picture
            // session re-constrains ABR / reloads its part at the
            // new ceiling; audio is untouched.
            if (videoSession?.isActive == true && settings.videoQuality.isAuto &&
                settings.videoQualityHeight == 0
            ) {
                val cap = VideoQualityPolicy.maxHeight(
                    settings.videoQuality, context.isMeteredNetwork(),
                )
                if (cap != lastEffectiveVideoCap) {
                    lastEffectiveVideoCap = cap
                    videoSession?.setCap(cap, autoQuality = true)
                }
            }
        }
    }

    private fun onStreamRequestChanged(request: StreamBitrateRequest) {
        val previous = lastStreamRequest
        lastStreamRequest = request
        if (previous == null || previous == request) return
        switchCurrentQuality(request)
    }

    /**
     * Apply a new bitrate tier/cap to the song already playing without a
     * harsh restart: resolve the new format first (the service then hits
     * the InnerTube cache), swap only when it is genuinely a different
     * format, and keep the exact position/play state. Progressive
     * formats cannot ABR-switch mid-stream, so a brief rebuffer at the
     * same position is the floor; a failed resolve keeps the old stream
     * playing untouched. Local/downloaded/video items are left alone.
     */
    private fun switchCurrentQuality(request: StreamBitrateRequest) {
        val song = _state.value.current ?: return
        if (song.isLocal || downloadedFile(song) != null) return
        val player = controller
        if (player == null || !player.isConnected || player.currentMediaItem?.mediaId != song.id) {
            return
        }
        if (!player.playWhenReady) {
            pendingStreamRequest = request
            return
        }
        // Capture before resolving: the resolve caches the new format,
        // after which a cache scan could mistake it for the current one.
        val currentItag = _state.value.streamItag.takeIf { it != 0 }
            ?: InnerTube.cachedStreamAny(song.id)?.itag ?: 0
        qualitySwitchJob?.cancel()
        qualitySwitchJob = scope.launch {
            val stream = withContext(Dispatchers.IO) {
                runCatching {
                    innerTube.resolveStream(song.id, request.targetBps, request.capBps)
                }.getOrNull()
            } ?: return@launch
            if (request != lastStreamRequest) return@launch // superseded
            val exo = controller ?: return@launch
            if (!exo.isConnected || exo.currentMediaItem?.mediaId != song.id) return@launch
            val sameFormat = (stream.itag != 0 && stream.itag == currentItag) ||
                (stream.itag == 0 && stream.bitrate > 0 &&
                    stream.bitrate == _state.value.streamBitrateBps)
            if (sameFormat) {
                _state.value = _state.value.copy(
                    streamQualityLabel = stream.qualityLabel,
                    streamQualityCode = stream.qualityCode,
                    streamBitrateBps = stream.bitrate,
                    streamItag = stream.itag,
                )
                return@launch
            }
            val position = swapCurrentItem(exo, song, SongMediaItem.fromSong(song))
            lastQualitySongId = song.id
            _state.value = _state.value.copy(
                streamQualityLabel = stream.qualityLabel,
                streamQualityCode = stream.qualityCode,
                streamBitrateBps = stream.bitrate,
                streamItag = stream.itag,
                isVideoAvailable = stream.isVideoAvailable,
            )
            Log.i("EuristicPlayback", "quality switch song=${song.id} " +
                "target=${request.targetBps} cap=${request.capBps} " +
                "itag=${stream.itag} bitrate=${stream.bitrate} at=$position")
        }
    }

    /**
     * Replace the current item with [item] (same song/episode, other
     * mode or format) without restarting it: the exact position and
     * playWhenReady are captured at swap time — after any resolve, so
     * playback that continued during the resolve is not rewound — and
     * restored on the new item. Speed/pitch are player parameters and
     * survive the swap, so podcast speed is preserved as-is.
     * Returns the position swapped at, or -1 when [song] is no longer
     * current.
     */
    private fun swapCurrentItem(
        player: MediaController,
        song: Song,
        item: MediaItem,
    ): Long {
        val index = player.currentMediaItemIndex
        if (index !in 0 until player.mediaItemCount ||
            player.getMediaItemAt(index).mediaId != song.id
        ) {
            return -1L
        }
        val plan = VideoQualityPolicy.modeSwitchPlan(
            currentPositionMs = player.currentPosition,
            durationMs = player.duration.takeIf { it > 0 } ?: song.durationMs,
            playWhenReady = player.playWhenReady,
        )
        player.replaceMediaItem(index, item)
        player.seekTo(index, plan.positionMs)
        if (plan.playWhenReady) player.play() else player.pause()
        Log.i("EuristicPlayback", "mode switch song=${song.id} " +
            "at=${plan.positionMs} playing=${plan.playWhenReady}")
        return plan.positionMs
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
        maybeAutoplayPrefetch()
    }

    /** Cheap position tick; structural refresh happens via listener events. */
    fun tick() {
        val player = controller ?: return
        if (!player.isConnected) return
        // Picture sync rides the existing tick (500ms playing);
        // seek/play-pause sync immediately at their call sites.
        syncVideoSession()
        val position = player.currentPosition.coerceAtLeast(0)
        val duration = player.duration.takeIf { it > 0 } ?: _state.value.durationMs
        if (position != _state.value.positionMs || player.isPlaying != _state.value.isPlaying) {
            // Estimated start times are O(queue) + a fresh list; recomputing
            // them on every 500 ms tick for a minute-resolution display is
            // waste. Refresh at most every 10 s here; structural refresh()
            // (track/queue/mode change) always recomputes immediately.
            val nowMs = System.currentTimeMillis()
            val estimates = if (nowMs - lastEstimatesAtMs >= 10_000L ||
                _state.value.estimatedStartTimesMs.size != cachedQueueSongs.size
            ) {
                lastEstimatesAtMs = nowMs
                QueueEstimates.startTimesMs(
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
                )
            } else {
                _state.value.estimatedStartTimesMs
            }
            _state.value = _state.value.copy(
                positionMs = position,
                durationMs = duration,
                isPlaying = player.isPlaying,
                estimatedStartTimesMs = estimates,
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
        // Paused/idle: queue, index and position unchanged since the last
        // write -- rewriting the whole queue JSON every tick is disk churn
        // for zero new information. Position moves while playing, so the
        // playing cadence is unchanged.
        val positionNow = player.currentPosition.coerceAtLeast(0)
        if (!force &&
            cachedQueueSignature == lastSavedSignature &&
            player.currentMediaItemIndex == lastSavedIndex &&
            positionNow == lastSavedPositionMs
        ) {
            lastSavedAtMs = now
            return
        }
        lastSavedAtMs = now
        lastSavedSignature = cachedQueueSignature
        lastSavedIndex = player.currentMediaItemIndex
        lastSavedPositionMs = positionNow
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


    // ------------------------------------------------------------------ autoplay

    /** Explicitly queued songs are the user's, never "recommendations". */
    private fun unmark(song: Song): Song =
        if (song.isRecommended) {
            song.copy(isRecommended = false, recommendationSeed = "")
        } else {
            song
        }

    private fun recordRecent(id: String) {
        if (id.isBlank()) return
        recentPlayedIds.remove(id)
        recentPlayedIds.addLast(id)
        while (recentPlayedIds.size > 50) recentPlayedIds.removeFirst()
    }

    /** Drop not-yet-played recommendations (repeat on / toggle off). */
    private fun pruneRecommendations(force: Boolean = false) {
        val player = controller ?: return
        if (!player.isConnected || player.mediaItemCount == 0) return
        val queue = (0 until player.mediaItemCount).map {
            SongMediaItem.toSong(player.getMediaItemAt(it))
        }
        val indices = if (force) {
            queue.indices.filter {
                it > player.currentMediaItemIndex && queue[it].isRecommended
            }
        } else {
            AutoplayPolicy.pruneIndices(queue, player.currentMediaItemIndex, player.repeatMode)
        }
        if (indices.isEmpty()) return
        indices.sortedDescending().forEach { player.removeMediaItem(it) }
        refresh(player, structural = true)
        saveQueueState(player, force = true)
    }

    /**
     * At the last queue item (repeat off, autoplay on), fetch similar
     * songs ahead of time and append them marked as recommendations, so
     * playback continues without a gap and the up-next bar already shows
     * what is coming. [force] is for explicit moments (toggle switched
     * on, next pressed at the end, queue already ended, retry).
     */
    private fun maybeAutoplayPrefetch(force: Boolean = false, playOnAppend: Boolean = false) {
        val player = controller ?: return
        if (!player.isConnected) return
        val settings = latestSettings ?: return
        // Listen-together queues are driven by the room, not autoplay.
        if (queueSource == "listen_together") return
        if (!AutoplayPolicy.shouldPrefetch(
                enabled = settings.autoplayRecommendations,
                repeatMode = player.repeatMode,
                hasNext = player.hasNextMediaItem(),
                playWhenReady = player.playWhenReady || force,
                queueSize = player.mediaItemCount,
            )
        ) {
            return
        }
        val seed = player.currentMediaItem?.let { SongMediaItem.toSong(it) } ?: return
        // A podcast episode queue is the show's episodes; appending song
        // radio recommendations after an episode is never what the
        // listener asked for.
        if (seed.isPodcastEpisode) return
        val seedKey = "${seed.id}:${player.mediaItemCount}"
        if (!force && seedKey == autoplayFailedKey) return
        if (autoplayJob?.isActive == true) {
            if (playOnAppend) autoplayPlayOnAppend = true
            return
        }
        if (playOnAppend) autoplayPlayOnAppend = true
        val generation = playGeneration
        val queue = (0 until player.mediaItemCount).map {
            SongMediaItem.toSong(player.getMediaItemAt(it))
        }
        val currentIndex = player.currentMediaItemIndex
        val recent = recentPlayedIds.toList()
        val source = queueSource
        autoplayJob = scope.launch {
            val picked = withContext(Dispatchers.IO) {
                fetchRecommendations(seed, queue, currentIndex, recent, source)
            }
            kotlinx.coroutines.currentCoroutineContext()
                .let { if (it[Job]?.isActive != true) return@launch }
            autoplayJob = null
            val exo = controller ?: return@launch
            if (generation != playGeneration ||
                latestSettings?.autoplayRecommendations != true ||
                exo.repeatMode != Player.REPEAT_MODE_OFF
            ) {
                autoplayPlayOnAppend = false
                return@launch
            }
            if (picked.isEmpty()) {
                onAutoplayFailed(exo, seedKey)
                return@launch
            }
            autoplayFailedKey = ""
            autoplayEndRetryKey = ""
            exo.addMediaItems(picked.map { SongMediaItem.fromSong(it) })
            Log.i("EuristicPlayback", "autoplay appended count=${picked.size} seed=${seed.id}")
            refresh(exo, structural = true)
            saveQueueState(exo, force = true)
            val shouldAdvance = autoplayPlayOnAppend ||
                (exo.playbackState == Player.STATE_ENDED && exo.playWhenReady)
            autoplayPlayOnAppend = false
            if (shouldAdvance && exo.hasNextMediaItem()) {
                exo.seekToNextMediaItem()
                exo.prepare()
                exo.play()
            }
        }
    }

    /**
     * Radio of the seed song first (theme/genre/mood matching); artist /
     * theme / dominant-artist searches only when the radio yields nothing
     * (e.g. a local seed). Empty result = failure, surfaced at queue end.
     */
    private suspend fun fetchRecommendations(
        seed: Song,
        queue: List<Song>,
        currentIndex: Int,
        recent: List<String>,
        source: String,
    ): List<Song> {
        if (!context.isOnline()) return emptyList()
        var candidates: List<Song> = emptyList()
        if (!seed.isLocal) {
            candidates = runCatching { innerTube.similarSongs(seed.id, 25) }
                .getOrDefault(emptyList())
        }
        if (candidates.isEmpty()) {
            for (query in AutoplayPolicy.fallbackQueries(seed, source, queue)) {
                candidates = runCatching { innerTube.search(query) }
                    .getOrDefault(emptyList())
                if (candidates.isNotEmpty()) break
            }
        }
        return AutoplayPolicy.pick(candidates, seed, queue, currentIndex, recent, source)
            .map {
                it.copy(
                    isRecommended = true,
                    recommendationSeed = AutoplayPolicy.reasonSeed(seed),
                )
            }
    }

    private fun onAutoplayFailed(player: MediaController, seedKey: String) {
        autoplayFailedKey = seedKey
        val atEnd = player.playbackState == Player.STATE_ENDED || autoplayPlayOnAppend
        autoplayPlayOnAppend = false
        Log.w("EuristicPlayback", "autoplay recommendations failed seedKey=$seedKey atEnd=$atEnd")
        // A prefetch failure mid-song stays silent; onQueueEnded retries
        // once, then stops with the clear message.
        if (atEnd) showAutoplayFailure(player)
    }

    private fun showAutoplayFailure(player: MediaController) {
        player.pause()
        _state.value = _state.value.copy(
            error = AutoplayPolicy.ERROR_CODE,
            resolving = false,
            buffering = false,
            isPlaying = false,
        )
    }

    /** Queue exhausted: continue with recommendations or stop clearly. */
    private fun onQueueEnded() {
        val player = controller ?: return
        if (latestSettings?.autoplayRecommendations != true) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.hasNextMediaItem()) return
        if (autoplayJob?.isActive == true) {
            autoplayPlayOnAppend = true
            return
        }
        val current = player.currentMediaItem?.let { SongMediaItem.toSong(it) } ?: return
        val key = "${current.id}:${player.mediaItemCount}"
        when {
            autoplayFailedKey == key && autoplayEndRetryKey != key -> {
                // Prefetch failed earlier; one last try at the real end.
                autoplayEndRetryKey = key
                autoplayFailedKey = ""
                maybeAutoplayPrefetch(force = true, playOnAppend = true)
            }
            autoplayFailedKey == key -> showAutoplayFailure(player)
            else -> maybeAutoplayPrefetch(force = true, playOnAppend = true)
        }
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
        autoplayJob?.cancel()
        autoplayPlayOnAppend = false
        autoplayFailedKey = ""
        autoplayEndRetryKey = ""
        val queued = songs.map(::unmark)
        _state.value = _state.value.copy(resolving = true, error = null, queueSource = source)
        withPlayer { player ->
            if (generation != playGeneration) return@withPlayer // superseded by a newer play()
            val items = queued.map { SongMediaItem.fromSong(it) }
            player.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), 0L)
            player.prepare()
            player.play()
            refresh(player, structural = true)
            saveQueueState(player, force = true)
            queued.getOrNull(startIndex.coerceIn(0, queued.lastIndex))?.let(::refreshQuality)
        }
    }

    fun playSong(song: Song, source: String = "") = play(listOf(song), 0, source)

    /** Index of [song] already waiting after the current item, or -1. */
    private fun waitingIndex(player: Player, song: Song): Int {
        if (latestSettings?.queuedSongAction !=
            com.app.euristic.data.QueuedSongAction.MOVE
        ) {
            return -1
        }
        for (i in player.currentMediaItemIndex + 1 until player.mediaItemCount) {
            if (player.getMediaItemAt(i).mediaId == song.id) return i
        }
        return -1
    }

    fun addToQueue(song: Song) {
        withPlayer { player ->
            val item = SongMediaItem.fromSong(unmark(song))
            val waiting = waitingIndex(player, song)
            when {
                player.mediaItemCount == 0 -> {
                    player.setMediaItem(item)
                    player.prepare()
                    player.play()
                }
                // "Lagu yang sudah menunggu: Pindahkan" — move the
                // waiting copy to the end instead of duplicating it.
                waiting >= 0 -> player.moveMediaItem(
                    waiting, player.mediaItemCount - 1,
                )
                else -> player.addMediaItem(item)
            }
            refresh(player, structural = true)
        }
    }

    fun playNext(song: Song) {
        withPlayer { player ->
            val item = SongMediaItem.fromSong(unmark(song))
            if (player.mediaItemCount == 0) {
                player.setMediaItem(item)
                player.prepare()
                player.play()
            } else {
                val nextIndex = (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount)
                val waiting = waitingIndex(player, song)
                if (waiting >= 0) {
                    player.moveMediaItem(waiting, nextIndex)
                } else {
                    player.addMediaItem(nextIndex, item)
                }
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
            syncVideoSession(playing = player.playWhenReady)
        }
    }

    /** Retry the current song from scratch (error banner action). */
    fun retryPlayback() {
        val song = _state.value.current ?: return
        if (_state.value.error == AutoplayPolicy.ERROR_CODE &&
            latestSettings?.autoplayRecommendations == true
        ) {
            _state.value = _state.value.copy(error = null, resolving = true)
            autoplayFailedKey = ""
            autoplayEndRetryKey = ""
            maybeAutoplayPrefetch(force = true, playOnAppend = true)
            return
        }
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

    fun next() = withPlayer { player ->
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        } else {
            maybeAutoplayPrefetch(force = true, playOnAppend = true)
        }
    }
    fun previous() = withPlayer { it.seekToPreviousMediaItem() }

    /**
     * Swipe-to-previous: always the previous track, never the
     * seekToPreviousMediaItem restart-current behaviour past ~3s (the
     * previewed artwork/title must be what actually starts). Respects
     * shuffle order + repeat via previousMediaItemIndex and preserves
     * playWhenReady (seekTo does not force play, unlike
     * seekToQueueIndex).
     */
    fun skipToPreviousTrack() = withPlayer { player ->
        val index = player.previousMediaItemIndex
        if (index >= 0) player.seekTo(index, 0L) else player.seekTo(0L)
    }
    fun seekTo(positionMs: Long) = withPlayer { player ->
        val target = positionMs.coerceAtLeast(0)
        player.seekTo(target)
        // Picture follows the seek now, not on the next 500ms tick
        // (paused ticks are 10s apart).
        syncVideoSession(targetMs = target)
    }

    fun seekToQueueIndex(index: Int) {
        withPlayer { player ->
            if (index in 0 until player.mediaItemCount) {
                player.seekTo(index, 0L)
                player.play()
                refresh(player, structural = true)
            }
        }
    }

    // Service class is @UnstableApi; referencing its command constant
    // here is safe (same pattern as connect()).
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    fun toggleShuffle() {
        withPlayer { player ->
            val enabling = !player.shuffleModeEnabled
            if (enabling &&
                latestSettings?.shuffleOrderMode ==
                com.app.euristic.data.ShuffleOrderMode.SMART
            ) {
                // Acak pintar: same-artist songs spread apart.
                // MediaController cannot set a ShuffleOrder, so the
                // service applies SmartShuffleOrder on its ExoPlayer and
                // enables shuffle there; the listener refreshes state
                // when the mode change lands. No local refresh/save here:
                // both would read the pre-command (shuffle off) state.
                player.sendCustomCommand(
                    SessionCommand(
                        EuristicPlaybackService.COMMAND_SMART_SHUFFLE,
                        Bundle.EMPTY,
                    ),
                    Bundle.EMPTY,
                )
            } else {
                player.shuffleModeEnabled = enabling
                refresh(player)
                saveQueueState(player, force = true)
            }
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
            syncVideoSession()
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
        // Restart so a sleeping idle loop picks the new setting up
        // now instead of at its next 10s wake.
        crossfadeJob?.cancel()
        crossfadeJob = null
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
        val effective = (baseVolume * sleepFadeFactor * crossfadeFactor * loudnessFactor)
            .coerceIn(0f, 1f)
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
                    // Idle (the default: crossfade off): wake every
                    // 10s, not 0.5Hz forever. Enabling crossfade
                    // restarts the loop immediately (setCrossfadeSeconds
                    // cancels the sleeping job), so no latency is added
                    // where the user can hear it.
                    delay(10_000)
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
        if (song.id != lastQualitySongId) {
            // Never show the previous song's bitrate on this one.
            _state.value = _state.value.copy(
                streamQualityLabel = "", streamQualityCode = "",
                streamBitrateBps = 0, streamItag = 0,
            )
        }
        val request = streamRequestProvider()
        if (!song.isLocal && downloadedFile(song) == null &&
            InnerTube.cachedStream(song.id, request.targetBps, request.capBps) == null &&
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
                        val stream = InnerTube.cachedStream(
                            song.id, request.targetBps, request.capBps,
                        ) ?: innerTube.resolveStream(song.id, request.targetBps, request.capBps)
                        com.app.euristic.data.SongAudioInfo(
                            codec = stream.codec,
                            mimeType = stream.mimeType,
                            bitrateBps = stream.bitrate,
                            sampleRateHz = stream.sampleRateHz,
                            qualityCode = stream.qualityCode,
                            qualityLabel = stream.qualityLabel,
                            durationMs = stream.durationMs,
                            isVideoAvailable = stream.isVideoAvailable,
                            itag = stream.itag,
                            loudnessDb = stream.loudnessDb,
                        )
                    }
                }.getOrNull()
            }
            if (_state.value.current?.id == song.id) {
                if (info != null) {
                    currentLoudnessDb = info.loudnessDb
                    loudnessFactor = StreamQuality.loudnessFactor(
                        latestSettings?.loudnessMode?.targetLufs, info.loudnessDb,
                    )
                    applyEffectiveVolume()
                    _state.value = _state.value.copy(
                        streamQualityLabel = info.qualityLabel,
                        streamQualityCode = info.qualityCode,
                        streamBitrateBps = info.bitrateBps,
                        streamItag = info.itag,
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

    /**
     * Attach the Now Playing surface to the picture session (never
     * to the audio player). Idempotent for the same surface, so the
     * UI may re-assert it on every recompose (inline <-> fullscreen
     * moves of the one shared surface).
     */
    fun attachVideoSurface(view: android.view.TextureView) {
        videoSurfaceRef = java.lang.ref.WeakReference(view)
        videoSession?.attachSurface(view)
        syncVideoSession()
    }

    fun detachVideoSurface(view: android.view.TextureView) {
        if (videoSurfaceRef?.get() === view) videoSurfaceRef = null
        videoSession?.detachSurface(view)
        // No surface: pause the decoder instead of rendering unseen.
        syncVideoSession()
    }

    fun setVideoEnabled(enabled: Boolean, userInitiated: Boolean = true) {
        if (!enabled) {
            // Audio tap: invalidate any in-flight resolve, stop the
            // picture, clear the latched error. The audio item is
            // never swapped, so position/play state/speed are
            // untouched by construction.
            videoApplyGeneration++
            videoWanted = false
            videoInFlightSongId = null
            videoFailedSongId = null
            videoPhaseSongId = null
            videoSession?.stop()
            _state.value = _state.value.copy(
                isVideoEnabled = false, videoNotice = null,
                videoWidth = 0, videoHeight = 0,
                videoFrameRendered = false,
                videoPhase = VideoPhase.OFF,
                videoError = null,
            )
            return
        }
        val song = _state.value.current ?: return
        videoWanted = true
        if (song.isLocal) {
            videoPhaseSongId = song.id
            videoFailedSongId = song.id
            _state.value = _state.value.copy(
                isVideoEnabled = false, isVideoAvailable = false,
                videoPhase = VideoPhase.ERROR,
                videoError = "video_unavailable",
                videoAvailability = VideoAvailability.UNAVAILABLE,
            )
            return
        }
        applyVideoForCurrent(song, userInitiated)
    }

    private fun rememberVideoAvailability(
        songId: String,
        availability: VideoAvailability,
    ) {
        if (availability == VideoAvailability.UNKNOWN) return
        videoAvailabilityBySong[songId] = availability
        while (videoAvailabilityBySong.size > 64) {
            videoAvailabilityBySong.remove(videoAvailabilityBySong.keys.first())
        }
    }

    /**
     * Check whether the current song/episode has a directly
     * playable video stream, BEFORE the Video button is shown.
     * Called when Now Playing opens / the song changes there; the
     * resolve warms the same cache the tap will use, so showing
     * the button and tapping it stay consistent. Songs and podcast
     * episodes share this path. A failed check (offline) stays
     * UNKNOWN and may re-check on the next visit.
     */
    fun checkVideoAvailability() {
        val song = _state.value.current ?: return
        if (song.isLocal) {
            rememberVideoAvailability(song.id, VideoAvailability.UNAVAILABLE)
            if (_state.value.videoAvailability != VideoAvailability.UNAVAILABLE) {
                _state.value = _state.value.copy(
                    videoAvailability = VideoAvailability.UNAVAILABLE,
                )
            }
            return
        }
        videoAvailabilityBySong[song.id]?.let { cached ->
            if (_state.value.videoAvailability != cached) {
                _state.value = _state.value.copy(videoAvailability = cached)
            }
            return
        }
        if (videoAvailabilityCheckSongId == song.id) return
        if (videoInFlightSongId == song.id) return
        videoAvailabilityCheckSongId = song.id
        scope.launch {
            val stream = runCatching {
                withContext(Dispatchers.IO) {
                    val request = streamRequestProvider()
                    innerTube.resolveStream(
                        song.id, request.targetBps, request.capBps,
                        wantVideo = true,
                        maxVideoHeight = VideoQualityPolicy.LADDER_MAX_HEIGHT,
                    )
                }
            }.getOrNull()
            if (videoAvailabilityCheckSongId == song.id) {
                videoAvailabilityCheckSongId = null
            }
            val availability =
                VideoPlaybackPolicy.availabilityFor(stream?.isVideo)
            rememberVideoAvailability(song.id, availability)
            if (_state.value.current?.id == song.id &&
                availability != VideoAvailability.UNKNOWN
            ) {
                _state.value = _state.value.copy(
                    videoAvailability = availability,
                    isVideoAvailable =
                        availability == VideoAvailability.AVAILABLE,
                )
            }
            Log.i("EuristicPlayback", "video availability song=${song.id} " +
                "podcast=${song.isPodcastEpisode} -> $availability")
        }
    }

    /**
     * Explicit "Coba lagi" from the latched error overlay: a real
     * retry with fresh stream links (the cached resolve is dropped
     * first), not a UI toggle. This and the Video pill are the only
     * ways a failed song retries; settings/auto never do.
     */
    fun retryVideo() {
        val song = _state.value.current ?: return
        InnerTube.invalidateStream(song.id)
        videoWanted = true
        applyVideoForCurrent(song, userInitiated = true)
    }

    /**
     * Start the muted picture for [song] at the position the song
     * has reached when the resolve lands (audio keeps playing
     * meanwhile, nothing is rewound or swapped). The session then
     * owns stage fallback (DASH ABR -> progressive step-downs) and
     * sync; this function owns the phase transitions around it:
     * LOADING once here, PLAYING on first frame, ERROR latched on
     * resolve failure or session exhaustion.
     */
    private fun applyVideoForCurrent(
        song: Song,
        userInitiated: Boolean,
    ) {
        val metered = context.isMeteredNetwork()
        if (!VideoQualityPolicy.autoStartAllowed(metered, userInitiated)) {
            // Auto-enable never burns metered data on video; intent
            // survives for Wi-Fi and no failure is latched (this is
            // a policy pause, not an error).
            return
        }
        if (!VideoPlaybackPolicy.shouldStart(
                songId = song.id,
                userInitiated = userInitiated,
                inFlightSongId = videoInFlightSongId,
                failedSongId = videoFailedSongId,
                phase = _state.value.videoPhase,
                phaseSongId = videoPhaseSongId,
            )
        ) {
            return
        }
        val quality = latestSettings?.videoQuality ?: _state.value.videoQuality
        val customHeight = latestSettings?.videoQualityHeight ?: 0
        val heightCap = VideoQualityPolicy.maxHeight(quality, metered, customHeight)
        lastEffectiveVideoCap = heightCap
        val generation = ++videoApplyGeneration
        videoInFlightSongId = song.id
        videoPhaseSongId = song.id
        if (userInitiated) videoFailedSongId = null
        // LOADING exactly once for this attempt. Resolving/buffering
        // toggles underneath never move the overlay again.
        _state.value = _state.value.copy(
            videoPhase = VideoPhase.LOADING,
            videoError = null,
            videoAttempt = _state.value.videoAttempt + 1,
            videoFrameRendered = false,
        )
        scope.launch {
            val stream = runCatching {
                withContext(Dispatchers.IO) {
                    val request = streamRequestProvider()
                    // Resolve the full ladder once; the ceiling is a
                    // track-selector constraint, not a resolve input,
                    // so quality/network changes never re-resolve.
                    innerTube.resolveStream(
                        song.id, request.targetBps, request.capBps, wantVideo = true,
                        maxVideoHeight = VideoQualityPolicy.LADDER_MAX_HEIGHT,
                    )
                }
            }.getOrNull()
            // Superseded by audio switch / track change / newer apply.
            if (generation != videoApplyGeneration) return@launch
            if (_state.value.current?.id != song.id) return@launch
            if (stream == null || !stream.isVideo) {
                // Real failure for this song+attempt: latch ERROR.
                // Audio keeps playing untouched; settings/auto will
                // not retry this song (shouldStart guard), only the
                // user's Coba lagi / Video tap or a new track will.
                videoInFlightSongId = null
                videoFailedSongId = song.id
                rememberVideoAvailability(song.id, VideoAvailability.UNAVAILABLE)
                _state.value = _state.value.copy(
                    isVideoEnabled = false,
                    // Auto-apply discovering "no video" is not an
                    // error to flash: the button simply does not
                    // exist for this song/episode and audio plays.
                    // Only an explicit tap (button was shown, then
                    // the stream vanished) latches the error overlay.
                    videoPhase = if (userInitiated) {
                        VideoPhase.ERROR
                    } else {
                        VideoPhase.OFF
                    },
                    videoError = if (userInitiated) "video_unavailable" else null,
                    videoAvailability = VideoAvailability.UNAVAILABLE,
                    availableVideoQualities = emptyList(),
                    isVideoAvailable = false,
                )
                Log.w("EuristicPlayback", "video unavailable song=${song.id} " +
                    "userInitiated=$userInitiated; latched error")
                return@launch
            }
            val player = controller
            val position = player?.currentPosition?.coerceAtLeast(0L)
                ?: _state.value.positionMs
            val initial = stream.videoRenditions
                .lastOrNull { it.height <= heightCap }
                ?: stream.videoRenditions.firstOrNull()
            Log.i("EuristicPlayback", "video on song=${song.id} " +
                "quality=$quality cap=${heightCap}p " +
                "ladder=${stream.videoRenditions.map { it.height }} " +
                "codecs=${stream.videoRenditions.map { it.codecs }.distinct()} " +
                "at=$position")
            rememberVideoAvailability(song.id, VideoAvailability.AVAILABLE)
            _state.value = _state.value.copy(
                videoAvailability = VideoAvailability.AVAILABLE,
                availableVideoQualities = VideoQualityPolicy.sourceQualities(
                    stream.videoRenditions.map {
                        Triple(it.height, it.qualityLabel, it.bitrate)
                    }.ifEmpty {
                        if (stream.height > 0) {
                            listOf(Triple(stream.height, "", 0))
                        } else {
                            emptyList()
                        }
                    },
                ),
                isVideoEnabled = true,
                isVideoAvailable = true,
                videoWidth = initial?.width ?: stream.width,
                videoHeight = initial?.height ?: stream.height,
                videoNotice = if (metered && quality.isAuto) {
                    "video_metered_lowres"
                } else {
                    null
                },
            )
            val session = videoSession()
            videoSurfaceRef?.get()?.let { session.attachSurface(it) }
            session.load(
                songId = song.id,
                stream = stream,
                cap = heightCap,
                autoQuality = quality.isAuto && customHeight == 0,
                startPositionMs = position,
                playing = (player?.playWhenReady == true) && session.hasSurface,
                speed = player?.playbackParameters?.speed ?: _state.value.speed,
            )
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
