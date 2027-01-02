package com.app.euristic.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import android.app.Activity
import android.view.TextureView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.withSave
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import com.app.euristic.BuildConfig
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.VideoQuality
import com.app.euristic.data.VideoAvailability
import com.app.euristic.data.VideoOverlay
import com.app.euristic.data.VideoPhase
import com.app.euristic.data.VideoPlaybackPolicy
import com.app.euristic.data.VideoQualityPolicy
import com.app.euristic.data.formatDuration
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.lyrics.LyricsFixture
import com.app.euristic.lyrics.LyricsHighlightMode
import com.app.euristic.lyrics.lyricsHighlightModeOf
import com.app.euristic.lyrics.LyricsMotion
import com.app.euristic.lyrics.LyricsRepository
import com.app.euristic.lyrics.LyricsSync
import com.app.euristic.lyrics.LyricsTranslationLanguages
import com.app.euristic.lyrics.LyricsTranslationMode
import com.app.euristic.lyrics.LyricsTranslationSource
import com.app.euristic.lyrics.lyricsTranslationModeOf
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.Heart
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class QueueUiState(
    val queue: List<Song> = emptyList(),
    val queueIndex: Int = -1,
    val current: Song? = null,
    val remainingMs: Long = 0L,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val isPlaying: Boolean = false,
    val queueSource: String = "",
)

/** Chrome-only projection of PlayerState (no position/duration). */
private data class LyricsPlayerState(
    val current: Song? = null,
    val isPlaying: Boolean = false,
    val speed: Float = 1f,
)

private data class NpChromeState(
    val current: Song? = null,
    val speed: Float = 1f,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoNotice: String? = null,
    val queue: List<Song> = emptyList(),
    val queueIndex: Int = -1,
    val queueSource: String = "",
    val isPlaying: Boolean = false,
    val resolving: Boolean = false,
    val buffering: Boolean = false,
    val error: String? = null,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val isVideoEnabled: Boolean = false,
    val videoFrameRendered: Boolean = false,
    val videoPhase: VideoPhase = VideoPhase.OFF,
    val videoAvailability: VideoAvailability = VideoAvailability.UNKNOWN,
    val videoQuality: VideoQuality = VideoQuality.OTOMATIS,
    val availableVideoQualities: List<VideoQualityPolicy.SourceQuality> = emptyList(),
    val videoQualityHeight: Int = 0,
)

/** Synchronous first-frame seed; updates still arrive via collection. */
private fun npChromeSeed(vm: AppViewModel): NpChromeState =
    npChromeStateOf(vm.playerState.value)

private fun npChromeStateOf(
    player: com.app.euristic.playback.PlayerState,
): NpChromeState = NpChromeState(
    current = player.current,
    speed = player.speed,
    videoWidth = player.videoWidth,
    videoHeight = player.videoHeight,
    videoNotice = player.videoNotice,
    queue = player.queue,
    queueIndex = player.queueIndex,
    queueSource = player.queueSource,
    isPlaying = player.isPlaying,
    resolving = player.resolving,
    buffering = player.buffering,
    error = player.error,
    shuffle = player.shuffle,
    repeatMode = player.repeatMode,
    isVideoEnabled = player.isVideoEnabled,
    videoFrameRendered = player.videoFrameRendered,
    videoPhase = player.videoPhase,
    videoAvailability = player.videoAvailability,
    videoQuality = player.videoQuality,
    availableVideoQualities = player.availableVideoQualities,
    videoQualityHeight = player.videoQualityHeight,
)

/**
 * Neighbour artwork during an NP swipe: crossfade + light zoom
 * (1.06 -> 1) + short enter slide, all driven by the eased blend of
 * the drag offset. [offsetPx] is read inside graphicsLayer only, so
 * drag/settle frames are layer updates, never recomposition. At
 * blend 1 this is pixel-identical to the current artwork at rest,
 * which is what makes the commit handoff jump-free.
 */
@Composable
private fun NpSwipePreviewArtwork(
    song: Song,
    direction: Int,
    thresholdPx: Float,
    enterFromPx: Float,
    requestPx: Int,
    offsetPx: () -> Float,
) {
    Artwork(
        song,
        Modifier.fillMaxSize().graphicsLayer {
            val blend = npSwipeBlend(npSwipeProgress(offsetPx(), thresholdPx))
            alpha = blend
            val zoom = 1.06f - 0.06f * blend
            scaleX = zoom
            scaleY = zoom
            translationX = -direction * (1f - blend) * enterFromPx
        }.testTag("np_swipe_neighbour_artwork"),
        corner = 0,
        requestPx = requestPx,
    )
}

@Composable
fun NowPlayingScreen(
    vm: AppViewModel,
    onClose: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onShare: (Song) -> Unit,
    onOpenOutput: () -> Unit = {},
    onOpenAmbient: () -> Unit = {},
    onSongMenu: (Song) -> Unit = {},
    onOpenArtist: (Song) -> Unit = {},
    fixtureLyrics: Boolean = false,
    fixtureLyricsPanel: String = "",
    fixtureVideo: Boolean = false,
    fixtureVideoFullscreen: Boolean = false,
    fixtureLove: Boolean = false,
    onLyricsOpenChanged: (Boolean) -> Unit = {},
    onVideoFullscreenChanged: (Boolean) -> Unit = {},
) {
    // Chrome projection: whole-state collection recomposed the entire
    // Now Playing tree (full-bleed artwork, gradients, controls, lyrics
    // panel) on every 500ms position tick. Position lives in the seek
    // bar / lyric leaves, which collect it themselves.
    // Seed synchronously from the StateFlow value: with an empty
    // initialValue the first composed frame returned early below
    // (current == null), so the morph sheet rose as a blank surface
    // and the whole NP content popped in a frame later -- a core
    // part of the reported flicker on open/drag-up.
    val state by remember(vm) {
        vm.playerState.map { player -> npChromeStateOf(player) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = npChromeSeed(vm),
    )
    val song = state.current ?: return
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    // Fixture flags are rememberSaveable keys so a fixture arriving while
    // Now Playing is already composed still switches lyrics/video mode.
    var showLyrics by rememberSaveable(song.id, fixtureLyrics) {
        mutableStateOf(fixtureLyrics)
    }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    // Up-next bar drags the queue sheet 1:1 (user 2026-12-31):
    // swipe up on the bar opens, swipe down on the sheet closes.
    val queueProgress = remember { Animatable(0f) }
    val queueScope = rememberCoroutineScope()
    val queueDensity = LocalDensity.current
    fun settleQueue(open: Boolean) {
        queueScope.launch {
            if (open) showQueue = true
            queueProgress.animateTo(
                if (open) 1f else 0f,
                spring(dampingRatio = 0.86f, stiffness = 320f),
            )
            if (!open) showQueue = false
        }
    }
    fun dragQueueBy(deltaY: Float) {
        val travel = with(queueDensity) { 520.dp.toPx() }
        queueScope.launch {
            showQueue = true
            queueProgress.snapTo(
                queueDragProgress(queueProgress.value, deltaY, travel),
            )
        }
    }
    LaunchedEffect(showLyrics) { onLyricsOpenChanged(showLyrics) }
    DisposableEffect(Unit) { onDispose { onLyricsOpenChanged(false) } }
    // Video UI mode latches on the user's Video tap (or real video
    // starting) and only the Audio tap releases it. It must NOT be
    // the player's raw isVideoEnabled: that flips true on the video
    // item swap and false ~250ms later when the decoder/service
    // fallback returns to audio, which made the quality chip
    // flicker Otomatis -> Otomatis • 720p -> gone, collapsed the
    // Coming Soon banner and bounced the pill back to Audio on
    // every tap (verdict video 2026-12-29, frames 0.25-4.62s).
    // Playback itself stays honest player state underneath: audio
    // keeps playing while the stable Video UI shows the latched phase overlay.
    // fixtureVideo only previews layout. See VideoQualityPolicy.
    // Latch is a MODE, not per-song: it survives track changes
    // (like the player's video intent) until the Audio tap. The
    // chip height is per-song so a new track never claims the
    // previous track's rendition.
    var videoUiLatched by rememberSaveable { mutableStateOf(false) }
    var latchedVideoHeight by rememberSaveable(song.id) { mutableIntStateOf(0) }
    val rawVideoMode = VideoQualityPolicy.videoUiModeVisible(
        state.isVideoEnabled, fixtureVideo, videoUiLatched,
    )
    // Checked-unavailable song/episode: no Video button, no video
    // surface, no error -- artwork + audio only. The latch itself
    // survives so a later track WITH video resumes Video mode.
    val videoMode = rawVideoMode &&
        (fixtureVideo ||
            state.videoAvailability != VideoAvailability.UNAVAILABLE)
    val showVideoPill = VideoPlaybackPolicy.videoButtonVisible(
        availability = state.videoAvailability,
        isLocal = song.isLocal,
        videoModeLatched = rawVideoMode,
        fixture = fixtureVideo,
    )
    // Cek ketersediaan dulu: resolve (cached) decides whether the
    // Video button exists for this song/episode at all.
    LaunchedEffect(song.id) {
        if (!fixtureVideo) vm.player.checkVideoAvailability()
    }
    LaunchedEffect(state.isVideoEnabled) {
        if (state.isVideoEnabled) videoUiLatched = true
    }
    LaunchedEffect(state.videoHeight) {
        latchedVideoHeight = VideoQualityPolicy.latchedVideoHeight(
            state.videoHeight, latchedVideoHeight,
        )
    }
    // No local videoPending anymore: LOADING is a controller phase,
    // shown once per attempt (see VideoPlaybackPolicy).
    val videoPending = state.videoPhase == VideoPhase.LOADING
    var videoFullscreen by rememberSaveable(song.id, fixtureVideoFullscreen) {
        mutableStateOf(fixtureVideoFullscreen)
    }
    // Root stops the seasonal background loop while fullscreen is up
    // (it is behind NP anyway; this also guarantees a clean surface
    // and zero decoration cost over the video).
    LaunchedEffect(videoFullscreen, videoMode) {
        onVideoFullscreenChanged(videoFullscreen && videoMode)
    }
    DisposableEffect(Unit) {
        onDispose { onVideoFullscreenChanged(false) }
    }
    // One TextureView moved between the inline box and the fullscreen
    // dialog, so the player keeps rendering into the same surface.
    // Created lazily on first video use: audio-only listening (the
    // common case) allocates no surface at all.
    val npContext = LocalContext.current
    val videoSurfaceState = remember { mutableStateOf<TextureView?>(null) }
    fun videoSurface(): TextureView = videoSurfaceState.value
        ?: TextureView(npContext).also { videoSurfaceState.value = it }
    DisposableEffect(Unit) {
        onDispose {
            videoSurfaceState.value?.let { vm.player.detachVideoSurface(it) }
        }
    }
    val videoAspect = if (state.videoWidth > 0 && state.videoHeight > 0) {
        state.videoWidth.toFloat() / state.videoHeight.toFloat()
    } else {
        16f / 9f
    }
    val upNext = state.queue.getOrNull(state.queueIndex + 1)
    val reduceMotion = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    // Artwork swipe-to-change-track (verdict 2026-12-28, kaku fix):
    // the artwork follows the finger 1:1 from the FIRST move event --
    // no touch-slop dead zone, no slop-sized jump when an axis lock
    // finally engages. Arbitration only decides consumption/commit.
    // The neighbour artwork/title/tint blend in with drag progress
    // (crossfade + light zoom), release past the threshold (or a
    // same-direction fling) commits, otherwise a velocity-seeded
    // spring snaps back. A commit with a preview springs the offset
    // TO the threshold (blend 1) under a handoff layer showing the
    // previewed song, then swaps preview->current at offset 0 in one
    // state batch: identical pose, no jump. swipeOffsetPx is read
    // ONLY inside graphicsLayer/drawBehind blocks below, so drag
    // frames never recompose the screen; swipeDir (-1 next / +1
    // previous) changes a few times per gesture and only selects
    // which neighbour is previewed. No backdrop/blur is sampled per
    // frame: translation/alpha/scale on two artwork layers + title
    // block and two flat tint rects, all hard-capped. The spring runs
    // on the vsync frame clock (Animatable), so settle frames adapt
    // to the display rate (120Hz panels get 120fps, never a fixed
    // 60fps tween).
    var swipeOffsetPx by remember { mutableFloatStateOf(0f) }
    var swipeDir by remember { mutableIntStateOf(0) }
    var swipeSnapJob by remember { mutableStateOf<Job?>(null) }
    // Previewed song kept on screen while a commit springs to blend
    // 1; null while merely dragging (preview = live neighbour then).
    var swipeHandoffSong by remember { mutableStateOf<Song?>(null) }
    // Commit swaps artwork instantly under the handoff layer (the
    // 480ms crossfade + entry zoom would otherwise still be mid-flight
    // when the handoff layer lifts, and the pose would jump).
    var swipeInstantSwap by remember { mutableStateOf(false) }
    // Tint continuity across a commit: base frozen at release so the
    // blend keeps lerping old->neighbour while bgTint animates to the
    // new seed underneath; hold keeps the settled neighbour tint
    // until that animation catches up. Cleared together, delayed.
    var swipeTintBase by remember { mutableStateOf<Color?>(null) }
    var swipeTintHold by remember { mutableStateOf<Color?>(null) }
    var swipeTintHoldSongId by remember { mutableStateOf<String?>(null) }
    val swipeScope = rememberCoroutineScope()
    val swipeDensity = LocalDensity.current
    val swipeThresholdPx = with(swipeDensity) { 72.dp.toPx() }
    val repeatAll = state.repeatMode == Player.REPEAT_MODE_ALL
    val swipeNeighbour = when (swipeDir) {
        -1 -> npSwipeNeighbourIndex(
            state.queueIndex, state.queue.size, repeatAll, state.shuffle, next = true,
        )?.let { state.queue.getOrNull(it) }
        1 -> npSwipeNeighbourIndex(
            state.queueIndex, state.queue.size, repeatAll, state.shuffle, next = false,
        )?.let { state.queue.getOrNull(it) }
        else -> null
    }
    // What the preview layers show: the handoff song during a commit
    // settle, else the live neighbour for the current drag direction.
    val swipePreviewSong = swipeHandoffSong ?: swipeNeighbour
    val swipeCanPrevious = npSwipeCanPrevious(
        state.queueIndex, state.queue.size, repeatAll,
    )
    val currentSwipeCanPrevious by rememberUpdatedState(swipeCanPrevious)
    val currentSwipeReduceMotion by rememberUpdatedState(reduceMotion)
    val currentSwipeHandoff by rememberUpdatedState(swipeHandoffSong)
    // pointerInput(Unit) below must never read the plain neighbour
    // val (stale first-composition capture); this stays current.
    val currentSwipeNeighbour by rememberUpdatedState(swipeNeighbour)
    // Warm neighbour seeds while NP is open so the tint blend is
    // ready at first touch, not fetched mid-drag.
    LaunchedEffect(song.id, state.queueIndex) {
        val prev = npSwipeNeighbourIndex(
            state.queueIndex, state.queue.size, repeatAll, state.shuffle,
            next = false,
        )?.let { state.queue.getOrNull(it) }
        val next = npSwipeNeighbourIndex(
            state.queueIndex, state.queue.size, repeatAll, state.shuffle,
            next = true,
        )?.let { state.queue.getOrNull(it) }
        vm.prewarmArtworkSeeds(listOf(prev, next))
    }
    // Neighbour seed for the tint blend. State changes once when the
    // fetch settles; per-frame reads happen in drawBehind only.
    var swipePreviewSeed by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(swipePreviewSong?.id) {
        val preview = swipePreviewSong
        swipePreviewSeed = vm.cachedArtworkSeed(preview)
        if (preview != null && swipePreviewSeed == null &&
            !vm.hasCachedArtworkSeed(preview)
        ) {
            vm.prewarmArtworkSeeds(listOf(preview))
            // Poll the cache briefly: the fetch is a small cached
            // image; this coroutine is cancelled the moment the
            // preview direction/song changes.
            repeat(16) {
                delay(120)
                if (vm.hasCachedArtworkSeed(preview)) {
                    swipePreviewSeed = vm.cachedArtworkSeed(preview)
                    return@LaunchedEffect
                }
            }
        }
    }
    val artworkSeed by vm.artworkSeed.collectAsStateWithLifecycle()
    // State, read only in drawBehind below: the 650ms tint animation
    // used to recompose the whole screen every frame via `by`.
    val bgTintState = animateColorAsState(
        targetValue = artworkSeed ?: Color.Black,
        animationSpec = tween(if (reduceMotion) 0 else 650),
        label = "npBgTint",
    )
    // Background tint for the current swipe blend, draw-phase only:
    // lerp(current tint, neighbour seed, blend). At rest (blend 0)
    // this is exactly the old bgTint, except right after a commit
    // where the hold keeps the neighbour tint until bgTint's 650ms
    // animation arrives at the same color.
    fun swipeBlendedTint(): Color {
        val blend = npSwipeBlend(
            npSwipeProgress(swipeOffsetPx, swipeThresholdPx),
        )
        val neighbourSeed = swipePreviewSeed
        if (blend > 0f && neighbourSeed != null && swipeDir != 0) {
            val base = swipeTintBase ?: bgTintState.value
            return androidx.compose.ui.graphics.lerp(base, neighbourSeed, blend)
        }
        val hold = swipeTintHold
        return if (hold != null && swipeTintHoldSongId == song.id) {
            hold
        } else {
            bgTintState.value
        }
    }
    fun clearSwipeTintHoldLater() {
        val holdSongId = swipeTintHoldSongId
        swipeScope.launch {
            // bgTint tween is 650ms; by 750ms it equals the hold.
            // Guarded by song id: a newer commit's hold must not be
            // cleared by this older timer.
            delay(750)
            if (swipeTintHoldSongId == holdSongId) {
                swipeTintBase = null
                swipeTintHold = null
                swipeTintHoldSongId = null
            }
        }
    }
    /**
     * Release settle: spring [swipeOffsetPx] to [targetPx] seeded
     * with the artwork's visual velocity, then clear the preview in
     * the same batch as the final offset write. Used for cancel
     * (target 0) and commit-with-preview (target dir*threshold, then
     * reset to 0 under the identical handoff pose).
     */
    fun swipeSettle(targetPx: Float, velocityPxPerSec: Float) {
        swipeSnapJob?.cancel()
        val from = swipeOffsetPx
        if (currentSwipeReduceMotion) {
            swipeOffsetPx = 0f
            swipeDir = 0
            swipeHandoffSong = null
            return
        }
        swipeSnapJob = swipeScope.launch {
            if (from != targetPx) {
                Animatable(from).animateTo(
                    targetPx,
                    spring(
                        dampingRatio = 0.92f,
                        stiffness = if (targetPx == 0f) 400f else 520f,
                    ),
                    initialVelocity = velocityPxPerSec,
                ) { swipeOffsetPx = value }
            }
            // One batch: offset home + preview lifted. When target
            // was dir*threshold the handoff layer (blend 1, zoom 1,
            // translation 0) and the current layer at offset 0 are
            // the same image/text/tint, so nothing visibly moves.
            swipeOffsetPx = 0f
            swipeDir = 0
            swipeHandoffSong = null
        }
    }
    fun swipeSnapBack(velocityPxPerSec: Float = 0f) =
        swipeSettle(0f, velocityPxPerSec)
    // Double-tap artwork = love (verdict 2026-12-30): a heart pops
    // at the tap point, then flies into the like button beside the
    // title. Ensure-like only -- double-tap NEVER unlikes; the
    // favorite state flips exactly when the heart lands so the
    // button burst/spring and the flight read as one motion, and
    // every surface stays in sync through the one favorites flow.
    // Already liked: pop + flight replay as affirmation, no state
    // change. Reduce-motion: like instantly, no flight. The
    // overlay is composed only while a flight runs (zero idle
    // cost) and its progress is read in the Canvas draw phase, so
    // flight frames never recompose Now Playing. Animatable runs
    // on the vsync frame clock: 120Hz panels get 120fps.
    var npRootOrigin by remember { mutableStateOf(Offset.Zero) }
    var artworkBounds by remember { mutableStateOf<Rect?>(null) }
    var likeButtonCenter by remember { mutableStateOf<Offset?>(null) }
    var loveFlight by remember { mutableStateOf<LoveFlight?>(null) }
    val loveScope = rememberCoroutineScope()
    // A track change mid-flight cancels it: the heart must never
    // land (or like) on the next song.
    LaunchedEffect(song.id) { loveFlight = null }
    val doubleTapLove: (Offset) -> Unit = { tapInArtwork ->
        val bounds = artworkBounds
        if (bounds != null) {
            val start = bounds.topLeft - npRootOrigin + tapInArtwork
            val target = (likeButtonCenter ?: bounds.center) - npRootOrigin
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            if (reduceMotion) {
                if (!vm.library.isFavorite(song.id)) {
                    vm.library.toggleFavorite(song)
                }
            } else {
                loveFlight = LoveFlight(
                    id = System.nanoTime(), song = song,
                    start = start, target = target,
                )
            }
        }
    }
    val currentDoubleTapLove by rememberUpdatedState(doubleTapLove)
    // Debug fixture (tinydroid): adb cannot inject a double-tap
    // inside the 300ms window reliably, so the fixture fires the
    // exact same doubleTapLove path at the artwork centre for the
    // frame-sequence proof. Never set outside fixture deep links.
    LaunchedEffect(fixtureLove, song.id) {
        if (fixtureLove) {
            var waited = 0
            while (artworkBounds == null && waited < 40) {
                delay(50); waited++
            }
            delay(500)
            artworkBounds?.let { bounds ->
                currentDoubleTapLove(
                    Offset(bounds.width / 2f, bounds.height / 2f),
                )
            }
        }
    }
    // Inline video-unavailable notice: replaces the Audio/Video pill
    // itself for ~2.6s instead of a global toast floating over the
    // lyrics. While it shows, the pill (and its tap target) is gone, so
    // repeated taps cannot spam it; text is the localized string.
    var videoNotice by remember(song.id) { mutableStateOf(false) }
    LaunchedEffect(videoNotice) {
        if (videoNotice) {
            delay(2_600)
            videoNotice = false
        }
    }

    // Instant-swap flag lives only across the commit's song change.
    LaunchedEffect(song.id) {
        if (swipeInstantSwap) {
            delay(80)
            swipeInstantSwap = false
        }
    }

    // The artwork entry zoom is for track changes while NP is open,
    // not for NP opening itself: zooming the full-bleed cover during
    // the morph added a second motion + full-screen re-raster on
    // every open.
    val firstArtworkSongId = remember { song.id }
    // Full-bleed artwork background with a dark gradient (video reference);
    // controls sit in the lower half over it.
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onGloballyPositioned { npRootOrigin = it.boundsInRoot().topLeft }
            .testTag("now_playing"),
    ) {
        // Own layer: the tint animation reads state in draw phase;
        // without a layer it re-recorded the whole NP sheet layer
        // every frame of the 650ms tint tween.
        Box(
            Modifier.fillMaxSize().graphicsLayer {}.drawBehind {
                drawRect(swipeBlendedTint().copy(alpha = 0.55f))
            },
        )
        // Neighbour preview under the current artwork while dragging:
        // composed from the first horizontal pixel (dir follows the
        // offset sign), crossfades+zooms in from the side the track
        // will come from. Same tier-capped request as the current
        // cover, so committing reuses the decoded bitmap.
        if (swipeHandoffSong == null) {
            swipePreviewSong?.let { neighbour ->
                NpSwipePreviewArtwork(
                    song = neighbour,
                    direction = swipeDir,
                    thresholdPx = swipeThresholdPx,
                    enterFromPx = with(swipeDensity) { 48.dp.toPx() },
                    requestPx = DeviceTierPolicy.npArtworkPx(
                        DeviceTierDetector.tier(npContext),
                    ),
                    offsetPx = { swipeOffsetPx },
                )
            }
        }
        AnimatedContent(
            targetState = song,
            transitionSpec = {
                val instant = reduceMotion || swipeInstantSwap
                fadeIn(tween(if (instant) 0 else 480)) togetherWith
                    fadeOut(tween(if (instant) 0 else 480))
            },
            label = "npArtworkCrossfade",
            modifier = Modifier.fillMaxSize().graphicsLayer {
                // Follows the finger 1:1; slight shrink + fade as the
                // neighbour takes over. Layer-phase reads only.
                val blend = npSwipeBlend(
                    npSwipeProgress(swipeOffsetPx, swipeThresholdPx),
                )
                translationX = swipeOffsetPx
                val shrink = 1f - 0.03f * blend
                scaleX = shrink
                scaleY = shrink
                alpha = 1f - 0.35f * blend
            },
        ) { current ->
            var entered by remember(current.id) {
                mutableStateOf(
                    reduceMotion || swipeInstantSwap ||
                        current.id == firstArtworkSongId,
                )
            }
            LaunchedEffect(current.id) { entered = true }
            val zoom by animateFloatAsState(
                targetValue = if (entered) 1f else 1.07f,
                animationSpec = if (reduceMotion) tween(0) else spring(0.9f, 220f),
                label = "npArtworkZoom",
            )
            Artwork(
                current,
                Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom },
                corner = 0,
                // Full-bleed but darkened/gradient-covered: the tier
                // cap (960 FULL / 720 MEDIUM / 640 LOW) is
                // indistinguishable under the gradient and halves
                // decode vs the raw cover.
                requestPx = DeviceTierPolicy.npArtworkPx(
                    DeviceTierDetector.tier(npContext),
                ),
            )
        }
        // Commit handoff ABOVE the current artwork: the previewed
        // song keeps blending to opaque/zoom-1/translation-0 while
        // the offset springs to the threshold; underneath, the real
        // current artwork (same song, instant swap) waits at the
        // offset pose. Lifting this layer at settle is invisible.
        if (swipeHandoffSong != null) {
            swipePreviewSong?.let { neighbour ->
                NpSwipePreviewArtwork(
                    song = neighbour,
                    direction = swipeDir,
                    thresholdPx = swipeThresholdPx,
                    enterFromPx = with(swipeDensity) { 48.dp.toPx() },
                    requestPx = DeviceTierPolicy.npArtworkPx(
                        DeviceTierDetector.tier(npContext),
                    ),
                    offsetPx = { swipeOffsetPx },
                )
            }
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer {}.drawBehind {
                val tint = swipeBlendedTint()
                drawRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to tint.copy(alpha = 0.10f),
                        0.55f to tint.copy(alpha = 0.30f),
                        1f to Color.Black.copy(alpha = 0.72f),
                    ),
                )
            },
        )
        val lyricsScrim = androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (showLyrics) 1f else 0f,
            animationSpec = androidx.compose.animation.core.spring(0.85f, 160f),
            label = "lyricsScrim",
        )
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = lyricsScrim.value }
                .background(Color.Black.copy(alpha = 0.74f)),
        )
        // Remembered: a fresh Brush per recomposition invalidated
        // this full-screen gradient draw for identical pixels.
        val staticGradient = remember {
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.25f),
                0.45f to Color.Black.copy(alpha = 0.45f),
                1f to Color.Black.copy(alpha = 0.88f),
            )
        }
        Box(Modifier.fillMaxSize().background(staticGradient))
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides Color.White,
    ) {
    // Landscape two-pane (Auvalys refs 2027-01-01, NVC copper style,
    // no liquid glass): artwork/lyrics/video left, header+controls
    // right, up-next bar long full-width at the bottom. Portrait keeps
    // the exact previous single column. Blocks are local composable
    // lambdas so both shells share one implementation (no duplicate
    // controls, state, or test tags).
    val wideLandscape = rememberWideLandscape()
    val npHeader: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.pressStretch().testTag("np_close")) {
                Icon(CupertinoChevronDownIcon,
                    contentDescription = stringResource(R.string.close), modifier = Modifier.size(32.dp))
            }
            // Header per Auvalys reference (2027-01-01): small
            // "Lagu sekarang" over the bold album title.
            Column(
                Modifier.weight(1f)
                    .padding(start = 2.dp, end = 10.dp)
                    .testTag("np_header"),
            ) {
                Text(
                    stringResource(R.string.np_header_now),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song.album.isNotBlank()) {
                    Text(
                        song.album,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = Color.White, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Output / share / menu glass capsule: three distinct
            // outline glyphs (cast arcs, share box+arrow, ellipsis) at
            // one size -- the old filled cast next to the share box read
            // as two identical cast icons.
            Row(
                Modifier.tonalSurface(shape = LensShape)
                    .clip(Capsule()).padding(horizontal = 4.dp).testTag("np_actions_capsule"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onOpenOutput, modifier = Modifier.pressStretch().testTag("np_cast")) {
                    Icon(CupertinoCastIcon, contentDescription = stringResource(R.string.np_cast),
                        modifier = Modifier.size(23.dp))
                }
                IconButton(onClick = { onShare(song) }, modifier = Modifier.pressStretch().testTag("np_share")) {
                    Icon(CupertinoShareIcon, contentDescription = stringResource(R.string.share),
                        modifier = Modifier.size(23.dp))
                }
                IconButton(onClick = { onSongMenu(song) }, modifier = Modifier.pressStretch().testTag("np_menu")) {
                    Icon(CupertinoMoreIcon, contentDescription = stringResource(R.string.more_options),
                        modifier = Modifier.size(23.dp))
                }
            }
        }
    }
    val npContent: @Composable (Modifier) -> Unit = { contentModifier ->
        AnimatedContent(
            targetState = when {
                showLyrics -> "lyrics"
                videoMode -> "video"
                else -> "artwork"
            },
            transitionSpec = {
                // Sequential, never crossfade (double-exposure
                // verdict): artwork/video/lyrics are transparent
                // over the full-bleed cover, so the old simultaneous
                // fade+slide+scale kept BOTH modes' text/picture
                // readable stacked. The outgoing mode is gone in
                // 120ms; only then does the incoming one fade+rise.
                val enter = if (reduceMotion) {
                    fadeIn(androidx.compose.animation.core.tween(0))
                } else {
                    fadeIn(
                        androidx.compose.animation.core.tween(
                            200, delayMillis = 110, easing = EuristicMotion.easing,
                        ),
                    ) + androidx.compose.animation.slideInVertically(
                        androidx.compose.animation.core.tween(
                            260, delayMillis = 110, easing = EuristicMotion.easing,
                        ),
                    ) { it / 14 }
                }
                val exit = if (reduceMotion) {
                    fadeOut(androidx.compose.animation.core.tween(0))
                } else {
                    fadeOut(
                        androidx.compose.animation.core.tween(
                            120, easing = EuristicMotion.easing,
                        ),
                    )
                }
                (enter togetherWith exit).apply {
                    targetContentZIndex = 1f
                }
            },
            label = "nowPlayingContent",
            modifier = contentModifier,
        ) { mode ->
            when (mode) {
                "lyrics" -> LyricsView(vm, onOpenEqualizer = onOpenEqualizer, fixturePanel = fixtureLyricsPanel)
                "video" -> Box(
                    Modifier.fillMaxSize().clip(RoundedRectangle(26.dp))
                        .background(Color.Black).testTag("np_video_surface"),
                    contentAlignment = Alignment.Center,
                ) {
                    // TextureView, NOT SurfaceView (verdict HP
                    // 2027-01-01 video tidak tampil inline): a
                    // SurfaceView punches a hole in the window and
                    // renders BELOW it, so the opaque full-bleed
                    // artwork background + gradients behind this
                    // column filled the hole and hid the picture
                    // even after the in-box artwork base was removed
                    // (d16ce58); fullscreen worked only as a separate
                    // window with no background. TextureView renders
                    // in the hierarchy: background, crossfade overlay,
                    // badge and loading state compose above it.
                    val videoAlpha by animateFloatAsState(
                        targetValue = if (state.isVideoEnabled &&
                            state.videoFrameRendered
                        ) 1f else 0f,
                        animationSpec = androidx.compose.animation.core.tween(
                            if (reduceMotion) 0 else 320,
                            easing = EuristicMotion.easing,
                        ),
                        label = "videoCrossfade",
                    )
                    // SINGLE OWNER: while fullscreen is up, the inline
                    // box must not compose the shared TextureView at
                    // all. Both composing fought over the one view
                    // (factory removeView stealing it back and forth),
                    // leaving fullscreen small/black and inline empty
                    // (verdict HP 2027-01-01).
                    if (state.isVideoEnabled && !videoFullscreen) {
                        BoxWithConstraints(
                            Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            val surfaceModifier = if (maxWidth / videoAspect <= maxHeight) {
                                Modifier.fillMaxWidth().aspectRatio(videoAspect)
                            } else {
                                Modifier.fillMaxHeight().aspectRatio(videoAspect)
                            }
                            AndroidView(
                                factory = {
                                    val surface = videoSurface()
                                    (surface.parent as? android.view.ViewGroup)
                                        ?.removeView(surface)
                                    vm.player.attachVideoSurface(surface)
                                    surface
                                },
                                modifier = surfaceModifier.onSizeChanged {
                                    if (it.width > 0 && it.height > 0) {
                                        vm.player.attachVideoSurface(videoSurface())
                                    }
                                },
                                update = { surface ->
                                    vm.player.attachVideoSurface(surface)
                                },
                            )
                        }
                      }
                    if (videoAlpha < 0.99f) {
                        Box(
                            Modifier.fillMaxSize()
                                .graphicsLayer { alpha = 1f - videoAlpha },
                        ) {
                            Artwork(song, Modifier.fillMaxSize(), corner = 26, requestPx = 720)
                        }
                    }
                    Badge(
                        stringResource(R.string.np_video_badge),
                        Modifier.align(Alignment.TopStart).padding(14.dp),
                    )
                    if (videoMode && state.videoPhase == VideoPhase.PLAYING) {
                        IconButton(
                            onClick = { videoFullscreen = true },
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(10.dp).pressStretch()
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .testTag("np_video_fullscreen"),
                        ) {
                            Icon(
                                Icons.Rounded.Fullscreen,
                                contentDescription = stringResource(
                                    R.string.np_video_fullscreen,
                                ),
                                tint = Color.White,
                            )
                        }
                    }
                    // ONE overlay, driven by the controller's video
                    // phase alone (VideoPlaybackPolicy.overlay):
                    // LOADING once per attempt (spinner + text on a
                    // solid scrim, no Lottie), ERROR only on a real
                    // latched failure (user Lottie + clear text +
                    // Coba lagi), nothing over PLAYING. Resolving /
                    // buffering blips underneath never toggle it --
                    // deriving it from those booleans was the flicker
                    // tumpang tindih artwork the user reported.
                    // Crossfade between overlay states only (220ms
                    // fade, no scale/layout animation): smooth on
                    // the frame clock, zero work while PLAYING/idle.
                    AnimatedContent(
                        targetState = VideoPlaybackPolicy.overlay(state.videoPhase),
                        transitionSpec = {
                            val enter = fadeIn(
                                androidx.compose.animation.core.tween(
                                    if (reduceMotion) 0 else 220,
                                    easing = EuristicMotion.easing,
                                ),
                            )
                            val exit = fadeOut(
                                androidx.compose.animation.core.tween(
                                    if (reduceMotion) 0 else 160,
                                    easing = EuristicMotion.easing,
                                ),
                            )
                            enter togetherWith exit
                        },
                        label = "videoOverlay",
                    ) { overlayState ->
                    when (overlayState) {
                        VideoOverlay.LOADING -> Column(
                            Modifier.fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.88f))
                                .testTag("np_video_loading"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(color = Color.White)
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.video_loading_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                        VideoOverlay.ERROR -> Column(
                            Modifier.fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.88f))
                                .testTag("np_video_error"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            VideoErrorLottie(
                                Modifier.fillMaxWidth()
                                    .widthIn(max = 420.dp)
                                    .padding(horizontal = 10.dp)
                                    .aspectRatio(1120f / 960f)
                                    .testTag("np_video_error_lottie"),
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                stringResource(R.string.video_error_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(
                                Modifier.clip(Capsule())
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .pressTap { vm.player.retryVideo() }
                                    .padding(horizontal = 20.dp, vertical = 11.dp)
                                    .testTag("np_video_retry"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.retry),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                            }
                        }
                        VideoOverlay.NONE -> Unit
                    }
                    }
                }
                else -> Box(
                    Modifier.fillMaxSize()
                        .testTag("np_artwork_swipe")
                        // Swipe banner = next/previous track. Observe
                        // in Initial; the artwork follows the finger
                        // 1:1 from the first move event, BEFORE any
                        // axis lock -- the lock (4dp, x-dominant)
                        // only decides consumption + commit rights,
                        // so there is no slop dead zone and no jump
                        // when it engages. A vertical lock springs
                        // the provisional offset home and consumes
                        // nothing. Release: commit springs to the
                        // threshold under the handoff layer, cancel
                        // springs home, both seeded with the
                        // artwork's visual velocity (no velocity
                        // discontinuity = no lompat). pointerInput
                        // (Unit): a track change mid-swipe must not
                        // restart the detector and lose the up.
                        .pointerInput(Unit) {
                            // 1:1 until 132dp (well past the 72dp
                            // commit threshold), resisting to 180dp.
                            val softPx = 132.dp.toPx()
                            val hardPx = 180.dp.toPx()
                            val thresholdPx = 72.dp.toPx()
                            val flingPxPerSec = 700.dp.toPx()
                            val minFlingTravelPx = 24.dp.toPx()
                            val lockPx = 4.dp.toPx()
                            val verticalLockPx = 14.dp.toPx()
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitPointerEvent(PointerEventPass.Initial)
                                        .changes.firstOrNull {
                                            it.pressed && !it.previousPressed
                                        } ?: continue
                                    // Commit handoff still settling
                                    // (~150ms): a new swipe would
                                    // preview the wrong song. Taps
                                    // pass through untouched.
                                    if (currentSwipeHandoff != null) continue
                                    swipeSnapJob?.cancel()
                                    swipeSnapJob = null
                                    val id = down.id
                                    val downPos = down.position
                                    val baseOffset = swipeOffsetPx
                                    val tracker = VelocityTracker()
                                    tracker.addPosition(down.uptimeMillis, down.position)
                                    var axis = MiniDragAxis.NONE
                                    var total = Offset.Zero
                                    var armed = false
                                    var cancelled = false
                                    var cancelHandled = false
                                    var released = false
                                    while (!released) {
                                        val event = awaitPointerEvent(
                                            PointerEventPass.Initial,
                                        )
                                        val change = event.changes
                                            .firstOrNull { it.id == id } ?: continue
                                        if (event.changes.any {
                                                it.id != id && it.pressed &&
                                                    !it.previousPressed
                                            }
                                        ) {
                                            cancelled = true
                                        }
                                        total = change.position - downPos
                                        if (change.pressed) {
                                            tracker.addPosition(
                                                change.uptimeMillis, change.position,
                                            )
                                            if (!cancelled &&
                                                axis == MiniDragAxis.NONE
                                            ) {
                                                val ax = kotlin.math.abs(total.x)
                                                val ay = kotlin.math.abs(total.y)
                                                axis = when {
                                                    ax >= lockPx && ax > ay ->
                                                        MiniDragAxis.HORIZONTAL
                                                    ay >= verticalLockPx &&
                                                        ay > ax * 1.5f ->
                                                        MiniDragAxis.VERTICAL
                                                    else -> MiniDragAxis.NONE
                                                }
                                                if (axis == MiniDragAxis.VERTICAL &&
                                                    swipeOffsetPx != 0f
                                                ) {
                                                    // Provisional follow
                                                    // returns home; the
                                                    // vertical gesture
                                                    // owns the finger now.
                                                    swipeSnapBack()
                                                }
                                            }
                                            if (cancelled) {
                                                if (axis == MiniDragAxis.HORIZONTAL) {
                                                    change.consume()
                                                }
                                                if (!cancelHandled &&
                                                    swipeOffsetPx != 0f
                                                ) {
                                                    cancelHandled = true
                                                    val velocity =
                                                        tracker.calculateVelocity()
                                                    swipeSnapBack(
                                                        npSwipeSpringVelocityPxPerSec(
                                                            velocity.x,
                                                            npSwipeVisualDerivative(
                                                                total.x,
                                                                currentSwipeCanPrevious,
                                                                softPx, hardPx,
                                                            ),
                                                        ),
                                                    )
                                                }
                                            } else if (axis != MiniDragAxis.VERTICAL) {
                                                if (axis == MiniDragAxis.HORIZONTAL) {
                                                    change.consume()
                                                }
                                                if (!currentSwipeReduceMotion) {
                                                    swipeOffsetPx = (
                                                        baseOffset +
                                                            npSwipeVisualPx(
                                                                total.x,
                                                                currentSwipeCanPrevious,
                                                                softPx, hardPx,
                                                            )
                                                        ).coerceIn(-hardPx, hardPx)
                                                    // Dir follows the
                                                    // offset sign: it
                                                    // flips only through
                                                    // 0 (blend 0, preview
                                                    // invisible), so the
                                                    // neighbour never pops.
                                                    if (swipeOffsetPx != 0f) {
                                                        swipeDir =
                                                            if (swipeOffsetPx < 0f) {
                                                                -1
                                                            } else {
                                                                1
                                                            }
                                                    }
                                                }
                                                if (axis == MiniDragAxis.HORIZONTAL) {
                                                    val action = miniDragReleaseAction(
                                                        axis, total, Offset.Zero,
                                                        thresholdPx, thresholdPx,
                                                        flingPxPerSec,
                                                        minFlingTravelPx,
                                                    )
                                                    val nowArmed =
                                                        action == MiniDragAction.NEXT ||
                                                            (
                                                                action ==
                                                                    MiniDragAction.PREVIOUS &&
                                                                    currentSwipeCanPrevious
                                                                )
                                                    if (nowArmed && !armed) {
                                                        haptics.performHapticFeedback(
                                                            HapticFeedbackType.SegmentTick,
                                                        )
                                                    }
                                                    armed = nowArmed
                                                }
                                            }
                                        } else {
                                            released = true
                                            tracker.addPosition(
                                                change.uptimeMillis,
                                                change.position,
                                            )
                                            val velocity =
                                                tracker.calculateVelocity()
                                            val visualVelocity =
                                                npSwipeSpringVelocityPxPerSec(
                                                    velocity.x,
                                                    npSwipeVisualDerivative(
                                                        total.x,
                                                        currentSwipeCanPrevious,
                                                        softPx, hardPx,
                                                    ),
                                                )
                                            if (axis == MiniDragAxis.HORIZONTAL &&
                                                !cancelHandled
                                            ) {
                                                change.consume()
                                                val action = if (
                                                    cancelled ||
                                                    event.type !=
                                                    PointerEventType.Release
                                                ) {
                                                    MiniDragAction.NONE
                                                } else {
                                                    miniDragReleaseAction(
                                                        axis, total,
                                                        Offset(velocity.x, velocity.y),
                                                        thresholdPx, thresholdPx,
                                                        flingPxPerSec,
                                                        minFlingTravelPx,
                                                    )
                                                }
                                                val committed =
                                                    action == MiniDragAction.NEXT ||
                                                        (
                                                            action ==
                                                                MiniDragAction.PREVIOUS &&
                                                                currentSwipeCanPrevious
                                                            )
                                                if (committed) {
                                                    haptics.performHapticFeedback(
                                                        HapticFeedbackType.SegmentTick,
                                                    )
                                                    val preview =
                                                        currentSwipeNeighbour
                                                    val hasPreview = preview != null &&
                                                        !currentSwipeReduceMotion
                                                    if (preview != null && hasPreview) {
                                                        val seed = swipePreviewSeed
                                                        if (seed != null) {
                                                            swipeTintBase =
                                                                bgTintState.value
                                                            swipeTintHold = seed
                                                            swipeTintHoldSongId =
                                                                preview.id
                                                        }
                                                        swipeHandoffSong = preview
                                                        swipeInstantSwap = true
                                                    }
                                                    if (action == MiniDragAction.NEXT) {
                                                        vm.player.next()
                                                    } else {
                                                        vm.player
                                                            .skipToPreviousTrack()
                                                    }
                                                    swipeSettle(
                                                        npSwipeReleaseTargetPx(
                                                            committed = true,
                                                            hasPreview = hasPreview,
                                                            direction = swipeDir,
                                                            thresholdPx = thresholdPx,
                                                        ),
                                                        visualVelocity,
                                                    )
                                                    if (hasPreview &&
                                                        swipeTintHold != null
                                                    ) {
                                                        clearSwipeTintHoldLater()
                                                    }
                                                } else {
                                                    // Cancel: spring home
                                                    // with the finger's
                                                    // visual velocity.
                                                    swipeSnapBack(visualVelocity)
                                                }
                                            } else if (!cancelHandled &&
                                                axis == MiniDragAxis.NONE &&
                                                swipeOffsetPx != 0f
                                            ) {
                                                // Provisional follow
                                                // released before any
                                                // lock: spring home.
                                                swipeSnapBack(visualVelocity)
                                            }
                                            // VERTICAL lock / handled
                                            // cancel: settle already
                                            // running, nothing to do.
                                        }
                                    }
                                }
                            }
                        },
                ) {
                    // Landscape (Auvalys ref 2027-01-01, NVC style):
                    // square artwork card in the left pane instead of
                    // the portrait full-bleed cover showing through.
                    if (wideLandscape) {
                        Box(
                            Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Artwork(
                                song,
                                Modifier.fillMaxHeight(0.94f).aspectRatio(1f)
                                    .testTag("np_landscape_artwork"),
                                corner = 24, requestPx = 720,
                            )
                        }
                    }
                    // Double-tap anywhere on the artwork = love.
                    // The swipe handler above observes in Initial
                    // and consumes horizontal drags, so a swipe
                    // never also fires this; a still double-tap
                    // reaches here untouched.
                    Box(
                        Modifier.fillMaxSize()
                            .testTag("np_artwork_double_tap")
                            .onGloballyPositioned {
                                artworkBounds = it.boundsInRoot()
                            }
                            .pointerInput(song.id) {
                                detectTapGestures(
                                    onDoubleTap = { offset ->
                                        currentDoubleTapLove(offset)
                                    },
                                )
                            },
                    )
                }
            }
        }
    }
    val npControls: @Composable () -> Unit = {
        Spacer(Modifier.height(14.dp))
        // Video button exists only for songs/episodes checked to
        // have playable video; it fades/expands in once the check
        // lands instead of popping or erroring.
        AnimatedVisibility(
            visible = showVideoPill,
            enter = fadeIn(
                androidx.compose.animation.core.tween(
                    if (reduceMotion) 0 else 220,
                    easing = EuristicMotion.easing,
                ),
            ) + expandVertically(
                androidx.compose.animation.core.tween(
                    if (reduceMotion) 0 else 220,
                    easing = EuristicMotion.easing,
                ),
            ),
            exit = fadeOut(
                androidx.compose.animation.core.tween(
                    if (reduceMotion) 0 else 160,
                    easing = EuristicMotion.easing,
                ),
            ) + shrinkVertically(
                androidx.compose.animation.core.tween(
                    if (reduceMotion) 0 else 160,
                    easing = EuristicMotion.easing,
                ),
            ),
        ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (videoNotice) {
            Row(
                Modifier.clip(Capsule())
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 9.dp)
                    .testTag("np_video_notice"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Videocam, contentDescription = null,
                    tint = Color.White, modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    stringResource(R.string.np_video_unavailable),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(Capsule())
                    .background(Color.White.copy(alpha = 0.14f))
                    .padding(4.dp)
                    .testTag("np_audio_video_pill"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AudioVideoSegment(
                    icon = Icons.Rounded.MusicNote,
                    label = stringResource(R.string.np_audio),
                    active = !videoMode && !videoPending,
                    testTag = "np_audio_toggle",
                ) {
                    // Audio tap is the only thing that releases the
                    // Video UI latch; also drop the stale video error
                    // so its banner does not linger in Audio mode.
                    videoUiLatched = false
                    if (state.error?.contains("video") == true) {
                        vm.player.clearError()
                    }
                    vm.player.setVideoEnabled(false)
                }
                AudioVideoSegment(
                    icon = Icons.Rounded.Videocam,
                    label = stringResource(R.string.np_video),
                    active = videoMode || videoPending,
                    testTag = "np_video_toggle",
                ) {
                    if (song.isLocal && !fixtureVideo) {
                        videoNotice = true
                    } else {
                        // Latch first, in the same tap: chip + overlay
                        // appear once and stay, whatever the player
                        // resolve/fallback does underneath. Tapping
                        // again while latched retries the real video
                        // path without the UI collapsing.
                        videoUiLatched = true
                        if (!state.isVideoEnabled) {
                            // Also the retry path from the latched
                            // error: a user tap always may retry.
                            vm.player.setVideoEnabled(true)
                        }
                    }
                }
            }
            // Video quality chip: Video mode only (never a stray
            // "144p" badge beside the Audio pill). Same persisted
            // choice as Settings.
            // Picking while video plays re-constrains ABR live in the
            // service — no restart, position/speed untouched. The
            // label shows the rendition actually playing under
            // OTOMATIS so the adaptation is visible, not claimed.
            if (VideoQualityPolicy.qualityChipVisible(videoMode || videoUiLatched, videoPending)) {
                Spacer(Modifier.width(8.dp))
                var qualityMenuOpen by remember(song.id) { mutableStateOf(false) }
                val quality = state.videoQuality
                val qualityLabel = when {
                    state.videoQualityHeight > 0 ->
                        state.availableVideoQualities
                            .firstOrNull { it.height == state.videoQualityHeight }
                            ?.label ?: "${state.videoQualityHeight}p"
                    quality.isAuto -> stringResource(R.string.pb_quality_auto)
                    else -> quality.label
                }
                // Latched height: fallback resets the player's
                // videoHeight to 0, which flipped the label
                // "Otomatis • 720p" -> "Otomatis" mid-flicker.
                val chipHeight = VideoQualityPolicy.latchedVideoHeight(
                    state.videoHeight, latchedVideoHeight,
                )
                val actualLabel = if (videoMode && chipHeight > 0 &&
                    state.videoQualityHeight == 0 &&
                    (quality.isAuto || chipHeight != quality.height)
                ) {
                    " \u2022 ${chipHeight}p"
                } else {
                    ""
                }
                Box {
                    Row(
                        Modifier.clip(Capsule())
                            .background(Color.White.copy(alpha = 0.14f))
                            .pressTap { qualityMenuOpen = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("np_video_quality_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            qualityLabel + actualLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White, maxLines = 1,
                        )
                    }
                    DropdownMenu(
                        expanded = qualityMenuOpen,
                        onDismissRequest = { qualityMenuOpen = false },
                        containerColor = Color(0xFF14181B).copy(alpha = 0.88f),
                        shape = TonalMenuShape,
                        border = tonalMenuBorder(),
                        modifier = Modifier.testTag("np_video_quality_menu"),
                    ) {
                        // Otomatis (ABR adaptif jaringan) + daftar
                        // resolusi NYATA dari format source lagu/
                        // episode ini (user 2026-12-30) — bukan enum
                        // tebakan. Belum ter-resolve = hanya Otomatis.
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(stringResource(R.string.pb_quality_auto))
                                    Text(
                                        stringResource(R.string.video_quality_auto_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    if (state.videoQualityHeight == 0 && quality.isAuto) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                qualityMenuOpen = false
                                vm.updateSettings {
                                    it.copy(
                                        videoQuality = VideoQuality.OTOMATIS,
                                        videoQualityHeight = 0,
                                    )
                                }
                            },
                            modifier = Modifier.testTag("np_video_quality_OTOMATIS"),
                        )
                        state.availableVideoQualities.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                leadingIcon = {
                                    Icon(
                                        if (state.videoQualityHeight == option.height) {
                                            Icons.Rounded.CheckCircle
                                        } else {
                                            Icons.Rounded.RadioButtonUnchecked
                                        },
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    qualityMenuOpen = false
                                    vm.updateSettings {
                                        it.copy(videoQualityHeight = option.height)
                                    }
                                },
                                modifier = Modifier.testTag(
                                    "np_video_quality_${option.height}p",
                                ),
                            )
                        }
                    }
                }
            }
            }
            }
            Spacer(Modifier.height(12.dp))
        }
        }
        if (state.videoNotice == "video_metered_lowres" && videoMode) {
            Text(
                stringResource(R.string.np_video_metered_lowres),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.padding(bottom = 10.dp).testTag("np_video_metered_notice"),
            )
        }
        if (song.isPodcastEpisode) {
            // Episode speed control: tap cycles 0.75x..2x, persisted by
            // the player like the settings speed.
            val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
            val speedLabel = if (state.speed % 1f == 0f) {
                "${state.speed.toInt()}x"
            } else {
                "${state.speed}x"
            }
            Row(
                Modifier.clip(Capsule())
                    .background(Color.White.copy(alpha = 0.14f))
                    .pressTap {
                        val next = speeds.firstOrNull { it > state.speed + 0.01f }
                            ?: speeds.first()
                        vm.player.setSpeed(next)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("np_speed_chip"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.np_speed, speedLabel),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Title/artist crossfade with the artwork swipe: current
            // block (defines the height, incl. lyric-under-title)
            // fades/slides out with the same eased blend as the
            // artwork/tint, preview block fades/slides in over it and
            // lands at translation 0 / alpha 1 exactly when the
            // commit handoff lifts. Layer-phase reads only, no
            // recomposition per frame.
            // Lyric-under-title has no preview counterpart: fade it
            // out while swiping and back in after settle instead of
            // popping at the handoff swap.
            val lyricUnderTitleAlpha = animateFloatAsState(
                targetValue = if (swipeDir == 0) 1f else 0f,
                animationSpec = if (reduceMotion) {
                    tween(0)
                } else {
                    spring(dampingRatio = 0.92f, stiffness = 400f)
                },
                label = "npLyricUnderTitleAlpha",
            )
            Box(Modifier.weight(1f)) {
            Column(
                Modifier.graphicsLayer {
                    val blend = npSwipeBlend(
                        npSwipeProgress(swipeOffsetPx, swipeThresholdPx),
                    )
                    alpha = 1f - blend
                    translationX = swipeOffsetPx * 0.45f
                },
            ) {
                // Long titles wrap to 2 lines at a stepped-down size
                // instead of a hard 1-line ellipsis cut (verdict
                // 2026-12-28: judul terpotong aneh).
                Text(
                    song.title,
                    style = if (song.title.length > 30) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.headlineMedium
                    },
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                // Artist + album as ONE ellipsizing text: two sibling
                // texts squeezed each other (album collapsed to a
                // 1-char ellipsis when the artist was long).
                Text(
                    if (song.album.isBlank()) song.artist
                    else "${song.artist} • ${song.album}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.pressStretch()
                        .clip(RoundedRectangle(8.dp))
                        .pressTap(enabled = swipeDir == 0) { onOpenArtist(song) }
                        .padding(vertical = 2.dp)
                        .testTag("np_artist"),
                )
                if (!showLyrics) {
                    Box(
                        Modifier.graphicsLayer {
                            alpha = lyricUnderTitleAlpha.value
                        },
                    ) {
                        NpLyricUnderTitle(vm) { showLyrics = true }
                    }
                }
            }
            swipePreviewSong?.let { neighbour ->
                val enterFromPx = with(swipeDensity) { 40.dp.toPx() }
                Column(
                    Modifier.graphicsLayer {
                        val blend = npSwipeBlend(
                            npSwipeProgress(swipeOffsetPx, swipeThresholdPx),
                        )
                        alpha = blend
                        // Ends at exactly 0 when blend = 1 (commit
                        // handoff pose == current title at rest).
                        translationX = -swipeDir * (1f - blend) * enterFromPx +
                            swipeOffsetPx * 0.2f * (1f - blend)
                    }.testTag("np_swipe_neighbour_title"),
                ) {
                    Text(
                        neighbour.title,
                        style = if (neighbour.title.length > 30) {
                            MaterialTheme.typography.headlineSmall
                        } else {
                            MaterialTheme.typography.headlineMedium
                        },
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (neighbour.album.isBlank()) {
                            neighbour.artist
                        } else {
                            "${neighbour.artist} • ${neighbour.album}"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
            }
            LikeHeartButton(
                liked = favorites.any { it.id == song.id },
                songId = song.id,
                onToggle = { vm.library.toggleFavorite(song) },
                modifier = Modifier.size(48.dp).onGloballyPositioned {
                    likeButtonCenter = it.boundsInRoot().center
                },
                iconSize = 30.dp,
                burst = true,
                testTag = "np_like",
                background = Color.White.copy(alpha = 0.14f),
            )
        }

        // Video failure is explained by the latched error overlay
        // on the video area itself; a second red banner under the
        // title would duplicate it and push the layout.
        val visibleError = state.error?.takeUnless {
            it == "video_unavailable" && videoMode
        }
        visibleError?.let { errorCode ->
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp)
                    .clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("np_error_banner"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(
                        when {
                            errorCode.contains("autoplay") -> R.string.error_autoplay_failed
                            errorCode == "video_metered_disabled" ->
                                R.string.np_video_metered_disabled
                            errorCode.contains("video") -> R.string.np_video_unavailable_song
                            errorCode.contains("age") -> if (song.isPodcastEpisode) {
                                R.string.error_episode_age
                            } else {
                                R.string.error_stream_age
                            }
                            errorCode.contains("no_direct_format") ->
                                if (song.isPodcastEpisode) {
                                    R.string.error_episode_no_format
                                } else {
                                    R.string.error_stream_no_format
                                }
                            errorCode.contains("login") -> if (song.isPodcastEpisode) {
                                R.string.error_episode_login
                            } else {
                                R.string.error_stream_login
                            }
                            errorCode.contains("unplayable") ->
                                if (song.isPodcastEpisode) {
                                    R.string.error_episode_unplayable
                                } else {
                                    R.string.error_stream_unplayable
                                }
                            errorCode.contains("network") || errorCode.contains("offline") ->
                                R.string.error_offline
                            song.isPodcastEpisode -> R.string.error_episode_stream
                            else -> R.string.error_stream
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { vm.player.retryPlayback() },
                    modifier = Modifier.pressStretch().testTag("np_error_retry"),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
        }

        NpSeekBar(vm, song)

        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (song.isPodcastEpisode) {
                Spacer(Modifier.size(48.dp))
            } else IconButton(
                onClick = { showLyrics = !showLyrics },
                modifier = Modifier.pressStretch().size(48.dp).clip(CircleShape)
                    .background(if (showLyrics) Color.White else Color.Transparent)
                    .testTag("np_lyrics_toggle"),
            ) {
                Icon(
                    Icons.Rounded.Lyrics, contentDescription = stringResource(R.string.lyrics),
                    tint = if (showLyrics) Color.Black else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(26.dp),
                )
            }
            // Per-button press counters: only the pressed glyph
            // lunges, never its neighbours (user 2026-12-30).
            var prevPresses by remember { mutableIntStateOf(0) }
            var nextPresses by remember { mutableIntStateOf(0) }
            IconButton(
                onClick = { prevPresses++; vm.player.previous() },
                modifier = Modifier.pressStretch().testTag("np_previous"),
            ) {
                SkipMorphIcon(next = false, trigger = prevPresses, tint = Color.White,
                    modifier = Modifier.size(40.dp))
            }
            Surface(
                shape = CircleShape, color = TonalCopper,
                modifier = Modifier.pressStretch().size(68.dp).clip(CircleShape)
                    .pressTap { vm.player.togglePlayPause() }.testTag("np_play_pause"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (state.resolving) {
                        CircularProgressIndicator(
                            color = TonalOnCopper, modifier = Modifier.size(28.dp),
                        )
                    } else {
                        PlayPauseMorphIcon(
                            isPlaying = state.isPlaying,
                            tint = TonalOnCopper,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                }
            }
            IconButton(
                onClick = { nextPresses++; vm.player.next() },
                modifier = Modifier.pressStretch().testTag("np_next"),
            ) {
                SkipMorphIcon(next = true, trigger = nextPresses, tint = Color.White,
                    modifier = Modifier.size(40.dp))
            }
            IconButton(onClick = onOpenEqualizer, modifier = Modifier.pressStretch().testTag("np_equalizer")) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.equalizer),
                    tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(28.dp),
                )
            }
        }

    }
    val npQueueBar: @Composable () -> Unit = {
        if (upNext != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.pressStretch().fillMaxWidth()
                    .tonalSurface(shape = RoundedCornerShape(24.dp))
                    .clip(RoundedRectangle(24.dp))
                    .pointerInput(Unit) {
                        var velocityY = 0f
                        var lastTime = 0L
                        detectVerticalDragGestures(
                            onDragStart = { showQueue = true; velocityY = 0f },
                            onDragEnd = {
                                settleQueue(
                                    queueDragSettlesOpen(
                                        queueProgress.value, velocityY,
                                    ),
                                )
                            },
                            onDragCancel = {
                                settleQueue(queueProgress.value > 0.35f)
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            val now = change.uptimeMillis
                            if (lastTime > 0L && now > lastTime) {
                                velocityY = dragAmount /
                                    ((now - lastTime) / 1000f)
                            }
                            lastTime = now
                            dragQueueBy(dragAmount)
                        }
                    }
                    .pressTap { settleQueue(true) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("np_up_next"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(upNext, Modifier.size(36.dp), corner = 10, requestPx = 128)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.np_up_next),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.65f))
                        if (upNext.isRecommended) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.queue_recommended),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier
                                    .clip(RoundedRectangle(999.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                    .testTag("np_up_next_recommended"),
                            )
                        }
                    }
                    Text(upNext.title, style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (upNext.isRecommended && upNext.recommendationSeed.isNotBlank()) {
                        Text(
                            stringResource(
                                R.string.autoplay_reason, upNext.recommendationSeed,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.65f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("np_up_next_reason"),
                        )
                    }
                }
                IconButton(
                    onClick = { vm.player.toggleShuffle() },
                    modifier = Modifier.pressStretch().size(44.dp).clip(CircleShape)
                        .background(if (state.shuffle) Color.White else Color.Transparent)
                        .testTag("np_shuffle"),
                ) {
                    AnimatedShuffleIcon(
                        state.shuffle,
                        if (state.shuffle) Color.Black else Color.White.copy(alpha = 0.75f),
                    )
                }
                IconButton(
                    onClick = { vm.player.cycleRepeat() },
                    modifier = Modifier.pressStretch().size(44.dp).clip(CircleShape)
                        .background(
                            if (state.repeatMode != Player.REPEAT_MODE_OFF) Color.White
                            else Color.Transparent,
                        )
                        .testTag("np_repeat"),
                ) {
                    AnimatedRepeatIcon(
                        state.repeatMode,
                        if (state.repeatMode != Player.REPEAT_MODE_OFF) Color.Black
                        else Color.White.copy(alpha = 0.75f),
                    )
                }
            }
        }
    }
    if (wideLandscape) {
        Column(
            modifier = Modifier.fillMaxSize().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("np_landscape"),
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1.05f).fillMaxHeight()) {
                    npContent(Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(28.dp))
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    npHeader()
                    npControls()
                }
            }
            npQueueBar()
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            npHeader()
            npContent(Modifier.weight(1f))
            npControls()
            npQueueBar()
        }
    }
        loveFlight?.let { flight ->
            NpLoveFlightOverlay(
                flight = flight,
                onArrive = {
                    // Land = like, exactly once, only if this song
                    // is still current and not already liked (the
                    // button may have been tapped mid-flight).
                    fun ensureLiked() {
                        if (vm.playerState.value.current?.id ==
                            flight.song.id &&
                            !vm.library.isFavorite(flight.song.id)
                        ) {
                            vm.library.toggleFavorite(flight.song)
                        }
                    }
                    ensureLiked()
                    // The 350ms anti-double-toggle gate can reject
                    // the landing toggle if the user unliked via
                    // the button a split second before the
                    // double-tap; one delayed retry keeps the
                    // landed heart and the state in sync.
                    if (!vm.library.isFavorite(flight.song.id)) {
                        loveScope.launch {
                            delay(420)
                            ensureLiked()
                        }
                    }
                },
                onDone = {
                    if (loveFlight?.id == flight.id) loveFlight = null
                },
            )
        }

    }
    }

    if (videoFullscreen && videoMode) {
        // Fullscreen is an overlay in the SAME window, not a Dialog:
        // a Dialog window kept its portrait bounds across the forced
        // landscape rotation, so the video rendered small in the left
        // corner or total black (verdict HP 2027-01-01). Same-window
        // overlay resizes with the activity configuration, so the
        // surface truly fills the screen after rotation.
        BackHandler { videoFullscreen = false }
        val activity = npContext as? Activity
        DisposableEffect(activity, videoAspect) {
            val previousOrientation = activity?.requestedOrientation
            if (videoAspect > 1f) {
                activity?.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            val window = activity?.window
            val controller = window?.let {
                WindowCompat.getInsetsController(it, it.decorView)
            }
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                if (previousOrientation != null) {
                    activity.requestedOrientation = previousOrientation
                }
            }
        }
        var fsControls by remember(song.id) { mutableStateOf(true) }
        var fsSettingsOpen by remember(song.id) { mutableStateOf(false) }
        var fsSeekHint by remember(song.id) { mutableStateOf<String?>(null) }
        LaunchedEffect(fsSeekHint) {
            if (fsSeekHint != null) { delay(700); fsSeekHint = null }
        }
        LaunchedEffect(fsControls, state.isPlaying, fsSettingsOpen) {
            if (fsControls && state.isPlaying && !fsSettingsOpen) {
                delay(3000); fsControls = false
            }
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(song.id) {
                    detectTapGestures(
                        onTap = { fsControls = !fsControls },
                        onDoubleTap = { offset ->
                            val player = vm.playerState.value
                            val delta = if (offset.x < size.width / 2f) -5_000L else 5_000L
                            val target = (player.positionMs + delta).coerceIn(
                                0L,
                                if (player.durationMs > 0) player.durationMs else Long.MAX_VALUE,
                            )
                            vm.player.seekTo(target)
                            fsSeekHint = if (delta < 0) "back" else "forward"
                            fsControls = true
                        },
                    )
                }
                .testTag("np_video_fullscreen_surface"),
            contentAlignment = Alignment.Center,
        ) {
            if (state.isVideoEnabled) {
                // Aspect-fit like inline: a raw TextureView stretches
                // its picture to the view bounds, so fillMaxSize on a
                // 20:9 phone squashed a 16:9 video (gepeng, verdict
                // HP 2027-01-01). Fit the view to videoAspect inside
                // the screen; black bars fill the rest.
                BoxWithConstraints(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    val surfaceModifier = if (maxWidth / videoAspect <= maxHeight) {
                        Modifier.fillMaxWidth().aspectRatio(videoAspect)
                    } else {
                        Modifier.fillMaxHeight().aspectRatio(videoAspect)
                    }
                    AndroidView(
                        factory = {
                            val surface = videoSurface()
                            (surface.parent as? android.view.ViewGroup)
                                ?.removeView(surface)
                            vm.player.attachVideoSurface(surface)
                            surface
                        },
                        modifier = surfaceModifier.onSizeChanged {
                            if (it.width > 0 && it.height > 0) {
                                vm.player.attachVideoSurface(videoSurface())
                            }
                        },
                        update = { surface ->
                            vm.player.attachVideoSurface(surface)
                        },
                    )
                }
            } else {
                Artwork(song, Modifier.fillMaxSize(), corner = 0, requestPx = 720)
            }
            if (fsSeekHint != null) {
                Text(
                    stringResource(
                        if (fsSeekHint == "back") R.string.np_video_seek_back
                        else R.string.np_video_seek_forward,
                    ),
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.align(
                        if (fsSeekHint == "back") Alignment.CenterStart
                        else Alignment.CenterEnd,
                    ).padding(horizontal = 48.dp)
                        .clip(Capsule())
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag("np_video_seek_hint"),
                )
            }
            if (fsControls) {
                // Exit auto-hides with the rest of the controls so it
                // never covers the video; any tap brings it back
                // (verdict HP 2027-01-01).
                IconButton(
                    onClick = { videoFullscreen = false },
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(18.dp).pressStretch()
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .testTag("np_video_exit_fullscreen"),
                ) {
                    Icon(
                        Icons.Rounded.FullscreenExit,
                        contentDescription = stringResource(
                            R.string.np_video_exit_fullscreen,
                        ),
                        tint = Color.White,
                    )
                }
                IconButton(
                    onClick = { vm.player.togglePlayPause() },
                    modifier = Modifier.align(Alignment.Center).size(76.dp)
                        .pressStretch().clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .testTag("np_video_fs_play_pause"),
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause
                        else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.widget_play_pause),
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
                Box(Modifier.align(Alignment.TopEnd).padding(18.dp)) {
                    IconButton(
                        onClick = { fsSettingsOpen = true },
                        modifier = Modifier.pressStretch().clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .testTag("np_video_fs_settings"),
                    ) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.np_video_settings),
                            tint = Color.White,
                        )
                    }
                    DropdownMenu(
                        expanded = fsSettingsOpen,
                        onDismissRequest = { fsSettingsOpen = false },
                        containerColor = Color(0xFF14181B).copy(alpha = 0.92f),
                        shape = TonalMenuShape,
                        border = tonalMenuBorder(),
                        modifier = Modifier.testTag("np_video_fs_settings_menu"),
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.pb_quality_auto)) },
                            leadingIcon = {
                                Icon(
                                    if (state.videoQualityHeight == 0 &&
                                        state.videoQuality.isAuto
                                    ) Icons.Rounded.CheckCircle
                                    else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                fsSettingsOpen = false
                                vm.updateSettings {
                                    it.copy(
                                        videoQuality = VideoQuality.OTOMATIS,
                                        videoQualityHeight = 0,
                                    )
                                }
                            },
                            modifier = Modifier.testTag("np_video_fs_quality_OTOMATIS"),
                        )
                        state.availableVideoQualities.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                leadingIcon = {
                                    Icon(
                                        if (state.videoQualityHeight == option.height) {
                                            Icons.Rounded.CheckCircle
                                        } else {
                                            Icons.Rounded.RadioButtonUnchecked
                                        },
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    fsSettingsOpen = false
                                    vm.updateSettings {
                                        it.copy(videoQualityHeight = option.height)
                                    }
                                },
                                modifier = Modifier.testTag(
                                    "np_video_fs_quality_${option.height}p",
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQueue) {
        QueueSheet(
            vm = vm,
            progress = queueProgress.value,
            onDragDelta = { dragQueueBy(it) },
            onDragEnd = { velocityY ->
                settleQueue(
                    queueDragSettlesOpen(queueProgress.value, velocityY),
                )
            },
            onDismiss = { settleQueue(false) },
            onOpenAmbient = { showQueue = false; onOpenAmbient() },
            onSongMenu = { song -> showQueue = false; onSongMenu(song) },
            onOpenArtist = { song -> showQueue = false; onOpenArtist(song) },
        )
    }
}


/** One segment of the Audio/Video pill (icon + label, white when active). */
@Composable
private fun AudioVideoSegment(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val bg by animateColorAsState(
        targetValue = if (active) Color.White else Color.Transparent,
        animationSpec = tween(if (reduceMotion) 0 else 220),
        label = "npAudioVideoBg",
    )
    // Foreground animates on the SAME spec as the background: it
    // used to flip instantly, so the incoming segment showed black
    // text on the still-dark pill and the outgoing one white text
    // on the still-white pill -- both labels blank for ~220ms on
    // every Audio<->Video flip (frames 0.25/0.50/3.62s).
    val fg by animateColorAsState(
        targetValue = if (active) Color.Black else Color.White.copy(alpha = 0.75f),
        animationSpec = tween(if (reduceMotion) 0 else 220),
        label = "npAudioVideoFg",
    )
    Row(
        Modifier.pressStretch().clip(Capsule()).background(bg)
            .pressTap { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

/**
 * Lyric line under the title: alive, not static. Word-timed lines fill word
 * by word (sung = white, upcoming = dim); line-synced lines stay soft white.
 * The line change itself is animated by the caller's AnimatedContent, and
 * this never duplicates the Dynamic Island pill.
 */
@Composable
private fun NpLyricLine(
    line: com.app.euristic.lyrics.LyricLine,
    positionMs: Long,
    modifier: Modifier = Modifier,
    highlightMode: LyricsHighlightMode = LyricsHighlightMode.WORD,
) {
    val text = remember(line, positionMs, highlightMode) {
        if (line.effectiveHighlight(highlightMode) == LyricsHighlightMode.WORD) {
            buildAnnotatedString {
                line.providerWords().filter { !it.isBackground }
                    .forEachIndexed { index, word ->
                        if (index > 0) append(" ")
                        val fill = word.fillFractionAt(positionMs)
                        withStyle(
                            SpanStyle(color = Color.White.copy(alpha = 0.42f + 0.58f * fill)),
                        ) { append(word.text) }
                    }
            }
        } else {
            buildAnnotatedString {
                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.85f))) {
                    append(line.text)
                }
            }
        }
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * Seek slider + times leaf: the only Now Playing subtree that reads the
 * per-frame interpolated position, so the rest of the screen does not
 * recompose every frame while playing.
 */
@Composable
private fun NpSeekBar(vm: AppViewModel, song: Song) {
    // Projection without position: whole-state collection recomposed
    // this leaf on every 500ms tick on top of the per-frame thumb.
    val state by remember(vm) {
        vm.playerState.map { player ->
            Triple(
                player.durationMs.takeIf { it > 0 }
                    ?: player.streamDurationMs.takeIf { it > 0 }
                    ?: song.durationMs,
                player.isPlaying,
                player.speed,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = Triple(song.durationMs, false, 1f))
    val duration = state.first
    // Per-frame interpolated position, read ONLY in the seekbar's
    // draw phase (and the 1 Hz label derivation below): the thumb
    // glides at the display rate (120 Hz on the Note 13) with zero
    // recomposition per frame. Paused, the loop stops entirely.
    val positionState = rememberInterpolatedPositionState(
        remember(vm) { vm.playerState.map { it.positionMs } },
        state.second, state.third,
        frameIntervalMs = 0L,
    )
    // Time labels only change once a second; formatting + Text
    // recomposition per frame was pure allocation churn.
    val elapsedSec by remember { derivedStateOf { positionState.value / 1000L } }
    val elapsedLabel = remember(elapsedSec) { formatDuration(elapsedSec * 1000L) }
    val remainingLabel = remember(elapsedSec, duration) {
        "-" + formatDuration((duration - elapsedSec * 1000L).coerceAtLeast(0))
    }
    // No heavy dark capsule wrap (verdict 2026-12-28): elegant thin
    // track + clear-glass capsule thumb directly over the artwork,
    // times/badge below.
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        TonalSeekBar(
            positionState = positionState,
            durationMs = duration,
            onSeek = { targetMs -> vm.player.seekTo(targetMs) },
            modifier = Modifier.fillMaxWidth().testTag("np_seek"),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                elapsedLabel,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.75f),
            )
            Spacer(Modifier.weight(1f))
            QualityBadge(vm, song)
            Spacer(Modifier.weight(1f))
            Text(
                remainingLabel,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.75f),
            )
        }
    }
}



/**
 * Clear-glass capsule seekbar (verdict 2026-12-28 17:05: the old
 * thin white line + small flat white dot read cheap). Same visual
 * contract as the liquid-glass toggle: BENING interior (alpha caps
 * alpha caps below), refraction band hugging the
 * perimeter, rim-light gradient, faint specular, contact shadow
 * only under the bottom edge. The capsule springs bigger under the
 * finger; the scrub time label follows the thumb.
 *
 * Cost: ONE drawBehind pass. Position, scrub fraction and press are
 * read only in the draw/layer phase, so 120 Hz thumb motion and
 * scrub frames never recompose; the label text re-derives once per
 * second. No blur, no backdrop, no child boxes in the track.
 */
@Composable
private fun TonalSeekBar(
    positionState: State<Long>,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val copper = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val reduceMotion = LocalReduceMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentDuration by rememberUpdatedState(durationMs)
    // -1 = not scrubbing; otherwise the finger fraction 0..1.
    val scrubFraction = remember { mutableFloatStateOf(-1f) }
    var scrubbing by remember { mutableStateOf(false) }
    val press = remember { Animatable(0f) }
    // Reused clip path: position/scrub frames rewind, never re-allocate.
    var focused by remember { mutableStateOf(false) }
    val interaction = remember {
        androidx.compose.foundation.interaction.MutableInteractionSource()
    }
    val isFocused by interaction.collectIsFocusedAsState()
    LaunchedEffect(isFocused) { focused = isFocused }
    var trackWidthPx by remember { mutableIntStateOf(0) }
    var labelWidthPx by remember { mutableIntStateOf(0) }
    // Label text bucketed to whole seconds: scrub frames move the
    // label in the layer phase, text recomposes at most 1x/s.
    val scrubSec by remember {
        derivedStateOf {
            val f = scrubFraction.floatValue
            if (f < 0f || currentDuration <= 0L) -1L
            else (f * currentDuration).toLong() / 1000L
        }
    }
    Column(modifier) {
        // Fixed-height label lane: no layout jump when scrub starts.
        Box(Modifier.fillMaxWidth().height(24.dp)) {
            if (scrubbing && scrubSec >= 0L) {
                Text(
                    formatDuration(scrubSec * 1000L),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .onSizeChanged { labelWidthPx = it.width }
                        .graphicsLayer {
                            // Layer phase only: follows the finger
                            // without recomposing or relayout.
                            val f = scrubFraction.floatValue.coerceIn(0f, 1f)
                            val center = if (rtl) {
                                (1f - f) * trackWidthPx
                            } else {
                                f * trackWidthPx
                            }
                            translationX = (center - labelWidthPx / 2f)
                                .coerceIn(
                                    0f,
                                    (trackWidthPx - labelWidthPx)
                                        .coerceAtLeast(0).toFloat(),
                                )
                            alpha = press.value.coerceIn(0f, 1f)
                            val s = 0.9f + 0.1f * press.value
                            scaleX = s
                            scaleY = s
                        }
                        .clip(Capsule())
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .testTag("np_scrub_time"),
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().height(34.dp)
                .onSizeChanged { trackWidthPx = it.width }
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = if (durationMs > 0L) {
                            (positionState.value.toFloat() / durationMs)
                                .coerceIn(0f, 1f)
                        } else {
                            0f
                        },
                        range = 0f..1f,
                    )
                    setProgress { fraction ->
                        if (currentDuration > 0L) {
                            currentOnSeek(
                                (fraction.coerceIn(0f, 1f) * currentDuration)
                                    .toLong(),
                            )
                            true
                        } else {
                            false
                        }
                    }
                }
                .focusable(interactionSource = interaction)
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown ||
                        currentDuration <= 0L
                    ) {
                        return@onKeyEvent false
                    }
                    val step = 5_000L
                    val target = when (event.key) {
                        Key.DirectionRight ->
                            positionState.value + if (rtl) -step else step
                        Key.DirectionLeft ->
                            positionState.value + if (rtl) step else -step
                        Key.MoveHome -> 0L
                        Key.MoveEnd -> currentDuration
                        else -> return@onKeyEvent false
                    }
                    currentOnSeek(target.coerceIn(0L, currentDuration))
                    true
                }
                .pointerInput(rtl, reduceMotion) {
                    val slop = viewConfiguration.touchSlop
                    fun fractionAt(x: Float): Float {
                        val raw = (x / size.width.toFloat()).coerceIn(0f, 1f)
                        return if (rtl) 1f - raw else raw
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (currentDuration <= 0L) return@awaitEachGesture
                        scrubbing = true
                        scrubFraction.floatValue = fractionAt(down.position.x)
                        if (reduceMotion) {
                            scope.launch { press.snapTo(1f) }
                        } else {
                            scope.launch {
                                press.animateTo(1f, spring(0.62f, 520f))
                            }
                        }
                        var cancelled = false
                        var up = false
                        while (!up && !cancelled) {
                            val event = awaitPointerEvent()
                            val change = event.changes
                                .firstOrNull { it.id == down.id } ?: continue
                            if (!change.pressed) {
                                up = true
                                break
                            }
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            // Vertical takeover (NP drag-down morph):
                            // cancel without seeking, consume nothing.
                            if (kotlin.math.abs(dy) > slop &&
                                kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f
                            ) {
                                cancelled = true
                                break
                            }
                            change.consume()
                            scrubFraction.floatValue =
                                fractionAt(change.position.x)
                        }
                        val target = scrubFraction.floatValue
                        scrubbing = false
                        scrubFraction.floatValue = -1f
                        if (reduceMotion) {
                            scope.launch { press.snapTo(0f) }
                        } else {
                            scope.launch {
                                press.animateTo(0f, spring(0.55f, 380f))
                            }
                        }
                        if (up && !cancelled && target >= 0f &&
                            currentDuration > 0L
                        ) {
                            currentOnSeek(
                                (target * currentDuration).toLong()
                                    .coerceIn(0L, currentDuration),
                            )
                        }
                    }
                }
                // Own layer: position updates every display frame
                // while playing; without it each update re-recorded
                // the entire NP sheet layer (full-bleed artwork,
                // gradients, controls) -- the morph competed with a
                // full-screen re-record per frame on the G99.
                .graphicsLayer {}
                .drawBehind {
                    // Draw phase only: position/scrub/press reads
                    // here invalidate drawing, never recomposition.
                    val p = press.value.coerceIn(0f, 1f)
                    val scrub = scrubFraction.floatValue
                    val fraction = when {
                        scrub >= 0f -> scrub
                        durationMs > 0L ->
                            (positionState.value.toFloat() / durationMs)
                                .coerceIn(0f, 1f)
                        else -> 0f
                    }
                    val centerY = size.height / 2f
                    val trackH = (4f + 2.5f * p).dp.toPx()
                    val trackRadius = CornerRadius(trackH / 2f, trackH / 2f)
                    // Soft dark underlay: the elegant track stays
                    // readable on bright artwork without a heavy wrap.
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.20f),
                        topLeft = Offset(0f, centerY - trackH / 2f - 1.dp.toPx()),
                        size = Size(size.width, trackH + 2.dp.toPx()),
                        cornerRadius = CornerRadius(
                            (trackH + 2.dp.toPx()) / 2f,
                            (trackH + 2.dp.toPx()) / 2f,
                        ),
                    )
                    // Inactive track: soft-contrast white gradient.
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.38f),
                                Color.White.copy(alpha = 0.22f),
                            ),
                            startY = centerY - trackH / 2f,
                            endY = centerY + trackH / 2f,
                        ),
                        topLeft = Offset(0f, centerY - trackH / 2f),
                        size = Size(size.width, trackH),
                        cornerRadius = trackRadius,
                    )
                    // Thumb geometry first: progress ends at its centre.
                    val thumbW = 26.dp.toPx() * (1f + 0.28f * p)
                    val thumbH = 16.dp.toPx() * (1f + 0.38f * p)
                    val rawCenter = (if (rtl) 1f - fraction else fraction) *
                        size.width
                    val centerX = rawCenter.coerceIn(
                        thumbW / 2f,
                        (size.width - thumbW / 2f).coerceAtLeast(thumbW / 2f),
                    )
                    // Progress: white, gently graded, to the thumb.
                    val progressEnd = if (rtl) {
                        size.width - centerX
                    } else {
                        centerX
                    }
                    if (progressEnd > 0f) {
                        drawRoundRect(
                            color = copper,
                            topLeft = Offset(
                                if (rtl) centerX else 0f,
                                centerY - trackH / 2f,
                            ),
                            size = Size(progressEnd, trackH),
                            cornerRadius = trackRadius,
                        )
                    }
                    val thumbLeft = centerX - thumbW / 2f
                    val thumbTop = centerY - thumbH / 2f
                    val thumbRadius = CornerRadius(thumbH / 2f, thumbH / 2f)
                    // Contact shadow only under the bottom edge: a
                    // full shadow capsule would show through the
                    // clear interior as a dark crescent.
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.10f + 0.04f * p),
                        topLeft = Offset(
                            centerX - thumbW * 0.39f,
                            thumbTop + thumbH - 3.dp.toPx(),
                        ),
                        size = Size(thumbW * 0.78f, 6.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    // Solid opaque thumb (liquid glass removed).
                    drawRoundRect(
                        color = ink,
                        topLeft = Offset(thumbLeft, thumbTop),
                        size = Size(thumbW, thumbH),
                        cornerRadius = thumbRadius,
                    )
                    if (focused) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.7f),
                            topLeft = Offset(-2.dp.toPx(), centerY - thumbH / 2f - 4.dp.toPx()),
                            size = Size(size.width + 4.dp.toPx(), thumbH + 8.dp.toPx()),
                            cornerRadius = CornerRadius(
                                (thumbH + 8.dp.toPx()) / 2f,
                                (thumbH + 8.dp.toPx()) / 2f,
                            ),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                },
        )
    }
}

/** Lyric line under the title as a leaf (per-frame word fill stays local). */
@Composable
private fun NpLyricUnderTitle(vm: AppViewModel, onOpenLyrics: () -> Unit) {
    // lyricsOnCover toggle: off means no lyric line under the title.
    val settings by vm.settings.collectAsStateWithLifecycle()
    if (!settings.lyricsOnCover) return
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val transport by remember(vm) {
        vm.playerState.map { it.isPlaying to it.speed }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false to 1f)
    val positionState = rememberInterpolatedPositionState(
        remember(vm) { vm.playerState.map { it.positionMs } },
        transport.first, transport.second,
        frameIntervalMs = 16L,
        leadMs = 150L,
    )
    // Line changes are derived (recompose per line, not per frame);
    // the word fill reads a 50ms-bucketed position inside NpLyricLine,
    // so its AnnotatedString rebuilds 20x/s instead of at display rate.
    val currentLineState by remember(lyrics) {
        derivedStateOf { lyrics?.lineAt(positionState.value) }
    }
    // Local val so the null check below smart-casts.
    val currentLine = currentLineState
    val fillPosition = remember {
        derivedStateOf { positionState.value / 50L * 50L }
    }
    if (currentLine == null || currentLine.text.isBlank()) return
    AnimatedContent(
        targetState = currentLine,
        transitionSpec = {
            (androidx.compose.animation.slideInVertically(
                animationSpec = spring(0.85f, 300f),
            ) { it / 2 } + fadeIn()) togetherWith
                (androidx.compose.animation.slideOutVertically(
                    animationSpec = spring(0.9f, 360f),
                ) { -it / 2 } + fadeOut())
        },
        label = "npLyricLine",
    ) { line ->
        run {
            NpLyricLine(
                line = line,
                positionMs = fillPosition.value,
                highlightMode = lyricsHighlightModeOf(settings.lyricsHighlightMode),
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
                    .pressStretchClickable(contentDescription = line.text) { onOpenLyrics() }
                    .testTag("np_lyric_line"),
            )
        }
    }
}

@Composable
private fun QualityBadge(vm: AppViewModel, song: Song) {
    // Projection: whole-state collection recomposed this badge on every
    // 500ms position tick (and it sits inside the per-frame seek leaf).
    val streamLabel by remember(vm) {
        vm.playerState.map { it.streamQualityLabel }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = "")
    val label = when {
        // The actually resolved stream/file always wins: real codec +
        // bitrate for streaming, downloads and local files alike. The
        // label is cleared on song change, so it can never be stale.
        // (v1.0.0 hard-coded "AAC · 160 kbps" from the quality setting.)
        streamLabel.isNotBlank() -> streamLabel
        song.localUri.endsWith(".flac", ignoreCase = true) ||
            song.title.endsWith(".flac", ignoreCase = true) ->
            stringResource(R.string.np_quality_flac)
        song.isLocal -> stringResource(R.string.np_quality_local)
        else -> ""
    }
    if (label.isNotBlank()) {
        Badge(label, Modifier.testTag("np_quality"))
    }
}

/**
 * Frame-interpolated playback position as State, so word highlight /
 * seek thumb are smooth, not limited to the player's 2 Hz state tick.
 *
 * The anchor arrives via [baseFlow] and is collected inside
 * LaunchedEffect: the old Long-parameter version forced every caller
 * to collect whole PlayerState in composition, recomposing its panel
 * on every 500ms tick, and restarted this effect on every tick too.
 * Now a tick only re-anchors (drift correction / seek); composition
 * never sees position unless a leaf reads the returned State.
 */
@Composable
fun rememberInterpolatedPositionState(
    baseFlow: Flow<Long>,
    isPlaying: Boolean,
    speed: Float,
    // Minimum ms between position writes; 0 = every display frame.
    // Callers that bucket the value (seek 100ms, under-title fill
    // 50ms) or run on a MEDIUM tier (karaoke ~60fps) sleep between
    // due updates instead of waking on every vsync -- three of these
    // loops run at once with lyrics open, so at 120Hz they were
    // 360 wakeups/s feeding buckets that change 10-60x/s. The value
    // is still computed from the real frame time, so accuracy and
    // the anchor/drift logic are unchanged.
    frameIntervalMs: Long = 0L,
    // Perceived-sync lead: tick base is already stale when it
    // lands and audio output adds its own latency, so lyrics
    // ran a beat behind the voice (verdict 2027-01-01). Lyrics
    // callers pass a small lead; seek bar stays exact (0).
    leadMs: Long = 0L,
): State<Long> {
    val position = remember { mutableLongStateOf(0L) }
    LaunchedEffect(baseFlow, isPlaying, speed, frameIntervalMs, leadMs) {
        if (!isPlaying) {
            baseFlow.collect { position.longValue = it + leadMs }
            return@LaunchedEffect
        }
        var anchorMs = position.longValue
        var anchorFrame = -1L
        var lastFrame = -1L
        val collector = launch {
            baseFlow.collect { base ->
                // Re-anchor only on real drift/seek: snapping to every
                // 500ms tick made the fill step backwards by the tick
                // quantization error twice a second.
                val expected = if (anchorFrame >= 0 && lastFrame >= 0) {
                    anchorMs + ((lastFrame - anchorFrame) * speed).toLong()
                } else {
                    base
                }
                // Re-anchor forward when the tick is ahead, and on
                // a real seek back (>180ms). Never snap BACK by a
                // small amount: the tick base is stale on arrival,
                // so snapping to it every 100ms kept stepping the
                // lyric clock backwards and line switches landed
                // late (verdict 2027-01-01: per kalimat kurang
                // sinkron realtime). Interpolation from the last
                // true anchor is the more accurate clock between
                // ticks; a genuine drift still corrects at 180ms.
                val diffMs = base + leadMs - expected
                if (diffMs > 16L || diffMs < -180L || anchorFrame < 0) {
                    anchorMs = base + leadMs
                    anchorFrame = lastFrame
                    if (lastFrame >= 0) position.longValue = base + leadMs
                }
            }
        }
        try {
            var lastWriteFrame = -1L
            while (true) {
                val frame = withFrameMillis { it }
                lastFrame = frame
                if (anchorFrame < 0) {
                    anchorFrame = frame
                    anchorMs = position.longValue
                }
                if (frameIntervalMs <= 0L || lastWriteFrame < 0L ||
                    frame - lastWriteFrame >= frameIntervalMs
                ) {
                    lastWriteFrame = frame
                    position.longValue =
                        anchorMs + ((frame - anchorFrame) * speed).toLong()
                }
                if (frameIntervalMs > 17L) {
                    // Sleep until just before the next due write;
                    // withFrameMillis then aligns it to vsync.
                    val remainingMs = frameIntervalMs - (frame - lastWriteFrame)
                    if (remainingMs > 17L) delay(remainingMs - 16L)
                }
                // frameIntervalMs in 1..17 (karaoke ~60fps cap): the
                // loop still wakes per vsync, but the position WRITE
                // -- the part that invalidates the karaoke draw and
                // the blurred neighbours -- is gated above, and a
                // 60Hz panel keeps its full rate instead of halving.
            }
        } finally {
            collector.cancel()
        }
    }
    return position
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsView(vm: AppViewModel, positionMs: Long? = null, onOpenEqualizer: () -> Unit = {}, fixturePanel: String = "") {
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val loading by vm.lyricsLoading.collectAsStateWithLifecycle()
    val translationLoading by vm.lyricsTranslationLoading.collectAsStateWithLifecycle()
    val translationUnavailable by
        vm.lyricsTranslationUnavailable.collectAsStateWithLifecycle()
    // Projection: whole-state collection recomposed this entire panel
    // (header + LazyColumn scope) on every 500ms position tick. The
    // interpolated position below re-anchors from the tick, but only
    // the active karaoke line's draw reads it per frame.
    val state by remember(vm) {
        vm.playerState.map { player ->
            LyricsPlayerState(
                current = player.current,
                isPlaying = player.isPlaying,
                speed = player.speed,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = LyricsPlayerState())
    val settings by vm.settings.collectAsStateWithLifecycle()
    val song = state.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var showLyricsSheet by remember(fixturePanel) {
        mutableStateOf(fixturePanel == "sheet")
    }
    var lyricsPanelTab by remember(fixturePanel) {
        mutableStateOf(
            when (fixturePanel) {
                "bahasa" -> LyricsPanelTab.BAHASA
                "waktu" -> LyricsPanelTab.WAKTU
                "versi" -> LyricsPanelTab.VERSI
                "tampilan" -> LyricsPanelTab.TAMPILAN
                else -> null
            },
        )
    }
    // Perf: position is State, never read directly in this panel's body.
    // Reading the per-frame interpolated Long here recomposed the whole
    // lyrics panel (header + every visible line) 60x/s while playing.
    // Only activeIndex/pauseDots (derived, change per line) and the one
    // active KaraokeLine read it now.
    val interpolated = rememberInterpolatedPositionState(
        remember(vm) { vm.playerState.map { it.positionMs } },
        state.isPlaying, state.speed,
        frameIntervalMs = DeviceTierPolicy.positionFrameMs(
            DeviceTierDetector.tier(context),
            DeviceTierDetector.refreshHz(context),
        ),
        leadMs = 150L,
    )
    val fixedPosition = rememberUpdatedState(positionMs)
    // Debug fixture clock: fixture songs have no audio file, so KVM drives
    // karaoke fill / spring scroll / pause dots from a looping clock.
    // Release builds never take this branch.
    val fixtureClock = BuildConfig.DEBUG &&
        LyricsFixture.kindForSongId(song?.id.orEmpty()) != null
    val fixtureElapsed = remember(song?.id) { mutableLongStateOf(0L) }
    LaunchedEffect(fixtureClock, song?.id) {
        while (fixtureClock) {
            delay(100L)
            fixtureElapsed.longValue =
                (fixtureElapsed.longValue + 100L) % LyricsFixture.durationMs
        }
    }
    val positionState: State<Long> = remember(fixtureClock) {
        derivedStateOf {
            when {
                fixtureClock -> fixtureElapsed.longValue
                fixedPosition.value != null -> fixedPosition.value ?: 0L
                else -> interpolated.value
            }
        }
    }
    val lyricsFont: FontFamily = remember(settings.lyricsFontId) {
        runCatching { FontCatalog.fontFamily(context, settings.lyricsFontId) }.getOrNull()
            ?: EuristicFontFamily
    }
    val translationMode = lyricsTranslationModeOf(
        settings.lyricsTranslationMode, settings.lyricsOtherLanguage,
    )
    val translationLanguage = LyricsTranslationLanguages.normalize(
        settings.lyricsTranslationLanguage,
    )
    // Translation resolves lazily while lyrics are open (and re-resolves
    // when song/mode/language/provider changes), never in the background
    // for songs nobody is looking at.
    LaunchedEffect(
        song?.id, translationMode, translationLanguage, lyrics?.provider, loading,
    ) {
        if (!loading) vm.ensureLyricsTranslation()
    }
    val chatStyle = settings.lyricsStyle.contains("chat", ignoreCase = true)
    val alignCenter = settings.lyricsAlignment.contains("center", ignoreCase = true)
    val alignEnd = settings.lyricsAlignment.let {
        it.contains("end", ignoreCase = true) || it.contains("right", ignoreCase = true)
    }
    val fontSize = settings.lyricsFontSize.toFloat().coerceIn(14f, 40f)
    val spacing = when (settings.lyricsSpacing.lowercase()) {
        "compact", "tight" -> 8f
        "relaxed", "wide", "loose" -> 26f
        else -> settings.lyricsSpacing.toFloatOrNull()?.coerceIn(2f, 40f) ?: 16f
    }
    val reduceMotion = LocalReduceMotion.current
    // lyricsFullscreen toggle: hide system bars while lyrics are open,
    // restore them when this view leaves composition or the setting is off.
    val lyricsView = LocalView.current
    DisposableEffect(settings.lyricsFullscreen) {
        val window = (lyricsView.context as? Activity)?.window
        if (settings.lyricsFullscreen && window != null) {
            WindowCompat.getInsetsController(window, window.decorView)
                .apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
        }
        onDispose {
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    Column(Modifier.fillMaxSize().testTag("lyrics_view")) {
        // Source is automatic; the Aa button is the only (advanced) override.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val resultForLabel = lyrics
            if (resultForLabel != null && resultForLabel.attribution.isNotBlank()) {
                val requestedMode = lyricsHighlightModeOf(settings.lyricsHighlightMode)
                val syncLabel = stringResource(
                    when {
                        resultForLabel.sync == LyricsSync.PLAIN ->
                            R.string.lyrics_plain_label
                        // Asked for per-word but the source only timed
                        // sentences: say so instead of faking word timings.
                        resultForLabel.highlightFellBack(requestedMode) ->
                            R.string.lyrics_highlight_fallback_short
                        requestedMode == LyricsHighlightMode.LINE ->
                            R.string.lyrics_highlight_sentence
                        else -> R.string.lyrics_per_word
                    },
                )
                // Only transient translation states join the label;
                // the steady-state source stays short (see below).
                val translationLabel = when {
                    translationMode == LyricsTranslationMode.ORIGINAL -> ""
                    translationLoading -> stringResource(R.string.lyrics_tr_loading)
                    translationUnavailable ->
                        stringResource(R.string.lyrics_tr_unavailable)
                    else -> ""
                }
                // The ONE source label (the old duplicate "Sumber: …"
                // button under the lyrics is gone; its attribution link
                // lives here). weight(1f) + ellipsis: a long label
                // truncates instead of squeezing the Aa button into
                // wrapping "A" over "a" (KVM 52111707487).
                Text(
                    // Small label only: "Better Lyrics · per kata".
                    // Translation source lives in the Aa menu, not here
                    // (verdict 2026-12-28: label too long + English).
                    resultForLabel.attribution.substringBefore(" ·")
                        .substringBefore(" - ").substringBefore(" (") +
                        " · " + syncLabel +
                        if (translationLabel.isBlank()) "" else " · " + translationLabel,
                    color = Color.White.copy(alpha = 0.55f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 20.dp)
                        .then(
                            if (resultForLabel.attributionUrl.isBlank()) Modifier
                            else Modifier.clickable {
                                try {
                                    uriHandler.openUri(resultForLabel.attributionUrl)
                                } catch (_: Exception) {
                                    // Attribution link unavailable; label stays.
                                }
                            },
                        )
                        .testTag("lyrics_source_label"),
                )
            } else {
                // No label: keep Aa pinned to the end as before.
                Spacer(Modifier.weight(1f))
            }
            TextButton(
                onClick = { showLyricsSheet = true },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.widthIn(min = 56.dp).pressStretch()
                    .testTag("lyrics_source"),
            ) {
                Text(
                    "Aa",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        when {
            loading && lyrics == null -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.lyrics_loading), color = Color.White)
            }
            // No provider lyrics yet, but a caption track may still serve
            // as the labelled lyric source; say loading, not "none".
            lyrics == null && translationLoading -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.lyrics_loading), color = Color.White)
            }
            lyrics == null -> EmptyState(stringResource(R.string.lyrics), stringResource(R.string.lyrics_none))
            else -> {
                val rawResult = lyrics ?: return@Column
                // User timing corrections + ChordPro extraction, applied
                // to a copy: provider timings stay untouched in cache.
                val result = remember(
                    rawResult, song?.id,
                    settings.lyricsTimingOffsetsCsv,
                    settings.lyricsLineCorrectionsCsv,
                ) {
                    com.app.euristic.lyrics.LyricsTiming.adjust(
                        rawResult,
                        com.app.euristic.lyrics.LyricsTiming
                            .parseOffsets(settings.lyricsTimingOffsetsCsv)[song?.id] ?: 0L,
                        com.app.euristic.lyrics.LyricsTiming
                            .parseLineCorrections(settings.lyricsLineCorrectionsCsv)[song?.id]
                            ?: emptyMap(),
                    )
                }
                val activeIndex by remember(result) {
                    derivedStateOf { result.activeIndexAt(positionState.value) }
                }
                // ONE animated focus (fractional line index) drives
                // every line's alpha: on a sentence change the whole
                // block brightens/dims in a single spring motion,
                // velocity preserved on retarget -- no per-line
                // springs, no line racing ahead of the others
                // (concept studied from Mochy Music; original code).
                val lyricFocus = remember(result) {
                    androidx.compose.animation.core.Animatable(
                        activeIndex.coerceAtLeast(0).toFloat(),
                    )
                }
                LaunchedEffect(activeIndex, reduceMotion) {
                    if (activeIndex < 0) return@LaunchedEffect
                    if (reduceMotion) {
                        lyricFocus.snapTo(activeIndex.toFloat())
                    } else {
                        lyricFocus.animateTo(
                            activeIndex.toFloat(),
                            androidx.compose.animation.core.spring(
                                dampingRatio = 0.9f, stiffness = 340f,
                            ),
                        )
                    }
                }
                val listState = rememberLazyListState()
                // Manual takeover is a FINGER drag only. The old code
                // keyed off isScrollInProgress, so every programmatic
                // follow-scroll also armed a 4s manual lock: the next
                // lines then never followed, the active line left the
                // screen and every visible line sat blurred/dim with
                // no white active line (screenshot 3:39).
                val draggedState = listState.interactionSource
                    .collectIsDraggedAsState()
                var manualScroll by remember(song?.id) { mutableStateOf(false) }
                // True while the idle-return glide runs: the follow
                // effect must not start a competing scroll mutation
                // when the active line changes mid-return (competing
                // scrollBy mutations cancel each other and the list
                // never moves -- KVM frames manual==settled).
                var returning by remember(song?.id) { mutableStateOf(false) }
                // True while OUR scroll (follow/return/initial) runs,
                // so manual arming below can tell finger scrolls
                // apart from programmatic ones.
                var programmaticScroll by remember(song?.id) {
                    mutableStateOf(false)
                }
                // Scroll spring velocity, kept across retargets so a
                // line change mid-glide continues the same motion
                // instead of restarting from zero (kaku) or jumping.
                var glideVelocityPx by remember(song?.id) {
                    mutableFloatStateOf(0f)
                }
                val lyricsScope = rememberCoroutineScope()
                LaunchedEffect(listState) {
                    snapshotFlow { draggedState.value }.collect { dragged ->
                        if (dragged) manualScroll = true
                    }
                }
                // Drag interactions alone did not arm the idle
                // return in KVM (manual frame == settled frame,
                // list never came back): also arm from real scroll
                // movement that is not ours.
                var lastMovementMs by remember(song?.id) {
                    mutableLongStateOf(0L)
                }
                LaunchedEffect(listState) {
                    var lastPosition = -1
                    snapshotFlow {
                        listState.firstVisibleItemIndex * 100_000 +
                            listState.firstVisibleItemScrollOffset
                    }.collect { position ->
                        if (lastPosition >= 0 && position != lastPosition) {
                            lastMovementMs = System.currentTimeMillis()
                            if (!programmaticScroll && !returning) {
                                manualScroll = true
                            }
                        }
                        lastPosition = position
                    }
                }
                val lyricsDensity = LocalDensity.current
                suspend fun scrollToActiveLine(
                    animated: Boolean,
                    gentleReturn: Boolean = false,
                ) {
                    val target = activeIndex
                    if (target < 0) return
                    // First frame after opening, the viewport may not
                    // be measured yet; wait a frame so the anchor
                    // offset is real instead of pinning to the top.
                    if (listState.layoutInfo.viewportSize.height <= 0) {
                        withFrameMillis { }
                    }
                    val viewport = listState.layoutInfo.viewportSize.height
                    if (viewport <= 0) return
                    // Active block centre at the upper-middle anchor
                    // by its REAL measured height (wrapped +
                    // translation as one item), top content padding
                    // accounted for (verdict 2026-12-29 19:12: the
                    // white line sat a full 120dp too low).
                    val topPaddingPx = with(lyricsDensity) { 96.dp.roundToPx() }
                    fun measuredOffset(): Int? =
                        listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == target }
                            ?.let {
                                LyricsMotion.anchorScrollOffsetPx(
                                    viewport, it.size, topPaddingPx,
                                )
                            }
                    // Far target not composed yet: estimate its
                    // height from visible neighbours and still GLIDE
                    // there -- the old code instant-jumped first,
                    // which is the harsh snap the user rejected for
                    // the idle return (2026-12-29 19:12).
                    val visible = listState.layoutInfo.visibleItemsInfo
                    val estimatedHeight = if (visible.isEmpty()) {
                        viewport / 4
                    } else {
                        visible.sumOf { it.size } / visible.size
                    }
                    val offset = measuredOffset() ?: LyricsMotion
                        .anchorScrollOffsetPx(viewport, estimatedHeight, topPaddingPx)
                    programmaticScroll = true
                    if (animated && !reduceMotion) {
                        // Manual per-frame glide (animateScrollToItem
                        // takes no spec here): idle return gets a
                        // long soft landing, never a snap; line-to-
                        // line follow a shorter glide. A fresh drag
                        // interrupts it instead of fighting.
                        // Critically-damped spring glide: velocity
                        // carries across line changes, the whole
                        // block moves as one, no overshoot and no
                        // spread-then-squeeze (merenggang-merapat).
                        suspend fun glideBy(deltaPx: Float, gentle: Boolean) {
                            if (kotlin.math.abs(deltaPx) < 1f &&
                                kotlin.math.abs(glideVelocityPx) < 20f
                            ) {
                                glideVelocityPx = 0f
                                return
                            }
                            val stiffness = if (gentle) 55f else 190f
                            val damping = 2f * kotlin.math.sqrt(stiffness)
                            var remaining = deltaPx
                            var velocity = glideVelocityPx
                            var lastMs = withFrameMillis { it }
                            while (true) {
                                val nowMs = withFrameMillis { it }
                                if (draggedState.value) {
                                    glideVelocityPx = 0f
                                    return
                                }
                                val dt = ((nowMs - lastMs)
                                    .coerceIn(1L, 50L)) / 1000f
                                lastMs = nowMs
                                val accel = stiffness * remaining -
                                    damping * velocity
                                velocity += accel * dt
                                var step = velocity * dt
                                if (kotlin.math.abs(step) >=
                                    kotlin.math.abs(remaining) &&
                                    step * remaining > 0f
                                ) {
                                    step = remaining
                                    velocity = 0f
                                }
                                if (step != 0f) {
                                    listState.scroll(
                                        MutatePriority.PreventUserInput,
                                    ) { scrollBy(step) }
                                    remaining -= step
                                }
                                glideVelocityPx = velocity
                                if (kotlin.math.abs(remaining) < 0.5f &&
                                    kotlin.math.abs(velocity) < 20f
                                ) {
                                    if (remaining != 0f) {
                                        listState.scroll(
                                            MutatePriority.PreventUserInput,
                                        ) { scrollBy(remaining) }
                                    }
                                    glideVelocityPx = 0f
                                    return
                                }
                            }
                        }
                        val minTopRoomPx = with(lyricsDensity) { 12.dp.toPx() }
                        fun desiredTopPx(heightPx: Int): Float =
                            (viewport * LyricsMotion.ANCHOR_FRACTION - heightPx / 2f)
                                .coerceAtLeast(minTopRoomPx)
                        val spacingPx = with(lyricsDensity) {
                            spacing.dp.toPx()
                        }
                        val targetItem = visible.firstOrNull {
                            it.index == target
                        }
                        val firstItem = visible.firstOrNull()
                        val delta = when {
                            targetItem != null ->
                                targetItem.offset - desiredTopPx(targetItem.size)
                            firstItem != null -> {
                                val estimatedTop = firstItem.offset +
                                    (target - firstItem.index) *
                                    (estimatedHeight + spacingPx)
                                estimatedTop - desiredTopPx(estimatedHeight)
                            }
                            else -> 0f
                        }
                        glideBy(delta, gentleReturn)
                        // Settle only if a noticeable residual remains
                        // (avoids a jittery double-glide on every line change).
                        val settled = listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == target }
                        // No second settle glide when the target was
                        // visible (delta was exact): that extra
                        // 240ms creep was the merapat tail.
                        if (targetItem == null && settled != null &&
                            !draggedState.value
                        ) {
                            val residual = settled.offset - desiredTopPx(settled.size)
                            val settleThreshold = with(lyricsDensity) { 16.dp.toPx() }
                            if (kotlin.math.abs(residual) > settleThreshold) {
                                glideBy(residual, gentle = false)
                            }
                        }
                    } else {
                        listState.scrollToItem(target, offset)
                        withFrameMillis { }
                        measuredOffset()?.let { listState.scrollToItem(target, it) }
                    }
                    programmaticScroll = false
                }
                // Idle return watchdog (verdicts 2026-12-28 +
                // 2026-12-29 19:12): list settled 2s with the active
                // line off-anchor glides back gently (950ms soft
                // landing, never a snap). Arming from drag/manual
                // flags proved unreliable in KVM (manual frame ==
                // settled frame, list never came back), so this
                // keys only off real movement + measured position.
                LaunchedEffect(settings.lyricsFollow) {
                    if (!settings.lyricsFollow) return@LaunchedEffect
                    while (true) {
                        delay(400)
                        if (draggedState.value || programmaticScroll ||
                            returning || activeIndex < 0
                        ) {
                            continue
                        }
                        val idleMs = System.currentTimeMillis() -
                            lastMovementMs
                        if (lastMovementMs == 0L || idleMs < 2_000) continue
                        val viewport =
                            listState.layoutInfo.viewportSize.height
                        if (viewport <= 0) continue
                        val item = listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == activeIndex }
                            ?: continue
                        val desiredTop = viewport *
                            LyricsMotion.ANCHOR_FRACTION - item.size / 2f
                        val offAnchorPx = kotlin.math.abs(
                            item.offset - desiredTop,
                        )
                        val thresholdPx = with(lyricsDensity) {
                            24.dp.toPx()
                        }
                        if (offAnchorPx <= thresholdPx) continue
                        returning = true
                        manualScroll = false
                        try {
                            scrollToActiveLine(
                                animated = true,
                                gentleReturn = true,
                            )
                        } finally {
                            returning = false
                            lastMovementMs = System.currentTimeMillis()
                        }
                    }
                }
                // Opening lyrics (or a new song/result) jumps straight
                // to the current line instead of animating through
                // the whole song from the top; later line changes
                // glide. Never while the user holds the list.
                var didInitialScroll by remember(result) { mutableStateOf(false) }
                LaunchedEffect(activeIndex, settings.lyricsFollow) {
                    if (!settings.lyricsFollow || activeIndex < 0 ||
                        manualScroll || returning || draggedState.value
                    ) {
                        return@LaunchedEffect
                    }
                    if (!didInitialScroll) {
                        didInitialScroll = true
                        scrollToActiveLine(animated = false)
                    } else {
                        // Retarget even mid-animation: a programmatic
                        // scroll in progress is ours to redirect, and
                        // skipping here could strand the active line
                        // off-anchor on the last line change.
                        scrollToActiveLine(animated = true)
                    }
                }
                val pauseDots by remember(result, settings.lyricsPauseDots) {
                    derivedStateOf {
                        if (settings.lyricsPauseDots) {
                            result.pauseDotsAt(positionState.value)
                          } else {
                            null
                        }
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 96.dp, bottom = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(spacing.dp),
                ) {
                    itemsIndexed(
                        result.lines,
                        key = { index, line -> "$index-${line.startMs}" },
                        contentType = { _, _ -> "lyric_line" },
                    ) { index, line ->
                        val isActive = index == activeIndex
                        // Alpha from the ONE animated focus in the
                        // graphics layer below: all lines move
                        // together, no per-line spring/scale.
                        val agents = remember(result) {
                            result.lines.map { it.agent }.filter { it.isNotBlank() }.distinct()
                        }
                        val duetSide = settings.lyricsDuet && if (agents.size > 1) {
                            line.agent == agents[1]
                        } else {
                            index % 2 == 1
                        }
                        val textAlign = when {
                            duetSide -> TextAlign.End
                            alignCenter -> TextAlign.Center
                            alignEnd -> TextAlign.End
                            else -> TextAlign.Start
                        }
                        Box(
                            Modifier.fillMaxWidth()
                                .graphicsLayer {
                                    alpha = if (
                                        result.sync == LyricsSync.PLAIN
                                    ) {
                                        0.92f
                                    } else {
                                        LyricsMotion.alphaForDistance(
                                            kotlin.math.abs(
                                                index - lyricFocus.value,
                                            ),
                                            settings.lyricsDimOthers,
                                        )
                                    }
                                }
                                // Per-line blur removed: razor-sharp tonal dimming via alpha only.
                                .clip(RoundedRectangle(14.dp))
                                .background(
                                    when {
                                        chatStyle && isActive ->
                                            TonalCopper.copy(alpha = 0.28f)
                                        chatStyle -> TonalSurfaceHigh.copy(alpha = 0.85f)
                                        else -> Color.Transparent
                                    },
                                )
                                .clickable(enabled = settings.lyricsTapSeek && result.sync != LyricsSync.PLAIN) {
                                    vm.player.seekTo(line.startMs)
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("lyric_line_$index"),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                if (settings.lyricsShowChords && line.chords.isNotEmpty()) {
                                    Text(
                                        line.chords.joinToString("   "),
                                        fontFamily = lyricsFont,
                                        fontSize = (fontSize * 0.55f).sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TonalCopper,
                                        textAlign = textAlign,
                                        modifier = Modifier.fillMaxWidth()
                                            .testTag("lyric_line_chords_$index"),
                                    )
                                }
                                // Translation mode: TRANSLATED swaps the
                                // primary line (word timings belong to the
                                // original language, so no karaoke fill is
                                // faked for it); BOTH keeps the original
                                // primary with translation underneath. A
                                // line without a translation stays original.
                                val showTranslatedPrimary =
                                    translationMode == LyricsTranslationMode.TRANSLATED &&
                                        line.translation.isNotBlank()
                                if (!showTranslatedPrimary && isActive &&
                                    result.sync != LyricsSync.PLAIN &&
                                    line.effectiveHighlight(
                                        lyricsHighlightModeOf(settings.lyricsHighlightMode),
                                    ) == LyricsHighlightMode.WORD
                                ) {
                                    KaraokeLine(
                                        line = line,
                                        positionState = positionState,
                                        fontFamily = lyricsFont,
                                        fontSize = fontSize,
                                        textAlign = textAlign,
                                    )
                                  } else {
                                    Text(
                                        if (showTranslatedPrimary) {
                                            line.translation
                                        } else {
                                            line.text
                                        },
                                        fontFamily = lyricsFont,
                                        fontSize = fontSize.sp,
                                        lineHeight = (fontSize * 1.32f).sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        textAlign = textAlign,
                                        modifier = Modifier.fillMaxWidth()
                                            .testTag("lyric_line_primary_$index"),
                                    )
                                }
                                // Under-line: translation in BOTH mode;
                                // romanization/background vocals only with
                                // the Japanese/other-language toggle.
                                run {
                                    val extra = when {
                                        translationMode == LyricsTranslationMode.BOTH &&
                                            line.translation.isNotBlank() &&
                                            line.translation != line.text ->
                                            line.translation
                                        settings.lyricsOtherLanguage -> listOf(
                                            line.romanization, line.backgroundText,
                                        ).firstOrNull { it.isNotBlank() }
                                        else -> null
                                    }
                                    if (extra != null) {
                                        Text(
                                            extra,
                                            fontFamily = lyricsFont,
                                            fontSize = (fontSize * 0.62f).sp,
                                            lineHeight = (fontSize * 0.82f).sp,
                                            color = Color.White.copy(alpha = 0.65f),
                                            textAlign = textAlign,
                                            modifier = Modifier.fillMaxWidth()
                                                .testTag("lyric_line_extra_$index"),
                                        )
                                    }
                                }
                            }
                        }
                        if (pauseDots != null && index == activeIndex) {
                            Text(
                                "♪ ".repeat(pauseDots ?: 0).trim(),
                                color = Color.White.copy(alpha = 0.6f),
                                modifier = Modifier.padding(horizontal = 10.dp).testTag("lyrics_pause_dots"),
                            )
                        }
                    }
                }
            }
        }
    }
    if (showLyricsSheet) {
        LyricsSheet(
            vm = vm,
            settings = settings,
            lyrics = lyrics,
            onAdjust = { tab ->
                showLyricsSheet = false
                lyricsPanelTab = tab
            },
            onSound = {
                showLyricsSheet = false
                onOpenEqualizer()
            },
            onDismiss = { showLyricsSheet = false },
        )
    }
    lyricsPanelTab?.let { tab ->
        LyricsAdjustPanel(
            vm = vm,
            settings = settings,
            song = song,
            lyrics = lyrics,
            positionState = positionState,
            initialTab = tab,
            onDismiss = { lyricsPanelTab = null },
        )
    }
}

/**
 * Karaoke fill: each word renders dim underneath and bright on top, the
 * bright layer clipped to the sung fraction of the word. Only ever called
 * with real provider word timings; line-synced lyrics render per sentence.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KaraokeLine(
    line: com.app.euristic.lyrics.LyricLine,
    positionState: State<Long>,
    fontFamily: FontFamily,
    fontSize: Float,
    textAlign: TextAlign,
) {
    // The provider's own word timings; background-vocal words keep their
    // timings and render dimmer. No synthetic timings are invented.
    val words = remember(line) { line.providerWords() }
    // Position is read ONLY inside drawWithContent below: reading it in
    // composition recomposed + re-laid-out the whole FlowRow (2 Texts
    // per word) at display rate (up to 120x/s) while playing. Now a
    // frame only invalidates the bright words' draw (clip fraction).
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = when (textAlign) {
            TextAlign.Center -> Arrangement.Center
            TextAlign.End -> Arrangement.End
            else -> Arrangement.Start
        },
    ) {
        words.forEach { word ->
            // Per-word derived fraction: only the word being sung
            // changes value per frame, so only its draw invalidates.
            // Reading positionState directly in every word's
            // drawWithContent invalidated ALL words' draw every frame.
            val fractionState = remember(word) {
                derivedStateOf { word.fillFractionAt(positionState.value) }
            }
            Box {
                Text(
                    word.text,
                    fontFamily = fontFamily,
                    fontSize = fontSize.sp, lineHeight = (fontSize * 1.32f).sp,
                    fontWeight = FontWeight.Bold,
                    color = TonalInk.copy(alpha = if (word.isBackground) 0.42f else 0.72f),
                )
                Text(
                    word.text,
                    fontFamily = fontFamily,
                    fontSize = fontSize.sp, lineHeight = (fontSize * 1.32f).sp,
                    fontWeight = FontWeight.Bold,
                    color = if (word.isBackground) TonalCopper.copy(alpha = 0.72f) else TonalCopper,
                    modifier = Modifier.drawWithContent {
                        val fraction = fractionState.value
                        if (fraction > 0f) {
                            val w = size.width * fraction
                            clipRect(
                                left = 0f, top = 0f, right = w, bottom = size.height,
                            ) { this@drawWithContent.drawContent() }
                        }
                    },
                )
            }
            Spacer(Modifier.width((fontSize * 0.28f).dp))
        }
    }
}

/**
 * Full queue sheet: source/mode subtitle, clear & edit, big shuffle/repeat,
 * collapsible played section, now-playing card with EQ bars, upcoming songs
 * with estimated start times, swipe like/remove+undo, multi-select edit with
 * drag reorder and bulk actions, glass clear-confirmation sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    vm: AppViewModel,
    progress: Float = 1f,
    onDragDelta: (Float) -> Unit = {},
    onDragEnd: (Float) -> Unit = {},
    onDismiss: () -> Unit,
    onOpenAmbient: () -> Unit = {},
    onSongMenu: (Song) -> Unit = {},
    onOpenArtist: (Song) -> Unit = {},
    initialEditMode: Boolean = false,
    initialClearConfirm: Boolean = false,
) {
    // Projection with remaining time bucketed to 10s (start-time
    // estimates are minute-resolution): whole-state collection rebuilt
    // played/upcoming lists and recomposed the sheet every 500ms tick.
    val state by remember(vm) {
        vm.playerState.map { player ->
            val remaining = ((player.durationMs.takeIf { it > 0 }
                ?: player.current?.durationMs ?: 0L) - player.positionMs)
                .coerceAtLeast(0L)
            QueueUiState(
                queue = player.queue,
                queueIndex = player.queueIndex,
                current = player.current,
                remainingMs = remaining / 10_000L * 10_000L,
                repeatMode = player.repeatMode,
                shuffle = player.shuffle,
                isPlaying = player.isPlaying,
                queueSource = player.queueSource,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = QueueUiState())
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val reduceMotion = LocalReduceMotion.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // Keys: fixture mode switches (queue -> queue-edit -> queue-clear)
    // reuse this composition, so the initial values must re-apply.
    var editMode by rememberSaveable(initialEditMode) { mutableStateOf(initialEditMode) }
    var selected by rememberSaveable(
        stateSaver = listSaver<Set<Int>, Int>(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) { mutableStateOf<Set<Int>>(emptySet()) }
    var playedExpanded by rememberSaveable { mutableStateOf(false) }
    var showClearConfirm by rememberSaveable(initialClearConfirm) {
        mutableStateOf(initialClearConfirm)
    }
    var otherMenu by remember { mutableStateOf(false) }
    val undoLabel = stringResource(R.string.queue_undo)
    val removedLabel = stringResource(R.string.queue_removed)

    val queue = state.queue
    val currentIndex = state.queueIndex
    val played = queue.take(currentIndex.coerceAtLeast(0))
    val upcoming = queue.drop((currentIndex + 1).coerceAtLeast(0))
    val remainingMs = state.remainingMs
    val offsets = remember(upcoming, remainingMs) {
        queueStartOffsetsMs(upcoming.map { if (it.durationMs > 0) it.durationMs else 210_000L }, remainingMs)
    }
    val timeFormat = remember(locale) { DateFormat.getTimeInstance(DateFormat.SHORT, locale) }
    val modeLabel = when {
        state.repeatMode == Player.REPEAT_MODE_ONE -> stringResource(R.string.queue_mode_repeat_one)
        state.repeatMode == Player.REPEAT_MODE_ALL -> stringResource(R.string.queue_mode_repeat)
        state.shuffle -> stringResource(R.string.queue_mode_shuffle)
        else -> null
    }
    val artworkSeed by vm.artworkSeed.collectAsStateWithLifecycle()
    val sheetTint by animateColorAsState(
        targetValue = androidx.compose.ui.graphics.lerp(
            Color(0xFF101216), artworkSeed ?: Color(0xFF101216), 0.14f,
        ),
        animationSpec = tween(500),
        label = "queueSheetTint",
    )

    // Custom sheet (not ModalBottomSheet) so the Up-next bar drag
    // drives it 1:1: progress 0 = below screen, 1 = fully open.
    // Opaque sheet + deep scrim: NP text behind must not stay
    // readable through/above the sheet (double-exposure).
    BackHandler { onDismiss() }
    // Landscape (Auvalys ref): centred sheet ~3/4 width, NP visible at
    // the sides; portrait stays full-width.
    val queueWideLandscape = rememberWideLandscape()
    BoxWithConstraints(Modifier.fillMaxSize().testTag("queue_sheet")) {
        val sheetHeightPx = with(LocalDensity.current) {
            (maxHeight * 0.97f).toPx()
        }
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f * progress))
                .clickable { onDismiss() },
        )
        Surface(
            color = sheetTint,
            contentColor = Color.White,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth(if (queueWideLandscape) 0.74f else 1f)
                .fillMaxHeight(if (queueWideLandscape) 0.94f else 0.97f)
                .offset {
                    IntOffset(0, ((1f - progress) * sheetHeightPx).roundToInt())
                },
        ) {
        Box(Modifier.fillMaxSize()) {
            // Drag handle: swipe down closes, following the finger.
            Box(
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(30.dp)
                    .pointerInput(Unit) {
                        var velocityY = 0f
                        var lastTime = 0L
                        detectVerticalDragGestures(
                            onDragEnd = { onDragEnd(velocityY) },
                            onDragCancel = { onDragEnd(0f) },
                        ) { change, dragAmount ->
                            change.consume()
                            val now = change.uptimeMillis
                            if (lastTime > 0L && now > lastTime) {
                                velocityY = dragAmount /
                                    ((now - lastTime) / 1000f)
                            }
                            lastTime = now
                            onDragDelta(dragAmount)
                        }
                    }
                    .testTag("queue_drag_handle"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(width = 44.dp, height = 5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.35f)),
                )
            }
            Column(
                Modifier.fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 34.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.queue_title),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            when {
                                editMode -> stringResource(R.string.queue_pick_songs)
                                modeLabel == null -> stringResource(R.string.queue_source_yours)
                                else -> stringResource(
                                    R.string.queue_source_repeat,
                                    stringResource(R.string.queue_source_yours), modeLabel,
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("queue_subtitle"),
                        )
                    }
                    if (editMode) {
                        TextButton(
                            onClick = { editMode = false; selected = emptySet() },
                            modifier = Modifier.pressStretch().testTag("queue_done"),
                        ) {
                            Text(
                                stringResource(R.string.queue_done),
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                      } else {
                        TextButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.pressStretch().testTag("queue_clear"),
                        ) {
                            Text(
                                stringResource(R.string.queue_clear),
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        TextButton(
                            onClick = { editMode = true },
                            modifier = Modifier.pressStretch().testTag("queue_edit"),
                        ) {
                            Text(
                                stringResource(R.string.queue_edit),
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }

                if (editMode && selected.isNotEmpty()) {
                    Text(
                        stringResource(R.string.queue_selected_count, selected.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.testTag("queue_selected_count"),
                    )
                }

                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    QueueModeButton(
                        icon = Icons.Rounded.Shuffle,
                        label = stringResource(R.string.shuffle),
                        active = state.shuffle,
                        modifier = Modifier.weight(1f).testTag("queue_shuffle"),
                        animatedIcon = { tint ->
                            AnimatedShuffleIcon(state.shuffle, tint)
                        },
                    ) { vm.player.toggleShuffle() }
                    QueueModeButton(
                        icon = if (state.repeatMode == Player.REPEAT_MODE_ONE)
                            Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        label = stringResource(R.string.repeat),
                        active = state.repeatMode != Player.REPEAT_MODE_OFF,
                        modifier = Modifier.weight(1f).testTag("queue_repeat"),
                        animatedIcon = { tint ->
                            AnimatedRepeatIcon(state.repeatMode, tint)
                        },
                    ) { vm.player.cycleRepeat() }
                }

                if (editMode) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Box {
                            TextButton(
                                onClick = { otherMenu = true },
                                modifier = Modifier.pressStretch().testTag("queue_edit_menu"),
                            ) {
                                Text(
                                    stringResource(R.string.queue_pick_songs),
                                    color = Color.White.copy(alpha = 0.85f),
                                )
                            }
                            DropdownMenu(expanded = otherMenu, onDismissRequest = { otherMenu = false }, containerColor = Color(0xFF14181B).copy(alpha = 0.88f), shape = TonalMenuShape, border = tonalMenuBorder()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_select_all)) },
                                    onClick = { selected = queue.indices.toSet(); otherMenu = false }, modifier = Modifier.pressStretch(maxStretch = 0.06f)
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_select_played)) },
                                    onClick = { selected = played.indices.toSet(); otherMenu = false }, modifier = Modifier.pressStretch(maxStretch = 0.06f)
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_add_playlist)) },
                                    onClick = { otherMenu = false }, modifier = Modifier.pressStretch(maxStretch = 0.06f)
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_ambient)) },
                                    onClick = { otherMenu = false; onOpenAmbient() }, modifier = Modifier.pressStretch(maxStretch = 0.06f)
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_clear), color = MaterialTheme.colorScheme.error) },
                                    onClick = { otherMenu = false; showClearConfirm = true }, modifier = Modifier.pressStretch(maxStretch = 0.06f)
                                )
                            }
                        }
                    }
                }

                if (queue.isEmpty()) {
                    EmptyState(stringResource(R.string.queue_title), stringResource(R.string.queue_empty))
                  } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(bottom = if (editMode) 92.dp else 20.dp),
                    ) {
                        if (played.isNotEmpty()) {
                            item {
                                Row(
                                    Modifier.pressStretch().fillMaxWidth().clip(RoundedRectangle(14.dp))
                                        .pressTap { playedExpanded = !playedExpanded }
                                        .padding(vertical = 10.dp)
                                        .testTag("queue_played_toggle"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.queue_played, played.size),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White.copy(alpha = 0.75f),
                                    )
                                    Icon(
                                        if (playedExpanded) CupertinoChevronUpIcon else CupertinoChevronDownIcon,
                                        contentDescription = stringResource(R.string.queue_played, played.size),
                                        tint = Color.White.copy(alpha = 0.75f),
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                            if (playedExpanded) {
                                itemsIndexed(played, key = { i, s -> "played-$i-${s.id}" }, contentType = { _, _ -> "queue_row" }) { i, song ->
                                    QueueRow(
                                        modifier = detailAnimateItem(reduceMotion),
                                        vm = vm, song = song, index = i,
                                        isCurrent = false, isPlaying = false,
                                        editMode = editMode, selected = i in selected,
                                        isFavorite = favorites.any { it.id == song.id },
                                        subtitle = if (song.durationMs > 0) formatDuration(song.durationMs) else "~3:30",
                                        onToggleSelect = {
                                            selected = if (i in selected) selected - i else selected + i
                                        },
                                        onClick = { vm.player.seekToQueueIndex(i) },
                                        onRemoved = {
                                            scope.launch {
                                                snackbar.currentSnackbarData?.dismiss()
                                                val result = snackbar.showSnackbar(
                                                    removedLabel, undoLabel,
                                                    duration = SnackbarDuration.Long,
                                                )
                                                if (result == SnackbarResult.ActionPerformed) {
                                                    vm.player.undoRemove()
                                                }
                                            }
                                        },
                                        onMore = { onSongMenu(song) },
                                        onOpenArtist = { onOpenArtist(song) },
                                    )
                                }
                            }
                        }
                        state.current?.let { current ->
                            item {
                                Box(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedRectangle(18.dp))
                                        .background(Color.White.copy(alpha = 0.13f))
                                        .testTag("queue_now"),
                                ) {
                                    QueueRow(
                                        vm = vm, song = current, index = currentIndex,
                                        isCurrent = true, isPlaying = state.isPlaying,
                                        editMode = editMode, selected = currentIndex in selected,
                                        isFavorite = favorites.any { it.id == current.id },
                                        subtitle = formatDuration(current.durationMs),
                                        trailing = stringResource(R.string.queue_now),
                                        onToggleSelect = {
                                            selected = if (currentIndex in selected)
                                                selected - currentIndex else selected + currentIndex
                                        },
                                        onClick = {},
                                        onRemoved = {},
                                        onMore = { onSongMenu(current) },
                                        onOpenArtist = { onOpenArtist(current) },
                                        swipeEnabled = false,
                                    )
                                }
                            }
                        }
                        itemsIndexed(upcoming, key = { i, s -> "next-${currentIndex + 1 + i}-${s.id}" }, contentType = { _, _ -> "queue_row" }) { i, song ->
                            val index = currentIndex + 1 + i
                            val startAt = timeFormat.format(Date(System.currentTimeMillis() + offsets[i]))
                            QueueRow(
                                modifier = detailAnimateItem(reduceMotion),
                                vm = vm, song = song, index = index,
                                isCurrent = false, isPlaying = false,
                                editMode = editMode, selected = index in selected,
                                isFavorite = favorites.any { it.id == song.id },
                                subtitle = if (song.durationMs > 0) formatDuration(song.durationMs) else "~3:30",
                                trailing = startAt,
                                onToggleSelect = {
                                    selected = if (index in selected) selected - index else selected + index
                                },
                                onClick = { vm.player.seekToQueueIndex(index) },
                                onRemoved = {
                                    scope.launch {
                                        snackbar.currentSnackbarData?.dismiss()
                                                val result = snackbar.showSnackbar(
                                                    removedLabel, undoLabel,
                                                    duration = SnackbarDuration.Long,
                                                )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            vm.player.undoRemove()
                                        }
                                    }
                                },
                                onMore = { onSongMenu(song) },
                                        onOpenArtist = { onOpenArtist(song) },
                            )
                        }
                    }
                }
            }

            if (editMode) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .tonalSurface(shape = RoundedCornerShape(26.dp))
                        .clip(RoundedRectangle(26.dp))
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag("queue_edit_bar"),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val selectedSongs = selected.sorted().mapNotNull { queue.getOrNull(it) }
                    TextButton(
                        onClick = { vm.playAfterCurrent(selectedSongs); selected = emptySet() },
                        enabled = selectedSongs.isNotEmpty(),
                        modifier = Modifier.pressStretch(enabled = selectedSongs.isNotEmpty()).testTag("queue_bulk_after"),
                    ) { Text(stringResource(R.string.queue_after_this)) }
                    TextButton(
                        onClick = { vm.addSongsToQueueEnd(selectedSongs); selected = emptySet() },
                        enabled = selectedSongs.isNotEmpty(),
                        modifier = Modifier.pressStretch(enabled = selectedSongs.isNotEmpty()).testTag("queue_bulk_later"),
                    ) { Text(stringResource(R.string.queue_later)) }
                    TextButton(
                        onClick = {
                            vm.removeQueueIndices(selected.filter { it != currentIndex })
                            selected = emptySet()
                        },
                        enabled = selectedSongs.isNotEmpty(),
                        modifier = Modifier.pressStretch(enabled = selectedSongs.isNotEmpty()).testTag("queue_bulk_remove"),
                    ) {
                        Text(stringResource(R.string.queue_remove_selected),
                            color = MaterialTheme.colorScheme.error)
                    }
                    Box {
                        var bulkOther by remember { mutableStateOf(false) }
                        TextButton(
                            onClick = { bulkOther = true },
                            enabled = selectedSongs.isNotEmpty(),
                            modifier = Modifier.pressStretch(enabled = selectedSongs.isNotEmpty()).testTag("queue_bulk_other"),
                        ) { Text(stringResource(R.string.queue_other)) }
                        DropdownMenu(expanded = bulkOther, onDismissRequest = { bulkOther = false }, containerColor = Color(0xFF14181B).copy(alpha = 0.88f), shape = TonalMenuShape, border = tonalMenuBorder()) {
                            playlists.forEach { playlist ->
                                DropdownMenuItem(
                                    text = { Text(playlist.name) },
                                    onClick = {
                                        vm.addSongsToPlaylist(playlist.id, selectedSongs)
                                        selected = emptySet()
                                        bulkOther = false
                                    }, modifier = Modifier.pressStretch(maxStretch = 0.06f)
                                )
                            }
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 196.dp).testTag("queue_snackbar"))
        }
        }
    }

    if (showClearConfirm) {
        ModalBottomSheet(
            onDismissRequest = { showClearConfirm = false },
            containerColor = sheetTint,
            shape = TonalSheetShape,
            contentColor = Color.White,
            scrimColor = Color.Black.copy(alpha = 0.62f),
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
            modifier = Modifier.testTag("queue_clear_confirm"),
        ) {
            TonalWindowEffect(dimAmount = 0f)
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(stringResource(R.string.queue_clear_title),
                    style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.queue_clear_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    shape = RoundedRectangle(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    modifier = Modifier.pressStretch().fillMaxWidth().clip(RoundedRectangle(20.dp))
                        .pressTap {
                            vm.clearQueueKeepingCurrent()
                            showClearConfirm = false
                            selected = emptySet()
                        }
                        .testTag("queue_clear_confirm_action"),
                ) {
                    Text(
                        stringResource(R.string.queue_clear),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    )
                }
                Surface(
                    shape = RoundedRectangle(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.pressStretch().fillMaxWidth().clip(RoundedRectangle(20.dp))
                        .pressTap { showClearConfirm = false }
                        .testTag("queue_clear_cancel"),
                ) {
                    Text(
                        stringResource(R.string.cancel),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}


/**
 * Animated shuffle icon (verdict 2026-12-29): the two crossing
 * arrows visibly swap lanes when toggled -- endpoints morph through
 * the crossing with a spring, arrowheads follow. Active state is
 * the white capsule + dark glyph at the call site.
 */
@Composable
private fun AnimatedShuffleIcon(active: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val progress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reduceMotion) {
            androidx.compose.animation.core.tween(0)
        } else {
            androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 260f)
        },
        label = "shuffleCross",
    )
    // Reused arrow paths: morph frames rewind, never re-allocate.
    val arrowPathA = remember { Path() }
    val arrowPathB = remember { Path() }
    Canvas(modifier.size(24.dp)) {
        val w = size.width; val h = size.height
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = w * 0.09f,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round,
        )
        // Lane endpoints swap with progress: top-left arrow ends
        // bottom-right when active, top-right when inactive.
        val topY = h * 0.30f; val bottomY = h * 0.70f
        val endAY = topY + (bottomY - topY) * progress
        val endBY = bottomY - (bottomY - topY) * progress
        fun arrow(startY: Float, endY: Float, path: Path) {
            path.rewind()
            path.moveTo(w * 0.08f, startY)
            path.cubicTo(w * 0.38f, startY, w * 0.55f, endY, w * 0.82f, endY)
            drawPath(path, tint, style = stroke)
            // Arrowhead at the moving endpoint.
            val ah = w * 0.16f
            drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.82f - ah, endY - ah * 0.72f),
                androidx.compose.ui.geometry.Offset(w * 0.86f, endY), stroke.width,
                androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.82f - ah, endY + ah * 0.72f),
                androidx.compose.ui.geometry.Offset(w * 0.86f, endY), stroke.width,
                androidx.compose.ui.graphics.StrokeCap.Round)
        }
        arrow(topY, endAY, arrowPathA)
        arrow(bottomY, endBY, arrowPathB)
    }
}

/**
 * Animated repeat icon: spins a full turn on every mode change,
 * "1" badge fades/scales in for repeat-one.
 */
@Composable
private fun AnimatedRepeatIcon(mode: Int, tint: Color, modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val rotation = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(mode) {
        if (first) { first = false; return@LaunchedEffect }
        if (!reduceMotion) {
            rotation.animateTo(
                rotation.value + 360f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.82f, stiffness = 180f,
                ),
            )
        }
    }
    Box(modifier.size(24.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.size(24.dp).graphicsLayer { rotationZ = rotation.value },
        ) {
            val w = size.width; val h = size.height
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                width = w * 0.09f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
            val inset = w * 0.16f
            // Two arcs chasing each other.
            drawArc(tint, startAngle = -30f, sweepAngle = 130f, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(w - inset * 2, h - inset * 2),
                style = stroke)
            drawArc(tint, startAngle = 150f, sweepAngle = 130f, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(w - inset * 2, h - inset * 2),
                style = stroke)
            // Arrowheads at arc ends (right-top and left-bottom).
            val ah = w * 0.17f
            drawLine(tint, androidx.compose.ui.geometry.Offset(w - inset - ah, inset + ah * 0.2f),
                androidx.compose.ui.geometry.Offset(w - inset + ah * 0.25f, inset - ah * 0.35f),
                stroke.width, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(tint, androidx.compose.ui.geometry.Offset(inset + ah, h - inset - ah * 0.2f),
                androidx.compose.ui.geometry.Offset(inset - ah * 0.25f, h - inset + ah * 0.35f),
                stroke.width, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        if (mode == Player.REPEAT_MODE_ONE) {
            Text(
                "1",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tint,
                modifier = Modifier.testTag("repeat_one_badge"),
            )
        }
    }
}

@Composable
private fun QueueModeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    animatedIcon: @Composable (Color) -> Unit = { tint ->
        Icon(icon, contentDescription = label, tint = tint)
    },
    onClick: () -> Unit,
) {
    Surface(
        shape = Capsule(),
        color = if (active) TonalCopper else Color.White.copy(alpha = 0.12f),
        modifier = modifier.pressStretch().clip(Capsule()).pressTap { onClick() },
    ) {
        Row(
            Modifier.padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            animatedIcon(if (active) TonalOnCopper else Color.White)
            Spacer(Modifier.width(10.dp))
            Text(
                label, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (active) TonalOnCopper else Color.White,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun QueueRow(
    vm: AppViewModel,
    song: Song,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    editMode: Boolean,
    selected: Boolean,
    isFavorite: Boolean,
    subtitle: String,
    onToggleSelect: () -> Unit,
    onClick: () -> Unit,
    onRemoved: (Song) -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenArtist: () -> Unit = {},
    swipeEnabled: Boolean = true,
    trailing: String? = null,
) {
    val haptics = LocalHapticFeedback.current
    var dragOffsetY by remember(index, song.id) { mutableFloatStateOf(0f) }
    val rowContent: @Composable () -> Unit = {
        Row(
            Modifier.pressStretch()
                .fillMaxWidth()
                .offset { IntOffset(0, dragOffsetY.roundToInt()) }
                .zIndex(if (dragOffsetY != 0f) 1f else 0f)
                .clip(RoundedRectangle(18.dp))
                .background(
                    if (isCurrent) TonalSurfaceHigh else TonalSurfaceContainer,
                )
                .combinedClickable(
                    onClick = { if (editMode) onToggleSelect() else onClick() },
                    onLongClick = { if (!editMode) onMore() },
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("queue_row_$index"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(song, Modifier.size(54.dp), corner = 10, requestPx = 192)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        song.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = if (editMode) {
                            Modifier
                        } else {
                            Modifier.pressStretch()
                                .clip(RoundedRectangle(8.dp))
                                .pressTap { onOpenArtist() }
                                .padding(vertical = 2.dp)
                                .testTag("queue_artist_$index")
                        },
                    )
                    Text(
                        " · " + subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (song.isRecommended) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 3.dp)
                            .testTag("queue_recommended_$index"),
                    ) {
                        Text(
                            stringResource(R.string.queue_recommended),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier
                                .clip(RoundedRectangle(999.dp))
                                .background(Color.White.copy(alpha = 0.18f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                        if (song.recommendationSeed.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    R.string.autoplay_reason, song.recommendationSeed,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.65f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (!editMode) {
                // Animated indicator: pops in on like (incl. swipe /
                // lockscreen / mini-player toggles, same favorites flow)
                // and shrinks back out on unlike; slot stays reserved.
                AnimatedLikeHeart(
                    liked = isFavorite, songId = song.id, iconSize = 16.dp,
                    hideWhenUnliked = true,
                )
                Spacer(Modifier.width(8.dp))
            }
            if (editMode) {
                Icon(
                    if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = stringResource(R.string.queue_selected_count, if (selected) 1 else 0),
                    tint = if (selected) Color.White else Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(26.dp).testTag("queue_select_$index"),
                )
                Spacer(Modifier.width(14.dp))
                Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.queue_edit),
                    tint = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(28.dp).testTag("queue_drag_$index")
                        .pointerInput(index) {
                            var accumulated = 0f
                            detectVerticalDragGestures(
                                onDragStart = { accumulated = 0f },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    accumulated += dragAmount
                                    dragOffsetY = accumulated
                                    val steps = (accumulated / 64.dp.toPx()).roundToInt()
                                    if (steps != 0) {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    }
                                },
                                onDragEnd = {
                                    val steps = (accumulated / 64.dp.toPx()).roundToInt()
                                    dragOffsetY = 0f
                                    if (steps != 0) {
                                        vm.player.moveQueueItem(index, index + steps)
                                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                    }
                                },
                                onDragCancel = { dragOffsetY = 0f },
                            )
                        },
                )
            } else if (trailing != null) {
                if (isCurrent) {
                    EqBars(isPlaying, color = Color.White)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    trailing,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                    modifier = Modifier.testTag("queue_trailing_$index"),
                )
            }
        }
    }
    if (!swipeEnabled || editMode) {
        Box(modifier) { rowContent() }
        return
    }
    val dismissState = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismissState.settledValue) {
        when (dismissState.settledValue) {
            SwipeToDismissBoxValue.StartToEnd -> {
                vm.library.toggleFavorite(song)
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.EndToStart -> {
                vm.player.removeFromQueue(index)
                onRemoved(song)
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.testTag("queue_swipe_$index"),
        backgroundContent = {
            val direction = dismissState.dismissDirection
            Box(
                Modifier.fillMaxSize().clip(RoundedRectangle(16.dp))
                    .background(
                        if (direction == SwipeToDismissBoxValue.StartToEnd) EmberRed
                        else MaterialTheme.colorScheme.errorContainer,
                    )
                    .padding(horizontal = 18.dp),
                contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd)
                    Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (direction != SwipeToDismissBoxValue.StartToEnd) {
                    AnimatedTrashIcon(dismissState)
                } else Icon(
                    when {
                        // Swipe performs the opposite of the current
                        // state: filled = will like, outline = will unlike.
                        isFavorite ->
                            Icons.Rounded.FavoriteBorder
                        else -> Icons.Rounded.Favorite
                    },
                    contentDescription = stringResource(
                        when {
                            direction != SwipeToDismissBoxValue.StartToEnd ->
                                R.string.queue_remove_selected
                            isFavorite -> R.string.unfavorite
                            else -> R.string.favorite
                        },
                    ),
                    tint = Color.White,
                )
            }
        },
    ) { rowContent() }
}


/** Animated trash: lid opens + body wiggles with swipe progress. */
@Composable
internal fun AnimatedTrashIcon(
    dismissState: androidx.compose.material3.SwipeToDismissBoxState,
) {
    androidx.compose.foundation.Canvas(Modifier.size(28.dp).testTag("queue_trash_icon")) {
        val progress = try {
            (kotlin.math.abs(dismissState.requireOffset()) / size.width * 8f)
                .coerceIn(0f, 1f)
        } catch (_: IllegalStateException) {
            0f
        }
        val wiggle = kotlin.math.sin(progress * Math.PI * 3).toFloat() * 4f * progress
        val cx = size.width / 2f + wiggle
        val lidAngle = -38f * progress
        // body
        drawRoundRect(
            Color.White,
            Offset(cx - size.width * 0.30f, size.height * 0.38f),
            Size(size.width * 0.60f, size.height * 0.52f),
            CornerRadius(size.width * 0.08f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(size.width * 0.09f),
        )
        // ribs
        listOf(-0.14f, 0f, 0.14f).forEach { dx ->
            drawLine(
                Color.White,
                Offset(cx + size.width * dx, size.height * 0.48f),
                Offset(cx + size.width * dx, size.height * 0.80f),
                size.width * 0.07f,
            )
        }
        // lid (rotates open around left hinge with progress)
        withTransform({
            rotate(lidAngle, Offset(cx - size.width * 0.36f, size.height * 0.30f))
        }) {
            drawLine(
                Color.White,
                Offset(cx - size.width * 0.38f, size.height * 0.30f),
                Offset(cx + size.width * 0.38f, size.height * 0.30f),
                size.width * 0.10f,
            )
            drawLine(
                Color.White,
                Offset(cx - size.width * 0.14f, size.height * 0.20f),
                Offset(cx + size.width * 0.14f, size.height * 0.20f),
                size.width * 0.09f,
            )
        }
    }
}

/**
 * Lottie user (res/raw/video_error.json, 60fps) untuk state video
 * error saja. Komposisi hanya dibuat saat error tampil, jalur video
 * asli tidak disentuh.
 */
@Composable
internal fun VideoErrorLottie(modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val composition by rememberLottieComposition(
        LottieCompositionSpec.RawRes(
            com.app.euristic.R.raw.video_error,
        ),
    )
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = if (reduceMotion) 1 else
            LottieConstants.IterateForever,
        isPlaying = !reduceMotion,
    )
    LottieAnimation(
        composition = composition,
        progress = { progress },
        modifier = modifier,
    )
}

/**
 * User's Coming Soon SVG (900x260) recreated natively in Canvas:
 * matte frame, corner brackets, status ping, hazard stripes marquee,
 * hero text with sheen, hopping square dots, dual-color rail sweep.
 * Animations stop with reduce-motion; composition only exists while
 * the video area is visible.
 */
@Composable
internal fun ComingSoonBanner(modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val timeMs = if (reduceMotion) {
        remember { androidx.compose.runtime.mutableLongStateOf(1200L) }
    } else {
        val state = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val start = androidx.compose.runtime.withFrameMillis { it }
            while (true) {
                androidx.compose.runtime.withFrameMillis { frame ->
                    state.longValue = frame - start
                }
            }
        }
        state
    }
    // Reused stripe path: the marquee redraws every frame.
    val stripePath = remember { Path() }
    androidx.compose.foundation.Canvas(modifier) {
        val t = timeMs.longValue / 1000f
        val sx = size.width / 900f
        val sy = size.height / 260f
        fun x(v: Float) = v * sx
        fun y(v: Float) = v * sy
        val red = Color(0xFFFF4D2D)
        val yellow = Color(0xFFFFB800)
        val cream = Color(0xFFFFFBEB)
        drawRect(Color(0xFF0C0908))
        drawRect(
            Color(0xFF120F0E), Offset(x(16f), y(16f)),
            Size(x(868f), y(228f)),
        )
        drawRect(
            Color(0xFF292726), Offset(x(16f), y(16f)),
            Size(x(868f), y(228f)),
            style = androidx.compose.ui.graphics.drawscope.Stroke(1f * sx),
        )
        // corner brackets (draw-in first 0.65s)
        val bracketProgress = if (reduceMotion) 1f else (t / 0.65f).coerceIn(0f, 1f)
        val bracketLen = 26f * bracketProgress
        listOf(
            Triple(16f, 16f, red), Triple(884f, 16f, yellow),
            Triple(16f, 244f, yellow), Triple(884f, 244f, red),
        ).forEach { (cx, cy, color) ->
            val dx = if (cx < 450f) bracketLen else -bracketLen
            val dy = if (cy < 130f) bracketLen else -bracketLen
            drawLine(color, Offset(x(cx), y(cy)), Offset(x(cx + dx), y(cy)), 2.5f * sx)
            drawLine(color, Offset(x(cx), y(cy)), Offset(x(cx), y(cy + dy)), 2.5f * sx)
        }
        // status ping + label
        val pingPhase = if (reduceMotion) 0f else (t % 1.8f) / 1.8f
        val pingScale = 1f + pingPhase * 1.4f
        drawRect(
            red.copy(alpha = (0.9f * (1f - pingPhase)).coerceIn(0f, 1f)),
            Offset(x(50f - 4f * pingScale), y(46f - 4f * pingScale)),
            Size(x(8f * pingScale), y(8f * pingScale)),
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * sx),
        )
        drawRect(red, Offset(x(46f), y(42f)), Size(x(8f), y(8f)))
        drawContext.canvas.nativeCanvas.apply {
            // sy is already px-per-SVG-unit (density included); the
            // old extra 2.2x/1.55x multipliers double-counted it and
            // blew every text past its SVG bounds -- hero "Coming"
            // started left of the banner and was cut off
            // (verdict video 2026-12-29 frame 4s). Sizes now derive
            // from the 900x260 viewBox, with a readable floor for
            // the micro labels on phone widths, and every string is
            // measured and shrunk to fit its slot, never clipped.
            val labelPaint = android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG,
            ).apply {
                color = android.graphics.Color.rgb(191, 188, 183)
                textSize = maxOf(11f * sy, 8.5.dp.toPx())
                typeface = android.graphics.Typeface.MONOSPACE
                letterSpacing = 0.2f
            }
            val status = "STATUS // IN DEVELOPMENT"
            val statusMax = x(760f) - x(68f)
            val statusWidth = labelPaint.measureText(status)
            if (statusWidth > statusMax) {
                labelPaint.textSize *= statusMax / statusWidth
            }
            drawText(status, x(68f), y(50f), labelPaint)
            val footPaint = android.graphics.Paint(labelPaint).apply {
                color = android.graphics.Color.rgb(163, 161, 159)
                textSize = maxOf(10f * sy, 8.dp.toPx())
            }
            drawText("REV // 01", x(46f), y(222f), footPaint)
            val dev = "Developer By Xbibz Official"
            val devMax = x(854f) - x(300f)
            val devWidth = footPaint.measureText(dev)
            if (devWidth > devMax) {
                footPaint.textSize *= devMax / devWidth
            }
            drawText(dev, x(854f) - footPaint.measureText(dev), y(222f), footPaint)
        }
        // hazard stripes marquee (clip 778..854)
        val stripeOffset = if (reduceMotion) 0f else -((t * 32f / 1.4f) % 32f)
        clipRect(left = x(778f), top = y(39f), right = x(854f), bottom = y(53f)) {
            var i = -3
            while (i < 8) {
                val baseX = 778f + i * 16f + stripeOffset
                stripePath.rewind()
                stripePath.moveTo(x(baseX), y(39f)); stripePath.lineTo(x(baseX + 8f), y(39f))
                stripePath.lineTo(x(baseX + 2f), y(53f)); stripePath.lineTo(x(baseX - 6f), y(53f))
                stripePath.close()
                drawPath(stripePath, if (i % 2 == 0) red else yellow)
                i++
            }
        }
        // hero text reveal + sheen on "Soon"
        val reveal = if (reduceMotion) 1f else (t / 0.75f).coerceIn(0f, 1f)
        val sheenPhase = if (reduceMotion) 0.5f else (t % 3.6f) / 3.6f
        drawContext.canvas.nativeCanvas.apply {
            val heroPaint = android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG,
            ).apply {
                // 70 SVG units, no density multiplier (sy already
                // carries it; the old 1.55x pushed startX negative
                // and cut the "C" off the banner).
                textSize = 70f * sy
                typeface = android.graphics.Typeface.create(
                    android.graphics.Typeface.DEFAULT,
                    android.graphics.Typeface.BOLD,
                )
                letterSpacing = -0.02f
                alpha = (255 * reveal).toInt()
            }
            val coming = "Coming"
            val soon = "Soon"
            // Fit the SVG text slot (x 46..628, text-anchor end at
            // 628) by measured width: shrink if this font runs
            // wide, grow a little if it runs narrow, so the hero
            // always fills the banner and never overflows it.
            val slotWidth = x(628f) - x(46f)
            val rawWidth = heroPaint.measureText(coming) +
                heroPaint.measureText(soon) + x(16f)
            if (rawWidth > 0f) {
                heroPaint.textSize *= (slotWidth / rawWidth).coerceAtMost(1.18f)
            }
            val soonWidth = heroPaint.measureText(soon)
            val comingWidth = heroPaint.measureText(coming)
            val startX = x(628f) - comingWidth - soonWidth - x(16f)
            val baseY = y(146f) + (1f - reveal) * y(68f)
            heroPaint.color = android.graphics.Color.rgb(255, 251, 235)
            // SVG text-mask clip: the reveal rises inside
            // 46..636 x 72..172 instead of sliding over the footer.
            withSave {
            clipRect(x(46f), y(72f), x(636f), y(172f))
            drawText(coming, startX, baseY, heroPaint)
            val sheenX = startX + comingWidth + x(16f) +
                (sheenPhase * 2.4f - 1.2f) * soonWidth
            heroPaint.shader = android.graphics.LinearGradient(
                sheenX - soonWidth * 0.2f, 0f, sheenX + soonWidth * 0.2f, 0f,
                intArrayOf(
                    android.graphics.Color.rgb(255, 184, 0),
                    android.graphics.Color.rgb(255, 239, 199),
                    android.graphics.Color.rgb(255, 184, 0),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
            drawText(soon, startX + comingWidth + x(16f), baseY, heroPaint)
            }
        }
        // hopping square dots
        listOf(649.5f to red, 669.5f to yellow, 689.5f to cream)
            .forEachIndexed { index, (cx, color) ->
                val phase = if (reduceMotion) 0f else {
                    ((t - index * 0.18f) % 1.6f + 1.6f) % 1.6f / 1.6f
                }
                val hop = if (phase in 0.12f..0.48f) {
                    kotlin.math.sin((phase - 0.12f) / 0.36f * Math.PI).toFloat() * 16f
                } else {
                    0f
                }
                drawRect(
                    color.copy(alpha = if (reduceMotion) 1f else 0.55f + hop / 36f),
                    Offset(x(cx - 5.5f), y(135f - hop)),
                    Size(x(11f), y(11f)),
                )
            }
        // dual-color rail sweep
        clipRect(left = x(46f), top = y(180f), right = x(854f), bottom = y(184f)) {
            drawRect(Color(0xFF242221), Offset(x(46f), y(180f)), Size(x(808f), y(4f)))
            val redPhase = if (reduceMotion) 0.23f else (t % 2.8f) / 2.8f
            val yellowPhase = if (reduceMotion) 0.2f else {
                ((t - 0.2f) % 2.8f + 2.8f) % 2.8f / 2.8f
            }
            drawRect(
                red,
                Offset(x(46f - 240f + redPhase * 1048f), y(180f)),
                Size(x(240f), y(4f)),
            )
            drawRect(
                yellow,
                Offset(x(46f - 110f + yellowPhase * 918f), y(180f)),
                Size(x(110f), y(4f)),
            )
        }
    }
}

/** One double-tap love flight: pop at [start], land on [target]. */
private data class LoveFlight(
    val id: Long,
    val song: Song,
    val start: Offset,
    val target: Offset,
)

/** Pose of the flying heart at progress [t] (0..1). Pure/testable. */
internal data class LoveFlightPose(
    val center: Offset,
    val scale: Float,
    val alpha: Float,
    val rotationDeg: Float,
    val burstProgress: Float,
    val ringProgress: Float,
)

internal const val LOVE_POP_END = 0.30f
internal const val LOVE_LAND_AT = 0.88f

internal fun loveEaseOutBack(p: Float, strength: Float = 1.9f): Float {
    val q = p.coerceIn(0f, 1f) - 1f
    return 1f + (strength + 1f) * q * q * q + strength * q * q
}

internal fun loveQuadBezier(
    start: Offset,
    control: Offset,
    end: Offset,
    p: Float,
): Offset {
    val q = 1f - p
    return Offset(
        q * q * start.x + 2f * q * p * control.x + p * p * end.x,
        q * q * start.y + 2f * q * p * control.y + p * p * end.y,
    )
}

/** Arc control point: bowed up and sideways off the straight line. */
internal fun loveFlightControl(start: Offset, target: Offset): Offset {
    val mid = Offset((start.x + target.x) / 2f, (start.y + target.y) / 2f)
    val dx = target.x - start.x
    val dy = target.y - start.y
    val distance = kotlin.math.hypot(dx, dy)
    return Offset(
        mid.x - dy * 0.16f,
        mid.y + dx * 0.16f - distance * 0.14f,
    )
}

internal fun loveFlightPose(
    t: Float,
    start: Offset,
    target: Offset,
): LoveFlightPose {
    val time = t.coerceIn(0f, 1f)
    return when {
        time < LOVE_POP_END -> {
            // Pop at the tap point: elastic overshoot, slight
            // counter-tilt unwinding, gentle rise, particle burst.
            val p = time / LOVE_POP_END
            LoveFlightPose(
                center = Offset(start.x, start.y - 14f * p),
                scale = loveEaseOutBack(p),
                alpha = (p * 3f).coerceIn(0f, 1f),
                rotationDeg = -10f * (1f - p),
                burstProgress = p,
                ringProgress = 0f,
            )
        }
        time < LOVE_LAND_AT -> {
            // Flight along the arc into the like button, shrinking
            // to button-icon size and merging (alpha) at the end.
            val p = (time - LOVE_POP_END) / (LOVE_LAND_AT - LOVE_POP_END)
            val popTop = Offset(start.x, start.y - 14f)
            val center = loveQuadBezier(
                popTop, loveFlightControl(popTop, target), target, p,
            )
            val merge = ((p - 0.82f) / 0.18f).coerceIn(0f, 1f)
            val tilt = ((target.x - start.x) * 0.02f)
                .coerceIn(-14f, 14f) *
                kotlin.math.sin(p * Math.PI.toFloat())
            LoveFlightPose(
                center = center,
                scale = 1f - 0.64f * (p + kotlin.math.sqrt(p)) / 2f,
                alpha = 1f - merge * merge * 0.92f,
                rotationDeg = tilt,
                burstProgress = 1f,
                ringProgress = 0f,
            )
        }
        else -> {
            // Landed: heart gone (button heart takes over with its
            // own burst), ring pulse expands from the button.
            val p = (time - LOVE_LAND_AT) / (1f - LOVE_LAND_AT)
            LoveFlightPose(
                center = target,
                scale = 0.36f,
                alpha = 0f,
                rotationDeg = 0f,
                burstProgress = 1f,
                ringProgress = p,
            )
        }
    }
}

/**
 * Double-tap love overlay (original implementation). One Canvas,
 * progress read only in the draw phase; composed only while a
 * flight runs. Timeline: pop 280ms -> flight 540ms -> ring 240ms,
 * each segment emphasized-eased (never linear = never kaku), all
 * on the vsync frame clock so 120Hz panels animate at 120fps.
 */
@Composable
private fun NpLoveFlightOverlay(
    flight: LoveFlight,
    onArrive: () -> Unit,
    onDone: () -> Unit,
) {
    val progress = remember(flight.id) { Animatable(0f) }
    val currentOnArrive by rememberUpdatedState(onArrive)
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(flight.id) {
        progress.animateTo(
            LOVE_POP_END,
            tween(280, easing = EuristicMotion.easing),
        )
        progress.animateTo(
            LOVE_LAND_AT,
            tween(
                540,
                easing = androidx.compose.animation.core
                    .CubicBezierEasing(0.45f, 0f, 0.15f, 1f),
            ),
        )
        currentOnArrive()
        progress.animateTo(1f, tween(240, easing = EuristicMotion.easing))
        currentOnDone()
    }
    Canvas(
        Modifier.fillMaxSize().testTag("np_love_flight"),
    ) {
        val t = progress.value
        val pose = loveFlightPose(t, flight.start, flight.target)
        val heartPx = 84.dp.toPx()
        val red = Color(0xFFFF453A)
        // Pop particle burst around the tap point.
        if (pose.burstProgress in 0.01f..0.99f) {
            val bp = pose.burstProgress
            repeat(10) { i ->
                val angle = (i / 10f) * Math.PI.toFloat() * 2f + 0.3f
                val spread = 0.75f + ((i * 37) % 10) / 10f * 0.5f
                val dist = (16f + 52f * bp) * spread * density
                drawCircle(
                    color = if (i % 3 == 0) Color.White else red,
                    radius = ((1f - bp) * 3.2f + 1.1f) * density,
                    center = Offset(
                        flight.start.x +
                            kotlin.math.cos(angle) * dist,
                        flight.start.y - 14f * bp +
                            kotlin.math.sin(angle) * dist,
                    ),
                    alpha = (1f - bp) * (1f - bp),
                )
            }
        }
        // Fading trail hearts sampled behind the flight path.
        if (t > LOVE_POP_END && t < LOVE_LAND_AT) {
            for (k in 3 downTo 1) {
                val trail = loveFlightPose(
                    t - k * 0.035f, flight.start, flight.target,
                )
                drawLoveHeart(
                    center = trail.center,
                    sizePx = heartPx * trail.scale * 0.72f,
                    rotationDeg = trail.rotationDeg,
                    color = red,
                    alpha = 0.16f / k,
                )
            }
        }
        // Arrival ring pulse on the like button.
        if (pose.ringProgress > 0f) {
            val rp = pose.ringProgress
            drawCircle(
                color = red,
                radius = (15f + 30f * rp) * density,
                center = flight.target,
                alpha = (1f - rp) * (1f - rp) * 0.65f,
                style = Stroke(width = ((1f - rp) * 2.6f + 0.6f) * density),
            )
        }
        if (pose.alpha > 0f && pose.scale > 0f) {
            // Soft drop shadow first (one extra path, flight only).
            drawLoveHeart(
                center = Offset(pose.center.x, pose.center.y + 5f * density),
                sizePx = heartPx * pose.scale,
                rotationDeg = pose.rotationDeg,
                color = Color.Black,
                alpha = pose.alpha * 0.28f,
            )
            drawLoveHeart(
                center = pose.center,
                sizePx = heartPx * pose.scale,
                rotationDeg = pose.rotationDeg,
                color = red,
                alpha = pose.alpha,
                strokeColor = Color.White,
                strokeAlpha = pose.alpha * 0.35f,
            )
        }
    }
}

/** Original heart path in a unit box, built once: the flight draws
 *  it up to 5x per frame (trail + shadow + heart), always identical.
 *  Lazy: a top-level Path() runs at file-class init and breaks JVM
 *  unit tests (Android stub) that only call the pure pose functions. */
private val loveHeartPath: Path by lazy { Path().apply {
    moveTo(0f, 0.42f)
    cubicTo(-0.55f, 0.05f, -0.52f, -0.38f, -0.26f, -0.38f)
    cubicTo(-0.10f, -0.38f, 0f, -0.28f, 0f, -0.18f)
    cubicTo(0f, -0.28f, 0.10f, -0.38f, 0.26f, -0.38f)
    cubicTo(0.52f, -0.38f, 0.55f, 0.05f, 0f, 0.42f)
    close()
} }

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLoveHeart(
    center: Offset,
    sizePx: Float,
    rotationDeg: Float,
    color: Color,
    alpha: Float,
    strokeColor: Color? = null,
    strokeAlpha: Float = 0f,
) {
    if (alpha <= 0f || sizePx <= 0f) return
    val path = loveHeartPath
    withTransform({
        translate(center.x, center.y)
        // Pivot MUST be origin: DrawTransform defaults rotate/scale
        // pivot to the canvas centre, which flung the unit heart
        // off-screen (tinydroid frame proof: particles + ring
        // visible, heart missing).
        rotate(rotationDeg, pivot = Offset.Zero)
        scale(sizePx, sizePx, pivot = Offset.Zero)
    }) {
        drawPath(path, color, alpha = alpha)
        if (strokeColor != null && strokeAlpha > 0f) {
            drawPath(
                path, strokeColor, alpha = strokeAlpha,
                style = Stroke(width = 0.028f),
            )
        }
    }
}
