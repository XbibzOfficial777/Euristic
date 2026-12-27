package com.app.euristic.ui

import android.webkit.WebView
import androidx.core.net.toUri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.app.euristic.R
import com.app.euristic.auth.AccountSessions
import com.app.euristic.auth.AccountState
import com.app.euristic.auth.AccountStatus
import com.app.euristic.auth.MusicService
import com.app.euristic.auth.createLoginWebView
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
import compose.icons.SimpleIcons
import compose.icons.simpleicons.Applemusic
import compose.icons.simpleicons.Spotify
import compose.icons.simpleicons.Youtubemusic
import kotlinx.coroutines.Job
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
                        stringResource(
                            R.string.sync_result,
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
                        stringResource(
                            R.string.sync_partial_failed,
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
        if (connected) {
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
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val syncStates by vm.syncStates.collectAsState()
    val connectedSources by vm.connectedSources.collectAsState()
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
    val importer = remember(vm) { PlaylistImporter(vm.innerTube) }

    fun verify(service: MusicService) {
        if (service == MusicService.SPOTIFY) {
            scope.launch {
                // Real profile photo + name from the user's own session.
                val profile = com.app.euristic.auth.SpotifyProfile.fetch(
                    vm.secureStore.get(service.secureKey),
                )
                val ok = profile != null || AccountSessions.hasSession(
                    service, vm.secureStore.get(service.secureKey),
                )
                verified = verified + (service to ok)
                if (!profile?.name.isNullOrBlank()) {
                    accountNames = accountNames + (service to profile.name)
                }
                AccountState.recordVerification(
                    vm.secureStore, service, ok,
                    accountName = profile?.name, avatarUrl = profile?.avatarUrl,
                )
                statusVersion++
                // Connected: auto-sync account playlists (6h gate inside;
                // the connect path forces via onAccountConnected).
                if (ok) vm.syncAccount(vm.sourceFor(service), force = false)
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

    if (scanning) {
        QrScannerScreen(
            onResult = { scanned ->
                scanning = false
                link = ShareLinks.extractLink(scanned) ?: scanned
                startImport()
            },
            onBack = { scanning = false },
        )
        return
    }

    FeatureScaffold(
        title = stringResource(R.string.settings_accounts),
        testTag = "accounts_import_screen",
        onBack = onBack,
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
                        if (service == MusicService.YOUTUBE_MUSIC && avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = avatarUrl,
                                contentDescription = name,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        } else if (service == MusicService.YOUTUBE_MUSIC && name.isNotBlank()) {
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
                                AccountStatus.EXPIRED -> stringResource(R.string.account_not_connected) + " · expired"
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
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { loginService = service },
                        modifier = Modifier.weight(1f)
                            .testTag("account_connect_" + service.name.lowercase()),
                    ) { Text(stringResource(R.string.account_connect)) }
                    if (status != AccountStatus.NOT_CONNECTED) {
                        OutlinedButton(
                            onClick = {
                                AccountState.disconnect(context, vm.secureStore, service)
                                vm.onAccountDisconnected(service)
                                verified = verified + (service to null)
                                accountNames = accountNames - service
                                statusVersion++
                            },
                            modifier = Modifier.weight(1f)
                                .testTag("account_disconnect_" + service.name.lowercase()),
                        ) { Text(stringResource(R.string.account_disconnect)) }
                    }
                }
            }
        }

        SectionCard {
            Text(stringResource(R.string.import_title), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = link,
                onValueChange = { link = it },
                label = { Text(stringResource(R.string.import_hint)) },
                singleLine = false,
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
                LinearProgressIndicator(
                    progress = { if (total > 0) done.toFloat() / total else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                SecondaryAction(
                    text = stringResource(R.string.cancel),
                    testTag = "import_cancel",
                ) {
                    importJob?.cancel()
                    progress = null
                }
            } else {
                PrimaryAction(
                    text = stringResource(R.string.import_fetch),
                    testTag = "import_fetch",
                    enabled = link.isNotBlank(),
                ) { startImport() }
            }
            importError?.let { BodyText(it, MaterialTheme.colorScheme.error) }
        }

        preview?.let { result ->
            // Derived once per preview, not on every recompose (progress
            // ticks and link typing recompose this whole screen).
            val previewRows = remember(result) { result.matched.take(30) }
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
                previewRows.forEach { (track, matched) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                track.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            if (matched != null) "✓" else stringResource(R.string.import_not_found),
                            color = if (matched != null) {
                                Color(0xFF1DB954)
                            } else {
                                MaterialTheme.colorScheme.error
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
        )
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
    val transition = rememberInfiniteTransition(label = "spotify_canvas")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
        label = "canvas_scale",
    )
    Row(
        Modifier.fillMaxWidth().height(96.dp).testTag("spotify_canvas"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        artworks.forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.weight(1f).height(96.dp)
                    .clip(RoundedCornerShape(16.dp)).scale(scale),
            )
        }
    }
}

@Composable
private fun LoginDialog(
    service: MusicService,
    onDismiss: () -> Unit,
    onSessionCaptured: () -> Unit,
    capture: () -> Boolean,
) {
    var loading by remember { mutableStateOf(true) }
    var currentHost by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(12.dp).testTag("login_webview"),
            shape = RoundedCornerShape(24.dp),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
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
                            modifier = Modifier.testTag("login_host"),
                        )
                    }
                    }
                    if (loading) CircularProgressIndicator(Modifier.size(22.dp))
                    OutlinedButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                }
                AndroidView(
                    factory = { ctx ->
                        createLoginWebView(
                            context = ctx,
                            service = service,
                            onPageFinished = { url ->
                                loading = false
                                currentHost = runCatching {
                                    url.toUri().host.orEmpty()
                                }.getOrDefault("")
                                android.util.Log.i(
                                    "EuristicLogin",
                                    "service=${service.name} host=$currentHost",
                                )
                                if (capture()) onSessionCaptured()
                            },
                            // Render process died: close instead of leaving
                            // a dead WebView in the dialog.
                            onRenderProcessGone = onDismiss,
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
        }
    }
}
