package com.app.euristic.ui

import androidx.core.net.toUri

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.share.ExportPolicy
import com.app.euristic.share.PosterRatio
import com.app.euristic.share.PosterState
import com.app.euristic.share.ShareAudioFetcher
import com.app.euristic.share.ShareExportError
import com.app.euristic.share.ShareExportException
import com.app.euristic.share.ShareRender
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class PosterShareTab { VIDEO, MOTION, IMAGE }

/** Share of the overall progress bar spent fetching the song audio. */
private const val AUDIO_FETCH_SHARE = 0.35f

private data class PosterReady(
    val file: File,
    val mimeType: String,
    val video: Boolean,
    val tab: PosterShareTab,
)

/**
 * "Bagikan poster" glass sheet (reference 2026-12-27): Video | Foto
 * bergerak | Gambar. Every option changes the real export — duration,
 * song clip start, quality, fps, image format — through the validated
 * fallback ladder in ShareRender; failures show a localized reason in
 * the sheet, never a silent no-op.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun PosterShareSheet(
    vm: AppViewModel,
    state: PosterState,
    songs: List<Song>,
    initialTab: PosterShareTab = PosterShareTab.VIDEO,
    onDismiss: () -> Unit,
    withGalleryPermission: (() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    var durationSec by remember { mutableIntStateOf(10) }
    var withSound by remember { mutableStateOf(true) }
    var selectedSong by remember(songs) { mutableStateOf(songs.firstOrNull()) }
    var songPickerOpen by remember { mutableStateOf(false) }
    var startSec by remember { mutableFloatStateOf(15f) }
    var quality by remember { mutableStateOf(ExportPolicy.PosterQuality.P1080) }
    var fps by remember { mutableIntStateOf(30) }
    var imageFormat by remember { mutableStateOf(ExportPolicy.PosterImageFormat.PNG) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    // Stage label under the bar: fetching the song audio first (automatic,
    // no manual download), then rendering. stageProgress is that stage's
    // own fraction; progress is the overall bar.
    var fetchingAudio by remember { mutableStateOf(false) }
    var stageProgress by remember { mutableFloatStateOf(0f) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var lastExportTab by remember { mutableStateOf<PosterShareTab?>(null) }
    var ready by remember { mutableStateOf<PosterReady?>(null) }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    val videoSpec = ExportPolicy.posterVideoSpec(
        state.ratio, quality, fps, durationSec * 1000L,
    )
    val motionSpec = ExportPolicy.motionPhotoSpec(state.ratio)
    val songDurationSec = (selectedSong?.durationMs ?: 0L) / 1000f
    val maxStartSec = if (songDurationSec > durationSec) {
        songDurationSec - durationSec
    } else {
        (240 - durationSec).toFloat()
    }.coerceAtLeast(0f)

    fun fail(failure: Throwable) {
        errorRes = shareExportErrorRes(failure)
        vm.showMessageRes(shareExportErrorRes(failure))
    }

    fun exportVideo(motion: Boolean) {
        if (busy) return
        busy = true
        progress = 0f
        stageProgress = 0f
        fetchingAudio = false
        errorRes = null
        ready = null
        lastExportTab = if (motion) PosterShareTab.MOTION else PosterShareTab.VIDEO
        scope.launch {
            try {
                val artworkByUrl = loadPosterArtwork(context, vm, state)
                // Moving custom background: photo is static; video is
                // sampled per export frame (looped, muted — song audio
                // stays the only audio track).
                val staticBackground = if (state.backgroundIsVideo) {
                    null
                } else {
                    loadPosterBackground(context, state)
                }
                val bgRetriever = if (state.backgroundIsVideo &&
                    state.backgroundPhotoUri.isNotBlank()
                ) {
                    runCatching {
                        android.media.MediaMetadataRetriever().apply {
                            setDataSource(
                                context,
                                state.backgroundPhotoUri.toUri(),
                            )
                        }
                    }.getOrNull()
                } else {
                    null
                }
                val bgDurationMs = bgRetriever?.extractMetadata(
                    android.media.MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                var bgFrameCache: Pair<Long, android.graphics.Bitmap?>? = null
                val spec = if (motion) motionSpec else videoSpec
                // Suara lagu on: fetch the song audio automatically
                // (local/downloaded file, temporary cache, or the
                // VISIONOS-first stream) for the Mulai dari + duration
                // segment. Never force a manual download first.
                val audioUri = if (!motion && withSound) {
                    val song = selectedSong
                        ?: throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE)
                    fetchingAudio = true
                    try {
                        ShareAudioFetcher.fetch(
                            context, vm.innerTube, song,
                            clipStartMs = (startSec.coerceIn(0f, maxStartSec) * 1000)
                                .toLong(),
                            durationMs = spec.durationMs,
                        ) { fraction ->
                            stageProgress = fraction
                            progress = fraction * AUDIO_FETCH_SHARE
                        }
                    } finally {
                        fetchingAudio = false
                        stageProgress = 0f
                    }
                } else {
                    null
                }
                val result = ShareRender.renderAnimatedVideo(
                    context, spec,
                    filePrefix = if (motion) "euristic_motion" else "euristic_poster",
                    drawFrame = { canvas, width, height, positionMs ->
                        val background = if (bgRetriever != null) {
                            val bucket = (positionMs % bgDurationMs) / 125L
                            val cached = bgFrameCache
                            if (cached != null && cached.first == bucket) {
                                cached.second
                            } else {
                                val frame = runCatching {
                                    bgRetriever.getFrameAtTime(
                                        (positionMs % bgDurationMs) * 1000L,
                                        android.media.MediaMetadataRetriever
                                            .OPTION_CLOSEST,
                                    )
                                }.getOrNull()
                                bgFrameCache = bucket to frame
                                frame
                            }
                        } else {
                            staticBackground
                        }
                        drawPosterFrame(
                            canvas, width, height, state, artworkByUrl,
                            phase = ExportPolicy.posterPhase(
                                positionMs, spec.durationMs, seamlessLoop = motion,
                            ),
                            backgroundBitmap = background,
                        )
                    },
                    audioUri = audioUri,
                    clipStartMs = (startSec.coerceIn(0f, maxStartSec) * 1000).toLong(),
                ) { fraction ->
                    stageProgress = fraction
                    progress = if (audioUri != null) {
                        AUDIO_FETCH_SHARE + fraction * (1f - AUDIO_FETCH_SHARE)
                    } else {
                        fraction
                    }
                }
                result.onSuccess { file ->
                    ready = PosterReady(
                        file, "video/mp4", video = true,
                        tab = if (motion) PosterShareTab.MOTION else PosterShareTab.VIDEO,
                    )
                }.onFailure { failure -> fail(failure) }
                try { bgRetriever?.release() } catch (_: Exception) { }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                fail(failure)
            } finally {
                busy = false
                fetchingAudio = false
            }
        }
    }

    fun exportImage() {
        if (busy) return
        busy = true
        progress = 0f
        stageProgress = 0f
        fetchingAudio = false
        errorRes = null
        ready = null
        lastExportTab = PosterShareTab.IMAGE
        scope.launch {
            try {
                val bitmap = renderPosterBitmap(context, vm, state)
                val file = ShareRender.saveBitmap(
                    context, bitmap,
                    "euristic_poster_${System.currentTimeMillis()}." +
                        imageFormat.extension,
                    format = imageFormat,
                )
                ready = PosterReady(
                    file, imageFormat.mimeType, video = false,
                    tab = PosterShareTab.IMAGE,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                fail(failure)
            } finally {
                busy = false
            }
        }
    }

    fun shareReady(targetPackage: String?) {
        val current = ready ?: return
        try {
            val intent = ShareRender.shareFileIntent(
                context, current.file, current.mimeType, "Euristic",
            )
            if (targetPackage != null) {
                intent.setPackage(targetPackage)
                context.startActivity(intent)
            } else {
                context.startActivity(Intent.createChooser(intent, "Euristic"))
            }
        } catch (notFound: ActivityNotFoundException) {
            vm.showMessageRes(R.string.poster_whatsapp_missing)
        } catch (failure: Exception) {
            vm.showMessageRes(R.string.error_generic)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF141618).copy(alpha = 0.82f),
        shape = GlassSheetShape,
        modifier = Modifier.testTag("poster_share_sheet"),
    ) {
        GlassWindowEffect(dimAmount = 0f)
        // Cap the sheet height and keep the primary action in a sticky
        // footer. Without the cap the tall Video tab measures taller
        // than the screen: the scroll viewport becomes the full content
        // height (nothing left to scroll) and "Buat video" lands below
        // the fold, unreachable (KVM 52119674078, screenshot 80f).
        // Options scroll above the
        // footer, and Buat/progress/error/ready actions are always
        // visible on short screens, landscape, and large fonts. Title
        // and tabs scroll with the options so header+footer can never
        // squeeze the scroll area to zero or clip the footer.
        Column(
            Modifier.fillMaxWidth()
                // ModalBottomSheet is a separate dialog window: the
                // testTagsAsResourceId on EuristicRoot's Surface does not
                // reach in here, so without this no testTag in the sheet
                // appears as resource-id in uiautomator dumps and KVM
                // could not tap poster_make_* even though the sticky
                // footer button was fully on screen (KVM 52135140287).
                .semantics { testTagsAsResourceId = true }
                .heightIn(
                    max = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.92f).toDp() },
                ),
        ) {
            Column(
                Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    stringResource(R.string.poster_share_title),
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                PosterSegmented(
                    options = listOf(
                        PosterShareTab.VIDEO to stringResource(R.string.poster_tab_video),
                        PosterShareTab.MOTION to stringResource(R.string.poster_tab_motion),
                        PosterShareTab.IMAGE to stringResource(R.string.poster_tab_image),
                    ),
                    selected = tab,
                    testTagPrefix = "poster_share_tab",
                    enabled = !busy,
                ) { value ->
                    tab = value
                    ready = null
                    errorRes = null
                }
                when (tab) {
                    PosterShareTab.VIDEO -> {
                        SheetLabel(stringResource(R.string.poster_duration))
                        PosterSegmented(
                            options = listOf(8, 10, 12, 15).map { seconds ->
                                seconds to stringResource(R.string.share_seconds, seconds)
                            },
                            selected = durationSec,
                            testTagPrefix = "poster_duration",
                            enabled = !busy,
                        ) { durationSec = it }
                        SheetLabel(stringResource(R.string.poster_sound))
                        PosterSegmented(
                            options = listOf(
                                true to stringResource(R.string.poster_sound_song),
                                false to stringResource(R.string.poster_sound_none),
                            ),
                            selected = withSound,
                            testTagPrefix = "poster_sound",
                            enabled = !busy,
                        ) { withSound = it }
                        if (withSound) {
                            // Song picker chip (artist) + start-from slider
                            // with the big glass capsule thumb.
                            Box(
                                Modifier.liquidStretch(enabled = !busy)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .glassTap(enabled = !busy) {
                                        songPickerOpen = !songPickerOpen
                                    }
                                    .padding(horizontal = 18.dp, vertical = 12.dp)
                                    .testTag("poster_song_picker"),
                            ) {
                                Text(
                                    (selectedSong?.artist?.takeIf { it.isNotBlank() }
                                        ?: selectedSong?.title.orEmpty()) + "  ⇕",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                )
                            }
                            if (songPickerOpen) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(rememberScrollState())
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .padding(vertical = 6.dp),
                                ) {
                                    songs.forEach { song ->
                                        Text(
                                            song.title + " · " + song.artist,
                                            color = if (song.id == selectedSong?.id) {
                                                Color.White
                                            } else {
                                                Color.White.copy(alpha = 0.75f)
                                            },
                                            fontWeight = if (song.id == selectedSong?.id) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                                .clickable(enabled = !busy) {
                                                    selectedSong = song
                                                    songPickerOpen = false
                                                }
                                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                                .testTag("poster_song_" + song.id.hashCode()),
                                        )
                                    }
                                }
                            }
                            SheetLabel(stringResource(R.string.poster_start_from))
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    formatClipTime(startSec.coerceIn(0f, maxStartSec)),
                                    color = Color.White,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("poster_start_value"),
                                )
                                Spacer(Modifier.width(14.dp))
                                val startRange = 0f..maxStartSec.coerceAtLeast(1f)
                                val startState = rememberSliderState(
                                    value = startSec.coerceIn(0f, maxStartSec),
                                    trackRange = startRange,
                                )
                                Slider(
                                    state = startState,
                                    onValueChange = { startState.value = it; startSec = it },
                                    enabled = !busy,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.White,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                                    ),
                                    thumb = {
                                        Box(
                                            Modifier.size(width = 54.dp, height = 34.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.92f))
                                                .border(
                                                    1.dp,
                                                    Color.White.copy(alpha = 0.6f),
                                                    RoundedCornerShape(50),
                                                ),
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                        .testTag("poster_start_slider"),
                                )
                            }
                        }
                        SheetLabel(stringResource(R.string.poster_quality))
                        PosterSegmented(
                            options = listOf(
                                ExportPolicy.PosterQuality.P720 to "720p",
                                ExportPolicy.PosterQuality.P1080 to "1080p",
                            ),
                            selected = quality,
                            testTagPrefix = "poster_quality",
                            enabled = !busy,
                        ) { quality = it }
                        SheetLabel("FPS")
                        PosterSegmented(
                            options = listOf(24, 30, 60).map { it to it.toString() },
                            selected = fps,
                            testTagPrefix = "poster_fps",
                            enabled = !busy,
                        ) { fps = it }
                        Text(
                            stringResource(
                                R.string.poster_summary,
                                videoSpec.width, videoSpec.height,
                                videoSpec.fps, durationSec,
                            ),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 17.sp,
                            modifier = Modifier.testTag("poster_video_summary"),
                        )
                    }
                    PosterShareTab.MOTION -> {
                        Text(
                            stringResource(
                                R.string.poster_summary,
                                motionSpec.width, motionSpec.height,
                                motionSpec.fps, (motionSpec.durationMs / 1000).toInt(),
                            ),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 17.sp,
                            modifier = Modifier.testTag("poster_motion_summary"),
                        )
                    }
                    PosterShareTab.IMAGE -> {
                        SheetLabel(stringResource(R.string.poster_format))
                        PosterSegmented(
                            options = listOf(
                                ExportPolicy.PosterImageFormat.PNG to "PNG",
                                ExportPolicy.PosterImageFormat.JPEG to "JPEG",
                            ),
                            selected = imageFormat,
                            testTagPrefix = "poster_format",
                            enabled = !busy,
                        ) { imageFormat = it }
                        Text(
                            stringResource(
                                R.string.poster_image_size,
                                state.ratio.width, state.ratio.height,
                                if (state.ratio == PosterRatio.STORY_9_16) {
                                    "9:16 Story"
                                } else {
                                    state.ratio.label
                                },
                            ),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 17.sp,
                            modifier = Modifier.testTag("poster_image_size"),
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (busy) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().testTag("poster_share_progress"),
                    )
                    Text(
                        stringResource(
                            if (fetchingAudio) {
                                R.string.share_fetching_audio
                            } else {
                                R.string.share_exporting
                            },
                            (stageProgress.coerceIn(0f, 1f) * 100).toInt(),
                        ),
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("poster_share_stage"),
                    )
                }
                errorRes?.let { res ->
                    Text(
                        stringResource(res),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("poster_share_error"),
                    )
                    if (!busy && ready == null && lastExportTab != null) {
                        SecondaryAction(
                            text = stringResource(R.string.retry),
                            testTag = "poster_share_retry",
                            enabled = !busy,
                        ) {
                            when (lastExportTab) {
                                PosterShareTab.VIDEO -> exportVideo(motion = false)
                                PosterShareTab.MOTION -> exportVideo(motion = true)
                                PosterShareTab.IMAGE -> exportImage()
                                null -> Unit
                            }
                        }
                    }
                }

                val currentReady = ready
                if (currentReady != null) {
                    val current = currentReady
                    Text(
                        stringResource(
                            when (current.tab) {
                                PosterShareTab.VIDEO -> R.string.poster_video_ready
                                PosterShareTab.MOTION -> R.string.poster_motion_ready
                                PosterShareTab.IMAGE -> R.string.poster_image_ready
                            },
                        ),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.testTag("poster_ready"),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { shareReady("com.whatsapp") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black,
                            ),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.liquidStretch()
                                .height(54.dp)
                                .testTag("poster_whatsapp_status"),
                        ) {
                            Text(
                                stringResource(R.string.poster_whatsapp_status),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Button(
                            onClick = { shareReady("com.whatsapp.w4b") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.18f),
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.liquidStretch()
                                .height(54.dp)
                                .testTag("poster_whatsapp_business"),
                        ) {
                            Text(
                                stringResource(R.string.poster_whatsapp_business),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.weight(1f)) {
                        SecondaryAction(
                            text = stringResource(R.string.share_save_gallery),
                            testTag = "poster_ready_save_gallery",
                            enabled = !busy,
                        ) {
                            withGalleryPermission {
                                scope.launch {
                                    ShareRender.saveToGallery(
                                        context, current.file, current.video,
                                    ).onSuccess {
                                        vm.showMessageRes(R.string.share_saved_gallery)
                                    }.onFailure { failure -> fail(failure) }
                                }
                            }
                        }
                        }
                        Box(Modifier.weight(1f)) {
                        SecondaryAction(
                            text = stringResource(R.string.poster_share),
                            testTag = "poster_ready_share",
                            enabled = !busy,
                        ) { shareReady(null) }
                        }
                    }
                    Text(
                        stringResource(R.string.poster_make_again),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.liquidStretch()
                            .glassTap { ready = null }
                            .padding(vertical = 8.dp)
                            .testTag("poster_make_again"),
                    )
                } else {
                    when (tab) {
                        PosterShareTab.VIDEO -> MakeButton(
                            text = stringResource(R.string.poster_make_video),
                            testTag = "poster_make_video",
                            enabled = !busy,
                        ) { exportVideo(motion = false) }
                        PosterShareTab.MOTION -> MakeButton(
                            text = stringResource(R.string.poster_make_motion),
                            testTag = "poster_make_motion",
                            enabled = !busy,
                        ) { exportVideo(motion = true) }
                        PosterShareTab.IMAGE -> MakeButton(
                            text = stringResource(R.string.poster_make_image),
                            testTag = "poster_make_image",
                            enabled = !busy,
                        ) { exportImage() }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text,
        color = Color.White.copy(alpha = 0.75f),
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun MakeButton(
    text: String,
    testTag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White,
            contentColor = Color.Black,
            disabledContainerColor = Color.White.copy(alpha = 0.4f),
            disabledContentColor = Color.Black.copy(alpha = 0.5f),
        ),
        shape = RoundedCornerShape(50),
        modifier = Modifier.liquidStretch(enabled = enabled)
            .fillMaxWidth()
            .height(60.dp)
            .testTag(testTag),
    ) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

/** Reference segmented control: dark glass track, grey selected pill. */
@Composable
private fun <T> PosterSegmented(
    options: List<Pair<T, String>>,
    selected: T,
    testTagPrefix: String,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                Modifier.weight(1f)
                    .liquidStretch(enabled = enabled)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isSelected) {
                            Color.White.copy(alpha = 0.32f)
                        } else {
                            Color.Transparent
                        },
                    )
                    .glassTap(enabled = enabled) { onSelect(value) }
                    .padding(vertical = 12.dp)
                    .testTag(testTagPrefix + "_" + value.toString().lowercase()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}

private fun formatClipTime(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
