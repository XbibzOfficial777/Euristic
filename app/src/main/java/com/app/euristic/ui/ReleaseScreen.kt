package com.app.euristic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.releases.ReleaseCandidate
import com.app.euristic.releases.ReleaseType
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Album/single page opened from a new-release notification (or its
 * Play action, which passes [autoplay]): cover, title, artist, served
 * type/year, Putar/Acak, and the track list. The header renders from
 * the candidate the notification already carried while the songs load
 * from the album browse; loading/offline/empty/error are explicit
 * localized states with retry, never a blank page.
 */
@Composable
fun ReleaseScreen(
    vm: AppViewModel,
    candidate: ReleaseCandidate,
    autoplay: Boolean = false,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
) {
    val state by vm.releaseState.collectAsStateWithLifecycle()
    LaunchedEffect(candidate.id) { vm.loadRelease(candidate) }
    val shown = state.takeIf { it.releaseId == candidate.id }
    val songs = shown?.songs.orEmpty()

    // Notification Play action: start once the tracks arrive, exactly
    // once per release even across recompositions/rotation.
    var autoplayDone by rememberSaveable(candidate.id) { mutableStateOf(false) }
    LaunchedEffect(autoplay, songs) {
        if (autoplay && !autoplayDone && songs.isNotEmpty()) {
            autoplayDone = true
            vm.play(songs, 0)
        }
    }

    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val currentSongId by remember(vm) {
        vm.playerState.map { it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    val title = shown?.title?.ifBlank { candidate.title } ?: candidate.title
    val artist = shown?.artist?.ifBlank { candidate.artistName } ?: candidate.artistName
    val artworkUrl = shown?.artworkUrl?.ifBlank { candidate.artworkUrl }
        ?: candidate.artworkUrl
    val year = shown?.year?.ifBlank { candidate.year } ?: candidate.year
    val type = shown?.type ?: candidate.type

    Column(
        Modifier.fillMaxSize().statusBarsPadding().testTag("release_screen"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.liquidStretch().testTag("release_back"),
            ) {
                Icon(CupertinoBackIcon, contentDescription = stringResource(R.string.back))
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("release_tracks"),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = bottomPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "release_header") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(
                            Song(
                                id = candidate.id, title = title,
                                artist = artist, artworkUrl = artworkUrl,
                            ),
                            Modifier.size(112.dp),
                            corner = 20,
                            requestPx = 384,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("release_title"),
                            )
                            if (artist.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("release_artist"),
                                )
                            }
                            val meta = listOfNotNull(
                                when (type) {
                                    ReleaseType.SINGLE ->
                                        stringResource(R.string.release_type_single)
                                    ReleaseType.ALBUM ->
                                        stringResource(R.string.release_type_album)
                                    ReleaseType.EP ->
                                        stringResource(R.string.release_type_ep)
                                    ReleaseType.UNKNOWN -> null
                                },
                                year.takeIf { it.isNotBlank() },
                                if (songs.isNotEmpty()) {
                                    pluralStringResource(
                                        R.plurals.songs_count_plurals,
                                        songs.size, songs.size,
                                    )
                                } else {
                                    null
                                },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("release_meta"),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { vm.play(songs, 0) },
                            enabled = songs.isNotEmpty(),
                            modifier = Modifier.liquidStretch().testTag("release_play"),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.play))
                        }
                        Button(
                            onClick = {
                                if (songs.isNotEmpty()) {
                                    vm.play(songs.shuffled(), 0)
                                    if (!vm.playerState.value.shuffle) {
                                        vm.player.toggleShuffle()
                                    }
                                }
                            },
                            enabled = songs.isNotEmpty(),
                            modifier = Modifier.liquidStretch().testTag("release_shuffle"),
                        ) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.shuffle))
                        }
                    }
                }
            }
            when {
                shown?.loading == true -> item(key = "release_loading") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(Modifier.testTag("release_loading"))
                        Text(
                            stringResource(R.string.release_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                shown?.error != null -> item(key = "release_error") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EmptyState(
                            title,
                            stringResource(
                                if (shown.error == "empty") {
                                    R.string.release_empty
                                } else {
                                    R.string.release_error
                                },
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { vm.loadRelease(candidate, force = true) },
                            modifier = Modifier.liquidStretch().testTag("release_retry"),
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
                else -> itemsIndexed(
                    songs,
                    key = { _, song -> "release-${song.id}" },
                    contentType = { _, _ -> "song_row" },
                ) { index, song ->
                    SongRow(
                        song = song,
                        isCurrent = currentSongId == song.id,
                        isFavorite = favorites.any { it.id == song.id },
                        isDownloaded = downloads.any { it.id == song.id },
                        onClick = { vm.play(songs, index) },
                        onMore = { onSongMenu(song) },
                    )
                }
            }
        }
    }
}
