package com.app.euristic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.InnerTube
import com.app.euristic.data.Song
import com.app.euristic.data.formatDuration
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Podcast show page: cover, title, author, served description, Putar,
 * and the episode list. Tapping an episode queues the whole show from
 * that episode (next = following episodes); the row menu carries
 * unduh/antre/putar-berikutnya through the shared song menu. Loading,
 * offline, no-episode, and load-failure states are explicit Indonesian
 * (localized) text with a retry, never a blank page.
 */
@Composable
fun PodcastScreen(
    vm: AppViewModel,
    browseId: String,
    initialTitle: String = "",
    initialArtworkUrl: String = "",
    fixture: Boolean = false,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
) {
    val state by vm.podcastState.collectAsStateWithLifecycle()
    LaunchedEffect(browseId, fixture) {
        if (fixture) vm.seedPodcastFixture() else vm.loadPodcast(browseId)
    }
    val detail = state.detail?.takeIf { it.browseId == browseId || fixture }
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val currentSongId by remember(vm) {
        vm.playerState.map { it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    Column(
        Modifier.fillMaxSize().statusBarsPadding().testTag("podcast_screen"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.liquidStretch().testTag("podcast_back")) {
                Icon(CupertinoBackIcon, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.search_filter_podcasts),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            detail != null -> PodcastContent(
                vm = vm,
                detail = detail,
                initialTitle = initialTitle,
                initialArtworkUrl = initialArtworkUrl,
                downloadedIds = downloads.map { it.id }.toSet(),
                currentSongId = currentSongId,
                onSongMenu = onSongMenu,
                bottomPadding = bottomPadding,
            )
            state.error != null -> Column(
                Modifier.fillMaxSize().padding(top = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyState(
                    initialTitle.ifBlank { stringResource(R.string.search_filter_podcasts) },
                    stringResource(
                        when (state.error) {
                            "offline" -> R.string.podcast_offline
                            "podcast_no_episodes" -> R.string.podcast_no_episodes
                            else -> R.string.podcast_load_failed
                        },
                    ),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { vm.loadPodcast(browseId, force = true) },
                    modifier = Modifier.liquidStretch().testTag("podcast_retry"),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
            else -> Column(
                Modifier.fillMaxSize().padding(top = 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(Modifier.testTag("podcast_loading"))
                Text(
                    stringResource(R.string.podcast_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PodcastContent(
    vm: AppViewModel,
    detail: InnerTube.PodcastDetail,
    initialTitle: String,
    initialArtworkUrl: String,
    downloadedIds: Set<String>,
    currentSongId: String?,
    onSongMenu: (Song) -> Unit,
    bottomPadding: PaddingValues,
) {
    val title = detail.title.ifBlank { initialTitle }
    val artworkUrl = detail.artworkUrl.ifBlank { initialArtworkUrl }
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("podcast_episodes"),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 8.dp,
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(
                        Song(
                            id = detail.browseId, title = title,
                            artist = detail.author, artworkUrl = artworkUrl,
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
                        )
                        if (detail.author.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                detail.author,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (detail.description.isNotBlank()) {
                    Text(
                        detail.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = { vm.play(detail.episodes, 0) },
                    modifier = Modifier.liquidStretch().testTag("podcast_play_all"),
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.podcast_play))
                }
                Spacer(Modifier.height(4.dp))
                SectionTitle(stringResource(R.string.podcast_episodes_section))
            }
        }
        itemsIndexed(detail.episodes, key = { _, episode -> episode.id }, contentType = { _, _ -> "episode_row" }) { index, episode ->
            EpisodeRow(
                episode = episode,
                isCurrent = currentSongId == episode.id,
                isDownloaded = episode.id in downloadedIds,
                onClick = { vm.play(detail.episodes, index) },
                onMore = { onSongMenu(episode) },
            )
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: Song,
    isCurrent: Boolean,
    isDownloaded: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        modifier = Modifier
            .liquidStretch()
            .fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .glassTap { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("podcast_episode_${episode.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Artwork(episode, Modifier.size(52.dp), requestPx = 192)
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.podcast_play),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                episode.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOf(
                episode.publishedText,
                if (episode.durationMs > 0) formatDuration(episode.durationMs) else "",
            ).filter { it.isNotBlank() }.joinToString(" • ")
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (episode.description.isNotBlank()) {
                Text(
                    episode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isDownloaded) {
            Icon(
                Icons.Rounded.DownloadDone,
                contentDescription = stringResource(R.string.downloaded),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        IconButton(
            onClick = onMore,
            modifier = Modifier.liquidStretch().testTag("podcast_episode_more_${episode.id}"),
        ) {
            Icon(
                CupertinoMoreIcon,
                contentDescription = stringResource(R.string.more_options),
            )
        }
    }
}
