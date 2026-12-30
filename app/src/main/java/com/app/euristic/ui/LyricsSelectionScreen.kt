package com.app.euristic.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.lyrics.LyricLine
import com.app.euristic.share.LyricShareConfig
import com.app.euristic.share.LyricShareStyle
import com.app.euristic.share.ShareAspect
import com.app.euristic.share.ShareAudioFetcher
import com.app.euristic.share.ShareBackdrop
import com.app.euristic.share.ShareExportError
import com.app.euristic.share.ShareExportException
import com.app.euristic.share.ShareRender
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Locale message for a share export failure; never a silent failure. */
internal fun shareExportErrorRes(failure: Throwable): Int =
    when ((failure as? ShareExportException)?.error) {
        ShareExportError.NO_LINES -> R.string.share_error_no_lines
        ShareExportError.AUDIO_UNAVAILABLE -> R.string.share_error_audio_unavailable
        ShareExportError.AUDIO_NETWORK -> R.string.share_error_audio_network
        ShareExportError.AUDIO_UNSUPPORTED -> R.string.share_error_audio_unsupported
        ShareExportError.MUXER_FAILED -> R.string.share_error_muxer
        ShareExportError.GALLERY_FAILED -> R.string.share_error_gallery
        ShareExportError.INVALID_OUTPUT -> R.string.share_error_invalid
        ShareExportError.IMAGE_FAILED -> R.string.share_error_image
        ShareExportError.ENCODER_FAILED, null -> R.string.share_error_encoder
    }

private enum class EditorTool { STYLE, SHAPE, TEXT, COLOR, LINES, CLIP }
private enum class EditorMode { IMAGE, VIDEO }

/**
 * Pick lyric lines, then send them as image / video / text through the
 * share editor (reference flow: selected lines become grey cards, a
 * floating "× N baris | Semua | Salin | Bagikan" pill, a glass Kirim lirik
 * sheet, then the editor with Batal | Kembalikan | Kirim).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSelectionScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    // Only the current song is read; whole-state collection
    // recomposed this editor on every 500ms position tick.
    val currentSong by remember(vm) {
        vm.playerState.map { it.current }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    // Local val so null checks smart-cast (delegated property cannot).
    val song = currentSong
    val artwork = rememberArtworkBitmap(song, settings.imageCacheLimitMb, maxDimensionPx = 1600)
    val seed = remember(artwork) { ArtworkColors.seedFromBitmap(artwork) }
    var selected by remember(song?.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var fontPickerOpen by remember { mutableStateOf(false) }
    var sendSheetOpen by remember { mutableStateOf(false) }
    var editorMode by remember { mutableStateOf<EditorMode?>(null) }

    val lines = lyrics?.lines?.filter { it.text.isNotBlank() }.orEmpty()
    val selectedLines = lines.filterIndexed { index, _ -> index in selected }
    val lyricsFamily = remember(settings.lyricsFontId) {
        FontCatalog.fontFamily(context, settings.lyricsFontId)
    }
    val mode = editorMode
    // Select -> font picker / share editor push-pop animated (verdict
    // 18:52); back closes the inner surface first.
    val shownSurface = when {
        fontPickerOpen -> "font"
        mode != null && song != null && selectedLines.isNotEmpty() -> "editor"
        else -> "select"
    }
    AnimatedDetailNav(
        targetState = shownSurface,
        depth = { if (it == "select") 0 else 1 },
        forward = shownSurface != "select",
        modifier = Modifier.fillMaxSize(),
        predictiveBackEnabled = shownSurface != "select",
        onPredictiveBack = {
            if (fontPickerOpen) fontPickerOpen = false else editorMode = null
        },
        label = "lyricsSelectionNav",
    ) { surface ->
    when (surface) {
        "font" -> FontPickerScreen(
            vm = vm, onBack = { fontPickerOpen = false },
            bottomPadding = bottomPadding, initialTarget = "lyrics",
        )
        "editor" -> if (mode != null && song != null && selectedLines.isNotEmpty()) {
            LyricShareEditor(
                vm = vm,
                song = song,
                lines = selectedLines,
                artwork = artwork,
                seedColor = seed.toArgb(),
                video = mode == EditorMode.VIDEO,
                onBack = { editorMode = null },
            )
        }
        else -> {

    Box(Modifier.fillMaxSize()) {
        FeatureScaffold(
            title = stringResource(R.string.lyrics),
            testTag = "lyrics_selection_screen",
            onBack = onBack,
            bottomPadding = bottomPadding,
        ) {
            Text(
                (song?.title ?: "Euristic") + " · " + selected.size,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.testTag("lyrics_selected_count"),
            )
            Text(
                stringResource(R.string.lyrics_select_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryAction(
                    text = stringResource(R.string.queue_select_all),
                    testTag = "lyrics_select_all",
                ) { selected = lines.indices.toSet() }
                SecondaryAction(
                    text = "Aa",
                    testTag = "lyrics_font_button",
                ) { fontPickerOpen = true }
            }
            if (lines.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.lyrics_none),
                    body = stringResource(R.string.lyrics_loading),
                )
            }
            lines.forEachIndexed { index, line ->
                val isSelected = index in selected
                Box(
                    Modifier.liquidStretch().fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (isSelected) {
                                Color(0xFF2A2D31)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        )
                        .glassTap {
                            selected = if (isSelected) selected - index else selected + index
                        }
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .testTag("lyrics_select_line_$index"),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            line.text,
                            fontFamily = lyricsFamily,
                            fontSize = 19.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSelected) {
                            Icon(
                                CupertinoCheckIcon, contentDescription = null,
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(84.dp))
        }

        if (selected.isNotEmpty()) {
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xE61C1E21))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("lyrics_selection_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(
                    onClick = { selected = emptySet() },
                    modifier = Modifier.liquidStretch().testTag("lyrics_clear_selection"),
                ) {
                    Icon(
                        CupertinoCloseIcon,
                        contentDescription = stringResource(R.string.share_editor_cancel),
                        tint = Color.White,
                    )
                }
                Text(
                    stringResource(R.string.lyrics_selected_lines, selected.size),
                    color = Color.White, fontWeight = FontWeight.SemiBold,
                )
                TextButton(
                    onClick = { selected = lines.indices.toSet() },
                    modifier = Modifier.liquidStretch().testTag("lyrics_pill_all"),
                ) { Text(stringResource(R.string.queue_select_all), color = Color.White) }
                TextButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText(
                                song?.title ?: "Euristic",
                                selectedLines.joinToString("\n") { it.text },
                            ),
                        )
                        vm.showMessage(selectedLines.size.toString())
                    },
                    modifier = Modifier.liquidStretch().testTag("lyrics_copy"),
                ) {
                    Icon(
                        Icons.Rounded.ContentCopy, contentDescription = null,
                        tint = Color.White, modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.copy), color = Color.White)
                }
                TextButton(
                    onClick = { sendSheetOpen = true },
                    modifier = Modifier.liquidStretch().testTag("lyrics_share_open"),
                ) {
                    Icon(
                        CupertinoShareIcon, contentDescription = null,
                        tint = Color(0xFF4DA3FF), modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.share),
                        color = Color(0xFF4DA3FF), fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    if (sendSheetOpen && song != null) {
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        ModalBottomSheet(
            containerColor = glassSheetContainerColor(),
            shape = GlassSheetShape,
            scrimColor = Color.Black.copy(alpha = 0.55f),
            onDismissRequest = { sendSheetOpen = false },
            sheetState = sheetState,
            modifier = Modifier.testTag("lyrics_send_sheet"),
        ) {
            GlassWindowEffect(dimAmount = 0f)
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.lyrics_send_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    selectedLines.joinToString(" · ") { it.text }.take(90),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
                PrimaryAction(
                    text = stringResource(R.string.lyrics_make_image),
                    testTag = "lyrics_make_image",
                ) {
                    sendSheetOpen = false
                    editorMode = EditorMode.IMAGE
                }
                SecondaryAction(
                    text = stringResource(R.string.lyrics_make_video),
                    testTag = "lyrics_make_video",
                ) {
                    sendSheetOpen = false
                    editorMode = EditorMode.VIDEO
                }
                SecondaryAction(
                    text = stringResource(R.string.lyrics_send_text),
                    testTag = "lyrics_send_text",
                ) {
                    sendSheetOpen = false
                    val text = selectedLines.joinToString("\n") { it.text } +
                        "\n— " + song.title + " · " + song.artist
                    val started = runCatching {
                        context.startActivity(
                            Intent.createChooser(ShareRender.shareTextIntent(text), song.title),
                        )
                    }
                    if (started.isFailure) vm.showMessageRes(R.string.error_generic)
                }
                SecondaryAction(
                    text = stringResource(R.string.share_editor_cancel),
                    testTag = "lyrics_send_cancel",
                ) { sendSheetOpen = false }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
        }
    }
    }
}

@Composable
private fun LyricShareEditor(
    vm: AppViewModel,
    song: Song,
    lines: List<LyricLine>,
    artwork: Bitmap?,
    seedColor: Int,
    video: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val timed = lines.any { it.endMs > it.startMs }
    val defaultConfig = remember(song.id, lines, seedColor) {
        val clipStart = if (timed) lines.first().startMs else 0L
        val span = if (timed) {
            (lines.last().endMs - clipStart).coerceIn(5_000L, LyricShareConfig.MAX_DURATION_MS)
        } else {
            12_000L
        }
        LyricShareConfig(
            clipStartMs = clipStart,
            durationMs = span,
            seedColor = seedColor,
        )
    }
    var config by remember(defaultConfig) { mutableStateOf(defaultConfig) }
    var tool by remember { mutableStateOf(EditorTool.STYLE) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var fetchingAudio by remember { mutableStateOf(false) }
    var stageProgress by remember { mutableFloatStateOf(0f) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var exported by remember { mutableStateOf<File?>(null) }
    var previewPlaying by remember { mutableStateOf(video) }
    var previewOffsetMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(previewPlaying, config.durationMs) {
        while (previewPlaying) {
            delay(100L)
            previewOffsetMs = (previewOffsetMs + 100L) % config.durationMs.coerceAtLeast(1L)
        }
    }

    val effectiveLines = remember(lines, config.clipStartMs, config.durationMs, timed) {
        if (timed) {
            lines
        } else {
            ShareRender.synthesizeTimings(
                lines.map { it.text }, config.clipStartMs, config.durationMs,
            )
        }
    }
    val previewPosition = if (video) config.clipStartMs + previewOffsetMs else null
    val preview = remember(config, effectiveLines, song, artwork, previewPosition) {
        renderPreview(song, effectiveLines, artwork, config, previewPosition)
    }

    fun shareExported(file: File) {
        val mime = if (video) "video/mp4" else "image/png"
        val started = runCatching {
            context.startActivity(
                Intent.createChooser(
                    ShareRender.shareFileIntent(context, file, mime, songLink(song)),
                    song.title,
                ),
            )
        }
        if (started.isFailure) {
            errorRes = R.string.error_generic
            vm.showMessageRes(R.string.error_generic)
        }
    }

    fun export() {
        if (busy) return
        busy = true
        progress = 0f
        stageProgress = 0f
        fetchingAudio = false
        errorRes = null
        scope.launch {
            val result: Result<File> = if (video) {
                // Suara lagu on: fetch the song audio automatically
                // (temporary cache / VISIONOS-first stream) instead of
                // demanding a manual download first.
                val audioResult = if (config.volume) {
                    fetchingAudio = true
                    try {
                        Result.success(
                            ShareAudioFetcher.fetch(
                                context, vm.innerTube, song,
                                clipStartMs = config.clipStartMs,
                                durationMs = config.durationMs,
                            ) { fraction ->
                                stageProgress = fraction
                                progress = fraction * 0.35f
                            },
                        )
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Result.failure(failure)
                    } finally {
                        fetchingAudio = false
                        stageProgress = 0f
                    }
                } else {
                    Result.success(null)
                }
                audioResult.fold(
                    onSuccess = { audioUri ->
                        ShareRender.renderLyricVideo(
                            context, song, artwork, effectiveLines, config,
                            audioUri = audioUri,
                        ) { value ->
                            stageProgress = value
                            progress = if (audioUri != null) {
                                0.35f + value * 0.65f
                            } else {
                                value
                            }
                        }
                    },
                    onFailure = { failure -> Result.failure(failure) },
                )
            } else {
                runCatching {
                    val bitmap = ShareRender.renderLyricCard(song, effectiveLines, artwork, config)
                    ShareRender.saveBitmap(
                        context, bitmap,
                        "euristic_lyrics_${System.currentTimeMillis()}.png",
                    )
                }
            }
            busy = false
            fetchingAudio = false
            result.onSuccess { file ->
                exported = file
                shareExported(file)
            }.onFailure { failure ->
                // Clear, localized reason in the editor itself — never silent.
                errorRes = shareExportErrorRes(failure)
                vm.showMessageRes(shareExportErrorRes(failure))
            }
        }
    }

    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("lyric_share_editor"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack, modifier = Modifier.liquidStretch().testTag("share_editor_cancel")) {
                Text(stringResource(R.string.share_editor_cancel))
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    config = defaultConfig
                    previewOffsetMs = 0L
                    errorRes = null
                },
                modifier = Modifier.liquidStretch().testTag("share_editor_reset"),
            ) {
                Text(
                    stringResource(R.string.share_editor_reset),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { export() },
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (video) Color(0xFF3A3D42) else Color.White,
                    contentColor = Color.White,
                ),
                modifier = Modifier.liquidStretch(enabled = !busy).testTag("share_editor_send"),
            ) {
                Text(
                    stringResource(
                        if (video) R.string.lyrics_make_video else R.string.share_editor_send,
                    ),
                    color = if (video) Color.White else Color.Black,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Box(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = preview.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .testTag("share_editor_preview"),
            )
            if (video) {
                IconButton(
                    onClick = { previewPlaying = !previewPlaying },
                    modifier = Modifier.liquidStretch().align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000))
                        .testTag("share_editor_preview_toggle"),
                ) {
                    Icon(
                        if (previewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (previewPlaying) {
                                R.string.share_preview_pause
                            } else {
                                R.string.share_preview_play
                            },
                        ),
                        tint = Color.White,
                    )
                }
            }
        }

        if (busy) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().testTag("share_editor_progress"),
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
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("share_editor_stage"),
                )
            }
        }
        errorRes?.let { res ->
            Text(
                stringResource(res),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .testTag("share_editor_error"),
            )
            if (!busy) {
                Box(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                ) {
                    SecondaryAction(
                        text = stringResource(R.string.retry),
                        testTag = "share_editor_retry",
                        enabled = !busy,
                    ) { export() }
                }
            }
        }
        exported?.let { file ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryAction(
                    text = stringResource(R.string.share_save_gallery),
                    testTag = "share_editor_save_gallery",
                ) {
                    scope.launch {
                        ShareRender.saveToGallery(context, file, video)
                            .onSuccess { vm.showMessageRes(R.string.share_saved_gallery) }
                            .onFailure { failure ->
                                errorRes = shareExportErrorRes(failure)
                                vm.showMessageRes(shareExportErrorRes(failure))
                            }
                    }
                }
            }
        }

        Column(
            Modifier.fillMaxWidth()
                .height(196.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("share_editor_panel"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tool) {
                EditorTool.STYLE -> StylePanel(song, effectiveLines, artwork, config) {
                    config = config.copy(style = it)
                }
                EditorTool.SHAPE -> ShapePanel(config) { config = it }
                EditorTool.TEXT -> TextPanel(config) { config = it }
                EditorTool.COLOR -> ColorPanel(config) { config = it }
                EditorTool.LINES -> LinesPanel(effectiveLines, config) { config = it }
                EditorTool.CLIP -> ClipPanel(song, config) { config = it }
            }
        }

        Row(
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("share_editor_toolbar"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolChip(R.string.share_tool_style, tool == EditorTool.STYLE, "share_tool_style") {
                tool = EditorTool.STYLE
            }
            ToolChip(R.string.share_tool_shape, tool == EditorTool.SHAPE, "share_tool_shape") {
                tool = EditorTool.SHAPE
            }
            ToolChip(R.string.share_tool_text, tool == EditorTool.TEXT, "share_tool_text") {
                tool = EditorTool.TEXT
            }
            ToolChip(R.string.share_tool_color, tool == EditorTool.COLOR, "share_tool_color") {
                tool = EditorTool.COLOR
            }
            ToolChip(R.string.share_tool_lines, tool == EditorTool.LINES, "share_tool_lines") {
                tool = EditorTool.LINES
            }
            if (video) {
                ToolChip(R.string.share_tool_clip, tool == EditorTool.CLIP, "share_tool_clip") {
                    tool = EditorTool.CLIP
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 6.dp),
                ) {
                    Text(stringResource(R.string.share_volume), fontWeight = FontWeight.SemiBold)
                    LiquidGlassSwitch(
                        checked = config.volume,
                        onCheckedChange = { config = config.copy(volume = it) },
                        testTag = "share_editor_volume",
                    )
                }
            }
        }
    }
}

private fun renderPreview(
    song: Song,
    lines: List<LyricLine>,
    artwork: Bitmap?,
    config: LyricShareConfig,
    positionMs: Long?,
): Bitmap {
    val width = 540
    val height = (width.toFloat() * config.aspect.imageHeight / config.aspect.imageWidth)
        .toInt().coerceAtLeast(1)
    val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
    ShareRender.drawLyricCard(
        Canvas(bitmap), width, height, song, artwork, lines, config,
        positionMs = positionMs, opaque = false,
    )
    return bitmap
}

@Composable
private fun ToolChip(labelRes: Int, selected: Boolean, testTag: String, onClick: () -> Unit) {
    Box(
        Modifier.liquidStretch().clip(RoundedCornerShape(20.dp))
            .background(
                if (selected) Color.White else MaterialTheme.colorScheme.surfaceContainer,
            )
            .glassTap(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Text(
            stringResource(labelRes),
            color = if (selected) Color.Black else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, testTag: String, onClick: () -> Unit) {
    Box(
        Modifier.liquidStretch().clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) Color.White else MaterialTheme.colorScheme.surfaceContainer,
            )
            .glassTap(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
            .testTag(testTag),
    ) {
        Text(
            label,
            color = if (selected) Color.Black else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StylePanel(
    song: Song,
    lines: List<LyricLine>,
    artwork: Bitmap?,
    config: LyricShareConfig,
    onStyle: (LyricShareStyle) -> Unit,
) {
    val styles = listOf(
        LyricShareStyle.HIGHLIGHT to R.string.share_style_highlight,
        LyricShareStyle.QUOTE to R.string.share_style_quote,
        LyricShareStyle.TAPE to R.string.share_style_tape,
        LyricShareStyle.PLAYER to R.string.share_style_player,
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        styles.forEach { (style, labelRes) ->
            val thumb = remember(style, config, lines, song, artwork) {
                renderPreview(song, lines, artwork, config.copy(style = style), null)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.liquidStretch().glassTap { onStyle(style) }
                    .testTag("share_style_${style.name.lowercase()}"),
            ) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = stringResource(labelRes),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(72.dp)
                        .aspectRatio(
                            config.aspect.imageWidth.toFloat() / config.aspect.imageHeight,
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            width = if (config.style == style) 2.dp else 0.dp,
                            color = Color.White,
                            shape = RoundedCornerShape(12.dp),
                        ),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = config.style == style, onClick = { onStyle(style) }, modifier = Modifier.liquidStretch())
                    Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ShapePanel(config: LyricShareConfig, onChange: (LyricShareConfig) -> Unit) {
    val aspects = listOf(
        ShareAspect.STATUS_9_16 to (R.string.share_aspect_status to "9:16"),
        ShareAspect.POST_4_5 to (R.string.share_aspect_post to "4:5"),
        ShareAspect.SQUARE_1_1 to (R.string.share_aspect_square to "1:1"),
        ShareAspect.WIDE_16_9 to (R.string.share_aspect_wide to "16:9"),
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        aspects.forEach { (aspect, label) ->
            ChoiceChip(
                label = stringResource(label.first) + " " + label.second,
                selected = config.aspect == aspect,
                testTag = "share_aspect_${aspect.name.lowercase()}",
            ) { onChange(config.copy(aspect = aspect)) }
        }
    }
    val backdrops = listOf(
        ShareBackdrop.MIST to R.string.share_backdrop_mist,
        ShareBackdrop.COVER to R.string.share_backdrop_cover,
        ShareBackdrop.CLEAR to R.string.share_backdrop_clear,
        ShareBackdrop.COLOR to R.string.share_backdrop_color,
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        backdrops.forEach { (backdrop, labelRes) ->
            ChoiceChip(
                label = stringResource(labelRes),
                selected = config.backdrop == backdrop,
                testTag = "share_backdrop_${backdrop.name.lowercase()}",
            ) { onChange(config.copy(backdrop = backdrop)) }
        }
    }
}

@Composable
private fun TextPanel(config: LyricShareConfig, onChange: (LyricShareConfig) -> Unit) {
    Text(stringResource(R.string.share_text_size), fontWeight = FontWeight.SemiBold)
    EuristicSlider(
        value = config.textScale,
        onValueChange = { onChange(config.copy(textScale = it)) },
        valueRange = 0.8f..1.4f,
        modifier = Modifier.testTag("share_text_size"),
    )
    ToggleRow(
        title = stringResource(R.string.share_align_center),
        checked = config.alignCenter,
        testTag = "share_align_center",
    ) { checked -> onChange(config.copy(alignCenter = checked)) }
}

@Composable
private fun ColorPanel(config: LyricShareConfig, onChange: (LyricShareConfig) -> Unit) {
    val seeds = listOf(
        Color(0xFFFF2D00), Color(0xFFFF6D00), Color(0xFF7C4DFF), Color(0xFF2962FF),
        Color(0xFF00BFA5), Color(0xFF263238), Color(0xFF4E342E), Color(0xFF880E4F),
    )
    Text(stringResource(R.string.share_backdrop_color), fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        seeds.forEach { color ->
            Box(
                Modifier.liquidStretch().size(38.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (config.seedColor == color.toArgb()) 3.dp else 0.dp,
                        color = Color.White, shape = CircleShape,
                    )
                    .glassTap { onChange(config.copy(seedColor = color.toArgb())) }
                    .testTag("share_seed_${color.toArgb()}"),
            )
        }
    }
    Text(stringResource(R.string.share_tool_text), fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(Color.White, Color.Black, Color(0xFFFFD54F)).forEach { color ->
            Box(
                Modifier.liquidStretch().size(38.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (config.textColor == color.toArgb()) 3.dp else 1.dp,
                        color = Color.Gray, shape = CircleShape,
                    )
                    .glassTap { onChange(config.copy(textColor = color.toArgb())) }
                    .testTag("share_text_color_${color.toArgb()}"),
            )
        }
    }
}

@Composable
private fun LinesPanel(
    lines: List<LyricLine>,
    config: LyricShareConfig,
    onChange: (LyricShareConfig) -> Unit,
) {
    Text(stringResource(R.string.share_highlight_line), fontWeight = FontWeight.SemiBold)
    lines.forEachIndexed { index, line ->
        Row(
            Modifier.liquidStretch().fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (config.highlightIndex == index) {
                        MaterialTheme.colorScheme.surfaceContainer
                    } else {
                        Color.Transparent
                    },
                )
                .glassTap { onChange(config.copy(highlightIndex = index)) }
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("share_highlight_line_$index"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = config.highlightIndex == index,
                onClick = { onChange(config.copy(highlightIndex = index)) }, modifier = Modifier.liquidStretch()
            )
            Text(line.text, maxLines = 1, modifier = Modifier.weight(1f))
            if (config.highlightIndex == index) {
                Icon(CupertinoCheckIcon, contentDescription = null)
            }
        }
    }
    ToggleRow(
        title = stringResource(R.string.share_fill_words),
        checked = config.fillWords,
        testTag = "share_fill_words",
    ) { checked -> onChange(config.copy(fillWords = checked)) }
}

@Composable
private fun ClipPanel(
    song: Song,
    config: LyricShareConfig,
    onChange: (LyricShareConfig) -> Unit,
) {
    val maxStartSec = ((song.durationMs - config.durationMs) / 1000L)
        .coerceIn(0L, 900L).toFloat()
    Text(
        stringResource(R.string.share_clip_start) + " · " +
            stringResource(R.string.share_seconds, (config.clipStartMs / 1000L).toInt()),
        fontWeight = FontWeight.SemiBold,
    )
    EuristicSlider(
        value = (config.clipStartMs / 1000L).toFloat().coerceAtMost(maxStartSec),
        onValueChange = { onChange(config.copy(clipStartMs = (it * 1000L).toLong())) },
        valueRange = 0f..maxStartSec.coerceAtLeast(1f),
        modifier = Modifier.testTag("share_clip_start"),
    )
    Text(
        stringResource(R.string.share_clip_duration) + " · " +
            stringResource(R.string.share_seconds, (config.durationMs / 1000L).toInt()),
        fontWeight = FontWeight.SemiBold,
    )
    EuristicSlider(
        value = (config.durationMs / 1000L).toFloat(),
        onValueChange = { onChange(config.copy(durationMs = (it * 1000L).toLong())) },
        valueRange = 3f..maxOf(30f, (song.durationMs / 1000L).toFloat()),
        modifier = Modifier.testTag("share_clip_duration"),
    )
    ToggleRow(
        title = stringResource(R.string.share_include_audio),
        checked = config.volume,
        testTag = "share_clip_volume",
    ) { checked -> onChange(config.copy(volume = checked)) }
}
