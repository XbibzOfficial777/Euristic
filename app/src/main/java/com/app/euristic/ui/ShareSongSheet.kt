package com.app.euristic.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.share.LyricShareConfig
import com.app.euristic.share.ShareRender
import kotlinx.coroutines.launch

fun songLink(song: Song): String = when (song.source) {
    SongSource.YOUTUBE -> "https://music.youtube.com/watch?v=${song.id}"
    SongSource.LOCAL, SongSource.DOWNLOAD -> "euristic://song/${song.id}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSongSheet(vm: AppViewModel, song: Song, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val scope = rememberCoroutineScope()
    val artwork = rememberArtworkBitmap(song, settings.imageCacheLimitMb, maxDimensionPx = 1024)
    val seed = remember(artwork) { ArtworkColors.seedFromBitmap(artwork) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var posterOpen by remember { mutableStateOf(false) }
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))


    fun volumePercent(): Int? {
        if (!settings.shareVolume) return null
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    fun shareIntent(intent: Intent) {
        // FileProvider/share failures must surface, never crash or vanish.
        val started = runCatching {
            context.startActivity(Intent.createChooser(intent, song.title))
        }
        if (started.isFailure) vm.showMessageRes(R.string.error_generic)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("share_song_sheet"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.menu_share_song),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                song.title + " · " + song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (busy) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().testTag("share_progress"),
                )
            }
            PrimaryAction(
                text = stringResource(R.string.share),
                testTag = "share_card",
                enabled = !busy,
            ) {
                busy = true
                scope.launch {
                    val rendered = runCatching {
                        val line = lyrics?.lines?.firstOrNull { it.text.isNotBlank() }
                            ?.text.orEmpty()
                        val bitmap = ShareRender.renderSongCard(
                            song = song,
                            artwork = artwork,
                            lyricsLine = line,
                            volumePercent = volumePercent(),
                            seedColor = seed.toArgb(),
                        )
                        ShareRender.saveBitmap(
                            context, bitmap, "euristic_card_${song.id.hashCode()}.png",
                        )
                    }
                    busy = false
                    rendered.onSuccess { file ->
                        shareIntent(
                            ShareRender.shareFileIntent(
                                context, file, "image/png", songLink(song),
                            ),
                        )
                    }.onFailure { vm.showMessageRes(R.string.error_generic) }
                }
            }
            SecondaryAction(
                text = stringResource(R.string.lyrics_make_video),
                testTag = "share_video",
                enabled = !busy,
            ) {
                busy = true
                progress = 0f
                scope.launch {
                    val positionMs = vm.playerState.value.positionMs
                    val allLines = lyrics?.lines?.filter { it.text.isNotBlank() }.orEmpty()
                    val timed = allLines.any { it.endMs > it.startMs }
                    val clipStart = if (timed) {
                        allLines.lastOrNull { it.startMs <= positionMs }?.startMs
                            ?: allLines.firstOrNull()?.startMs ?: 0L
                    } else {
                        0L
                    }
                    val lines = when {
                        timed -> allLines.filter { it.endMs > clipStart }.take(8)
                        allLines.isNotEmpty() -> ShareRender.synthesizeTimings(
                            allLines.take(6).map { it.text }, 0L, 12_000L,
                        )
                        else -> ShareRender.synthesizeTimings(
                            listOf(song.title, song.artist), 0L, 12_000L,
                        )
                    }
                    val result = ShareRender.renderLyricVideo(
                        context, song, artwork, lines,
                        LyricShareConfig(
                            volume = settings.shareVolume,
                            clipStartMs = clipStart,
                            durationMs = 12_000L,
                            seedColor = seed.toArgb(),
                        ),
                    ) { value -> progress = value }
                    busy = false
                    result.onSuccess { file ->
                        shareIntent(
                            ShareRender.shareFileIntent(
                                context, file, "video/mp4", songLink(song),
                            ),
                        )
                    }.onFailure { failure ->
                        vm.showMessageRes(shareExportErrorRes(failure))
                    }
                }
            }
            ToggleRow(
                title = stringResource(R.string.share_include_audio),
                body = stringResource(R.string.share_volume),
                checked = settings.shareVolume,
                testTag = "share_volume",
            ) { checked -> vm.updateSettings { it.copy(shareVolume = checked) } }
            SecondaryAction(
                text = stringResource(R.string.share_open_in),
                testTag = "share_link",
            ) {
                shareIntent(ShareRender.shareTextIntent(songLink(song)))
            }
            SecondaryAction(
                text = songLink(song),
                testTag = "share_copy_link",
            ) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                    as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(song.title, songLink(song)))
                vm.showMessage(songLink(song))
            }
            SecondaryAction(
                text = stringResource(R.string.menu_poster),
                testTag = "share_poster",
            ) { posterOpen = true }
        }
    }
    // Poster editor slides over the sheet; sheet stays alive underneath.
    AnimatedDetailDialog(
        visible = posterOpen,
        onCloseRequest = { posterOpen = false },
    ) { close ->
        PosterEditorScreen(vm = vm, initialSongs = listOf(song), onBack = close)
    }
}
