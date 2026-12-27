package com.app.euristic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.Playlist
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.lucideicons.Download
import compose.icons.lucideicons.Image
import compose.icons.lucideicons.Info
import compose.icons.lucideicons.ListMusic
import compose.icons.lucideicons.Play
import compose.icons.lucideicons.Plus
import compose.icons.lucideicons.SlidersHorizontal
import compose.icons.lucideicons.Sparkles
import compose.icons.lucideicons.Trash2
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** One-shot navigation request from MainActivity intents / deep links. */
data class RootIntent(
    val id: Long,
    val tab: Int? = null,
    val openSearch: Boolean = false,
    val searchQuery: String = "",
    val importLink: String = "",
    val openNowPlaying: Boolean = false,
    val fixture: String = "",
)

private sealed interface Route {
    data object Main : Route
    data class Search(val initialQuery: String = "") : Route
    data object Settings : Route
    data class Feature(
        val entry: SettingsEntry,
        val initialLink: String = "",
        // KVM fixture only: AccountsImportScreen seeds its real preview
        // card with clearly-labelled fixture data (see fixturePreview).
        val fixturePreview: Boolean = false,
        // KVM fixture only: seeds the matching-progress + cancel UI.
        val fixtureProgress: Boolean = false,
        // MusicService name to open its login page immediately (direct login).
        val initialLogin: String = "",
    ) : Route
    data class SongList(val kind: String) : Route
    data class PlaylistDetail(val playlistId: String) : Route
    data class Poster(val songs: List<Song>) : Route
    data object LyricsSettings : Route
    data object LyricsSelection : Route
    data object ListenTogether : Route
    data object Recap : Route
    data object Ask : Route
    data class Guess(val daily: Boolean = false) : Route
    data object Ambient : Route
    data object About : Route
}

/**
 * Route is a sealed type, not Bundle-saveable by default; without this
 * saver rememberSaveable crashes on first composition. Poster songs are
 * not restored after process death (returns to Main) rather than storing
 * whole Song objects in saved state.
 */
private val RouteSaver: Saver<Route, String> = Saver(
    save = { route ->
        when (route) {
            Route.Main -> "main"
            is Route.Search -> "search\u001F${route.initialQuery}"
            Route.Settings -> "settings"
            is Route.Feature ->
                "feature\u001F${route.entry.name}\u001F${route.initialLink}\u001F${route.fixturePreview}\u001F${route.fixtureProgress}"
            is Route.SongList -> "songlist\u001F${route.kind}"
            is Route.PlaylistDetail -> "playlist\u001F${route.playlistId}"
            is Route.Poster -> "main"
            Route.LyricsSettings -> "lyrics-settings"
            Route.LyricsSelection -> "lyrics-selection"
            Route.ListenTogether -> "listen-together"
            Route.Recap -> "recap"
            Route.Ask -> "ask"
            is Route.Guess -> "guess\u001F${route.daily}"
            Route.Ambient -> "ambient"
            Route.About -> "about"
        }
    },
    restore = { saved ->
        val parts = saved.split("\u001F")
        when (parts[0]) {
            "search" -> Route.Search(parts.getOrElse(1) { "" })
            "settings" -> Route.Settings
            "feature" -> Route.Feature(
                runCatching { SettingsEntry.valueOf(parts[1]) }
                    .getOrDefault(SettingsEntry.CACHE),
                parts.getOrElse(2) { "" },
                parts.getOrElse(3) { "false" }.toBoolean(),
                parts.getOrElse(4) { "false" }.toBoolean(),
            )
            "songlist" -> Route.SongList(parts.getOrElse(1) { "" })
            "playlist" -> Route.PlaylistDetail(parts.getOrElse(1) { "" })
            "ask" -> Route.Ask
            "lyrics-settings" -> Route.LyricsSettings
            "lyrics-selection" -> Route.LyricsSelection
            "listen-together" -> Route.ListenTogether
            "recap" -> Route.Recap
            "guess" -> Route.Guess(parts.getOrElse(1) { "false" }.toBoolean())
            "ambient" -> Route.Ambient
            "about" -> Route.About
            else -> Route.Main
        }
    },
)

@Composable
fun RootScreen(vm: AppViewModel, intent: RootIntent? = null) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playerState by vm.playerState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val localSongs by vm.localSongs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val background = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(background)
        drawContent()
    }

    var route by rememberSaveable(stateSaver = RouteSaver) { mutableStateOf<Route>(Route.Main) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var fixtureDiagnostics by remember { mutableStateOf(false) }
    var fixtureLyrics by rememberSaveable { mutableStateOf(false) }
    var fixtureVideo by rememberSaveable { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    var shareSong by remember { mutableStateOf<Song?>(null) }
    var infoSong by remember { mutableStateOf<Song?>(null) }
    var showOutput by rememberSaveable { mutableStateOf(false) }
    var fixtureQueue by rememberSaveable { mutableStateOf<String?>(null) }
    var fixtureNavbar by rememberSaveable { mutableStateOf<Float?>(null) }
    var fixtureStreak by rememberSaveable { mutableStateOf(false) }
    var fixtureIsland by rememberSaveable { mutableStateOf(false) }
    var fixtureBlend by rememberSaveable { mutableStateOf(false) }

    val pagerState = rememberPagerState(pageCount = { Tab.entries.size })

    fun goTab(index: Int) {
        route = Route.Main
        scope.launch {
            if (settings.reduceMotion) pagerState.scrollToPage(index)
            else pagerState.animateScrollToPage(index)
        }
    }

    // Restore last tab once settings arrive (unless an intent overrides).
    var restoredTab by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings.lastTab, intent) {
        if (!restoredTab && intent == null) {
            restoredTab = true
            val index = when (settings.lastTab) {
                "library" -> 1
                "you" -> 2
                else -> 0
            }
            if (index != 0) pagerState.scrollToPage(index)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val name = when (page) { 1 -> "library"; 2 -> "you"; else -> "home" }
                if (settings.lastTab != name) {
                    vm.updateSettings { it.copy(lastTab = name) }
                }
            }
    }

    val fixtureTitle = stringResource(R.string.app_name)
    val fixtureArtist = stringResource(R.string.unknown_artist)
    fun fixtureSong() = Song(
        id = "euristic-fixture", title = fixtureTitle, artist = fixtureArtist,
        album = fixtureTitle, durationMs = 214_000, source = SongSource.LOCAL,
    )

    // Intent / deep-link / fixture routing.
    LaunchedEffect(intent?.id) {
        val request = intent ?: return@LaunchedEffect
        when {
            request.fixture.isNotBlank() -> {
                // A new fixture must never inherit a blocking overlay from
                // the previous one: an open share/menu/info/output/queue
                // sheet (or Now Playing) sits in its own window above the
                // target screen, so the KVM dump/screenshot showed the old
                // sheet instead of e.g. the EQ screen (eq-screen FAIL).
                // Clear everything first; the branch below re-opens only
                // what its own fixture needs.
                menuSong = null
                shareSong = null
                infoSong = null
                showOutput = false
                showNowPlaying = false
                fixtureQueue = null
                fixtureNavbar = null
                fixtureStreak = false
                fixtureBlend = false
                fixtureIsland = false
                fixtureLyrics = false
                fixtureDiagnostics = false
                fixtureVideo = false
                when (request.fixture.lowercase()) {
                    "home" -> goTab(0)
                    "library", "local" -> goTab(1)
                    "you", "profile" -> goTab(2)
                    "blend", "titik-temu" -> { goTab(2); fixtureBlend = true }
                    "recap", "kilas-balik", "stats" -> route = Route.Recap
                    "ask", "tanya" -> route = Route.Ask
                    "guess", "tebak-lagu" -> route = Route.Guess(daily = false)
                    "guess-daily", "tantangan-harian" -> route = Route.Guess(daily = true)
                    "navbar", "navbar-drag" -> { goTab(0); fixtureNavbar = 0.5f }
                    "streak" -> { goTab(0); fixtureStreak = true }
                    "search" -> route = Route.Search()
                    "settings", "language" -> route = Route.Settings
                    "diagnostics", "diagnostik" -> {
                        fixtureDiagnostics = true
                        route = Route.Settings
                    }
                    "sources-connected" -> {
                        // KVM fixture: connected Asal musik rows with a real
                        // profile photo (fixture name/avatar only).
                        vm.secureStore.put("ytm_cookie_name", "Xbibz Official")
                        vm.secureStore.put(
                            "ytm_cookie_avatar",
                            "https://github.com/XbibzOfficial777.png",
                        )
                        vm.secureStore.put("spotify_cookie_name", "Xbibz Official")
                        vm.secureStore.put(
                            "spotify_cookie_avatar",
                            "https://github.com/XbibzOfficial777.png",
                        )
                        route = Route.Settings
                    }
                    "cache" -> route = Route.Feature(SettingsEntry.CACHE)
                    "eq", "equalizer" -> route = Route.Feature(SettingsEntry.EQUALIZER)
                    "import", "accounts" -> route = Route.Feature(SettingsEntry.ACCOUNTS)
                    "login-ytm", "login-youtube" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS, initialLogin = "YOUTUBE_MUSIC",
                    )
                    "login-spotify" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS, initialLogin = "SPOTIFY",
                    )
                    "login-apple" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS, initialLogin = "APPLE_MUSIC",
                    )
                    // Per-service import fixtures: the real import screen
                    // with an example link prefilled (never auto-fetched,
                    // so no network/account is involved in KVM).
                    "import-youtube" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS,
                        initialLink = "https://music.youtube.com/playlist?list=PLfixture",
                    )
                    "import-spotify" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS,
                        initialLink = "https://open.spotify.com/playlist/fixture",
                    )
                    "import-apple" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS,
                        initialLink = "https://music.apple.com/id/playlist/fixture/pl.fixture",
                    )
                    "import-invalid" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS, initialLink = "bukan-link-playlist",
                    )
                    "import-private" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS,
                        initialLink = "https://open.spotify.com/playlist/private-fixture",
                    )
                    "import-large" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS,
                        initialLink = "https://music.youtube.com/playlist?list=PLfixture-large",
                        fixtureProgress = true,
                    )
                    // Real preview/confirm card (matched/duplicates/save),
                    // seeded with fixture data only in fixture mode.
                    "import-preview", "import-confirm" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS,
                        initialLink = "https://open.spotify.com/playlist/fixture",
                        fixturePreview = true,
                    )
                    "licenses" -> route = Route.Feature(SettingsEntry.LICENSES)
                    "font" -> route = Route.Feature(SettingsEntry.FONT)
                    "qr" -> route = Route.Feature(SettingsEntry.QR)
                    "artwork" -> route = Route.Feature(SettingsEntry.ARTWORK)
                    "japanese" -> route = Route.Feature(SettingsEntry.JAPANESE)
                    "lyrics-settings" -> route = Route.LyricsSettings
                    "lyrics-selection", "selection" -> route = Route.LyricsSelection
                    "listen-together" -> route = Route.ListenTogether
                    "ambient", "oled", "lockscreen" -> route = Route.Ambient
                    "about", "info-app" -> route = Route.About
                    "nowplaying", "now-playing", "now-playing-video", "lyrics" -> {
                        if (playerState.current == null) vm.play(listOf(fixtureSong()), 0)
                        fixtureLyrics = request.fixture.equals("lyrics", ignoreCase = true)
                        fixtureVideo =
                            request.fixture.equals("now-playing-video", ignoreCase = true)
                        showNowPlaying = true
                    }
                    "local-playback" -> {
                        // Prefer the real local file the KVM script pushed
                        // (EuristicFixture.wav) so playback/notification
                        // checks exercise an actual local track; fall back
                        // to the fixture song if it is not indexed yet.
                        vm.loadLocal()
                        val localFixture = localSongs.firstOrNull {
                            it.title.contains("EuristicFixture") ||
                                it.localUri.contains("EuristicFixture")
                        }
                        vm.play(listOf(localFixture ?: fixtureSong()), 0)
                        showNowPlaying = true
                    }
                    "stream-playback" -> {
                        // Real-network stream attempt (KVM): a real YouTube
                        // Music song through the full resolve -> Media3 path.
                        // On datacenter IPs YouTube may answer
                        // LOGIN_REQUIRED for every client; the error banner
                        // must then be visible instead of silent --:--.
                        vm.play(
                            listOf(
                                Song(
                                    id = "_e9xhF69kFs",
                                    title = "Negoro Angin",
                                    artist = "Silvy Kumalasari",
                                    source = SongSource.YOUTUBE,
                                ),
                            ),
                            0,
                        )
                        showNowPlaying = true
                    }
                    "queue", "queue-edit", "queue-confirm", "queue-clear" -> {
                        if (playerState.current == null) vm.play(listOf(fixtureSong()), 0)
                        fixtureQueue = when (request.fixture.lowercase()) {
                            "queue-edit" -> "edit"
                            "queue-confirm", "queue-clear" -> "confirm"
                            else -> "queue"
                        }
                    }
                    "context", "menu", "song-context" -> {
                        route = Route.Main
                        menuSong = playerState.current ?: fixtureSong()
                    }
                    "share" -> {
                        route = Route.Main
                        shareSong = playerState.current ?: fixtureSong()
                    }
                    "poster", "poster-editor", "poster-export" ->
                        route = Route.Poster(listOf(playerState.current ?: fixtureSong()))
                    "info", "song-info" -> {
                        route = Route.Main
                        infoSong = playerState.current ?: fixtureSong()
                    }
                    "output" -> {
                        route = Route.Main
                        showOutput = true
                    }
                    "island", "dynamic-island" -> { goTab(0); fixtureIsland = true }
                    "widget", "background" -> goTab(0)
                    else -> goTab(0)
                }
            }
            request.importLink.isNotBlank() ->
                route = Route.Feature(SettingsEntry.ACCOUNTS, initialLink = request.importLink)
            request.openSearch -> route = Route.Search(request.searchQuery)
            request.openNowPlaying -> showNowPlaying = true
            request.tab != null -> goTab(request.tab)
        }
    }

    // Snackbar messages from string resources.
    val messageText = message?.let { msg ->
        msg.raw ?: stringResource(msg.resId, *msg.args.toTypedArray())
    }
    LaunchedEffect(messageText) {
        if (messageText != null) {
            snackbar.showSnackbar(messageText)
            vm.clearMessage()
        }
    }

    val current = playerState.current
    val bottomPadding = PaddingValues(
        bottom = if (current != null && !showNowPlaying) 176.dp else 104.dp,
    )
    val lyricLine = remember(lyrics, playerState.positionMs) {
        lyrics?.lines?.lastOrNull { it.startMs <= playerState.positionMs }?.text.orEmpty()
    }

    BackHandler(enabled = showNowPlaying || route != Route.Main) {
        when {
            showNowPlaying -> showNowPlaying = false
            route is Route.Feature && (route as Route.Feature).entry == SettingsEntry.LICENSES ->
                route = Route.Settings
            else -> route = Route.Main
        }
    }

    // v1.1.0 UI parity (video): flat near-black #0D1114 by default; the
    // top wash is a dynamic tint of the currently playing artwork (brown
    // after a warm cover), never a fixed maroon. Light mode stays flat.
    val artworkBitmap = rememberArtworkBitmap(current, settings.imageCacheLimitMb)
    val artworkSeed = remember(artworkBitmap) {
        ArtworkColors.seedFromBitmapOrNull(artworkBitmap)
    }
    val topWash = if (background.luminanceIsDark() && artworkSeed != null) {
        val tint = androidx.compose.ui.graphics.lerp(background, artworkSeed, 0.28f)
        Brush.verticalGradient(
            0f to tint,
            0.35f to androidx.compose.ui.graphics.lerp(background, artworkSeed, 0.10f),
            0.62f to background,
            1f to background,
        )
    } else {
        Brush.verticalGradient(listOf(background, background))
    }
    Box(Modifier.fillMaxSize().background(topWash)) {
        // Recorded content layer: everything the glass refracts.
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            when (val currentRoute = route) {
                Route.Main -> HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize().statusBarsPadding().testTag("main_pager"),
                    beyondViewportPageCount = 1,
                ) { page ->
                    when (page) {
                        0 -> HomeScreen(
                            vm = vm,
                            onOpenPlaylist = { route = Route.PlaylistDetail(it.id) },
                            onSongMenu = { menuSong = it },
                            bottomPadding = bottomPadding,
                            fixtureStreakSheet = fixtureStreak,
                        )
                        1 -> LibraryScreen(
                            vm = vm,
                            onOpenPlaylist = { route = Route.PlaylistDetail(it.id) },
                            onOpenSongs = { kind, _ -> route = Route.SongList(kind) },
                            onSongMenu = { menuSong = it },
                            bottomPadding = bottomPadding,
                        )
                        else -> YouScreen(
                            vm = vm,
                            onNavigate = { entry ->
                                route = when (entry) {
                                    SettingsEntry.ABOUT -> Route.About
                                    SettingsEntry.AMBIENT -> Route.Ambient
                                    SettingsEntry.LISTEN_TOGETHER -> Route.ListenTogether
                                    SettingsEntry.LYRICS -> Route.LyricsSettings
                                    else -> Route.Feature(entry)
                                }
                            },
                            onOpenSettings = { route = Route.Settings },
                            onOpenRecap = { route = Route.Recap },
                            onOpenGuess = { daily -> route = Route.Guess(daily) },
                            onOpenListenTogether = { route = Route.ListenTogether },
                            onOpenAsk = { route = Route.Ask },
                            bottomPadding = bottomPadding,
                            fixtureBlend = fixtureBlend,
                        )
                    }
                }
                is Route.Search -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    SearchScreen(
                        vm = vm,
                        onSongMenu = { menuSong = it },
                        onBack = { route = Route.Main },
                        initialQuery = currentRoute.initialQuery,
                        bottomPadding = bottomPadding,
                    )
                }
                Route.Settings -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    SettingsScreen(
                        vm = vm,
                        onBack = { route = Route.Main },
                        onNavigate = { entry ->
                            route = when (entry) {
                                SettingsEntry.ABOUT -> Route.About
                                SettingsEntry.LYRICS -> Route.LyricsSettings
                                SettingsEntry.AMBIENT -> Route.Ambient
                                SettingsEntry.LISTEN_TOGETHER -> Route.ListenTogether
                                else -> Route.Feature(entry)
                            }
                        },
                        onConnectService = { service ->
                            route = Route.Feature(
                                SettingsEntry.ACCOUNTS, initialLogin = service.name,
                            )
                        },
                        bottomPadding = bottomPadding,
                        initialSection = if (fixtureDiagnostics) "diagnostics" else null,
                    )
                }
                is Route.Feature -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    FeatureRoute(
                        vm = vm, entry = currentRoute.entry,
                        initialLink = currentRoute.initialLink,
                        fixturePreview = currentRoute.fixturePreview,
                        fixtureProgress = currentRoute.fixtureProgress,
                        initialLogin = currentRoute.initialLogin,
                        onBack = { route = Route.Main },
                        onQrResult = { link ->
                            route = Route.Feature(SettingsEntry.ACCOUNTS, initialLink = link)
                        },
                    )
                }
                is Route.SongList -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    SongListRoute(vm, currentRoute.kind, bottomPadding,
                        onBack = { route = Route.Main }, onSongMenu = { menuSong = it })
                }
                is Route.PlaylistDetail -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    PlaylistRoute(vm, currentRoute.playlistId, bottomPadding,
                        onBack = { route = Route.Main }, onSongMenu = { menuSong = it })
                }
                is Route.Poster -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    PosterEditorScreen(
                        vm = vm, initialSongs = currentRoute.songs,
                        onBack = { route = Route.Main },
                    )
                }
                Route.LyricsSettings -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    LyricsSettingsScreen(vm = vm, onBack = { route = Route.Settings })
                }
                Route.LyricsSelection -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    LyricsSelectionScreen(vm = vm, onBack = { route = Route.Main })
                }
                Route.ListenTogether -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    ListenTogetherScreen(vm = vm, onBack = { route = Route.Main })
                }
                Route.Ask -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    AskScreen(
                        vm = vm,
                        onBack = { route = Route.Main },
                        onOpenLyrics = { showNowPlaying = true },
                        onNavigate = { entry -> route = Route.Feature(entry) },
                        onOpenSettings = { route = Route.Settings },
                        onOpenLibrary = { goTab(1) },
                    )
                }
                Route.Recap -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    RecapScreen(
                        vm = vm,
                        onBack = { route = Route.Main },
                        bottomPadding = bottomPadding,
                    )
                }
                is Route.Guess -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    GuessSongScreen(
                        vm = vm,
                        onBack = { route = Route.Main },
                        initialDaily = currentRoute.daily,
                        bottomPadding = bottomPadding,
                    )
                }
                Route.Ambient -> AmbientScreen(vm = vm, onClose = { route = Route.Main })
                Route.About -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    AboutScreen(
                        onBack = { route = Route.Main },
                        onOpenLicenses = { route = Route.Feature(SettingsEntry.LICENSES) },
                    )
                }
            }

            AnimatedVisibility(
                visible = showNowPlaying && current != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    NowPlayingScreen(
                        vm = vm,
                        onClose = { showNowPlaying = false },
                        onOpenEqualizer = {
                            showNowPlaying = false
                            route = Route.Feature(SettingsEntry.EQUALIZER)
                        },
                        onShare = { shareSong = it },
                        backdrop = backdrop,
                        onOpenOutput = { showOutput = true },
                        onOpenAmbient = {
                            showNowPlaying = false
                            route = Route.Ambient
                        },
                        onSongMenu = { menuSong = it },
                        fixtureLyrics = fixtureLyrics,
                        fixtureVideo = fixtureVideo,
                    )
                }
            }
        }

        // Dynamic Island pill.
        val islandText = when {
            fixtureIsland -> fixtureTitle
            lyricLine.isNotBlank() -> lyricLine
            else -> current?.title.orEmpty()
        }
        if ((settings.dynamicIsland || fixtureIsland) && !showNowPlaying &&
            (current != null || fixtureIsland) && islandText.isNotBlank()
        ) {
            DynamicIslandPill(
                backdrop = backdrop,
                lyricLine = islandText,
                isPlaying = playerState.isPlaying,
                onOpen = { if (current != null) showNowPlaying = true },
                modifier = Modifier.align(Alignment.TopCenter)
                    .statusBarsPadding().padding(top = 6.dp, start = 84.dp, end = 84.dp),
            )
        }

        // Mini player + navbar (glass siblings above the recorded layer).
        if (!showNowPlaying && route != Route.Ambient) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (current != null) {
                    MiniPlayer(
                        backdrop = backdrop,
                        song = current,
                        isPlaying = playerState.isPlaying,
                        resolving = playerState.resolving,
                        progress = if (playerState.durationMs > 0)
                            playerState.positionMs.toFloat() / playerState.durationMs else 0f,
                        onToggle = { vm.player.togglePlayPause() },
                        onNext = { vm.player.next() },
                        onOpen = { showNowPlaying = true },
                        isFavorite = favorites.any { it.id == current.id },
                        onToggleFavorite = { vm.library.toggleFavorite(current) },
                    )
                }
                LiquidGlassNavbar(
                    backdrop = backdrop,
                    pagerPosition = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                    selectedIndex = pagerState.currentPage,
                    onSelect = { goTab(it) },
                    onSearch = { route = Route.Search() },
                    reduceMotion = settings.reduceMotion,
                    fixturePosition = fixtureNavbar,
                )
            }
        }

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 190.dp),
        )
    }

    // ---- Overlays / sheets ----
    menuSong?.let { song ->
        SongContextMenu(
            vm = vm, song = song,
            onDismiss = { menuSong = null },
            onOpenEqualizer = {
                menuSong = null
                showNowPlaying = false
                route = Route.Feature(SettingsEntry.EQUALIZER)
            },
            onOpenAmbient = {
                menuSong = null
                showNowPlaying = false
                route = Route.Ambient
            },
            onShare = { menuSong = null; shareSong = song },
            onPoster = { menuSong = null; route = Route.Poster(listOf(song)) },
            onInfo = { menuSong = null; infoSong = song },
        )
    }
    shareSong?.let { song ->
        ShareSongSheet(vm = vm, song = song, onDismiss = { shareSong = null })
    }
    infoSong?.let { song ->
        SongInfoSheet(vm = vm, song = song, onDismiss = { infoSong = null })
    }
    if (showOutput) {
        OutputPanelSheet(vm = vm, onDismiss = { showOutput = false })
    }
    fixtureQueue?.let { mode ->
        QueueSheet(
            vm = vm, backdrop = backdrop,
            onDismiss = { fixtureQueue = null },
            onOpenAmbient = { fixtureQueue = null; route = Route.Ambient },
            onSongMenu = { menuSong = it },
            initialEditMode = mode == "edit",
            initialClearConfirm = mode == "confirm",
        )
    }
}

@Composable
private fun FeatureRoute(
    vm: AppViewModel,
    entry: SettingsEntry,
    initialLink: String,
    fixturePreview: Boolean = false,
    fixtureProgress: Boolean = false,
    initialLogin: String = "",
    onBack: () -> Unit,
    onQrResult: (String) -> Unit,
) {
    when (entry) {
        SettingsEntry.CACHE -> CacheScreen(vm = vm, onBack = onBack)
        SettingsEntry.ACCOUNTS -> AccountsImportScreen(
            vm = vm, onBack = onBack, initialLink = initialLink,
            fixturePreview = fixturePreview,
            fixtureProgress = fixtureProgress,
            initialLogin = initialLogin,
        )
        SettingsEntry.EQUALIZER -> EqualizerScreen(vm = vm, onBack = onBack)
        SettingsEntry.FONT -> FontPickerScreen(vm = vm, onBack = onBack)
        SettingsEntry.ARTWORK -> ArtworkEnhanceScreen(vm = vm, onBack = onBack)
        SettingsEntry.JAPANESE -> JapaneseLyricsScreen(vm = vm, onBack = onBack)
        SettingsEntry.LICENSES -> LicensesScreen(onBack = onBack)
        SettingsEntry.QR -> QrScannerScreen(onResult = onQrResult, onBack = onBack)
        else -> CacheScreen(vm = vm, onBack = onBack)
    }
}

@Composable
private fun SongListRoute(
    vm: AppViewModel,
    kind: String,
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
) {
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val local by vm.localSongs.collectAsStateWithLifecycle()
    val (titleRes, songs) = when (kind) {
        "downloads" -> R.string.library_downloads to downloads
        "local" -> R.string.library_local to local
        "history" -> R.string.library_history to history.map { it.song }
        "most" -> R.string.library_most_played to
            history.sortedByDescending { it.playCount }.map { it.song }
        "smart" -> R.string.library_smart to
            (history.sortedByDescending { it.playCount }.map { it.song } +
                history.map { it.song }).distinctBy { it.id }
        else -> R.string.library_favorites to favorites
    }
    SongListScreen(
        title = stringResource(titleRes), songs = songs, vm = vm,
        onBack = onBack, onSongMenu = onSongMenu, bottomPadding = bottomPadding,
    )
}

@Composable
private fun PlaylistRoute(
    vm: AppViewModel,
    playlistId: String,
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
) {
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val playlist: Playlist? = playlists.firstOrNull { it.id == playlistId }
    if (playlist == null) {
        EmptyState(stringResource(R.string.library_playlists), stringResource(R.string.library_empty))
        return
    }
    SongListScreen(
        title = playlist.name, songs = playlist.songs, vm = vm,
        onBack = onBack,
        onSongMenu = onSongMenu,
        playlist = playlist,
        bottomPadding = bottomPadding,
    )
}

/** Glass song context menu (original Euristic layout). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongContextMenu(
    vm: AppViewModel,
    song: Song,
    onDismiss: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenAmbient: () -> Unit,
    onShare: () -> Unit,
    onPoster: () -> Unit,
    onInfo: () -> Unit,
) {
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    var showPlaylists by rememberSaveable { mutableStateOf(false) }
    val liked = favorites.any { it.id == song.id }
    val inLibrary = liked || downloads.any { it.id == song.id } ||
        playlists.any { playlist -> playlist.songs.any { it.id == song.id } }
    val downloaded = downloads.any { it.id == song.id }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        modifier = Modifier.testTag("song_context_menu"),
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(song, Modifier.size(56.dp), corner = 16)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.titleLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            song.artist + if (song.album.isNotBlank()) " • ${song.album}" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            item {
                ContextRow(LucideIcons.SlidersHorizontal, stringResource(R.string.menu_sound),
                    "context_sound") { onOpenEqualizer() }
            }
            item {
                ContextRow(LucideIcons.Sparkles, stringResource(R.string.menu_ambient),
                    "context_ambient") { onOpenAmbient() }
            }
            item {
                ContextRow(LucideIcons.Play, stringResource(R.string.menu_chorus),
                    "context_chorus") { vm.jumpToChorus(); onDismiss() }
            }
            item {
                ContextRow(LucideIcons.Play, stringResource(R.string.menu_play_after),
                    "context_play_after") { vm.playAfterCurrent(listOf(song)); onDismiss() }
            }
            item {
                ContextRow(LucideIcons.ListMusic, stringResource(R.string.menu_insert_queue),
                    "context_insert_queue") { vm.player.playNext(song); onDismiss() }
            }
            item {
                ContextRow(LucideIcons.Plus, stringResource(R.string.menu_add_end),
                    "context_add_end") { vm.addSongsToQueueEnd(listOf(song)); onDismiss() }
            }
            item {
                ContextRow(LucideIcons.Sparkles, stringResource(R.string.menu_similar),
                    "context_similar") { vm.playSimilar(song); onDismiss() }
            }
            item {
                ContextRow(
                    LucideIcons.ListMusic, stringResource(R.string.add_to_playlist),
                    "context_add_playlist",
                ) { showPlaylists = !showPlaylists }
            }
            if (showPlaylists) {
                items(playlists, key = { it.id }) { playlist ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedRectangle(14.dp))
                            .clickable {
                                vm.addSongsToPlaylist(playlist.id, listOf(song))
                                onDismiss()
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("context_playlist_${playlist.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(playlist.name, Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge)
                        if (playlist.songs.any { it.id == song.id }) {
                            Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.confirm),
                                tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (downloaded) {
                item {
                    ContextRow(LucideIcons.Trash2, stringResource(R.string.menu_remove_download),
                        "context_remove_download", destructive = true) {
                        vm.removeDownload(song); onDismiss()
                    }
                }
            } else if (!song.isLocal) {
                item {
                    ContextRow(LucideIcons.Download, stringResource(R.string.download),
                        "context_download") { vm.download(song); onDismiss() }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("context_in_library"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Favorite, contentDescription = null,
                        tint = if (liked) EmberRed else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.menu_in_liked), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.menu_in_library),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (liked) {
                        Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.menu_in_liked),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    if (inLibrary) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.menu_in_library),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item {
                ContextRow(LucideIcons.Info, stringResource(R.string.menu_song_info),
                    "context_info") { onInfo() }
            }
            item {
                ContextRow(Icons.Rounded.Share, stringResource(R.string.menu_share_song),
                    "context_share") { onShare() }
            }
            item {
                ContextRow(LucideIcons.Image, stringResource(R.string.menu_poster),
                    "context_poster") { onPoster() }
            }
        }
    }
}

@Composable
private fun ContextRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedRectangle(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 13.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = if (destructive) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            label, style = MaterialTheme.typography.bodyLarge,
            color = if (destructive) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
        )
    }
}
