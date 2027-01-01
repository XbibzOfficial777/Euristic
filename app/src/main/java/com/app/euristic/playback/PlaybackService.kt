package com.app.euristic.playback

import androidx.core.net.toUri

import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.app.euristic.MainActivity
import com.app.euristic.R
import com.app.euristic.data.DataSaverMode
import com.app.euristic.data.EuristicSettings
import com.app.euristic.data.StreamBitrateRequest
import com.app.euristic.data.VideoQualityPolicy
import com.app.euristic.data.InnerTube
import com.app.euristic.data.LibraryStore
import com.app.euristic.data.LocalLibrary
import com.app.euristic.data.RendererParser
import com.app.euristic.data.SettingsStore
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.data.downloadFileName
import com.app.euristic.lyrics.LyricsRepository
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.Http
import com.app.euristic.util.SecureStore
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isWifi
import com.app.euristic.util.isOnline
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Pure Android Auto search ranking + paging. Unit-tested. */
object AutoSearchRanking {
    fun score(song: Song, query: String): Int {
        val q = query.trim().lowercase()
        if (q.isBlank()) return 0
        val title = song.title.lowercase()
        val artist = song.artist.lowercase()
        val album = song.album.lowercase()
        return when {
            title == q -> 100
            title.startsWith(q) -> 80
            title.contains(q) -> 60
            artist == q -> 55
            artist.startsWith(q) -> 45
            artist.contains(q) -> 35
            album.contains(q) -> 20
            q.split(Regex("\\s+")).all { token -> title.contains(token) || artist.contains(token) } -> 15
            else -> 0
        }
    }

    /** Rank local + online results together; local copies win ties (offline-safe). */
    fun rank(local: List<Song>, online: List<Song>, query: String, limit: Int = 50): List<Song> {
        val byId = LinkedHashMap<String, Song>()
        local.forEach { byId[it.id] = it }
        online.forEach { if (!byId.containsKey(it.id)) byId[it.id] = it }
        return byId.values
            .map { it to score(it, query) }
            .filter { it.second > 0 || online.contains(it.first) }
            .sortedWith(
                compareByDescending<Pair<Song, Int>> { it.second }
                    .thenByDescending { it.first.isLocal }
                    .thenBy { it.first.title.lowercase() },
            )
            .take(limit)
            .map { it.first }
    }

    fun <T> page(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (items.isEmpty()) return emptyList()
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) {
            return if (page <= 0) items else emptyList()
        }
        val from = page.coerceAtLeast(0).toLong() * pageSize
        if (from >= items.size) return emptyList()
        val to = minOf(items.size.toLong(), from + pageSize).toInt()
        return items.subList(from.toInt(), to)
    }
}

/** Pure record-play policy: one history entry per genuine play instance. */
object PlaybackRecordPolicy {
    const val MIN_PLAY_MS = 10_000L

    fun shouldRecord(playedMs: Long, durationMs: Long, alreadyRecorded: Boolean): Boolean {
        if (alreadyRecorded) return false
        val threshold = if (durationMs > 0) minOf(MIN_PLAY_MS, durationMs / 2) else MIN_PLAY_MS
        return playedMs >= threshold.coerceAtLeast(1_000L)
    }
}

/**
 * Pure video-failure policy. Unit-tested; the service/controller map
 * these decisions onto item swaps. Decoder/format errors are
 * deterministic for a codec family — retrying the same family only
 * repeats the black screen — while IO errors may be transient.
 */
object VideoFallbackPolicy {
    /** Media3 PlaybackException decoding range (4000s). */
    fun isDecoderError(errorCode: Int): Boolean =
        errorCode in 4000..4999

    /**
     * First-frame watchdog: video mode with an attached surface, the
     * player wanting to play, and no rendered frame this long after
     * the swap means the picture path is broken (unparseable segment
     * index, decoder silently dropping frames) even though audio
     * advances. Long enough for a slow first segment on mobile data,
     * short enough that the user is not left staring at black.
     */
    const val FIRST_FRAME_TIMEOUT_MS = 12_000L

    fun firstFrameWatchdogDue(
        nowMs: Long,
        deadlineMs: Long,
        playWhenReady: Boolean,
        surfaceAttached: Boolean,
        frameRendered: Boolean,
    ): Boolean = deadlineMs > 0L && nowMs >= deadlineMs &&
        playWhenReady && surfaceAttached && !frameRendered
}

/**
 * Pure idle-polling policy. The service lives for hours in the background,
 * so every periodic loop must back off hard when there is nothing to do:
 * a 1 Hz wakeup that reads a file / parses a Song / hashes a cache key is
 * pure battery + main-thread cost when the feature is off or paused.
 * Unit-tested.
 */
object IdlePollPolicy {
    /** Lockscreen-lyric refresh cadence: 1 s only while a line can change. */
    fun lockscreenDelayMs(enabled: Boolean, playing: Boolean, hasItem: Boolean): Long =
        if (enabled && playing && hasItem) 1_000L else 10_000L

    /** Sleep timer: sleep in one stretch until the fade window opens. */
    fun sleepWaitMs(nowMs: Long, fadeStartMs: Long): Long =
        (fadeStartMs - nowMs).coerceAtLeast(0L)

    /**
     * Bound an in-memory cache map: drop arbitrary entries until at most
     * [maxEntries] remain. Returns how many were dropped. Callers keep the
     * just-inserted entry by trimming before insert or re-putting after.
     */
    fun <K, V> trimToMax(map: MutableMap<K, V>, maxEntries: Int): Int {
        if (maxEntries < 0 || map.size <= maxEntries) return 0
        var dropped = 0
        val iterator = map.keys.iterator()
        while (map.size > maxEntries && iterator.hasNext()) {
            val _ = iterator.next()
            iterator.remove()
            dropped++
        }
        return dropped
    }
}

/**
 * Pure lockscreen/notification button policy: which icon + label each
 * queue-mode state shows, and the repeat cycle order. Unit-tested; the
 * service only binds these to real [CommandButton]s. Overflow order is
 * repeat, shuffle, favorite: Android 13+ system media controls expose
 * exactly two overflow slots next to previous/play/next, so repeat and
 * shuffle (the queue modes the user asked for) land there, while the
 * heart still reaches expanded notifications, Android Auto secondary
 * slots and other controllers as the third preference.
 */
@androidx.media3.common.util.UnstableApi
object MediaButtonPolicy {
    /** Repeat cycle, identical to the in-app queue bar: off -> all -> one. */
    fun nextRepeatMode(current: Int): Int = when (current) {
        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }

    fun repeatIcon(repeatMode: Int): Int = when (repeatMode) {
        Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
        Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
        else -> CommandButton.ICON_REPEAT_OFF
    }

    fun repeatLabelRes(repeatMode: Int): Int = when (repeatMode) {
        Player.REPEAT_MODE_ALL -> R.string.media_repeat_all
        Player.REPEAT_MODE_ONE -> R.string.media_repeat_one
        else -> R.string.media_repeat_off
    }

    fun repeatDrawableRes(repeatMode: Int): Int = when (repeatMode) {
        Player.REPEAT_MODE_ALL -> R.drawable.ic_media_repeat
        Player.REPEAT_MODE_ONE -> R.drawable.ic_media_repeat_one
        else -> R.drawable.ic_media_repeat_off
    }

    fun shuffleIcon(shuffle: Boolean): Int =
        if (shuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF

    fun shuffleLabelRes(shuffle: Boolean): Int =
        if (shuffle) R.string.media_shuffle_on else R.string.media_shuffle_off

    fun shuffleDrawableRes(shuffle: Boolean): Int =
        if (shuffle) R.drawable.ic_media_shuffle else R.drawable.ic_media_shuffle_off

    fun favoriteIcon(liked: Boolean): Int =
        if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED

    fun favoriteDrawableRes(liked: Boolean): Int =
        if (liked) R.drawable.ic_media_heart else R.drawable.ic_media_heart_outline
}

/**
 * Euristic playback: foreground MediaLibraryService (mediaPlayback type).
 *
 * Queue items for YouTube songs are placeholders (`euristic://stream/<id>`);
 * a [ResolvingDataSource] resolves the expiring stream URL just-in-time on
 * the loader thread, with the videoId as cache key so the audio cache
 * survives URL expiry. Downloaded copies are substituted locally. Handles
 * Android Auto browse/search, custom commands, sleep timer, lockscreen
 * lyrics metadata, and background playback that is not killed on task removal.
 */
@androidx.media3.common.util.UnstableApi
class EuristicPlaybackService : MediaLibraryService() {
    private var mediaSession: MediaLibrarySession? = null
    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var library: LibraryStore
    private lateinit var innerTube: InnerTube
    private lateinit var lyricsRepository: LyricsRepository

    @Volatile private var streamRequest: StreamBitrateRequest =
        StreamBitrateRequest(targetBps = 160_000)
    @Volatile private var lastSettings: EuristicSettings? = null
    @Volatile private var artworkSizePx: Int = 720
    @Volatile private var lockscreenLyricsSetting: Boolean = false

    private var recordJob: Job? = null
    private var recordInstanceToken: Long = 0L
    private var sleepJob: Job? = null
    private var sleepTimerEndMs: Long = 0L
    private var lyricsJob: Job? = null
    private var lastLyricLine: String = ""
    // Per-song lockscreen lyric result: cached() re-hashes the song identity
    // (SHA-256) on every call, which must not run at 1 Hz for a whole song.
    private var lastLyricSongId: String = ""
    private var lastLyricResult: com.app.euristic.lyrics.LyricsResult? = null
    private var lastLyricMissAtMs: Long = 0L
    private var retryCount: Int = 0
    /** Persona UA per resolved videoId; DASH segment requests carry
     *  no headers of their own, so the data-source resolver stamps
     *  the UA of the song the segment belongs to (parsed from the
     *  segment URL). A single last-resolved UA raced with the next
     *  track's audio resolve / prefetch and stamped the wrong
     *  persona onto segments, which googlevideo then 403s. */
    private val videoUserAgentById = ConcurrentHashMap<String, String>()
    @Volatile private var lastVideoUserAgent: String = ""
    /** Songs whose DASH source already failed once and fell back to
     *  merging progressive parts; cleared when the track changes. */
    private val dashFallbackSongs = ConcurrentHashMap.newKeySet<String>()
    /** Client -> exclusion expiry (ms) per song. Exclusions expire:
     *  one transient network error used to ban the best client for
     *  that song for the whole service lifetime, degrading every
     *  later video attempt for it. */
    private val failedClients =
        ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    private val lastClientByVideo = ConcurrentHashMap<String, String>()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var lastMediaButtonsKey: String = ""
    private val searchCache = ConcurrentHashMap<String, List<Song>>()

    override fun onCreate() {
        super.onCreate()
        library = LibraryStore(this)
        lyricsRepository = LyricsRepository(this)
        val secureStore = SecureStore(this)
        innerTube = InnerTube(
            cookieProvider = { secureStore.get("ytm_cookie") },
            visitorDataProvider = { secureStore.get("ytm_visitor") },
        )
        observeSettings()

        val cache = PlaybackCache.get(this)
        val upstream = OkHttpDataSource.Factory(Http.client)
            .setUserAgent(Http.USER_AGENT)
        val cacheDataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val defaultDataSource = DefaultDataSource.Factory(this, cacheDataSource)
        val resolvingDataSource = ResolvingDataSource.Factory(defaultDataSource) { dataSpec ->
            resolveDataSpec(dataSpec)
        }
        // DASH segments are plain googlevideo URLs: give them the same
        // stable per-itag cache key and persona UA the progressive
        // parts get, so spans are shared between modes and segment
        // fetches are not rejected for a mismatched user-agent.
        val segmentDataSource = ResolvingDataSource.Factory(resolvingDataSource) { dataSpec ->
            val url = dataSpec.uri.toString()
            val cacheKey = VideoManifest.googleVideoCacheKey(url)
            if (cacheKey == null) {
                dataSpec
            } else {
                // Always override: the DASH chunk source may already
                // carry a key (representation/BaseURL identity), and
                // keeping it would skip both the stable per-itag
                // cache identity and the persona user-agent below,
                // so segments fetched with the app UA under an
                // expiring-URL key instead of the minted persona.
                val builder = dataSpec.buildUpon().setKey(cacheKey)
                val personaUa = VideoManifest.googleVideoVideoId(url)
                    ?.let { videoUserAgentById[it] }
                    ?: lastVideoUserAgent
                if (personaUa.isNotBlank()) {
                    builder.setHttpRequestHeaders(
                        mapOf("User-Agent" to personaUa),
                    )
                }
                builder.build()
            }
        }
        // Manifest URIs are served from a locally generated MPD (see
        // VideoManifest); everything else goes through the chain above.
        val videoDataSource = DataSource.Factory {
            VideoDataSource(segmentDataSource) { videoId -> videoManifestBytes(videoId) }
        }

        // Presisi: 32-bit float enables Media3 float output (the DAC's
        // final conversion stays the device's; UI says so). Read once at
        // service start, so a change applies from the next playback
        // session — also stated in the UI note.
        // No blocking read at service start: cached settings when a
        // collector already ran in this process, otherwise the
        // SharedPreferences mirror for the one construction-time flag
        // (float output). The old cold fallback runBlocking'd DataStore
        // up to 150 ms on the main thread. Video-quality params from a
        // cold start are applied by observeSettings' first emission
        // (or the lastSettings check after player creation below).
        val initialSettings = SettingsStore.cachedSettings
        // Media3 1.8: float output is a DefaultRenderersFactory flag
        // (there is no setAudioSinkFactory / DefaultAudioSink.Factory);
        // the factory passes it to DefaultAudioSink.Builder internally.
        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableAudioFloatOutput(
                SettingsStore.cachedPlaybackFloat32(this),
            )
        // Real ABR: adaptive track selection over the DASH ladder.
        // Downshift reacts to a draining buffer (shorter decrease
        // window than the default), upshift stays conservative so a
        // brief bandwidth spike does not bounce the rendition.
        val trackSelector = DefaultTrackSelector(
            this,
            AdaptiveTrackSelection.Factory(
                /* minDurationForQualityIncreaseMs= */ 10_000,
                /* maxDurationForQualityDecreaseMs= */ 15_000,
                /* minDurationToRetainAfterDiscardMs= */ 25_000,
                /* bandwidthFraction= */ 0.75f,
            ),
        )
        // Initial ABR estimate by network: OTOMATIS starts near its
        // ceiling on Wi-Fi and low on metered data, then the meter
        // takes over from real segment throughput.
        val bandwidthMeter = DefaultBandwidthMeter.Builder(this)
            .setInitialBitrateEstimate(
                if (isMeteredNetwork()) 700_000L else 4_000_000L,
            )
            .build()
        val exo = ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setMediaSourceFactory(
                VideoMediaSourceFactory(segmentDataSource, videoDataSource),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true, // handle audio focus
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player = exo
        // Settings may have emitted before the player existed
        // (observeSettings collects from before onCreate builds it, and
        // applyVideoTrackParams no-ops without a player); apply the
        // persisted video-quality ceiling now so the first DASH item
        // is already constrained (OTOMATIS metered cap included). An
        // emission after this point applies through the collector, so
        // the cold path needs no blocking read. All on the main
        // thread, so lastSettings cannot change mid-check.
        (lastSettings ?: initialSettings)?.let {
            applyVideoTrackParams(it, isMeteredNetwork())
        }

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        mediaSession = MediaLibrarySession.Builder(this, exo, LibraryCallback())
            .setSessionActivity(sessionActivity)
            .build()
        publishSessionExtras(exo.audioSessionId)
        refreshMediaButtons(force = true)
        observeFavoritesForMediaButtons()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notification_channel_playback)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_notification)
        setMediaNotificationProvider(notificationProvider)

        exo.addListener(playerListener)
        registerNetworkCallback()
        registerAudioDeviceCallback()
        startLockscreenLyricsLoop()
    }

    private fun <T> asyncFuture(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        scope.launch {
            try {
                future.set(block())
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }

    private fun observeSettings() {
        scope.launch {
            val _ = runCatching {
                SettingsStore(this@EuristicPlaybackService).settings.collect { settings ->
                    lastSettings = settings
                    applyNetworkPolicy(settings)
                    applyPlaybackPrefs(settings)
                    lockscreenLyricsSetting = settings.lyricsLockscreen
                }
            }
        }
    }

    /**
     * Recompute the effective bitrate request/artwork size from the
     * current network. Called on settings changes AND network changes,
     * so moving Wi-Fi -> metered mobile engages the data-saver cap for
     * the next resolve without waiting for a settings edit.
     */
    private fun applyNetworkPolicy(settings: EuristicSettings) {
        // ExoPlayer is main-thread only. Network callbacks are
        // registered on the main handler below, but keep this guard
        // so no future caller can crash the process from a binder /
        // connectivity thread (KVM 52278779301: FATAL EXCEPTION
        // ConnectivityThread in applyVideoTrackParams).
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { applyNetworkPolicy(settings) }
            return
        }
        val metered = isMeteredNetwork()
        streamRequest = DataSaverPolicy.qualityRequest(
            settings, metered, isWifi(),
        )
        artworkSizePx = DataSaverPolicy.artworkSizePx(settings.dataSaver, metered)
        if (settings.dataSaver == DataSaverMode.ON) artworkSizePx = 256
        applyVideoTrackParams(settings, metered)
    }

    /**
     * Map the video-quality choice onto the track selector. This is
     * the live ABR control: changing quality in Settings or on the
     * Now Playing card, or flipping Wi-Fi<->metered under OTOMATIS,
     * re-constrains the ladder in place — no item swap, no position
     * loss, the selector down/upshifts at the next segment boundary.
     */
    private fun applyVideoTrackParams(settings: EuristicSettings, metered: Boolean) {
        val exo = player ?: return
        val maxHeight = VideoQualityPolicy.maxHeight(
            settings.videoQuality, metered, settings.videoQualityHeight,
        )
        val minHeight = VideoQualityPolicy.minHeight(
            settings.videoQuality, settings.videoQualityHeight,
        )
        val current = exo.trackSelectionParameters
        if (current.maxVideoHeight == maxHeight && current.minVideoHeight == minHeight) {
            return
        }
        exo.trackSelectionParameters = current.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            .setMinVideoSize(0, minHeight)
            .build()
        Log.i(TAG, "video quality=${settings.videoQuality} metered=$metered " +
            "maxHeight=$maxHeight minHeight=$minHeight")
    }

    /** Clients currently excluded for [videoId] (expiry-aware). */
    private fun excludedClients(videoId: String): Set<String> {
        val entries = failedClients[videoId] ?: return emptySet()
        val now = System.currentTimeMillis()
        entries.entries.removeAll { it.value <= now }
        if (entries.isEmpty()) failedClients.remove(videoId, entries)
        return entries.keys.toSet()
    }

    /**
     * Record which client/persona minted [videoId]'s stream, and
     * clear its failure exclusions: a successful resolve proves the
     * song is playable again, so the next cache expiry may retry
     * the best client instead of staying on a fallback persona.
     */
    private fun rememberStreamPersona(
        videoId: String,
        stream: InnerTube.StreamInfo,
    ) {
        IdlePollPolicy.trimToMax(lastClientByVideo, 256)
        lastClientByVideo[videoId] = stream.clientName
        if (stream.userAgent.isNotBlank()) {
            IdlePollPolicy.trimToMax(videoUserAgentById, 256)
            videoUserAgentById[videoId] = stream.userAgent
            lastVideoUserAgent = stream.userAgent
        }
        failedClients.remove(videoId)
    }

    /**
     * Generated DASH manifest for [videoId], resolved on the loader
     * thread through the same cached resolve the controller used to
     * enable video (full ladder; ceilings live in the track selector).
     * Throws when the stream has no ranged ladder, which the error
     * path turns into the merging-progressive fallback.
     */
    private fun videoManifestBytes(videoId: String): ByteArray {
        val excluded = excludedClients(videoId)
        val stream = try {
            runBlocking {
                withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                    innerTube.resolveStream(
                        videoId,
                        streamRequest.targetBps,
                        streamRequest.capBps,
                        wantVideo = true,
                        excludedClients = excluded,
                        maxVideoHeight = VideoQualityPolicy.LADDER_MAX_HEIGHT,
                    )
                }
            }
        } catch (e: Exception) {
            throw IOException(e.message ?: "stream_unavailable", e)
        } ?: throw IOException("stream_resolve_timeout")
        rememberStreamPersona(videoId, stream)
        val manifest = VideoManifest.build(stream)
            ?: throw IOException("video_no_adaptive_ladder")
        Log.i(TAG, "video manifest video=$videoId client=${stream.clientName} " +
            "renditions=${stream.videoRenditions.size} heights=" +
            stream.videoRenditions.joinToString(",") { it.height.toString() } +
            " audioItag=${stream.manifestAudioRendition?.itag} " +
            "durationMs=${stream.durationMs}")
        return manifest.toByteArray(Charsets.UTF_8)
    }

    /**
     * Live-apply the Pemutaran choices that Media3 supports at runtime:
     * Rapat = skip-silence (tight gapless), other-app audio = audio
     * focus handling on/off, USB DAC preference = preferred device.
     */
    private fun applyPlaybackPrefs(settings: EuristicSettings) {
        val exo = player ?: return
        val _ = runCatching {
            exo.skipSilenceEnabled =
                settings.betweenSongs == com.app.euristic.data.BetweenSongs.TIGHT
            exo.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                // Tetap putar: don't let another app's audio duck/pause
                // us. Jeda: standard focus handling pauses/ducks.
                settings.otherAppAudio ==
                    com.app.euristic.data.OtherAppAudio.PAUSE,
            )
            exo.setPreferredAudioDevice(
                if (settings.preferUsbDac) usbOutputDevice() else null,
            )
        }
    }

    private fun usbOutputDevice(): AudioDeviceInfo? = runCatching {
        getSystemService(AudioManager::class.java)
            ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            }
    }.getOrNull()

    /**
     * Bluetooth/USB connect events: "Saat Bluetooth tersambung: Putar"
     * resumes a paused queue; "Utamakan DAC USB" routes to the DAC as
     * soon as it appears. Tunggu/off do nothing (honest no-op choice).
     */
    private fun registerAudioDeviceCallback() {
        val am = getSystemService(AudioManager::class.java) ?: return
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
                val settings = lastSettings ?: return
                val exo = player ?: return
                val _ = runCatching {
                    if (settings.preferUsbDac) {
                        addedDevices.firstOrNull {
                            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                                it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
                        }?.let { exo.setPreferredAudioDevice(it) }
                    }
                    val bluetoothAdded = addedDevices.any {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            it.type == 26 || // TYPE_BLE_HEADSET (API 31)
                            it.type == 27 // TYPE_BLE_SPEAKER (API 31)
                    }
                    if (bluetoothAdded &&
                        settings.bluetoothAction ==
                        com.app.euristic.data.BluetoothAction.PLAY &&
                        exo.mediaItemCount > 0 && !exo.isPlaying
                    ) {
                        exo.play()
                    }
                }
            }
        }
        audioDeviceCallback = callback
        // Explicit main handler: the callback touches ExoPlayer,
        // which must only be accessed on the main thread.
        val _ = runCatching {
            am.registerAudioDeviceCallback(
                callback, Handler(Looper.getMainLooper()),
            )
        }
    }

    private fun publishSessionExtras(audioSessionId: Int) {
        mediaSession?.setSessionExtras(
            Bundle().apply {
                putInt("audioSessionId", audioSessionId)
                putLong("sleepTimerEndMs", sleepTimerEndMs)
            },
        )
    }

    /**
     * Placeholder resolution on the loader thread. Downloaded files win over
     * the network; otherwise the stream URL is resolved (and probed) via
     * InnerTube with the videoId pinned as the cache key.
     */
    private fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        val isVideoPart = uri.scheme == SongMediaItem.VIDEO_PART_SCHEME
        val isAudioPart = uri.scheme == SongMediaItem.AUDIO_PART_SCHEME
        if (uri.scheme != SongMediaItem.PLACEHOLDER_SCHEME && !isVideoPart && !isAudioPart) {
            return dataSpec
        }
        // Video part URIs are eurvideo://stream/<videoId>/<heightCap>;
        // audio/plain placeholders are eur[audio]://stream/<videoId>.
        val segments = uri.pathSegments
        val videoId = segments.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: throw IOException("stream_unavailable")
        val heightCap = segments.getOrNull(2)?.toIntOrNull()
            ?: InnerTube.DEFAULT_MAX_VIDEO_HEIGHT
        val downloaded = File(File(filesDir, "downloads"), downloadFileName(videoId))
        if (!isVideoPart && !isAudioPart && downloaded.exists() && downloaded.length() > 0) {
            return dataSpec.buildUpon()
                .setUri(Uri.fromFile(downloaded))
                .setKey("euristic:download:$videoId")
                .build()
        }
        val excluded = excludedClients(videoId)
        val stream = try {
            runBlocking {
                withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                    innerTube.resolveStream(
                        videoId,
                        streamRequest.targetBps,
                        streamRequest.capBps,
                        wantVideo = isVideoPart || isAudioPart,
                        excludedClients = excluded,
                        // Full ladder: one cache entry shared with the
                        // controller resolve and the DASH manifest;
                        // the ceiling picks the part below.
                        maxVideoHeight = VideoQualityPolicy.LADDER_MAX_HEIGHT,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "resolve failed video=$videoId excluded=$excluded code=${e.message}")
            throw IOException(e.message ?: "stream_unavailable", e)
        } ?: throw IOException("stream_resolve_timeout")
        rememberStreamPersona(videoId, stream)
        // The video part of a merging source reads the adaptive
        // video-only URL (or the muxed URL when that is all the server
        // offered); the audio part and plain items read the audio URL.
        // Both parts resolve through the same cached resolveStream call.
        // Merging fallback part: tallest ladder rendition at or under
        // the item's ceiling (smallest above it only when the source
        // offers nothing lower), else the resolved video part.
        val videoPart = if (isVideoPart) {
            stream.videoRenditions.lastOrNull { it.height <= heightCap }
                ?: stream.videoRenditions.firstOrNull()
        } else {
            null
        }
        val partUrl = when {
            videoPart != null -> videoPart.url
            isVideoPart -> stream.videoUrl.ifBlank { stream.url }
            else -> stream.url
        }
        if (partUrl.isBlank()) throw IOException("video_unavailable")
        val partItag = when {
            videoPart != null && videoPart.itag != 0 -> videoPart.itag
            isVideoPart && stream.videoItag != 0 -> stream.videoItag
            else -> stream.itag
        }
        val builder = dataSpec.buildUpon()
            .setUri(partUrl.toUri())
            // Cache identity includes the actual format: a quality switch
            // must never be served the previous format's cached spans
            // (different codec/bitrate), while switching back reuses them.
            .setKey(
                if (partItag != 0) "euristic:yt:$videoId:$partItag"
                else "euristic:yt:$videoId:${streamRequest.targetBps}",
            )
        if (stream.userAgent.isNotBlank()) {
            // googlevideo URLs are minted per client persona; fetch with the
            // same user-agent that resolved them.
            builder.setHttpRequestHeaders(mapOf("User-Agent" to stream.userAgent))
        }
        return builder.build()
    }

    private val playerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            // EQ must always attach to the live session id.
            publishSessionExtras(audioSessionId)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            retryCount = 0
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                // A genuinely new track may try DASH again; our own
                // fallback swap (playlist-changed) must not clear this.
                dashFallbackSongs.clear()
            }
            lastLyricLine = ""
            scheduleRecordPlay(mediaItem, reason)
            updateWidget()
            // Heart state is per-song.
            refreshMediaButtons()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            // Covers in-app queue-bar changes too: lockscreen follows app.
            refreshMediaButtons()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            refreshMediaButtons()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateWidget()
            // Wake the lockscreen loop out of its idle backoff so the
            // first lyric line is not up to 10 s late after pressing play.
            startLockscreenLyricsLoop()
            if (isPlaying) {
                player?.currentMediaItem?.let { scheduleRecordPlay(it, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            retryAfterError(error)
        }
    }

    /**
     * Re-resolve retries with client escalation: each failure drops the
     * cached URL and excludes the client that minted it, so the next attempt
     * resolves through a different InnerTube client instead of replaying the
     * same broken URL. Gives up after [MAX_STREAM_RETRIES] so the UI error
     * surface (with its own retry button) takes over.
     */
    /**
     * Honest video-failure record for Pengaturan > Diagnostik: what
     * actually happened to the picture path (DASH->merging, decoder
     * ->audio, no first frame), with the real Media3 error code.
     * Same no-URL/no-token contract as stream attempts.
     */
    private fun recordVideoDiagnostic(videoId: String, outcome: String, errorCode: Int) {
        InnerTube.recordAttempt(
            InnerTube.StreamAttempt(
                atMs = System.currentTimeMillis(),
                videoId = videoId,
                client = "VIDEO",
                outcome = outcome,
                detail = if (errorCode != 0) "media3=$errorCode" else "",
            ),
        )
    }

    private fun retryAfterError(error: PlaybackException) {
        val exo = player ?: return
        val item = exo.currentMediaItem ?: return
        val song = SongMediaItem.toSong(item)
        Log.w(TAG, "player error code=${error.errorCode} video=${song.id} " +
            "client=${lastClientByVideo[song.id]} retry=$retryCount")
        if (song.isLocal) return
        // A DASH source that fails (manifest/segment rejection) falls
        // back once to merging the progressive audio+video parts at
        // the same position, so video mode degrades instead of dying;
        // only a failure of that fallback enters the generic retry.
        val currentUri = item.localConfiguration?.uri
        if (currentUri?.scheme == SongMediaItem.VIDEO_ITEM_SCHEME &&
            dashFallbackSongs.add(song.id)
        ) {
            val position = exo.currentPosition.coerceAtLeast(0)
            val wasPlaying = exo.playWhenReady
            val cap = currentUri.pathSegments.getOrNull(2)?.toIntOrNull()
                ?: InnerTube.DEFAULT_MAX_VIDEO_HEIGHT
            Log.w(TAG, "dash failed video=${song.id} code=${error.errorCode}; " +
                "falling back to merging parts at=$position")
            recordVideoDiagnostic(
                song.id, "video_dash_fallback_merging", error.errorCode,
            )
            exo.replaceMediaItem(
                exo.currentMediaItemIndex,
                SongMediaItem.fromSong(song, mergeVideoHeightCap = cap),
            )
            exo.seekTo(exo.currentMediaItemIndex, position)
            exo.prepare()
            if (wasPlaying) exo.play()
            return
        }
        // Decoder/format failure on the merging (or muxed) video
        // item: re-resolving the same codec family would black-screen
        // again, so degrade honestly to audio at the same position.
        // The controller sees the placeholder scheme for the song it
        // put in video mode and flips the toggle back with the
        // video-unavailable notice; diagnostics keep the real code.
        if ((currentUri?.scheme == SongMediaItem.VIDEO_MERGE_SCHEME ||
                currentUri?.scheme == "https" || currentUri?.scheme == "http") &&
            VideoFallbackPolicy.isDecoderError(error.errorCode)
        ) {
            val position = exo.currentPosition.coerceAtLeast(0)
            val wasPlaying = exo.playWhenReady
            Log.w(TAG, "video decoder failed video=${song.id} " +
                "code=${error.errorCode}; falling back to audio at=$position")
            recordVideoDiagnostic(
                song.id, "video_decoder_fallback_audio", error.errorCode,
            )
            exo.replaceMediaItem(
                exo.currentMediaItemIndex,
                SongMediaItem.fromSong(song),
            )
            exo.seekTo(exo.currentMediaItemIndex, position)
            exo.prepare()
            if (wasPlaying) exo.play()
            return
        }
        if (retryCount >= MAX_STREAM_RETRIES) return
        retryCount++
        lastClientByVideo[song.id]?.let { client ->
            IdlePollPolicy.trimToMax(failedClients, 256)
            failedClients.getOrPut(song.id) { ConcurrentHashMap() }[client] =
                System.currentTimeMillis() + FAILED_CLIENT_EXCLUSION_MS
            Log.w(TAG, "excluding client=$client video=${song.id} " +
                "for ${FAILED_CLIENT_EXCLUSION_MS / 60_000}min")
        }
        InnerTube.invalidateStream(song.id)
        val position = exo.currentPosition.coerceAtLeast(0)
        val wasPlaying = exo.playWhenReady
        scope.launch {
            delay(400)
            if (player?.currentMediaItem?.mediaId != song.id) return@launch
            exo.seekTo(exo.currentMediaItemIndex, position)
            exo.prepare()
            if (wasPlaying) exo.play()
        }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: android.net.NetworkCapabilities,
            ) {
                // Metered state may have flipped (Wi-Fi <-> mobile):
                // refresh the data-saver cap for the next resolve.
                lastSettings?.let { applyNetworkPolicy(it) }
            }

            override fun onLost(network: Network) {
                lastSettings?.let { applyNetworkPolicy(it) }
            }

            override fun onAvailable(network: Network) {
                // Network returned: one retry if playback died while offline.
                scope.launch {
                    val exo = player ?: return@launch
                    if (exo.playerError != null && exo.playWhenReady) {
                        retryCount = 0
                        exo.currentMediaItem?.let {
                            InnerTube.invalidateStream(it.mediaId)
                        }
                        val position = exo.currentPosition.coerceAtLeast(0)
                        exo.seekTo(exo.currentMediaItemIndex, position)
                        exo.prepare()
                        exo.play()
                    }
                }
            }
        }
        networkCallback = callback
        // Main handler is load-bearing: without it callbacks arrive
        // on ConnectivityThread and applyNetworkPolicy touching
        // ExoPlayer crashes the whole process.
        val _ = runCatching {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().build(), callback,
                Handler(Looper.getMainLooper()),
            )
        }
    }

    /**
     * Record a play only after genuine playback (≥10s or half the track), once
     * per item instance — repeat-one and same-song-next each count as a new
     * instance, seeks/skips before the threshold do not. History `playedAt`
     * (local epoch) is what the streak calculation groups by local day.
     */
    private fun scheduleRecordPlay(mediaItem: MediaItem?, reason: Int) {
        val song = mediaItem?.let { SongMediaItem.toSong(it) } ?: return
        if (song.id.isBlank()) return
        val token = ++recordInstanceToken
        recordJob?.cancel()
        recordJob = scope.launch {
            var playedMs = 0L
            var lastPosition = player?.currentPosition ?: 0L
            var recorded = false
            while (!recorded) {
                delay(1000)
                val exo = player ?: return@launch
                if (token != recordInstanceToken) return@launch
                if (exo.currentMediaItem?.mediaId != song.id) return@launch
                // User-paused or queue ended: played time cannot grow, so
                // stop waking every second forever. Resume reschedules via
                // onIsPlayingChanged (same reset semantics as before);
                // buffering keeps playWhenReady=true and keeps polling.
                if (!exo.playWhenReady ||
                    exo.playbackState == Player.STATE_ENDED
                ) {
                    return@launch
                }
                val position = exo.currentPosition
                if (exo.isPlaying) {
                    val delta = position - lastPosition
                    if (delta in 0..2000) playedMs += delta
                }
                lastPosition = position
                val duration = exo.duration.takeIf { it > 0 } ?: song.durationMs
                if (PlaybackRecordPolicy.shouldRecord(playedMs, duration, recorded)) {
                    recorded = true
                    launch(Dispatchers.IO) { library.recordPlay(song) }
                }
            }
        }
    }

    private fun updateWidget() {
        val exo = player
        val song = exo?.currentMediaItem?.let { SongMediaItem.toSong(it) }
        sendBroadcast(
            Intent(this, com.app.euristic.widget.EuristicWidgetControlReceiver::class.java)
                .setAction("com.app.euristic.widget.UPDATE")
                .putExtra("songId", song?.id.orEmpty())
                .putExtra("title", song?.title.orEmpty())
                .putExtra("artist", song?.artist.orEmpty())
                .putExtra("artworkUrl", song?.artworkUrl.orEmpty())
                .putExtra("isPlaying", exo?.isPlaying == true),
        )
    }

    // ------------------------------------------------- media buttons

    /**
     * Lockscreen / notification / Auto buttons beyond prev-play-next:
     * repeat (off/all/one), shuffle (on/off) and favorite heart, each
     * showing its current state via icon + localized display name.
     * Predefined Media3 icons let SystemUI render its own glyphs;
     * [CommandButton.Builder.setCustomIconResId] vectors are the
     * fallback for the pre-Android-13 notification and OEM surfaces
     * without the predefined icon. Repeat/shuffle take the two
     * overflow slots Android 13+ shows; the heart is third and also
     * claims the back-secondary slot surfaces like Android Auto use.
     */
    private fun mediaButtons(): List<CommandButton> {
        val exo = player
        val repeatMode = exo?.repeatMode ?: Player.REPEAT_MODE_OFF
        val shuffle = exo?.shuffleModeEnabled == true
        val songId = exo?.currentMediaItem?.mediaId.orEmpty()
        val liked = songId.isNotBlank() && library.isFavorite(songId)
        return listOf(
            CommandButton.Builder(MediaButtonPolicy.repeatIcon(repeatMode))
                .setDisplayName(getString(MediaButtonPolicy.repeatLabelRes(repeatMode)))
                .setCustomIconResId(MediaButtonPolicy.repeatDrawableRes(repeatMode))
                .setSessionCommand(SessionCommand(COMMAND_CYCLE_REPEAT, Bundle.EMPTY))
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
                .build(),
            CommandButton.Builder(MediaButtonPolicy.shuffleIcon(shuffle))
                .setDisplayName(getString(MediaButtonPolicy.shuffleLabelRes(shuffle)))
                .setCustomIconResId(MediaButtonPolicy.shuffleDrawableRes(shuffle))
                .setSessionCommand(SessionCommand(COMMAND_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build(),
            CommandButton.Builder(MediaButtonPolicy.favoriteIcon(liked))
                .setDisplayName(getString(if (liked) R.string.unfavorite else R.string.favorite))
                .setCustomIconResId(MediaButtonPolicy.favoriteDrawableRes(liked))
                .setSessionCommand(SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY))
                .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
                .setEnabled(songId.isNotBlank())
                .build(),
        )
    }

    /** Broadcast new button states only when something actually changed. */
    private fun refreshMediaButtons(force: Boolean = false) {
        val session = mediaSession ?: return
        val exo = player
        val songId = exo?.currentMediaItem?.mediaId.orEmpty()
        val key = listOf(
            exo?.repeatMode ?: Player.REPEAT_MODE_OFF,
            exo?.shuffleModeEnabled == true,
            songId,
            songId.isNotBlank() && library.isFavorite(songId),
        ).joinToString("|")
        if (!force && key == lastMediaButtonsKey) return
        lastMediaButtonsKey = key
        session.setMediaButtonPreferences(mediaButtons())
    }

    /**
     * Heart toggled in-app (or merged by account sync) must flip the
     * lockscreen heart too. LibraryStore is a process-wide singleton,
     * so this flow is the same one the UI collects.
     */
    private fun observeFavoritesForMediaButtons() {
        scope.launch {
            library.favorites.collect { refreshMediaButtons() }
        }
    }

    // ---------------------------------------------------------- sleep timer

    /** Service-side sleep timer so it survives the UI process being killed. */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            sleepTimerEndMs = 0L
            player?.volume = 1f
            publishSessionExtras(player?.audioSessionId ?: 0)
            return
        }
        val end = System.currentTimeMillis() + minutes.coerceIn(1, 24 * 60) * 60_000L
        sleepTimerEndMs = end
        publishSessionExtras(player?.audioSessionId ?: 0)
        sleepJob = scope.launch {
            val fadeStart = end - 10_000L
            // One stretch until the fade window (was: 1 Hz polling for up
            // to 24 h). Cancellation via sleepJob still interrupts delay().
            delay(IdlePollPolicy.sleepWaitMs(System.currentTimeMillis(), fadeStart))
            var step = 0
            while (step < 20 && System.currentTimeMillis() < end) {
                step++
                player?.volume = 1f - step / 20f
                delay(500)
            }
            player?.pause()
            player?.volume = 1f
            sleepTimerEndMs = 0L
            publishSessionExtras(player?.audioSessionId ?: 0)
            updateWidget()
        }
    }

    // ---------------------------------------------------------- lockscreen lyrics

    /**
     * Lockscreen lyrics the legitimate way: the current lyric line becomes the
     * media metadata subtitle/artist line of the notification + lockscreen
     * controls. No overlay is forced. Original artist is preserved in extras.
     */
    private fun startLockscreenLyricsLoop() {
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            while (true) {
                // 1 Hz only while a lyric line can actually change; the
                // disabled/paused/idle service wakes every 10 s instead.
                // Toggling the setting forces an immediate refresh via
                // COMMAND_REFRESH_LOCKSCREEN_LYRICS, so no latency is added
                // where the user can see it.
                val exo = player
                val enabled = lockscreenLyricsSetting ||
                    PlaybackFlags.lyricsLockscreen(this@EuristicPlaybackService)
                delay(
                    IdlePollPolicy.lockscreenDelayMs(
                        enabled = enabled,
                        playing = exo?.isPlaying == true,
                        hasItem = exo?.currentMediaItem != null,
                    ),
                )
                val _ = runCatching { updateLockscreenLyric() }
            }
        }
    }

    private fun updateLockscreenLyric() {
        val exo = player ?: return
        val item = exo.currentMediaItem ?: return
        val enabled = lockscreenLyricsSetting || PlaybackFlags.lyricsLockscreen(this)
        // Cheap exit before parsing the Song: feature off and nothing to
        // clear from the metadata (the common background state).
        if (!enabled && lastLyricLine.isEmpty()) return
        if (enabled && !exo.isPlaying && lastLyricLine.isEmpty()) return
        val song = SongMediaItem.toSong(item)
        val line = if (enabled && exo.isPlaying) {
            lockscreenLyricsFor(song)
                ?.lineAt(exo.currentPosition)?.text.orEmpty()
        } else {
            ""
        }
        if (line == lastLyricLine) return
        lastLyricLine = line
        val index = exo.currentMediaItemIndex
        if (index !in 0 until exo.mediaItemCount) return
        val current = exo.getMediaItemAt(index)
        if (current.mediaId != song.id) return
        val metadata = current.mediaMetadata.buildUpon()
            .setArtist(if (line.isNotBlank()) line else song.artist)
            .setSubtitle(line.ifBlank { null })
            .setDescription(line.ifBlank { null })
            .build()
        // Same URI + same mediaId: metadata-only replace, playback continues.
        exo.replaceMediaItem(index, current.buildUpon().setMediaMetadata(metadata).build())
    }

    /** Memory-cached lyrics for [song], re-asked at most every 30 s on a miss. */
    private fun lockscreenLyricsFor(
        song: Song,
    ): com.app.euristic.lyrics.LyricsResult? {
        if (song.id == lastLyricSongId) {
            lastLyricResult?.let { return it }
            if (System.currentTimeMillis() - lastLyricMissAtMs < 30_000L) return null
        }
        val result = lyricsRepository.cached(song)
        lastLyricSongId = song.id
        lastLyricResult = result
        if (result == null) lastLyricMissAtMs = System.currentTimeMillis()
        return result
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val exo = player
        // "Saat aplikasi ditutup: Hentikan musik" stops even mid-song;
        // Tetap putar keeps the foreground service alive (below).
        if (lastSettings?.appClosedAction ==
            com.app.euristic.data.AppClosedAction.STOP
        ) {
            exo?.let { saveQueueState(it); it.pause() }
            stopSelf()
            return
        }
        if (exo == null || exo.mediaItemCount == 0 || !exo.playWhenReady) {
            exo?.let { saveQueueState(it) }
            stopSelf()
        }
        // Otherwise keep the foreground service alive: background playback
        // must not be killed when the task is swiped away.
    }

    private fun persistedQueue(exo: ExoPlayer): PersistedQueue? {
        if (exo.mediaItemCount == 0) return null
        val songs = (0 until exo.mediaItemCount).map { SongMediaItem.toSong(exo.getMediaItemAt(it)) }
        return PersistedQueue(
            songs = songs,
            index = exo.currentMediaItemIndex.coerceAtLeast(0),
            positionMs = exo.currentPosition.coerceAtLeast(0),
            shuffle = exo.shuffleModeEnabled,
            repeatMode = exo.repeatMode,
            speed = exo.playbackParameters.speed,
            pitch = exo.playbackParameters.pitch,
        )
    }

    /** Synchronous: onDestroy/onTaskRemoved must land before scope cancel. */
    private fun saveQueueState(exo: ExoPlayer) {
        persistedQueue(exo)?.let { QueueStateStore.save(this, it) }
    }

    /** Tap handlers: snapshot on the player thread, write JSON on IO. */
    private fun saveQueueStateAsync(exo: ExoPlayer) {
        val queue = persistedQueue(exo) ?: return
        scope.launch(Dispatchers.IO) { QueueStateStore.save(this@EuristicPlaybackService, queue) }
    }

    override fun onDestroy() {
        player?.let { saveQueueState(it) }
        networkCallback?.let { callback ->
            val _ = runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
            }
        }
        audioDeviceCallback?.let { callback ->
            val _ = runCatching {
                getSystemService(AudioManager::class.java)
                    ?.unregisterAudioDeviceCallback(callback)
            }
        }
        scope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        player = null
        super.onDestroy()
    }

    // ---------------------------------------------------------- library callback

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val trusted = isTrustedController(controller)
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                // Repeat/shuffle/favorite go to every controller, not just
                // trusted ones: OEM lockscreen/SystemUI controllers must
                // hold the command or the button renders disabled/absent,
                // and these are the same trust level as the transport
                // commands every controller already gets by default.
                .add(SessionCommand(COMMAND_CYCLE_REPEAT, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY))
            if (trusted) {
                sessionCommands
                    .add(SessionCommand(COMMAND_SMART_SHUFFLE, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_SLEEP_TIMER, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_REFRESH_LOCKSCREEN_LYRICS, Bundle.EMPTY))
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val publicCommand = customCommand.customAction in PUBLIC_COMMANDS
            if (!publicCommand && !isTrustedController(controller)) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            val result = when (customCommand.customAction) {
                COMMAND_CYCLE_REPEAT -> {
                    val exo = player
                    if (exo == null) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        exo.repeatMode = MediaButtonPolicy.nextRepeatMode(exo.repeatMode)
                        saveQueueStateAsync(exo)
                        refreshMediaButtons()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }
                COMMAND_TOGGLE_SHUFFLE -> {
                    val exo = player
                    if (exo == null) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        exo.shuffleModeEnabled = !exo.shuffleModeEnabled
                        saveQueueStateAsync(exo)
                        refreshMediaButtons()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }
                COMMAND_SMART_SHUFFLE -> {
                    // MediaController has no setShuffleOrder; only the
                    // service's ExoPlayer does. Apply the artist-spreading
                    // order here and enable shuffle in the same step.
                    val exo = player
                    if (exo == null) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        val artists = (0 until exo.mediaItemCount).map {
                            SongMediaItem.toSong(exo.getMediaItemAt(it)).artist
                        }
                        exo.setShuffleOrder(SmartShuffleOrder(artists))
                        exo.shuffleModeEnabled = true
                        saveQueueStateAsync(exo)
                        refreshMediaButtons()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }
                COMMAND_TOGGLE_FAVORITE -> {
                    val song = player?.currentMediaItem?.let { SongMediaItem.toSong(it) }
                    if (song == null) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        // Direct, not IO-launched: toggleFavorite is
                        // synchronized, persists async itself, and is
                        // rapid-tap gated centrally -- launching on IO
                        // could reorder fast lockscreen taps and delay
                        // the heart refresh. Same singleton flow the UI
                        // collects, so app hearts animate in sync.
                        library.toggleFavorite(song)
                        refreshMediaButtons()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }
                COMMAND_SLEEP_TIMER -> {
                    val minutes = args.getInt("minutes", 0)
                    setSleepTimer(minutes)
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
                COMMAND_REFRESH_LOCKSCREEN_LYRICS -> {
                    lastLyricLine = "\u0000" // force metadata refresh on next tick
                    scope.launch { val _ = runCatching { updateLockscreenLyric() } }
                    // Also leave idle backoff: cadence follows the new flag.
                    startLockscreenLyricsLoop()
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
                else -> SessionResult(SessionError.ERROR_NOT_SUPPORTED)
            }
            return Futures.immediateFuture(result)
        }

        @androidx.media3.common.util.UnstableApi
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val persisted = QueueStateStore.load(this@EuristicPlaybackService)
            val result = if (persisted == null || persisted.songs.isEmpty()) {
                MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
            } else {
                MediaSession.MediaItemsWithStartPosition(
                    persisted.songs.map { SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx) },
                    persisted.index,
                    persisted.positionMs,
                )
            }
            return Futures.immediateFuture(result)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(getString(R.string.app_name))
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (!isTrustedController(browser)) {
                return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
            }
            if (parentId == LOCAL_ID) {
                return asyncFuture {
                    val local = runCatching { LocalLibrary.load(this@EuristicPlaybackService) }
                        .getOrDefault(emptyList())
                    val items = AutoSearchRanking.page(local, page, pageSize)
                        .map { SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx) }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
                }
            }
            val items = when (parentId) {
                ROOT_ID -> listOf(
                    folder(RECENT_ID, getString(R.string.auto_recent)),
                    folder(FAVORITES_ID, getString(R.string.auto_favorites)),
                    folder(DOWNLOADS_ID, getString(R.string.auto_downloads)),
                    folder(PLAYLISTS_ID, getString(R.string.auto_playlists)),
                    folder(LOCAL_ID, getString(R.string.library_local)),
                )
                RECENT_ID -> library.history.value.map {
                    SongMediaItem.fromSong(it.song, artworkSizePx = artworkSizePx)
                }
                FAVORITES_ID -> library.favorites.value.map {
                    SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx)
                }
                DOWNLOADS_ID -> library.downloads.value.map {
                    SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx)
                }
                PLAYLISTS_ID -> library.playlists.value.map { playlist ->
                    MediaItem.Builder()
                        .setMediaId("playlist:${playlist.id}")
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(playlist.name)
                                .setSubtitle(getString(R.string.songs_count, playlist.songs.size))
                                .setArtworkUri(
                                    playlist.artworkUrl.takeIf { it.isNotBlank() }?.let {
                                        (RendererParser.resizeArtwork(it, artworkSizePx)).toUri()
                                    },
                                )
                                .setIsBrowsable(true)
                                .setIsPlayable(false)
                                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                                .build(),
                        )
                        .build()
                }
                else -> {
                    if (parentId.startsWith("playlist:")) {
                        val id = parentId.removePrefix("playlist:")
                        library.playlists.value.firstOrNull { it.id == id }
                            ?.songs?.map { SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx) }
                            .orEmpty()
                    } else {
                        emptyList()
                    }
                }
            }
            val paged = if (parentId == ROOT_ID) items else AutoSearchRanking.page(items, page, pageSize)
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val song = findSong(mediaId)
            return if (song != null) {
                Futures.immediateFuture(
                    LibraryResult.ofItem(SongMediaItem.fromSong(song, artworkSizePx = artworkSizePx), null),
                )
            } else {
                Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            scope.launch {
                val results = searchSongs(query)
                IdlePollPolicy.trimToMax(searchCache, 32)
                searchCache[query] = results
                session.notifySearchResultChanged(browser, query, results.size, params)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val cached = searchCache[query]
            if (cached != null) {
                val items = AutoSearchRanking.page(cached, page, pageSize)
                    .map { SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx) }
                return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return asyncFuture {
                val results = searchSongs(query)
                IdlePollPolicy.trimToMax(searchCache, 32)
                searchCache[query] = results
                val items = AutoSearchRanking.page(results, page, pageSize)
                    .map { SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx) }
                LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
            }
        }

        /**
         * Validate every item an external controller asks to play: known songs
         * become placeholders/local files, voice-search queries resolve online
         * (library fallback), and arbitrary file/http URIs from untrusted
         * controllers are never passed through to the player.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val trusted = isTrustedController(controller)
            return asyncFuture {
                mediaItems.map { item -> resolveRequestedItem(item, trusted) }.toMutableList()
            }
        }

        private suspend fun resolveRequestedItem(item: MediaItem, trusted: Boolean): MediaItem {
            val query = item.requestMetadata.searchQuery
            if (!query.isNullOrBlank()) {
                val results = searchSongs(query)
                results.firstOrNull()?.let {
                    return SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx)
                }
            }
            findSong(item.mediaId)?.let {
                return SongMediaItem.fromSong(it, artworkSizePx = artworkSizePx)
            }
            val uri = item.localConfiguration?.uri
            if (uri != null && isAllowedUri(uri, trusted)) {
                return item
            }
            // Unknown id with no usable URI: treat a YouTube-shaped id as a
            // placeholder so Auto/Assistant playback still works; anything
            // else is replaced by an inert placeholder for the same id.
            val title = item.mediaMetadata.title?.toString().orEmpty()
            val artist = item.mediaMetadata.artist?.toString().orEmpty()
            return SongMediaItem.fromSong(
                Song(
                    id = item.mediaId.ifBlank { "unknown" },
                    title = title,
                    artist = artist,
                    artworkUrl = item.mediaMetadata.artworkUri?.toString().orEmpty(),
                ),
                artworkSizePx = artworkSizePx,
            )
        }

        private fun isAllowedUri(uri: Uri, trusted: Boolean): Boolean = when (uri.scheme) {
            SongMediaItem.PLACEHOLDER_SCHEME -> true
            "content" -> true // permission-gated by the system / SAF grants
            "file" -> {
                val path = uri.path.orEmpty()
                trusted && (path.startsWith(filesDir.absolutePath) ||
                    path.startsWith(cacheDir.absolutePath))
            }
            "https", "http" -> {
                val host = uri.host.orEmpty()
                host.endsWith(".googlevideo.com") || host == "music.youtube.com"
            }
            else -> false
        }

        private fun isTrustedController(controller: MediaSession.ControllerInfo): Boolean {
            if (controller.packageName == packageName) return true
            if (runCatching { controller.isTrusted }.getOrDefault(false)) return true
            return controller.packageName in TRUSTED_PACKAGES
        }

        private fun folder(id: String, title: String): MediaItem = MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build(),
            )
            .build()

        private fun findSong(mediaId: String): Song? {
            val all = library.favorites.value + library.downloads.value +
                library.history.value.map { it.song } +
                library.playlists.value.flatMap { it.songs }
            return all.firstOrNull { it.id == mediaId }
        }

        private fun librarySongs(): List<Song> =
            (library.favorites.value + library.downloads.value +
                library.history.value.map { it.song } +
                library.playlists.value.flatMap { it.songs }).distinctBy { it.id }

        /**
         * Voice/Auto search: online InnerTube results ranked together with the
         * local library; offline or on failure the library alone answers.
         */
        private suspend fun searchSongs(query: String): List<Song> {
            val q = query.trim()
            if (q.isBlank()) return emptyList()
            val local = librarySongs()
            val online = if (isOnline()) {
                withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                    runCatching { innerTube.search(q) }.getOrDefault(emptyList())
                } ?: emptyList()
            } else {
                emptyList()
            }
            return AutoSearchRanking.rank(local, online, q)
        }
    }

    companion object {
        const val CHANNEL_ID = "euristic_playback"
        const val NOTIFICATION_ID = 1001
        const val COMMAND_TOGGLE_FAVORITE = "com.app.euristic.TOGGLE_FAVORITE"
        const val COMMAND_CYCLE_REPEAT = "com.app.euristic.CYCLE_REPEAT"
        const val COMMAND_TOGGLE_SHUFFLE = "com.app.euristic.TOGGLE_SHUFFLE"

        /** Lockscreen-safe commands any connected controller may send. */
        private val PUBLIC_COMMANDS = setOf(
            COMMAND_TOGGLE_FAVORITE,
            COMMAND_CYCLE_REPEAT,
            COMMAND_TOGGLE_SHUFFLE,
        )
        const val COMMAND_SMART_SHUFFLE = "com.app.euristic.SMART_SHUFFLE"
        const val COMMAND_SLEEP_TIMER = "com.app.euristic.SLEEP_TIMER"
        const val COMMAND_REFRESH_LOCKSCREEN_LYRICS = "com.app.euristic.REFRESH_LOCKSCREEN_LYRICS"
        private const val ROOT_ID = "root"
        private const val RECENT_ID = "recent"
        private const val FAVORITES_ID = "favorites"
        private const val DOWNLOADS_ID = "downloads"
        private const val PLAYLISTS_ID = "playlists"
        private const val LOCAL_ID = "local"
        private const val RESOLVE_TIMEOUT_MS = 20_000L
        private const val TAG = "EuristicPlayback"
        private const val MAX_STREAM_RETRIES = 3
        private const val FAILED_CLIENT_EXCLUSION_MS = 10 * 60_000L
        private const val SEARCH_TIMEOUT_MS = 8_000L

        private val TRUSTED_PACKAGES = setOf(
            "com.google.android.projection.gearhead", // Android Auto
            "com.google.android.apps.automotive.templates.host",
            "com.android.car.media",
            "com.google.android.googlequicksearchbox", // Assistant voice search
            "com.google.android.apps.googleassistant",
            "com.android.systemui",
            "com.google.android.apps.wearables.maestro.companion",
        )
    }
}

object PlaybackCache {
    @androidx.media3.common.util.UnstableApi
    @Volatile private var cache: SimpleCache? = null

    @androidx.media3.common.util.UnstableApi
    @Synchronized
    fun get(context: android.content.Context, limitMb: Int = 1024): SimpleCache {
        cache?.let { return it }
        val dir = File(context.cacheDir, "audio").apply { mkdirs() }
        val evictor = LeastRecentlyUsedCacheEvictor(limitMb.coerceIn(64, 8192) * 1024L * 1024L)
        return SimpleCache(dir, evictor, androidx.media3.database.StandaloneDatabaseProvider(context))
            .also { cache = it }
    }

    fun sizeBytes(context: android.content.Context): Long =
        File(context.cacheDir, "audio").walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * Song ids with audio actually in the stream cache (custom cache
     * key `euristic:yt:<id>`, see SongMediaItem). Blocking index read:
     * call off the main thread. Empty on any failure, never guessed.
     */
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    fun cachedSongIds(context: android.content.Context): Set<String> =
        runCatching {
            get(context).keys.mapNotNull { key ->
                key.removePrefix("euristic:yt:").takeIf { it != key && it.isNotBlank() }
            }.toSet()
        }.getOrDefault(emptySet())

    // Unstable cache APIs are contained in clearIndexed; this entry
    // point is stable for callers.
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    fun clear(context: android.content.Context) {
        val _ = runCatching { clearIndexed(context) }
    }

    @androidx.media3.common.util.UnstableApi
    private fun clearIndexed(context: android.content.Context) {
        get(context).keys.toList().forEach { get(context).removeResource(it) }
    }
}

/**
 * Media source factory for video items. A video item
 * (eurvideo-item://stream/<id>/<heightCap>) becomes a DASH source over
 * the locally generated manifest (full adaptive ladder; the track
 * selector enforces the quality ceiling), so Media3 ABR moves between
 * renditions with bandwidth/buffer health. A merge item
 * (eurvideo-merge://...) merges the progressive audio+video parts —
 * the fallback when no ranged ladder exists or DASH fails. Every
 * other item keeps the default factory behaviour.
 */
/**
 * DASH load errors: parse failures (manifest, sidx segment index)
 * never heal on retry, so they fail immediately into the merging
 * fallback; transient IO segment errors get two retries.
 */
@androidx.media3.common.util.UnstableApi
private class DashLoadErrorPolicy :
    androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(2) {
    override fun getRetryDelayMsFor(
        loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo,
    ): Long {
        var cause: Throwable? = loadErrorInfo.exception
        while (cause != null) {
            if (cause is androidx.media3.common.ParserException) {
                return C.TIME_UNSET
            }
            cause = cause.cause
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

@androidx.media3.common.util.UnstableApi
private class VideoMediaSourceFactory(
    private val dataSourceFactory: DataSource.Factory,
    private val videoDataSourceFactory: DataSource.Factory,
) : MediaSource.Factory {
    // DefaultMediaSourceFactory is final; delegate non-video items.
    private val delegate = DefaultMediaSourceFactory(dataSourceFactory)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val uri = mediaItem.localConfiguration?.uri
        return when (uri?.scheme) {
            SongMediaItem.VIDEO_ITEM_SCHEME -> {
                val videoId = uri.pathSegments.getOrNull(1).orEmpty()
                DashMediaSource.Factory(videoDataSourceFactory)
                    // A manifest/segment-index parse failure is
                    // deterministic: retrying it only prolongs the
                    // black buffering screen before the merging
                    // fallback. IO errors keep a short retry.
                    .setLoadErrorHandlingPolicy(DashLoadErrorPolicy())
                    .createMediaSource(
                        MediaItem.fromUri(SongMediaItem.manifestUri(videoId)),
                    )
            }
            SongMediaItem.VIDEO_MERGE_SCHEME -> {
                val videoId = uri.pathSegments.getOrNull(1).orEmpty()
                val heightCap = uri.pathSegments.getOrNull(2)?.toIntOrNull()
                    ?: InnerTube.DEFAULT_MAX_VIDEO_HEIGHT
                val progressive = ProgressiveMediaSource.Factory(dataSourceFactory)
                val audio = progressive.createMediaSource(
                    MediaItem.fromUri(SongMediaItem.audioPartUri(videoId, heightCap)),
                )
                val video = progressive.createMediaSource(
                    MediaItem.fromUri(SongMediaItem.videoPartUri(videoId, heightCap)),
                )
                MergingMediaSource(audio, video)
            }
            else -> delegate.createMediaSource(mediaItem)
        }
    }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun setDrmSessionManagerProvider(
        drmSessionManagerProvider: androidx.media3.exoplayer.drm.DrmSessionManagerProvider,
    ): MediaSource.Factory {
        delegate.setDrmSessionManagerProvider(drmSessionManagerProvider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(
        loadErrorHandlingPolicy: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy,
    ): MediaSource.Factory {
        delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        return this
    }
}

/**
 * Data source for the DASH source: manifest URIs are served from the
 * generated MPD bytes (resolved on the loader thread); segment URIs
 * delegate to the resolving/cache chain unchanged.
 */
@androidx.media3.common.util.UnstableApi
private class VideoDataSource(
    private val segmentFactory: DataSource.Factory,
    private val manifestProvider: (String) -> ByteArray,
) : BaseDataSource(false) {
    private var delegate: DataSource? = null
    private var manifestBytes: ByteArray? = null
    private var manifestPosition: Int = 0
    private var openedUri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        openedUri = dataSpec.uri
        transferInitializing(dataSpec)
        return if (dataSpec.uri.scheme == SongMediaItem.MANIFEST_SCHEME) {
            val videoId = dataSpec.uri.pathSegments.getOrNull(1).orEmpty()
            val bytes = manifestProvider(videoId)
            manifestBytes = bytes
            manifestPosition = dataSpec.position.toInt().coerceIn(0, bytes.size)
            transferStarted(dataSpec)
            (bytes.size - manifestPosition).toLong()
        } else {
            val source = segmentFactory.createDataSource()
            delegate = source
            // The delegate reports its own transfer events.
            source.open(dataSpec)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        delegate?.let { return it.read(buffer, offset, length) }
        val bytes = manifestBytes ?: return C.RESULT_END_OF_INPUT
        if (length == 0) return 0
        val remaining = bytes.size - manifestPosition
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val count = minOf(length, remaining)
        bytes.copyInto(buffer, offset, manifestPosition, manifestPosition + count)
        manifestPosition += count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = delegate?.uri ?: openedUri

    override fun close() {
        delegate?.close()
        delegate = null
        if (manifestBytes != null) {
            manifestBytes = null
            transferEnded()
        }
        openedUri = null
    }
}

object SongMediaItem {
    const val PLACEHOLDER_SCHEME = "euristic"
    const val VIDEO_ITEM_SCHEME = "eurvideo-item"
    const val VIDEO_MERGE_SCHEME = "eurvideo-merge"
    const val MANIFEST_SCHEME = "eurvideo-manifest"
    const val AUDIO_PART_SCHEME = "eurvideo-audio"
    const val VIDEO_PART_SCHEME = "eurvideo-video"
    const val EXTRA_SOURCE = "euristic_source"
    const val EXTRA_LOCAL_URI = "euristic_local_uri"
    const val EXTRA_ARTWORK = "euristic_artwork"
    const val EXTRA_ALBUM = "euristic_album"
    const val EXTRA_ARTIST = "euristic_artist"
    const val EXTRA_TITLE = "euristic_title"
    const val EXTRA_DURATION = "euristic_duration"
    const val EXTRA_ISRC = "euristic_isrc"
    const val EXTRA_RECOMMENDED = "euristic_recommended"
    const val EXTRA_RECOMMENDATION_SEED = "euristic_recommendation_seed"
    const val EXTRA_PODCAST_EPISODE = "euristic_podcast_episode"
    const val EXTRA_PUBLISHED = "euristic_published"

    fun placeholderUri(songId: String): String = "$PLACEHOLDER_SCHEME://stream/$songId"

    fun videoItemUri(songId: String, heightCap: Int): String =
        "$VIDEO_ITEM_SCHEME://stream/$songId/$heightCap"

    fun mergeItemUri(songId: String, heightCap: Int): String =
        "$VIDEO_MERGE_SCHEME://stream/$songId/$heightCap"

    fun manifestUri(songId: String): String =
        "$MANIFEST_SCHEME://stream/$songId"

    fun audioPartUri(songId: String, heightCap: Int): String =
        "$AUDIO_PART_SCHEME://stream/$songId/$heightCap"

    fun videoPartUri(songId: String, heightCap: Int): String =
        "$VIDEO_PART_SCHEME://stream/$songId/$heightCap"

    // Unstable Media3 APIs are contained in buildMetadata/setCustomCacheKey;
    // this entry point is stable for callers.
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    fun fromSong(
        song: Song,
        streamUrl: String = "",
        artworkSizePx: Int = 0,
        videoHeightCap: Int = 0,
        mergeVideoHeightCap: Int = 0,
    ): MediaItem {
        val uri = when {
            streamUrl.isNotBlank() -> streamUrl
            mergeVideoHeightCap > 0 && !song.isLocal ->
                mergeItemUri(song.id, mergeVideoHeightCap)
            videoHeightCap > 0 && !song.isLocal -> videoItemUri(song.id, videoHeightCap)
            song.isLocal && song.localUri.isNotBlank() -> song.localUri
            else -> placeholderUri(song.id)
        }
        val artwork = if (artworkSizePx > 0) {
            RendererParser.resizeArtwork(song.artworkUrl, artworkSizePx)
        } else {
            song.artworkUrl
        }
        val extras = Bundle().apply {
            putString(EXTRA_SOURCE, song.source.name)
            putString(EXTRA_LOCAL_URI, song.localUri)
            putString(EXTRA_ARTWORK, song.artworkUrl)
            putString(EXTRA_ALBUM, song.album)
            putString(EXTRA_ARTIST, song.artist)
            putString(EXTRA_TITLE, song.title)
            putLong(EXTRA_DURATION, song.durationMs)
            putString(EXTRA_ISRC, song.isrc)
            putBoolean(EXTRA_RECOMMENDED, song.isRecommended)
            putString(EXTRA_RECOMMENDATION_SEED, song.recommendationSeed)
            putBoolean(EXTRA_PODCAST_EPISODE, song.isPodcastEpisode)
            putString(EXTRA_PUBLISHED, song.publishedText)
        }
        val builder = MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(uri)
            .setMediaMetadata(buildMetadata(song, artwork, extras))
        if (!song.isLocal) {
            // Cache identity survives stream-URL expiry and video swaps.
            builder.setCustomCacheKey("euristic:yt:${song.id}")
        }
        return builder.build()
    }

    @androidx.media3.common.util.UnstableApi
    private fun buildMetadata(song: Song, artwork: String, extras: Bundle): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .setArtworkUri(artwork.takeIf { it.isNotBlank() }?.let { (it).toUri() })
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()

    fun toSong(item: MediaItem): Song {
        val meta = item.mediaMetadata
        val extras = meta.extras
        return Song(
            id = item.mediaId,
            title = extras?.getString(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                ?: meta.title?.toString().orEmpty(),
            artist = extras?.getString(EXTRA_ARTIST)?.takeIf { it.isNotBlank() }
                ?: meta.artist?.toString().orEmpty(),
            album = extras?.getString(EXTRA_ALBUM) ?: meta.albumTitle?.toString().orEmpty(),
            durationMs = extras?.getLong(EXTRA_DURATION) ?: 0L,
            artworkUrl = extras?.getString(EXTRA_ARTWORK) ?: meta.artworkUri?.toString().orEmpty(),
            source = runCatching {
                SongSource.valueOf(extras?.getString(EXTRA_SOURCE) ?: "YOUTUBE")
            }.getOrDefault(SongSource.YOUTUBE),
            localUri = extras?.getString(EXTRA_LOCAL_URI).orEmpty(),
            isrc = extras?.getString(EXTRA_ISRC).orEmpty(),
            isRecommended = extras?.getBoolean(EXTRA_RECOMMENDED) ?: false,
            recommendationSeed = extras?.getString(EXTRA_RECOMMENDATION_SEED).orEmpty(),
            isPodcastEpisode = extras?.getBoolean(EXTRA_PODCAST_EPISODE) ?: false,
            publishedText = extras?.getString(EXTRA_PUBLISHED).orEmpty(),
        )
    }
}
