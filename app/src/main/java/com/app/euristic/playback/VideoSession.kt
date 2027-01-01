package com.app.euristic.playback

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.TextureView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.app.euristic.data.InnerTube
import com.app.euristic.data.VideoPlaybackPolicy
import com.app.euristic.util.Http

/**
 * The picture player: a separate MUTED ExoPlayer that only ever
 * renders video, synced to the song playing on the service player.
 *
 * Why separate (concept adopted from studying how other YTM clients
 * keep video reliable; implementation is Euristic-original): the old
 * design swapped the service player's audio item for a DASH/merging
 * audio+video item. Every picture failure then disturbed the audio
 * item, the fallback swapped back, and the settings collector
 * re-applied video — the overlay flicker and the position-0:01 stall
 * the user reported. Here the proven audio path (VISIONOS-first
 * resolve) is never touched by video at all: switching Audio<->Video
 * only starts/stops this muted player, so it is seamless by
 * construction and a picture failure cannot break the song.
 *
 * Source choice per attempt, stepping down instead of repeating:
 *   stage 0: DASH ABR over the ranged H.264 ladder (video-only
 *            manifest, no audio set) under the quality cap;
 *   then:    one progressive video part at each lower cap
 *            (cap -> 720 -> 480), H.264 first;
 *   then:    exhausted — the controller latches the error state.
 * A stage fails on a player error or on the first-frame watchdog
 * (no frame within [FIRST_FRAME_TIMEOUT_MS] of the stage starting).
 * Decoder step-downs are remembered for the rest of the process so
 * the next song does not re-try a size this phone cannot decode
 * (automatic quality only; an explicit fixed pick is the user's).
 */
@androidx.media3.common.util.UnstableApi
class VideoSession(
    context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onFirstFrame(songId: String)
        fun onVideoSize(songId: String, width: Int, height: Int)
        /** Every stage failed; [errorCode] is the last Media3 code
         *  (0 = watchdog / no playable part). */
        fun onExhausted(songId: String, errorCode: Int)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var player: ExoPlayer? = null
    private var surface: TextureView? = null
    private val layoutWatched: MutableSet<TextureView> =
        java.util.Collections.newSetFromMap(java.util.WeakHashMap())

    private var songId: String = ""
    private var stream: InnerTube.StreamInfo? = null
    private var initialCap: Int = 0
    private var currentCap: Int = 0
    private var autoQuality: Boolean = true
    private var forceHighest: Boolean = false
    private var dashStage: Boolean = false
    private var frameRendered: Boolean = false
    private var released: Boolean = false

    /** Largest cap this device's decoder proved it can sustain
     *  after a step-down; caps automatic quality on later songs. */
    private var learnedCap: Int = Int.MAX_VALUE

    private val watchdog = object : Runnable {
        override fun run() {
            if (released || frameRendered || songId.isBlank()) return
            if (surface == null) {
                // No surface (Now Playing closed): time unseen must
                // not burn stages or latch an error never seen.
                mainHandler.postDelayed(this, FIRST_FRAME_TIMEOUT_MS)
                return
            }
            Log.w(TAG, "video no first frame song=$songId cap=$currentCap " +
                "dash=$dashStage; stepping down")
            InnerTube.recordAttempt(
                InnerTube.StreamAttempt(
                    atMs = System.currentTimeMillis(),
                    videoId = songId,
                    client = "VIDEO",
                    outcome = "video_no_first_frame_step_down",
                    detail = "cap=$currentCap dash=$dashStage",
                ),
            )
            stepDown(errorCode = 0)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            if (frameRendered) return
            frameRendered = true
            mainHandler.removeCallbacks(watchdog)
            if (songId.isNotBlank()) listener.onFirstFrame(songId)
        }

        @Suppress("DEPRECATION")
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width <= 0 || videoSize.height <= 0) return
            val rotated = videoSize.unappliedRotationDegrees == 90 ||
                videoSize.unappliedRotationDegrees == 270
            if (songId.isNotBlank()) {
                // Anamorphic streams carry non-square pixels; without
                // pixelWidthHeightRatio the fitted box is gepeng.
                val displayWidth = (videoSize.width *
                    videoSize.pixelWidthHeightRatio).toInt()
                    .coerceAtLeast(1)
                listener.onVideoSize(
                    songId,
                    if (rotated) videoSize.height else displayWidth,
                    if (rotated) displayWidth else videoSize.height,
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "video player error song=$songId " +
                "code=${error.errorCode} cap=$currentCap dash=$dashStage")
            InnerTube.recordAttempt(
                InnerTube.StreamAttempt(
                    atMs = System.currentTimeMillis(),
                    videoId = songId,
                    client = "VIDEO",
                    outcome = "video_stage_error_step_down",
                    detail = "media3=${error.errorCode} cap=$currentCap dash=$dashStage",
                ),
            )
            stepDown(error.errorCode)
        }
    }

    /** Dropped-frame batches mean the decoder is falling behind at
     *  this size; automatic quality steps the cap down live (track
     *  parameters only, no reload) before the whole app lags. */
    private val droppedFrames = object : AnalyticsListener {
        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long,
        ) {
            if (!autoQuality || !frameRendered) return
            if (droppedFrames < DROPPED_TO_STEP_DOWN ||
                elapsedMs !in 1..DROPPED_WINDOW_MS
            ) {
                return
            }
            val next = VideoPlaybackPolicy.nextCap(currentCap, initialCap)
                ?: return
            Log.w(TAG, "video dropped $droppedFrames frames in " +
                "${elapsedMs}ms song=$songId; cap $currentCap -> $next")
            currentCap = next
            if (next < learnedCap) learnedCap = next
            player?.let { applyTrackParams(it) }
        }
    }

    val isActive: Boolean get() = songId.isNotBlank() && player != null
    val hasFrame: Boolean get() = frameRendered
    val activeSongId: String get() = songId
    val activeCap: Int get() = currentCap

    /**
     * Start (or restart) the picture for [songId] from [stream] at
     * [startPositionMs]. [cap] is the quality ceiling; automatic
     * quality is additionally bounded by what this decoder has
     * already proved it can sustain and by hardware support for the
     * top rendition.
     */
    fun load(
        songId: String,
        stream: InnerTube.StreamInfo,
        cap: Int,
        autoQuality: Boolean,
        startPositionMs: Long,
        playing: Boolean,
        speed: Float,
    ) {
        if (released) return
        this.songId = songId
        this.stream = stream
        this.autoQuality = autoQuality
        forceHighest = !autoQuality
        var effectiveCap = cap.coerceAtLeast(144)
        if (autoQuality && learnedCap != Int.MAX_VALUE) {
            effectiveCap = minOf(effectiveCap, learnedCap)
        }
        effectiveCap = hardwareCapped(stream, effectiveCap)
        initialCap = effectiveCap
        currentCap = effectiveCap
        // First stage tries DASH ABR; mediaSourceFor clears this
        // when no ranged ladder exists.
        dashStage = true
        frameRendered = false
        val exo = player ?: buildPlayer().also { player = it }
        startStage(exo, startPositionMs, playing, speed)
    }

    /** Quality ceiling changed while the picture is up: DASH just
     *  re-constrains ABR; a progressive part reloads at position
     *  only when the picked rendition actually changes. */
    fun setCap(cap: Int, autoQuality: Boolean) {
        val exo = player ?: return
        val currentStream = stream ?: return
        if (songId.isBlank()) return
        this.autoQuality = autoQuality
        forceHighest = !autoQuality
        val newCap = hardwareCapped(currentStream, cap.coerceAtLeast(144))
        if (newCap == currentCap && frameRendered) {
            applyTrackParams(exo)
            return
        }
        initialCap = newCap
        currentCap = newCap
        if (dashStage) {
            applyTrackParams(exo)
        } else {
            startStage(exo, exo.currentPosition, exo.playWhenReady, exo.playbackParameters.speed)
        }
    }

    /**
     * Keep the picture in step with the song. Called on the
     * controller's existing tick and on seek/play-pause. [playing]
     * is false when the song is paused or no surface is attached
     * (background/mini-player), which pauses the decoder instead of
     * burning it unseen.
     */
    fun sync(targetMs: Long, playing: Boolean, speed: Float) {
        val exo = player ?: return
        if (songId.isBlank()) return
        if (exo.playWhenReady != playing) exo.playWhenReady = playing
        val duration = exo.duration
        if (duration > 0 && targetMs > duration) {
            // Picture shorter than the song: hold the last frame.
            if (exo.playWhenReady) exo.pause()
            return
        }
        val drift = exo.currentPosition - targetMs
        when (VideoPlaybackPolicy.syncAction(
            driftMs = drift,
            pictureBuffering = exo.playbackState == Player.STATE_BUFFERING,
            playing = playing,
        )) {
            VideoPlaybackPolicy.SyncAction.SEEK -> {
                val target = targetMs.coerceAtLeast(0L)
                exo.seekTo(
                    if (duration > 0) {
                        target.coerceAtMost((duration - END_GUARD_MS).coerceAtLeast(0L))
                    } else {
                        target
                    },
                )
                exo.setPlaybackSpeed(speed.coerceIn(0.5f, 2f))
            }
            VideoPlaybackPolicy.SyncAction.NUDGE ->
                exo.setPlaybackSpeed(
                    (speed * VideoPlaybackPolicy.nudgeFactor(drift))
                        .coerceIn(0.5f, 2f),
                )
            VideoPlaybackPolicy.SyncAction.NONE ->
                exo.setPlaybackSpeed(speed.coerceIn(0.5f, 2f))
        }
    }

    fun attachSurface(view: TextureView) {
        // NEVER early-return for the same view: rotating to
        // landscape (or inline<->fullscreen) detaches the
        // TextureView from the window and destroys its
        // SurfaceTexture; the same view instance comes back with a
        // fresh texture the player is not bound to, so the picture
        // stayed black or kept the stale portrait transform
        // (mengecil di kiri) in landscape (verdict 2027-01-01).
        // setVideoTextureView re-binds the current texture and
        // recomputes the scaling transform for the new size.
        surface = view
        player?.setVideoTextureView(view)
        // Rotation / inline<->fullscreen resize: ExoPlayer computes the
        // TextureView transform from the view size AT ATTACH TIME. If
        // the view is resized afterwards (portrait -> landscape), the
        // stale transform leaves the picture small in the left corner
        // or black (verdict HP 2027-01-01 fullscreen mengecil/hitam).
        // Re-bind on every real size change so the transform is always
        // computed for the current bounds.
        if (layoutWatched.add(view)) {
            view.addOnLayoutChangeListener { v, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom ->
                val w = right - left
                val h = bottom - top
                if (w > 0 && h > 0 &&
                    (w != oldRight - oldLeft || h != oldBottom - oldTop) &&
                    surface === v
                ) {
                    player?.setVideoTextureView(view)
                }
            }
        }
    }

    fun detachSurface(view: TextureView) {
        if (surface === view) surface = null
        player?.clearVideoTextureView(view)
    }

    val hasSurface: Boolean get() = surface != null

    /** Stop the picture (Audio tap / track without video). The
     *  player instance is kept for the next attempt; stop() frees
     *  the decoder. */
    fun stop() {
        mainHandler.removeCallbacks(watchdog)
        songId = ""
        stream = null
        frameRendered = false
        dashStage = false
        player?.let {
            it.stop()
            it.clearMediaItems()
        }
    }

    fun release() {
        released = true
        stop()
        player?.removeListener(playerListener)
        player?.removeAnalyticsListener(droppedFrames)
        player?.release()
        player = null
        surface = null
    }

    // ------------------------------------------------------------ stages

    private fun startStage(
        exo: ExoPlayer,
        startPositionMs: Long,
        playing: Boolean,
        speed: Float,
    ) {
        val currentStream = stream ?: return
        frameRendered = false
        val source = mediaSourceFor(currentStream)
        if (source == null) {
            // No playable part at all at this cap: step down, or
            // exhaust honestly. Never leave a silent black box.
            stepDown(errorCode = 0)
            return
        }
        applyTrackParams(exo)
        exo.setMediaSource(source, startPositionMs.coerceAtLeast(0L))
        exo.prepare()
        exo.setPlaybackSpeed(speed.coerceIn(0.5f, 2f))
        exo.playWhenReady = playing
        surface?.let { exo.setVideoTextureView(it) }
        mainHandler.removeCallbacks(watchdog)
        mainHandler.postDelayed(watchdog, FIRST_FRAME_TIMEOUT_MS)
        Log.i(TAG, "video stage song=$songId cap=$currentCap " +
            "dash=$dashStage at=$startPositionMs playing=$playing")
    }

    /**
     * One step down the fallback chain: DASH at the cap first, then
     * progressive parts at each lower cap. Exhaustion is reported
     * once; the controller latches ERROR and stops retrying.
     */
    private fun stepDown(errorCode: Int) {
        if (released || songId.isBlank()) return
        val exo = player ?: return
        mainHandler.removeCallbacks(watchdog)
        val next = VideoPlaybackPolicy.nextCap(currentCap, initialCap)
        if (next == null) {
            val failedSong = songId
            Log.w(TAG, "video exhausted song=$failedSong " +
                "cap=$currentCap code=$errorCode")
            stop()
            listener.onExhausted(failedSong, errorCode)
            return
        }
        if (autoQuality && next < learnedCap) learnedCap = next
        currentCap = next
        // Force the progressive path from here: if the DASH stage
        // failed, the manifest/segment path is suspect; a single
        // part at a smaller size is the most compatible source.
        dashStage = false
        startStage(
            exo,
            exo.currentPosition.coerceAtLeast(0L),
            exo.playWhenReady,
            exo.playbackParameters.speed,
        )
    }

    private fun mediaSourceFor(stream: InnerTube.StreamInfo): MediaSource? {
        val dataSourceFactory = OkHttpDataSource.Factory(Http.client)
            .setUserAgent(stream.userAgent.ifBlank { Http.USER_AGENT })
            .setDefaultRequestProperties(
                if (stream.userAgent.isNotBlank()) {
                    mapOf("User-Agent" to stream.userAgent)
                } else {
                    emptyMap()
                },
            )
        if (dashStage) {
            val manifest = VideoManifest.buildVideoOnly(stream)
            if (manifest != null) {
                dashStage = true
                val manifestFactory = DataSource.Factory {
                    ManifestDataSource(dataSourceFactory, manifest)
                }
                val item = MediaItem.Builder()
                    .setUri(SongMediaItem.manifestUri(songId))
                    .setMimeType(MimeTypes.APPLICATION_MPD)
                    .build()
                return DashMediaSource.Factory(manifestFactory)
                    .setLoadErrorHandlingPolicy(DashStageLoadErrorPolicy())
                    .createMediaSource(item)
            }
        }
        dashStage = false
        val partUrl = progressivePartUrl(stream, currentCap)
            ?: return null
        return ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(partUrl))
    }

    /**
     * Single progressive part at or under [cap]: H.264 renditions
     * first (hardware decode everywhere), tallest that fits, else
     * the resolved video part / muxed format.
     */
    private fun progressivePartUrl(
        stream: InnerTube.StreamInfo,
        cap: Int,
    ): String? {
        val renditions = stream.videoRenditions
            .filter { it.url.isNotBlank() && it.height > 0 }
        val avc = renditions.filter { it.codecs.startsWith("avc1") }
        val pool = avc.ifEmpty { renditions }
        val pick = pool.filter { it.height <= cap }
            .maxByOrNull { it.height }
            ?: pool.minByOrNull { it.height }
        return pick?.url
            ?: stream.videoUrl.takeIf { it.isNotBlank() }
            ?: stream.url.takeIf { stream.isVideo && it.isNotBlank() }
    }

    private fun applyTrackParams(exo: ExoPlayer) {
        exo.trackSelectionParameters = exo.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .setMaxVideoSize(Int.MAX_VALUE, currentCap)
            .setMinVideoSize(0, 0)
            .clearViewportSizeConstraints()
            .setForceHighestSupportedBitrate(forceHighest)
            .build()
    }

    /**
     * Bound the cap by what a hardware decoder on this phone can
     * actually sustain for the top rendition at that cap. Asking a
     * decoder for a size/rate it cannot do is a black screen, not
     * a quality choice; the largest supported rendition wins.
     */
    private fun hardwareCapped(
        stream: InnerTube.StreamInfo,
        cap: Int,
    ): Int {
        val renditions = stream.videoRenditions
            .filter { it.height in 1..cap }
            .sortedByDescending { it.height }
        if (renditions.isEmpty()) return cap
        val supported = renditions.firstOrNull { rendition ->
            HardwareVideoSupport.canDecode(
                mimeType = rendition.mimeType,
                codecs = rendition.codecs,
                width = rendition.width,
                height = rendition.height,
                fps = rendition.fps.takeIf { it > 0 } ?: 30,
            )
        }
        return supported?.height?.coerceAtMost(cap)
            ?: renditions.minOf { it.height }
    }

    private fun buildPlayer(): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(appContext)
            // A hardware decoder that refuses to start hands over
            // to the next one instead of spinning forever.
            .setEnableDecoderFallback(true)
        val trackSelector = DefaultTrackSelector(
            appContext,
            AdaptiveTrackSelection.Factory(
                /* minDurationForQualityIncreaseMs= */ 10_000,
                /* maxDurationForQualityDecreaseMs= */ 15_000,
                /* minDurationToRetainAfterDiscardMs= */ 25_000,
                /* bandwidthFraction= */ 0.75f,
            ),
        )
        // Small buffers: quick first frame, light memory, enough to
        // ride out a short slowdown. The song's audio buffer is a
        // separate player and keeps its own policy.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(12_000, 40_000, 800, 1_600)
            .setTargetBufferBytes(16 * 1024 * 1024)
            .build()
        return ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .apply {
                volume = 0f
                setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                addListener(playerListener)
                addAnalyticsListener(droppedFrames)
                surface?.let { setVideoTextureView(it) }
            }
    }

    companion object {
        private const val TAG = "EuristicVideo"
        /** Per-stage first-frame bound. Long enough for a slow
         *  first segment, short enough to step down while the
         *  loading overlay is still honest. */
        const val FIRST_FRAME_TIMEOUT_MS = 10_000L
        private const val END_GUARD_MS = 250L
        private const val DROPPED_TO_STEP_DOWN = 20
        private const val DROPPED_WINDOW_MS = 8_000L
    }
}

/** Serves the locally generated manifest bytes; segments delegate
 *  to the HTTP factory unchanged. */
@androidx.media3.common.util.UnstableApi
private class ManifestDataSource(
    private val upstreamFactory: DataSource.Factory,
    private val manifest: String,
) : BaseDataSource(false) {
    private var delegate: DataSource? = null
    private var bytes: ByteArray? = null
    private var position: Int = 0
    private var openedUri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        openedUri = dataSpec.uri
        transferInitializing(dataSpec)
        return if (dataSpec.uri.scheme == SongMediaItem.MANIFEST_SCHEME) {
            val manifestBytes = manifest.toByteArray(Charsets.UTF_8)
            bytes = manifestBytes
            position = dataSpec.position.toInt().coerceIn(0, manifestBytes.size)
            transferStarted(dataSpec)
            (manifestBytes.size - position).toLong()
        } else {
            val source = upstreamFactory.createDataSource()
            delegate = source
            source.open(dataSpec)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        delegate?.let { return it.read(buffer, offset, length) }
        val manifestBytes = bytes ?: return C.RESULT_END_OF_INPUT
        if (length == 0) return 0
        val remaining = manifestBytes.size - position
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val count = minOf(length, remaining)
        manifestBytes.copyInto(buffer, offset, position, position + count)
        position += count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = delegate?.uri ?: openedUri

    override fun close() {
        delegate?.close()
        delegate = null
        if (bytes != null) {
            bytes = null
            transferEnded()
        }
        openedUri = null
    }
}

/** Manifest/segment-index parse failures never heal on retry:
 *  fail the stage immediately into the progressive step-down. */
@androidx.media3.common.util.UnstableApi
private class DashStageLoadErrorPolicy :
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

/** Hardware decoder capability probe, cached per mime type. */
private object HardwareVideoSupport {
    private val cache =
        java.util.concurrent.ConcurrentHashMap<String, List<MediaCodecInfo.VideoCapabilities>>()

    fun canDecode(
        mimeType: String,
        codecs: String,
        width: Int,
        height: Int,
        fps: Int,
    ): Boolean {
        if (width <= 0 || height <= 0) return true
        val decoderType = when {
            codecs.startsWith("avc1") -> "video/avc"
            codecs.startsWith("vp09") || codecs.startsWith("vp9") -> "video/x-vnd.on2.vp9"
            codecs.startsWith("av01") -> "video/av01"
            mimeType.isNotBlank() -> mimeType.substringBefore(';').trim()
            else -> return true
        }
        val capabilities = cache.getOrPut(decoderType) { find(decoderType) }
        if (capabilities.isEmpty()) return true
        return capabilities.any { caps ->
            runCatching {
                caps.areSizeAndRateSupported(width, height, fps.toDouble()) ||
                    caps.areSizeAndRateSupported(height, width, fps.toDouble())
            }.getOrDefault(false)
        }
    }

    private fun find(type: String): List<MediaCodecInfo.VideoCapabilities> =
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    !info.isEncoder &&
                        info.supportedTypes.any { it.equals(type, ignoreCase = true) } &&
                        info.isHardwareDecoder()
                }
                .mapNotNull { info ->
                    runCatching {
                        info.getCapabilitiesForType(type).videoCapabilities
                    }.getOrNull()
                }
        }.getOrDefault(emptyList())

    private fun MediaCodecInfo.isHardwareDecoder(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return isHardwareAccelerated
        }
        val lower = name.lowercase()
        return !lower.startsWith("omx.google.") &&
            !lower.startsWith("c2.android.") &&
            !lower.contains(".sw.")
    }
}
