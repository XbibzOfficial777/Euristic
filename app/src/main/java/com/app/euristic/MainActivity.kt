package com.app.euristic

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.app.euristic.BuildConfig
import com.app.euristic.data.ShareLinks
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.ui.AppViewModel
import com.app.euristic.ui.EuristicFontFamily
import com.app.euristic.ui.EuristicTheme
import com.app.euristic.ui.GlassAlertDialog
import com.app.euristic.ui.LiquidGlassSwitch
import com.app.euristic.ui.RootIntent
import com.app.euristic.ui.RootScreen
import com.app.euristic.ui.UpdateSheetHost
import com.app.euristic.ui.UpdateUi
import com.app.euristic.ui.SplashIntroOverlay
import com.app.euristic.ui.cacheSplashReduceMotion
import com.app.euristic.ui.cachedSplashReduceMotion
import com.app.euristic.ui.systemAnimatorDisabled
import com.app.euristic.ui.applyLanguageTag
import com.app.euristic.ui.liquidStretch
import com.google.android.material.color.DynamicColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var rootIntent by mutableStateOf<RootIntent?>(null)
    private var intentCounter = 0L

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { /* Local library reloads on next resume; nothing blocking here. */ }

    // Held so onDestroy can cancel it: a locale recreate inside the
    // 1.4 s window otherwise fires this on the destroyed instance,
    // whose launcher is already unregistered (FATAL, KVM 52319476376).
    private val permissionRunnable = Runnable { requestRuntimePermissions() }

    /**
     * Wrap resources in the effective language before anything inflates.
     * This is a ComponentActivity (not AppCompatActivity), so AppCompat
     * per-app locales alone do not reliably switch resources; the cached
     * setting + true system language (AppLocale) decide here, and the
     * DataStore value re-applies with recreate if it disagrees.
     */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(
            com.app.euristic.util.AppLocale.wrap(
                newBase,
                com.app.euristic.util.AppLocale.cachedSettingTag(newBase),
            ),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Adaptive refresh rate: ask for the display's highest mode
        // (60/90/120Hz whatever the device supports) instead of being
        // capped at 60; Compose animations already run on the device
        // frame clock. Same resolution only, to avoid mode-switch
        // resize glitches.
        val _ = runCatching {
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }
            val current = display?.mode
            val best = display?.supportedModes
                ?.filter {
                    current == null ||
                        (it.physicalWidth == current.physicalWidth &&
                            it.physicalHeight == current.physicalHeight)
                }
                ?.maxByOrNull { it.refreshRate }
            if (best != null) {
                // Always assert the fastest same-resolution mode +
                // refresh rate (120Hz on Redmi Note 13): setting it
                // only when the current mode is slower lets the system
                // drop back to 60Hz later and stay there.
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = best.modeId
                    preferredRefreshRate = best.refreshRate
                }
            }
        }
        // Splash first, before super.onCreate as the API requires. No
        // keep-on-screen condition: the system splash leaves at the first
        // frame and never delays startup; the motion continues in the
        // Compose overlay (ui/SplashIntro.kt) over a Beranda that is
        // already composing underneath.
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Material Components DynamicColors: wallpaper-based dynamic color
        // for platform views/dialogs, complementing the Compose seed theme.
        // Deferred past the first frame: it reads system colors over IPC
        // and nothing in the first Compose frame depends on it; on the
        // startup path it only delayed the splash exit.
        window.decorView.post {
            DynamicColors.applyToActivityIfAvailable(this)
        }
        enableEdgeToEdge()
        // Reduce-motion must be decided synchronously here, before DataStore
        // loads: cached mirror of the in-app setting + system animator scale.
        val reduceMotionAtLaunch =
            cachedSplashReduceMotion(this) || systemAnimatorDisabled(this)
        splashScreen.setOnExitAnimationListener { provider ->
            if (reduceMotionAtLaunch) {
                provider.remove()
            } else {
                // Crossfade the WHOLE splash view (background + icon) into
                // the identical first overlay frame. Fading only the icon
                // and then removing the black background was the visible
                // jump into Beranda.
                val removed = java.util.concurrent.atomic.AtomicBoolean(false)
                fun removeOnce() {
                    if (removed.compareAndSet(false, true)) provider.remove()
                }
                provider.iconView.animate()
                    .scaleX(1.03f).scaleY(1.03f)
                    .setDuration(200L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
                provider.view.animate()
                    .alpha(0f)
                    .setDuration(200L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .withEndAction { removeOnce() }
                    .start()
            }
        }
        applyDebugLanguageFixture(intent)
        rootIntent = parseIntent(intent)
        handleOpenUpdateExtra(intent)
        // Intro only on a fresh launch: not on recreate (language change,
        // process-death restore) and not on KVM fixture screens, whose
        // screenshots must be deterministic.
        val showSplashIntro = savedInstanceState == null &&
            rootIntent?.fixture.isNullOrBlank()
        // Permission prompt after the splash, not over it: launching it
        // before setContent put a system dialog on top of the intro and
        // delayed the first frame on a fresh install.
        window.decorView.postDelayed(permissionRunnable, 2_400L)
        // Anti-modification gate: a repackaged/modified release
        // build never composes the app UI (debug previews are
        // allowlisted inside Integrity). The debug fixture forces
        // the warning screen so it can be screenshot-tested.
        val localBlocked =
            com.app.euristic.util.Integrity.verdict(this) ==
                com.app.euristic.util.IntegrityPolicy.Verdict.BLOCKED ||
                (BuildConfig.DEBUG &&
                    rootIntent?.fixture == "integrity-warning")
        setContent {
            // Server signature match: our signing cert vs the
            // official cert on the server. Mismatch blocks with a
            // pointer to the install website; unreachable server
            // falls back to the embedded check (never blocks an
            // official user for being offline).
            var integrityBlocked by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(localBlocked)
            }
            androidx.compose.runtime.LaunchedEffect(Unit) {
                run {
                    val matches = com.app.euristic.util.Integrity
                        .serverCertMatches(this@MainActivity)
                    integrityBlocked =
                        com.app.euristic.util.IntegrityPolicy.resolveServer(
                            if (localBlocked) {
                                com.app.euristic.util.IntegrityPolicy
                                    .Verdict.BLOCKED
                            } else {
                                com.app.euristic.util.IntegrityPolicy
                                    .Verdict.OK
                            },
                            matches,
                        ) == com.app.euristic.util.IntegrityPolicy
                            .Verdict.BLOCKED
                }
            }
            if (integrityBlocked) {
                EuristicTheme {
                    com.app.euristic.ui.IntegrityWarningScreen(
                        autoOpenOfficialSite =
                            rootIntent?.fixture != "integrity-warning",
                    )
                }
                return@setContent
            }
            val vm: AppViewModel = viewModel()
            EuristicRoot(
                vm = vm,
                intent = rootIntent,
                showSplashIntro = showSplashIntro,
                reduceMotionAtLaunch = reduceMotionAtLaunch,
            )
        }
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(permissionRunnable)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyDebugLanguageFixture(intent)
        rootIntent = parseIntent(intent)
        handleOpenUpdateExtra(intent)
        // Debug fixture: the integrity gate is evaluated in
        // onCreate, so a warm-start fixture intent must recreate.
        if (BuildConfig.DEBUG && rootIntent?.fixture == "integrity-warning") {
            recreate()
        }
    }

    override fun onResume() {
        super.onResume()
        // Realtime update detection: returning to the app re-checks
        // (throttled inside the manager) without a restart.
        val _ = runCatching {
            com.app.euristic.update.UpdateManager.get(this).onAppForeground()
        }
    }

    /** Notification tap: open the update sheet over whatever is showing. */
    private fun handleOpenUpdateExtra(intent: Intent?) {
        if (intent?.getBooleanExtra("euristic_open_update", false) == true) {
            UpdateUi.requestOpen()
        }
    }

    /**
     * KVM locale fixture (debug only): `--es euristic_language en`
     * simulates a deliberate picker choice — marks explicit, persists
     * to DataStore, applies immediately. Without it the KVM locale runs
     * cannot prove manual en/zh, because the no-choice default is now
     * Indonesian and overwrites any per-app locale the harness sets.
     * Release builds ignore the extra entirely.
     */
    private fun applyDebugLanguageFixture(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        val tag = intent?.getStringExtra("euristic_language").orEmpty()
        if (tag.isBlank()) return
        val resolved = com.app.euristic.util.AppLocale.resolvedSettingTag(
            tag, explicitChoice = true,
        )
        com.app.euristic.util.AppLocale.markExplicitChoice(this)
        val effective = applyLanguageTag(this, resolved)
        val graph = (application as EuristicApp).graph
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
            .launch {
                val _ = runCatching {
                    graph.settingsStore().update {
                        it.copy(languageTag = resolved)
                    }
                }
            }
        val current = resources.configuration.locales[0].language
        if (!com.app.euristic.util.AppLocale.isApplied(listOf(current), effective)) {
            recreate()
        }
    }

    private fun requestRuntimePermissions() {
        if (isFinishing || isDestroyed) return
        val needed = mutableListOf<String>()
        // POST_NOTIFICATIONS is deliberately NOT requested here: it is
        // asked when the user opts in (first artist follow, or turning
        // on new-release notifications in Settings), not at app open.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray())
    }

    private fun parseIntent(intent: Intent?): RootIntent? {
        if (intent == null) return null
        intentCounter++
        val id = intentCounter
        // KVM fixture: extra or euristic://fixture/<screen>. Debug builds
        // only — in release another app must not drive fixture screens or
        // write fake account state through them.
        val fixtureExtra = if (BuildConfig.DEBUG) {
            intent.getStringExtra("euristic_fixture").orEmpty()
        } else {
            ""
        }
        val data: Uri? = intent.data
        if (fixtureExtra.isNotBlank()) return RootIntent(id, fixture = fixtureExtra)
        if (data != null && data.scheme == "euristic") {
            return when (data.host) {
                "fixture" -> if (BuildConfig.DEBUG) {
                    RootIntent(id, fixture = data.pathSegments.firstOrNull().orEmpty())
                } else {
                    RootIntent(id, tab = 0)
                }
                "release" -> RootIntent(
                    id,
                    release = com.app.euristic.releases.ReleaseCandidate(
                        id = data.pathSegments.firstOrNull().orEmpty(),
                        title = data.getQueryParameter("title").orEmpty(),
                        artistName = data.getQueryParameter("artist").orEmpty(),
                        artworkUrl = data.getQueryParameter("artwork").orEmpty(),
                        type = runCatching {
                            com.app.euristic.releases.ReleaseType.valueOf(
                                data.getQueryParameter("type").orEmpty().uppercase(),
                            )
                        }.getOrDefault(com.app.euristic.releases.ReleaseType.UNKNOWN),
                        kind = if (data.getQueryParameter("kind") == "song") {
                            com.app.euristic.releases.ReleaseKind.SONG
                        } else {
                            com.app.euristic.releases.ReleaseKind.ENTRY
                        },
                        year = data.getQueryParameter("year").orEmpty(),
                    ),
                    releaseAutoplay = data.getQueryParameter("autoplay") == "1",
                )
                "search" -> RootIntent(id, openSearch = true, searchQuery = data.getQueryParameter("q").orEmpty())
                "library" -> RootIntent(id, tab = 1)
                "you" -> RootIntent(id, tab = 2)
                "nowplaying", "now-playing" -> RootIntent(id, openNowPlaying = true)
                "import" -> RootIntent(id, importLink = data.getQueryParameter("link").orEmpty())
                // Titik Temu invite: euristic://join/CODE opens Dengar
                // Bersama with the code filled in (join stays explicit).
                "join" -> RootIntent(
                    id,
                    joinCode = com.app.euristic.listen.ListenTogetherProtocol
                        .sanitizeJoinCode(data.pathSegments.firstOrNull()),
                )
                "blend", "titik-temu" -> RootIntent(id, fixture = "blend")
                "recap", "kilas-balik", "stats" -> RootIntent(id, fixture = "recap")
                "guess", "tebak-lagu" -> RootIntent(id, fixture = "guess")
                "guess-daily", "tantangan-harian" -> RootIntent(id, fixture = "guess-daily")
                else -> RootIntent(id, tab = 0)
            }
        }
        when (intent.action) {
            "com.app.euristic.action.SEARCH" -> return RootIntent(id, openSearch = true)
            "com.app.euristic.action.LIBRARY" -> return RootIntent(id, tab = 1)
            "com.app.euristic.action.YOU" -> return RootIntent(id, tab = 2)
            "com.app.euristic.action.NOW_PLAYING" -> return RootIntent(id, openNowPlaying = true)
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val link = ShareLinks.extractLink(text)
                return if (link != null) RootIntent(id, importLink = link)
                    else RootIntent(id, openSearch = true, searchQuery = text)
            }
            "android.media.action.MEDIA_PLAY_FROM_SEARCH" -> {
                val query = intent.getStringExtra("query")
                    ?: intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty()
                return RootIntent(id, openSearch = true, searchQuery = query)
            }
            Intent.ACTION_VIEW -> {
                val link = data?.toString().orEmpty()
                if (link.isNotBlank()) {
                    // Titik Temu invite link:
                    // https://euristic.xbibzsubdo.web.id/join/CODE
                    if (data?.host == "euristic.xbibzsubdo.web.id" &&
                        data.pathSegments.firstOrNull() == "join"
                    ) {
                        return RootIntent(
                            id,
                            joinCode = com.app.euristic.listen.ListenTogetherProtocol
                                .sanitizeJoinCode(data.pathSegments.getOrNull(1)),
                        )
                    }
                    return when {
                        link.contains("spotify") || link.contains("music.apple") ||
                            link.contains("list=") || link.contains("/playlist") ->
                            RootIntent(id, importLink = link)
                        link.contains("youtube") || link.contains("youtu.be") ->
                            RootIntent(id, importLink = link)
                        else -> RootIntent(id, tab = 0)
                    }
                }
            }
        }
        return null
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun EuristicRoot(
    vm: AppViewModel,
    intent: RootIntent?,
    showSplashIntro: Boolean,
    reduceMotionAtLaunch: Boolean,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val artworkSeed by vm.artworkSeed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val darkTheme = settings.darkTheme ?: systemDark

    // Apply the persisted language once DataStore has actually loaded
    // (the initial default is blank; applying that first and never again
    // was an English-everywhere bug), and on every later change. Blank
    // (never picked) defaults to Indonesian and clears any stale
    // per-app locale; only an explicit "system" follows the device.
    // Recreate when the effective language differs from the running
    // configuration.
    val settingsLoaded by vm.settingsLoaded.collectAsStateWithLifecycle()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    LaunchedEffect(settingsLoaded, settings.languageTag) {
        if (!settingsLoaded) return@LaunchedEffect
        val effective = runCatching {
            applyLanguageTag(context, settings.languageTag)
        }.getOrNull() ?: return@LaunchedEffect
        val current = configuration.locales[0].language
        if (!com.app.euristic.util.AppLocale.isApplied(listOf(current), effective)) {
            (context as? android.app.Activity)?.recreate()
        }
    }

    // Keep the synchronous splash mirror in step with the authoritative
    // DataStore value for the next cold start.
    LaunchedEffect(settingsLoaded, settings.reduceMotion) {
        if (settingsLoaded) cacheSplashReduceMotion(context, settings.reduceMotion)
    }

    val uiFont = remember(settings.uiFontId) {
        runCatching { FontCatalog.fontFamily(context, settings.uiFontId) }.getOrNull()
            ?: EuristicFontFamily
    }
    val seed = if (settings.dynamicColor) artworkSeed else null

    EuristicTheme(
        darkTheme = darkTheme,
        dynamicColor = settings.dynamicColor,
        seedColor = seed,
        fontFamily = uiFont,
        reduceMotion = settings.reduceMotion,
    ) {
        // testTagsAsResourceId: KVM/uiautomator can find testTags in dumps.
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.semantics { testTagsAsResourceId = true },
        ) {
            Box {
                // Beranda's first composition is heavy (lists, artwork,
                // DataStore collectors); composing it under the splash
                // from frame 0 starved the intro of frames on device and
                // the user only ever saw the static system emblem
                // (verdict 2026-12-28). Give the splash the first 600ms
                // alone — it is already on screen — then compose Beranda
                // underneath the remaining intro/fade (1100ms total).
                var rootReady by remember { mutableStateOf(!showSplashIntro) }
                LaunchedEffect(showSplashIntro) {
                    if (showSplashIntro) {
                        kotlinx.coroutines.delay(600)
                        rootReady = true
                    }
                }
                if (rootReady) {
                    RootScreen(vm = vm, intent = intent)
                    BatteryPrompt(vm = vm)
                    // Update sheet host: auto-opens once per new
                    // version. Composing it at frame 0 instantiated
                    // UpdateManager (OkHttp transport + restore IO +
                    // foreground loop) under the splash, defeating
                    // EuristicApp's 4 s startup deferral; the open
                    // request is a StateFlow counter, so a deferred
                    // host still honours a notification tap.
                    UpdateSheetHost()
                }
                if (showSplashIntro) {
                    SplashIntroOverlay(
                        // The launch-time decision wins for this launch; a
                        // loaded setting that turns reduce-motion on stops
                        // the intro immediately instead of finishing it.
                        reduceMotion = reduceMotionAtLaunch ||
                            (settingsLoaded && settings.reduceMotion),
                    )
                }
            }
        }
    }
}

/**
 * Non-intrusive one-time battery-optimization prompt. Never shown on first
 * launch: it only appears after playback has started for the first time in
 * this process (the persisted [settings.batteryPromptShown] flag still makes
 * it once-only across launches; Settings has the same entry point anytime).
 */
@Composable
private fun BatteryPrompt(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Projection, not whole PlayerState: this prompt sits at the root
    // for the whole process lifetime, and collecting the full state
    // recomposed it on every 500ms position tick forever -- even
    // after the prompt was shown/dismissed and it renders nothing.
    // isPlaying distinct means it now recomposes only on play/pause.
    val isPlaying by remember(vm) {
        vm.playerState.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val context = LocalContext.current
    var dismissed by remember { mutableStateOf(false) }
    var allow by remember { mutableStateOf(true) }
    var playbackStarted by remember { mutableStateOf(false) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) playbackStarted = true
    }
    val powerManager = remember(context) {
        context.getSystemService(android.os.PowerManager::class.java)
    }
    val alreadyExempt = remember(context) {
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    if (!playbackStarted || dismissed || alreadyExempt || settings.batteryPromptShown) return

    GlassAlertDialog(
        onDismissRequest = {
            dismissed = true
            vm.updateSettings { it.copy(batteryPromptShown = true) }
        },
        title = { Text(stringResource(R.string.battery_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.battery_body))
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.battery_allow),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    LiquidGlassSwitch(
                        checked = allow,
                        onCheckedChange = { allow = it },
                        testTag = "switch_battery_prompt",
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    dismissed = true
                    vm.updateSettings { it.copy(batteryPromptShown = true) }
                    if (allow) {
                        val _ = runCatching {
                            // No special battery-optimization permission:
                            // open the system list where the user toggles Euristic.
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("battery_allow"),
            ) { Text(stringResource(R.string.battery_allow)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    dismissed = true
                    vm.updateSettings { it.copy(batteryPromptShown = true) }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("battery_later"),
            ) { Text(stringResource(R.string.battery_later)) }
        },
        modifier = Modifier.padding(8.dp).testTag("battery_prompt"),
    )
    Spacer(Modifier.height(0.dp))
}
