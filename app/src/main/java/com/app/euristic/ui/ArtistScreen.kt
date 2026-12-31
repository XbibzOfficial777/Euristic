package com.app.euristic.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.app.euristic.R
import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.InnerTube
import com.app.euristic.data.RendererParser
import com.app.euristic.data.Song
import com.app.euristic.data.formatDuration
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.lucideicons.Sparkles
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Artist page (reference video 4, FSTVLST frames): full-bleed hero photo
 * with name + server audience strings, Putar/Acak/Serupa pills, "Milik
 * kamu" from the local library, Baru keluar, numbered Populer,
 * Diskografi tabs (Album / Single & EP / Video / Pertunjukan langsung),
 * artist playlists, "Penggemar mungkin juga suka", Tentang with
 * Selengkapnya/Ringkas. Every section renders only served InnerTube
 * data; missing parts are hidden or show an honest empty state.
 * Enter/exit motion + predictive back come from the root nav host
 * (AnimatedDetailNav slide/spring + predictiveBackModifier).
 */
@Composable
fun ArtistScreen(
    vm: AppViewModel,
    browseId: String,
    initialName: String = "",
    initialArtworkUrl: String = "",
    fixture: Boolean = false,
    initialTopSongs: Boolean = false,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    onOpenArtist: (BrowseEntry) -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
) {
    val state by vm.artistState.collectAsStateWithLifecycle()
    LaunchedEffect(browseId, fixture) {
        if (fixture) vm.seedArtistFixture() else vm.loadArtist(browseId)
    }
    val detail = state.detail?.takeIf { it.browseId == browseId || fixture }
    val name = detail?.name?.ifBlank { initialName } ?: initialName
    val artworkUrl = detail?.artworkUrl?.ifBlank { initialArtworkUrl }
        ?: initialArtworkUrl
    val listState = rememberLazyListState()
    val collapsed by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 720
        }
    }

    var showTopSongs by rememberSaveable(browseId) {
        mutableStateOf(initialTopSongs)
    }
    Box(Modifier.fillMaxSize().testTag("artist_screen")) {
      // Opaque slide between artist <-> Lagu teratas: instant swap +
      // item fades read as double-exposure (verdict 2026-12-29).
      AnimatedDetailNav(
        targetState = showTopSongs && detail != null,
        depth = { if (it) 1 else 0 },
        label = "artistTopSongsNav",
        predictiveBackEnabled = showTopSongs,
        onPredictiveBack = { showTopSongs = false },
      ) { topSongsOpen ->
        when {
            detail != null && topSongsOpen -> ArtistTopSongsPage(
                vm = vm,
                detail = detail,
                name = name,
                onBack = { showTopSongs = false },
                onSongMenu = onSongMenu,
                bottomPadding = bottomPadding,
            )
            detail != null -> ArtistContent(
                vm = vm,
                detail = detail,
                name = name,
                artworkUrl = artworkUrl,
                listState = listState,
                expandingTab = state.expandingTab,
                onOpenTopSongs = {
                    vm.expandArtistTab("SONGS")
                    showTopSongs = true
                },
                onSongMenu = onSongMenu,
                onOpenArtist = onOpenArtist,
                bottomPadding = bottomPadding,
            )
            state.error != null -> Column(
                Modifier.fillMaxSize().statusBarsPadding().padding(top = 72.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyState(
                    name.ifBlank { stringResource(R.string.artist_view) },
                    stringResource(
                        if (state.error == "offline") R.string.error_offline
                        else R.string.artist_error,
                    ),
                )
                Button(
                    onClick = { vm.loadArtist(browseId, force = true) },
                    modifier = Modifier.liquidStretch().testTag("artist_retry"),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
            else -> ArtistLoading(name, artworkUrl)
        }
      }
        if (!showTopSongs) ArtistTopBar(
            vm = vm,
            browseId = browseId,
            detail = detail,
            name = name,
            collapsed = collapsed && detail != null,
            onBack = onBack,
        )
    }
}

@Composable
private fun ArtistLoading(name: String, artworkUrl: String) {
    Box(Modifier.fillMaxSize()) {
        ArtistHero(name, artworkUrl, monthly = "", subscribers = "")
        Column(
            Modifier.align(Alignment.Center).padding(top = 180.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(Modifier.testTag("artist_loading"))
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.artist_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ArtistTopBar(
    vm: AppViewModel,
    browseId: String,
    detail: InnerTube.ArtistDetail?,
    name: String,
    collapsed: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val barColor = if (collapsed) {
        MaterialTheme.colorScheme.background
    } else {
        Color.Transparent
    }
    Row(
        Modifier.fillMaxWidth().background(barColor).statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIconButton(
            description = stringResource(R.string.back),
            testTag = "artist_back",
            glyph = CupertinoBackIcon,
            size = 44.dp,
            onClick = onBack,
        )
        Text(
            if (collapsed) name else "",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        if (detail != null && detail.topSongs.isNotEmpty()) {
            GlassIconButton(
                description = stringResource(R.string.artist_add_queue),
                testTag = "artist_add",
                glyph = CupertinoPlusIcon,
                size = 44.dp,
                onClick = { vm.addSongsToQueueEnd(detail.topSongs) },
            )
            Spacer(Modifier.width(8.dp))
        }
        Box {
            GlassIconButton(
                description = stringResource(R.string.more_options),
                testTag = "artist_more",
                glyph = CupertinoMoreIcon,
                size = 44.dp,
                onClick = { menuOpen = true },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Color(0xFF14181B).copy(alpha = 0.88f), shape = GlassMenuShape, border = glassMenuBorder()) {
                if (detail != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.artist_similar)) },
                        onClick = {
                            menuOpen = false
                            vm.playArtistRadio(detail)
                        },
                        modifier = Modifier.liquidStretch(maxStretch = 0.06f)
                            .testTag("artist_menu_similar"),
                    )
                }
                val shareTitle = stringResource(R.string.artist_share)
                DropdownMenuItem(
                    text = { Text(shareTitle) },
                    onClick = {
                        menuOpen = false
                        val url = "https://music.youtube.com/channel/$browseId"
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "$name\n$url")
                        }
                        try {
                            context.startActivity(
                                Intent.createChooser(
                                    send,
                                    shareTitle,
                                ),
                            )
                        } catch (_: Exception) {
                            // No activity can handle the intent.
                        }
                    },
                    modifier = Modifier.liquidStretch(maxStretch = 0.06f)
                        .testTag("artist_menu_share"),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.artist_open_ytm)) },
                    onClick = {
                        menuOpen = false
                        val url = "https://music.youtube.com/channel/$browseId"
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, url.toUri()),
                            )
                        } catch (_: Exception) {
                            // No activity can handle the intent.
                        }
                    },
                    modifier = Modifier.liquidStretch(maxStretch = 0.06f)
                        .testTag("artist_menu_open_ytm"),
                )
            }
        }
    }
}

@Composable
private fun ArtistHero(
    name: String,
    artworkUrl: String,
    monthly: String,
    subscribers: String,
    following: Boolean? = null,
    onToggleFollow: () -> Unit = {},
    actions: (@Composable () -> Unit)? = null,
) {
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(452.dp).testTag("artist_hero")) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                // Downsampled hero: never decode the full-size original.
                model = RendererParser.resizeArtwork(artworkUrl, 1080),
                contentDescription = name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(96.dp),
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f),
                    0.35f to Color.Transparent,
                    0.68f to background.copy(alpha = 0.55f),
                    1f to background,
                ),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Text(
                name,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 38.sp, lineHeight = 42.sp,
                ),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("artist_name"),
            )
            // One stats line, reference order: "68,2 jt audiens
            // bulanan • 213 rb pengikut". Server strings verbatim;
            // a bare count gains the localized followers word. The
            // Ikuti pill sits beside the line (weight + pill), in
            // flow, so it can never overlap/wrap the statistics.
            val followersSuffix = stringResource(
                R.string.artist_followers_suffix,
            )
            val stats = listOf(
                monthly.trim(),
                subscribers.trim().let { sub ->
                    when {
                        sub.isBlank() -> ""
                        Regex("^[\\d.,]+\\s*(rb|jt|K|M|B|万|亿)?$")
                            .matches(sub) -> "$sub $followersSuffix"
                        else -> sub
                    }
                },
            ).filter { it.isNotBlank() }.joinToString(" • ")
            if (stats.isNotBlank() || following != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stats,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        // Wrap, never truncate: "1,41 jt pen..." hid
                        // the followers count beside the Ikuti pill
                        // (user screenshot 2026-12-29).
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                            .testTag("artist_stats"),
                    )
                    if (following != null) {
                        Spacer(Modifier.width(10.dp))
                        ArtistFollowPill(
                            following = following,
                            onClick = onToggleFollow,
                        )
                    }
                }
            }
            if (actions != null) {
                Spacer(Modifier.height(14.dp))
                actions()
            }
        }
    }
}

/**
 * Ikuti/Diikuti pill on the hero. Not following = solid white (the
 * primary action beside Putar); following = translucent glass with a
 * check, tapping unfollows. Following is the opt-in for new-release
 * notifications (baseline captured in AppViewModel, no catalogue spam).
 */
@Composable
private fun ArtistFollowPill(following: Boolean, onClick: () -> Unit) {
    val background = if (following) {
        Color.White.copy(alpha = 0.18f)
    } else {
        Color.White
    }
    val foreground = if (following) Color.White else Color.Black
    Row(
        Modifier.liquidStretch()
            .clip(Capsule())
            .background(background)
            .glassTap { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .testTag(if (following) "artist_following" else "artist_follow"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (following) Icons.Rounded.Check else Icons.Rounded.PersonAdd,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            stringResource(
                if (following) R.string.artist_following else R.string.artist_follow,
            ),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun ArtistContent(
    vm: AppViewModel,
    detail: InnerTube.ArtistDetail,
    name: String,
    artworkUrl: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    expandingTab: String?,
    onOpenTopSongs: () -> Unit,
    onSongMenu: (Song) -> Unit,
    onOpenArtist: (BrowseEntry) -> Unit,
    bottomPadding: PaddingValues,
) {
    val followedArtists by vm.followedArtists.collectAsStateWithLifecycle()
    val following = followedArtists.any { it.browseId == detail.browseId }
    val context = LocalContext.current
    // Notification permission is asked at the first follow (the opt-in
    // moment), never at app open.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Denied is fine: releases stay pending until granted. */ }
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val localSongs by vm.localSongs.collectAsStateWithLifecycle()
    val currentSongId by remember(vm) {
        vm.playerState.map { it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    // "Milik kamu": this artist's songs already in the local library.
    val yours = remember(favorites, downloads, playlists, localSongs, detail) {
        (favorites + downloads + localSongs + playlists.flatMap { it.songs })
            .distinctBy { it.id }
            .filter { song ->
                (song.artistId.isNotBlank() && song.artistId == detail.browseId) ||
                    song.artist.equals(name, ignoreCase = true)
            }
    }
    val yourAlbums = remember(yours) {
        yours.filter { it.album.isNotBlank() }
            .groupBy { it.album }
            .map { (album, songs) -> album to songs }
            .sortedBy { it.first.lowercase() }
    }

    var yoursTab by rememberSaveable(detail.browseId) { mutableStateOf("songs") }
    var aboutExpanded by rememberSaveable(detail.browseId) { mutableStateOf(false) }
    val discographyTabs = remember(detail) {
        buildList {
            if (detail.albums.isNotEmpty() || "ALBUMS" in detail.moreEndpoints) {
                add("ALBUMS")
            }
            if (detail.singles.isNotEmpty() || "SINGLES" in detail.moreEndpoints) {
                add("SINGLES")
            }
            if (detail.videos.isNotEmpty() || "VIDEOS" in detail.moreEndpoints) {
                add("VIDEOS")
            }
            if (detail.livePerformances.isNotEmpty() || "LIVE" in detail.moreEndpoints) {
                add("LIVE")
            }
        }
    }
    var discographyTab by rememberSaveable(detail.browseId) {
        mutableStateOf(discographyTabs.firstOrNull() ?: "ALBUMS")
    }
    if (discographyTab !in discographyTabs && discographyTabs.isNotEmpty()) {
        discographyTab = discographyTabs.first()
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
    ) {
        item(key = "hero") {
            ArtistHero(
                name = name,
                artworkUrl = artworkUrl,
                monthly = detail.monthlyAudienceText,
                subscribers = detail.subscribersText,
                following = following,
                onToggleFollow = {
                    val result = vm.toggleFollowArtist(detail)
                    if (result == AppViewModel.FollowToggleResult.FOLLOWED_FIRST &&
                        Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermission.launch(
                            Manifest.permission.POST_NOTIFICATIONS,
                        )
                    }
                },
                actions = {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ArtistActionPill(
                            icon = Icons.Rounded.PlayArrow,
                            label = stringResource(R.string.play),
                            primary = true,
                            testTag = "artist_play",
                        ) { vm.playArtist(detail, shuffle = false) }
                        ArtistActionPill(
                            icon = Icons.Rounded.Shuffle,
                            label = stringResource(R.string.shuffle),
                            primary = false,
                            testTag = "artist_shuffle",
                        ) { vm.playArtist(detail, shuffle = true) }
                        ArtistActionPill(
                            icon = LucideIcons.Sparkles,
                            label = stringResource(R.string.artist_similar),
                            primary = false,
                            testTag = "artist_radio",
                        ) { vm.playArtistRadio(detail) }
                    }
                },
            )
        }

        if (yours.isNotEmpty()) {
            item(key = "yours") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)
                        .clip(RoundedRectangle(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(16.dp)
                        .testTag("artist_yours"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EntryArtwork(
                            yours.firstOrNull()?.artworkUrl ?: artworkUrl,
                            name,
                            Modifier.size(48.dp),
                            corner = 12,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.artist_yours),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                pluralStringResource(
                                    R.plurals.songs_count_plurals,
                                    yours.size, yours.size,
                                ) + if (yourAlbums.isNotEmpty()) {
                                    " · " + pluralStringResource(
                                        R.plurals.artist_albums_count,
                                        yourAlbums.size, yourAlbums.size,
                                    )
                                } else {
                                    ""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        ArtistActionPill(
                            icon = Icons.Rounded.PlayArrow,
                            label = stringResource(R.string.play),
                            primary = true,
                            testTag = "artist_yours_play",
                        ) { vm.play(yours, 0) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = yoursTab == "songs",
                            onClick = { yoursTab = "songs" },
                            label = { Text(stringResource(R.string.artist_songs_tab)) },
                            modifier = Modifier.liquidStretch().testTag("artist_yours_songs"),
                        )
                        if (yourAlbums.isNotEmpty()) {
                            FilterChip(
                                selected = yoursTab == "albums",
                                onClick = { yoursTab = "albums" },
                                label = {
                                    Text(stringResource(R.string.artist_albums_tab))
                                },
                                modifier = Modifier.liquidStretch()
                                    .testTag("artist_yours_albums"),
                            )
                        }
                    }
                    if (yoursTab == "albums" && yourAlbums.isNotEmpty()) {
                        yourAlbums.take(5).forEach { (album, songs) ->
                            Row(
                                Modifier.fillMaxWidth().liquidStretch()
                                    .clip(RoundedRectangle(14.dp))
                                    .glassTap { vm.play(songs, 0) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                EntryArtwork(
                                    songs.firstOrNull()?.artworkUrl.orEmpty(),
                                    album,
                                    Modifier.size(44.dp),
                                    corner = 10,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        album,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        pluralStringResource(
                                            R.plurals.songs_count_plurals,
                                            songs.size, songs.size,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else {
                        yours.take(5).forEachIndexed { index, song ->
                            SongRow(
                                song = song,
                                isCurrent = currentSongId == song.id,
                                isFavorite = favorites.any { it.id == song.id },
                                isDownloaded = downloads.any { it.id == song.id },
                                onClick = { vm.play(yours, index) },
                                onMore = { onSongMenu(song) },
                            )
                        }
                    }
                }
            }
        }

        val latestEntry = detail.latestEntry
        val latestSong = detail.latestSong
        if (latestEntry != null || latestSong != null) {
            item(key = "latest") {
                ArtistSectionHeader(stringResource(R.string.artist_latest))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .liquidStretch()
                        .clip(RoundedRectangle(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .then(
                            if (latestSong != null) {
                                Modifier.longPressDragMenu(
                                    longClickLabel = stringResource(
                                        R.string.more_options,
                                    ),
                                    onClick = { vm.playSong(latestSong) },
                                    onOpenMenu = { onSongMenu(latestSong) },
                                )
                            } else {
                                Modifier.glassTap {
                                    if (latestEntry != null) {
                                        vm.playBrowseEntry(latestEntry)
                                    }
                                }
                            },
                        )
                        .padding(14.dp)
                        .testTag("artist_latest"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EntryArtwork(
                        latestSong?.artworkUrl ?: latestEntry?.artworkUrl.orEmpty(),
                        latestSong?.title ?: latestEntry?.title.orEmpty(),
                        Modifier.size(64.dp),
                        corner = 14,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        // "SINGLE • 2027" (reference), from the served
                        // subtitle segments; year alone when no type
                        // label was served, never invented.
                        val year = latestEntry?.year.orEmpty()
                        val typeLabel = latestEntry?.subtitle
                            ?.split("•", "·")
                            ?.map { it.trim() }
                            ?.firstOrNull {
                                it.lowercase() in setOf(
                                    "single", "ep", "album",
                                )
                            }?.uppercase().orEmpty()
                        val eyebrow = listOf(typeLabel, year)
                            .filter { it.isNotBlank() }
                            .joinToString(" • ")
                        if (eyebrow.isNotBlank()) {
                            Text(
                                eyebrow,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            latestSong?.title ?: latestEntry?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.play),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        if (detail.topSongs.isNotEmpty()) {
            item(key = "popular-header") {
                Row(
                    Modifier.fillMaxWidth()
                        .liquidStretch()
                        .clip(RoundedRectangle(16.dp))
                        .glassTap { onOpenTopSongs() }
                        .padding(start = 20.dp, end = 8.dp, top = 22.dp, bottom = 4.dp)
                        .testTag("artist_popular_header"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.artist_popular),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    // Chevron always: it opens the full top-songs page
                    // (all music, artwork + duration). Gating it on
                    // >5 songs hid it when the server sent exactly 5
                    // (user verdict 2026-12-29, Raim Laode).
                    IconButton(
                        onClick = onOpenTopSongs,
                        modifier = Modifier.liquidStretch()
                            .testTag("artist_popular_expand"),
                    ) {
                        // Plain -> arrow at the right edge, aligned
                        // with "Populer" (reference 2026-12-29).
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = stringResource(
                                R.string.artist_see_all,
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
            val shown = detail.topSongs.take(5)
            itemsIndexed(shown, key = { _, song -> "popular-${song.id}" }, contentType = { _, _ -> "artist_song" }) { index, song ->
                Row(
                    Modifier.fillMaxWidth().liquidStretch()
                        .clip(RoundedRectangle(16.dp))
                        .longPressDragMenu(
                            longClickLabel = stringResource(R.string.more_options),
                            onClick = { vm.play(detail.topSongs, index) },
                            onOpenMenu = { onSongMenu(song) },
                        )
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("artist_popular_${song.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (currentSongId == song.id) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.width(36.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            song.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (currentSongId == song.id) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                append(song.artist.ifBlank { name })
                                if (song.durationMs > 0) {
                                    append(" • ${formatDuration(song.durationMs)}")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { onSongMenu(song) },
                        modifier = Modifier.liquidStretch()
                            .testTag("artist_popular_more_${song.id}"),
                    ) {
                        Icon(
                            CupertinoMoreIcon,
                            contentDescription = stringResource(R.string.more_options),
                        )
                    }
                }
            }
        }

        item(key = "discography") {
            ArtistSectionHeader(stringResource(R.string.artist_discography))
            if (discographyTabs.isEmpty()) {
                Text(
                    stringResource(R.string.artist_empty_section),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp)
                        .testTag("artist_discography_empty"),
                )
            } else {
                Row(
                    Modifier.fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    discographyTabs.forEach { tab ->
                        FilterChip(
                            selected = discographyTab == tab,
                            onClick = {
                                discographyTab = tab
                                vm.expandArtistTab(tab)
                            },
                            label = {
                                Text(
                                    stringResource(
                                        when (tab) {
                                            "SINGLES" -> R.string.artist_tab_singles
                                            "VIDEOS" -> R.string.artist_tab_videos
                                            "LIVE" -> R.string.artist_tab_live
                                            else -> R.string.artist_tab_albums
                                        },
                                    ),
                                    // One line always: "Pertunjukan
                                    // langsung" stacked vertically when
                                    // the chip row ran out of width.
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            },
                            modifier = Modifier.liquidStretch()
                                .testTag("artist_tab_${tab.lowercase()}"),
                        )
                    }
                    if (expandingTab == discographyTab) {
                        CircularProgressIndicator(
                            Modifier.size(20.dp).align(Alignment.CenterVertically),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                when (discographyTab) {
                    "VIDEOS" -> SongCardRow(detail.videos, vm, "artist_video", onSongMenu)
                    "LIVE" -> SongCardRow(detail.livePerformances, vm, "artist_live", onSongMenu)
                    "SINGLES" -> EntryCardRow(detail.singles, name) { vm.playBrowseEntry(it) }
                    else -> EntryCardRow(detail.albums, name) { vm.playBrowseEntry(it) }
                }
            }
        }

        if (detail.playlists.isNotEmpty()) {
            item(key = "playlists") {
                ArtistSectionHeader(stringResource(R.string.artist_playlists))
                EntryCardRow(detail.playlists, name) { vm.playBrowseEntry(it) }
            }
        }

        if (detail.relatedArtists.isNotEmpty()) {
            item(key = "related") {
                ArtistSectionHeader(stringResource(R.string.artist_fans_also_like))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.testTag("artist_related"),
                ) {
                    items(detail.relatedArtists, key = { it.id }, contentType = { "artist_card" }) { artist ->
                        Column(
                            Modifier.width(148.dp).liquidStretch()
                                .clip(RoundedRectangle(18.dp))
                                .glassTap { onOpenArtist(artist) }
                                .testTag("artist_related_${artist.id}"),
                        ) {
                            EntryArtwork(
                                artist.artworkUrl,
                                artist.title,
                                Modifier.size(148.dp),
                                corner = 18, requestPx = 448,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                artist.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (artist.subtitle.isNotBlank()) {
                                Text(
                                    artist.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (detail.description.isNotBlank()) {
            item(key = "about") {
                ArtistSectionHeader(stringResource(R.string.artist_about))
                Column(Modifier.padding(horizontal = 20.dp).testTag("artist_about")) {
                    Text(
                        detail.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (aboutExpanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(
                            if (aboutExpanded) R.string.artist_less
                            else R.string.artist_more,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.liquidStretch()
                            .clip(Capsule())
                            .glassTap { aboutExpanded = !aboutExpanded }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag("artist_about_toggle"),
                    )
                }
            }
        }
    }
}

/**
 * "Lagu teratas" full list (reference): its own opaque page over
 * the artist page -- artwork rows with artist • duration (album
 * only when it is not the song title), numbered ranks. The list
 * grows through the shelf more endpoint when served
 * (expandArtistTab("SONGS") on open); back returns to the artist
 * page at its scroll position, never out of the app.
 */
@Composable
private fun ArtistTopSongsPage(
    vm: AppViewModel,
    detail: InnerTube.ArtistDetail,
    name: String,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    bottomPadding: PaddingValues,
) {
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val currentSongId by remember(vm) {
        vm.playerState.map { it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val reduceMotion = LocalReduceMotion.current
    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .testTag("artist_top_songs"),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(
                description = stringResource(R.string.back),
                testTag = "artist_top_back",
                glyph = CupertinoBackIcon,
                size = 44.dp,
                onClick = onBack,
            )
            Text(
                stringResource(R.string.home_shelf_top_songs),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Text(
                name + " • " + androidx.compose.ui.res.pluralStringResource(
                    R.plurals.songs_count_plurals,
                    detail.topSongs.size, detail.topSongs.size,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("artist_top_count"),
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(
                start = 8.dp, end = 8.dp,
                bottom = bottomPadding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            itemsIndexed(
                detail.topSongs,
                key = { _, song -> "top-${song.id}" },
                contentType = { _, _ -> "artist_song" },
            ) { index, song ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Rank number (verdict: tanpa nomor/durasi, kosong
                    // gede). Duration rides in SongRow's subtitle.
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.width(34.dp)
                            .testTag("artist_top_rank_${index + 1}"),
                    )
                    SongRow(
                        modifier = detailAnimateItem(reduceMotion).weight(1f),
                        song = song,
                        isCurrent = currentSongId == song.id,
                        isFavorite = favorites.any { it.id == song.id },
                        isDownloaded = downloads.any { it.id == song.id },
                        onClick = { vm.play(detail.topSongs, index) },
                        onMore = { onSongMenu(song) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistSectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp),
    )
}

@Composable
private fun ArtistActionPill(
    icon: ImageVector,
    label: String,
    primary: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val background = if (primary) {
        Color.White
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
    }
    val foreground = if (primary) Color.Black else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.liquidStretch()
            .clip(Capsule())
            .background(background)
            .glassTap { onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun EntryArtwork(
    artworkUrl: String,
    title: String,
    modifier: Modifier = Modifier,
    corner: Int = 16,
    // Rows are 44-64dp: 192px covers 3x; cards pass 448/512. The old
    // fixed 384 (and no Coil size cap) decoded 4x a row's pixels.
    requestPx: Int = 192,
) {
    Box(
        modifier.clip(RoundedRectangle(corner.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                // Bounded downsample; full originals never decode here.
                model = RendererParser.resizeArtwork(artworkUrl, requestPx),
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun EntryCardRow(
    entries: List<BrowseEntry>,
    artistName: String,
    onClick: (BrowseEntry) -> Unit,
) {
    if (entries.isEmpty()) {
        Text(
            stringResource(R.string.artist_empty_section),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        return
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(entries, key = { it.id }, contentType = { "entry_card" }) { entry ->
            Column(
                Modifier.width(148.dp).liquidStretch()
                    .clip(RoundedRectangle(18.dp))
                    .glassTap { onClick(entry) }
                    .testTag("artist_entry_${entry.id}"),
            ) {
                Box {
                    EntryArtwork(
                        entry.artworkUrl,
                        entry.title,
                        Modifier.size(148.dp),
                        corner = 18, requestPx = 448,
                    )
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(10.dp)
                            .size(34.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.play),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append(artistName)
                        if (entry.year.isNotBlank()) append(" • ${entry.year}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SongCardRow(
    songs: List<Song>,
    vm: AppViewModel,
    tagPrefix: String,
    onSongMenu: (Song) -> Unit = {},
) {
    if (songs.isEmpty()) {
        Text(
            stringResource(R.string.artist_empty_section),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        return
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(
            songs,
            key = { _, song -> song.id },
            contentType = { _, _ -> "song_card" },
        ) { index, song ->
            Column(
                Modifier.width(168.dp).liquidStretch()
                    .clip(RoundedRectangle(18.dp))
                    .longPressDragMenu(
                        longClickLabel = stringResource(R.string.more_options),
                        onClick = { vm.play(songs, index) },
                        onOpenMenu = { onSongMenu(song) },
                    )
                    .testTag("${tagPrefix}_${song.id}"),
            ) {
                Box {
                    EntryArtwork(
                        song.artworkUrl,
                        song.title,
                        Modifier.size(width = 168.dp, height = 110.dp),
                        corner = 18, requestPx = 512,
                    )
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(10.dp)
                            .size(34.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.play),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (song.durationMs > 0) {
                        Text(
                            formatDuration(song.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.align(Alignment.BottomStart)
                                .padding(10.dp)
                                .clip(Capsule())
                                .background(Color.Black.copy(alpha = 0.55f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    song.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
