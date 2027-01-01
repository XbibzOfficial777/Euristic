package com.app.euristic.ui

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.app.euristic.R
import com.app.euristic.auth.AccountSessions
import com.app.euristic.auth.AccountState
import com.app.euristic.auth.AccountStatus
import com.app.euristic.auth.LOGIN_BLANK_PROBE_JS
import com.app.euristic.auth.LoginBlankAction
import com.app.euristic.auth.LoginErrorKind
import com.app.euristic.auth.LoginLoadError
import com.app.euristic.auth.LoginProbe
import com.app.euristic.auth.MusicService
import com.app.euristic.auth.createLoginWebView
import com.app.euristic.auth.isLoginPageBlank
import com.app.euristic.auth.loginBlankAction
import com.app.euristic.auth.parseLoginProbe
import com.app.euristic.auth.shouldCaptureSession
import com.app.euristic.data.ImportPreview
import com.app.euristic.data.ImportSource
import com.app.euristic.data.ImportTrack
import com.app.euristic.data.Playlist
import com.app.euristic.data.PlaylistImporter
import com.app.euristic.data.ProviderSyncState
import com.app.euristic.data.SyncStatus
import com.app.euristic.data.ShareLinks
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.data.playlistOriginSource
import com.app.euristic.data.toOrigin
import com.kyant.shapes.Capsule
import compose.icons.SimpleIcons
import compose.icons.simpleicons.Applemusic
import compose.icons.simpleicons.Spotify
import compose.icons.simpleicons.Youtubemusic
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun serviceIcon(service: MusicService): ImageVector = when (service) {
    MusicService.SPOTIFY -> SimpleIcons.Spotify
    MusicService.APPLE_MUSIC -> SimpleIcons.Applemusic
    MusicService.YOUTUBE_MUSIC -> SimpleIcons.Youtubemusic
}

private fun serviceColor(service: MusicService): Color = when (service) {
    MusicService.SPOTIFY -> Color(0xFF1DB954)
    MusicService.APPLE_MUSIC -> Color(0xFFFA2D48)
    MusicService.YOUTUBE_MUSIC -> Color(0xFFFF0000)
}

/**
 * Fixture-only seed for the real preview card below (matched / duplicate /
 * not-found rows + save action), used by the KVM import-preview and
 * import-confirm fixtures so the card is screenshot-able without a real
 * account or network fetch. Never set outside fixture mode; the playlist
 * name says "fixture" so it cannot be mistaken for a real import.
 */
private fun fixtureImportPreview(): ImportPreview {
    val matchedTrack = ImportTrack(title = "Euristic fixture", artist = "Euristic")
    val duplicateTrack = ImportTrack(title = "Euristic fixture", artist = "Euristic")
    val missingTrack = ImportTrack(title = "Euristic fixture missing", artist = "Euristic")
    return ImportPreview(
        name = "Euristic fixture playlist",
        source = ImportSource.SPOTIFY,
        tracks = listOf(matchedTrack, duplicateTrack, missingTrack),
        matched = listOf(
            matchedTrack to Song(
                id = "euristic-fixture", title = "Euristic fixture",
                artist = "Euristic", durationMs = 214_000, source = SongSource.LOCAL,
            ),
            duplicateTrack to null,
            missingTrack to null,
        ),
        duplicates = 1,
        sourcePlaylistId = "fixture-spotify-playlist",
    )
}

/**
 * Provider badge for an imported playlist (logo + source label, plus the
 * last sync date when known). Renders nothing for local playlists.
 * Hook for the playlist-detail header (Screens.kt SongListScreen, owned
 * by another worker): inside the header Column, right after the
 * songs-count Text, add `ImportedPlaylistSourceBadge(playlist)`.
 */
@Composable
fun ImportedPlaylistSourceBadge(playlist: Playlist?, modifier: Modifier = Modifier) {
    val origin = playlist?.origin.orEmpty()
    val source = playlistOriginSource(origin) ?: return
    val (icon, labelRes, tint) = when (source) {
        ImportSource.YOUTUBE -> Triple(SimpleIcons.Youtubemusic, R.string.source_youtube, Color(0xFFFF0000))
        ImportSource.SPOTIFY -> Triple(SimpleIcons.Spotify, R.string.source_spotify, Color(0xFF1DB954))
        ImportSource.APPLE -> Triple(SimpleIcons.Applemusic, R.string.source_apple, Color(0xFFFA243C))
        ImportSource.UNKNOWN -> return
    }
    val label = stringResource(labelRes)
    val lastSyncedAt = playlist?.lastSyncedAt ?: 0L
    val syncedLabel = remember(lastSyncedAt) {
        if (lastSyncedAt <= 0L) {
            ""
        } else {
            java.text.DateFormat
                .getDateInstance(java.text.DateFormat.MEDIUM, java.util.Locale.getDefault())
                .format(java.util.Date(lastSyncedAt))
        }
    }
    Row(
        modifier.clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag("playlist_source_" + source.toOrigin().lowercase()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
        Text(
            if (syncedLabel.isBlank()) {
                label
            } else {
                stringResource(R.string.playlist_source_synced, label, syncedLabel)
            },
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/** Stable sync error code -> localized string (id/en/zh). */
internal fun syncErrorMessageRes(code: String): Int = when (code) {
    "login_expired" -> R.string.sync_error_login_expired
    "offline" -> R.string.sync_error_offline
    "rate_limited" -> R.string.sync_error_rate_limited
    "forbidden" -> R.string.sync_error_forbidden
    "not_connected" -> R.string.sync_unavailable_not_connected
    "spotify_no_token" -> R.string.sync_unavailable_spotify_token
    "apple_no_token" -> R.string.sync_unavailable_apple_token
    "apple_needs_developer_token" -> R.string.sync_unavailable_apple_dev_token
    else -> R.string.sync_error_generic
}

/** Login WebView failure kind -> localized diagnostic string (id/en/zh). */
internal fun loginErrorMessageRes(kind: LoginErrorKind): Int = when (kind) {
    LoginErrorKind.NETWORK -> R.string.login_error_network
    LoginErrorKind.HOST_LOOKUP -> R.string.login_error_host
    LoginErrorKind.TIMEOUT -> R.string.login_error_timeout
    LoginErrorKind.SSL -> R.string.login_error_ssl
    LoginErrorKind.HTTP -> R.string.login_error_http
    LoginErrorKind.BLOCKED -> R.string.login_error_blocked
    LoginErrorKind.RENDERER_GONE -> R.string.login_error_renderer
    LoginErrorKind.BLANK_PAGE -> R.string.login_error_blank
    LoginErrorKind.REDIRECT_LOOP -> R.string.login_error_redirect
    LoginErrorKind.UNKNOWN -> R.string.login_load_failed
}

/**
 * Import failure -> localized string. PlaylistImporter throws Indonesian
 * detail messages; showing them raw leaks the wrong language in en/zh, so
 * the UI maps the known cases and falls back to a localized generic error.
 */
internal fun importErrorMessageRes(message: String): Int = when {
    message.contains("privat", ignoreCase = true) ||
        message.contains("private", ignoreCase = true) -> R.string.import_private
    message.contains("tidak dikenali", ignoreCase = true) -> R.string.import_link_unknown
    else -> R.string.msg_import_failed
}

/**
 * Auto-sync status + "Sinkronkan sekarang" for one provider, shown in
 * Asal musik and reused by Pustaka. Error/unavailable states explain
 * themselves in the current locale and offer Coba lagi where retrying
 * can help.
 */
@Composable
internal fun ProviderSyncRow(
    state: ProviderSyncState?,
    connected: Boolean,
    testTagPrefix: String,
    onSyncNow: () -> Unit,
    showSyncButton: Boolean = true,
) {
    val status = state?.status ?: SyncStatus.IDLE
    Column(
        Modifier.fillMaxWidth().testTag(testTagPrefix + "_sync_state"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when {
            status == SyncStatus.SYNCING -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(Modifier.size(16.dp))
                Text(
                    stringResource(R.string.sync_syncing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            status == SyncStatus.ERROR || status == SyncStatus.UNAVAILABLE -> Text(
                stringResource(syncErrorMessageRes(state?.errorCode.orEmpty())),
                style = MaterialTheme.typography.bodySmall,
                color = if (status == SyncStatus.ERROR) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.testTag(testTagPrefix + "_sync_error"),
            )
            status == SyncStatus.SUCCESS -> {
                val syncedAt = state?.lastSyncAt ?: 0L
                val timeLabel = remember(syncedAt) {
                    if (syncedAt <= 0L) {
                        ""
                    } else {
                        java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.MEDIUM,
                            java.text.DateFormat.SHORT,
                            java.util.Locale.getDefault(),
                        ).format(java.util.Date(syncedAt))
                    }
                }
                Text(
                    if ((state?.playlistCount ?: 0) == 0) {
                        stringResource(R.string.sync_empty_account)
                    } else {
                        pluralStringResource(
                            R.plurals.sync_result,
                            state?.playlistCount ?: 0,
                            state?.playlistCount ?: 0,
                            state?.songCount ?: 0,
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (timeLabel.isNotBlank()) {
                    Text(
                        stringResource(R.string.sync_last, timeLabel),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if ((state?.failedPlaylists ?: 0) > 0) {
                    Text(
                        pluralStringResource(
                            R.plurals.sync_partial_failed,
                            state?.failedPlaylists ?: 0,
                            state?.failedPlaylists ?: 0,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            connected -> Text(
                stringResource(R.string.sync_never),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Unit
        }
        if (connected && showSyncButton) {
            OutlinedButton(
                onClick = onSyncNow,
                enabled = status != SyncStatus.SYNCING,
                modifier = Modifier.testTag(testTagPrefix + "_sync_now"),
            ) {
                Text(
                    stringResource(
                        if (status == SyncStatus.ERROR) R.string.retry
                        else R.string.sync_now,
                    ),
                )
            }
        }
    }
}

@Composable
fun AccountsImportScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    initialLink: String = "",
    fixturePreview: Boolean = false,
    fixtureProgress: Boolean = false,
    initialLogin: String = "",
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val syncStates by vm.syncStates.collectAsStateWithLifecycle()
    val connectedSources by vm.connectedSources.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var loginService by remember(initialLogin) {
        mutableStateOf(
            MusicService.entries.firstOrNull { it.name == initialLogin },
        )
    }
    var statusVersion by remember { mutableIntStateOf(0) }
    var verified by remember { mutableStateOf<Map<MusicService, Boolean?>>(emptyMap()) }
    var accountNames by remember { mutableStateOf<Map<MusicService, String>>(emptyMap()) }
    var link by remember(initialLink) { mutableStateOf(initialLink) }
    var preview by remember(fixturePreview) {
        mutableStateOf<ImportPreview?>(if (fixturePreview) fixtureImportPreview() else null)
    }
    // Fixture mode seeds the real matching-progress UI (37/120) so the
    // progress + cancel states are screenshot-able without a large import.
    var progress by remember(fixtureProgress) {
        mutableStateOf<Pair<Int, Int>?>(if (fixtureProgress) 37 to 120 else null)
    }
    var importError by remember { mutableStateOf<String?>(null) }
    var importJob by remember { mutableStateOf<Job?>(null) }
    var scanning by remember { mutableStateOf(false) }
    // Disconnect always asks first (glass verification dialog); tapping
    // Putuskan never disconnects immediately.
    var disconnectService by remember { mutableStateOf<MusicService?>(null) }
    var confirmCancelImport by remember { mutableStateOf(false) }
    // Preview row index being fixed by manual search, rows the user
    // already replaced by hand, and whether all preview rows are shown.
    var manualMatchIndex by remember { mutableStateOf<Int?>(null) }
    var manualPicks by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var previewExpanded by remember { mutableStateOf(false) }
    val importer = remember(vm) { PlaylistImporter(vm.innerTube) }

    fun verify(service: MusicService) {
        if (service == MusicService.SPOTIFY) {
            scope.launch {
                // Real profile photo + name from the user's own
                // session, classified: only a fetched profile marks
                // the session verified. A session Spotify no longer
                // honours is EXPIRED (re-login offered); an endpoint
                // or network failure leaves the previous verdict
                // untouched instead of the old behaviour — any sp_dc
                // present read as "connected" with no name/photo and
                // a dead session could never be re-logged-in.
                when (val outcome = com.app.euristic.auth.SpotifyProfile
                    .fetchResult(vm.secureStore.get(service.secureKey))) {
                    is com.app.euristic.auth.SpotifyProfile.Result.Success -> {
                        val profile = outcome.profile
                        verified = verified + (service to true)
                        accountNames = if (profile.name.isBlank()) {
                            accountNames - service
                        } else {
                            accountNames + (service to profile.name)
                        }
                        AccountState.recordVerification(
                            vm.secureStore, service, true,
                            accountName = profile.name,
                            avatarUrl = profile.avatarUrl,
                        )
                        statusVersion++
                        // Connected: auto-sync account playlists (6h
                        // gate inside; the connect path forces via
                        // onAccountConnected).
                        vm.syncAccount(vm.sourceFor(service), force = false)
                    }
                    com.app.euristic.auth.SpotifyProfile.Result.Expired -> {
                        verified = verified + (service to false)
                        AccountState.recordVerification(
                            vm.secureStore, service, false,
                        )
                        statusVersion++
                        android.util.Log.w(
                            "EuristicLogin", "spotify session expired",
                        )
                    }
                    is com.app.euristic.auth.SpotifyProfile.Result.Unavailable -> {
                        statusVersion++
                        android.util.Log.w(
                            "EuristicLogin",
                            "spotify verify unavailable code=${outcome.code}",
                        )
                    }
                }
            }
            return
        }
        if (service != MusicService.YOUTUBE_MUSIC) {
            val ok = AccountSessions.hasSession(
                service, vm.secureStore.get(service.secureKey),
            )
            verified = verified + (service to ok)
            AccountState.recordVerification(vm.secureStore, service, ok)
            if (ok) vm.syncAccount(vm.sourceFor(service), force = false)
            return
        }
        scope.launch {
            // Live account check: name + real profile photo from the session.
            val account = runCatching { vm.innerTube.account() }.getOrNull()
            val libraryOk = runCatching {
                vm.innerTube.browse("FEmusic_library_landing").isNotEmpty()
            }.getOrDefault(false)
            val ok = account != null || libraryOk
            verified = verified + (service to ok)
            if (!account?.name.isNullOrBlank()) {
                accountNames = accountNames + (service to account.name)
            }
            AccountState.recordVerification(
                vm.secureStore, service, ok,
                accountName = account?.name, avatarUrl = account?.avatarUrl,
            )
            statusVersion++
            // Connected (verdict 18:22: profile showed but playlists were
            // never fetched): auto-sync, 6h gate inside.
            if (ok) vm.syncAccount(vm.sourceFor(service), force = false)
        }
    }

    LaunchedEffect(Unit) {
        MusicService.entries.forEach { service ->
            vm.secureStore.get(service.secureKey + "_name")?.let { name ->
                accountNames = accountNames + (service to name)
            }
            if (AccountSessions.hasSession(service, vm.secureStore.get(service.secureKey))) {
                verify(service)
            }
        }
        val extracted = ShareLinks.extractLink(initialLink) ?: initialLink
        if (extracted.isNotBlank()) link = extracted
    }

    fun startImport() {
        val target = ShareLinks.extractLink(link) ?: link.trim()
        if (target.isBlank()) return
        importJob?.cancel()
        preview = null
        manualPicks = emptySet()
        previewExpanded = false
        importError = null
        progress = 0 to 0
        importJob = scope.launch {
            try {
                val fetched = importer.fetchImport(target)
                val matched = importer.matchTracks(fetched.tracks) { done, total ->
                    progress = done to total
                }
                preview = ImportPreview(
                    name = fetched.name,
                    source = importer.detectSource(target),
                    tracks = fetched.tracks,
                    matched = matched,
                    duplicates = importer.countDuplicates(fetched.tracks),
                    sourcePlaylistId = fetched.sourcePlaylistId
                        .ifBlank { importer.extractSourcePlaylistId(target) },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                importError = null
                throw e
            } catch (e: Exception) {
                importError = e.message ?: "error"
            } finally {
                progress = null
            }
        }
    }

    // QR scanner push/pop animated; camera leaves composition on exit.
    AnimatedDetailNav(
        targetState = scanning,
        depth = { if (it) 1 else 0 },
        forward = scanning,
        modifier = Modifier.fillMaxSize(),
        predictiveBackEnabled = scanning,
        onPredictiveBack = { scanning = false },
        label = "importQrNav",
    ) { shownScanning ->
    if (shownScanning) {
        QrScannerScreen(
            onResult = { scanned ->
                scanning = false
                link = ShareLinks.extractLink(scanned) ?: scanned
                startImport()
            },
            onBack = { scanning = false },
            bottomPadding = bottomPadding,
        )
    } else {

    FeatureScaffold(
        title = stringResource(R.string.settings_accounts),
        testTag = "accounts_import_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        MusicService.entries.forEach { service ->
            val status = remember(statusVersion, verified) {
                AccountSessions.status(vm.secureStore, service, verified[service])
            }
            val name = accountNames[service].orEmpty()
            // SecureStore reads hit disk; cache per status change instead
            // of re-reading on every recompose of this row.
            val avatarUrl = remember(statusVersion, service) {
                vm.secureStore.get(service.secureKey + "_avatar").orEmpty()
            }
            SectionCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape)
                            .background(serviceColor(service).copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = com.app.euristic.data.RendererParser.resizeArtwork(avatarUrl, 192),
                                contentDescription = name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        } else if (name.isNotBlank() &&
                            status == AccountStatus.CONNECTED
                        ) {
                            Text(
                                name.take(1).uppercase(),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = serviceColor(service),
                            )
                        } else {
                            Icon(
                                serviceIcon(service),
                                contentDescription = service.displayName,
                                tint = serviceColor(service),
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            service.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.testTag(
                                when (service) {
                                    MusicService.YOUTUBE_MUSIC -> "import_ytm"
                                    MusicService.SPOTIFY -> "import_spotify"
                                    MusicService.APPLE_MUSIC -> "import_apple"
                                },
                            ),
                        )
                        Text(
                            when {
                                name.isNotBlank() -> name
                                service == MusicService.SPOTIFY ->
                                    stringResource(R.string.source_spotify_body)
                                service == MusicService.APPLE_MUSIC ->
                                    stringResource(R.string.source_apple_body)
                                else -> stringResource(R.string.source_youtube_body)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            when (status) {
                                AccountStatus.CONNECTED -> stringResource(R.string.account_connected)
                                AccountStatus.EXPIRED ->
                                    stringResource(R.string.account_not_connected) +
                                        " · " + stringResource(R.string.account_expired)
                                AccountStatus.NOT_CONNECTED -> stringResource(R.string.account_not_connected)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (status == AccountStatus.CONNECTED) {
                                Color(0xFF1DB954)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.testTag(
                                "account_status_" + service.name.lowercase(),
                            ),
                        )
                    }
                    if (status == AccountStatus.CONNECTED) {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (service == MusicService.SPOTIFY && status == AccountStatus.CONNECTED) {
                    SpotifyCanvas(preview)
                }
                ProviderSyncRow(
                    state = syncStates[vm.sourceFor(service)],
                    connected = vm.sourceFor(service) in connectedSources ||
                        status == AccountStatus.CONNECTED,
                    testTagPrefix = "account_" + service.name.lowercase(),
                    onSyncNow = {
                        vm.syncAccount(
                            vm.sourceFor(service), force = true, manual = true,
                        )
                    },
                    showSyncButton = false,
                )
                if (status == AccountStatus.CONNECTED) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                vm.syncAccount(
                                    vm.sourceFor(service), force = true, manual = true,
                                )
                            },
                            enabled = syncStates[vm.sourceFor(service)]?.status !=
                                SyncStatus.SYNCING,
                            modifier = Modifier.weight(1f)
                                .testTag(
                                    "account_" + service.name.lowercase() + "_sync_now",
                                ),
                        ) { Text(stringResource(R.string.account_sync_playlists)) }
                        OutlinedButton(
                            onClick = { disconnectService = service },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.weight(1f)
                                .testTag("account_disconnect_" + service.name.lowercase()),
                        ) { Text(stringResource(R.string.account_disconnect)) }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = Capsule(),
                            color = Color.White,
                            modifier = Modifier
                                .clickable { loginService = service }
                                .testTag("account_connect_" + service.name.lowercase()),
                        ) {
                            Text(
                                stringResource(R.string.source_connect),
                                modifier = Modifier.padding(
                                    horizontal = 20.dp, vertical = 10.dp,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.Black,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        if (status == AccountStatus.EXPIRED) {
                            OutlinedButton(
                                onClick = { disconnectService = service },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                                modifier = Modifier.testTag(
                                    "account_disconnect_" + service.name.lowercase(),
                                ),
                            ) { Text(stringResource(R.string.account_disconnect)) }
                        }
                    }
                }
            }
        }

        SectionCard {
            Text(stringResource(R.string.import_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.import_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = link,
                onValueChange = { link = it },
                placeholder = {
                    Text(
                        stringResource(R.string.import_link_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                shape = RoundedCornerShape(16.dp),
                singleLine = false,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().testTag("import_link"),
                trailingIcon = {
                    IconButton(
                        onClick = { scanning = true },
                        modifier = Modifier.testTag("import_qr"),
                    ) {
                        Icon(
                            Icons.Rounded.QrCodeScanner,
                            contentDescription = stringResource(R.string.settings_qr),
                        )
                    }
                },
            )
            val currentProgress = progress
            if (currentProgress != null) {
                val (done, total) = currentProgress
                Text(
                    stringResource(R.string.import_matching, done, total),
                    modifier = Modifier.testTag("import_progress"),
                )
                @OptIn(ExperimentalMaterial3Api::class)
                LinearWavyProgressIndicator(
                    progress = { if (total > 0) done.toFloat() / total else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                SecondaryAction(
                    text = stringResource(R.string.cancel),
                    testTag = "import_cancel",
                ) { confirmCancelImport = true }
            } else {
                PrimaryAction(
                    text = stringResource(R.string.import_fetch),
                    testTag = "import_fetch",
                    enabled = link.isNotBlank(),
                ) { startImport() }
            }
            importError?.let {
                BodyText(
                    stringResource(importErrorMessageRes(it)),
                    MaterialTheme.colorScheme.error,
                )
            }
        }

        preview?.let { result ->
            // Derived once per preview, not on every recompose (progress
            // ticks and link typing recompose this whole screen).
            val previewRows = remember(result, previewExpanded) {
                if (previewExpanded) result.matched else result.matched.take(30)
            }
            val previewMatchedCount = remember(result) { result.matchedCount }
            SectionCard {
                Text(
                    stringResource(R.string.import_preview),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("import_preview"),
                )
                Text(result.name, style = MaterialTheme.typography.titleLarge)
                ImportedPlaylistSourceBadge(
                    Playlist(
                        id = "import-preview",
                        name = result.name,
                        origin = result.source.toOrigin(),
                        sourcePlaylistId = result.sourcePlaylistId,
                    ),
                )
                Text(
                    stringResource(R.string.import_matched, previewMatchedCount, result.tracks.size),
                    modifier = Modifier.testTag("import_matched"),
                )
                if (result.duplicates > 0) {
                    Text(
                        stringResource(R.string.import_duplicates, result.duplicates),
                        modifier = Modifier.testTag("import_duplicates"),
                    )
                }
                previewRows.forEachIndexed { index, (track, matched) ->
                    // Not-found rows (and rows already replaced by hand)
                    // open manual search so the user can pick a match.
                    val canFix = matched == null || index in manualPicks
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (canFix) {
                                    Modifier.clickable { manualMatchIndex = index }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(vertical = 6.dp)
                            .testTag("import_preview_row_$index"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (matched != null && index in manualPicks) {
                                    matched.title + " — " + matched.artist
                                } else {
                                    track.artist
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (matched != null) {
                            Column(horizontalAlignment = Alignment.End) {
                                Text("✓", color = Color(0xFF1DB954))
                                if (index in manualPicks) {
                                    Text(
                                        stringResource(R.string.import_change_match),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        } else {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    stringResource(R.string.import_not_found),
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        stringResource(R.string.import_search_manual),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag(
                                            "import_manual_search_$index",
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                if (result.matched.size > 30) {
                    TextButton(
                        onClick = { previewExpanded = !previewExpanded },
                        modifier = Modifier.testTag("import_show_all"),
                    ) {
                        Text(
                            if (previewExpanded) {
                                stringResource(R.string.import_show_less)
                            } else {
                                stringResource(
                                    R.string.import_show_all, result.matched.size,
                                )
                            },
                        )
                    }
                }
                PrimaryAction(
                    text = stringResource(R.string.import_save),
                    testTag = "import_save",
                    enabled = previewMatchedCount > 0,
                ) {
                    val songs = result.matched.mapNotNull { it.second }.distinctBy { it.id }
                    // Re-importing the same playlist updates it in place
                    // (badge + lastSyncedAt refreshed), never duplicates.
                    val upsert = vm.library.upsertImportedPlaylist(
                        name = result.name,
                        songs = songs,
                        origin = result.source.toOrigin(),
                        sourcePlaylistId = result.sourcePlaylistId,
                    )
                    preview = null
                    manualPicks = emptySet()
                    previewExpanded = false
                    vm.showMessageRes(
                        if (upsert.updated) R.string.msg_import_updated else R.string.msg_import_saved,
                        result.name,
                    )
                }
            }
        }
        if (settings.cacheWifiOnly) {
            BodyText(stringResource(R.string.settings_wifi_only))
        }
    }

    loginService?.let { service ->
        LoginDialog(
            service = service,
            onDismiss = { loginService = null },
            onSessionCaptured = {
                loginService = null
                statusVersion++
                // Fresh connect: pull the account's playlists right away,
                // do not wait for the next app start.
                vm.onAccountConnected(service)
                verify(service)
            },
            capture = { AccountSessions.capture(context, vm.secureStore, service) },
            sessionFingerprint = {
                AccountSessions.sessionFingerprint(context, service)
            },
        )
    }

    disconnectService?.let { service ->
        DisconnectDialog(
            service = service,
            onDismiss = { disconnectService = null },
            onConfirm = {
                disconnectService = null
                AccountState.disconnect(context, vm.secureStore, service)
                vm.onAccountDisconnected(service)
                verified = verified + (service to null)
                accountNames = accountNames - service
                statusVersion++
            },
        )
    }

    if (confirmCancelImport) {
        TonalAlertDialog(
            onDismissRequest = { confirmCancelImport = false },
            title = { Text(stringResource(R.string.import_cancel_title)) },
            text = { Text(stringResource(R.string.import_cancel_body)) },
            dismissButton = {
                OutlinedButton(
                    onClick = { confirmCancelImport = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .testTag("import_cancel_keep"),
                ) { Text(stringResource(R.string.import_cancel_keep)) }
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmCancelImport = false
                        importJob?.cancel()
                        progress = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF3B30),
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .testTag("import_cancel_confirm"),
                ) { Text(stringResource(R.string.import_cancel)) }
            },
        )
    }

    val manualIndex = manualMatchIndex
    val currentPreview = preview
    if (manualIndex != null && currentPreview != null) {
        currentPreview.matched.getOrNull(manualIndex)?.let { (track, _) ->
            ManualMatchDialog(
                track = track,
                search = { query -> vm.innerTube.search(query) },
                onDismiss = { manualMatchIndex = null },
                onPick = { song ->
                    preview = currentPreview.copy(
                        matched = currentPreview.matched.mapIndexed { i, pair ->
                            if (i == manualIndex) pair.first to song else pair
                        },
                    )
                    manualPicks = manualPicks + manualIndex
                    manualMatchIndex = null
                },
            )
        }
    }
    }
    }
}

/**
 * Tonal verification before disconnecting any provider: synced/imported
 * playlists stay in Euristic, only the session is removed. Batal keeps
 * the connection; Putuskan (red) is the only path that disconnects.
 */
@Composable
private fun DisconnectDialog(
    service: MusicService,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        TonalWindowEffect()
        Column(
            Modifier.fillMaxWidth().widthIn(max = 420.dp)
                .tonalDialogSurface()
                .padding(22.dp)
                .testTag("account_disconnect_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(serviceColor(service).copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        serviceIcon(service),
                        contentDescription = service.displayName,
                        tint = serviceColor(service),
                        modifier = Modifier.size(26.dp),
                    )
                }
                Text(
                    stringResource(
                        R.string.account_disconnect_title, service.displayName,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                stringResource(
                    R.string.account_disconnect_body, service.displayName,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                        .testTag("account_disconnect_cancel"),
                ) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF3B30),
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.weight(1f)
                        .testTag("account_disconnect_confirm"),
                ) { Text(stringResource(R.string.account_disconnect)) }
            }
        }
    }
}

/**
 * Manual replacement search for a not-found import row, using the same
 * InnerTube search as the Cari tab. Picking a result swaps it into the
 * preview; nothing is saved until Simpan sebagai playlist.
 */
@Composable
private fun ManualMatchDialog(
    track: ImportTrack,
    search: suspend (String) -> List<Song>,
    onDismiss: () -> Unit,
    onPick: (Song) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember(track) { mutableStateOf(track.title + " " + track.artist) }
    var results by remember(track) { mutableStateOf<List<Song>>(emptyList()) }
    var searching by remember(track) { mutableStateOf(false) }
    var searched by remember(track) { mutableStateOf(false) }
    var failed by remember(track) { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun runSearch() {
        val target = query.trim()
        if (target.isBlank()) return
        searchJob?.cancel()
        searching = true
        failed = false
        searchJob = scope.launch {
            try {
                results = search(target)
                searched = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            } finally {
                searching = false
            }
        }
    }
    LaunchedEffect(track) { runSearch() }

    Dialog(onDismissRequest = onDismiss) {
        TonalWindowEffect()
        Column(
            Modifier.fillMaxWidth().widthIn(max = 420.dp)
                .tonalDialogSurface()
                .padding(22.dp)
                .testTag("import_manual_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.import_manual_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                track.title + " — " + track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        stringResource(R.string.search_hint),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                shape = RoundedCornerShape(16.dp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("import_manual_query"),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                        .testTag("import_manual_cancel"),
                ) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = { runSearch() },
                    enabled = query.isNotBlank() && !searching,
                    modifier = Modifier.weight(1f)
                        .testTag("import_manual_search_button"),
                ) { Text(stringResource(R.string.search_title)) }
            }
            when {
                searching -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.import_searching),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                failed -> Text(
                    stringResource(R.string.import_search_failed),
                    color = Color(0xFFFF6961),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("import_manual_error"),
                )
                searched && results.isEmpty() -> Text(
                    stringResource(R.string.search_no_results, query.trim()),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("import_manual_empty"),
                )
                else -> Column(
                    Modifier.fillMaxWidth().heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    results.forEachIndexed { index, song ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onPick(song) }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .testTag("import_manual_result_$index"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (song.artworkUrl.isNotBlank()) {
                                AsyncImage(
                                    model = com.app.euristic.data.RendererParser.resizeArtwork(song.artworkUrl, 192),
                                    contentDescription = song.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(44.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                            } else {
                                Box(
                                    Modifier.size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        serviceIcon(MusicService.YOUTUBE_MUSIC),
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.7f),
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    song.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                                                        maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    song.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Animated Spotify-style canvas strip from matched artwork (local only). */
@Composable
private fun SpotifyCanvas(preview: ImportPreview?) {
    val artworks = remember(preview) {
        preview?.matched?.mapNotNull { it.second?.artworkUrl }
            ?.filter { it.isNotBlank() }?.take(4).orEmpty()
    }
    if (artworks.isEmpty()) return
    // Slow Ken Burns drift, read in graphicsLayer only: the old
    // .scale(scale) read the phase in composition and recomposed the
    // row + all images every frame forever. Reduce-motion: static.
    val reduceMotion = LocalReduceMotion.current
    val scaleState = if (reduceMotion) {
        remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    } else {
        val transition = rememberInfiniteTransition(label = "spotify_canvas")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
            label = "canvas_scale",
        )
    }
    Row(
        Modifier.fillMaxWidth().height(96.dp).testTag("spotify_canvas"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        artworks.forEach { url ->
            AsyncImage(
                model = com.app.euristic.data.RendererParser.resizeArtwork(url, 384),
                contentDescription = null,
                modifier = Modifier.weight(1f).height(96.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .graphicsLayer {
                        scaleX = scaleState.value
                        scaleY = scaleState.value
                    },
            )
        }
    }
}

/**
 * Full-screen login for every provider, same chrome: title + host,
 * Tutup, a determinate progress bar plus a centered "Memuat…"
 * overlay until the page's content is PROVEN visible by the
 * in-page probe (not merely onPageFinished: a script-built form
 * that died before paint finishes loading as an empty black page,
 * which is exactly the reported Spotify failure), and a visible
 * diagnostic + Coba lagi state on every failure: network/DNS/
 * timeout, SSL, HTTP bot-wall, blocked host, renderer death, 30s
 * first-load timeout, and a finished-but-blank page (probed
 * in-page; auto-reloaded once cache-free, then reported). The
 * error state covers the whole WebView area when no content was
 * ever confirmed, so black is never what the user is left with;
 * with content confirmed it is a banner and the form stays usable.
 * Retry always builds a fresh WebView; "Hapus sesi tersimpan &
 * coba lagi" also expires the profile cookies, for a half-session
 * that redirects past the form into a blank page on every attempt.
 * Popup windows (Spotify captcha / social login) open as a child
 * overlay with its own Tutup and loading state instead of
 * hijacking the opener, and the blank probe watches whichever
 * window is in front.
 *
 * Session capture is snapshot-aware: the session-cookie
 * fingerprint is taken before the first load, and only a CHANGED
 * session (fresh login) or an unchanged session on a post-login
 * surface closes the dialog. A stale cookie left in the profile
 * therefore shows the form again instead of instantly closing and
 * re-marking a dead session connected. Capture also polls after
 * the first page finishes, because Spotify/Apple set their
 * session cookie inside their SPA without a full navigation.
 */
@Composable
private fun LoginDialog(
    service: MusicService,
    onDismiss: () -> Unit,
    onSessionCaptured: () -> Unit,
    capture: () -> Boolean,
    sessionFingerprint: () -> String,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<LoginLoadError?>(null) }
    var firstPageFinished by remember { mutableStateOf(false) }
    // Content proven visible by the probe; the loading overlay
    // stays up until then, so a blank/black page is never shown.
    var contentConfirmed by remember { mutableStateOf(false) }
    var childContentConfirmed by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var currentHost by remember { mutableStateOf("") }
    var currentPath by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var childWebView by remember { mutableStateOf<WebView?>(null) }
    // Bumping this recreates the WebView (fresh renderer + cache-free
    // first load); retrying on the same view reproduced blank pages
    // from a dead renderer or poisoned cache/profile state.
    var webViewGeneration by remember { mutableIntStateOf(0) }
    // Second rendering path (software layer, same UA), switched
    // on automatically when the primary config stays blank, or by
    // the header retry button if the revealed page paints black.
    // Manual retry keeps it: it was reached because primary failed.
    var useFallbackConfig by remember { mutableStateOf(false) }
    var snapshotFingerprint by remember { mutableStateOf(sessionFingerprint()) }
    // Google OAuth handed to a Custom Tab (real browser): guidance
    // banner + reopen button. The URL is kept only in memory.
    var googleOAuthUrl by remember { mutableStateOf<String?>(null) }
    var captured by remember { mutableStateOf(false) }

    fun reportError(error: LoginLoadError) {
        loading = false
        loadError = error
        // Host + code only: never URLs (auth params), never cookies.
        android.util.Log.w(
            "EuristicLogin",
            "service=${service.name} kind=${error.kind} " +
                "code=${error.code} host=${error.host}",
        )
    }

    fun openGoogleOAuth(url: String) {
        googleOAuthUrl = url
        childWebView = null
        childContentConfirmed = false
        loading = false
        // Custom Tab = the user's real browser, where Google
        // sign-in is allowed. Fall back to a plain VIEW intent if
        // no Custom Tabs provider exists; never back into WebView.
        val launched = runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, url.toUri())
            true
        }.getOrDefault(false)
        if (!launched) {
            val _ = runCatching {
                context.startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW, url.toUri(),
                    ),
                )
            }
        }
    }

    fun tryCapture() {
        if (captured) return
        val current = sessionFingerprint()
        if (!shouldCaptureSession(
                service, snapshotFingerprint, current, currentHost, currentPath,
            )
        ) {
            return
        }
        if (capture()) {
            captured = true
            android.util.Log.i(
                "EuristicLogin",
                "service=${service.name} session captured host=$currentHost",
            )
            onSessionCaptured()
        }
    }

    val scope = rememberCoroutineScope()
    fun retry(clearSavedSession: Boolean = false) {
        // No clearCache: wiping the HTTP cache forces the whole
        // JS bundle to re-download on the phone's slow link and
        // was part of why the form never finished. A fresh
        // WebView + cache-free NAVIGATION is not needed; the
        // bundle is versioned by the provider.
        loadError = null
        loading = true
        firstPageFinished = false
        contentConfirmed = false
        childContentConfirmed = false
        progress = 0
        childWebView = null
        captured = false
        if (clearSavedSession) {
            AccountSessions.clearWebViewCookies(context, service)
            // The next session cookie is by definition a fresh login.
            snapshotFingerprint = ""
            // Cookie expiry + storage deletion are async in the
            // browser process; rebuilding instantly let them land
            // on the fresh page's new cookies/storage and blank
            // it again. Give them a beat behind the loading
            // overlay before the new WebView loads anything.
            scope.launch {
                delay(1_200)
                webViewGeneration++
            }
        } else {
            webViewGeneration++
        }
    }

    /** Blank on the primary config: rebuild on the fallback path. */
    fun switchToFallbackConfig() {
        android.util.Log.w(
            "EuristicLogin",
            "service=${service.name} switching to fallback config " +
                "host=$currentHost",
        )
        useFallbackConfig = true
        loadError = null
        loading = true
        firstPageFinished = false
        contentConfirmed = false
        childContentConfirmed = false
        progress = 0
        childWebView = null
        webViewGeneration++
    }

    // SPA session poll: only after the first real page, so a stale
    // cookie left in the profile cannot auto-close the dialog
    // before the user gets a chance to sign in again (the snapshot
    // check in tryCapture is the second half of that guard).
    LaunchedEffect(service, firstPageFinished) {
        if (!firstPageFinished) return@LaunchedEffect
        while (true) {
            delay(2_000)
            tryCapture()
            if (captured) break
        }
    }
    // First load that neither finishes nor errors (hung connection,
    // provider stall) becomes error + retry instead of blank forever.
    LaunchedEffect(service, firstPageFinished, loadError, webViewGeneration) {
        if (firstPageFinished || loadError != null) return@LaunchedEffect
        delay(30_000)
        if (!firstPageFinished && loadError == null) {
            reportError(
                LoginLoadError(
                    LoginErrorKind.TIMEOUT,
                    host = runCatching { service.loginUrl.toUri().host.orEmpty() }
                        .getOrDefault(""),
                ),
            )
        }
    }
    // Finished-but-blank detection (Spotify "kosong hitam":
    // onPageFinished fired, body empty, no error, no timeout ever
    // fired again). Probe visible text/control counts once a second
    // on whichever window is in front; content confirms the page
    // (dropping the loading overlay) and resets the episode, so
    // later SPA transitions are watched too. A blank episode gets
    // one cache-free reload, then the visible blank-page
    // diagnostic. The probe reads counts only, never form values.
    LaunchedEffect(service, firstPageFinished, webViewGeneration) {
        if (!firstPageFinished) return@LaunchedEffect
        delay(1_200)
        var emptyProbes = 0
        var alreadyReloaded = false
        var probeFailures = 0
        var nullProbes = 0
        var loadingProbes = 0
        var probedView: WebView? = null
        var probe: LoginProbe? = null
        var lastProbe = LoginProbe(-1)
        while (true) {
            val child = childWebView
            val view = child ?: webView ?: break
            if (loadError != null && !contentConfirmed && child == null) break
            if (view !== probedView) {
                probedView = view
                emptyProbes = 0
                alreadyReloaded = false
                probeFailures = 0
                nullProbes = 0
            }
            probe = null
            val _ = runCatching {
                view.evaluateJavascript(LOGIN_BLANK_PROBE_JS) { raw ->
                    probe = parseLoginProbe(raw)
                }
            }
            delay(1_000)
            // The front window changed mid-probe; re-target.
            if ((childWebView ?: webView) !== view) continue
            // A probe callback that never returns (hung renderer /
            // JS context) used to loop here forever behind the
            // loading overlay: no reload, no fallback, no error.
            // Five silent probes count as a blank episode instead.
            if (probe == null) {
                nullProbes++
                if (nullProbes < 5) continue
            } else {
                nullProbes = 0
            }
            val currentProbe = probe ?: LoginProbe(0)
            lastProbe = currentProbe
            val score = currentProbe.score
            // Still downloading (progress < 100 or document not
            // complete): a blank body is expected, not a failure.
            // Counting these probes is what reload-looped the
            // form on a slow link. Only a COMPLETE document with
            // no visible content counts toward blank.
            if (isLoginPageBlank(score) &&
                (progress in 1..99 || currentProbe.readyState == "loading" ||
                    currentProbe.readyState == "interactive")
            ) {
                loadingProbes++
                if (loadingProbes < 45) continue
            } else {
                loadingProbes = 0
            }
            if (score < 0) {
                // Probe itself failed (JS error): never punish the
                // page, and never trap the user behind the loading
                // overlay because of it.
                probeFailures++
                if (probeFailures >= 3) {
                    if (child != null) childContentConfirmed = true
                    else contentConfirmed = true
                }
                continue
            }
            probeFailures = 0
            if (!isLoginPageBlank(score)) {
                // DOM score is the reveal signal. Do NOT gate the
                // overlay on sampling view.draw() pixels: a hardware-
                // accelerated WebView draws black into a software
                // canvas even when the page is painted (phone verdict
                // 2027-01-01: score=609, fallback=true, still 'black'),
                // so that probe kept the loading/error overlay over a
                // live form forever. Reveal on DOM; the header refresh
                // remains the escape if paint truly fails.
                emptyProbes = 0
                alreadyReloaded = false
                if (child != null) {
                    if (!childContentConfirmed) {
                        android.util.Log.i(
                            "EuristicLogin",
                            "service=${service.name} content confirmed " +
                                "host=$currentHost score=$score child=true",
                        )
                    }
                    childContentConfirmed = true
                } else {
                    if (!contentConfirmed) {
                        android.util.Log.i(
                            "EuristicLogin",
                            "service=${service.name} content confirmed " +
                                "host=$currentHost score=$score",
                        )
                    }
                    contentConfirmed = true
                }
                continue
            }
            emptyProbes++
            when (
                loginBlankAction(
                    emptyProbes, alreadyReloaded,
                    // A blank popup closes (FAIL branch); only the
                    // main window escalates to the fallback config.
                    alreadyFallback = useFallbackConfig || child != null,
                )
            ) {
                LoginBlankAction.WAIT -> Unit
                LoginBlankAction.RELOAD -> {
                    alreadyReloaded = true
                    android.util.Log.w(
                        "EuristicLogin",
                        "service=${service.name} blank page, reloading " +
                            "host=$currentHost child=${child != null}",
                    )
                    // Reload WITHOUT clearing cache: the JS
                    // bundle stays downloaded, only the document
                    // is re-requested.
                    view.loadUrl(
                        if (child != null) {
                            view.url?.takeIf { it.startsWith("https://") }
                                ?: service.loginUrl
                        } else {
                            service.loginUrl
                        },
                    )
                    // Give the reload time to paint before counting again.
                    delay(3_000)
                }
                LoginBlankAction.FALLBACK -> {
                    // Primary config blank even after a cache-free
                    // reload: rebuild on the fallback rendering
                    // path instead of erroring on the same config
                    // that just failed twice. This effect restarts
                    // via webViewGeneration/firstPageFinished.
                    switchToFallbackConfig()
                    break
                }
                LoginBlankAction.FAIL -> {
                    if (child != null) {
                        // A blank captcha/social popup must not kill
                        // the form behind it: close the popup, keep
                        // probing the opener, say what happened.
                        childWebView = null
                        childContentConfirmed = false
                        // Banner over the opener, not the full error
                        // overlay: the form behind was not the failure.
                        // The probe re-checks it and escalates if it
                        // is blank too.
                        contentConfirmed = true
                        reportError(
                            LoginLoadError(
                                LoginErrorKind.BLANK_PAGE, host = currentHost,
                                detail = "score=${lastProbe.score} " +
                                "state=${lastProbe.readyState} " +
                                "anak=${lastProbe.bodyChildren} " +
                                "skrip=${lastProbe.scripts} " +
                                "fallback=$useFallbackConfig",
                            ),
                        )
                    } else {
                        reportError(
                            LoginLoadError(
                                LoginErrorKind.BLANK_PAGE, host = currentHost,
                                detail = "score=${lastProbe.score} " +
                                "state=${lastProbe.readyState} " +
                                "anak=${lastProbe.bodyChildren} " +
                                "skrip=${lastProbe.scripts} " +
                                "fallback=$useFallbackConfig",
                            ),
                        )
                        break
                    }
                }
            }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val isSpotifyLogin = service == MusicService.SPOTIFY
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(if (isSpotifyLogin) 0.dp else 12.dp)
                .testTag("login_webview"),
            // Spotify uses a rectangular full-bleed surface so Compose's rounded
            // RenderNode outline clip cannot black out WebView rendering on HyperOS/Adreno.
            shape = if (isSpotifyLogin) RectangleShape else RoundedCornerShape(24.dp),
        ) {
            BackHandler {
                val child = childWebView
                val main = webView
                when {
                    child != null && child.canGoBack() -> child.goBack()
                    child != null -> childWebView = null
                    main != null && main.canGoBack() -> main.goBack()
                    else -> onDismiss()
                }
            }
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            service.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.testTag(
                                when (service) {
                                    MusicService.YOUTUBE_MUSIC -> "import_ytm"
                                    MusicService.SPOTIFY -> "import_spotify"
                                    MusicService.APPLE_MUSIC -> "import_apple"
                                },
                            ),
                        )
                        if (currentHost.isNotBlank()) {
                            Text(
                                currentHost,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("login_host"),
                            )
                        }
                    }
                    if (loading) {
                        CircularProgressIndicator(
                            Modifier.size(22.dp),
                        )
                        Spacer(Modifier.size(10.dp))
                    }
                    // Escape hatch for a page the probe cannot
                    // judge (DOM fine, paint black): first tap
                    // switches to the fallback rendering path,
                    // later taps rebuild it fresh.
                    IconButton(
                        onClick = {
                            if (useFallbackConfig) retry()
                            else switchToFallbackConfig()
                        },
                        modifier = Modifier.testTag("login_reload"),
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.retry),
                        )
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("login_close"),
                    ) {
                        Text(stringResource(R.string.close))
                    }
                }
                if (loading && loadError == null) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth().testTag("login_progress"),
                    )
                }
                // Banner only once real content is confirmed (the
                // form behind it stays usable, e.g. a blocked
                // navigation); before that the error covers the
                // whole area below instead of sitting over black.
                loadError?.takeIf { contentConfirmed }?.let { error ->
                    LoginErrorContent(
                        error = error,
                        service = service,
                        onRetry = { retry() },
                        onClearRetry = { retry(clearSavedSession = true) },
                    )
                }
                googleOAuthUrl?.let { oauthUrl ->
                    Column(
                        Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("login_google_guidance"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.login_google_custom_tab_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(R.string.login_google_custom_tab_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = { openGoogleOAuth(oauthUrl) },
                            modifier = Modifier.testTag("login_google_open_browser"),
                        ) {
                            Text(stringResource(R.string.login_google_open_browser))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    key(webViewGeneration) {
                    AndroidView(
                        factory = { ctx ->
                            createLoginWebView(
                                context = ctx,
                                service = service,
                                fallbackConfig = useFallbackConfig,
                                onPageStarted = { url ->
                                    if (!url.startsWith("about:")) {
                                        loading = true
                                        // A fresh navigation supersedes
                                        // the previous diagnostic, and
                                        // its content must be re-proven
                                        // before the overlay drops.
                                        loadError = null
                                        contentConfirmed = false
                                        val uri = runCatching { url.toUri() }
                                            .getOrNull()
                                        currentHost = uri?.host.orEmpty()
                                        currentPath = uri?.path.orEmpty()
                                    }
                                },
                                onProgress = { progress = it },
                                onPageFinished = { url ->
                                    if (!url.startsWith("about:")) {
                                        loading = false
                                        progress = 100
                                        firstPageFinished = true
                                        val uri = runCatching { url.toUri() }
                                            .getOrNull()
                                        currentHost = uri?.host.orEmpty()
                                        currentPath = uri?.path.orEmpty()
                                        android.util.Log.i(
                                            "EuristicLogin",
                                            "service=${service.name} " +
                                                "host=$currentHost",
                                        )
                                        tryCapture()
                                    }
                                },
                                // Render process died: show the diagnostic
                                // + retry (which builds a fresh WebView)
                                // instead of silently closing the dialog.
                                onRenderProcessGone = {
                                    webView = null
                                    contentConfirmed = false
                                    reportError(
                                        LoginLoadError(
                                            LoginErrorKind.RENDERER_GONE,
                                            host = currentHost,
                                        ),
                                    )
                                },
                                onLoadError = { error -> reportError(error) },
                                onBlockedNavigation = { host ->
                                    reportError(
                                        LoginLoadError(
                                            LoginErrorKind.BLOCKED, host = host,
                                        ),
                                    )
                                },
                                onChildWindow = { child ->
                                    childContentConfirmed = false
                                    childWebView = child
                                },
                                onCloseChildWindow = {
                                    if (childWebView != null) {
                                        childWebView = null
                                    } else {
                                        onDismiss()
                                    }
                                },
                                onExternalOAuth = { url -> openGoogleOAuth(url) },
                            ).also { view ->
                                webView = view
                                view.loadUrl(service.loginUrl)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { view ->
                            view.stopLoading()
                            view.destroy()
                        },
                    )
                    }
                    if (!contentConfirmed && loadError == null) {
                        Column(
                            Modifier.fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface)
                                .testTag("login_loading"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(36.dp))
                            Spacer(Modifier.height(14.dp))
                            Text(
                                stringResource(R.string.home_loading_section),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                service.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    loadError?.takeIf { !contentConfirmed }?.let { error ->
                        Box(
                            Modifier.fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface)
                                .testTag("login_error_overlay"),
                            contentAlignment = Alignment.Center,
                        ) {
                            LoginErrorContent(
                                error = error,
                                service = service,
                                onRetry = { retry() },
                                onClearRetry = {
                                    retry(clearSavedSession = true)
                                },
                            )
                        }
                    }
                    childWebView?.let { child ->
                        key(child) {
                            Column(
                                Modifier.fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface)
                                    .testTag("login_child_window"),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        service.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    OutlinedButton(
                                        onClick = { childWebView = null },
                                        modifier = Modifier.testTag("login_child_close"),
                                    ) {
                                        Text(stringResource(R.string.close))
                                    }
                                }
                                Box(
                                    Modifier.fillMaxWidth().weight(1f),
                                ) {
                                    AndroidView(
                                        factory = {
                                            child.apply {
                                                layoutParams = ViewGroup.LayoutParams(
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                )
                                                visibility = View.VISIBLE
                                                alpha = 1f
                                                onResume()
                                                resumeTimers()
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                        onRelease = { view ->
                                            view.stopLoading()
                                            view.destroy()
                                        },
                                    )
                                    if (!childContentConfirmed) {
                                        Column(
                                            Modifier.fillMaxSize()
                                                .background(
                                                    MaterialTheme.colorScheme.surface,
                                                )
                                                .testTag("login_child_loading"),
                                            horizontalAlignment =
                                                Alignment.CenterHorizontally,
                                            verticalArrangement =
                                                Arrangement.Center,
                                        ) {
                                            CircularProgressIndicator(
                                                Modifier.size(36.dp),
                                            )
                                            Spacer(Modifier.height(14.dp))
                                            Text(
                                                stringResource(
                                                    R.string.home_loading_section,
                                                ),
                                                style = MaterialTheme.typography
                                                    .bodyMedium,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Diagnostic + retry actions, shared by the banner and overlay. */
@Composable
private fun LoginErrorContent(
    error: LoginLoadError,
    service: MusicService,
    onRetry: () -> Unit,
    onClearRetry: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(loginErrorMessageRes(error.kind)),
            modifier = Modifier.testTag("login_error"),
        )
        if (error.host.isNotBlank() || error.code != 0) {
            Text(
                stringResource(
                    R.string.login_error_detail,
                    error.host.ifBlank { service.displayName },
                    error.code,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("login_error_detail"),
            )
        }
        if (error.detail.isNotBlank()) {
            Text(
                error.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("login_error_probe"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier.weight(1f).testTag("login_retry"),
            ) {
                Text(
                    stringResource(R.string.retry),
                    maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            OutlinedButton(
                onClick = onClearRetry,
                modifier = Modifier.weight(1f)
                    .testTag("login_clear_session_retry"),
            ) {
                Text(
                    stringResource(R.string.login_clear_session_retry),
                    maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}
