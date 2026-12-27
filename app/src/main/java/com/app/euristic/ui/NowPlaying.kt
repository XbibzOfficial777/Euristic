package com.app.euristic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.formatDuration
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.lyrics.LyricsRepository
import com.app.euristic.lyrics.LyricsSync
import com.app.euristic.util.isMeteredNetwork
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.woowla.compose.icon.collections.ionicons.ionicons.Outline
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.Heart
import com.woowla.compose.icon.collections.ionicons.Ionicons
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun NowPlayingScreen(
    vm: AppViewModel,
    onClose: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onShare: (Song) -> Unit,
    backdrop: Backdrop? = null,
    onOpenOutput: () -> Unit = {},
    onOpenAmbient: () -> Unit = {},
    onSongMenu: (Song) -> Unit = {},
    fixtureLyrics: Boolean = false,
    fixtureVideo: Boolean = false,
) {
    val state by vm.playerState.collectAsStateWithLifecycle()
    val song = state.current ?: return
    val settings by vm.settings.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val downloadProgress by vm.downloads.progress.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Fixture flags are rememberSaveable keys so a fixture arriving while
    // Now Playing is already composed still switches lyrics/video mode.
    var showLyrics by rememberSaveable(song.id, fixtureLyrics) {
        mutableStateOf(fixtureLyrics)
    }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var videoMode by rememberSaveable(song.id, fixtureVideo) {
        mutableStateOf(fixtureVideo)
    }
    var sliderPosition by remember(song.id) { mutableFloatStateOf(-1f) }
    val duration = state.durationMs.takeIf { it > 0 }
        ?: state.streamDurationMs.takeIf { it > 0 } ?: song.durationMs
    val position = rememberInterpolatedPosition(state.positionMs, state.isPlaying, state.speed)
    val progress = when {
        sliderPosition >= 0f -> sliderPosition
        duration > 0 -> position.toFloat() / duration
        else -> 0f
    }
    val currentLyric = remember(lyrics, position) {
        lyrics?.lines?.lastOrNull { it.startMs <= position }?.text.orEmpty()
    }
    val upNext = state.queue.getOrNull(state.queueIndex + 1)
    val metered = remember(song.id) { context.isMeteredNetwork() }
    val videoAvailable = settings.videoEnabled && !metered

    // Full-bleed artwork background with a dark gradient (video reference);
    // controls sit in the lower half over it.
    Box(Modifier.fillMaxSize().testTag("now_playing")) {
        Artwork(song, Modifier.fillMaxSize(), corner = 0)
        val lyricsScrim by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (showLyrics) 1f else 0f,
            animationSpec = androidx.compose.animation.core.spring(0.85f, 160f),
            label = "lyricsScrim",
        )
        if (lyricsScrim > 0.01f) {
            Box(
                Modifier.fillMaxSize()
                    .alpha(lyricsScrim)
                    .blur(48.dp)
                    .background(Color.Black.copy(alpha = 0.62f)),
            ) {
                Artwork(song, Modifier.fillMaxSize(), corner = 0)
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f * lyricsScrim)))
        }
        Box(
            Modifier.fillMaxSize().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.25f),
                    0.45f to Color.Black.copy(alpha = 0.45f),
                    1f to Color.Black.copy(alpha = 0.88f),
                ),
            ),
        )
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides Color.White,
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("np_close")) {
                Icon(Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.close), modifier = Modifier.size(32.dp))
            }
            Column(Modifier.padding(start = 2.dp)) {
                Text(
                    stringResource(R.string.now_playing),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.75f),
                )
                Text(
                    song.album.ifBlank { song.artist },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            // Cast / share / menu glass capsule.
            Row(
                Modifier.liquidGlass(backdrop = null, shape = LensShape, lensAmountDp = 10f)
                    .clip(Capsule()).padding(horizontal = 4.dp).testTag("np_actions_capsule"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        if (!videoMode && !videoAvailable) vm.showMessageRes(R.string.np_video_unavailable)
                        else videoMode = !videoMode
                    },
                    modifier = Modifier.testTag("np_video_toggle"),
                ) {
                    Icon(
                        Icons.Rounded.Cast, contentDescription = stringResource(R.string.np_video),
                        tint = if (videoMode) Color.White else Color.White.copy(alpha = 0.55f),
                    )
                }
                IconButton(onClick = onOpenOutput, modifier = Modifier.testTag("np_cast")) {
                    Icon(Icons.Rounded.Cast, contentDescription = stringResource(R.string.np_cast))
                }
                IconButton(onClick = { onShare(song) }, modifier = Modifier.testTag("np_share")) {
                    Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share))
                }
                IconButton(onClick = { onSongMenu(song) }, modifier = Modifier.testTag("np_menu")) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.more_options))
                }
            }
        }

        AnimatedContent(
            targetState = when {
                showLyrics -> "lyrics"
                videoMode -> "video"
                else -> "artwork"
            },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "nowPlayingContent",
            modifier = Modifier.weight(1f),
        ) { mode ->
            when (mode) {
                "lyrics" -> LyricsView(vm, position)
                "video" -> Box(
                    Modifier.fillMaxSize().clip(RoundedRectangle(26.dp))
                        .background(Color.Black).testTag("np_video_surface"),
                    contentAlignment = Alignment.Center,
                ) {
                    Artwork(song, Modifier.fillMaxSize(), corner = 26)
                    Badge(
                        stringResource(R.string.np_video_badge),
                        Modifier.align(Alignment.TopStart).padding(14.dp),
                    )
                    if (state.resolving) CircularProgressIndicator(color = Color.White)
                }
                else -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.fillMaxSize()) {
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    song.artist + if (song.album.isNotBlank()) " • ${song.album}" else "",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (currentLyric.isNotBlank() && !showLyrics) {
                    androidx.compose.animation.AnimatedContent(
                        targetState = currentLyric,
                        transitionSpec = {
                            (androidx.compose.animation.slideInVertically(
                                animationSpec = androidx.compose.animation.core.spring(0.85f, 300f),
                            ) { it / 2 } + androidx.compose.animation.fadeIn())
                                .togetherWith(
                                    androidx.compose.animation.slideOutVertically(
                                        animationSpec = androidx.compose.animation.core.spring(0.9f, 360f),
                                    ) { -it / 2 } + androidx.compose.animation.fadeOut(),
                                )
                        },
                        label = "npLyricLine",
                    ) { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("np_lyric_line")
                                .semantics { contentDescription = line },
                        )
                    }
                }
            }
            IconButton(
                onClick = { vm.library.toggleFavorite(song) },
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f)).testTag("np_like"),
            ) {
                val liked = favorites.any { it.id == song.id }
                Icon(
                    if (liked) Icons.Rounded.Favorite else Ionicons.Outline.Heart,
                    contentDescription = stringResource(if (liked) R.string.unfavorite else R.string.favorite),
                    tint = if (liked) EmberRed else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(30.dp),
                )
            }
        }

        state.error?.let { errorCode ->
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
                            errorCode.contains("age") -> R.string.error_stream_age
                            errorCode.contains("no_direct_format") -> R.string.error_stream_no_format
                            errorCode.contains("login") -> R.string.error_stream_login
                            errorCode.contains("unplayable") -> R.string.error_stream_unplayable
                            errorCode.contains("network") || errorCode.contains("offline") ->
                                R.string.error_offline
                            else -> R.string.error_stream
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { vm.player.retryPlayback() },
                    modifier = Modifier.testTag("np_error_retry"),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
        }

        EuristicSlider(
            value = progress.coerceIn(0f, 1f),
            onValueChange = { sliderPosition = it },
            onValueChangeFinished = {
                if (duration > 0 && sliderPosition >= 0f) {
                    vm.player.seekTo((sliderPosition * duration).toLong())
                }
                sliderPosition = -1f
            },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.onSurface,
                activeTrackColor = MaterialTheme.colorScheme.onSurface,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.testTag("np_seek"),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(formatDuration(position), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            QualityBadge(vm, song)
            Spacer(Modifier.weight(1f))
            Text(
                "-" + formatDuration((duration - position).coerceAtLeast(0)),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { showLyrics = !showLyrics },
                modifier = Modifier.testTag("np_lyrics_toggle"),
            ) {
                Icon(
                    Icons.Rounded.Lyrics, contentDescription = stringResource(R.string.lyrics),
                    tint = if (showLyrics) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
            IconButton(onClick = { vm.player.previous() }, modifier = Modifier.testTag("np_previous")) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.previous),
                    modifier = Modifier.size(40.dp))
            }
            Surface(
                shape = CircleShape, color = Color.Transparent,
                modifier = Modifier.size(72.dp).clip(CircleShape)
                    .clickable { vm.player.togglePlayPause() }.testTag("np_play_pause"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (state.resolving) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp))
                    } else {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(if (state.isPlaying) R.string.pause else R.string.play),
                            tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(54.dp),
                        )
                    }
                }
            }
            IconButton(onClick = { vm.player.next() }, modifier = Modifier.testTag("np_next")) {
                Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.next),
                    modifier = Modifier.size(40.dp))
            }
            IconButton(onClick = onOpenEqualizer, modifier = Modifier.testTag("np_equalizer")) {
                Icon(
                    Icons.Rounded.Equalizer,
                    contentDescription = stringResource(R.string.equalizer),
                    tint = Color.White, modifier = Modifier.size(28.dp),
                )
            }
        }

        if (upNext != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth()
                    .liquidGlass(backdrop = null, shape = RoundedCornerShape(24.dp), lensAmountDp = 10f)
                    .clip(RoundedRectangle(24.dp))
                    .clickable { showQueue = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("np_up_next"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(upNext, Modifier.size(40.dp), corner = 12)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.np_up_next), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(upNext.title, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.player.toggleShuffle() }, modifier = Modifier.testTag("np_shuffle")) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = stringResource(R.string.shuffle),
                        tint = if (state.shuffle) EmberOrange else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { vm.player.cycleRepeat() }, modifier = Modifier.testTag("np_repeat")) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = stringResource(R.string.repeat),
                        tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) EmberOrange
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    }
    }

    if (showQueue) {
        QueueSheet(
            vm = vm, backdrop = backdrop,
            onDismiss = { showQueue = false },
            onOpenAmbient = { showQueue = false; onOpenAmbient() },
            onSongMenu = onSongMenu,
        )
    }
}

@Composable
private fun QualityBadge(vm: AppViewModel, song: Song) {
    val state by vm.playerState.collectAsStateWithLifecycle()
    val label = when {
        song.localUri.endsWith(".flac", ignoreCase = true) ||
            song.title.endsWith(".flac", ignoreCase = true) ->
            stringResource(R.string.np_quality_flac)
        song.isLocal -> stringResource(R.string.np_quality_local)
        // Only the actually resolved stream may claim a codec/bitrate.
        // v1.0.0 hard-coded "AAC · 160 kbps" from the quality setting even
        // when no stream had resolved at all.
        else -> state.streamQualityLabel
    }
    if (label.isNotBlank()) {
        Badge(label, Modifier.testTag("np_quality"))
    }
}

/** Frame-interpolated playback position so word highlight is smooth,
 *  not limited to the player's 2 fps state tick. */
@Composable
fun rememberInterpolatedPosition(basePositionMs: Long, isPlaying: Boolean, speed: Float): Long {
    var position by remember { mutableLongStateOf(basePositionMs) }
    LaunchedEffect(basePositionMs, isPlaying, speed) {
        position = basePositionMs
        if (!isPlaying) return@LaunchedEffect
        var lastFrame = -1L
        while (true) {
            withFrameMillis { frame ->
                if (lastFrame >= 0) {
                    position += ((frame - lastFrame) * speed).toLong()
                }
                lastFrame = frame
            }
        }
    }
    return position
}

@Composable
private fun SleepTimerButton(vm: AppViewModel) {
    var expanded by remember { mutableStateOf(false) }
    val end by vm.sleepTimerEnd.collectAsStateWithLifecycle()
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.testTag("np_sleep_timer")) {
            Icon(
                Icons.Rounded.Timer, contentDescription = stringResource(R.string.sleep_timer),
                tint = if (end != null) EmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sleep_off)) },
                onClick = { vm.setSleepTimer(0); expanded = false },
            )
            listOf(5, 15, 30, 45, 60, 90).forEach { minutes ->
                DropdownMenuItem(
                    text = {
                        Text(pluralStringResource(R.plurals.sleep_minutes_plurals, minutes, minutes))
                    },
                    onClick = { vm.setSleepTimer(minutes); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun SpeedButton(vm: AppViewModel) {
    var expanded by remember { mutableStateOf(false) }
    val state by vm.playerState.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }
    }
    Box {
        TextButton(onClick = { expanded = true }, modifier = Modifier.testTag("np_speed")) {
            Text(
                stringResource(R.string.speed_value, format.format(state.speed)),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.speed_value, format.format(speed))) },
                    onClick = { vm.player.setSpeed(speed); expanded = false },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsView(vm: AppViewModel, positionMs: Long? = null) {
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val loading by vm.lyricsLoading.collectAsStateWithLifecycle()
    val state by vm.playerState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val song = state.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var providerMenu by remember { mutableStateOf(false) }
    val position = positionMs ?: rememberInterpolatedPosition(state.positionMs, state.isPlaying, state.speed)
    val lyricsFont: FontFamily = remember(settings.lyricsFontId) {
        runCatching { FontCatalog.fontFamily(context, settings.lyricsFontId) }.getOrNull()
            ?: EuristicFontFamily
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

    Column(Modifier.fillMaxSize().testTag("lyrics_view")) {
        // Source is automatic; the Aa button is the only (advanced) override.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val resultForLabel = lyrics
            if (resultForLabel != null && resultForLabel.attribution.isNotBlank()) {
                val syncLabel = stringResource(
                    when (resultForLabel.sync) {
                        LyricsSync.WORD -> R.string.lyrics_per_word
                        LyricsSync.LINE -> R.string.lyrics_per_line
                        LyricsSync.PLAIN -> R.string.lyrics_plain_label
                    },
                )
                Text(
                    resultForLabel.attribution.substringBefore(" ·") + " · " + syncLabel,
                    color = Color.White.copy(alpha = 0.55f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 20.dp).testTag("lyrics_source_label"),
                )
            }
            Spacer(Modifier.weight(1f))
            Box {
                TextButton(onClick = { providerMenu = true }, modifier = Modifier.testTag("lyrics_source")) {
                    Text("Aa", color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.lyrics_auto)) },
                        onClick = {
                            providerMenu = false
                            song?.let { vm.loadLyrics(it) }
                        },
                    )
                    LyricsRepository.providerNames.forEach { provider ->
                        DropdownMenuItem(
                            text = { Text(provider) },
                            onClick = {
                                providerMenu = false
                                song?.let { vm.loadLyrics(it, forceProvider = provider) }
                            },
                        )
                    }
                }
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
            lyrics == null -> EmptyState(stringResource(R.string.lyrics), stringResource(R.string.lyrics_none))
            else -> {
                val result = lyrics ?: return@Column
                val activeIndex = if (result.sync == LyricsSync.PLAIN) -1
                    else result.lines.indexOfLast { it.startMs <= position }
                val listState = rememberLazyListState()
                var manualUntilMs by remember { mutableLongStateOf(0L) }
                LaunchedEffect(listState) {
                    snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                        if (scrolling) manualUntilMs = System.currentTimeMillis() + 4_000
                    }
                }
                LaunchedEffect(activeIndex, settings.lyricsFollow) {
                    if (settings.lyricsFollow && activeIndex >= 0 &&
                        !listState.isScrollInProgress &&
                        System.currentTimeMillis() > manualUntilMs
                    ) {
                        val viewport = listState.layoutInfo.viewportSize.height
                        val offset = if (viewport > 0) -(viewport * 0.36f).toInt() else 0
                        if (reduceMotion) listState.scrollToItem(activeIndex, offset)
                        else listState.animateScrollToItem(activeIndex, offset)
                    }
                }
                val inPause = settings.lyricsPauseDots && activeIndex >= 0 &&
                    activeIndex < result.lines.lastIndex &&
                    result.lines[activeIndex + 1].startMs - position > 6_000
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 120.dp, bottom = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(spacing.dp),
                ) {
                    itemsIndexed(result.lines, key = { index, line -> "$index-${line.startMs}" }) { index, line ->
                        val isActive = index == activeIndex
                        val distance = if (activeIndex < 0) 0 else kotlin.math.abs(index - activeIndex)
                        val targetAlpha = when {
                            result.sync == LyricsSync.PLAIN -> 0.92f
                            isActive -> 1f
                            !settings.lyricsDimOthers -> 0.72f
                            distance == 1 -> 0.55f
                            distance == 2 -> 0.34f
                            distance == 3 -> 0.20f
                            else -> 0.12f
                        }
                        val lineAlpha by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = androidx.compose.animation.core.spring(0.85f, 160f),
                            label = "lyricAlpha",
                        )
                        val lineScale by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = if (isActive || reduceMotion) 1f else 0.96f,
                            animationSpec = androidx.compose.animation.core.spring(0.85f, 160f),
                            label = "lyricScale",
                        )
                        val duetSide = settings.lyricsDuet && index % 2 == 1
                        val textAlign = when {
                            duetSide -> TextAlign.End
                            alignCenter -> TextAlign.Center
                            alignEnd -> TextAlign.End
                            else -> TextAlign.Start
                        }
                        Box(
                            Modifier.fillMaxWidth()
                                .graphicsLayer {
                                    alpha = lineAlpha
                                    scaleX = lineScale
                                    scaleY = lineScale
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                                        if (alignCenter) 0.5f else 0f, 0.5f,
                                    )
                                }
                                .then(
                                    if (!isActive && distance >= 2 && !reduceMotion) {
                                        Modifier.blur((distance.coerceAtMost(4) * 1.2f).dp)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clip(RoundedRectangle(14.dp))
                                .background(
                                    if (chatStyle && isActive)
                                        Color.White.copy(alpha = 0.14f)
                                    else Color.Transparent,
                                )
                                .clickable(enabled = settings.lyricsTapSeek && result.sync != LyricsSync.PLAIN) {
                                    vm.player.seekTo(line.startMs)
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("lyric_line_$index"),
                        ) {
                            if (isActive && result.sync != LyricsSync.PLAIN) {
                                KaraokeLine(
                                    line = line,
                                    positionMs = position,
                                    fontFamily = lyricsFont,
                                    fontSize = fontSize,
                                    textAlign = textAlign,
                                )
                            } else {
                                Text(
                                    line.text,
                                    fontFamily = lyricsFont,
                                    fontSize = fontSize.sp, lineHeight = (fontSize * 1.32f).sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        if (inPause && index == activeIndex) {
                            Text(
                                stringResource(R.string.lyrics_pause),
                                color = Color.White.copy(alpha = 0.6f),
                                modifier = Modifier.padding(horizontal = 10.dp).testTag("lyrics_pause_dots"),
                            )
                        }
                    }
                }
                if (result.attribution.isNotBlank()) {
                    TextButton(
                        onClick = {
                            if (result.attributionUrl.isNotBlank()) {
                                val _ = runCatching { uriHandler.openUri(result.attributionUrl) }
                            }
                        },
                    ) {
                        Text(
                            stringResource(R.string.lyrics_source, result.attribution),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.55f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Karaoke fill: each word renders dim underneath and bright on top, the
 * bright layer clipped to the sung fraction of the word. Line-synced lines
 * get synthetic word timings proportional to word length.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KaraokeLine(
    line: com.app.euristic.lyrics.LyricLine,
    positionMs: Long,
    fontFamily: FontFamily,
    fontSize: Float,
    textAlign: TextAlign,
) {
    val words = remember(line) {
        if (line.words.size > 1) {
            line.words
        } else {
            val parts = line.text.split(" ").filter { it.isNotBlank() }
            val totalChars = parts.sumOf { it.length }.coerceAtLeast(1)
            val span = (line.endMs - line.startMs).coerceAtLeast(1)
            var cursor = line.startMs
            parts.map { part ->
                val dur = span * part.length / totalChars
                val word = com.app.euristic.lyrics.LyricWord(part, cursor, cursor + dur)
                cursor += dur
                word
            }
        }
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = when (textAlign) {
            TextAlign.Center -> Arrangement.Center
            TextAlign.End -> Arrangement.End
            else -> Arrangement.Start
        },
    ) {
        words.forEach { word ->
            val fraction = when {
                positionMs <= word.startMs -> 0f
                positionMs >= word.endMs -> 1f
                else -> (positionMs - word.startMs).toFloat() /
                    (word.endMs - word.startMs).coerceAtLeast(1)
            }
            Box {
                Text(
                    word.text,
                    fontFamily = fontFamily,
                    fontSize = fontSize.sp, lineHeight = (fontSize * 1.32f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.38f),
                )
                if (fraction > 0f) {
                    Text(
                        word.text,
                        fontFamily = fontFamily,
                        fontSize = fontSize.sp, lineHeight = (fontSize * 1.32f).sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.drawWithContent {
                            val w = size.width * fraction
                            clipRect(
                                left = 0f, top = 0f, right = w, bottom = size.height,
                            ) { this@drawWithContent.drawContent() }
                        },
                    )
                }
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
    backdrop: Backdrop? = null,
    onDismiss: () -> Unit,
    onOpenAmbient: () -> Unit = {},
    onSongMenu: (Song) -> Unit = {},
    initialEditMode: Boolean = false,
    initialClearConfirm: Boolean = false,
) {
    val state by vm.playerState.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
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
    val remainingMs = ((state.durationMs.takeIf { it > 0 } ?: state.current?.durationMs ?: 0L) -
        state.positionMs).coerceAtLeast(0)
    val offsets = remember(upcoming, remainingMs) {
        queueStartOffsetsMs(upcoming.map { it.durationMs }, remainingMs)
    }
    val timeFormat = remember(locale) { DateFormat.getTimeInstance(DateFormat.SHORT, locale) }
    val modeLabel = when {
        state.repeatMode == Player.REPEAT_MODE_ONE -> stringResource(R.string.queue_mode_repeat_one)
        state.repeatMode == Player.REPEAT_MODE_ALL -> stringResource(R.string.queue_mode_repeat)
        state.shuffle -> stringResource(R.string.queue_mode_shuffle)
        else -> stringResource(R.string.queue_source_yours)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        modifier = Modifier.testTag("queue_sheet"),
    ) {
        Box {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.headlineMedium)
                        Text(
                            stringResource(
                                R.string.queue_source_repeat,
                                stringResource(R.string.queue_source_yours), modeLabel,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("queue_subtitle"),
                        )
                    }
                    if (editMode) {
                        Box {
                            TextButton(onClick = { otherMenu = true }, modifier = Modifier.testTag("queue_edit_menu")) {
                                Text(stringResource(R.string.more_options))
                            }
                            DropdownMenu(expanded = otherMenu, onDismissRequest = { otherMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_select_all)) },
                                    onClick = { selected = queue.indices.toSet(); otherMenu = false },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_select_played)) },
                                    onClick = { selected = played.indices.toSet(); otherMenu = false },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_add_playlist)) },
                                    onClick = { otherMenu = false },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.queue_clear), color = MaterialTheme.colorScheme.error) },
                                    onClick = { otherMenu = false; showClearConfirm = true },
                                )
                            }
                        }
                        Button(
                            onClick = { editMode = false; selected = emptySet() },
                            modifier = Modifier.testTag("queue_done"),
                        ) { Text(stringResource(R.string.queue_done)) }
                    } else {
                        TextButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag("queue_clear"),
                        ) { Text(stringResource(R.string.queue_clear), color = MaterialTheme.colorScheme.error) }
                        TextButton(
                            onClick = { editMode = true },
                            modifier = Modifier.testTag("queue_edit"),
                        ) { Text(stringResource(R.string.queue_edit)) }
                        IconButton(onClick = onOpenAmbient, modifier = Modifier.testTag("queue_ambient")) {
                            Icon(Icons.Rounded.Equalizer, contentDescription = stringResource(R.string.queue_ambient))
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.testTag("queue_close")) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                        }
                    }
                }

                if (editMode && selected.isNotEmpty()) {
                    Text(
                        stringResource(R.string.queue_selected_count, selected.size),
                        style = MaterialTheme.typography.labelLarge,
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
                    ) { vm.player.toggleShuffle() }
                    QueueModeButton(
                        icon = if (state.repeatMode == Player.REPEAT_MODE_ONE)
                            Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        label = stringResource(R.string.repeat),
                        active = state.repeatMode != Player.REPEAT_MODE_OFF,
                        modifier = Modifier.weight(1f).testTag("queue_repeat"),
                    ) { vm.player.cycleRepeat() }
                }

                if (queue.isEmpty()) {
                    EmptyState(stringResource(R.string.queue_title), stringResource(R.string.queue_empty))
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(430.dp),
                        contentPadding = PaddingValues(bottom = if (editMode) 92.dp else 20.dp),
                    ) {
                        if (played.isNotEmpty()) {
                            item {
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedRectangle(14.dp))
                                        .clickable { playedExpanded = !playedExpanded }
                                        .padding(vertical = 10.dp)
                                        .testTag("queue_played_toggle"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        pluralStringResource(
                                            R.plurals.songs_count_plurals, played.size, played.size,
                                        ) + " · " + stringResource(R.string.queue_played, played.size),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        if (playedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = stringResource(R.string.queue_played, played.size),
                                    )
                                }
                            }
                            if (playedExpanded) {
                                itemsIndexed(played, key = { i, s -> "played-$i-${s.id}" }) { i, song ->
                                    QueueRow(
                                        vm = vm, song = song, index = i,
                                        isCurrent = false, isPlaying = false,
                                        editMode = editMode, selected = i in selected,
                                        isFavorite = favorites.any { it.id == song.id },
                                        subtitle = formatDuration(song.durationMs),
                                        onToggleSelect = {
                                            selected = if (i in selected) selected - i else selected + i
                                        },
                                        onClick = { vm.player.seekToQueueIndex(i) },
                                        onRemoved = { removed ->
                                            scope.launch {
                                                val result = snackbar.showSnackbar(removedLabel, undoLabel)
                                                if (result == SnackbarResult.ActionPerformed) {
                                                    vm.player.addToQueue(removed)
                                                }
                                            }
                                        },
                                        onMore = { onSongMenu(song) },
                                    )
                                }
                            }
                        }
                        state.current?.let { current ->
                            item {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedRectangle(20.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                        .testTag("queue_now"),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        EqBars(state.isPlaying)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            stringResource(R.string.queue_now),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    QueueRow(
                                        vm = vm, song = current, index = currentIndex,
                                        isCurrent = true, isPlaying = state.isPlaying,
                                        editMode = editMode, selected = currentIndex in selected,
                                        isFavorite = favorites.any { it.id == current.id },
                                        subtitle = formatDuration(current.durationMs),
                                        onToggleSelect = {
                                            selected = if (currentIndex in selected)
                                                selected - currentIndex else selected + currentIndex
                                        },
                                        onClick = {},
                                        onRemoved = {},
                                        onMore = { onSongMenu(current) },
                                        swipeEnabled = false,
                                    )
                                }
                            }
                        }
                        itemsIndexed(upcoming, key = { i, s -> "next-${currentIndex + 1 + i}-${s.id}" }) { i, song ->
                            val index = currentIndex + 1 + i
                            val startAt = timeFormat.format(Date(System.currentTimeMillis() + offsets[i]))
                            QueueRow(
                                vm = vm, song = song, index = index,
                                isCurrent = false, isPlaying = false,
                                editMode = editMode, selected = index in selected,
                                isFavorite = favorites.any { it.id == song.id },
                                subtitle = stringResource(R.string.queue_starts_at, startAt) +
                                    " · " + formatDuration(song.durationMs),
                                onToggleSelect = {
                                    selected = if (index in selected) selected - index else selected + index
                                },
                                onClick = { vm.player.seekToQueueIndex(index) },
                                onRemoved = { removed ->
                                    scope.launch {
                                        val result = snackbar.showSnackbar(removedLabel, undoLabel)
                                        if (result == SnackbarResult.ActionPerformed) {
                                            vm.player.addToQueue(removed)
                                        }
                                    }
                                },
                                onMore = { onSongMenu(song) },
                            )
                        }
                    }
                }
            }

            if (editMode) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .liquidGlass(backdrop, shape = RoundedCornerShape(26.dp), lensAmountDp = 12f)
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
                        modifier = Modifier.testTag("queue_bulk_after"),
                    ) { Text(stringResource(R.string.queue_after_this)) }
                    TextButton(
                        onClick = { vm.addSongsToQueueEnd(selectedSongs); selected = emptySet() },
                        enabled = selectedSongs.isNotEmpty(),
                        modifier = Modifier.testTag("queue_bulk_later"),
                    ) { Text(stringResource(R.string.queue_later)) }
                    TextButton(
                        onClick = {
                            vm.removeQueueIndices(selected.filter { it != currentIndex })
                            selected = emptySet()
                        },
                        enabled = selectedSongs.isNotEmpty(),
                        modifier = Modifier.testTag("queue_bulk_remove"),
                    ) {
                        Text(stringResource(R.string.queue_remove_selected),
                            color = MaterialTheme.colorScheme.error)
                    }
                    Box {
                        var bulkOther by remember { mutableStateOf(false) }
                        TextButton(
                            onClick = { bulkOther = true },
                            enabled = selectedSongs.isNotEmpty(),
                            modifier = Modifier.testTag("queue_bulk_other"),
                        ) { Text(stringResource(R.string.queue_other)) }
                        DropdownMenu(expanded = bulkOther, onDismissRequest = { bulkOther = false }) {
                            playlists.forEach { playlist ->
                                DropdownMenuItem(
                                    text = { Text(playlist.name) },
                                    onClick = {
                                        vm.addSongsToPlaylist(playlist.id, selectedSongs)
                                        selected = emptySet()
                                        bulkOther = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp))
        }
    }

    if (showClearConfirm) {
        ModalBottomSheet(
            onDismissRequest = { showClearConfirm = false },
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
            modifier = Modifier.testTag("queue_clear_confirm"),
        ) {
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
                    modifier = Modifier.fillMaxWidth().clip(RoundedRectangle(20.dp))
                        .clickable {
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
                    modifier = Modifier.fillMaxWidth().clip(RoundedRectangle(20.dp))
                        .clickable { showClearConfirm = false }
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

@Composable
private fun QueueModeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = Capsule(),
        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.clip(Capsule()).clickable { onClick() },
    ) {
        Row(
            Modifier.padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon, contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                label, style = MaterialTheme.typography.titleMedium,
                color = if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
    swipeEnabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    var dragOffsetY by remember(index, song.id) { mutableFloatStateOf(0f) }
    val rowContent: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth()
                .offset { IntOffset(0, dragOffsetY.roundToInt()) }
                .zIndex(if (dragOffsetY != 0f) 1f else 0f)
                .clip(RoundedRectangle(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .clickable { if (editMode) onToggleSelect() else onClick() }
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("queue_row_$index"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (editMode) {
                Icon(
                    if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = stringResource(R.string.queue_selected_count, if (selected) 1 else 0),
                    tint = if (selected) EmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp).testTag("queue_select_$index"),
                )
                Spacer(Modifier.width(10.dp))
            }
            Artwork(song, Modifier.size(48.dp), corner = 12)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title, style = MaterialTheme.typography.titleMedium,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song.artist + " · " + subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (isCurrent) EqBars(isPlaying)
            if (isFavorite) {
                Icon(Icons.Rounded.Favorite, contentDescription = stringResource(R.string.favorite),
                    tint = EmberRed, modifier = Modifier.size(18.dp))
            }
            if (editMode) {
                Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.queue_edit),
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
                                        // Playback child API: moveQueueItem(from, to).
                                        vm.player.moveQueueItem(index, index + steps)
                                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                    }
                                },
                                onDragCancel = { dragOffsetY = 0f },
                            )
                        },
                )
            } else {
                IconButton(onClick = onMore, modifier = Modifier.testTag("queue_more_$index")) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.more_options))
                }
            }
        }
    }
    if (!swipeEnabled || editMode) {
        rowContent()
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
        modifier = Modifier.testTag("queue_swipe_$index"),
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
                Icon(
                    if (direction == SwipeToDismissBoxValue.StartToEnd)
                        Icons.Rounded.Favorite else Icons.Rounded.Close,
                    contentDescription = stringResource(
                        if (direction == SwipeToDismissBoxValue.StartToEnd)
                            R.string.favorite else R.string.queue_remove_selected,
                    ),
                    tint = Color.White,
                )
            }
        },
    ) { rowContent() }
}
