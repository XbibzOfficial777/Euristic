package com.app.euristic.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.euristic.R
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.share.ShareRender
import kotlinx.coroutines.launch

@Composable
fun LyricsSelectionScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val playerState by vm.playerState.collectAsState()
    val scope = rememberCoroutineScope()
    val song = playerState.current
    val artwork = rememberArtworkBitmap(song, settings.imageCacheLimitMb)
    val seed = remember(artwork) { ArtworkColors.seedFromBitmap(artwork) }
    var selected by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var fontPickerOpen by remember { mutableStateOf(false) }
    var posterOpen by remember { mutableStateOf(false) }

    if (fontPickerOpen) {
        FontPickerScreen(vm = vm, onBack = { fontPickerOpen = false })
        return
    }
    if (posterOpen && song != null) {
        PosterEditorScreen(vm = vm, initialSongs = listOf(song), onBack = { posterOpen = false })
        return
    }

    val lines = lyrics?.lines?.filter { it.text.isNotBlank() }.orEmpty()
    val selectedLines = lines.filterIndexed { index, _ -> index in selected }.map { it.text }
    val lyricsFamily = remember(settings.lyricsFontId) {
        FontCatalog.fontFamily(context, settings.lyricsFontId)
    }

    FeatureScaffold(
        title = stringResource(R.string.lyrics),
        testTag = "lyrics_selection_screen",
        onBack = onBack,
    ) {
        Text(
            (song?.title ?: "Euristic") + " · " + selected.size,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.testTag("lyrics_selected_count"),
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
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    )
                    .clickable {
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
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelected) {
                        Text("✓", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryAction(
                text = stringResource(R.string.share),
                testTag = "lyrics_share_card",
                enabled = selectedLines.isNotEmpty() && song != null,
            ) {
                val current = song ?: return@PrimaryAction
                scope.launch {
                    val bitmap = ShareRender.renderLyricsPoster(
                        song = current,
                        lines = selectedLines,
                        artwork = artwork,
                        seedColor = seed.toArgb(),
                    )
                    val file = ShareRender.saveBitmap(
                        context, bitmap, "euristic_lyrics_${current.id.hashCode()}.png",
                    )
                    val _ = runCatching {
                        context.startActivity(
                            Intent.createChooser(
                                ShareRender.shareFileIntent(
                                    context, file, "image/png", songLink(current),
                                ),
                                current.title,
                            ),
                        )
                    }
                }
            }
            SecondaryAction(
                text = stringResource(R.string.menu_poster),
                testTag = "lyrics_poster",
                enabled = selectedLines.isNotEmpty() && song != null,
            ) { posterOpen = true }
            SecondaryAction(
                text = selectedLines.joinToString(" ").take(48).ifBlank { stringResource(R.string.lyrics) },
                testTag = "lyrics_copy",
                enabled = selectedLines.isNotEmpty(),
            ) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                    as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText(
                        song?.title ?: "Euristic",
                        selectedLines.joinToString("\n"),
                    ),
                )
                vm.showMessage(selectedLines.size.toString())
            }
        }
    }
}
