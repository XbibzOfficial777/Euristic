package com.app.euristic.ui

import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.app.euristic.R
import com.app.euristic.auth.AccountState
import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.HomeEntry
import com.app.euristic.data.HomeFeedFixture
import com.app.euristic.data.HomeFeedLogic
import com.app.euristic.data.HomeFeedRepository
import com.app.euristic.data.HomeFeedState
import com.app.euristic.data.HomeLocalInputs
import com.app.euristic.data.ImportSource
import com.app.euristic.data.ListeningStats
import com.app.euristic.data.Playlist
import com.app.euristic.data.Song
import com.app.euristic.data.formatDuration
import com.app.euristic.data.playlistOriginSource
import com.app.euristic.data.toOrigin
import com.app.euristic.util.isOnline
import compose.icons.LucideIcons
import compose.icons.lucideicons.Download
import compose.icons.lucideicons.ListMusic
import compose.icons.lucideicons.Play
import compose.icons.lucideicons.Plus
import compose.icons.lucideicons.Sparkles
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Rich Beranda (video referensi 4): tanggal + Acak, streak, Selera kamu,
 * Belum selesai, Milik kamu, Kenalan baru, Racikan pendengar, Rilis baru
 * untuk kamu, Rekomendasi YouTube, Cover dan remix, Dengarkan bersama,
 * Album untuk kamu, Mirip dengan <artis>. Local sections render
 * instantly from library flows; remote sections arrive in stages from
 * [HomeFeedRepository] (disk cache first) and never block startup.
 */
private data class HomePlayerUi(
    val current: Song? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val streamDurationMs: Long = 0L,
    val queueSource: String = "",
)

@Composable
internal fun RichHomeScreen(
    vm: AppViewModel,
    onOpenPlaylist: (Playlist) -> Unit,
    onSongMenu: (Song) -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    fixtureStreakSheet: Boolean = false,
    fixtureStreak: StreakStats? = null,
    // Debug fixture only (home-rich): fully populated Beranda, offline.
    fixtureHomeRich: Boolean = false,
    // Optional browse-page navigation (artist/album/playlist). When null,
    // tapping a card fetches and plays it, which is always available.
    onOpenBrowseEntry: ((BrowseEntry) -> Unit)? = null,
    onPlaylistMenu: ((Playlist) -> Unit)? = null,
    // Long-press menus for entry/taste/streak cards, hosted by Root
    // above the navbar like the song/playlist menus.
    onCardMenu: (HomeCardMenu) -> Unit = {},
    menuBridge: HomeMenuBridge? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bridge = remember(menuBridge) { menuBridge ?: HomeMenuBridge() }
    val fixture = remember(fixtureHomeRich) {
        if (fixtureHomeRich) HomeFeedFixture.build() else null
    }
    val historyFlow by vm.library.history.collectAsStateWithLifecycle()
    val favoritesFlow by vm.library.favorites.collectAsStateWithLifecycle()
    val downloadsFlow by vm.library.downloads.collectAsStateWithLifecycle()
    val playlistsFlow by vm.library.playlists.collectAsStateWithLifecycle()
    val localFlow by vm.localSongs.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Narrow projection, position bucketed to whole seconds: collecting
    // the whole PlayerState recomposed all of Beranda (inside the
    // recorded backdrop layer, so every glass surface re-blurred) on
    // every 500ms position tick while playing. The resume card only
    // displays mm:ss, so 1s granularity is exact.
    val playerState by remember(vm) {
        vm.playerState.map { state ->
            HomePlayerUi(
                current = state.current,
                isPlaying = state.isPlaying,
                positionMs = state.positionMs / 1_000L * 1_000L,
                durationMs = state.durationMs,
                streamDurationMs = state.streamDurationMs,
                queueSource = state.queueSource,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = HomePlayerUi())
    val currentSongId by remember(vm) {
        vm.playerState.map { it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    val inputs = fixture?.inputs ?: HomeLocalInputs(
        history = historyFlow,
        favorites = favoritesFlow,
        downloads = downloadsFlow,
        local = localFlow,
        playlists = playlistsFlow,
    )
    var feed by remember(fixture) {
        mutableStateOf(fixture?.feed ?: HomeFeedState(loading = true))
    }
    var reloadKey by rememberSaveable { mutableIntStateOf(0) }
    val hasLocal = inputs.history.isNotEmpty() || inputs.favorites.isNotEmpty()
    var seededWithLocal by rememberSaveable { mutableStateOf(false) }
    var feedEffectRuns by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(fixture, reloadKey, hasLocal) {
        if (fixture != null) return@LaunchedEffect
        feedEffectRuns++
        // No artificial wait: cache renders instantly, sections
        // stream in progressively (skeleton verdict 2026-12-30).
        delay(0)
        val snapshot = HomeLocalInputs(
            history = vm.library.history.value,
            favorites = vm.library.favorites.value,
            downloads = vm.library.downloads.value,
            local = vm.localSongs.value,
            playlists = vm.library.playlists.value,
        )
        val snapshotHasLocal = snapshot.history.isNotEmpty() ||
            snapshot.favorites.isNotEmpty()
        if (seededWithLocal && reloadKey == 0) return@LaunchedEffect
        if (snapshotHasLocal) seededWithLocal = true
        HomeFeedRepository(context, vm.innerTube).load(
            inputs = snapshot,
            online = context.isOnline(),
            // A later run means local data arrived after a seedless
            // first load: refresh past cache so personal sections seed
            // from real history. First run stays cache-first.
            force = reloadKey > 0 || (feedEffectRuns > 1 && snapshotHasLocal),
        ) { state -> feed = state }
    }

    val pools = remember(inputs, feed.kenalan) {
        HomeFeedLogic.tastePools(inputs, feed.kenalan)
    }
    var tasteMode by rememberSaveable { mutableIntStateOf(1) } // 0 Akrab 1 Campur 2 Baru
    val tasteSongs = when (tasteMode) {
        0 -> pools.familiar
        2 -> pools.fresh
        else -> pools.mixed
    }

    var showStreakSheet by rememberSaveable(fixtureStreakSheet, fixtureStreak) {
        mutableStateOf(fixtureStreakSheet || fixtureStreak != null)
    }
    var busyEntryId by remember { mutableStateOf<String?>(null) }
    // Root-hosted card menu callbacks into this screen's state.
    androidx.compose.runtime.SideEffect {
        bridge.selectTaste = { tasteMode = it }
        bridge.tasteMode = { tasteMode }
        bridge.openStreakSheet = { showStreakSheet = true }
        bridge.setBusyEntry = { busyEntryId = it }
    }
    val streakState by vm.library.streak.collectAsStateWithLifecycle()
    val realStreak = remember(historyFlow, streakState) {
        val summary = ListeningStats.streakSummary(
            historyFlow, streakState, ZoneId.systemDefault(), LocalDate.now(),
        )
        StreakStats(
            current = summary.current,
            longest = summary.longest,
            musicDays = summary.musicDays,
            recoveryLeft = summary.recoveryTokens,
            listenedToday = summary.listenedToday,
            daysSinceLastListen = summary.daysSinceLastListen,
        )
    }
    val streak = fixtureStreak
        ?: if (fixture != null) {
            StreakStats(
                current = 17, longest = 17, musicDays = 17,
                recoveryLeft = 1, listenedToday = true, daysSinceLastListen = 0,
            )
        } else {
            realStreak
        }
    val storedAccountName = remember(vm) {
        AccountState.snapshot(vm.secureStore)
            .firstOrNull { it.accountName.isNotBlank() }?.accountName.orEmpty()
    }
    val accountName = fixture?.accountName ?: storedAccountName

    // Fetch an entry's songs once, then run [onSongs]. Shared by tap
    // play and every entry-menu action (acak/antrean/simpan/unduh).
    fun fetchEntrySongs(entry: HomeEntry, onSongs: (List<Song>) -> Unit) {
        if (fixture != null || busyEntryId != null) return
        busyEntryId = entry.id
        scope.launch {
            val songs = runCatching {
                when {
                    entry.seedSongId.isNotBlank() ->
                        vm.innerTube.radio(entry.seedSongId).items
                    entry.kind == BrowseEntry.Kind.ALBUM ->
                        vm.innerTube.album(entry.id).songs
                    entry.kind == BrowseEntry.Kind.ARTIST ->
                        vm.innerTube.artist(entry.id).topSongs
                    entry.kind == BrowseEntry.Kind.PODCAST ->
                        vm.innerTube.podcast(entry.id).episodes
                    else -> vm.innerTube.playlistSongs(entry.id)
                }
            }.getOrDefault(emptyList())
            busyEntryId = null
            if (songs.isEmpty()) {
                vm.showMessageRes(R.string.home_error)
            } else {
                onSongs(songs)
            }
        }
    }

    fun playEntry(entry: HomeEntry) = fetchEntrySongs(entry) { songs ->
        vm.play(songs, 0)
    }

    fun openEntry(entry: HomeEntry) {
        val opener = onOpenBrowseEntry
        // Artist/podcast cards open their pages; album/playlist cards
        // keep fetch-and-play (their detail pages do not exist yet).
        if (opener != null &&
            (entry.kind == BrowseEntry.Kind.ARTIST ||
                entry.kind == BrowseEntry.Kind.PODCAST) &&
            entry.seedSongId.isBlank()
        ) {
            opener(entry.toBrowseEntry())
        } else {
            playEntry(entry)
        }
    }

    val resume = if (fixture != null) {
        fixture.resumeSong to true
    } else {
        HomeFeedLogic.resumeCandidate(
            current = playerState.current,
            positionMs = playerState.positionMs,
            durationMs = maxOf(playerState.durationMs, playerState.streamDurationMs),
            history = inputs.history,
        )
    }
    val resumeFrom = fixture?.resumeFrom
        ?: HomeFeedLogic.humanQueueSource(playerState.queueSource)
    val resumePosition = fixture?.resumePositionMs ?: playerState.positionMs
    val resumeDuration = resume?.first?.durationMs ?: 0L

    val listState = rememberLazyListState()
    val collapse = rememberCollapseFraction(listState)
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("home_screen"),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 16.dp,
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // ---- Judul besar (logo+Euristic + Acak anchored di atas) ----
        item(key = "header") {
            // Landscape height is scarce: compact title, no 44dp gap
            // pushing taste tiles under the collapsing bar.
            val wideLandscape = LocalWideLandscape.current
            Column {
                Spacer(Modifier.height(if (wideLandscape) 52.dp else 44.dp))
                Text(
                    stringResource(R.string.tab_home),
                    style = if (wideLandscape) {
                        MaterialTheme.typography.headlineLarge
                    } else {
                        MaterialTheme.typography.displayMedium
                    },
                    modifier = Modifier.collapsingBigTitle(collapse),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (settings.showStreak) {
            item(key = "streak") {
                StreakCard(
                    streak = streak,
                    animate = settings.streakAnimation,
                    onClick = { showStreakSheet = true },
                    onLongClick = { onCardMenu(HomeCardMenu.Streak(streak.current)) },
                )
            }
        }

        if (feed.offline && fixture == null) {
            item(key = "offline") {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedRectangle(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("home_offline_note"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.home_offline_note),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { reloadKey++ },
                        modifier = Modifier.pressStretch().testTag("home_retry"),
                    ) { Text(stringResource(R.string.retry)) }
                }
            }
        }

        // ---- Selera kamu ----
        item(key = "taste") {
            Column(Modifier.testTag("home_taste")) {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_taste_eyebrow),
                    title = stringResource(R.string.home_taste_title),
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    // All three tiles share one height/top edge
                    // (verdict 2027-01-01 landscape: selected tile
                    // rose above its neighbours).
                    verticalAlignment = Alignment.Top,
                ) {
                    val tiles = listOf(
                        Triple(R.string.home_taste_familiar, pools.familiar, 0),
                        Triple(R.string.home_taste_mix, pools.mixed, 1),
                        Triple(R.string.home_taste_new, pools.fresh, 2),
                    )
                    tiles.forEach { (labelRes, songs, mode) ->
                        val selected = tasteMode == mode
                        Column(
                            Modifier.pressStretch().weight(1f)
                                // One height for selected and idle:
                                // aligned tops, and the shorter row
                                // lifts the list header + play-all
                                // button clear of the mini-player.
                                .height(92.dp)
                                .clip(RoundedRectangle(20.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.surfaceContainer,
                                )
                                .longPressDragMenu(
                                    longClickLabel = stringResource(
                                        R.string.more_options,
                                    ),
                                    onClick = { tasteMode = mode },
                                    onOpenMenu = { onCardMenu(HomeCardMenu.Taste(mode, songs)) },
                                )
                                .padding(14.dp)
                                .testTag("home_taste_tile_$mode"),
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.size(20.dp)
                                        .align(Alignment.End),
                                )
                                Spacer(Modifier.weight(1f))
                            }
                            Text(
                                stringResource(labelRes),
                                color = if (selected) MaterialTheme.colorScheme.onSecondary else TonalInk,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                pluralStringResource(
                                    R.plurals.songs_count_plurals, songs.size, songs.size,
                                ),
                                color = if (selected) {
                                    Color.Black.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (tasteSongs.isEmpty()) {
                    HomeEmptyRow()
                } else {
                    HomeSongListCard(
                        songs = tasteSongs,
                        headerTitle = stringResource(
                            when (tasteMode) {
                                0 -> R.string.home_taste_familiar_list
                                2 -> R.string.home_taste_new_list
                                else -> R.string.home_taste_mix_list
                            },
                        ),
                        headerSubtitle = pluralStringResource(
                            R.plurals.songs_count_plurals,
                            tasteSongs.size, tasteSongs.size,
                        ),
                        currentSongId = currentSongId,
                        testTag = "home_taste_list",
                        onPlayAll = {
                            if (fixture == null) vm.play(tasteSongs, 0)
                        },
                        onSong = { index ->
                            if (fixture == null) vm.play(tasteSongs, index)
                        },
                        onSongMenu = onSongMenu,
                    )
                }
            }
        }

        // ---- Belum selesai ----
        if (resume != null) {
            item(key = "resume") {
                val (song, midPlay) = resume
                Column(Modifier.testTag("home_resume")) {
                    HomeSectionHeader(
                        eyebrow = stringResource(R.string.home_resume_eyebrow),
                        title = stringResource(R.string.home_resume_title),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.pressStretch().fillMaxWidth()
                            .clip(RoundedRectangle(20.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .longPressDragMenu(
                                longClickLabel = stringResource(
                                    R.string.more_options,
                                ),
                                onClick = {
                                    if (fixture == null) {
                                        if (midPlay &&
                                            playerState.current?.id == song.id
                                        ) {
                                            vm.player.togglePlayPause()
                                        } else {
                                            vm.playSong(song)
                                        }
                                    }
                                },
                                onOpenMenu = { onSongMenu(song) },
                            )
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HomeArtwork(
                            url = song.artworkUrl, title = song.title,
                            modifier = Modifier.size(56.dp), corner = 12,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                song.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                when {
                                    resumeFrom.isNotBlank() -> stringResource(
                                        R.string.home_resume_from, resumeFrom,
                                    )
                                    midPlay -> song.artist
                                    else -> stringResource(R.string.home_resume_last)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (midPlay && resumeDuration > 0) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = {
                                        (resumePosition.toFloat() / resumeDuration)
                                            .coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth().height(4.dp)
                                        .clip(Capsule())
                                        .testTag("home_resume_progress"),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${formatDuration(resumePosition)} / " +
                                        formatDuration(resumeDuration),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier.size(48.dp).clip(CircleShape)
                                .background(TonalCopper),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (midPlay && playerState.isPlaying) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = stringResource(
                                    if (midPlay && playerState.isPlaying) {
                                        R.string.pause
                                    } else {
                                        R.string.play
                                    },
                                ),
                                tint = TonalOnCopper,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            }
        }

        // ---- Milik kamu ----
        if (inputs.playlists.isNotEmpty()) {
            item(key = "mine") {
                val hasAccountPlaylists = inputs.playlists.any {
                    playlistOriginSource(it.origin) != null
                }
                Column(Modifier.testTag("home_mine")) {
                    HomeSectionHeader(
                        eyebrow = if (hasAccountPlaylists && accountName.isNotBlank()) {
                            stringResource(R.string.home_mine_eyebrow_account, accountName)
                        } else {
                            stringResource(R.string.home_mine_eyebrow_local)
                        },
                        title = stringResource(R.string.home_mine_title),
                        showChevron = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(inputs.playlists, key = { it.id }, contentType = { "home_playlist" }) { playlist ->
                            val owner = when {
                                playlistOriginSource(playlist.origin) != null &&
                                    accountName.isNotBlank() -> accountName
                                playlistOriginSource(playlist.origin) != null ->
                                    playlistOriginSource(playlist.origin)?.name.orEmpty()
                                else -> ""
                            }
                            val count = pluralStringResource(
                                R.plurals.songs_count_plurals,
                                playlist.songs.size, playlist.songs.size,
                            )
                            HomePlaylistCard(
                                playlist = playlist,
                                subtitle = if (owner.isNotBlank()) {
                                    "$owner \u2022 $count"
                                } else {
                                    count
                                },
                                onClick = { onOpenPlaylist(playlist) },
                                onLongClick = { onPlaylistMenu?.invoke(playlist) },
                            )
                        }
                    }
                }
            }
        }

        // ---- Kenalan baru ----
        item(key = "kenalan") {
            Column(Modifier.testTag("home_kenalan")) {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_kenalan_eyebrow),
                    title = stringResource(R.string.home_kenalan_title),
                    onPlayAll = if (feed.kenalan.isNotEmpty()) {
                        { if (fixture == null) vm.play(feed.kenalan, 0) }
                    } else {
                        null
                    },
                )
                Spacer(Modifier.height(10.dp))
                when {
                    feed.kenalan.isNotEmpty() -> HomeSongListCard(
                        songs = feed.kenalan,
                        headerTitle = feed.kenalan.first().title,
                        headerSubtitle = stringResource(R.string.home_kenalan_connected),
                        headerArtworkUrl = feed.kenalan.first().artworkUrl,
                        currentSongId = currentSongId,
                        testTag = "home_kenalan_list",
                        initialVisible = 5,
                        onPlayAll = {
                            if (fixture == null) vm.play(feed.kenalan, 0)
                        },
                        onSong = { index ->
                            if (fixture == null) vm.play(feed.kenalan, index)
                        },
                        onSongMenu = onSongMenu,
                    )
                    feed.loading -> HomeSkeletonRow()
                    else -> HomeEmptyRow()
                }
            }
        }

        // ---- Racikan pendengar ----
        item(key = "racikan") {
            Column(Modifier.testTag("home_racikan")) {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_racikan_eyebrow),
                    title = stringResource(R.string.home_racikan_title),
                )
                Spacer(Modifier.height(10.dp))
                when {
                    feed.racikan.isNotEmpty() -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(feed.racikan, key = { it.id }, contentType = { "home_entry" }) { entry ->
                            HomeEntryCard(
                                entry = entry,
                                width = 160.dp,
                                busy = busyEntryId == entry.id,
                                onClick = { openEntry(entry) },
                                onPlay = { playEntry(entry) },
                                onLongClick = { onCardMenu(HomeCardMenu.Entry(entry)) },
                            )
                        }
                    }
                    feed.loading -> HomeSkeletonRow()
                    else -> HomeEmptyRow()
                }
            }
        }

        // ---- Rilis baru untuk kamu ----
        item(key = "rilis") {
            Column(Modifier.testTag("home_rilis")) {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_rilis_eyebrow),
                    title = stringResource(R.string.home_rilis_title),
                    showChevron = true,
                )
                Spacer(Modifier.height(10.dp))
                when {
                    feed.rilis.isNotEmpty() -> HomeEntryListCard(
                        entries = feed.rilis,
                        busyEntryId = busyEntryId,
                        testTag = "home_rilis_list",
                        onEntry = { openEntry(it) },
                        onEntryMenu = { onCardMenu(HomeCardMenu.Entry(it)) },
                    )
                    feed.loading -> HomeSkeletonRow()
                    else -> HomeEmptyRow()
                }
            }
        }

        // ---- Rekomendasi YouTube (shelf asli FEmusic_home) ----
        if (feed.youtubeSections.isNotEmpty()) {
            item(key = "youtube-header") {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_youtube_eyebrow),
                    title = stringResource(R.string.home_youtube_title),
                )
            }
            itemsIndexed(
                feed.youtubeSections,
                key = { index, section -> "yt-$index-${section.title}" },
                contentType = { _, _ -> "home_yt_section" },
            ) { _, section ->
                Column(Modifier.testTag("home_youtube_section")) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            localizedShelfTitle(section.title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                                .testTag("home_youtube_section_title"),
                            // Wrap, never "Dengarkan b..." (verdict
                            // 2026-12-28): two lines at most.
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = {
                                if (fixture == null) vm.play(section.songs, 0)
                            },
                            modifier = Modifier.pressStretch(),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.play),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(section.songs, key = { _, song -> song.id }, contentType = { _, _ -> "song_card" }) { index, song ->
                            SongCard(
                                song,
                                isCurrent = currentSongId == song.id,
                                modifier = detailAnimateItem(settings.reduceMotion),
                                onLongClick = { onSongMenu(song) },
                            ) {
                                if (fixture == null) vm.play(section.songs, index)
                            }
                        }
                    }
                }
            }
        }

        // ---- Dengarkan bersama (stasiun) ----
        item(key = "stations") {
            Column(Modifier.testTag("home_stations")) {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_station_eyebrow),
                    title = stringResource(R.string.home_station_title),
                    onPlayAll = feed.stations.firstOrNull()?.let { first ->
                        { playEntry(first) }
                    },
                )
                Spacer(Modifier.height(10.dp))
                when {
                    feed.stations.isNotEmpty() -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(feed.stations, key = { it.id }, contentType = { "home_station" }) { entry ->
                            Column(
                                Modifier.pressStretch().width(300.dp)
                                    .clip(RoundedRectangle(16.dp))
                                    .longPressDragMenu(
                                        longClickLabel = stringResource(
                                            R.string.playlist_options,
                                        ),
                                        onClick = { playEntry(entry) },
                                        onOpenMenu = { onCardMenu(HomeCardMenu.Entry(entry)) },
                                    )
                                    .testTag("home_station_${entry.id}"),
                            ) {
                                Box {
                                    HomeArtwork(
                                        url = entry.artworkUrl,
                                        title = entry.title,
                                        modifier = Modifier.fillMaxWidth()
                                            .aspectRatio(16f / 9f),
                                        corner = 16, requestPx = 384,
                                    )
                                    if (busyEntryId == entry.id) {
                                        CircularProgressIndicator(
                                            Modifier.align(Alignment.Center)
                                                .size(36.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    stringResource(
                                        R.string.home_station_name, entry.title,
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    entry.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    feed.loading -> HomeSkeletonRow()
                    else -> HomeEmptyRow()
                }
            }
        }

        // ---- Cover dan remix ----
        item(key = "cover") {
            Column(Modifier.testTag("home_cover")) {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_cover_eyebrow),
                    title = stringResource(R.string.home_cover_title),
                    onPlayAll = if (feed.cover.isNotEmpty()) {
                        { if (fixture == null) vm.play(feed.cover, 0) }
                    } else {
                        null
                    },
                )
                Spacer(Modifier.height(10.dp))
                when {
                    feed.cover.isNotEmpty() -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(feed.cover, key = { _, song -> song.id }, contentType = { _, _ -> "song_card" }) { index, song ->
                            SongCard(
                                song,
                                isCurrent = currentSongId == song.id,
                                modifier = detailAnimateItem(settings.reduceMotion),
                                onLongClick = { onSongMenu(song) },
                            ) {
                                if (fixture == null) vm.play(feed.cover, index)
                            }
                        }
                    }
                    feed.loading -> HomeSkeletonRow()
                    else -> HomeEmptyRow()
                }
            }
        }

        // ---- Album untuk kamu ----
        item(key = "albums") {
            Column(Modifier.testTag("home_albums")) {
                HomeSectionHeader(
                    eyebrow = stringResource(R.string.home_rilis_eyebrow),
                    title = stringResource(R.string.home_album_title),
                )
                Spacer(Modifier.height(10.dp))
                when {
                    feed.albums.isNotEmpty() -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(feed.albums, key = { it.id }, contentType = { "home_entry" }) { entry ->
                            HomeEntryCard(
                                entry = entry,
                                width = 160.dp,
                                busy = busyEntryId == entry.id,
                                onClick = { openEntry(entry) },
                                onPlay = { playEntry(entry) },
                                onLongClick = { onCardMenu(HomeCardMenu.Entry(entry)) },
                            )
                        }
                    }
                    feed.loading -> HomeSkeletonRow()
                    else -> HomeEmptyRow()
                }
            }
        }

        // ---- Mirip dengan <artis> ----
        if (feed.similar.isNotEmpty() || feed.loading) {
            item(key = "similar") {
                Column(Modifier.testTag("home_similar")) {
                    HomeSectionHeader(
                        eyebrow = stringResource(R.string.home_similar_eyebrow),
                        title = feed.similarArtist.ifBlank {
                            stringResource(R.string.home_similar_eyebrow)
                        },
                        showChevron = feed.similarArtist.isNotBlank(),
                    )
                    Spacer(Modifier.height(10.dp))
                    if (feed.similar.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(feed.similar, key = { it.id }, contentType = { "home_entry" }) { entry ->
                                HomeEntryCard(
                                    entry = entry,
                                    width = 148.dp,
                                    busy = busyEntryId == entry.id,
                                    onClick = { openEntry(entry) },
                                    onPlay = { playEntry(entry) },
                                    onLongClick = { onCardMenu(HomeCardMenu.Entry(entry)) },
                                )
                            }
                        }
                    } else {
                        HomeSkeletonRow()
                    }
                }
            }
        }
    }


    CollapsingTopBar(
        fraction = collapse,
        smallTitle = stringResource(R.string.tab_home),
        testTag = "home_small_title",
        leading = {
            // User-supplied logo + app name, anchored (ref10); the name
            // fades as the small centred title takes over.
            Row(
                Modifier.testTag("home_brand"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Logo pojok = icon aplikasi terpilih (default E user,
                // alternatif ikut pilihan), sinkron realtime via settings.
                val iconVariant = com.app.euristic.util.AppIcon.byId(settings.appIconId)
                Box(
                    Modifier.size(28.dp)
                        .clip(RoundedRectangle(8.dp))
                        .background(
                            Color.Black,
                        )
                        .testTag("home_brand_logo"),
                ) {
                    Image(
                        painter = painterResource(iconVariant.previewRes),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = 1f - collapse.value },
                )
            }
        },
        trailing = {
            Surface(
                shape = Capsule(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.pressStretch()
                    .clip(Capsule())
                    .pressTap {
                        val pool = (pools.mixed + feed.kenalan)
                            .distinctBy { it.id }
                        if (pool.isEmpty()) {
                            vm.showMessageRes(R.string.home_shuffle_empty)
                        } else if (fixture == null) {
                            vm.play(pool.shuffled(), 0)
                        }
                    }
                    .testTag("home_shuffle"),
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.Shuffle, contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        stringResource(R.string.home_shuffle),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        },
    )
    }

    if (showStreakSheet) {
        StreakSheet(vm = vm, streak = streak, onDismiss = { showStreakSheet = false })
    }
}

@Composable
private fun HomeSectionHeader(
    eyebrow: String,
    title: String,
    showChevron: Boolean = false,
    onPlayAll: (() -> Unit)? = null,
) {
    Column {
        Text(
            eyebrow,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Title + chevron share the weighted slot; the old layout
            // gave the title weight(1f, fill=false) AND a weight(1f)
            // spacer, so the title only ever got half the row and
            // truncated to "Dengarkan b..." / "Cover dan re..."
            // (verdict 2026-12-28). Now it gets the full remaining
            // width and wraps to a second line instead of cutting.
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (showChevron) {
                    Icon(
                        CupertinoChevronRightIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            if (onPlayAll != null) {
                IconButton(
                    onClick = onPlayAll,
                    modifier = Modifier.pressStretch().size(40.dp),
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.play),
                    )
                }
            }
        }
    }
}

/** Artwork with decode-size cap + thumbnail URL downsampling. */
@Composable
private fun HomeArtwork(
    url: String,
    title: String,
    modifier: Modifier = Modifier,
    corner: Int = 14,
    // Rows are 44-56dp: 192px covers 3x. Wide cards pass 512. The old
    // fixed 384 decoded 4x a row's pixels for every Beranda cover.
    requestPx: Int = 192,
) {
    val context = LocalContext.current
    // Placeholder painter, not a background fill: the surfaceVariant
    // rect was drawn under every loaded cover on every scroll frame
    // (same fix Artwork already had; Home tiles are the densest).
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant
    val placeholder = remember(placeholderColor) {
        androidx.compose.ui.graphics.painter.ColorPainter(placeholderColor)
    }
    Box(
        modifier = modifier
            .clip(RoundedRectangle(corner.dp))
            .then(
                if (url.isBlank()) Modifier.background(placeholderColor)
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = remember(url, requestPx) {
                    ImageRequest.Builder(context)
                        .data(HomeFeedLogic.resizedArtworkUrl(url, requestPx))
                        .size(requestPx, requestPx)
                        .build()
                },
                placeholder = placeholder,
                error = placeholder,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                Icons.Rounded.MusicNote, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun HomeSongListCard(
    songs: List<Song>,
    headerTitle: String,
    headerSubtitle: String,
    headerArtworkUrl: String = "",
    currentSongId: String?,
    testTag: String,
    initialVisible: Int = 5,
    onPlayAll: () -> Unit,
    onSong: (Int) -> Unit,
    onSongMenu: (Song) -> Unit,
) {
    var expanded by rememberSaveable(testTag, songs.size) { mutableStateOf(false) }
    val visible = if (expanded) songs else songs.take(initialVisible)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedRectangle(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(vertical = 8.dp)
            .testTag(testTag),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (headerArtworkUrl.isNotBlank()) {
                HomeArtwork(
                    url = headerArtworkUrl, title = headerTitle,
                    modifier = Modifier.size(52.dp), corner = 10,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    headerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    headerSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(TonalCopper)
                    .pressTap { onPlayAll() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.play),
                    tint = TonalOnCopper,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        visible.forEachIndexed { index, song ->
            Row(
                Modifier.pressStretch().fillMaxWidth()
                    .clip(RoundedRectangle(14.dp))
                    // Long-press-drag into the song menu (ContextDrag.kt).
                    .longPressDragMenu(
                        longClickLabel = stringResource(R.string.more_options),
                        onClick = { onSong(index) },
                        onOpenMenu = { onSongMenu(song) },
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp)
                    .testTag("home_song_row_${song.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeArtwork(
                    url = song.artworkUrl, title = song.title,
                    modifier = Modifier.size(44.dp), corner = 8,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (currentSongId == song.id) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (song.durationMs > 0) {
                    Text(
                        formatDuration(song.durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(
                    onClick = { onSongMenu(song) },
                    modifier = Modifier.pressStretch().size(36.dp)
                        .testTag("home_song_more_${song.id}"),
                ) {
                    Icon(
                        CupertinoMoreIcon,
                        contentDescription = stringResource(R.string.more_options),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (songs.size > initialVisible) {
            Row(
                Modifier.fillMaxWidth()
                    .pressTap { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("${testTag}_expand"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) {
                        stringResource(R.string.home_see_less)
                    } else {
                        stringResource(R.string.home_see_all_songs, songs.size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (expanded) {
                        Icons.Rounded.KeyboardArrowUp
                    } else {
                        Icons.Rounded.KeyboardArrowDown
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HomeEntryListCard(
    entries: List<HomeEntry>,
    busyEntryId: String?,
    testTag: String,
    onEntry: (HomeEntry) -> Unit,
    onEntryMenu: (HomeEntry) -> Unit,
) {
    var expanded by rememberSaveable(testTag, entries.size) { mutableStateOf(false) }
    val visible = if (expanded) entries else entries.take(3)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedRectangle(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(vertical = 8.dp)
            .testTag(testTag),
    ) {
        visible.forEach { entry ->
            Row(
                Modifier.pressStretch().fillMaxWidth()
                    .clip(RoundedRectangle(14.dp))
                    .longPressDragMenu(
                        longClickLabel = stringResource(
                            R.string.playlist_options,
                        ),
                        onClick = { onEntry(entry) },
                        onOpenMenu = { onEntryMenu(entry) },
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp)
                    .testTag("home_entry_row_${entry.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeArtwork(
                    url = entry.artworkUrl, title = entry.title,
                    modifier = Modifier.size(48.dp), corner = 8,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        entry.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (busyEntryId == entry.id) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
        }
        if (entries.size > 3) {
            Row(
                Modifier.fillMaxWidth()
                    .pressTap { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("${testTag}_expand"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) {
                        stringResource(R.string.home_see_less)
                    } else {
                        stringResource(R.string.home_see_all_songs, entries.size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    CupertinoChevronRightIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun HomeEntryCard(
    entry: HomeEntry,
    width: Dp,
    busy: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        Modifier.pressStretch().width(width)
            .clip(RoundedRectangle(16.dp))
            // Long-press-drag into the entry menu; the round play
            // button inside keeps its own tap (it consumes the down
            // first, so the card gesture never fires from it).
            .longPressDragMenu(
                longClickLabel = stringResource(R.string.playlist_options),
                onClick = onClick,
                onOpenMenu = onLongClick,
            )
            .testTag("home_entry_card_${entry.id}"),
    ) {
        Box {
            HomeArtwork(
                url = entry.artworkUrl, title = entry.title,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                corner = 16, requestPx = 512,
            )
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp)
                    .size(44.dp).clip(CircleShape).background(TonalCopper)
                    .pressTap { onPlay() },
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.size(22.dp), strokeWidth = 2.dp, color = TonalOnCopper,
                    )
                } else {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.play),
                        tint = TonalOnCopper,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            entry.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            entry.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeSkeletonRow() {
    // Skeleton cards sized like the real cards, gentle shimmer pulse,
    // NO text: the old 3x96dp + spinner + "Memuat…" row squeezed the
    // text into vertical letters at the right edge (verdict 2026-12-28).
    val reduceMotion = LocalReduceMotion.current
    val pulse = if (reduceMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "homeSkeleton")
        transition.animateFloat(
            initialValue = 0.45f, targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                tween(900), RepeatMode.Reverse,
            ),
            label = "homeSkeletonAlpha",
        )
    }
    Row(
        // Pulse read in the layer phase: reading it in composition
        // recomposed the whole skeleton row every frame while loading.
        Modifier.fillMaxWidth()
            .graphicsLayer { alpha = pulse?.value ?: 0.7f }
            .testTag("home_section_loading"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(3) {
            Column(Modifier.weight(1f)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f)
                        .clip(RoundedRectangle(16.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainer,
                        ),
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.fillMaxWidth(0.8f).height(12.dp)
                        .clip(RoundedRectangle(6.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainer,
                        ),
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth(0.55f).height(10.dp)
                        .clip(RoundedRectangle(5.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainer,
                        ),
                )
            }
        }
    }
}

@Composable
private fun HomeEmptyRow() {
    Text(
        stringResource(R.string.home_section_empty),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("home_section_empty"),
    )
}

/**
 * Server shelf title in the app language: recognized titles map to
 * string resources (id/en/zh), unknown ones pass through verbatim.
 * See [HomeFeedLogic.shelfTitle].
 */
@Composable
private fun localizedShelfTitle(servedTitle: String): String {
    val known = remember(servedTitle) { HomeFeedLogic.shelfTitle(servedTitle) }
        ?: return servedTitle
    return when (known.key) {
        HomeFeedLogic.ShelfTitleKey.SONG_MIXES ->
            stringResource(R.string.home_shelf_song_mixes)
        HomeFeedLogic.ShelfTitleKey.TRENDING ->
            stringResource(R.string.home_shelf_trending)
        HomeFeedLogic.ShelfTitleKey.LISTEN_TOGETHER ->
            stringResource(R.string.home_station_title)
        HomeFeedLogic.ShelfTitleKey.QUICK_PICKS ->
            stringResource(R.string.home_shelf_quick_picks)
        HomeFeedLogic.ShelfTitleKey.NEW_RELEASES ->
            stringResource(R.string.home_rilis_title)
        HomeFeedLogic.ShelfTitleKey.COVERS_REMIXES ->
            stringResource(R.string.home_cover_title)
        HomeFeedLogic.ShelfTitleKey.MUSIC_VIDEOS ->
            stringResource(R.string.home_shelf_music_videos)
        HomeFeedLogic.ShelfTitleKey.NEW_MUSIC_VIDEOS ->
            stringResource(R.string.home_shelf_new_music_videos)
        HomeFeedLogic.ShelfTitleKey.ALBUMS ->
            stringResource(R.string.home_album_title)
        HomeFeedLogic.ShelfTitleKey.PLAYLISTS ->
            stringResource(R.string.home_shelf_playlists)
        HomeFeedLogic.ShelfTitleKey.COMMUNITY ->
            stringResource(R.string.home_shelf_community)
        HomeFeedLogic.ShelfTitleKey.MIXED_FOR_YOU ->
            stringResource(R.string.home_shelf_mixed_for_you)
        HomeFeedLogic.ShelfTitleKey.YOUR_MIXES ->
            stringResource(R.string.home_shelf_your_mixes)
        HomeFeedLogic.ShelfTitleKey.DISCOVER ->
            stringResource(R.string.home_shelf_discover)
        HomeFeedLogic.ShelfTitleKey.TOP_SONGS ->
            stringResource(R.string.home_shelf_top_songs)
        HomeFeedLogic.ShelfTitleKey.CHARTS ->
            stringResource(R.string.home_shelf_charts)
        HomeFeedLogic.ShelfTitleKey.KEEP_LISTENING ->
            stringResource(R.string.home_shelf_keep_listening)
        HomeFeedLogic.ShelfTitleKey.LISTEN_AGAIN ->
            stringResource(R.string.home_shelf_listen_again)
        HomeFeedLogic.ShelfTitleKey.FORGOTTEN_FAVORITES ->
            stringResource(R.string.home_shelf_forgotten)
        HomeFeedLogic.ShelfTitleKey.RECENTLY_PLAYED ->
            stringResource(R.string.home_recent)
        HomeFeedLogic.ShelfTitleKey.FROM_LIBRARY ->
            stringResource(R.string.home_shelf_from_library)
        HomeFeedLogic.ShelfTitleKey.MOOD_GENRES ->
            stringResource(R.string.home_shelf_mood_genres)
        HomeFeedLogic.ShelfTitleKey.RECOMMENDED ->
            stringResource(R.string.home_shelf_recommended)
        HomeFeedLogic.ShelfTitleKey.SIMILAR_TO ->
            stringResource(R.string.home_shelf_similar_to, known.arg)
        HomeFeedLogic.ShelfTitleKey.BECAUSE_YOU_LISTENED ->
            stringResource(R.string.home_shelf_because, known.arg)
        HomeFeedLogic.ShelfTitleKey.MORE_FROM ->
            stringResource(R.string.home_shelf_more_from, known.arg)
    }
}

private data class HomeMenuRow(
    val icon: ImageVector,
    val label: String,
    val tag: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val action: () -> Unit,
)

private data class HomeMenuCheckRow(
    val label: String,
    val checked: Boolean,
    val tag: String,
    val action: () -> Unit,
)

/**
 * Tonal context menu for Beranda cards without a song/playlist menu
 * (browse entries, taste tiles, streak): same panel, rows, spring
 * and long-press-drag-select as the song/playlist menus
 * (ContextDrag.kt), but tint glass with no backdrop blur pass, so
 * opening it costs no extra backdrop sampling. Rows are drag targets:
 * slide the still-down finger onto a row and release to run it.
 */
@Composable
private fun HomeTonalMenu(
    title: String,
    subtitle: String,
    artworkUrl: String,
    reduceMotion: Boolean,
    testTag: String,
    onDismiss: () -> Unit,
    onHeaderClick: () -> Unit,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    miniRows: List<HomeMenuRow> = emptyList(),
    checkedRows: List<HomeMenuCheckRow> = emptyList(),
    rows: List<HomeMenuRow> = emptyList(),
) {
    var appeared by remember { mutableStateOf(reduceMotion) }
    var closing by remember { mutableStateOf(false) }
    val menuScope = rememberCoroutineScope()
    fun requestClose() {
        if (reduceMotion || closing) {
            onDismiss()
            return
        }
        closing = true
        menuScope.launch {
            delay(150)
            onDismiss()
        }
    }
    LaunchedEffect(Unit) { appeared = true }
    // State read only in graphicsLayer: animation frames never
    // recompose the panel (same contract as the song menu).
    val panelScale = animateFloatAsState(
        targetValue = if (appeared && !closing) 1f else 0.82f,
        animationSpec = if (reduceMotion) {
            tween(0)
        } else {
            spring(dampingRatio = 0.82f, stiffness = 380f)
        },
        label = "homeContextScale",
    )
    val panelAlpha = animateFloatAsState(
        targetValue = if (appeared && !closing) 1f else 0f,
        animationSpec = tween(
            if (reduceMotion) 0 else 150,
            easing = FastOutSlowInEasing,
        ),
        label = "homeContextAlpha",
    )
    val dragAnchor = LocalContextDrag.current?.anchor
    val screenHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current
            .containerSize.height.toFloat()
    }
    ContextMenuOverlay(
        onDismissRequest = { requestClose() },
        scrimAlpha = { panelAlpha.value },
    ) { placement ->
        Column(
            placement
                .width(332.dp)
                .graphicsLayer {
                    // No panel alpha fade: an opaque panel that only
                    // scales can never show both screens' text at
                    // once (enter/at rest). Fade only while closing,
                    // shrinking into the origin over the scrim.
                    alpha = if (closing) panelAlpha.value else 1f
                    scaleX = panelScale.value
                    scaleY = panelScale.value
                    transformOrigin = when {
                        dragAnchor == null -> TransformOrigin(1f, 0.5f)
                        dragAnchor.y < screenHeightPx / 2f ->
                            TransformOrigin(0.5f, 0f)
                        else -> TransformOrigin(0.5f, 1f)
                    }
                }
                .tonalPanel()
                .clip(RoundedRectangle(28.dp))
                .clickable(
                    interactionSource = remember {
                        MutableInteractionSource()
                    },
                    indication = null,
                ) { }
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 10.dp)
                .contextMenuDragSelect()
                .testTag(testTag),
        ) {
            Row(
                Modifier.pressStretch().fillMaxWidth()
                    .contextDragTarget("home_menu_header") { onHeaderClick() }
                    .pressTap { onHeaderClick() }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("home_menu_header"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeArtwork(
                    url = artworkUrl, title = title,
                    modifier = Modifier.size(48.dp), corner = 12,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB9BDC2),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    CupertinoChevronRightIcon, contentDescription = null,
                    tint = Color(0xFFB9BDC2), modifier = Modifier.size(20.dp),
                )
            }
            if (onPlay != null && onShuffle != null) {
                ContextDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                    HomeMenuPlayAction(
                        LucideIcons.Play, stringResource(R.string.play),
                        "home_menu_play", Modifier.weight(1f),
                    ) { onPlay() }
                    Box(
                        Modifier.width(0.7.dp).height(30.dp)
                            .align(Alignment.CenterVertically)
                            .background(Color.White.copy(alpha = 0.10f)),
                    )
                    HomeMenuPlayAction(
                        Icons.Rounded.Shuffle,
                        stringResource(R.string.shuffle),
                        "home_menu_shuffle", Modifier.weight(1f),
                    ) { onShuffle() }
                }
            }
            if (miniRows.isNotEmpty()) {
                ContextDivider()
                Row(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    miniRows.forEach { row ->
                        ContextMiniAction(
                            row.icon, row.label, row.tag,
                            Modifier.weight(1f), enabled = row.enabled,
                        ) { row.action() }
                    }
                }
            }
            if (checkedRows.isNotEmpty() || rows.isNotEmpty()) {
                ContextDivider()
            }
            checkedRows.forEach { row ->
                ContextCheckRow(
                    row.label, row.checked, row.tag,
                    trailingIcon = LucideIcons.Sparkles,
                ) { row.action() }
            }
            rows.forEach { row ->
                ContextRow(
                    row.icon, row.label, row.tag,
                    destructive = row.destructive, enabled = row.enabled,
                ) { row.action() }
            }
        }
    }
}

/** Putar | Acak split action, mirroring the playlist menu. */
@Composable
private fun HomeMenuPlayAction(
    icon: ImageVector,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.pressStretch()
            .clip(RoundedRectangle(16.dp))
            .contextDragTarget(testTag) { onClick() }
            .pressTap { onClick() }
            .padding(horizontal = 10.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon, contentDescription = null, tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            label, color = Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** Beranda card long-press menus hoisted to Root (above the navbar). */
internal sealed interface HomeCardMenu {
    data class Entry(val entry: HomeEntry) : HomeCardMenu
    data class Taste(val mode: Int, val songs: List<Song>) : HomeCardMenu
    data class Streak(val current: Int) : HomeCardMenu
}

/**
 * Callbacks from the Root-hosted [HomeCardMenu] back into Beranda
 * state that lives inside RichHomeScreen (taste selection, streak
 * sheet, entry busy spinner). Plain vars assigned via SideEffect:
 * no recomposition, no state hoisting of the whole screen.
 */
internal class HomeMenuBridge {
    var selectTaste: (Int) -> Unit = {}
    var tasteMode: () -> Int = { 1 }
    var openStreakSheet: () -> Unit = {}
    var setBusyEntry: (String?) -> Unit = {}
}

/**
 * Entry/taste/streak context menu, rendered by RootScreen next to
 * the song/playlist menus so the panel and scrim sit above the
 * navbar/mini-player (inside the pager they would be under it).
 */
@Composable
internal fun HomeCardContextMenu(
    vm: AppViewModel,
    menu: HomeCardMenu,
    bridge: HomeMenuBridge,
    fixture: Boolean,
    onOpenBrowseEntry: (HomeEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val followedArtists by vm.followedArtists.collectAsStateWithLifecycle()
    val reduceMotion = settings.reduceMotion

    fun fetchEntrySongs(entry: HomeEntry, onSongs: (List<Song>) -> Unit) {
        if (fixture) return
        bridge.setBusyEntry(entry.id)
        scope.launch {
            val songs = runCatching {
                when {
                    entry.seedSongId.isNotBlank() ->
                        vm.innerTube.radio(entry.seedSongId).items
                    entry.kind == BrowseEntry.Kind.ALBUM ->
                        vm.innerTube.album(entry.id).songs
                    entry.kind == BrowseEntry.Kind.ARTIST ->
                        vm.innerTube.artist(entry.id).topSongs
                    entry.kind == BrowseEntry.Kind.PODCAST ->
                        vm.innerTube.podcast(entry.id).episodes
                    else -> vm.innerTube.playlistSongs(entry.id)
                }
            }.getOrDefault(emptyList())
            bridge.setBusyEntry(null)
            if (songs.isEmpty()) {
                vm.showMessageRes(R.string.home_error)
            } else {
                onSongs(songs)
            }
        }
    }

    fun openEntryFromMenu(entry: HomeEntry) {
        if ((entry.kind == BrowseEntry.Kind.ARTIST ||
                entry.kind == BrowseEntry.Kind.PODCAST) &&
            entry.seedSongId.isBlank()
        ) {
            onOpenBrowseEntry(entry)
        } else {
            fetchEntrySongs(entry) { vm.play(it, 0) }
        }
    }

    fun shareEntry(entry: HomeEntry) {
        if (fixture) return
        val url = when {
            entry.seedSongId.isNotBlank() ->
                "https://music.youtube.com/watch?v=${entry.seedSongId}"
            entry.kind == BrowseEntry.Kind.ARTIST ->
                "https://music.youtube.com/channel/${entry.id}"
            entry.kind == BrowseEntry.Kind.ALBUM ->
                "https://music.youtube.com/browse/${entry.id}"
            else -> "https://music.youtube.com/playlist?list=${entry.id}"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, entry.title)
            putExtra(Intent.EXTRA_TEXT, "${entry.title}\n$url")
        }
        context.startActivity(Intent.createChooser(intent, entry.title))
    }

    if (menu is HomeCardMenu.Entry) {
        val entry = menu.entry
        val isStation = entry.seedSongId.isNotBlank()
        val displayTitle = if (isStation) {
            stringResource(R.string.home_station_name, entry.title)
        } else {
            entry.title
        }
        val saved = playlists.any {
            it.sourcePlaylistId == entry.id && entry.id.isNotBlank()
        }
        HomeTonalMenu(
            title = displayTitle,
            subtitle = entry.subtitle,
            artworkUrl = entry.artworkUrl,
            reduceMotion = reduceMotion,
            testTag = "home_entry_context_menu",
            onDismiss = onDismiss,
            onHeaderClick = { onDismiss(); openEntryFromMenu(entry) },
            onPlay = {
                onDismiss(); fetchEntrySongs(entry) { vm.play(it, 0) }
            },
            onShuffle = {
                onDismiss(); fetchEntrySongs(entry) { vm.play(it.shuffled(), 0) }
            },
            miniRows = listOf(
                HomeMenuRow(
                    LucideIcons.Play,
                    stringResource(R.string.menu_play_after),
                    "home_entry_menu_play_after",
                ) {
                    onDismiss(); fetchEntrySongs(entry) { vm.playAfterCurrent(it) }
                },
                HomeMenuRow(
                    LucideIcons.ListMusic,
                    stringResource(R.string.menu_insert_queue),
                    "home_entry_menu_insert_queue",
                ) {
                    onDismiss(); fetchEntrySongs(entry) { songs ->
                        songs.asReversed().forEach { vm.player.playNext(it) }
                        vm.showMessageRes(R.string.msg_play_next)
                    }
                },
                HomeMenuRow(
                    LucideIcons.Plus,
                    stringResource(R.string.menu_add_end),
                    "home_entry_menu_add_end",
                ) {
                    onDismiss(); fetchEntrySongs(entry) { vm.addSongsToQueueEnd(it) }
                },
            ),
            rows = buildList {
                if (entry.kind == BrowseEntry.Kind.ARTIST && !isStation) {
                    add(
                        HomeMenuRow(
                            Icons.Rounded.LibraryMusic,
                            stringResource(R.string.artist_view),
                            "home_entry_menu_artist",
                        ) { onDismiss(); openEntryFromMenu(entry) },
                    )
                    val following = followedArtists
                        .any { it.browseId == entry.id }
                    add(
                        HomeMenuRow(
                            if (following) {
                                Icons.Rounded.PersonRemove
                            } else {
                                Icons.Rounded.PersonAdd
                            },
                            stringResource(
                                if (following) R.string.artist_unfollow
                                else R.string.artist_follow,
                            ),
                            "home_entry_menu_follow",
                        ) {
                            onDismiss()
                            vm.toggleFollowArtistEntry(
                                BrowseEntry(
                                    id = entry.id, title = entry.title,
                                    subtitle = entry.subtitle,
                                    artworkUrl = entry.artworkUrl,
                                    kind = entry.kind,
                                ),
                            )
                        },
                    )
                } else {
                    add(
                        HomeMenuRow(
                            Icons.Rounded.LibraryMusic,
                            stringResource(
                                if (saved) {
                                    R.string.home_menu_saved_library
                                } else {
                                    R.string.home_menu_save_library
                                },
                            ),
                            "home_entry_menu_save",
                            enabled = !saved,
                        ) {
                            onDismiss(); fetchEntrySongs(entry) { songs ->
                                vm.library.createPlaylist(
                                    name = displayTitle,
                                    songs = songs,
                                    origin = ImportSource.YOUTUBE.toOrigin(),
                                    sourcePlaylistId =
                                        if (isStation) "" else entry.id,
                                )
                                vm.showMessageRes(
                                    R.string.msg_home_saved_library,
                                    displayTitle,
                                )
                            }
                        },
                    )
                }
                add(
                    HomeMenuRow(
                        LucideIcons.Download,
                        stringResource(R.string.download),
                        "home_entry_menu_download",
                    ) {
                        onDismiss(); fetchEntrySongs(entry) { vm.downloadPlaylist(it) }
                    },
                )
                add(
                    HomeMenuRow(
                        CupertinoShareIcon,
                        stringResource(R.string.menu_share_song),
                        "home_entry_menu_share",
                    ) { onDismiss(); shareEntry(entry) },
                )
            },
        )
    }
    if (menu is HomeCardMenu.Taste) {
        val mode = menu.mode
        val songs = menu.songs
        val label = stringResource(
            when (mode) {
                0 -> R.string.home_taste_familiar
                2 -> R.string.home_taste_new
                else -> R.string.home_taste_mix
            },
        )
        HomeTonalMenu(
            title = label,
            subtitle = pluralStringResource(
                R.plurals.songs_count_plurals, songs.size, songs.size,
            ),
            artworkUrl = songs.firstOrNull()?.artworkUrl.orEmpty(),
            reduceMotion = reduceMotion,
            testTag = "home_taste_context_menu",
            onDismiss = onDismiss,
            onHeaderClick = { onDismiss(); bridge.selectTaste(mode) },
            onPlay = {
                onDismiss(); if (!fixture && songs.isNotEmpty()) vm.play(songs, 0)
            },
            onShuffle = {
                onDismiss(); if (!fixture && songs.isNotEmpty()) {
                    vm.play(songs.shuffled(), 0)
                }
            },
            miniRows = listOf(
                HomeMenuRow(
                    LucideIcons.Play,
                    stringResource(R.string.menu_play_after),
                    "home_taste_menu_play_after",
                    enabled = songs.isNotEmpty(),
                ) { onDismiss(); vm.playAfterCurrent(songs) },
                HomeMenuRow(
                    LucideIcons.ListMusic,
                    stringResource(R.string.menu_insert_queue),
                    "home_taste_menu_insert_queue",
                    enabled = songs.isNotEmpty(),
                ) {
                    onDismiss(); songs.asReversed().forEach { vm.player.playNext(it) }
                    if (songs.isNotEmpty()) {
                        vm.showMessageRes(R.string.msg_play_next)
                    }
                },
                HomeMenuRow(
                    LucideIcons.Plus,
                    stringResource(R.string.menu_add_end),
                    "home_taste_menu_add_end",
                    enabled = songs.isNotEmpty(),
                ) { onDismiss(); vm.addSongsToQueueEnd(songs) },
            ),
            rows = listOf(
                HomeMenuRow(
                    Icons.Rounded.Check,
                    stringResource(R.string.home_menu_choose_taste),
                    "home_taste_menu_choose",
                    enabled = bridge.tasteMode() != mode,
                ) { onDismiss(); bridge.selectTaste(mode) },
                HomeMenuRow(
                    Icons.Rounded.LibraryMusic,
                    stringResource(R.string.home_menu_save_library),
                    "home_taste_menu_save",
                    enabled = songs.isNotEmpty(),
                ) {
                    onDismiss(); if (!fixture) {
                        vm.library.createPlaylist(name = label, songs = songs)
                        vm.showMessageRes(
                            R.string.msg_home_saved_library, label,
                        )
                    }
                },
            ),
        )
    }
    if (menu is HomeCardMenu.Streak) {
        HomeTonalMenu(
            title = pluralStringResource(
                R.plurals.streak_days_plurals, menu.current, menu.current,
            ),
            subtitle = "",
            artworkUrl = "",
            reduceMotion = reduceMotion,
            testTag = "home_streak_context_menu",
            onDismiss = onDismiss,
            onHeaderClick = { onDismiss(); bridge.openStreakSheet() },
            checkedRows = listOf(
                HomeMenuCheckRow(
                    label = stringResource(R.string.streak_animation),
                    checked = settings.streakAnimation,
                    tag = "home_streak_menu_animation",
                ) {
                    if (!fixture) {
                        vm.updateSettings {
                            it.copy(streakAnimation = !it.streakAnimation)
                        }
                    }
                },
            ),
            rows = listOf(
                HomeMenuRow(
                    LucideIcons.Sparkles,
                    stringResource(R.string.home_menu_open),
                    "home_streak_menu_open",
                ) { onDismiss(); bridge.openStreakSheet() },
                HomeMenuRow(
                    Icons.Rounded.Close,
                    stringResource(R.string.home_menu_hide_streak),
                    "home_streak_menu_hide",
                    destructive = true,
                ) {
                    onDismiss(); if (!fixture) {
                        vm.updateSettings { it.copy(showStreak = false) }
                    }
                },
            ),
        )
    }
}
