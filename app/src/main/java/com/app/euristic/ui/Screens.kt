package com.app.euristic.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import com.app.euristic.R
import compose.icons.SimpleIcons
import compose.icons.simpleicons.Applemusic
import compose.icons.simpleicons.Spotify
import compose.icons.simpleicons.Youtubemusic
import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.ImportSource
import com.app.euristic.data.Playlist
import com.app.euristic.data.Song
import com.app.euristic.data.SyncStatus
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.woowla.compose.icon.collections.ionicons.Ionicons
import com.woowla.compose.icon.collections.ionicons.ionicons.Outline
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.Albums
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.Download
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.Flame
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.Heart
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.MusicalNotes
import com.woowla.compose.icon.collections.ionicons.ionicons.outline.Time

@Composable
internal fun HomeScreen(
    vm: AppViewModel,
    onOpenPlaylist: (Playlist) -> Unit,
    onSongMenu: (Song) -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    fixtureStreakSheet: Boolean = false,
    // Debug fixture only (flame-<days> / flame-padam / flame-risk):
    // overrides the displayed streak so each flame level/state is
    // screenshot-able. Null in normal use; never writes real data.
    fixtureStreak: StreakStats? = null,
    // Debug fixture only (home-rich): fully populated Beranda offline.
    fixtureHomeRich: Boolean = false,
    onOpenBrowseEntry: ((com.app.euristic.data.BrowseEntry) -> Unit)? = null,
    onPlaylistMenu: ((Playlist) -> Unit)? = null,
    onCardMenu: (HomeCardMenu) -> Unit = {},
menuBridge: HomeMenuBridge? = null,
) {
    // Rich Beranda lives in HomeFeed.kt (staged real-data sections).
    RichHomeScreen(
        vm = vm,
        onOpenPlaylist = onOpenPlaylist,
        onSongMenu = onSongMenu,
        bottomPadding = bottomPadding,
        fixtureStreakSheet = fixtureStreakSheet,
        fixtureStreak = fixtureStreak,
        fixtureHomeRich = fixtureHomeRich,
        onOpenBrowseEntry = onOpenBrowseEntry,
        onPlaylistMenu = onPlaylistMenu,
        onCardMenu = onCardMenu,
        menuBridge = menuBridge,
    )
}


/** Beranda playlist card: tap opens detail, long-press opens its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomePlaylistCard(
    playlist: Playlist,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier.width(172.dp)
            .clip(RoundedRectangle(16.dp))
            // Long-press-drag into the playlist menu (ContextDrag.kt).
            .longPressDragMenu(
                longClickLabel = stringResource(R.string.playlist_options),
                onClick = onClick,
                onOpenMenu = onLongClick,
            )
            .testTag("home_playlist_${playlist.id}"),
    ) {
        val first = playlist.songs.firstOrNull()
        if (first != null) {
            Artwork(first, Modifier.size(172.dp), corner = 16, requestPx = 512)
        } else {
            Box(
                Modifier.size(172.dp).clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            playlist.name, style = MaterialTheme.typography.titleMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle.ifBlank {
                pluralStringResource(
                    R.plurals.songs_count_plurals, playlist.songs.size, playlist.songs.size,
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun StreakCard(
    streak: StreakStats,
    animate: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.liquidStretch()
            .fillMaxWidth()
            .clip(RoundedRectangle(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(
                if (onLongClick != null) {
                    Modifier.longPressDragMenu(
                        longClickLabel = stringResource(R.string.more_options),
                        onClick = onClick,
                        onOpenMenu = onLongClick,
                    )
                } else {
                    Modifier.glassTap { onClick() }
                },
            )
            .padding(20.dp)
            .testTag("streak_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StreakFlame(days = streak.current, state = streak.flameState, animate = animate)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            // Reference: big flame + "18 hari beruntun" + level name.
            Text(
                pluralStringResource(R.plurals.home_streak_run, streak.current, streak.current),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("streak_run_text"),
            )
            Text(
                stringResource(
                    when (streak.flameState) {
                        StreakFlameState.EXTINGUISHED -> R.string.streak_flame_extinguished
                        // Grey flame today: reference line under the count.
                        StreakFlameState.AT_RISK -> R.string.streak_keep
                        else -> streakFlameNameRes(
                            com.app.euristic.shared.StreakLevel.forStreak(streak.current),
                        )
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("streak_level_name"),
            )
        }
        Icon(
            CupertinoChevronRightIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StreakSheet(vm: AppViewModel, streak: StreakStats, onDismiss: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val level = com.app.euristic.shared.StreakLevel.forStreak(streak.current)
    val extinguished = streak.flameState == StreakFlameState.EXTINGUISHED
    val levelName = stringResource(
        if (extinguished) R.string.streak_flame_extinguished else streakFlameNameRes(level),
    )
    val nextLevelName = stringResource(
        streakFlameNameRes(
            com.app.euristic.shared.StreakLevel.entries
                .getOrElse(streak.level + 1) { level },
        ),
    )
    ModalBottomSheet(
        containerColor = glassSheetContainerColor(),
        shape = GlassSheetShape,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        modifier = Modifier.testTag("streak_sheet"),
    ) {
        GlassWindowEffect(dimAmount = 0f)
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StreakFlame(
                    days = streak.current, state = streak.flameState,
                    animate = settings.streakAnimation, size = 88.dp,
                )
                Spacer(Modifier.width(18.dp))
                Column {
                    Text(levelName, style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(streak.current.toString(), style = MaterialTheme.typography.displayMedium)
                    Text(
                        pluralStringResource(R.plurals.streak_days_plurals, streak.current, streak.current),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            Text(
                stringResource(
                    if (extinguished) {
                        R.string.streak_flame_extinguished_desc
                    } else {
                        streakFlameDescRes(level)
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("streak_level_desc"),
            )
            Text(
                stringResource(
                    when {
                        extinguished && streak.recoveryLeft > 0 ->
                            R.string.streak_flame_extinguished_recovery
                        extinguished -> R.string.streak_flame_extinguished_action
                        streak.listenedToday -> R.string.streak_done_today
                        else -> R.string.streak_keep
                    },
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!extinguished && streak.level < com.app.euristic.shared.StreakLevel.entries.lastIndex) {
                Text(
                    stringResource(R.string.streak_next_level, streak.daysToNextLevel, nextLevelName),
                    style = MaterialTheme.typography.titleMedium,
                )
                LinearProgressIndicator(
                    progress = { streak.levelProgress },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(Capsule())
                        .testTag("streak_progress"),
                    color = streakFlameAccent(level, streak.flameState),
                )
            }
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                StreakStat(streak.longest.toString(), stringResource(R.string.streak_longest))
                StreakStat(streak.musicDays.toString(), stringResource(R.string.streak_music_days))
                StreakStat(streak.recoveryLeft.toString(), stringResource(R.string.streak_recovery))
            }
            StreakFlameGallery(streak = streak, animate = settings.streakAnimation)
            Text(
                stringResource(R.string.streak_info),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.streak_show_home), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge)
                LiquidGlassSwitch(
                    checked = settings.showStreak,
                    onCheckedChange = { v -> vm.updateSettings { it.copy(showStreak = v) } },
                    testTag = "switch_show_streak",
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.streak_animation), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge)
                LiquidGlassSwitch(
                    checked = settings.streakAnimation,
                    onCheckedChange = { v -> vm.updateSettings { it.copy(streakAnimation = v) } },
                    testTag = "switch_streak_animation",
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StreakStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionTitle(text: String) {
    // Wrap to two lines instead of truncating section titles.
    Text(
        text, style = MaterialTheme.typography.headlineMedium,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun SongCard(
    song: Song,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier.liquidStretch()
            .width(148.dp)
            .clip(RoundedRectangle(16.dp))
            .then(
                if (onLongClick != null) {
                    // Long-press-drag into the song menu, like song rows.
                    Modifier.longPressDragMenu(
                        longClickLabel = stringResource(R.string.more_options),
                        onClick = onClick,
                        onOpenMenu = onLongClick,
                    )
                } else {
                    Modifier.glassTap { onClick() }
                },
            )
            .padding(6.dp)
            .testTag("song_card_${song.id}"),
    ) {
        Box {
            Artwork(song, Modifier.size(136.dp), corner = 20, requestPx = 448)
            if (isCurrent) {
                Surface(
                    shape = Capsule(),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.now_playing),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(6.dp).size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            song.artist, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One browse-entry result row (artist/album/playlist/podcast show).
 * Artist artwork is circular (reference search), the rest rounded;
 * the kind badge keeps mixed Lagu results (songs + artist cards)
 * readable without a section header per row.
 */
@Composable
private fun SearchEntryRow(
    entry: com.app.euristic.data.BrowseEntry,
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val kindLabel = stringResource(
        when (entry.kind) {
            com.app.euristic.data.BrowseEntry.Kind.ARTIST ->
                R.string.search_filter_artists
            com.app.euristic.data.BrowseEntry.Kind.ALBUM ->
                R.string.search_filter_albums
            com.app.euristic.data.BrowseEntry.Kind.PLAYLIST ->
                R.string.search_filter_playlists
            com.app.euristic.data.BrowseEntry.Kind.PODCAST ->
                R.string.search_filter_podcasts
        },
    )
    Row(
        modifier = Modifier
            .liquidStretch()
            .fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .then(
                if (onLongPress != null) {
                    Modifier.longPressDragMenu(
                        longClickLabel = stringResource(R.string.more_options),
                        onClick = onClick,
                        onOpenMenu = onLongPress,
                    )
                } else {
                    Modifier.glassTap { onClick() }
                },
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(
                "search_entry_" + entry.kind.name.lowercase() + "_" + entry.id,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            Song(
                id = entry.id, title = entry.title, artist = entry.subtitle,
                artworkUrl = entry.artworkUrl,
            ),
            Modifier.size(52.dp),
            corner = if (entry.kind ==
                com.app.euristic.data.BrowseEntry.Kind.ARTIST
            ) {
                26
            } else {
                14
            },
            requestPx = 192,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                entry.subtitle.ifBlank { kindLabel },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Badge(kindLabel)
    }
}

/** Real-time suggestion query row (typing state). */
@Composable
private fun SearchSuggestionRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.liquidStretch().fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .glassTap { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("search_suggestion"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            CupertinoSearchIcon, contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun SearchScreen(
    vm: AppViewModel,
    onSongMenu: (Song) -> Unit,
    onBack: () -> Unit,
    onOpenAsk: () -> Unit = {},
    onOpenPodcast: (com.app.euristic.data.BrowseEntry) -> Unit = {},
    onOpenEntry: (com.app.euristic.data.BrowseEntry) -> Unit = {},
    onOpenPlaylist: (Playlist) -> Unit = {},
    onArtistMenu: (ArtistMenuTarget) -> Unit = {},
    onEntryMenu: (com.app.euristic.data.BrowseEntry) -> Unit = {},
    initialQuery: String = "",
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
) {
    var query by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
    // Typing state (suggestions + Di Pustaka kamu + chip preview)
    // vs committed results (IME search / suggestion / history tap).
    var committed by rememberSaveable(initialQuery) {
        mutableStateOf(initialQuery.isNotBlank())
    }
    val reduceMotion = LocalReduceMotion.current
    val results by vm.searchResults.collectAsStateWithLifecycle()
    val podcastShows by vm.searchPodcasts.collectAsStateWithLifecycle()
    val entries by vm.searchEntries.collectAsStateWithLifecycle()
    val suggestions by vm.searchSuggestions.collectAsStateWithLifecycle()
    val searchMode by vm.searchMode.collectAsStateWithLifecycle()
    val localResults by vm.searchLocal.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val searchHistory by vm.searchHistory.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val followedArtists by vm.followedArtists.collectAsStateWithLifecycle()
    val localSongs by vm.localSongs.collectAsStateWithLifecycle()
    val currentSongId by remember(vm) {
        vm.playerState.map { it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val focusRequester = remember { FocusRequester() }
    // Entries animating out after their X is tapped; the actual store
    // removal lands after the exit so the row can fade/shrink first.
    var removingHistory by remember { mutableStateOf(emptySet<String>()) }
    val historyScope = rememberCoroutineScope()

    fun commit(text: String) {
        query = text
        committed = true
        vm.recordSearch(text)
        vm.search(text)
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) vm.search(initialQuery)
        val _ = runCatching { focusRequester.requestFocus() }
    }

    // "Di Pustaka kamu": what the user already has, filtered by the
    // active chip exactly like the online results (reference: typing
    // an artist name surfaces the followed/library artist first).
    val libraryPool = remember(
        favorites, downloads, playlists, history, localSongs,
    ) {
        (favorites + downloads + history.map { it.song } +
            playlists.flatMap { it.songs } + localSongs)
            .distinctBy { it.id }
    }
    val q = query.trim().lowercase()
    val libraryArtists = remember(
        q, searchMode, followedArtists, libraryPool,
    ) {
        if (q.isBlank() || searchMode !in setOf(
                AppViewModel.SearchMode.SONGS,
                AppViewModel.SearchMode.ARTISTS,
            )
        ) {
            emptyList()
        } else {
            val followed = followedArtists
                .filter { it.name.lowercase().contains(q) }
                .map {
                    com.app.euristic.data.BrowseEntry(
                        id = it.browseId, title = it.name,
                        artworkUrl = it.artworkUrl,
                        kind = com.app.euristic.data.BrowseEntry.Kind.ARTIST,
                    ) to emptyList<Song>()
                }
            val fromSongs = libraryPool
                .filter {
                    !it.isPodcastEpisode &&
                        it.artist.lowercase().contains(q)
                }
                .groupBy { it.artist.lowercase() }
                .values.map { songs ->
                    val first = songs.first()
                    com.app.euristic.data.BrowseEntry(
                        id = first.artistId, title = first.artist,
                        artworkUrl = first.artworkUrl,
                        kind = com.app.euristic.data.BrowseEntry.Kind.ARTIST,
                    ) to songs
                }
            (followed + fromSongs)
                .distinctBy { it.first.title.lowercase() }
                .take(3)
        }
    }
    val libraryAlbums = remember(q, searchMode, libraryPool) {
        if (q.isBlank() || searchMode != AppViewModel.SearchMode.ALBUMS) {
            emptyList()
        } else {
            libraryPool
                .filter {
                    it.album.isNotBlank() &&
                        !it.album.equals(it.title, ignoreCase = true) &&
                        it.album.lowercase().contains(q)
                }
                .groupBy { it.album.lowercase() }
                .values.map { songs -> songs.first().album to songs }
                .take(5)
        }
    }
    val libraryPlaylists = remember(q, searchMode, playlists) {
        if (q.isBlank() || searchMode != AppViewModel.SearchMode.PLAYLISTS) {
            emptyList()
        } else {
            playlists.filter { it.name.lowercase().contains(q) }.take(5)
        }
    }
    val hasLibrary = libraryArtists.isNotEmpty() ||
        libraryAlbums.isNotEmpty() || libraryPlaylists.isNotEmpty() ||
        localResults.isNotEmpty()

    Column(Modifier.fillMaxSize().padding(top = 16.dp).testTag("search_screen")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.search_title),
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.weight(1f),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onBack, modifier = Modifier.liquidStretch().testTag("search_back")) {
                Icon(CupertinoBackIcon, contentDescription = stringResource(R.string.back))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    committed = false
                    vm.onSearchTyping(it)
                },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                    .focusRequester(focusRequester).testTag("search_field"),
                placeholder = {
                    Text(
                        stringResource(R.string.search_hint),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(CupertinoSearchIcon, contentDescription = null) },
                trailingIcon = {
                    when {
                        searching -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        query.isNotEmpty() -> IconButton(
                            onClick = {
                                query = ""
                                committed = false
                                vm.search("")
                            },
                            modifier = Modifier.liquidStretch().testTag("search_clear"),
                        ) {
                            Icon(CupertinoCloseIcon, contentDescription = stringResource(R.string.clear_search))
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { commit(query) },
                ),
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
        Spacer(Modifier.height(12.dp))
        // Category chips, strict by kind: Lagu = songs + related
        // artist cards (no podcast/episode), Podcast = shows +
        // episodes, Episode/Artis/Album/Playlist = that kind only.
        // Suggestions + Di Pustaka kamu follow the chip.
        Row(
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                AppViewModel.SearchMode.SONGS to R.string.search_filter_songs,
                AppViewModel.SearchMode.PODCASTS to R.string.search_filter_podcasts,
                AppViewModel.SearchMode.EPISODES to R.string.search_filter_episodes,
                AppViewModel.SearchMode.ARTISTS to R.string.search_filter_artists,
                AppViewModel.SearchMode.ALBUMS to R.string.search_filter_albums,
                AppViewModel.SearchMode.PLAYLISTS to R.string.search_filter_playlists,
            ).forEach { (mode, labelRes) ->
                FilterChip(
                    selected = searchMode == mode,
                    onClick = { vm.setSearchMode(mode) },
                    label = { Text(stringResource(labelRes)) },
                    modifier = Modifier.liquidStretch()
                        .testTag("search_filter_" + mode.name.lowercase()),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        when {
            query.isBlank() -> Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = 16.dp, end = 16.dp,
                        bottom = bottomPadding.calculateBottomPadding() + 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (searchHistory.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.search_history),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { vm.clearSearchHistory() },
                            modifier = Modifier.liquidStretch()
                                .testTag("search_history_clear"),
                        ) {
                            Text(stringResource(R.string.search_history_clear))
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        searchHistory.forEach { entry ->
                            key(entry) {
                                AnimatedVisibility(
                                    visible = entry !in removingHistory,
                                    exit = fadeOut(tween(200)) +
                                        shrinkVertically(tween(240)),
                                ) {
                                    Row(
                                        Modifier.liquidStretch().fillMaxWidth()
                                            .clip(RoundedRectangle(16.dp))
                                            .background(
                                                MaterialTheme.colorScheme.surfaceContainer,
                                            )
                                            .glassTap { commit(entry) }
                                            .padding(
                                                start = 14.dp, end = 2.dp,
                                                top = 4.dp, bottom = 4.dp,
                                            )
                                            .testTag("search_history_item"),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            CupertinoSearchIcon,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            entry,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        // 48dp touch target (was 36dp); its
                                        // click is consumed so the row's
                                        // glassTap must not also re-search.
                                        IconButton(
                                            onClick = {
                                                if (entry !in removingHistory) {
                                                    removingHistory =
                                                        removingHistory + entry
                                                    historyScope.launch {
                                                        delay(
                                                            if (reduceMotion) 0 else 240,
                                                        )
                                                        vm.removeSearchHistory(entry)
                                                        removingHistory =
                                                            removingHistory - entry
                                                    }
                                                }
                                            },
                                            modifier = Modifier.liquidStretch()
                                                .size(48.dp)
                                                .testTag("search_history_remove"),
                                        ) {
                                            Icon(
                                                CupertinoCloseIcon,
                                                contentDescription = stringResource(
                                                    R.string.search_history_remove,
                                                ),
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.search_explore),
                    style = MaterialTheme.typography.headlineSmall,
                )
                val exploreCards = listOf(
                    Triple(R.string.explore_mood, Color(0xFF0E7C7B), "mood"),
                    Triple(R.string.explore_charts, Color(0xFFC62828), "top charts"),
                    Triple(R.string.explore_new, Color(0xFF6A1B9A), "new releases"),
                    Triple(R.string.explore_heard, Color(0xFF1565C0), "recently played"),
                )
                exploreCards.chunked(2).forEach { rowCards ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowCards.forEach { (labelRes, color, searchQuery) ->
                            Box(
                                Modifier.liquidStretch().weight(1f).heightIn(min = 112.dp)
                                    .clip(RoundedRectangle(16.dp))
                                    .background(color)
                                    .glassTap { commit(searchQuery) }
                                    .padding(14.dp)
                                    .testTag("explore_" + searchQuery.replace(' ', '_')),
                            ) {
                                Text(
                                    stringResource(labelRes),
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.liquidStretch().fillMaxWidth().clip(RoundedRectangle(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .glassTap { onOpenAsk() }
                        .padding(16.dp).testTag("search_ask_card"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("?", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ask_card_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        Text(stringResource(R.string.ask_card_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(CupertinoChevronRightIcon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            !searching && committed && results.isEmpty() &&
                entries.isEmpty() && podcastShows.isEmpty() && !hasLibrary ->
                EmptyState(stringResource(R.string.search_no_results, query), stringResource(R.string.search_empty_body))
            else -> LazyColumn(
                contentPadding = PaddingValues(
                    start = 8.dp, end = 8.dp,
                    bottom = bottomPadding.calculateBottomPadding() + 24.dp,
                ),
            ) {
                // Di Pustaka kamu first, chip-filtered (reference).
                if (hasLibrary) {
                    item(key = "library-header") {
                        SectionTitle(
                            stringResource(R.string.search_library_section),
                        )
                    }
                    itemsIndexed(
                        libraryArtists,
                        key = { _, pair -> "lib-artist-${pair.first.title}" },
                        contentType = { _, _ -> "search_entry" },
                    ) { _, pair ->
                        val (entry, artistSongs) = pair
                        SearchEntryRow(
                            entry = entry,
                            onLongPress = {
                                onArtistMenu(
                                    ArtistMenuTarget(entry, artistSongs),
                                )
                            },
                        ) {
                            vm.recordSearch(query)
                            // Artist row always opens the artist page
                            // (resolve first when the saved songs carry
                            // no artistId) — never plays a song and
                            // never just re-commits the search.
                            vm.resolveArtistEntry(entry) { resolved ->
                                onOpenEntry(resolved)
                            }
                        }
                    }
                    itemsIndexed(
                        libraryAlbums,
                        key = { _, pair -> "lib-album-${pair.first}" },
                        contentType = { _, _ -> "search_entry" },
                    ) { _, pair ->
                        val (album, songs) = pair
                        SearchEntryRow(
                            entry = com.app.euristic.data.BrowseEntry(
                                id = "library-$album",
                                title = album,
                                subtitle = songs.firstOrNull()?.artist.orEmpty(),
                                artworkUrl = songs.firstOrNull()
                                    ?.artworkUrl.orEmpty(),
                                kind = com.app.euristic.data.BrowseEntry
                                    .Kind.ALBUM,
                            ),
                        ) {
                            vm.recordSearch(query)
                            vm.resolveAlbumEntry(
                                album,
                                songs.firstOrNull()?.artist.orEmpty(),
                            ) { resolved -> onOpenEntry(resolved) }
                        }
                    }
                    itemsIndexed(
                        libraryPlaylists,
                        key = { _, pl -> "lib-playlist-${pl.id}" },
                        contentType = { _, _ -> "search_entry" },
                    ) { _, playlist ->
                        SearchEntryRow(
                            entry = com.app.euristic.data.BrowseEntry(
                                id = playlist.id,
                                title = playlist.name,
                                artworkUrl = playlist.artworkUrl,
                                kind = com.app.euristic.data.BrowseEntry
                                    .Kind.PLAYLIST,
                            ),
                        ) {
                            vm.recordSearch(query)
                            onOpenPlaylist(playlist)
                        }
                    }
                    itemsIndexed(
                        localResults,
                        key = { _, s -> "lib-${s.id}" },
                        contentType = { _, _ -> "song_row" },
                    ) { index, song ->
                        SongRow(
                            modifier = detailAnimateItem(reduceMotion),
                            song = song,
                            isCurrent = currentSongId == song.id,
                            isFavorite = favorites.any { it.id == song.id },
                            isDownloaded = downloads.any { it.id == song.id },
                            onClick = {
                                vm.recordSearch(query)
                                vm.play(localResults, index)
                            },
                            onMore = { onSongMenu(song) },
                        )
                    }
                }
                // Real-time suggestions while typing; committing one
                // runs the strict chip search for that query.
                if (!committed && suggestions.isNotEmpty()) {
                    itemsIndexed(
                        suggestions,
                        key = { _, text -> "suggest-$text" },
                        contentType = { _, _ -> "search_suggestion" },
                    ) { _, text ->
                        SearchSuggestionRow(text) { commit(text) }
                    }
                }
                if (entries.isNotEmpty()) {
                    item(key = "entries-header") {
                        SectionTitle(
                            stringResource(
                                when (searchMode) {
                                    AppViewModel.SearchMode.ALBUMS ->
                                        R.string.search_album_section
                                    AppViewModel.SearchMode.PLAYLISTS ->
                                        R.string.search_playlist_section
                                    else -> R.string.search_artist_section
                                },
                            ),
                        )
                    }
                    itemsIndexed(
                        if (committed) entries else entries.take(3),
                        key = { _, e -> "entry-${e.id}" },
                        contentType = { _, _ -> "search_entry" },
                    ) { _, entry ->
                        SearchEntryRow(
                            entry = entry,
                            onLongPress = if (entry.kind ==
                                com.app.euristic.data.BrowseEntry.Kind.ARTIST
                            ) {
                                { onArtistMenu(ArtistMenuTarget(entry)) }
                            } else {
                                { onEntryMenu(entry) }
                            },
                        ) {
                            vm.recordSearch(query)
                            onOpenEntry(entry)
                        }
                    }
                }
                if (podcastShows.isNotEmpty()) {
                    item(key = "podcast-header") {
                        SectionTitle(
                            stringResource(R.string.search_podcast_section),
                        )
                    }
                    itemsIndexed(
                        if (committed) podcastShows else podcastShows.take(5),
                        key = { _, e -> "podcast-${e.id}" },
                        contentType = { _, _ -> "search_entry" },
                    ) { _, entry ->
                        SearchEntryRow(
                            entry = entry,
                            onLongPress = { onEntryMenu(entry) },
                        ) {
                            vm.recordSearch(query)
                            onOpenPodcast(entry)
                        }
                    }
                }
                if (results.isNotEmpty()) {
                    item(key = "results-header") {
                        SectionTitle(
                            stringResource(
                                when (searchMode) {
                                    AppViewModel.SearchMode.SONGS ->
                                        R.string.search_online_section
                                    else -> R.string.search_episode_section
                                },
                            ),
                        )
                    }
                    val shownResults =
                        if (committed) results else results.take(8)
                    itemsIndexed(
                        shownResults,
                        key = { _, s -> "result-${s.id}" },
                        contentType = { _, _ -> "song_row" },
                    ) { index, song ->
                        SongRow(
                            modifier = detailAnimateItem(reduceMotion),
                            song = song,
                            isCurrent = currentSongId == song.id,
                            isFavorite = favorites.any { it.id == song.id },
                            isDownloaded = downloads.any { it.id == song.id },
                            onClick = {
                                vm.recordSearch(query)
                                vm.play(results, index)
                            },
                            onMore = { onSongMenu(song) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    vm: AppViewModel,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit = {},
    onOpenSongs: (String, List<Song>) -> Unit,
    onSongMenu: (Song) -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    onOpenAccounts: () -> Unit = {},
    onOpenArtistSong: (Song) -> Unit = {},
    onOpenArtistEntry: (BrowseEntry) -> Unit = {},
    onArtistMenu: (ArtistMenuTarget) -> Unit = {},
) {
    val context = LocalContext.current
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val followedArtists by vm.followedArtists.collectAsStateWithLifecycle()
    val syncStates by vm.syncStates.collectAsStateWithLifecycle()
    val connectedSources by vm.connectedSources.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val librarySongs by vm.library.librarySongs.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val local by vm.localSongs.collectAsStateWithLifecycle()
    val reduceMotion = LocalReduceMotion.current
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }

    val wideLandscape = LocalWideLandscape.current
    val mostPlayed = remember(history) { history.sortedByDescending { it.playCount }.map { it.song } }
    // Real stream-cache songs (reference "Lagu di cache"): ids with
    // audio in the Media3 cache, read off-main; never history relabelled.
    var cachedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(history.size, favorites.size) {
        cachedIds = withContext(Dispatchers.IO) {
            com.app.euristic.playback.PlaybackCache.cachedSongIds(context)
        }
    }
    val cachedSongs = remember(cachedIds, history, favorites, librarySongs, playlists, downloads, local) {
        (history.map { it.song } + favorites + librarySongs +
            playlists.flatMap { it.songs } +
            downloads + local).distinctBy { it.id }.filter { it.id in cachedIds }
    }
    var savedSortWarm by rememberSaveable { mutableStateOf(true) }
    // ---- Yang kamu simpan: Playlist/Artis/Podcaster campuran ----
    // (ref10) Playlists plus the artists/podcasters of everything
    // actually saved (favorites + playlists + downloads + local),
    // warmest first by real last-play time; entries untouched for
    // 30+ days sit under a "Mulai dingin" label. The ... button
    // toggles Hangat / A-Z.
    val savedEntries = remember(playlists, favorites, librarySongs, downloads, local, history, filter, savedSortWarm, followedArtists) {
        val lastPlayedBySong = history.associate { it.song.id to it.playedAt }
        val entries = mutableListOf<SavedEntry>()
        playlists.forEach { playlist ->
            entries += SavedEntry.PlaylistEntry(
                playlist = playlist,
                warmth = playlist.songs.maxOfOrNull { lastPlayedBySong[it.id] ?: 0L }
                    ?.takeIf { it > 0L }
                    ?: maxOf(playlist.lastSyncedAt, playlist.createdAt),
            )
        }
        // Explicitly saved-to-Pustaka songs count as saved here too,
        // so their artist/podcaster appears in "Yang kamu simpan".
        val savedSongs = (favorites + librarySongs +
            playlists.flatMap { it.songs } + downloads + local)
            .distinctBy { it.id }
        savedSongs.filter { it.artist.isNotBlank() }
            .groupBy { it.artist.trim().lowercase() }
            .values.forEach { songs ->
                entries += SavedEntry.ArtistEntry(
                    name = songs.first().artist.trim(),
                    songs = songs,
                    podcaster = songs.any { it.isPodcastEpisode },
                    warmth = songs.maxOfOrNull { lastPlayedBySong[it.id] ?: 0L } ?: 0L,
                )
            }
        // Followed artists belong in "Yang kamu simpan" too: merged
        // into their song-derived entry when one exists (same artist,
        // one row, marked Diikuti), otherwise their own row that opens
        // the artist page directly by browseId.
        followedArtists.forEach { followed ->
            val index = entries.indexOfFirst { entry ->
                entry is SavedEntry.ArtistEntry &&
                    entry.name.equals(followed.name, ignoreCase = true)
            }
            if (index >= 0) {
                val existing = entries[index] as SavedEntry.ArtistEntry
                entries[index] = existing.copy(
                    browseId = followed.browseId,
                    artworkUrl = followed.artworkUrl.ifBlank { existing.artworkUrl },
                    followed = true,
                    warmth = maxOf(existing.warmth, followed.followedAt),
                )
            } else {
                entries += SavedEntry.ArtistEntry(
                    name = followed.name,
                    songs = emptyList(),
                    podcaster = false,
                    warmth = followed.followedAt,
                    browseId = followed.browseId,
                    artworkUrl = followed.artworkUrl,
                    followed = true,
                )
            }
        }
        val visible = entries.filter {
            filter.isBlank() || it.name.contains(filter, ignoreCase = true)
        }
        if (savedSortWarm) {
            visible.sortedWith(
                compareByDescending<SavedEntry> { it.warmth }
                    .thenBy { it.name.lowercase() },
            )
        } else {
            visible.sortedBy { it.name.lowercase() }
        }
    }
    val listState = rememberLazyListState()
    val collapse = rememberCollapseFraction(listState)

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("library_screen"),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 16.dp,
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "library_header") {
            // Big title shrinks/fades under the anchored bar (ref10);
            // the + lives in CollapsingTopBar and never scrolls away.
            Box(
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    stringResource(R.string.tab_library),
                    style = MaterialTheme.typography.displayMedium,
                    modifier = Modifier.collapsingBigTitle(collapse)
                        .padding(end = 64.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        item {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .testTag("library_filter"),
                placeholder = {
                    Text(
                        stringResource(R.string.filter_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        CupertinoSearchIcon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(percent = 50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
            )
        }
        // Account auto-sync state (verdict 18:22): connected providers,
        // last result/error, and Sinkronkan sekarang — visible here, not
        // only buried in Asal musik.
        if (connectedSources.isNotEmpty() ||
            syncStates.values.any {
                it.status == SyncStatus.ERROR || it.status == SyncStatus.UNAVAILABLE
            }
        ) {
            item {
                // Compact card, ONE sync button (verdict 2026-12-28
                // landscape: giant empty card + duplicate grey/white
                // "Sinkronkan sekarang" -- ProviderSyncRow's own
                // outlined button plus this card's filled one).
                // Status text only per provider; the single button
                // syncs all. Wide landscape: status left, button
                // right, so the wide card is filled, not empty.
                val syncStatus: @Composable () -> Unit = {
                    Text(
                        stringResource(R.string.sync_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    connectedSources.sortedBy { it.ordinal }.forEach { source ->
                        Text(
                            stringResource(
                                when (source) {
                                    ImportSource.YOUTUBE -> R.string.source_youtube
                                    ImportSource.SPOTIFY -> R.string.source_spotify
                                    ImportSource.APPLE -> R.string.source_apple
                                    ImportSource.UNKNOWN -> R.string.sync_title
                                },
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        ProviderSyncRow(
                            state = syncStates[source],
                            connected = true,
                            testTagPrefix = "library_" + source.name.lowercase(),
                            onSyncNow = {
                                vm.syncAccount(source, force = true, manual = true)
                            },
                            showSyncButton = false,
                        )
                    }
                }
                val syncButton: @Composable () -> Unit = {
                    Button(
                        onClick = { vm.syncAllAccounts(force = true, manual = true) },
                        modifier = Modifier.liquidStretch().testTag("library_sync_all"),
                    ) {
                        Text(
                            stringResource(R.string.sync_now),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (wideLandscape) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedRectangle(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 20.dp, vertical = 16.dp)
                            .testTag("library_sync_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) { syncStatus() }
                        syncButton()
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedRectangle(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(16.dp)
                            .testTag("library_sync_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        syncStatus()
                        syncButton()
                    }
                }
            }
        }
        item {
            Column {
                SectionTitle(stringResource(R.string.library_pinned))
                Spacer(Modifier.height(10.dp))
                val pinnedLabel = stringResource(R.string.library_favorites)
                val pinnedCount = pluralStringResource(
                    R.plurals.songs_count_plurals, favorites.size, favorites.size,
                )
                Column(
                    Modifier.liquidStretch().width(132.dp)
                        .semantics { contentDescription = "$pinnedLabel, $pinnedCount" }
                        .longPressDragMenu(
                            longClickLabel = pinnedLabel,
                            onClick = { onOpenSongs("favorites", favorites) },
                            onOpenMenu = {
                                onPlaylistMenu(
                                    com.app.euristic.data.Playlist(
                                        id = "favorites",
                                        name = pinnedLabel,
                                        songs = favorites,
                                    ),
                                )
                            },
                        )
                        .testTag("library_pinned_favorites"),
                ) {
                    Box(Modifier.size(132.dp).clip(RoundedRectangle(18.dp))) {
                        val covers = favorites.take(4)
                        when {
                            covers.isEmpty() -> Box(
                                Modifier.fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Ionicons.Outline.Heart, contentDescription = null,
                                    tint = Color(0xFFFF453A), modifier = Modifier.size(40.dp))
                            }
                            covers.size == 1 ->
                                Artwork(covers[0], Modifier.fillMaxSize(), corner = 0, requestPx = 448)
                            else -> Column(Modifier.fillMaxSize()) {
                                for (rowIndex in 0..1) {
                                    Row(Modifier.weight(1f)) {
                                        for (colIndex in 0..1) {
                                            val cover = covers.getOrNull(rowIndex * 2 + colIndex)
                                            if (cover != null) {
                                                Artwork(
                                                    cover,
                                                    Modifier.weight(1f).fillMaxSize(),
                                                    corner = 0, requestPx = 256,
                                                )
                                            } else {
                                                Box(
                                                    Modifier.weight(1f).fillMaxSize()
                                                        .background(
                                                            MaterialTheme.colorScheme
                                                                .surfaceContainerHigh,
                                                        ),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        Ionicons.Outline.Heart,
                                                        contentDescription = null,
                                                        tint = Color(0xFFFF453A)
                                                            .copy(alpha = 0.55f),
                                                        modifier = Modifier.size(22.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (covers.isNotEmpty()) {
                            Box(
                                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                    .size(28.dp).clip(CircleShape)
                                    .background(Color(0xFFFF453A)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Ionicons.Outline.Heart, contentDescription = null,
                                    tint = Color.White, modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        pinnedLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        pinnedCount,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            val yourSongs = (favorites + librarySongs + history.map { it.song } + local)
                .distinctBy { it.id }
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(vertical = 6.dp),
            ) {
                Row(
                    Modifier.liquidStretch().fillMaxWidth().glassTap { onOpenSongs("your", yourSongs) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("library_your_songs"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (yourSongs.isNotEmpty()) {
                        Box(Modifier.size(56.dp).clip(RoundedRectangle(14.dp))) {
                            val covers = yourSongs.take(4)
                            if (covers.size == 1) {
                                Artwork(covers[0], Modifier.fillMaxSize(), corner = 0, requestPx = 192)
                            } else {
                                Column(Modifier.fillMaxSize()) {
                                    for (rowIndex in 0..1) {
                                        Row(Modifier.weight(1f)) {
                                            for (colIndex in 0..1) {
                                                val cover = covers.getOrNull(rowIndex * 2 + colIndex)
                                                if (cover != null) {
                                                    Artwork(
                                                        cover,
                                                        Modifier.weight(1f).fillMaxSize(),
                                                        corner = 0, requestPx = 128,
                                                    )
                                                } else {
                                                    Box(
                                                        Modifier.weight(1f).fillMaxSize()
                                                            .background(
                                                                MaterialTheme.colorScheme
                                                                    .surfaceContainerHigh,
                                                            ),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.library_your_songs),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        Text(
                            pluralStringResource(R.plurals.songs_count_plurals, yourSongs.size, yourSongs.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        Modifier.liquidStretch(enabled = yourSongs.isNotEmpty()).size(52.dp).clip(CircleShape).background(Color.White)
                            .glassTap(enabled = yourSongs.isNotEmpty()) { vm.play(yourSongs, 0) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.play),
                            tint = Color.Black, modifier = Modifier.size(30.dp))
                    }
                }
                SettingsDivider()
                LibraryEntry(Ionicons.Outline.Download, stringResource(R.string.library_offline), downloads.size) {
                    onOpenSongs("downloads", downloads)
                }
                SettingsDivider()
                LibraryEntry(Ionicons.Outline.Time, stringResource(R.string.library_cached), cachedSongs.size) {
                    onOpenSongs("cached", cachedSongs)
                }
                if (local.isNotEmpty()) {
                    SettingsDivider()
                    LibraryEntry(Ionicons.Outline.MusicalNotes, stringResource(R.string.library_local), local.size) {
                        onOpenSongs("local", local)
                    }
                }
                if (mostPlayed.isNotEmpty()) {
                    SettingsDivider()
                    LibraryEntry(Ionicons.Outline.Flame, stringResource(R.string.library_most_played), mostPlayed.size) {
                        onOpenSongs("most", mostPlayed)
                    }
                }
            }
        }
        item(key = "library_saved_header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SectionTitle(stringResource(R.string.library_saved))
                }
                Text(
                    stringResource(
                        if (savedSortWarm) R.string.library_sort_warm
                        else R.string.library_sort_az,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                val sortLabel = stringResource(
                    if (savedSortWarm) R.string.library_sort_az
                    else R.string.library_sort_warm,
                )
                Box(
                    Modifier.liquidStretch().size(40.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .semantics { contentDescription = sortLabel }
                        .glassTap { savedSortWarm = !savedSortWarm }
                        .testTag("library_saved_sort"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        CupertinoMoreIcon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (savedEntries.isEmpty()) {
            item {
                // Empty Pustaka must explain itself and offer the two ways
                // playlists arrive: account sync or link import (18:22).
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp)
                        .testTag("library_empty_state"),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    EmptyState(
                        stringResource(R.string.library_playlists),
                        stringResource(
                            if (connectedSources.isNotEmpty()) {
                                R.string.library_empty_connected
                            } else {
                                R.string.library_empty_sync_body
                            },
                        ),
                    )
                    // No sync button here: when connected, the sync
                    // card above already carries the single one.
                    TextButton(
                        onClick = onOpenAccounts,
                        modifier = Modifier.liquidStretch().testTag("library_empty_import"),
                    ) { Text(stringResource(R.string.library_import_playlist)) }
                }
            }
        }
        val coolingThreshold = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        val coolingIndex = if (savedSortWarm) {
            savedEntries.indexOfFirst { it.warmth in 1 until coolingThreshold }
        } else {
            -1
        }
        // Wide landscape: 2-column grid; portrait single list with the
        // "Mulai dingin" label before the first cooling entry.
        val savedColumns = adaptiveColumns(wideLandscape)
        if (savedColumns == 1) {
            itemsIndexed(savedEntries, key = { _, entry -> entry.key }, contentType = { _, _ -> "library_entry" }) { index, entry ->
                Column(modifier = detailAnimateItem(reduceMotion)) {
                    if (index == coolingIndex && index > 0) {
                        Row(
                            Modifier.padding(top = 6.dp, bottom = 2.dp)
                                .testTag("library_cooling_label"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Ionicons.Outline.Flame, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                stringResource(R.string.library_cooling),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    SavedEntryRow(
                        entry = entry,
                        onOpenPlaylist = onOpenPlaylist,
                        onPlaylistMenu = onPlaylistMenu,
                        onOpenArtistSong = onOpenArtistSong,
                        onOpenArtistEntry = onOpenArtistEntry,
                        onArtistMenu = onArtistMenu,
                        onSongMenu = onSongMenu,
                    )
                }
            }
        } else {
            items(
                savedEntries.chunked(savedColumns),
                key = { row -> row.joinToString("+") { it.key } },
                contentType = { "library_entry_row" },
            ) { rowEntries ->
                Row(
                    modifier = detailAnimateItem(reduceMotion),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowEntries.forEach { entry ->
                        SavedEntryRow(
                            entry = entry,
                            onOpenPlaylist = onOpenPlaylist,
                            onPlaylistMenu = onPlaylistMenu,
                            onOpenArtistSong = onOpenArtistSong,
                            onOpenArtistEntry = onOpenArtistEntry,
                            onArtistMenu = onArtistMenu,
                            onSongMenu = onSongMenu,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(savedColumns - rowEntries.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
    CollapsingTopBar(
        fraction = collapse,
        smallTitle = stringResource(R.string.tab_library),
        testTag = "library_small_title",
        trailing = {
            IconButton(
                onClick = { showCreate = true },
                modifier = Modifier.liquidStretch().size(44.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .testTag("library_create"),
            ) {
                Icon(CupertinoPlusIcon, contentDescription = stringResource(R.string.create_playlist))
            }
        },
    )
    }

    if (showCreate) {
        GlassAlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text(stringResource(R.string.create_playlist)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.playlist_name)) },
                    placeholder = { Text(stringResource(R.string.create_playlist_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("playlist_name_field"),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) vm.library.createPlaylist(newName.trim())
                    newName = ""
                    showCreate = false
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.create)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** One "Yang kamu simpan" row: a saved playlist or a saved artist/podcaster. */
private sealed interface SavedEntry {
    val key: String
    val name: String
    /** Epoch ms of last real activity; drives Hangat order + cooling label. */
    val warmth: Long

    data class PlaylistEntry(
        val playlist: Playlist,
        override val warmth: Long,
    ) : SavedEntry {
        override val key: String get() = "saved_playlist_${playlist.id}"
        override val name: String get() = playlist.name
    }

    data class ArtistEntry(
        override val name: String,
        val songs: List<Song>,
        val podcaster: Boolean,
        override val warmth: Long,
        /** Set for followed artists: tap opens the artist page directly. */
        val browseId: String = "",
        val artworkUrl: String = "",
        val followed: Boolean = false,
    ) : SavedEntry {
        override val key: String
            get() = if (browseId.isNotBlank()) {
                "saved_followed_$browseId"
            } else {
                "saved_artist_${name.lowercase()}"
            }
    }
}

@Composable
private fun SavedEntryRow(
    entry: SavedEntry,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit,
    onOpenArtistSong: (Song) -> Unit,
    onSongMenu: (Song) -> Unit,
    modifier: Modifier = Modifier,
    onOpenArtistEntry: (BrowseEntry) -> Unit = {},
    onArtistMenu: (ArtistMenuTarget) -> Unit = {},
) {
    when (entry) {
        is SavedEntry.PlaylistEntry -> LibraryPlaylistRow(
            playlist = entry.playlist,
            onOpenPlaylist = onOpenPlaylist,
            onPlaylistMenu = onPlaylistMenu,
            modifier = modifier,
        )
        is SavedEntry.ArtistEntry -> {
            // Followed artists may have no saved songs yet; the row
            // still opens their artist page by browseId.
            val representative = entry.songs.firstOrNull()
            val openArtist = {
                if (entry.browseId.isNotBlank()) {
                    onOpenArtistEntry(
                        BrowseEntry(
                            id = entry.browseId,
                            title = entry.name,
                            artworkUrl = entry.artworkUrl,
                            kind = BrowseEntry.Kind.ARTIST,
                        ),
                    )
                } else if (representative != null) {
                    onOpenArtistSong(representative)
                }
            }
            Row(
                modifier = modifier.liquidStretch()
                    .fillMaxWidth()
                    .clip(RoundedRectangle(16.dp))
                    .then(
                        Modifier.longPressDragMenu(
                            longClickLabel = stringResource(R.string.more_options),
                            onClick = openArtist,
                            onOpenMenu = {
                                onArtistMenu(
                                    ArtistMenuTarget(
                                        BrowseEntry(
                                            id = entry.browseId,
                                            title = entry.name,
                                            artworkUrl = entry.artworkUrl
                                                .ifBlank {
                                                    representative
                                                        ?.artworkUrl.orEmpty()
                                                },
                                            kind = BrowseEntry.Kind.ARTIST,
                                        ),
                                        entry.songs,
                                    ),
                                )
                            },
                        ),
                    )
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .testTag(entry.key),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Artists/podcasters are round in the reference.
                Box(Modifier.size(56.dp).clip(CircleShape)) {
                    Artwork(
                        representative ?: Song(
                            id = entry.browseId, title = entry.name,
                            artist = entry.name, artworkUrl = entry.artworkUrl,
                        ),
                        Modifier.fillMaxSize(), corner = 0, requestPx = 192,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildString {
                            append(
                                stringResource(
                                    when {
                                        entry.followed -> R.string.library_followed_kind
                                        entry.podcaster -> R.string.library_podcaster_kind
                                        else -> R.string.library_artist_kind
                                    },
                                ),
                            )
                            if (entry.songs.isNotEmpty()) {
                                append(" \u00b7 ")
                                append(
                                    pluralStringResource(
                                        R.plurals.songs_count_plurals,
                                        entry.songs.size, entry.songs.size,
                                    ),
                                )
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (representative != null) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .glassTap { onSongMenu(representative) }
                            .testTag("${entry.key}_menu"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            CupertinoMoreIcon,
                            contentDescription = stringResource(R.string.more_options),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryPlaylistRow(
    playlist: Playlist,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.liquidStretch()
            .fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            // Long-press-drag into the playlist menu (ContextDrag.kt).
            .longPressDragMenu(
                longClickLabel = stringResource(R.string.playlist_options),
                onClick = { onOpenPlaylist(playlist) },
                onOpenMenu = { onPlaylistMenu(playlist) },
            )
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .testTag("playlist_${playlist.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (playlist.songs.isNotEmpty()) {
            Artwork(playlist.songs.first(), Modifier.size(56.dp), corner = 16, requestPx = 192)
        } else {
            Box(
                Modifier.size(56.dp).clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(playlist.name, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.library_playlist_kind) + " \u00b7 " +
                        pluralStringResource(R.plurals.songs_count_plurals, playlist.songs.size, playlist.songs.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PlaylistSourceBadge(playlist.origin)
            }
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .glassTap { onPlaylistMenu(playlist) }
                .testTag("playlist_menu_${playlist.id}"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                CupertinoMoreIcon,
                contentDescription = stringResource(R.string.playlist_options),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Source mark for imported playlists (YT Music/Spotify/Apple Music). */
@Composable
fun PlaylistSourceBadge(origin: String) {
    val (icon, label, tint) = when (origin.uppercase()) {
        "YOUTUBE_MUSIC", "YOUTUBE", "YTMUSIC" ->
            Triple(SimpleIcons.Youtubemusic, "YouTube Music", Color(0xFFFF0000))
        "SPOTIFY" -> Triple(SimpleIcons.Spotify, "Spotify", Color(0xFF1DB954))
        "APPLE_MUSIC", "APPLE" -> Triple(SimpleIcons.Applemusic, "Apple Music", Color(0xFFFA243C))
        else -> return
    }
    Spacer(Modifier.width(8.dp))
    Row(
        Modifier.clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag("playlist_source_${origin.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun LibraryEntry(icon: ImageVector, title: String, count: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.liquidStretch()
            .fillMaxWidth()
            .glassTap { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.songs_count_plurals, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            CupertinoChevronRightIcon, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun SongListScreen(
    title: String,
    songs: List<Song>,
    vm: AppViewModel,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit = {},
    playlist: Playlist? = null,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    onArtistClick: (Song) -> Unit = {},
) {
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val currentSongId by remember(vm) {
        vm.playerState.map { it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val reduceMotion = LocalReduceMotion.current
    val wideLandscape = LocalWideLandscape.current
    var sort by rememberSaveable { mutableStateOf("recent") }
    var showRename by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var renameText by rememberSaveable(playlist?.id) { mutableStateOf(playlist?.name.orEmpty()) }
    val sorted = remember(songs, sort) {
        when (sort) {
            "title" -> songs.sortedBy { it.title.lowercase() }
            "artist" -> songs.sortedBy { it.artist.lowercase() }
            else -> songs
        }
    }
    Column(Modifier.fillMaxSize().testTag("song_list_screen")) {
        // Header: back + artwork + title column + menu only. Actions live
        // on their own row below — packing Rename/Delete/Play beside a
        // weight(1f) title column starved it to a few dp on phones and
        // wrapped every word vertically (verdict HP 2026-12-29).
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.liquidStretch().testTag("song_list_back")) {
                Icon(CupertinoBackIcon, contentDescription = stringResource(R.string.back))
            }
            songs.firstOrNull { it.artworkUrl.isNotBlank() }?.let { coverSong ->
                Artwork(coverSong, Modifier.size(64.dp), corner = 12, requestPx = 192)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("song_list_title"),
                )
                Text(
                    pluralStringResource(R.plurals.songs_count_plurals, songs.size, songs.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("song_list_count"),
                )
                ImportedPlaylistSourceBadge(playlist)
            }
            if (playlist != null) {
                IconButton(
                    onClick = { onPlaylistMenu(playlist) },
                    modifier = Modifier.liquidStretch().testTag("playlist_detail_menu"),
                ) {
                    Icon(
                        CupertinoMoreIcon,
                        contentDescription = stringResource(R.string.playlist_options),
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (songs.isNotEmpty()) {
                Button(onClick = { vm.play(sorted, 0) }, modifier = Modifier.liquidStretch().testTag("song_list_play")) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.play), maxLines = 1)
                }
                OutlinedButton(
                    onClick = { vm.play(sorted.shuffled(), 0) },
                    modifier = Modifier.liquidStretch().testTag("song_list_shuffle"),
                ) {
                    Text(stringResource(R.string.shuffle), maxLines = 1)
                }
            }
            if (playlist != null) {
                TextButton(onClick = { showRename = true }, modifier = Modifier.liquidStretch().testTag("playlist_rename")) {
                    Text(stringResource(R.string.rename), maxLines = 1)
                }
                TextButton(onClick = { showDelete = true }, modifier = Modifier.liquidStretch().testTag("playlist_delete")) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = sort == "recent", onClick = { sort = "recent" },
                label = { Text(stringResource(R.string.sort_recent)) }, modifier = Modifier.liquidStretch())
            FilterChip(selected = sort == "title", onClick = { sort = "title" },
                label = { Text(stringResource(R.string.sort_title)) }, modifier = Modifier.liquidStretch())
            FilterChip(selected = sort == "artist", onClick = { sort = "artist" },
                label = { Text(stringResource(R.string.sort_artist)) }, modifier = Modifier.liquidStretch())
        }
        Spacer(Modifier.height(8.dp))
        if (songs.isEmpty()) {
            EmptyState(title, stringResource(R.string.library_empty))
        } else {
            // Wide landscape: 2-column song grid (same SongRow and
            // play index); portrait single list unchanged.
            val songColumns = adaptiveColumns(wideLandscape)
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 8.dp, end = 8.dp,
                    bottom = bottomPadding.calculateBottomPadding() + 24.dp,
                ),
            ) {
                itemsIndexed(
                    sorted.chunked(songColumns),
                    key = { _, row -> row.joinToString("+") { it.id } },
                    contentType = { _, _ -> "song_row_chunk" },
                ) { rowIndex, rowSongs ->
                    Row(
                        modifier = detailAnimateItem(reduceMotion),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowSongs.forEachIndexed { columnIndex, song ->
                            val index = rowIndex * songColumns + columnIndex
                            SongRow(
                                modifier = Modifier.weight(1f),
                                song = song,
                                isCurrent = currentSongId == song.id,
                                isFavorite = favorites.any { it.id == song.id },
                                isDownloaded = downloads.any { it.id == song.id },
                                onClick = { vm.play(sorted, index) },
                                onMore = { onSongMenu(song) },
                                onArtistClick = { onArtistClick(song) },
                            )
                        }
                        repeat(songColumns - rowSongs.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showRename && playlist != null) {
        GlassAlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(
                    value = renameText, onValueChange = { renameText = it },
                    label = { Text(stringResource(R.string.playlist_name)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) vm.library.renamePlaylist(playlist.id, renameText.trim())
                    showRename = false
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (showDelete && playlist != null) {
        GlassAlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.playlist_delete_title)) },
            text = { Text(stringResource(R.string.playlist_delete_body, playlist.name)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.library.deletePlaylist(playlist.id)
                    showDelete = false
                    onBack()
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
