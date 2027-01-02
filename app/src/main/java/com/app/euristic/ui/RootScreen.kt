package com.app.euristic.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.Playlist
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.lucideicons.Download
import compose.icons.lucideicons.Image
import compose.icons.lucideicons.ListMusic
import compose.icons.lucideicons.Play
import compose.icons.lucideicons.Plus
import compose.icons.lucideicons.SlidersHorizontal
import compose.icons.lucideicons.Sparkles
import compose.icons.lucideicons.Trash2
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import coil3.request.crossfade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One-shot navigation request from MainActivity intents / deep links. */
data class RootIntent(
    val id: Long,
    val tab: Int? = null,
    val openSearch: Boolean = false,
    val searchQuery: String = "",
    val importLink: String = "",
    val openNowPlaying: Boolean = false,
    val fixture: String = "",
    /** euristic://release/... from a new-release notification. */
    val release: com.app.euristic.releases.ReleaseCandidate? = null,
    val releaseAutoplay: Boolean = false,
    /** Titik Temu invite from https://euristic.xbibzsubdo.web.id/join/CODE
     *  or euristic://join/CODE; opens Dengar Bersama with the code filled
     *  in. Null = no join intent at all; "" = a join link whose segment
     *  was junk (sanitizeJoinCode dropped it) and must still land on the
     *  blank join form, never silently on Beranda (KVM 52671395676:
     *  euristic://join/!!! landed Home on API 35 light + API 29). */
    val joinCode: String? = null,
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
    data class Artist(
        val browseId: String,
        val name: String = "",
        val artworkUrl: String = "",
        // KVM fixture only: ArtistScreen seeds labelled sample data.
        val fixture: Boolean = false,
        val initialTopSongs: Boolean = false,
    ) : Route
    data class Release(
        val candidate: com.app.euristic.releases.ReleaseCandidate,
        val autoplay: Boolean = false,
    ) : Route
    data class Podcast(
        val browseId: String,
        val title: String = "",
        val artworkUrl: String = "",
        // KVM fixture only: PodcastScreen seeds labelled sample data.
        val fixture: Boolean = false,
    ) : Route
    data class Poster(val songs: List<Song>, val shareTab: PosterShareTab? = null) : Route
    data object LyricsSettings : Route
    data object LyricsSelection : Route
    data class ListenTogether(val initialCode: String = "") : Route
    data object Recap : Route
    data object Ask : Route
    data class Guess(val daily: Boolean = false) : Route
    data object Ambient : Route
    data object About : Route
    data object Feedback : Route
}

/**
 * Route is a sealed type, not Bundle-saveable by default; without this
 * saver rememberSaveable crashes on first composition. Poster songs are
 * not restored after process death (returns to Main) rather than storing
 * whole Song objects in saved state.
 */
private fun routeToSaved(route: Route): String = when (route) {
    Route.Main -> "main"
    is Route.Search -> "search\u001F${route.initialQuery}"
    Route.Settings -> "settings"
    is Route.Feature ->
        "feature\u001F${route.entry.name}\u001F${route.initialLink}\u001F${route.fixturePreview}\u001F${route.fixtureProgress}"
    is Route.SongList -> "songlist\u001F${route.kind}"
    is Route.PlaylistDetail -> "playlist\u001F${route.playlistId}"
    is Route.Artist ->
        "artist\u001F${route.browseId}\u001F${route.name.replace("\u001F", " ")}\u001F${route.artworkUrl}\u001F${route.fixture}"
    is Route.Podcast ->
        "podcast\u001F${route.browseId}\u001F${route.title.replace("\u001F", " ")}\u001F${route.artworkUrl}\u001F${route.fixture}"
    is Route.Release -> listOf(
        "release",
        route.candidate.id,
        route.candidate.title.replace("\u001F", " "),
        route.candidate.artistName.replace("\u001F", " "),
        route.candidate.artworkUrl,
        route.candidate.type.name,
        route.candidate.kind.name,
        route.candidate.year,
        route.autoplay.toString(),
    ).joinToString("\u001F")
    is Route.Poster -> "main"
    Route.LyricsSettings -> "lyrics-settings"
    Route.LyricsSelection -> "lyrics-selection"
    is Route.ListenTogether -> "listen-together\u001F${route.initialCode}"
    Route.Recap -> "recap"
    Route.Ask -> "ask"
    is Route.Guess -> "guess\u001F${route.daily}"
    Route.Ambient -> "ambient"
    Route.About -> "about"
    Route.Feedback -> "feedback"
}

private fun routeFromSaved(saved: String): Route {
    val parts = saved.split("\u001F")
    return when (parts[0]) {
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
        "artist" -> Route.Artist(
            parts.getOrElse(1) { "" },
            parts.getOrElse(2) { "" },
            parts.getOrElse(3) { "" },
            parts.getOrElse(4) { "false" }.toBoolean(),
        )
        "podcast" -> Route.Podcast(
            parts.getOrElse(1) { "" },
            parts.getOrElse(2) { "" },
            parts.getOrElse(3) { "" },
            parts.getOrElse(4) { "false" }.toBoolean(),
        )
        "release" -> Route.Release(
            com.app.euristic.releases.ReleaseCandidate(
                id = parts.getOrElse(1) { "" },
                title = parts.getOrElse(2) { "" },
                artistName = parts.getOrElse(3) { "" },
                artworkUrl = parts.getOrElse(4) { "" },
                type = runCatching {
                    com.app.euristic.releases.ReleaseType.valueOf(parts.getOrElse(5) { "" })
                }.getOrDefault(com.app.euristic.releases.ReleaseType.UNKNOWN),
                kind = runCatching {
                    com.app.euristic.releases.ReleaseKind.valueOf(parts.getOrElse(6) { "" })
                }.getOrDefault(com.app.euristic.releases.ReleaseKind.ENTRY),
                year = parts.getOrElse(7) { "" },
            ),
            autoplay = parts.getOrElse(8) { "false" }.toBoolean(),
        )
        "ask" -> Route.Ask
        "lyrics-settings" -> Route.LyricsSettings
        "lyrics-selection" -> Route.LyricsSelection
        "listen-together" -> Route.ListenTogether(parts.getOrElse(1) { "" })
        "recap" -> Route.Recap
        "guess" -> Route.Guess(parts.getOrElse(1) { "false" }.toBoolean())
        "ambient" -> Route.Ambient
        "about" -> Route.About
        "feedback" -> Route.Feedback
        else -> Route.Main
    }
}

private val RouteSaver: Saver<Route, String> = Saver(
    save = { routeToSaved(it) },
    restore = { routeFromSaved(it) },
)

/** Back stack survives process death with the route (Poster -> Main). */
private val RouteStackSaver: Saver<List<Route>, String> = Saver(
    save = { stack -> stack.joinToString("\u001E") { routeToSaved(it) } },
    restore = { saved ->
        if (saved.isEmpty()) emptyList()
        else saved.split("\u001E").map { routeFromSaved(it) }
    },
)

/** Navigation depth for push/pop direction (see AnimatedDetailNav). */
private fun routeDepth(route: Route): Int = when (route) {
    Route.Main -> 0
    is Route.Feature, Route.LyricsSettings, Route.LyricsSelection,
    is Route.Poster -> 2
    else -> 1
}

@Composable
fun RootScreen(vm: AppViewModel, intent: RootIntent? = null) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Perf (verdict 18:32, menu kaca ngelag): the root must NOT collect the
    // whole PlayerState -- its position ticks 2x/s while playing and used to
    // recompose the entire tree (pager pages, navbar, mini-player and any
    // open menu/sheet).
    // Root only needs the current song; position/isPlaying/progress are
    // read in leaf composables (MiniPlayerLeaf / IslandLeaf) below.
    val current by remember(vm) {
        vm.playerState.map { it.current }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val message by vm.message.collectAsStateWithLifecycle()
    val localSongs by vm.localSongs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val background = MaterialTheme.colorScheme.background

    var route by rememberSaveable(stateSaver = RouteSaver) { mutableStateOf<Route>(Route.Main) }
    // Explicit back stack (verdict 18:52 audit): before this, every detail
    // screen's back jumped straight to Main -- Settings -> Equalizer ->
    // back landed on Beranda, not Pengaturan. navigate() pushes, goBack()
    // pops with a pop transition; fixtures/deep links reset the stack.
    var backStack by rememberSaveable(stateSaver = RouteStackSaver) {
        mutableStateOf<List<Route>>(emptyList())
    }
    var navForward by remember { mutableStateOf(true) }
    fun navigate(next: Route) {
        if (next == route) return
        navForward = true
        backStack = (backStack + route).takeLast(12)
        route = next
    }
    fun goBack() {
        navForward = false
        route = backStack.lastOrNull() ?: Route.Main
        backStack = backStack.dropLast(1)
    }
    fun resetRoute(next: Route) {
        navForward = routeDepth(next) >= routeDepth(route)
        backStack = emptyList()
        route = next
    }
    // Artist page entry: resolve the song's artist (served artistId, or
    // one exact-name artist search for local/imported songs), then push
    // Route.Artist through the shared slide/spring nav + predictive back.
    fun openArtist(song: Song) {
        vm.resolveArtist(song) { browseId, name, artworkUrl ->
            navigate(Route.Artist(browseId, name, artworkUrl))
        }
    }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var lyricsCardOpen by remember { mutableStateOf(false) }
    // NP reports its same-window video fullscreen up so the seasonal
    // background layer can stop composing entirely there (verdict
    // screenshot 2027-01-02: particles over the fullscreen video).
    var npVideoFullscreen by remember { mutableStateOf(false) }
    // NP <-> mini-player morph (verdict 2026-12-28 17:04): one progress
    // value drives the whole transition -- 0 = mini capsule, 1 = full
    // Now Playing. Dragging NP down / mini up writes it 1:1 from the
    // finger; release springs it to the nearest end (threshold +
    // velocity decide). It is read ONLY inside graphicsLayer blocks
    // below, so morph frames never recompose the tree and nothing
    // animates at rest (idle stays ~0). [npMorphActive] is the coarse
    // composition gate: chrome stays composed while morphing (it is
    // the merge target) and NP stays composed until fully collapsed;
    // at rest exactly one of them exists, as before.
    val npMorph = remember { Animatable(if (showNowPlaying) 1f else 0f) }
    var npMorphActive by remember { mutableStateOf(false) }
    var npMorphDragging by remember { mutableStateOf(false) }
    // Coalesced drag snap: restricted pointer scope cannot call
    // snapTo; cancel+relaunch keeps only the newest move (no queue,
    // no out-of-order landing).
    var npMorphSnapJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun snapMorph(value: Float) {
        npMorphSnapJob?.cancel()
        npMorphSnapJob = scope.launch { npMorph.snapTo(value) }
    }
    // Finger velocity (progress/sec) handed to the release spring so
    // collapse/expand continues at finger speed, no velocity jump.
    var npMorphReleaseVelocity by remember { mutableStateOf(0f) }
    // Layer-phase readers for the morph: graphicsLayer blocks read
    // these updated states (never composition), so a flip invalidates
    // only the layer. Reduce-motion has no morph travel: the card and
    // chrome take their end state in the very frame of the flip,
    // instead of one blank frame while the driver effect snaps.
    val showNowPlayingNow by rememberUpdatedState(showNowPlaying)
    val reduceMotionNow by rememberUpdatedState(settings.reduceMotion)
    fun npMorphQ(): Float = if (reduceMotionNow) {
        if (showNowPlayingNow) 0f else 1f
    } else {
        1f - npMorph.value.coerceIn(0f, 1f)
    }
    // The ONLY way to flip the NP intent. The composition gate is set
    // synchronously BEFORE the flip, in the same snapshot: the first
    // frame after a tap/back/deep-link already has NP and chrome both
    // composed with the morph still at its start value, so chrome
    // alpha (pure morph, below) and the sheet position are continuous
    // and nothing blinks while the driver effect starts the spring.
    // (Before: the flip landed a frame before npMorphActive, chrome
    // AnimatedVisibility started its exit fade over the sheet, then
    // re-entered when the gate arrived -- the reported flicker.)
    // Same-value calls are no-ops so a redundant open/close can never
    // strand the gate with no driver run left to clear it; a flip
    // whose morph already sits at the target (fixture clear+reopen in
    // one frame, drag released at the very end) clears the gate for
    // the same reason.
    fun setShowNowPlaying(open: Boolean) {
        if (showNowPlaying == open) return
        npMorphActive = npMorphDragging ||
            npMorph.value != if (open) 1f else 0f
        showNowPlaying = open
    }
    var fixtureDiagnostics by remember { mutableStateOf(false) }
    // Debug fixture only: Pengaturan Pemutaran screenshot bands
    // (settings-playback/-bottom/-dropdown/-between/-quality/-toggle-*).
    var fixtureSettings by remember { mutableStateOf<String?>(null) }
    // Debug fixture only: freeze predictive back mid-gesture over
    // Pengaturan (tinydroid API 30 has no real predictive gesture).
    var fixturePredictiveBack by remember { mutableStateOf(false) }
    var fixtureLyrics by rememberSaveable { mutableStateOf(false) }
    var fixtureLyricsPanel by rememberSaveable { mutableStateOf("") }
    var fixtureVideo by rememberSaveable { mutableStateOf(false) }
    var fixtureVideoFullscreen by rememberSaveable { mutableStateOf(false) }
    var fixtureLove by rememberSaveable { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    // True only when the song menu was opened from the Now Playing
    // titik-tiga button: the panel then grows out of that button
    // (top-right) instead of right-centred. Reset whenever the menu
    // closes, however it closes, so list menus never inherit it.
    var menuFromNowPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(menuSong) {
        if (menuSong == null) menuFromNowPlaying = false
    }
    var menuPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var menuArtist by remember { mutableStateOf<ArtistMenuTarget?>(null) }
    var menuEntry by remember {
        mutableStateOf<com.app.euristic.data.BrowseEntry?>(null)
    }
    // Beranda entry/taste/streak long-press menu (HomeFeed.kt).
    var homeCardMenu by remember { mutableStateOf<HomeCardMenu?>(null) }
    val homeMenuBridge = remember { HomeMenuBridge() }
    var shareSong by remember { mutableStateOf<Song?>(null) }
    var infoSong by remember { mutableStateOf<Song?>(null) }
    var showOutput by rememberSaveable { mutableStateOf(false) }
    var fixtureQueue by rememberSaveable { mutableStateOf<String?>(null) }
    var fixtureNavbar by rememberSaveable { mutableStateOf<Float?>(null) }
    var fixtureStreak by rememberSaveable { mutableStateOf(false) }
    // Debug flame fixture: displayed-streak override + gallery overlay.
    var fixtureFlameStreak by remember { mutableStateOf<StreakStats?>(null) }
    var fixtureFlameGallery by remember { mutableStateOf(false) }
    var fixtureIsland by rememberSaveable { mutableStateOf(false) }
    var fixtureBlend by rememberSaveable { mutableStateOf(false) }
    var fixtureWeekDetail by rememberSaveable { mutableStateOf(false) }
    // Debug fixture only (home-rich): fully populated Beranda offline.
    var fixtureHomeRich by rememberSaveable { mutableStateOf(false) }
    // Debug fixture only: freeze NP morph mid-gesture (frame sequence).
    var fixtureMorph by rememberSaveable { mutableStateOf<Float?>(null) }

    val pagerState = rememberPagerState(pageCount = { Tab.entries.size })
    // Wide landscape shell: rail + full-width mini bar + crossfade
    // tabs (no pager neighbours composed, no navbar glass). Portrait
    // keeps the pager + liquid navbar exactly as before.
    val wideLandscape = rememberWideLandscape()
    val windowWidthDp = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp().value.toInt()
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    fun goTab(index: Int) {
        resetRoute(Route.Main)
        selectedTab = index
        scope.launch {
            if (wideLandscape || settings.reduceMotion) {
                // Landscape crossfades on selectedTab; keep the pager
                // parked on the same page for rotation back.
                pagerState.scrollToPage(index)
            } else {
                pagerState.animateScrollToPage(
                    index,
                    // Softer glide (was 0.9/260: full-page slide snapped).
                    animationSpec = androidx.compose.animation.core.spring(0.95f, 210f),
                )
            }
        }
    }

    // Morph driver: every open/close path (mini tap, NP close button,
    // back, deep link, drag release) just flips showNowPlaying and the
    // card springs between capsule and full screen from wherever the
    // finger left it. While a drag owns the progress this effect must
    // not fight it -- the gesture coroutine settles it on release.
    LaunchedEffect(showNowPlaying, settings.reduceMotion, fixtureMorph) {
        fixtureMorph?.let { frozen ->
            npMorphActive = true
            npMorph.snapTo(frozen)
            return@LaunchedEffect
        }
        if (npMorphDragging) return@LaunchedEffect
        val target = if (showNowPlaying) 1f else 0f
        if (settings.reduceMotion) {
            npMorphReleaseVelocity = 0f
            npMorph.snapTo(target)
            npMorphActive = false
            return@LaunchedEffect
        }
        if (npMorph.value == target) {
            npMorphReleaseVelocity = 0f
            npMorphActive = false
            return@LaunchedEffect
        }
        npMorphActive = true
        // Capture and clear up front: if a drag/predictive gesture
        // interrupts this spring (snapTo cancels animateTo), no stale
        // finger velocity survives into the next open/close.
        val releaseVelocity = npMorphReleaseVelocity
        npMorphReleaseVelocity = 0f
        npMorph.animateTo(
            target,
            spring(dampingRatio = 0.92f, stiffness = 340f),
            initialVelocity = releaseVelocity,
        )
        npMorphActive = false
    }

    // Gesture-side morph settle (spring back / expand / collapse when
    // the intent flag already matches). A driver animateTo starting
    // mid-settle cancels this one with CancellationException; that
    // must NOT kill the pointerInput detector that called us, so it
    // is swallowed while our own scope is still active.
    val settleMorph: suspend (Float, Float) -> Unit = { target, velocity ->
        var completed = true
        try {
            npMorph.animateTo(
                target,
                spring(dampingRatio = 0.92f, stiffness = 340f),
                initialVelocity = velocity,
            )
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            completed = false
        }
        // Clear the gate only if the morph rests where the intent
        // points: a flip landing in the completion frame has already
        // raised the gate for the next morph, and clearing it here
        // would blink chrome for a frame before the driver re-raises.
        if (completed &&
            npMorph.value == if (showNowPlaying) 1f else 0f
        ) {
            npMorphActive = false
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
            selectedTab = index
            if (index != 0) pagerState.scrollToPage(index)
        }
    }
    LaunchedEffect(pagerState, wideLandscape) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                if (!wideLandscape) selectedTab = page
                val name = when (page) { 1 -> "library"; 2 -> "you"; else -> "home" }
                if (settings.lastTab != name) {
                    vm.updateSettings { it.copy(lastTab = name) }
                }
            }
    }

    val fixtureTitle = stringResource(R.string.app_name)
    val fixtureArtist = stringResource(R.string.unknown_artist)
    val fixtureArtistName = stringResource(R.string.artist_fixture_name)
    val fixtureReleaseTitle = stringResource(R.string.release_fixture_single)
    fun fixtureSong() = Song(
        id = "euristic-fixture", title = fixtureTitle, artist = fixtureArtist,
        // Album slot carries a view-count string exactly like the
        // 2026-12-30 screenshot: it must render once, under the
        // artist, and never duplicated in the NP header.
        album = "11 jt x ditonton", durationMs = 214_000,
        source = SongSource.LOCAL,
    )

    // Debug-fixture queue (KVM screenshot): one played song, the fixture song
    // playing, and several upcoming with real durations so start-time
    // estimates render. Only seeds when the real queue is nearly empty.
    fun fixtureQueueSongs(): List<Song> = listOf(
        Song(id = "euristic-fixture-played", title = "Lagu Tadi", artist = fixtureArtist,
            durationMs = 187_000, source = SongSource.LOCAL),
        fixtureSong(),
        Song(id = "euristic-fixture-next-1", title = "Senja di Jakarta", artist = fixtureArtist,
            durationMs = 310_000, source = SongSource.LOCAL),
        Song(id = "euristic-fixture-next-2", title = "Hujan Bulan Juni", artist = fixtureArtist,
            durationMs = 213_000, source = SongSource.LOCAL),
        Song(id = "euristic-fixture-next-3", title = "Pulang", artist = fixtureArtist,
            durationMs = 193_000, source = SongSource.LOCAL),
        Song(id = "euristic-fixture-next-4", title = "Matimuda", artist = fixtureArtist,
            durationMs = 303_000, source = SongSource.LOCAL),
        Song(id = "euristic-fixture-next-5", title = "Tentang Rasa", artist = fixtureArtist,
            durationMs = 207_000, source = SongSource.LOCAL),
        Song(id = "euristic-fixture-next-6", title = "Akhir Cerita", artist = fixtureArtist,
            durationMs = 327_000, source = SongSource.LOCAL),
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
                menuPlaylist = null
                shareSong = null
                infoSong = null
                showOutput = false
                setShowNowPlaying(false)
                fixtureQueue = null
                fixtureNavbar = null
                fixtureStreak = false
                fixtureFlameStreak = null
                fixtureFlameGallery = false
                fixtureBlend = false
                fixtureWeekDetail = false
                fixtureHomeRich = false
                fixtureMorph = null
                fixtureIsland = false
                fixtureLyrics = false
                fixtureLyricsPanel = ""
                fixtureDiagnostics = false
                fixtureSettings = null
                fixturePredictiveBack = false
                fixtureVideo = false
                fixtureVideoFullscreen = false
                fixtureLove = false
                backStack = emptyList()
                navForward = true
                val fixtureName = request.fixture.lowercase()
                // NP overlay covers routes: a non-NP fixture must close
                // it or the target screen opens invisibly underneath
                // (83c lyrics-settings KVM flake, same root as the
                // dead Make-poster verdict).
                if (fixtureName !in setOf(
                        "nowplaying", "now-playing", "now-playing-video",
                        "now-playing-love", "seasonal-video-fullscreen",
                        "lyrics", "lyrics-word", "lyrics-line", "lyrics-plain",
                        "lyrics-sheet", "lyrics-panel-bahasa", "lyrics-panel-waktu",
                        "lyrics-panel-versi", "lyrics-panel-tampilan",
                        "local-playback", "stream-playback", "queue",
                        "queue-edit", "queue-confirm", "queue-clear",
                    )
                ) {
                    setShowNowPlaying(false)
                }
                val flameDays = fixtureName.removePrefix("flame-").toIntOrNull()
                when {
                    fixtureName == "flame" -> { goTab(0); fixtureFlameGallery = true }
                    // Grey extinguished: had a 45-day streak, last listen
                    // 3 days ago, one recovery token left.
                    fixtureName == "flame-padam" -> {
                        fixtureFlameStreak = StreakStats(
                            current = 0, longest = 45, musicDays = 45,
                            recoveryLeft = 1, listenedToday = false,
                            daysSinceLastListen = 3,
                        )
                        goTab(0)
                    }
                    // At risk: 45-day streak, listened yesterday only.
                    fixtureName == "flame-risk" -> {
                        fixtureFlameStreak = StreakStats(
                            current = 45, longest = 45, musicDays = 45,
                            recoveryLeft = 1, listenedToday = false,
                            daysSinceLastListen = 1,
                        )
                        goTab(0)
                    }
                    flameDays != null && fixtureName.startsWith("flame-") -> {
                        val d = flameDays.coerceAtLeast(0)
                        fixtureFlameStreak = StreakStats(
                            current = d, longest = d, musicDays = d,
                            recoveryLeft = 1, listenedToday = d > 0,
                            daysSinceLastListen = if (d > 0) 0 else null,
                        )
                        goTab(0)
                    }
                    else -> when (fixtureName) {
                    "np-morph-25", "np-morph-50", "np-morph-75", "np-morph-92" -> {
                        if (vm.playerState.value.queue.size < 4) {
                            vm.play(fixtureQueueSongs(), 1)
                        }
                        goTab(0)
                        fixtureMorph = fixtureName.removePrefix("np-morph-").toFloat() / 100f
                        setShowNowPlaying(true)
                    }
                    "seasonal-christmas", "seasonal-new-year", "seasonal-imlek",
                    "seasonal-ramadan", "seasonal-eid", "seasonal-valentine",
                    "seasonal-independence", "seasonal-halloween" -> {
                        goTab(0)
                        vm.updateSettings {
                            it.copy(
                                seasonalMode = "auto",
                                seasonalPreview = when (fixtureName.removePrefix("seasonal-")) {
                                    "new-year" -> "NEW_YEAR"
                                    "eid" -> "EID_FITRI"
                                    "independence" -> "INDEPENDENCE_ID"
                                    else -> fixtureName.removePrefix("seasonal-").uppercase()
                                },
                            )
                        }
                    }
                    "home" -> goTab(0)
                    "home-rich", "beranda-kaya" -> {
                        goTab(0)
                        fixtureHomeRich = true
                    }
                    "library", "local" -> goTab(1)
                    "playlist-badges", "imported-playlists" -> {
                        // Provider playlists + connected/synced sync state,
                        // so the Pustaka sync card is screenshot-able too.
                        vm.library.seedImportedPlaylistFixtures()
                        vm.seedSyncFixture()
                        goTab(1)
                    }
                    "you", "profile" -> goTab(2)
                    "blend", "titik-temu" -> { goTab(2); fixtureBlend = true }
                    "you-week", "pekan-ini" -> { goTab(2); fixtureWeekDetail = true }
                    "recap", "kilas-balik", "stats" -> route = Route.Recap
                    "ask", "tanya" -> route = Route.Ask
                    "guess", "tebak-lagu" -> route = Route.Guess(daily = false)
                    "guess-daily", "tantangan-harian" -> route = Route.Guess(daily = true)
                    "navbar", "navbar-drag", "navbar-mid-drag" -> { goTab(0); fixtureNavbar = 0.85f }
                    "streak" -> { goTab(0); fixtureStreak = true }
                    "search" -> route = Route.Search()
                    "artist", "artis" -> route = Route.Artist(
                        browseId = "fixture-artist",
                        name = fixtureArtistName,
                        fixture = true,
                    )
                    "artist-top", "lagu-teratas" -> route = Route.Artist(
                        browseId = "fixture-artist",
                        name = fixtureArtistName,
                        fixture = true,
                        initialTopSongs = true,
                    )
                    "release-notification", "notifikasi-rilis" -> {
                        // Posts the fixture new-release notification
                        // through the production checker path; the KVM
                        // script opens the shade and taps it.
                        vm.seedReleaseNotificationFixture()
                        goTab(0)
                    }
                    "release", "rilis" -> route = Route.Release(
                        com.app.euristic.releases.ReleaseCandidate(
                            id = "fixture-single-1",
                            title = fixtureReleaseTitle,
                            artistName = fixtureArtistName,
                            type = com.app.euristic.releases.ReleaseType.SINGLE,
                            year = "2026",
                        ),
                    )
                    "podcast", "podkas" -> route = Route.Podcast(
                        browseId = "fixture-podcast",
                        fixture = true,
                    )
                    "settings", "language" -> route = Route.Settings
                    "predictive-back", "back-gesture" -> {
                        // Pengaturan pushed over Kamu, gesture frozen
                        // mid-flight: previous page must show behind.
                        goTab(2)
                        backStack = listOf(Route.Main)
                        fixturePredictiveBack = true
                        route = Route.Settings
                    }
                    "settings-playback", "settings-playback-bottom",
                    "settings-dropdown", "settings-between",
                    "settings-quality", "settings-toggle-on",
                    "settings-toggle-off", "settings-notifications",
                    "settings-appearance" -> {
                        fixtureSettings = fixtureName
                        // Toggle fixtures seed the real switch state so
                        // on/off glass renders truthfully in screenshots.
                        if (fixtureName == "settings-toggle-on") {
                            vm.updateSettings { it.copy(preferUsbDac = true) }
                        } else if (fixtureName == "settings-toggle-off") {
                            vm.updateSettings { it.copy(preferUsbDac = false) }
                        }
                        route = Route.Settings
                    }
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
                        route = Route.Settings
                    }
                    "cache" -> route = Route.Feature(SettingsEntry.CACHE)
                    "eq", "equalizer" -> route = Route.Feature(SettingsEntry.EQUALIZER)
                    "import", "accounts" -> route = Route.Feature(SettingsEntry.ACCOUNTS)
                    "login-ytm", "login-youtube" -> route = Route.Feature(
                        SettingsEntry.ACCOUNTS, initialLogin = "YOUTUBE_MUSIC",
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
                    "listen-together" -> route = Route.ListenTogether()
                    // Fixture: Dengar Bersama with an invite code filled in
                    // (deep-link landing), without touching the network.
                    "listen-together-room", "dengar-bersama" ->
                        route = Route.ListenTogether(initialCode = "DENGAR12")
                    // KVM fixtures for the 10-minute idle deadline states
                    // (no network): waiting countdown, guest joined
                    // (countdown gone), expired with new-code button.
                    "listen-waiting" -> {
                        vm.listenTogether.fixtureStatus(
                            com.app.euristic.listen.ListenStatus.Connected(
                                code = "DENGAR12", isHost = true,
                                participantId = "fixture-host",
                                participants = listOf(
                                    com.app.euristic.listen.RoomParticipant(
                                        "fixture-host", "Host", true,
                                    ),
                                ),
                                expiresAtMs = System.currentTimeMillis() + 9 * 60_000L + 59_000L,
                            ),
                        )
                        route = Route.ListenTogether()
                    }
                    "listen-joined" -> {
                        vm.listenTogether.fixtureStatus(
                            com.app.euristic.listen.ListenStatus.Connected(
                                code = "DENGAR12", isHost = true,
                                participantId = "fixture-host",
                                participants = listOf(
                                    com.app.euristic.listen.RoomParticipant(
                                        "fixture-host", "Host", true,
                                    ),
                                    com.app.euristic.listen.RoomParticipant(
                                        "fixture-guest", "Tamu", false,
                                    ),
                                ),
                                expiresAtMs = 0L,
                            ),
                        )
                        route = Route.ListenTogether()
                    }
                    "listen-expired" -> {
                        vm.listenTogether.fixtureStatus(
                            com.app.euristic.listen.ListenStatus.Error(
                                com.app.euristic.listen.ListenErrorKind.ROOM_EXPIRED,
                                code = "DENGAR12", canRetry = false,
                            ),
                        )
                        route = Route.ListenTogether()
                    }
                    "ambient", "oled", "lockscreen" -> navigate(Route.Ambient)
                    "about", "info-app" -> route = Route.About
                    "feedback" -> route = Route.Feedback
                    "nowplaying", "now-playing", "now-playing-video", "now-playing-love", "seasonal-video-fullscreen", "lyrics", "lyrics-word", "lyrics-line", "lyrics-plain", "lyrics-sheet", "lyrics-panel-bahasa", "lyrics-panel-waktu", "lyrics-panel-versi", "lyrics-panel-tampilan" -> {
                        if (vm.playerState.value.queue.size < 4) {
                            vm.play(fixtureQueueSongs(), 1)
                            if (vm.playerState.value.repeatMode == androidx.media3.common.Player.REPEAT_MODE_OFF) {
                                vm.player.cycleRepeat()
                            }
                        }
                        fixtureLyrics = request.fixture.lowercase().startsWith("lyrics")
                        fixtureLyricsPanel = when (request.fixture.lowercase()) {
                            "lyrics-sheet" -> "sheet"
                            "lyrics-panel-bahasa" -> "bahasa"
                            "lyrics-panel-waktu" -> "waktu"
                            "lyrics-panel-versi" -> "versi"
                            "lyrics-panel-tampilan" -> "tampilan"
                            else -> ""
                        }
                        fixtureVideo =
                            request.fixture.equals("now-playing-video", ignoreCase = true) ||
                                request.fixture.equals(
                                    "seasonal-video-fullscreen",
                                    ignoreCase = true,
                                )
                        // Seasonal preview ON + video fullscreen: the
                        // screenshot must show a clean fullscreen
                        // surface with zero particles (verdict
                        // 2027-01-02).
                        fixtureVideoFullscreen = request.fixture.equals(
                            "seasonal-video-fullscreen",
                            ignoreCase = true,
                        )
                        if (fixtureVideoFullscreen) {
                            vm.updateSettings {
                                it.copy(
                                    seasonalMode = "auto",
                                    seasonalPreview = "NEW_YEAR",
                                )
                            }
                        }
                        fixtureLove =
                            request.fixture.equals("now-playing-love", ignoreCase = true)
                        setShowNowPlaying(true)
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
                        setShowNowPlaying(true)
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
                        setShowNowPlaying(true)
                    }
                    "queue", "queue-edit", "queue-confirm", "queue-clear" -> {
                        if (vm.playerState.value.current == null) vm.play(listOf(fixtureSong()), 0)
                        fixtureQueue = when (request.fixture.lowercase()) {
                            "queue-edit" -> "edit"
                            "queue-confirm", "queue-clear" -> "confirm"
                            else -> "queue"
                        }
                    }
                    "context", "menu", "song-context" -> {
                        route = Route.Main
                        menuSong = vm.playerState.value.current ?: fixtureSong()
                    }
                    "song-context-current" -> {
                        // Menu of the song that is playing (verdict
                        // 2026-12-30): queue trio must be absent,
                        // sound/ambient present.
                        route = Route.Main
                        val fixture = fixtureSong()
                        vm.play(listOf(fixture), 0)
                        menuFromNowPlaying = true
                        menuSong = fixture
                    }
                    "playlist-context", "playlist-menu" -> {
                        // Seeded + pinned fixture playlist so the menu
                        // screenshot shows collage header and both
                        // "Ada di" checks; idempotent by name.
                        route = Route.Main
                        val fixtureName = "Euristic fixture menu playlist"
                        val existing = vm.library.playlists.value
                            .firstOrNull { it.name == fixtureName }
                        val fixturePlaylist = existing ?: vm.library.createPlaylist(
                            fixtureName, fixtureQueueSongs().take(5),
                        )
                        if (!vm.library.isPlaylistPinned(fixturePlaylist.id)) {
                            vm.library.togglePlaylistPin(fixturePlaylist.id)
                        }
                        menuPlaylist = fixturePlaylist
                    }
                    "playlist-detail", "detail-playlist" -> {
                        // Imported YTM playlist detail, 134 songs, emoji
                        // title (verdict HP 2026-12-29 "Mode Cool 134
                        // songs": header squeezed into a vertical letter
                        // column, actions floating mid-screen, English
                        // UI). Emoji title + source badge + actions must
                        // stay readable, default Indonesian.
                        val fixtureName = "Mode Cool 😎🔥"
                        val existing = vm.library.playlists.value
                            .firstOrNull { it.name == fixtureName }
                        val fixturePlaylist = existing ?: vm.library.createPlaylist(
                            fixtureName,
                            (1..134).map { index ->
                                Song(
                                    id = "euristic-fixture-pl134-$index",
                                    title = "Lagu Contoh Nomor $index",
                                    artist = fixtureArtist,
                                    durationMs = 180_000L + index * 1_000L,
                                    source = SongSource.YOUTUBE,
                                )
                            },
                            origin = "YOUTUBE",
                            sourcePlaylistId = "euristic-fixture-mode-cool",
                        )
                        route = Route.PlaylistDetail(fixturePlaylist.id)
                    }
                    "context-drag", "menu-drag" -> {
                        // Long-press-drag proof: seeded playlist opened as
                        // a detail list so the KVM script can hold a song
                        // row, slide into the menu and release on a row.
                        val fixtureName = "Euristic fixture menu playlist"
                        val existing = vm.library.playlists.value
                            .firstOrNull { it.name == fixtureName }
                        val fixturePlaylist = existing ?: vm.library.createPlaylist(
                            fixtureName, fixtureQueueSongs().take(5),
                        )
                        route = Route.PlaylistDetail(fixturePlaylist.id)
                    }
                    "share" -> {
                        route = Route.Main
                        shareSong = vm.playerState.value.current ?: fixtureSong()
                    }
                    "poster", "poster-editor", "poster-export" ->
                        route = Route.Poster(listOf(vm.playerState.value.current ?: fixtureSong()))
                    "poster-share-video", "poster-share-motion", "poster-share-image" ->
                        route = Route.Poster(
                            listOf(vm.playerState.value.current ?: fixtureSong()),
                            shareTab = when (fixtureName) {
                                "poster-share-motion" -> PosterShareTab.MOTION
                                "poster-share-image" -> PosterShareTab.IMAGE
                                else -> PosterShareTab.VIDEO
                            },
                        )
                    "info", "song-info" -> {
                        route = Route.Main
                        infoSong = vm.playerState.value.current ?: fixtureSong()
                    }
                    "output" -> {
                        route = Route.Main
                        showOutput = true
                    }
                    // Island lives only over NP + lyrics card (below),
                    // so its fixture opens exactly that context instead
                    // of parking the pill over the Beranda header.
                    "island", "dynamic-island" -> {
                        if (vm.playerState.value.queue.size < 4) {
                            vm.play(fixtureQueueSongs(), 1)
                        }
                        fixtureLyrics = true
                        fixtureIsland = true
                        setShowNowPlaying(true)
                    }
                    "widget", "background" -> goTab(0)
                    else -> goTab(0)
                    }
                }
            }
            request.joinCode != null -> {
                // Host tapping their own invite link while already on
                // Dengar Bersama must not stack a second copy of the
                // screen over the connected session. A blank code (junk
                // segment) still opens the blank join form.
                if (route !is Route.ListenTogether) {
                    navigate(Route.ListenTogether(initialCode = request.joinCode))
                }
            }
            request.release != null ->
                navigate(Route.Release(request.release, request.releaseAutoplay))
            request.importLink.isNotBlank() ->
                navigate(Route.Feature(SettingsEntry.ACCOUNTS, initialLink = request.importLink))
            request.openSearch -> navigate(Route.Search(request.searchQuery))
            request.openNowPlaying -> setShowNowPlaying(true)
            request.tab != null -> goTab(request.tab)
        }
    }

    // Snackbar messages from string resources.
    val messageText = message?.let { msg ->
        msg.raw ?: stringResource(msg.resId, *msg.args.toTypedArray())
    }
    LaunchedEffect(messageText) {
        if (messageText != null) {
            // Replace, never queue: a new message dismisses the current
            // snackbar instead of stacking seconds of toasts over the
            // lyrics/content. Same-message repeats are already deduped
            // in AppViewModel.
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(
                messageText,
                duration = androidx.compose.material3.SnackbarDuration.Short,
            )
            vm.clearMessage()
        }
    }

    // Chrome height = navigationBars inset + 8dp pad + navbar 64dp
    // (72dp at fontScale > 1.3, matching TonalSliderNavbar) +
    // mini-player 62dp + 7dp gap when a song is loaded (ref9: capsule
    // sits 6-8dp above the navbar). Content
    // padding must clear ALL of that plus the lens: it protrudes
    // above the bar (more while pressed, scaleY 1.10) and casts a
    // 16dp shadow, and the old 104/176dp left only ~23dp above the
    // chrome, so the last Beranda text sat under the lens/shadow
    // (verdict 2026-12-28). 128/200dp leaves ~48dp of clear space
    // above the chrome at rest, lens and shadow included.
    val navBarInset = WindowInsets.navigationBars.asPaddingValues()
        .calculateBottomPadding()
    val currentFontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val navbarExtra = if (currentFontScale > 1.3f) 8.dp else 0.dp
    // Wide landscape mini-player dock reserve. Reserving this height
    // on CleanDetailNav itself prevents the docked capsule from ever
    // overlapping visible page content (e.g. Kamu streak card /
    // Terakhir Diputar). The reserve depends ONLY on a song being
    // loaded, never on NP open/close: it used to drop the frame NP
    // opened (before the morph gate arrived) and return the frame it
    // closed, so the whole page under the sheet jumped 200<->128dp
    // (portrait bottomPadding below had the same defect).
    val landscapeMiniReserved = wideLandscape &&
        route != Route.Ambient &&
        current != null
    val landscapeMiniDock = if (landscapeMiniReserved) {
        navBarInset + landscapeMiniPlayerDockDp(
            hasMiniPlayer = true,
            fontScale = currentFontScale,
        ).dp
    } else {
        0.dp
    }
    val bottomPadding = PaddingValues(
        bottom = if (wideLandscape) {
            // When the mini-player dock is reserved on CleanDetailNav itself,
            // scroll content only needs clean breathing room above the dock edge.
            if (landscapeMiniReserved) 20.dp else navBarInset + 28.dp
        } else {
            navBarInset + navbarExtra + run {
                // Compact multi-window/floating heights: chrome
                // padding shrinks so content is not buried.
                val compact = with(androidx.compose.ui.platform.LocalDensity.current) {
                    androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() < 560.dp
                }
                when {
                    // Reserve is invariant while a song is loaded,
                    // NP open or closed (see landscape dock above).
                    current != null -> if (compact) 150.dp else 200.dp
                    compact -> 96.dp
                    else -> 128.dp
                }
            }
        },
    )
    // Solid tonal chrome: no backdrop sampling at any tier (2027-01-01).

    // Prewarm the NP-size artwork while the mini-player is showing:
    // NP requests a much larger decode (tier cap 640-960px) than the
    // mini capsule (144-192px), so without this the first NP frame
    // was the flat placeholder and the cover popped in mid-morph
    // once Coil finished. Same request shape as Artwork() so the
    // memory-cache key matches exactly; one song at a time, the
    // enqueue is disposed when the track changes.
    val rootContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(current?.artworkUrl) {
        val url = current?.artworkUrl.orEmpty()
        if (url.isBlank()) return@LaunchedEffect
        val requestPx = DeviceTierPolicy.npArtworkPx(
            DeviceTierDetector.tier(rootContext),
        )
        val disposable = coil3.SingletonImageLoader.get(rootContext).enqueue(
            coil3.request.ImageRequest.Builder(rootContext)
                .data(
                    com.app.euristic.data.RendererParser
                        .resizeArtwork(url, requestPx),
                )
                .size(requestPx, requestPx)
                .crossfade(false)
                .build(),
        )
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            disposable.dispose()
        }
    }

    // Seasonal decoration z-order (user correction 2027-01-02):
    // background -> seasonal -> content/artwork/cards/text/controls.
    // It lives INSIDE each nav page (CleanDetailNav: page background,
    // seasonal, page content), never as a top overlay: NP, its inline
    // video, the mini capsule and the navbar all draw over it, and
    // opaque surfaces (QR camera, poster canvas) cover it. It also
    // stops composing entirely where it cannot be seen or must not
    // run: video fullscreen, NP fully open (sheet covers it; keeping
    // its 30fps canvas alive behind NP only stole GPU from the morph
    // and lyrics), poster editor, ambient, and the QR route. During
    // the NP morph it stays composed (visible in the uncovered part
    // of Beranda, covered progressively by the sheet) and fades
    // smoothly back in when it returns. Alpha is read in the layer
    // phase; composition flips only at the fade ends.
    val seasonalRoute = route
    val seasonalWanted = !npVideoFullscreen &&
        !(showNowPlaying && !npMorphActive) &&
        seasonalRoute !is Route.Poster &&
        seasonalRoute != Route.Ambient &&
        !(seasonalRoute is Route.Feature &&
            seasonalRoute.entry == SettingsEntry.QR)
    val seasonalAlpha = remember { Animatable(1f) }
    LaunchedEffect(seasonalWanted, settings.reduceMotion) {
        seasonalAlpha.animateTo(
            if (seasonalWanted) 1f else 0f,
            tween(
                when {
                    settings.reduceMotion -> 0
                    seasonalWanted -> 260
                    else -> 160
                },
            ),
        )
    }
    val seasonalComposed by remember {
        derivedStateOf { seasonalAlpha.value > 0.01f }
    }

    // Predictive back: Now Playing card follows the gesture over the
    // route underneath (already composed). Route pops are handled by
    // CleanDetailNav, which reveals the previous route behind the
    // foreground card -- transforming the whole content box here
    // shrank BOTH pages over the empty top wash (verdict 2026-12-30:
    // back from Pengaturan = stiff box over brown). Inner surfaces
    // (settings section, font picker, QR scanner, editors) register
    // their own handler later in composition and win the gesture.
    // NP predictive back drives npMorph itself -- the one and only
    // transform on the card. It used to layer predictiveBackModifier
    // (slideX + scale + radius) on top of the morph sheet: on commit
    // that transform sprang back to identity WHILE the morph slid
    // the sheet down, a double-transform ghost. Now progress lowers
    // the sheet part-way (chrome alpha stays 0 until the merge
    // stretch, so no chrome ghosts in), commit flips the intent and
    // the driver springs the morph to 0, cancel springs it back to
    // 1. Registered here, before the NP content, so inner handlers
    // (queue sheet, video fullscreen) still win the gesture, exactly
    // as with the old modifier. A plain back press arrives as an
    // empty flow and commits immediately. Reduce-motion: no travel,
    // commit is the instant flip.
    PredictiveBackHandler(enabled = showNowPlaying) { events ->
        val reduceMotionAtStart = reduceMotionNow
        val startMorph = npMorph.value
        if (!reduceMotionAtStart) {
            // The gesture owns the morph like a drag does: the driver
            // effect must not fight it if the intent flips mid-gesture.
            npMorphDragging = true
            npMorphActive = true
        }
        try {
            events.collect { event ->
                if (!reduceMotionNow) {
                    npMorph.snapTo(
                        startMorph * (1f - 0.30f *
                            PredictiveBackMath.eased(event.progress)),
                    )
                }
            }
            if (!reduceMotionAtStart) npMorphDragging = false
            if (showNowPlaying) {
                setShowNowPlaying(false)
            } else {
                // Intent already flipped mid-gesture and the driver
                // stood down for the drag: settle here instead.
                scope.launch { settleMorph(0f, 0f) }
            }
        } catch (cancelled: CancellationException) {
            // Gesture cancelled (or the handler was disabled by a
            // mid-gesture flip, which cancels this coroutine): settle
            // from the composition scope, toward wherever the intent
            // now points, so the morph can never strand part-way.
            if (!reduceMotionAtStart) {
                npMorphDragging = false
                scope.launch {
                    settleMorph(if (showNowPlaying) 1f else 0f, 0f)
                }
            }
        }
    }

    // Plain dark background on Beranda/Pustaka/Kamu/Pencarian
    // (user correction 2027-01-01 vs Auvalys screenshots): NO
    // artwork tint wash, NO blur -- blur belongs to Now Playing,
    // menus and dialogs only. Also drops the root artwork bitmap
    // decode + seed extraction that fed the wash.
    val topWash = remember(background) { SolidColor(background) }
    Box(Modifier.fillMaxSize()) {
        // Plain content layer: nothing samples or re-records it.
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalWideLandscape provides wideLandscape) {
            CleanDetailNav(
                targetState = route,
                depth = ::routeDepth,
                forward = navForward,
                reduceMotion = settings.reduceMotion,
                background = topWash,
                previousState = backStack.lastOrNull(),
                predictiveBackEnabled = route != Route.Main && !showNowPlaying,
                onPredictiveBack = { goBack() },
                seasonalSettings = settings,
                seasonalAlpha = seasonalAlpha,
                seasonalComposed = seasonalComposed || seasonalWanted,
                // Freeze the seasonal canvas during the NP morph so
                // its frame budget goes to the sheet alone.
                seasonalPaused = npMorphActive,
                // Freeze Beranda animations (EqBars, streak flame,
                // skeleton) while NP fully covers them: their bounds
                // still read "on screen" under the sheet, so they
                // kept redrawing at 30fps behind NP. Flips only at
                // morph end (covered) / close start (still covered),
                // never mid-morph.
                contentReduceMotion = settings.reduceMotion ||
                    (showNowPlaying && !npMorphActive),
                fixturePredictiveProgress = if (fixturePredictiveBack) 0.55f else null,
                // Wide landscape: content starts right of the rail AND ends above
                // the docked mini-player slot when active (Now Playing stays full-bleed).
                modifier = Modifier.fillMaxSize().padding(
                    start = if (wideLandscape) LANDSCAPE_RAIL_WIDTH_DP.dp else 0.dp,
                    bottom = landscapeMiniDock,
                ),
                label = "rootNav",
            ) { currentRoute ->
            when (currentRoute) {
                Route.Main -> {
                    // One TabPage definition, two shells: portrait
                    // pager (swipe + lens sync), wide-landscape
                    // crossfade (220ms tween, alpha only -- the
                    // lightest tab transition, neighbours are not
                    // kept composed at rest).
                    val tabPage: @Composable (Int) -> Unit = { page ->
                        TabPage(
                            vm = vm,
                            page = page,
                            bottomPadding = bottomPadding,
                            fixtureStreakSheet = fixtureStreak,
                            fixtureStreak = fixtureFlameStreak,
                            fixtureHomeRich = fixtureHomeRich,
                            fixtureBlend = fixtureBlend,
                            fixtureWeekDetail = fixtureWeekDetail,
                            homeMenuBridge = homeMenuBridge,
                            onOpenPlaylist = { navigate(Route.PlaylistDetail(it.id)) },
                            onPlaylistMenu = { menuPlaylist = it },
                            onSongMenu = { menuSong = it },
                            onOpenBrowseEntry = { entry ->
                                navigate(
                                    if (entry.kind ==
                                        com.app.euristic.data.BrowseEntry.Kind.PODCAST
                                    ) {
                                        Route.Podcast(entry.id, entry.title, entry.artworkUrl)
                                    } else {
                                        Route.Artist(entry.id, entry.title, entry.artworkUrl)
                                    },
                                )
                            },
                            onCardMenu = { homeCardMenu = it },
                            onOpenSongs = { kind -> navigate(Route.SongList(kind)) },
                            onOpenAccounts = {
                                navigate(Route.Feature(SettingsEntry.ACCOUNTS))
                            },
                            onOpenArtistSong = { song -> openArtist(song) },
                            onArtistMenu = { menuArtist = it },
                            onNavigateEntry = { entry ->
                                navigate(
                                    when (entry) {
                                        SettingsEntry.ABOUT -> Route.About
                                        SettingsEntry.FEEDBACK -> Route.Feedback
                                        SettingsEntry.AMBIENT -> Route.Ambient
                                        SettingsEntry.LISTEN_TOGETHER -> Route.ListenTogether()
                                        SettingsEntry.LYRICS -> Route.LyricsSettings
                                        else -> Route.Feature(entry)
                                    },
                                )
                            },
                            onOpenSettings = { navigate(Route.Settings) },
                            onOpenRecap = { navigate(Route.Recap) },
                            onOpenGuess = { daily -> navigate(Route.Guess(daily)) },
                            onOpenListenTogether = { navigate(Route.ListenTogether()) },
                            onOpenAsk = { navigate(Route.Ask) },
                        )
                    }
                    if (wideLandscape) {
                        // Sequential fade, NOT Crossfade: the old page
                        // is gone (110ms) before the new one becomes
                        // readable (delayed 170ms fade+rise), so two
                        // screens' text is never superimposed
                        // (double-exposure verdict 2026-12-28 17:02).
                        // Total 280ms, layer-phase only.
                        AnimatedContent(
                            targetState = selectedTab,
                            transitionSpec = {
                                if (settings.reduceMotion) {
                                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                } else {
                                    (fadeIn(
                                        tween(170, delayMillis = 100, easing = EuristicMotion.easing),
                                    ) + slideInHorizontally(
                                        tween(270, easing = EuristicMotion.easing),
                                    ) { it / 24 }) togetherWith
                                        fadeOut(tween(110, easing = EuristicMotion.easing))
                                }
                            },
                            modifier = Modifier.fillMaxSize().statusBarsPadding()
                                .testTag("main_crossfade"),
                            label = "tabCrossfade",
                        ) { page ->
                            Box(Modifier.fillMaxSize()) {
                                tabPage(page)
                            }
                        }
                    } else {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize().statusBarsPadding()
                                .testTag("main_pager"),
                            // 0, not 1: the neighbour tab stayed
                            // composed, so its covers downloaded+
                            // decoded alongside the visible tab
                            // (user: images render all at once).
                            // Swipe composes the next page on demand.
                            beyondViewportPageCount = 0,
                        ) { page ->
                            // No alpha/scale depth: the old 0.82-alpha
                            // + shrink made both tabs' text shimmer/
                            // read through each other mid-slide. The
                            // page itself is transparent now (seasonal
                            // decoration sits behind it in the nav
                            // page and must show in empty areas);
                            // pages tile edge to edge without
                            // overlapping, so no text stacks.
                            Box(
                                Modifier.fillMaxSize(),
                            ) { tabPage(page) }
                        }
                    }
                }
                is Route.Search -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    SearchScreen(
                        vm = vm,
                        onSongMenu = { menuSong = it },
                        onBack = { goBack() },
                        onOpenAsk = { navigate(Route.Ask) },
                        onOpenPodcast = { entry ->
                            navigate(Route.Podcast(entry.id, entry.title, entry.artworkUrl))
                        },
                        onOpenEntry = { entry ->
                            // Strict chip entries open their own page:
                            // artist -> artist page, album/playlist ->
                            // release page (browse songs), podcast ->
                            // show page. Never artist-page-for-album.
                            navigate(
                                when (entry.kind) {
                                    com.app.euristic.data.BrowseEntry.Kind.ARTIST ->
                                        Route.Artist(
                                            entry.id, entry.title,
                                            entry.artworkUrl,
                                        )
                                    com.app.euristic.data.BrowseEntry.Kind.PODCAST ->
                                        Route.Podcast(
                                            entry.id, entry.title,
                                            entry.artworkUrl,
                                        )
                                    else -> Route.Release(
                                        com.app.euristic.releases
                                            .ReleaseCandidate(
                                                id = entry.id,
                                                title = entry.title,
                                                artistName = entry.subtitle
                                                    .split("•", "·")
                                                    .map { it.trim() }
                                                    .firstOrNull {
                                                        it.lowercase() !in
                                                            setOf(
                                                                "album",
                                                                "single",
                                                                "ep",
                                                                "playlist",
                                                            ) && !it.matches(
                                                                Regex(
                                                                    "(19|20)\\d{2}",
                                                                ),
                                                            )
                                                    }.orEmpty(),
                                                artworkUrl = entry.artworkUrl,
                                                year = entry.year,
                                            ),
                                    )
                                },
                            )
                        },
                        onOpenPlaylist = { playlist ->
                            navigate(Route.PlaylistDetail(playlist.id))
                        },
                        onArtistMenu = { menuArtist = it },
                        onEntryMenu = { menuEntry = it },
                        initialQuery = currentRoute.initialQuery,
                        bottomPadding = bottomPadding,
                    )
                }
                Route.Settings -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    SettingsScreen(
                        vm = vm,
                        onBack = { goBack() },
                        onNavigate = { entry ->
                            navigate(
                                when (entry) {
                                    SettingsEntry.ABOUT -> Route.About
                                        SettingsEntry.FEEDBACK -> Route.Feedback
                                    SettingsEntry.LYRICS -> Route.LyricsSettings
                                    SettingsEntry.AMBIENT -> Route.Ambient
                                    SettingsEntry.LISTEN_TOGETHER -> Route.ListenTogether()
                                    else -> Route.Feature(entry)
                                },
                            )
                        },
                        onConnectService = { service ->
                            navigate(
                                Route.Feature(
                                    SettingsEntry.ACCOUNTS, initialLogin = service.name,
                                ),
                            )
                        },
                        bottomPadding = bottomPadding,
                        initialSection = when {
                            fixtureDiagnostics -> "diagnostics"
                            fixtureSettings == "settings-notifications" -> "notifications"
                            fixtureSettings == "settings-appearance" -> "appearance"
                            fixtureSettings != null -> "playback"
                            else -> null
                        },
                        fixture = fixtureSettings,
                    )
                }
                is Route.Feature -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    FeatureRoute(
                        vm = vm, entry = currentRoute.entry,
                        initialLink = currentRoute.initialLink,
                        fixturePreview = currentRoute.fixturePreview,
                        fixtureProgress = currentRoute.fixtureProgress,
                        initialLogin = currentRoute.initialLogin,
                        bottomPadding = bottomPadding,
                        onBack = { goBack() },
                        onQrResult = { link ->
                            navigate(Route.Feature(SettingsEntry.ACCOUNTS, initialLink = link))
                        },
                    )
                }
                is Route.SongList -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    SongListRoute(vm, currentRoute.kind, bottomPadding,
                        onBack = { goBack() }, onSongMenu = { menuSong = it },
                        onArtistClick = { openArtist(it) })
                }
                is Route.PlaylistDetail -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    PlaylistRoute(vm, currentRoute.playlistId, bottomPadding,
                        onBack = { goBack() }, onSongMenu = { menuSong = it },
                        onPlaylistMenu = { menuPlaylist = it },
                        onArtistClick = { openArtist(it) })
                }
                // Artist hero is full-bleed under the status bar (reference
                // frame), so no statusBarsPadding wrapper here; the screen
                // pads its own top bar.
                is Route.Artist -> ArtistScreen(
                    vm = vm,
                    browseId = currentRoute.browseId,
                    initialName = currentRoute.name,
                    initialArtworkUrl = currentRoute.artworkUrl,
                    fixture = currentRoute.fixture,
                    initialTopSongs = currentRoute.initialTopSongs,
                    onBack = { goBack() },
                    onSongMenu = { menuSong = it },
                    onOpenArtist = { entry ->
                        navigate(Route.Artist(entry.id, entry.title, entry.artworkUrl))
                    },
                    bottomPadding = bottomPadding,
                )
                is Route.Release -> ReleaseScreen(
                    vm = vm,
                    candidate = currentRoute.candidate,
                    autoplay = currentRoute.autoplay,
                    onBack = { goBack() },
                    onSongMenu = { menuSong = it },
                    bottomPadding = bottomPadding,
                )
                is Route.Podcast -> PodcastScreen(
                    vm = vm,
                    browseId = currentRoute.browseId,
                    initialTitle = currentRoute.title,
                    initialArtworkUrl = currentRoute.artworkUrl,
                    fixture = currentRoute.fixture,
                    onBack = { goBack() },
                    onSongMenu = { menuSong = it },
                    bottomPadding = bottomPadding,
                )
                is Route.Poster -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    PosterEditorScreen(
                        vm = vm, initialSongs = currentRoute.songs,
                        onBack = { goBack() },
                        bottomPadding = bottomPadding,
                        initialShareTab = currentRoute.shareTab,
                    )
                }
                Route.LyricsSettings -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    LyricsSettingsScreen(
                        vm = vm, onBack = { goBack() },
                        bottomPadding = bottomPadding,
                    )
                }
                Route.LyricsSelection -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    LyricsSelectionScreen(
                        vm = vm, onBack = { goBack() },
                        bottomPadding = bottomPadding,
                    )
                }
                is Route.ListenTogether -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    ListenTogetherScreen(
                        vm = vm, onBack = { goBack() },
                        bottomPadding = bottomPadding,
                        initialCode = currentRoute.initialCode,
                    )
                }
                Route.Ask -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    AskScreen(
                        vm = vm,
                        onBack = { goBack() },
                        onOpenLyrics = { setShowNowPlaying(true) },
                        onNavigate = { entry -> navigate(Route.Feature(entry)) },
                        onOpenSettings = { navigate(Route.Settings) },
                        onOpenLibrary = { goTab(1) },
                    )
                }
                Route.Recap -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    RecapScreen(
                        vm = vm,
                        onBack = { goBack() },
                        bottomPadding = bottomPadding,
                    )
                }
                is Route.Guess -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    GuessSongScreen(
                        vm = vm,
                        onBack = { goBack() },
                        initialDaily = currentRoute.daily,
                        bottomPadding = bottomPadding,
                    )
                }
                Route.Ambient -> AmbientScreen(vm = vm, onClose = { goBack() })
                Route.About -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    AboutScreen(
                        onBack = { goBack() },
                        onFeedback = { navigate(Route.Feedback) },
                        bottomPadding = bottomPadding,
                    )
                }
                Route.Feedback -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    FeedbackScreen(
                        onBack = { goBack() },
                        bottomPadding = bottomPadding,
                    )
                }
            }
            }
            }

            if (fixtureFlameGallery) {
                StreakFlameFixtureScreen()
            }

            // Now Playing card: morphs to/from the mini capsule
            // (verdict 17:04) instead of slide+fade over the tab
            // (that fade was another double-exposure). The card is
            // opaque; as progress 1 -> 0 it slides down with the
            // finger, shrinks toward the capsule's width/height and
            // bottom anchor, rounds its corners, and only fades in
            // the last stretch while the mini capsule + navbar fade
            // in underneath -- artwork/title/controls merge into the
            // capsule. All transforms are graphicsLayer-only (read
            // of npMorph in the layer phase): no recomposition, no
            // layout, no extra blur per frame at 120Hz.
            if ((showNowPlaying || npMorphActive) && current != null) {
                val lyricsOpenNow by rememberUpdatedState(lyricsCardOpen)
                // Quantized corner shapes: a fresh RoundedCornerShape
                // per layer frame forced a full-screen clip-path
                // rebuild every morph frame on the G99. 2dp steps are
                // invisible in motion and the shape object is stable
                // between steps.
                val npSheetShapes = remember {
                    List(16) { RoundedCornerShape((it * 2).dp) }
                }
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            val q = npMorphQ()
                            // Wide landscape capsule is bottom-right
                            // at 52% width; portrait capsule is
                            // centred at ~92% width.
                            // Slide down as a sheet, uniform scale
                            // only: the old scaleY 1->0.08 squash
                            // gepeng-ed the whole NP into a flat
                            // strip sitting on the navbar (verdict
                            // HP 2027-01-01). Content never distorts;
                            // the card exits below the screen and
                            // chrome swaps in at the merge point.
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                            val uniform = 1f - 0.04f * q
                            scaleX = uniform
                            scaleY = uniform
                            translationY = size.height * q
                            // Opaque sequential (double-exposure
                            // verdict): the card never fades, so NP
                            // text and the screen under it are never
                            // readable superimposed; chrome swaps in
                            // only at the merge point (alphas below).
                            alpha = 1f
                            shape = npSheetShapes[
                                (q * 15f).toInt().coerceIn(0, 15)
                            ]
                            clip = q > 0.001f
                            // No shadowElevation: animating it per
                            // frame re-rendered a full-screen shadow
                            // on every morph frame (frame drops read
                            // as flicker on the G99) for a shadow that
                            // is barely visible over the dark page.
                            shadowElevation = 0f
                        }
                        .background(topWash)
                        // Drag-down-to-mini, observed in Initial so
                        // taps/buttons/seekbar keep working: only a
                        // downward-dominant drag starting on the
                        // album/header zone (top 62%, or top 18%
                        // while the lyrics card owns the rest for
                        // scrolling) locks, then moves are consumed
                        // (cancelling the child press/artwork swipe,
                        // which already springs home on vertical).
                        // Ideal hook (NowPlaying.kt, other worker):
                        // report drag from the artwork/header itself
                        // so the zone test can go away -- see report.
                        .pointerInput(Unit) {
                            val thresholdPx = 110.dp.toPx()
                            val flingPxPerSec = 700.dp.toPx()
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitPointerEvent(PointerEventPass.Initial)
                                        .changes.firstOrNull {
                                            it.pressed && !it.previousPressed
                                        } ?: continue
                                    // Per-gesture: rotation-safe.
                                    val collapsePx = size.height.toFloat()
                                    val zoneLimit = size.height *
                                        if (lyricsOpenNow) 0.18f else 0.62f
                                    if (down.position.y > zoneLimit || reduceMotionNow) {
                                        continue
                                    }
                                    val id = down.id
                                    val downPos = down.position
                                    val tracker = VelocityTracker()
                                    tracker.addPosition(down.uptimeMillis, down.position)
                                    var locked = false
                                    var cancelled = false
                                    var released = false
                                    // Morph at lock: grabbing the sheet
                                    // mid-open-spring continues from
                                    // where it is instead of jumping
                                    // to full before following.
                                    var startMorph = 1f
                                    while (!released) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes
                                            .firstOrNull { it.id == id } ?: continue
                                        if (event.changes.any {
                                                it.id != id && it.pressed && !it.previousPressed
                                            }
                                        ) {
                                            cancelled = true
                                        }
                                        if (change.pressed) {
                                            tracker.addPosition(
                                                change.uptimeMillis, change.position,
                                            )
                                            val total = change.position - downPos
                                            if (!locked && !cancelled &&
                                                total.y > viewConfiguration.touchSlop &&
                                                total.y > abs(total.x) * 1.4f
                                            ) {
                                                locked = true
                                                startMorph = npMorph.value
                                                npMorphDragging = true
                                                npMorphActive = true
                                            }
                                            if (locked) {
                                                change.consume()
                                                // 1:1 finger -> progress,
                                                // snapped directly in this
                                                // gesture coroutine: a
                                                // launch per move queued
                                                // coroutines that could land
                                                // late/out of order. snapTo
                                                // suspending here only
                                                // coalesces buffered moves;
                                                // total is cumulative from
                                                // the down point, so tracking
                                                // stays exact.
                                                snapMorph(
                                                    (startMorph -
                                                        total.y.coerceAtLeast(0f) /
                                                        collapsePx).coerceIn(0f, 1f),
                                                )
                                            }
                                        } else {
                                            released = true
                                            if (locked) {
                                                change.consume()
                                                val total = change.position - downPos
                                                val velocityY =
                                                    tracker.calculateVelocity().y
                                                val collapse = !cancelled &&
                                                    (total.y > thresholdPx ||
                                                        (velocityY > flingPxPerSec &&
                                                            total.y > 24.dp.toPx()))
                                                npMorphDragging = false
                                                if (collapse && showNowPlaying) {
                                                    npMorphReleaseVelocity =
                                                        -velocityY / collapsePx
                                                    // Driver effect springs
                                                    // the rest of the morph.
                                                    setShowNowPlaying(false)
                                                } else {
                                                    // Spring back to full, or
                                                    // finish collapsing if
                                                    // back already flipped
                                                    // the intent mid-drag
                                                    // (settling to 1 with the
                                                    // intent closed would
                                                    // strand invisible chrome:
                                                    // gate open, alpha 0).
                                                    scope.launch {
                                                        settleMorph(
                                                            if (collapse ||
                                                                !showNowPlaying
                                                            ) 0f else 1f,
                                                            -velocityY / collapsePx,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        .statusBarsPadding()
                        .testTag("now_playing_card"),
                ) {
                    NowPlayingScreen(
                        vm = vm,
                        onClose = { setShowNowPlaying(false) },
                        onOpenEqualizer = {
                            setShowNowPlaying(false)
                            navigate(Route.Feature(SettingsEntry.EQUALIZER))
                        },
                        onShare = { shareSong = it },
                        // MEDIUM/LOW: queue sheet tint-only, no
                        // full-screen recording while NP/lyrics tick.
                        onOpenOutput = { showOutput = true },
                        onOpenAmbient = {
                            setShowNowPlaying(false)
                            navigate(Route.Ambient)
                        },
                        onSongMenu = { menuFromNowPlaying = true; menuSong = it },
                        onOpenArtist = { song ->
                            setShowNowPlaying(false)
                            openArtist(song)
                        },
                        fixtureLyrics = fixtureLyrics,
                        fixtureLyricsPanel = fixtureLyricsPanel,
                        onLyricsOpenChanged = { lyricsCardOpen = it },
                        fixtureVideo = fixtureVideo,
                        fixtureVideoFullscreen = fixtureVideoFullscreen,
                        fixtureLove = fixtureLove,
                        onVideoFullscreenChanged = {
                            npVideoFullscreen = it
                        },
                    )
                }
            }
        }

        // Dynamic Island pill (leaf: lyric position tick stays local).
        // ONLY over Now Playing with the lyrics card open (standing
        // rule, TASK verdict 04:41: "Island hanya saat kartu lirik
        // dibuka"). It used to float over the main tabs, sitting
        // exactly on the Pustaka/Kamu/Beranda/Pengaturan headers
        // (verdict video 2026-12-28 17:02, frame f_017: pill over
        // the "Pustaka" title) -- never again on tabs/settings.
        // Position is below the NP header row (status + 58dp), so it
        // cannot cover "Lagu sekarang" or the header buttons either,
        // and it hides while the NP morph runs. Bonus perf: the
        // pill (EqBars tick + lyric lookup) is simply not composed
        // on tabs/settings anymore, so idle there is untouched.
        AnimatedVisibility(
            visible = (fixtureIsland || settings.dynamicIsland) &&
                showNowPlaying && lyricsCardOpen && !npMorphActive &&
                current != null,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = if (settings.reduceMotion) fadeIn(androidx.compose.animation.core.tween(0))
            else slideInVertically(androidx.compose.animation.core.spring(0.94f, 300f)) { -it } +
                fadeIn(androidx.compose.animation.core.tween(220, easing = EuristicMotion.easing)),
            exit = if (settings.reduceMotion) fadeOut(androidx.compose.animation.core.tween(0))
            else slideOutVertically(androidx.compose.animation.core.spring(0.95f, 320f)) { -it } +
                fadeOut(androidx.compose.animation.core.tween(160, easing = EuristicMotion.easing)),
        ) {
            IslandLeaf(
                vm = vm,
                fixtureIsland = fixtureIsland,
                fixtureTitle = fixtureTitle,
                currentTitle = current?.title.orEmpty(),
                onOpen = { if (current != null) setShowNowPlaying(true) },
                modifier = Modifier
                    .statusBarsPadding().padding(top = 58.dp, start = 84.dp, end = 84.dp),
            )
        }

        // Drag-up on the mini capsule opens NP with the same morph
        // (verdict 17:04, reverse of drag-down). Observed in Initial
        // and never consumed: MiniPlayer's own drag (content slide,
        // 56dp open threshold, snap-back) keeps running underneath,
        // buttons keep their taps, and this only drives npMorph 1:1
        // from the finger, snapped directly in the gesture coroutine
        // (no launch per move); progress is read in layer phase
        // only. Exact hook that would make this cleaner
        // (Components.kt MiniPlayer, other worker): expose its
        // internal dragOffset via onDragProgress(Float) so the
        // content slide and the morph share one offset -- see report.
        val screenHeightPx =
            androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
        val reduceMotionChrome by rememberUpdatedState(settings.reduceMotion)
        val miniDragUp = Modifier.pointerInput(screenHeightPx) {
            val collapsePx = screenHeightPx.toFloat()
            val thresholdPx = 56.dp.toPx()
            val flingPxPerSec = 700.dp.toPx()
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial)
                        .changes.firstOrNull { it.pressed && !it.previousPressed }
                        ?: continue
                    if (reduceMotionChrome) continue
                    val id = down.id
                    val downPos = down.position
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var locked = false
                    var cancelled = false
                    var released = false
                    // Morph at lock (see NP drag-down): grabbing the
                    // capsule mid-close-spring continues from there.
                    var startMorph = 0f
                    while (!released) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes
                            .firstOrNull { it.id == id } ?: continue
                        if (event.changes.any {
                                it.id != id && it.pressed && !it.previousPressed
                            }
                        ) {
                            cancelled = true
                        }
                        if (change.pressed) {
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val total = change.position - downPos
                            if (!locked && !cancelled &&
                                total.y < -viewConfiguration.touchSlop &&
                                -total.y > abs(total.x) * 1.4f
                            ) {
                                locked = true
                                startMorph = npMorph.value
                                npMorphDragging = true
                                npMorphActive = true
                                // Compose NP under the capsule; the
                                // driver effect sees the drag and
                                // does not fight the finger.
                                setShowNowPlaying(true)
                            }
                            if (locked) {
                                // Direct snap in the gesture coroutine,
                                // no launch per move (see NP drag-down).
                                snapMorph(
                                    (startMorph - total.y / collapsePx)
                                        .coerceIn(0f, 1f),
                                )
                            }
                        } else {
                            released = true
                            if (locked) {
                                val total = change.position - downPos
                                val velocityY = tracker.calculateVelocity().y
                                val expand = !cancelled &&
                                    (-total.y > thresholdPx ||
                                        (velocityY < -flingPxPerSec &&
                                            -total.y > 24.dp.toPx()))
                                npMorphDragging = false
                                if (expand) {
                                    // Respect an intent flipped mid-drag
                                    // (back commit): settling to 1 with
                                    // the intent closed strands invisible
                                    // chrome (gate open, alpha 0).
                                    scope.launch {
                                        settleMorph(
                                            if (showNowPlaying) 1f else 0f,
                                            -velocityY / collapsePx,
                                        )
                                    }
                                } else if (showNowPlaying) {
                                    npMorphReleaseVelocity = -velocityY / collapsePx
                                    setShowNowPlaying(false)
                                } else {
                                    scope.launch { settleMorph(0f, -velocityY / collapsePx) }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Chrome merge alphas, layer-phase reads of the morph: navbar/
        // rail appear early as the card leaves, the mini capsule only
        // materialises as the card merges into its position.
        // Sequential, not crossfaded: navbar/mini stay invisible
        // while the opaque NP card is travelling and appear only in
        // the last stretch, once the card has shrunk to the capsule
        // footprint -- two texts are never superimposed.
        // Chrome draws above the sheet, so while it fades in it sits
        // over the sheet's top strip still crossing the bottom of
        // the screen -- the merge ghost. Keep that overlap as short
        // as the spring allows: navbar in the last 10% of travel,
        // mini in the last 7% (was 14%/10%).
        val navbarMorphAlpha = Modifier.graphicsLayer {
            alpha = ((npMorphQ() - 0.90f) / 0.10f).coerceIn(0f, 1f)
        }
        val miniMorphAlpha = Modifier.graphicsLayer {
            alpha = ((npMorphQ() - 0.93f) / 0.07f).coerceIn(0f, 1f)
        }
        // Chrome composition gate, shared by portrait + landscape:
        // composed at rest under the tabs and while the morph runs
        // (merge target), NOT composed under full NP at rest (idle
        // cost zero). There is deliberately no AnimatedVisibility
        // fade/slide on chrome anymore: it ran a second fade on top
        // of the morph alphas above -- exit fade ghosting over the
        // rising sheet, enter fade delaying then popping chrome on
        // close. Alpha is the morph's alone; this gate only decides
        // composition, and setShowNowPlaying raises it in the same
        // frame as the flip so the gate itself never blinks.
        val chromeComposed = (!showNowPlaying || npMorphActive) &&
            route != Route.Ambient

        // Wide landscape chrome: flat icon rail left + capsule
        // mini-player bottom-right, zero backdrop-blur surfaces
        // (backdrop = null -> flat tint). Portrait chrome below is
        // unchanged.
        if (wideLandscape) {
          if (chromeComposed) {
            LandscapeNavRail(
                selectedIndex = selectedTab,
                onSelect = { goTab(it) },
                onSearch = { navigate(Route.Search()) },
                reduceMotion = settings.reduceMotion,
                modifier = Modifier.align(Alignment.CenterStart)
                    .then(navbarMorphAlpha)
                    .statusBarsPadding()
                    .padding(start = 10.dp),
            )
          }
          // The capsule stays anchored and never translates (verdict
          // 2026-12-28 13:41); only its morph alpha moves.
          if (chromeComposed && current != null) {
            current?.let { currentSong ->
                MiniPlayerLeaf(
                    vm = vm,
                    song = currentSong,
                    onOpen = { setShowNowPlaying(true) },
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .then(miniMorphAlpha)
                        .then(miniDragUp)
                        // Safe margins: clear nav bar + display cutout
                        // (landscape punch-hole side), anchored
                        // bottom-right above content, never over rail.
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.End),
                        )
                        .navigationBarsPadding()
                        .padding(end = 20.dp, bottom = 10.dp)
                        // Long bar: full content width right of the
                        // rail (verdict 2027-01-01), not a short
                        // bottom-right capsule.
                        .width(landscapeMiniPlayerWidthDp(windowWidthDp).dp),
                )
            }
          }
        }

        // Mini player + navbar (glass siblings above the recorded layer).
        if (!wideLandscape && chromeComposed) {
            // Capsule + navbar stay anchored and never translate
            // (verdict 2026-12-28 13:41); only morph alphas move.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter,
            ) {
            // Ref9 proportions: capsule and navbar share the same
            // 16dp side margins (mini was 3dp wider each side) and
            // the capsule sits 7dp above the navbar (was 11dp).
            // Tablet portrait: centered max-640dp chrome column
            // instead of capsule/navbar stretched edge-to-edge.
            Column(
                Modifier.widthIn(max = portraitChromeMaxWidthDp(windowWidthDp).dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                current?.let { currentSong ->
                    Box(Modifier.fillMaxWidth().then(miniMorphAlpha).then(miniDragUp)) {
                        MiniPlayerLeaf(
                            vm = vm,
                            song = currentSong,
                            onOpen = { setShowNowPlaying(true) },
                        )
                    }
                }
                TonalSliderNavbar(
                    pagerPosition = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                    selectedIndex = pagerState.currentPage,
                    onSelect = { goTab(it) },
                    onSearch = { navigate(Route.Search()) },
                    reduceMotion = settings.reduceMotion,
                    fixturePosition = fixtureNavbar,
                    modifier = navbarMorphAlpha,
                )
            }
            }
        }

        // While the morph runs, the fading-in chrome must not take
        // taps (a half-visible navbar tab firing mid-collapse). This
        // blocker only exists during the ~300ms morph; the drag that
        // started the morph keeps its original hit path, so mini
        // drag-up / NP drag-down are unaffected.
        if (npMorphActive && !wideLandscape) {
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(170.dp)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            )
        }

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp, end = 16.dp,
                    // Now Playing open: sit at the very bottom, below the
                    // lyrics area, not floating over it at 190dp. Else
                    // clear the mini-player + navbar (or navbar alone).
                    bottom = when {
                        showNowPlaying -> 14.dp
                        landscapeMiniReserved -> landscapeMiniPlayerDockDp(
                            hasMiniPlayer = true,
                            fontScale = currentFontScale,
                        ).dp + 8.dp
                        wideLandscape -> 20.dp
                        current != null -> 190.dp
                        else -> 118.dp
                    },
                )
                .testTag("app_snackbar"),
        )
    }

    // ---- Overlays / sheets ----
    menuSong?.let { song ->
        SongContextMenu(
            vm = vm, song = song,
            reduceMotion = settings.reduceMotion,
            fromNowPlaying = menuFromNowPlaying,
            onDismiss = { menuSong = null },
            onOpenEqualizer = {
                menuSong = null
                setShowNowPlaying(false)
                navigate(Route.Feature(SettingsEntry.EQUALIZER))
            },
            onOpenAmbient = {
                menuSong = null
                setShowNowPlaying(false)
                navigate(Route.Ambient)
            },
            onShare = { menuSong = null; shareSong = song },
            onOpenArtist = { menuSong = null; setShowNowPlaying(false); openArtist(song) },
            onOpenAlbum = {
                menuSong = null; setShowNowPlaying(false)
                vm.resolveAlbumEntry(song.album, song.artist) { entry ->
                    navigate(
                        Route.Release(
                            com.app.euristic.releases.ReleaseCandidate(
                                id = entry.id, title = entry.title,
                                artistName = song.artist,
                                artworkUrl = entry.artworkUrl,
                                year = entry.year,
                            ),
                        ),
                    )
                }
            },
            onPoster = {
                // NP overlay sits above routes: without closing it the
                // poster editor opens invisibly (dead button verdict
                // 2026-12-29).
                menuSong = null; setShowNowPlaying(false)
                navigate(Route.Poster(listOf(song)))
            },
            onInfo = { menuSong = null; infoSong = song },
        )
    }
    menuPlaylist?.let { playlist ->
        PlaylistContextMenu(
            vm = vm, playlist = playlist,
            reduceMotion = settings.reduceMotion,
            favoritesPreview = playlist.id == "favorites",
            onDismiss = { menuPlaylist = null },
            onOpenDetail = {
                menuPlaylist = null
                if (it.id == "favorites") navigate(Route.SongList("favorites"))
                else navigate(Route.PlaylistDetail(it.id))
            },
            onPoster = { songs ->
                menuPlaylist = null; setShowNowPlaying(false)
                navigate(Route.Poster(songs))
            },
        )
    }
    menuArtist?.let { target ->
        ArtistContextMenu(
            vm = vm, target = target,
            reduceMotion = settings.reduceMotion,
            onDismiss = { menuArtist = null },
            onOpenArtist = { entry ->
                menuArtist = null; setShowNowPlaying(false)
                navigate(Route.Artist(entry.id, entry.title, entry.artworkUrl))
            },
        )
    }
    menuEntry?.let { entry ->
        EntryContextMenu(
            vm = vm, entry = entry,
            reduceMotion = settings.reduceMotion,
            onDismiss = { menuEntry = null },
            onOpenEntry = { opened ->
                menuEntry = null; setShowNowPlaying(false)
                navigate(
                    when (opened.kind) {
                        com.app.euristic.data.BrowseEntry.Kind.PODCAST ->
                            Route.Podcast(opened.id, opened.title, opened.artworkUrl)
                        com.app.euristic.data.BrowseEntry.Kind.ARTIST ->
                            Route.Artist(opened.id, opened.title, opened.artworkUrl)
                        else -> Route.Release(
                            com.app.euristic.releases.ReleaseCandidate(
                                id = opened.id, title = opened.title,
                                artistName = opened.subtitle
                                    .split("•", "·").map { it.trim() }
                                    .firstOrNull {
                                        it.lowercase() !in setOf(
                                            "album", "single", "ep", "playlist",
                                        ) && !it.matches(Regex("(19|20)\\d{2}"))
                                    }.orEmpty(),
                                artworkUrl = opened.artworkUrl,
                                year = opened.year,
                            ),
                        )
                    },
                )
            },
            onOpenArtist = { artist ->
                menuEntry = null; setShowNowPlaying(false)
                navigate(Route.Artist(artist.id, artist.title, artist.artworkUrl))
            },
        )
    }
    homeCardMenu?.let { menu ->
        HomeCardContextMenu(
            vm = vm, menu = menu, bridge = homeMenuBridge,
            fixture = fixtureHomeRich,
            onOpenBrowseEntry = { entry ->
                navigate(
                    if (entry.kind ==
                        com.app.euristic.data.BrowseEntry.Kind.PODCAST
                    ) {
                        Route.Podcast(entry.id, entry.title, entry.artworkUrl)
                    } else {
                        Route.Artist(entry.id, entry.title, entry.artworkUrl)
                    },
                )
            },
            onDismiss = { homeCardMenu = null },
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
            vm = vm,
            onDismiss = { fixtureQueue = null },
            onOpenAmbient = { fixtureQueue = null; navigate(Route.Ambient) },
            // Overlay menu would sit behind the sheet dialog; close it.
            onSongMenu = { fixtureQueue = null; menuSong = it },
            onOpenArtist = { fixtureQueue = null; openArtist(it) },
            initialEditMode = mode == "edit",
            initialClearConfirm = mode == "confirm",
        )
    }
}

/**
 * Root route transition with NO double-exposure (verdict video
 * 2026-12-28 17:02: two screens' text readable superimposed).
 * Root cause in the shared AnimatedDetailNav: screens are
 * transparent over the top wash and the incoming screen fades in
 * over 240ms while the outgoing one parallaxes only -1/4 width
 * fading out -- for most of the transition both texts are at
 * readable alpha on top of each other.
 *
 * Here every route is an opaque sheet (top-wash brush, so the
 * artwork tint is unchanged at rest):
 * - Push: incoming slides in fully opaque (no fade at all),
 *   outgoing parallaxes -1/6 and dims away behind it. The two
 *   texts are only ever side by side, never stacked.
 * - Pop: outgoing slides out opaque over the revealed parent,
 *   which parallaxes in from -1/6. No fade on either.
 * Spring 0.95/300 settles in ~280ms; layer-phase only (offset),
 * no blur/layout, nothing runs at rest. Reduce-motion = swap.
 *
 * NOTE for integration: settings sub-sections etc. still use
 * AnimatedDetailNav (NavTransitions.kt, not this file) and need
 * the same opaque/no-fade-in treatment there -- see report.
 */
@Composable
private fun CleanDetailNav(
    targetState: Route,
    depth: (Route) -> Int,
    forward: Boolean,
    reduceMotion: Boolean,
    background: Brush,
    modifier: Modifier = Modifier,
    label: String = "cleanDetailNav",
    previousState: Route? = null,
    predictiveBackEnabled: Boolean = false,
    onPredictiveBack: (() -> Unit)? = null,
    fixturePredictiveProgress: Float? = null,
    seasonalSettings: com.app.euristic.data.EuristicSettings? = null,
    seasonalAlpha: Animatable<Float, *>? = null,
    seasonalComposed: Boolean = false,
    seasonalPaused: Boolean = false,
    contentReduceMotion: Boolean = reduceMotion,
    content: @Composable (Route) -> Unit,
) {
    val predictive = rememberPredictiveBackState(
        enabled = predictiveBackEnabled && onPredictiveBack != null,
        onBack = { onPredictiveBack?.invoke() },
        forcedProgress = fixturePredictiveProgress,
    )
    // One page surface: opaque page background, seasonal decoration
    // BEHIND the content (own graphicsLayer so its 30fps canvas
    // re-records only itself, never the whole page), then content.
    // Cards/text/artwork cover the decoration; it shows only in the
    // empty background areas.
    val page: @Composable (Route) -> Unit = { state ->
        Box(Modifier.fillMaxSize().background(background)) {
            if (seasonalComposed && seasonalSettings != null &&
                seasonalAlpha != null
            ) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = seasonalAlpha.value
                    },
                ) {
                    SeasonalThemeHost(
                        seasonalSettings,
                        seasonalSettings.reduceMotion,
                        paused = seasonalPaused,
                    )
                }
            }
            CompositionLocalProvider(
                LocalReduceMotion provides contentReduceMotion,
            ) {
                content(state)
            }
        }
    }
    Box(modifier) {
        // Previous route revealed behind the foreground card while
        // the gesture runs (parallax + dim). Composed only during
        // the gesture; at rest nothing extra is alive.
        if (predictive.active && previousState != null &&
            previousState != targetState
        ) {
            PredictiveBehind(predictive) {
                page(previousState)
            }
        }
        AnimatedContent(
        targetState = targetState,
        modifier = Modifier.fillMaxSize().then(predictive.foregroundModifier()),
        transitionSpec = {
            val isForward = forward || depth(targetState) > depth(initialState)
            val slide = spring(
                dampingRatio = 0.95f,
                stiffness = 220f,
                visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1),
            )
            when {
                reduceMotion ->
                    (fadeIn(tween(0)) togetherWith fadeOut(tween(0))).apply {
                        targetContentZIndex = if (isForward) 1f else 0f
                    }
                isForward ->
                    (slideInHorizontally(slide) { it } togetherWith
                        slideOutHorizontally(slide) { -it / 6 } +
                        fadeOut(tween(200, easing = EuristicMotion.easing))).apply {
                        targetContentZIndex = 1f
                    }
                else ->
                    (slideInHorizontally(slide) { -it / 6 } togetherWith
                        slideOutHorizontally(slide) { it }).apply {
                        targetContentZIndex = 0f
                    }
            }
        },
        contentKey = { it },
        label = label,
        ) { state ->
            page(state)
        }
    }
}

/** The three main tabs, shared by the portrait pager and the
 *  wide-landscape crossfade so both shells render identical screens. */
@Composable
private fun TabPage(
    vm: AppViewModel,
    page: Int,
    bottomPadding: PaddingValues,
    fixtureStreakSheet: Boolean,
    fixtureStreak: StreakStats?,
    fixtureHomeRich: Boolean,
    fixtureBlend: Boolean,
    fixtureWeekDetail: Boolean = false,
    homeMenuBridge: HomeMenuBridge,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit,
    onSongMenu: (Song) -> Unit,
    onOpenBrowseEntry: (com.app.euristic.data.BrowseEntry) -> Unit,
    onCardMenu: (HomeCardMenu) -> Unit,
    onOpenSongs: (String) -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenArtistSong: (Song) -> Unit = {},
    onArtistMenu: (ArtistMenuTarget) -> Unit = {},
    onNavigateEntry: (SettingsEntry) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecap: () -> Unit,
    onOpenGuess: (Boolean) -> Unit,
    onOpenListenTogether: () -> Unit,
    onOpenAsk: () -> Unit,
) {
    when (page) {
        0 -> HomeScreen(
            vm = vm,
            onOpenPlaylist = onOpenPlaylist,
            onPlaylistMenu = onPlaylistMenu,
            onSongMenu = onSongMenu,
            bottomPadding = bottomPadding,
            fixtureStreakSheet = fixtureStreakSheet,
            fixtureStreak = fixtureStreak,
            fixtureHomeRich = fixtureHomeRich,
            onOpenBrowseEntry = onOpenBrowseEntry,
            onCardMenu = onCardMenu,
            menuBridge = homeMenuBridge,
        )
        1 -> LibraryScreen(
            vm = vm,
            onOpenPlaylist = onOpenPlaylist,
            onPlaylistMenu = onPlaylistMenu,
            onOpenSongs = { kind, _ -> onOpenSongs(kind) },
            onSongMenu = onSongMenu,
            bottomPadding = bottomPadding,
            onOpenAccounts = onOpenAccounts,
            onOpenArtistSong = onOpenArtistSong,
            onOpenArtistEntry = onOpenBrowseEntry,
            onArtistMenu = onArtistMenu,
        )
        else -> YouScreen(
            vm = vm,
            onNavigate = onNavigateEntry,
            onOpenSettings = onOpenSettings,
            onOpenRecap = onOpenRecap,
            onOpenGuess = onOpenGuess,
            onOpenListenTogether = onOpenListenTogether,
            onOpenAsk = onOpenAsk,
            bottomPadding = bottomPadding,
            fixtureBlend = fixtureBlend,
            fixtureWeekDetail = fixtureWeekDetail,
            onSongMenu = onSongMenu,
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
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
    onQrResult: (String) -> Unit,
) {
    when (entry) {
        SettingsEntry.CACHE -> CacheScreen(vm = vm, onBack = onBack, bottomPadding = bottomPadding)
        SettingsEntry.ACCOUNTS -> AccountsImportScreen(
            vm = vm, onBack = onBack, initialLink = initialLink,
            fixturePreview = fixturePreview,
            fixtureProgress = fixtureProgress,
            initialLogin = initialLogin,
            bottomPadding = bottomPadding,
        )
        SettingsEntry.EQUALIZER -> EqualizerScreen(vm = vm, onBack = onBack, bottomPadding = bottomPadding)
        SettingsEntry.FONT -> FontPickerScreen(vm = vm, onBack = onBack, bottomPadding = bottomPadding)
        SettingsEntry.ARTWORK -> ArtworkEnhanceScreen(vm = vm, onBack = onBack, bottomPadding = bottomPadding)
        SettingsEntry.JAPANESE -> JapaneseLyricsScreen(vm = vm, onBack = onBack, bottomPadding = bottomPadding)
        SettingsEntry.LICENSES -> LicensesScreen(onBack = onBack, bottomPadding = bottomPadding)
        SettingsEntry.QR -> QrScannerScreen(onResult = onQrResult, onBack = onBack, bottomPadding = bottomPadding)
        else -> CacheScreen(vm = vm, onBack = onBack, bottomPadding = bottomPadding)
    }
}

@Composable
private fun SongListRoute(
    vm: AppViewModel,
    kind: String,
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    onArtistClick: (Song) -> Unit = {},
) {
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val local by vm.localSongs.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var cachedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    if (kind == "cached") {
        LaunchedEffect(history.size) {
            cachedIds = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.app.euristic.playback.PlaybackCache.cachedSongIds(context)
            }
        }
    }
    val (titleRes, songs) = when (kind) {
        "your" -> R.string.library_your_songs to
            (favorites + history.map { it.song } + local).distinctBy { it.id }
        "cached" -> R.string.library_cached to
            (history.map { it.song } + favorites + playlists.flatMap { it.songs } +
                downloads + local).distinctBy { it.id }.filter { it.id in cachedIds }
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
        onArtistClick = onArtistClick,
    )
}

@Composable
private fun PlaylistRoute(
    vm: AppViewModel,
    playlistId: String,
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit = {},
    onArtistClick: (Song) -> Unit = {},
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
        onPlaylistMenu = onPlaylistMenu,
        playlist = playlist,
        bottomPadding = bottomPadding,
        onArtistClick = onArtistClick,
    )
}


/** Mini-player leaf: the only root subtree reading the 2 Hz position tick. */
@Composable
private fun MiniPlayerLeaf(
    vm: AppViewModel,
    song: Song,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Projection only: whole-state collection recomposed the mini-player
    // (and re-scanned favorites) on every 500ms position tick. Progress
    // is a lambda read in the draw/layer phase, so ticks never recompose
    // or re-layout the pill at all.
    val transport by remember(vm) {
        vm.playerState.map { it.isPlaying to it.resolving }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false to false)
    val progressState = remember(vm) {
        vm.playerState.map { state ->
            if (state.durationMs > 0) {
                state.positionMs.toFloat() / state.durationMs
            } else {
                0f
            }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0f)
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val isFavorite = remember(favorites, song.id) { favorites.any { it.id == song.id } }
    MiniPlayer(
        modifier = modifier,
        song = song,
        isPlaying = transport.first,
        resolving = transport.second,
        // Snapshot state read only inside MiniPlayer's graphicsLayer:
        // each tick invalidates that layer's draw, nothing else.
        progress = { progressState.value },
        onToggle = { vm.player.togglePlayPause() },
        onNext = { vm.player.next() },
        onPrevious = { vm.player.previous() },
        onOpen = onOpen,
        isFavorite = isFavorite,
        onToggleFavorite = { vm.library.toggleFavorite(song) },
    )
}

/** Island leaf: lyric-line lookup on the position tick stays local. */
@Composable
private fun IslandLeaf(
    vm: AppViewModel,
    fixtureIsland: Boolean,
    fixtureTitle: String,
    currentTitle: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    // Project to (line, isPlaying) in the flow: the island recomposes
    // only when the displayed line actually changes, not on every
    // 500ms position tick.
    val islandState by remember(vm, lyrics) {
        vm.playerState.map { state ->
            val line = lyrics?.lines
                ?.lastOrNull { it.startMs <= state.positionMs }?.text.orEmpty()
            line to state.isPlaying
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = "" to false)
    val lyricLine = islandState.first
    val islandText = when {
        fixtureIsland -> fixtureTitle
        lyricLine.isNotBlank() -> lyricLine
        else -> currentTitle
    }
    if (islandText.isBlank()) return
    DynamicIslandPill(
        lyricLine = islandText,
        isPlaying = islandState.second,
        onOpen = onOpen,
        modifier = modifier,
    )
}

/** Panel surface for menus: solid tonal, 1dp hairline. */
@Composable
internal fun Modifier.tonalPanel(): Modifier {
    // Solid warm espresso-charcoal tonal menu panel (reference screenshot):
    // zero liquid glass, zero blur, zero sheen wash, crisp 1dp hairline border.
    val panelShape = remember { RoundedRectangle(20.dp) }
    return this
        .clip(panelShape)
        .background(TonalSurfaceContainer, panelShape)
        .border(
            width = 1.dp,
            color = TonalHairline,
            shape = panelShape,
        )
}

/** Floating tonal song context menu, right-aligned panel. */
@Composable
private fun HeaderLine(
    text: String,
    testTag: String,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    fontWeight: androidx.compose.ui.text.font.FontWeight,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedRectangle(10.dp))
            .contextDragTarget(testTag) { onClick() }
            .pressTap { onClick() }
            .padding(vertical = 3.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = style, fontWeight = fontWeight, color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        Icon(CupertinoChevronRightIcon, contentDescription = null,
            tint = Color(0xFF8E9299), modifier = Modifier.size(16.dp))
    }
}

/**
 * Which rows make sense for a song menu (verdict 2026-12-30: the
 * playing song's menu offered "Putar setelah ini" for itself).
 * Queue actions only for a song that is not already playing;
 * sound/ambient are global playback settings, shown only for the
 * playing song or when opened from Now Playing.
 */
internal object SongMenuPolicy {
    fun showQueueActions(songId: String, currentId: String?): Boolean =
        songId != currentId

    fun showPlaybackRows(
        songId: String,
        currentId: String?,
        fromNowPlaying: Boolean,
    ): Boolean = fromNowPlaying || songId == currentId
}

@Composable
fun SongContextMenu(
    vm: AppViewModel,
    song: Song,
    onDismiss: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenAmbient: () -> Unit,
    onShare: () -> Unit,
    onOpenArtist: () -> Unit = {},
    onOpenAlbum: () -> Unit = {},
    onPoster: () -> Unit,
    onInfo: () -> Unit,
    reduceMotion: Boolean = false,
    // Opened from the Now Playing titik-tiga button: anchor top-right
    // and grow from that button's point (see ContextMenuOverlay).
    fromNowPlaying: Boolean = false,
) {
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val librarySongs by vm.library.librarySongs.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val playerState by vm.playerState.collectAsStateWithLifecycle()
    val showQueueActions = SongMenuPolicy.showQueueActions(
        song.id, playerState.current?.id,
    )
    val showPlaybackRows = SongMenuPolicy.showPlaybackRows(
        song.id, playerState.current?.id, fromNowPlaying,
    )
    // Per-open state, NOT rememberSaveable: the saveable registry
    // outlives the dismissed menu, so a picker left expanded restored
    // open on the next song and the first tap on "Masukkan ke
    // playlist" closed it instead of opening it (dead-button verdict
    // HP 2026-12-31).
    var showPlaylists by remember(song.id) { mutableStateOf(false) }
    var showCreatePlaylist by remember(song.id) { mutableStateOf(false) }
    var newPlaylistName by remember(song.id) { mutableStateOf("") }
    var showDeleteDownload by remember(song.id) { mutableStateOf(false) }
    val downloadTasks by vm.downloads.tasks.collectAsStateWithLifecycle()
    val downloadTask = downloadTasks[song.id]
    // Derived once per library change, not nested scans per recomposition.
    val liked = remember(favorites, song.id) { favorites.any { it.id == song.id } }
    val downloaded = remember(downloads, song.id) { downloads.any { it.id == song.id } }
    // "Ada di ✓ Pustaka" is the explicit saved-to-library collection
    // (LibraryCollection.kt), not a derived liked/downloaded/playlist
    // indicator: the row toggles exactly this, so every tap flips
    // the check and the song appears in Pustaka.
    val inLibrary = remember(librarySongs, song.id) {
        librarySongs.any { it.id == song.id }
    }
    var appeared by remember { mutableStateOf(reduceMotion) }
    var closing by remember { mutableStateOf(false) }
    val menuScope = rememberCoroutineScope()
    // Exit mirrors enter: spring scale+fade back into the origin
    // point; actions that open another surface still dismiss
    // instantly so the next transition starts immediately.
    fun requestClose() {
        if (reduceMotion || closing) {
            onDismiss()
            return
        }
        closing = true
        menuScope.launch {
            // Cover the spring's visible settle before unmounting.
            delay(260)
            onDismiss()
        }
    }
    LaunchedEffect(Unit) { appeared = true }
    // Spring scale+fade from the origin point (NP titik-tiga button,
    // right edge for list menus, touch side for drag menus), capped
    // settle ~300ms. Both values are State read ONLY inside
    // graphicsLayer below, so animation frames never recompose the
    // panel; the glass is tonalPanel (no per-frame backdrop
    // re-sample beyond its reduced blur/lens).
    val panelScale = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (appeared && !closing) 1f else 0.88f,
        animationSpec = if (reduceMotion) {
            androidx.compose.animation.core.tween(0)
        } else {
            androidx.compose.animation.core.spring(
                dampingRatio = 0.88f, stiffness = EuristicMotion.MENU_STIFFNESS,
            )
        },
        label = "contextMenuScale",
    )
    val panelAlpha = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (appeared && !closing) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            if (reduceMotion) 0 else 150,
        ),
        label = "contextMenuAlpha",
    )

    // In-window overlay, not a Dialog: the long-press-drag touch stream
    // must survive the menu opening (ContextDrag.kt). Tap-opened menus
    // keep the right-centred placement; drag-opened ones appear next to
    // the finger and grow from the touch side.
    val dragAnchor = LocalContextDrag.current?.anchor
    val screenHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toFloat()
    }
    ContextMenuOverlay(
        onDismissRequest = { requestClose() },
        scrimAlpha = { panelAlpha.value },
        strongScrim = dragAnchor != null,
        anchorTopRight = fromNowPlaying && dragAnchor == null,
    ) { placement ->
            Column(
                placement
                    .width(if (rememberWideLandscape()) 348.dp else 304.dp)
                    .graphicsLayer {
                        // No panel alpha fade: an opaque panel that only
                        // scales can never show both screens' text at
                        // once (enter/at rest). Fade only while closing,
                        // shrinking into the origin over the scrim.
                        alpha = if (closing) panelAlpha.value else 1f
                        scaleX = panelScale.value
                        scaleY = panelScale.value
                        transformOrigin = when {
                            // NP titik-tiga button sits above the
                            // panel's top-right corner.
                            fromNowPlaying && dragAnchor == null ->
                                androidx.compose.ui.graphics.TransformOrigin(0.92f, 0f)
                            dragAnchor == null ->
                                androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                            dragAnchor.y < screenHeightPx / 2f ->
                                androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                            else ->
                                androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                        }
                    }
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { }
                    .contextMenuDragSelect()
                    .testTag("song_context_menu"),
            ) {
                // Reusable header content: merged inside the panel for NP,
                // detached below/above the panel for regular song menus.
                val headerContent: @Composable (Modifier) -> Unit = { headerMod ->
                // Each header line is its own target (verdict
                // 2026-12-29): title -> song card/info, artist ->
                // artist page, album -> album page, chevron per line.
                Row(
                    headerMod
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("context_header"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Own drag key: sharing "context_header_song" with
                    // the title line made the two targets overwrite
                    // each other's bounds/action registration.
                    Artwork(song, Modifier.size(60.dp)
                        .contextDragTarget("context_header_artwork") { onInfo() }
                        .pressTap { onInfo() }, corner = 13, requestPx = 192)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        HeaderLine(song.title, "context_header_song",
                            MaterialTheme.typography.titleMedium, Color.White,
                            androidx.compose.ui.text.font.FontWeight.SemiBold) { onInfo() }
                        HeaderLine(song.artist, "context_header_artist",
                            MaterialTheme.typography.bodyMedium, Color(0xFFC9CDD3),
                            androidx.compose.ui.text.font.FontWeight.Normal) { onOpenArtist() }
                        if (song.album.isNotBlank()) {
                            HeaderLine(song.album, "context_header_album",
                                MaterialTheme.typography.bodyMedium, Color(0xFF9BA0A8),
                                androidx.compose.ui.text.font.FontWeight.Normal) { onOpenAlbum() }
                        }
                    }
                }
                }
                val panelContent: @Composable () -> Unit = {
                // Scrollable + height-capped like the playlist menu:
                // with the playlist picker expanded this panel is
                // taller than the screen, and without scroll the
                // picker rows (and Pustaka/share/poster below them)
                // sat off-screen unreachable (verdict HP 2026-12-31).
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(
                        max = if (rememberWideLandscape()) {
                            with(androidx.compose.ui.platform.LocalDensity.current) {
                                androidx.compose.ui.platform.LocalWindowInfo.current
                                    .containerSize.height.toDp() - 24.dp
                            }
                        } else {
                            640.dp
                        },
                    )
                        .tonalPanel()
                        .clip(RoundedRectangle(28.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                ) {
                if (fromNowPlaying) {
                    headerContent(Modifier)
                    ContextDivider()
                }
                if (showPlaybackRows) {
                    ContextRow(LucideIcons.SlidersHorizontal, stringResource(R.string.menu_sound),
                        "context_sound") { onOpenEqualizer() }
                    ContextRow(LucideIcons.Sparkles, stringResource(R.string.menu_ambient),
                        "context_ambient") { onOpenAmbient() }
                    ContextDivider()
                }
                // Three quick queue actions side by side — never for
                // the song that is already playing.
                if (showQueueActions) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ContextMiniAction(
                        LucideIcons.Play, stringResource(R.string.menu_play_after),
                        "context_play_after", Modifier.weight(1f),
                    ) { vm.playAfterCurrent(listOf(song)); onDismiss() }
                    ContextMiniAction(
                        LucideIcons.ListMusic, stringResource(R.string.menu_insert_queue),
                        "context_insert_queue", Modifier.weight(1f),
                    ) { vm.player.playNext(song); onDismiss() }
                    ContextMiniAction(
                        LucideIcons.Plus, stringResource(R.string.menu_add_end),
                        "context_add_end", Modifier.weight(1f),
                    ) { vm.addSongsToQueueEnd(listOf(song)); onDismiss() }
                }
                ContextDivider()
                }
                // Song radio / artist page do not apply to a podcast
                // episode; unduh + antre below still do.
                if (!song.isPodcastEpisode) {
                    ContextRow(LucideIcons.Sparkles, stringResource(R.string.menu_similar),
                        "context_similar") { vm.playSimilar(song); onDismiss() }
                }
                ContextRow(
                    LucideIcons.ListMusic, stringResource(R.string.add_to_playlist),
                    "context_add_playlist",
                ) { showPlaylists = !showPlaylists }
                if (showPlaylists) {
                    // Plain column: the panel itself scrolls, and a
                    // nested LazyColumn would get infinite height.
                    // "Playlist baru" is always first: with no playlist
                    // yet the picker used to expand to nothing, so the
                    // tap looked dead (verdict HP 2026-12-31).
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.pressStretch().fillMaxWidth()
                                .clip(RoundedRectangle(14.dp))
                                .contextDragTarget("context_playlist_new") {
                                    showCreatePlaylist = true
                                }
                                .pressTap { showCreatePlaylist = true }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("context_playlist_new"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                LucideIcons.Plus, contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.create_playlist),
                                Modifier.weight(1f), color = Color.White,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        playlists.forEach { playlist ->
                            Row(
                                Modifier.pressStretch().fillMaxWidth().clip(RoundedRectangle(14.dp))
                                    .contextDragTarget("context_playlist_${playlist.id}") {
                                        vm.addSongsToPlaylist(playlist.id, listOf(song))
                                        onDismiss()
                                    }
                                    .pressTap {
                                        vm.addSongsToPlaylist(playlist.id, listOf(song))
                                        onDismiss()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("context_playlist_${playlist.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(playlist.name, Modifier.weight(1f), color = Color.White,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (playlist.songs.any { it.id == song.id }) {
                                    Icon(CupertinoCheckIcon, contentDescription = stringResource(R.string.confirm),
                                        tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
                // Download row morphs in place (reference video
                // 2026-12-29): Unduh -> Mengunduh (animated progress
                // ring filling with the real percent) -> Hapus
                // unduhan. Releasing the drag on Unduh starts the
                // download and the menu stays open to show it.
                val downloadState = when {
                    downloaded -> 2
                    downloadTask?.isActive == true -> 1
                    else -> 0
                }
                Row(
                    Modifier.pressStretch(enabled = true).fillMaxWidth()
                        .clip(RoundedRectangle(14.dp))
                        .contextDragTarget("context_download") {
                            when (downloadState) {
                                2 -> showDeleteDownload = true
                                1 -> vm.downloads.pause(song.id)
                                else -> vm.download(song)
                            }
                        }
                        .pressTap {
                            when (downloadState) {
                                2 -> showDeleteDownload = true
                                1 -> vm.downloads.pause(song.id)
                                else -> vm.download(song)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag(
                            if (downloaded) "context_remove_download"
                            else "context_download",
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        androidx.compose.animation.AnimatedContent(
                            targetState = downloadState,
                            transitionSpec = {
                                (androidx.compose.animation.fadeIn(
                                    androidx.compose.animation.core.tween(180),
                                ) + androidx.compose.animation.slideInVertically(
                                    androidx.compose.animation.core.tween(220),
                                ) { it / 3 }) togetherWith
                                    androidx.compose.animation.fadeOut(
                                        androidx.compose.animation.core.tween(140),
                                    )
                            },
                            label = "downloadLabelMorph",
                        ) { state ->
                            Text(
                                stringResource(
                                    when (state) {
                                        2 -> R.string.menu_remove_download
                                        1 -> R.string.downloading_label
                                        else -> R.string.download
                                    },
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (state == 2) {
                                    Color(0xFFFF453A)
                                } else {
                                    Color.White
                                },
                            )
                        }
                        Text(
                            if (downloadState == 1) {
                                stringResource(
                                    R.string.downloading,
                                    downloadTask?.percent ?: 0,
                                )
                            } else {
                                stringResource(R.string.menu_download_sub)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF8E9299),
                        )
                    }
                    when (downloadState) {
                        2 -> Icon(
                            LucideIcons.Trash2, contentDescription = null,
                            tint = Color(0xFFFF453A),
                            modifier = Modifier.size(21.dp),
                        )
                        1 -> {
                            val fraction by androidx.compose.animation.core
                                .animateFloatAsState(
                                    targetValue = downloadTask?.fraction
                                        ?: 0f,
                                    animationSpec = androidx.compose
                                        .animation.core.tween(300),
                                    label = "downloadProgress",
                                )
                            Box(
                                Modifier.size(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.material3
                                    .CircularProgressIndicator(
                                        progress = { fraction },
                                        modifier = Modifier.size(24.dp),
                                        color = Color.White,
                                        trackColor = Color.White
                                            .copy(alpha = 0.18f),
                                        strokeWidth = 2.5.dp,
                                    )
                                Icon(
                                    LucideIcons.Download,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                        else -> Icon(
                            LucideIcons.Download, contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
                ContextDivider()
                Text(
                    stringResource(R.string.menu_in_section),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF8E9299),
                    modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 2.dp),
                )
                ContextCheckRow(
                    stringResource(R.string.menu_in_liked), liked, "context_in_liked",
                    trailingIcon = if (liked) Icons.Rounded.Favorite
                        else Icons.Rounded.FavoriteBorder,
                    trailingTint = if (liked) EmberRed else Color.White,
                ) { vm.library.toggleFavorite(song) }
                // Real toggle of the saved-to-Pustaka collection
                // (was a derived indicator with no action: dead-button
                // verdict HP 2026-12-31). Menu stays open like the
                // liked row so the check flip is visible.
                ContextCheckRow(
                    stringResource(R.string.menu_in_library), inLibrary, "context_in_library",
                    trailingIcon = Icons.Rounded.LibraryMusic,
                ) {
                    val saved = vm.library.toggleLibrarySong(song)
                    vm.showMessageRes(
                        if (saved) {
                            R.string.msg_home_saved_library
                        } else {
                            R.string.msg_removed_library_song
                        },
                        song.title,
                    )
                }
                ContextDivider()
                ContextRow(CupertinoShareIcon, stringResource(R.string.menu_share_song),
                    "context_share") { onShare() }
                if (fromNowPlaying) {
                    ContextRow(LucideIcons.Image, stringResource(R.string.menu_poster),
                        "context_poster") { onPoster() }
                }
                }
                }
                if (fromNowPlaying) {
                    panelContent()
                } else {
                    MenuHeaderPanel(
                        aboveAnchor = if (dragAnchor != null) menuAboveAnchor() else true,
                        header = {
                            headerContent(
                                Modifier
                                    .tonalPanel()
                                    .clip(RoundedRectangle(28.dp)),
                            )
                        },
                        panel = panelContent,
                    )
                }
            }
    }
    if (showCreatePlaylist) {
        // "Playlist baru" from the picker: creates the playlist with
        // this song already in it, same dialog as Pustaka's +.
        TonalAlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            title = {
                Text(
                    stringResource(R.string.create_playlist),
                )
            },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text(stringResource(R.string.playlist_name)) },
                    placeholder = {
                        Text(stringResource(R.string.create_playlist_hint))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("context_playlist_name_field"),
                )
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showCreatePlaylist = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("context_playlist_create_cancel"),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        val name = newPlaylistName.trim()
                        if (name.isNotBlank()) {
                            vm.library.createPlaylist(name, listOf(song))
                            vm.showMessageRes(R.string.msg_added_playlist, name)
                            showCreatePlaylist = false
                            onDismiss()
                        }
                    },
                    enabled = newPlaylistName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("context_playlist_create_confirm"),
                ) {
                    Text(stringResource(R.string.create))
                }
            },
            modifier = Modifier.testTag("context_create_playlist_dialog"),
        )
    }
    if (showDeleteDownload) {
        val sizeBytes = vm.downloads.fileSizeBytes(song)
        val sizeText = if (sizeBytes > 0) {
            android.text.format.Formatter.formatShortFileSize(
                androidx.compose.ui.platform.LocalContext.current,
                sizeBytes,
            )
        } else {
            "0 MB"
        }
        TonalAlertDialog(
            onDismissRequest = { showDeleteDownload = false },
            title = {
                Text(
                    stringResource(R.string.delete_download_title),
                )
            },
            text = {
                Text(
                    stringResource(
                        R.string.delete_download_body, song.title, sizeText,
                    ),
                )
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showDeleteDownload = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("delete_download_cancel"),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showDeleteDownload = false
                        vm.removeDownload(song)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("delete_download_confirm"),
                ) {
                    Text(
                        stringResource(R.string.delete),
                        color = Color(0xFFFF453A),
                    )
                }
            },
            modifier = Modifier.testTag("delete_download_dialog"),
        )
    }
}

@Composable
internal fun ContextDivider() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .size(width = 1.dp, height = 0.7.dp)
            .background(Color.White.copy(alpha = 0.10f)),
    )
}

@Composable
internal fun ContextMiniAction(
    icon: ImageVector,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        // Plain icon+label, no pill background (reference menu).
        modifier.pressStretch(enabled = enabled)
            .clip(RoundedRectangle(16.dp))
            .contextDragTarget(testTag, enabled = enabled) { onClick() }
            .pressTap(enabled = enabled) { onClick() }
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.size(5.dp))
        Text(
            label, color = Color.White.copy(alpha = if (enabled) 1f else 0.35f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
internal fun ContextCheckRow(
    label: String,
    checked: Boolean,
    testTag: String,
    trailingIcon: ImageVector,
    trailingTint: Color = Color.White,
    clickable: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedRectangle(14.dp))
            .then(
                if (clickable) {
                    Modifier.pressStretch()
                        .contextDragTarget(testTag) { onClick() }
                        .pressTap { onClick() }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Label flush with the other rows (reference); the check
        // appears before it only when checked.
        if (checked) {
            Icon(CupertinoCheckIcon, contentDescription = label,
                tint = Color.White, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, Modifier.weight(1f), color = Color.White,
            style = MaterialTheme.typography.bodyLarge)
        Icon(trailingIcon, contentDescription = null,
            tint = trailingTint, modifier = Modifier.size(21.dp))
    }
}

@Composable
internal fun ContextRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    destructive: Boolean = false,
    subtitle: String = "",
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val base = if (destructive) Color(0xFFFF453A) else Color.White
    val color = base.copy(alpha = if (enabled) 1f else 0.35f)
    Row(
        Modifier.pressStretch(enabled = enabled).fillMaxWidth().clip(RoundedRectangle(14.dp))
            .contextDragTarget(testTag, enabled = enabled) { onClick() }
            .pressTap(enabled = enabled) { onClick() }
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = color)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E9299))
            }
        }
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(21.dp))
    }
}
