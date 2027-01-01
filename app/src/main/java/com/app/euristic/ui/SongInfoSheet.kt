package com.app.euristic.ui


import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.data.formatBytes
import com.app.euristic.data.formatDuration
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Local metadata overlay: edits never touch the source song. */
object LocalMetadata {
    fun key(songId: String, field: String): String = "meta_${songId.hashCode()}_$field"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongInfoSheet(vm: AppViewModel, song: Song, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))

    val entry = history.firstOrNull { it.song.id == song.id }
    val isFavorite = favorites.any { it.id == song.id }
    val inLibrary = isFavorite || entry != null ||
        playlists.any { playlist -> playlist.songs.any { it.id == song.id } }
    val downloadFile = remember(song.id) { vm.downloads.fileFor(song) }
    val isDownloaded = downloads.any { it.id == song.id } || downloadFile.exists()
    val dateFormat = remember(settings.languageTag) {
        // Same resolution as the UI language: blank = Indonesian
        // default, "system" = device language, manual tag wins.
        val locale = when (
            com.app.euristic.util.AppLocale.effectiveTag(settings.languageTag)
        ) {
            "id" -> Locale.Builder().setLanguage("id").setRegion("ID").build()
            "zh-CN" -> Locale.SIMPLIFIED_CHINESE
            else -> Locale.ENGLISH
        }
        DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
    }

    val stats = remember(song.id, history, favorites) { vm.library.songStats(song.id) }
    var localTitle by remember(song.id) {
        mutableStateOf(stats?.overrideTitle?.takeIf { it.isNotBlank() } ?: song.title)
    }
    var localArtist by remember(song.id) {
        mutableStateOf(stats?.overrideArtist?.takeIf { it.isNotBlank() } ?: song.artist)
    }
    var localAlbum by remember(song.id) {
        mutableStateOf(stats?.overrideAlbum?.takeIf { it.isNotBlank() } ?: song.album)
    }
    var editing by remember { mutableStateOf(false) }
    var audioInfo by remember(song.id) { mutableStateOf("") }
    var opusProbeValid by remember(song.id) { mutableStateOf(false) }
    var opusChannels by remember(song.id) { androidx.compose.runtime.mutableIntStateOf(0) }
    var description by remember(song.id) { mutableStateOf(song.description.ifBlank { stats?.description.orEmpty() }) }
    var views by remember(song.id) { mutableStateOf(if (song.views > 0) song.views.toString() else "") }

    LaunchedEffect(song.id) {
        // Shared local probing (retriever + extractor + Concentus .opus
        // probe, audit #8) instead of a second retriever copy here.
        val localUri = when {
            downloadFile.exists() -> Uri.fromFile(downloadFile).toString()
            song.localUri.isNotBlank() -> song.localUri
            else -> ""
        }
        if (localUri.isNotBlank()) {
            val info = com.app.euristic.data.LocalLibrary.audioInfo(
                context, song.copy(localUri = localUri),
            )
            audioInfo = listOfNotNull(
                info.codec.takeIf { it.isNotBlank() }?.uppercase(),
                info.bitrateBps.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
                info.sampleRateHz.takeIf { it > 0 }?.let { "$it Hz" },
            ).joinToString(" · ")
            opusProbeValid = info.opusProbeValid
            opusChannels = info.opusChannels
        }
    }

    ModalBottomSheet(
        containerColor = tonalSheetContainerColor(),
        shape = TonalSheetShape,
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Deep scrim: page text must not stay readable above the
        // sheet while it slides (double-exposure).
        scrimColor = Color.Black.copy(alpha = 0.62f),
        modifier = Modifier.testTag("song_info_sheet"),
    ) {
        TonalWindowEffect(dimAmount = 0f)
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Artwork(song = song, modifier = Modifier.size(96.dp), corner = 18)
                Column(Modifier.weight(1f)) {
                    Text(
                        localTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.testTag("info_title"),
                    )
                    Text(localArtist, style = MaterialTheme.typography.bodyLarge)
                    if (localAlbum.isNotBlank()) {
                        Text(
                            localAlbum,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        formatDuration(song.durationMs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionCard {
                Text(
                    stringResource(R.string.info_stats),
                    style = MaterialTheme.typography.titleMedium,
                )
                InfoRow(
                    stringResource(R.string.info_plays),
                    (stats?.playCount ?: entry?.playCount ?: 0).toString(),
                    "info_play_count",
                )
                InfoRow(
                    stringResource(R.string.library_history),
                    (stats?.lastPlayedAt?.takeIf { it > 0 } ?: entry?.playedAt)?.let { dateFormat.format(Date(it)) } ?: "—",
                    "info_last_played",
                )
                InfoRow(
                    stringResource(R.string.favorite),
                    stats?.likedAt?.takeIf { it > 0 }?.let { dateFormat.format(Date(it)) } ?: if (isFavorite) "✓" else "—",
                    "info_liked",
                )
                InfoRow(
                    stringResource(R.string.tab_library),
                    stats?.addedToLibraryAt?.takeIf { it > 0 }?.let { dateFormat.format(Date(it)) } ?: if (inLibrary) "✓" else "—",
                    "info_in_library",
                )
            }

            SectionCard {
                Text(
                    stringResource(R.string.info_sound),
                    style = MaterialTheme.typography.titleMedium,
                )
                InfoRow(
                    stringResource(R.string.settings_audio_quality),
                    when {
                        song.source == SongSource.LOCAL -> stringResource(R.string.np_quality_local)
                        isDownloaded -> stringResource(R.string.downloaded)
                        else -> stringResource(audioQualityLabelRes(settings.audioQuality)) +
                            " · ${settings.audioQuality.targetKbps} kbps"
                    },
                    "info_quality",
                )
                if (audioInfo.isNotBlank()) {
                    InfoRow(stringResource(R.string.info_sound), audioInfo, "info_audio")
                }
                if (opusProbeValid) {
                    InfoRow(
                        stringResource(R.string.info_opus_probe),
                        pluralStringResource(R.plurals.info_opus_probe_valid, opusChannels, opusChannels),
                        "info_opus_probe",
                    )
                }
                InfoRow(
                    stringResource(R.string.info_source),
                    song.source.name,
                    "info_source",
                )
                if (!song.isrc.isNullOrBlank()) {
                    InfoRow("ISRC", song.isrc, "info_isrc")
                }
            }

            SectionCard {
                Text(
                    stringResource(R.string.info_download),
                    style = MaterialTheme.typography.titleMedium,
                )
                InfoRow(
                    stringResource(R.string.info_download),
                    if (isDownloaded) stringResource(R.string.downloaded)
                    else stringResource(R.string.account_not_connected),
                    "info_download_status",
                )
                if (downloadFile.exists()) {
                    InfoRow(
                        stringResource(R.string.cache_total),
                        formatBytes(downloadFile.length()),
                        "info_download_size",
                    )
                }
            }

            if (song.source == SongSource.YOUTUBE) {
                SectionCard {
                    Text("YouTube Music", style = MaterialTheme.typography.titleMedium)
                    if (views.isNotBlank()) {
                        InfoRow(stringResource(R.string.info_views), views, "info_views")
                    }
                    if (description.isNotBlank()) {
                        Text(
                            stringResource(R.string.info_description),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        BodyText(description)
                    }
                    SecondaryAction(
                        text = songLink(song),
                        testTag = "info_copy_link",
                    ) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText(song.title, songLink(song)),
                        )
                        vm.showMessage(songLink(song))
                    }
                }
            }

            SectionCard {
                Text(
                    stringResource(R.string.info_edit_metadata),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (!editing) {
                    SecondaryAction(
                        text = stringResource(R.string.info_edit_metadata),
                        testTag = "info_edit",
                    ) { editing = true }
                } else {
                    OutlinedTextField(
                        value = localTitle,
                        onValueChange = { localTitle = it },
                        label = { Text(stringResource(R.string.sort_title)) },
                        modifier = Modifier.fillMaxWidth().testTag("info_edit_title"),
                    )
                    OutlinedTextField(
                        value = localArtist,
                        onValueChange = { localArtist = it },
                        label = { Text(stringResource(R.string.info_artist)) },
                        modifier = Modifier.fillMaxWidth().testTag("info_edit_artist"),
                    )
                    OutlinedTextField(
                        value = localAlbum,
                        onValueChange = { localAlbum = it },
                        label = { Text(stringResource(R.string.info_album)) },
                        modifier = Modifier.fillMaxWidth().testTag("info_edit_album"),
                    )
                    PrimaryAction(
                        text = stringResource(R.string.confirm),
                        testTag = "info_save_metadata",
                    ) {
                        vm.library.updateLocalMetadata(
                            songId = song.id,
                            title = localTitle,
                            artist = localArtist,
                            album = localAlbum,
                        )
                        editing = false
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, testTag: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(testTag),
        )
    }
}
