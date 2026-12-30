package com.app.euristic.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.data.formatDuration
import com.app.euristic.share.LyricShareConfig
import com.app.euristic.share.ShareRender
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch

fun songLink(song: Song): String = when (song.source) {
    SongSource.YOUTUBE -> "https://music.youtube.com/watch?v=${song.id}"
    SongSource.LOCAL, SongSource.DOWNLOAD -> "euristic://song/${song.id}"
}

/**
 * Share sheet (reference 2026-12-27): two preview cards side by side
 * ("Kirim kartu lagu" | "Buat video lagu"), a green glass
 * "Volume di kartu" toggle, then a "Tautan lagu" row with copy + send.
 * Previews are plain tinted surfaces over the already-loaded artwork --
 * no extra bitmap decode or backdrop blur, so the sheet opens cheap.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun ShareSongSheet(vm: AppViewModel, song: Song, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val artwork = rememberArtworkBitmap(song, settings.imageCacheLimitMb, maxDimensionPx = 1024)
    val seed = remember(artwork) { ArtworkColors.seedFromBitmap(artwork) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    // Read once when the sheet opens; the card preview shows the same
    // percentage the exported card will carry while the toggle is on.
    val currentVolumePercent = remember(song.id) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    fun volumePercent(): Int? = if (settings.shareVolume) currentVolumePercent else null

    fun shareIntent(intent: Intent) {
        // FileProvider/share failures must surface, never crash or vanish.
        val started = runCatching {
            context.startActivity(Intent.createChooser(intent, song.title))
        }
        if (started.isFailure) vm.showMessageRes(R.string.error_generic)
    }

    fun sendCard() {
        if (busy) return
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

    fun makeVideo() {
        if (busy) return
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

    ModalBottomSheet(
        containerColor = glassSheetContainerColor(),
        shape = GlassSheetShape,
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Deep scrim: page text must not stay readable above the
        // sheet while it slides (double-exposure).
        scrimColor = Color.Black.copy(alpha = 0.62f),
        modifier = Modifier.testTag("share_song_sheet"),
    ) {
        GlassWindowEffect(dimAmount = 0f)
        // Cap + scroll like PosterShareSheet: the square preview cards
        // make this sheet taller than short/landscape screens, which
        // pushed share_video off screen with no way to scroll to it
        // (KVM 52119674078). Capped at 92% of screen height, the cards
        // start on screen and the link row scrolls into reach.
        Column(
            Modifier.fillMaxWidth()
                // Separate dialog window: EuristicRoot's
                // testTagsAsResourceId does not reach in here, so
                // share_card/share_video never appeared as resource-id
                // in uiautomator dumps (KVM 52135140287).
                .semantics { testTagsAsResourceId = true }
                .heightIn(
                    max = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.92f).toDp() },
                )
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.menu_share_song),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    song.title + " · " + song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().testTag("share_progress"),
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SharePreviewCard(
                    song = song,
                    seed = seed,
                    label = stringResource(R.string.share_send_card),
                    testTag = "share_card",
                    video = false,
                    volumePercent = volumePercent(),
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { sendCard() }
                SharePreviewCard(
                    song = song,
                    seed = seed,
                    label = stringResource(R.string.share_make_video_song),
                    testTag = "share_video",
                    video = true,
                    volumePercent = null,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { makeVideo() }
            }
            // Green glass toggle (LiquidGlassSwitch track is GlassGreen).
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedRectangle(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.share_volume_on_card),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                LiquidGlassSwitch(
                    checked = settings.shareVolume,
                    onCheckedChange = { checked ->
                        vm.updateSettings { it.copy(shareVolume = checked) }
                    },
                    testTag = "share_volume",
                )
            }
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedRectangle(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.share_song_link),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        songLink(song),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText(song.title, songLink(song)),
                        )
                        vm.showMessageRes(R.string.share_link_copied)
                    },
                    modifier = Modifier.liquidStretch().testTag("share_copy_link"),
                ) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.copy),
                    )
                }
                IconButton(
                    onClick = { shareIntent(ShareRender.shareTextIntent(songLink(song))) },
                    modifier = Modifier.liquidStretch().testTag("share_link"),
                ) {
                    Icon(
                        CupertinoSendIcon,
                        contentDescription = stringResource(R.string.share_editor_send),
                    )
                }
            }
            Spacer(Modifier.size(6.dp))
        }
    }
}

@Composable
private fun SharePreviewCard(
    song: Song,
    seed: Color,
    label: String,
    testTag: String,
    video: Boolean,
    volumePercent: Int?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .alpha(if (enabled) 1f else 0.55f)
            .liquidStretch(enabled = enabled)
            .clip(RoundedRectangle(22.dp))
            .background(seed.copy(alpha = 0.20f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                RoundedRectangle(22.dp),
            )
            .glassTap(enabled = enabled, contentDescription = label) { onClick() }
            .testTag(testTag),
    ) {
        Column(Modifier.padding(12.dp)) {
            Box {
                Artwork(
                    song,
                    Modifier.fillMaxWidth().aspectRatio(1f),
                    corner = 16, requestPx = 512,
                )
                if (video) {
                    Box(
                        Modifier.align(Alignment.Center).size(46.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow, contentDescription = null,
                            tint = Color.White, modifier = Modifier.size(28.dp),
                        )
                    }
                } else if (volumePercent != null) {
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(8.dp)
                            .clip(RoundedRectangle(12.dp))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = Color.White, modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "$volumePercent%",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Spacer(Modifier.size(10.dp))
            Text(
                song.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.size(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (video && song.durationMs > 0) {
                    Text(
                        formatDuration(song.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (video) Icons.Rounded.PlayArrow else CupertinoSendIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
