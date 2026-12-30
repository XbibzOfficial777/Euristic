package com.app.euristic.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.Playlist
import com.app.euristic.data.Song
import com.app.euristic.data.playlistExportFileName
import com.app.euristic.data.playlistShareText
import com.app.euristic.data.playlistToM3u
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.lucideicons.Download
import compose.icons.lucideicons.Image
import compose.icons.lucideicons.ListMusic
import compose.icons.lucideicons.Play
import compose.icons.lucideicons.Plus
import compose.icons.lucideicons.Sparkles
import compose.icons.lucideicons.Trash2
import compose.icons.lucideicons.Upload
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Outline pin glyph (reference "Disematkan" row), Cupertino stroke style. */
private val PlaylistPinIcon: ImageVector = ImageVector.Builder(
    name = "playlist_pin",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        fill = SolidColor(Color.Transparent),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.9f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        // Pin head + collar + needle.
        moveTo(9f, 3.5f)
        lineTo(15f, 3.5f)
        lineTo(14.2f, 9.5f)
        lineTo(17f, 13f)
        lineTo(7f, 13f)
        lineTo(9.8f, 9.5f)
        close()
        moveTo(12f, 13f)
        lineTo(12f, 20.5f)
    }
}.build()

/**
 * Playlist context menu (reference video 2026-12-27, frame "berobat"):
 * a separate glass header pill (2x2 artwork collage, name + owner with
 * chevrons) floating above a right-aligned cheap-glass panel — Putar |
 * Acak, the three queue mini-actions, Putar lagu serupa, Masukkan ke
 * playlist, Unduh, "Ada di" with ✓ Pustaka / ✓ Disematkan, Bagikan,
 * Buat poster, Ekspor ke file. Same glass, rows and 140/160ms
 * fade+scale as the song context menu; every row performs its action.
 */
@Composable
fun PlaylistContextMenu(
    vm: AppViewModel,
    playlist: Playlist,
    onDismiss: () -> Unit,
    onOpenDetail: (Playlist) -> Unit,
    onPoster: (List<Song>) -> Unit,
    backdrop: com.kyant.backdrop.Backdrop? = null,
    reduceMotion: Boolean = false,
    // Favorit kamu ONLY: lifted preview card + blurred background +
    // Putar/Acak/Lepas dari Pustaka menu (user correction 2026-12-28).
    favoritesPreview: Boolean = false,
) {
    val context = LocalContext.current
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val downloads by vm.library.downloads.collectAsStateWithLifecycle()
    val pinnedIds by vm.library.pinnedPlaylistIds.collectAsStateWithLifecycle()
    // Live row from the library so pin/song edits reflect immediately;
    // the passed snapshot only seeds the first frame.
    val current = remember(playlists, playlist.id) {
        playlists.firstOrNull { it.id == playlist.id } ?: playlist
    }
    val songs = current.songs
    val pinned = current.id in pinnedIds
    val inLibrary = remember(playlists, current.id) { playlists.any { it.id == current.id } }
    val downloadedIds = remember(downloads) { downloads.mapTo(HashSet()) { it.id } }
    // Playlist batch download/remove (audit #14): eligible skips local
    // files, already-downloaded songs and duplicate rows; removable is
    // shown even when only part of the playlist is downloaded.
    val missingDownloads = remember(songs, downloadedIds) {
        com.app.euristic.data.PlaylistDownloadPolicy.eligible(songs, downloadedIds)
    }
    val downloadedInPlaylist = remember(songs, downloadedIds) {
        com.app.euristic.data.PlaylistDownloadPolicy.removable(songs, downloadedIds)
    }
    // Per-open state, NOT rememberSaveable (same dead-first-tap bug
    // as the song menu: an expanded picker restored open next time).
    var showPlaylists by remember(playlist.id) { mutableStateOf(false) }
    var showCreatePlaylist by remember(playlist.id) { mutableStateOf(false) }
    var newPlaylistName by remember(playlist.id) { mutableStateOf("") }
    var showRemoveFromLibrary by remember(playlist.id) { mutableStateOf(false) }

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
            delay(240)
            onDismiss()
        }
    }
    LaunchedEffect(Unit) { appeared = true }
    val panelScale = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (appeared && !closing) 1f else 0.90f,
        animationSpec = if (reduceMotion) {
            androidx.compose.animation.core.tween(0)
        } else {
            androidx.compose.animation.core.spring(0.88f, EuristicMotion.MENU_STIFFNESS)
        },
        label = "playlistContextScale",
    )
    val panelAlpha = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (appeared && !closing) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            if (reduceMotion) 0 else 200, easing = EuristicMotion.easing,
        ),
        label = "playlistContextAlpha",
    )

    // Ekspor ke file: SAF create-document, extended M3U (.m3u8, UTF-8).
    // Cancelling the picker leaves the menu open; success closes it.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri: Uri? ->
        if (uri != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(playlistToM3u(current).toByteArray(Charsets.UTF_8))
                } ?: error("no stream")
            }.isSuccess
            vm.showMessageRes(
                if (ok) R.string.menu_export_done else R.string.menu_export_failed,
            )
            onDismiss()
        }
    }

    fun requireSongs(action: () -> Unit) {
        if (songs.isEmpty()) {
            vm.showMessageRes(R.string.menu_playlist_empty)
            onDismiss()
        } else {
            action()
        }
    }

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
        strongScrim = favoritesPreview || dragAnchor != null,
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
                            dragAnchor == null ->
                                androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                            dragAnchor.y < screenHeightPx / 2f ->
                                androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                            else ->
                                androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                        }
                    }
                    .clickable(
                        interactionSource = remember {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        },
                        indication = null,
                    ) { }
                    .contextMenuDragSelect()
                    .testTag("playlist_context_menu"),
            ) {
                // Header pill: collage + name/owner, tap opens the detail.
                MenuHeaderPanel(
                    aboveAnchor = menuAboveAnchor(),
                    header = {
                Row(
                    Modifier.liquidStretch().fillMaxWidth()
                        .graphicsLayer {
                            // Lifted preview card above the menu panel.
                            val lift = if (favoritesPreview) 1.04f else 1f
                            scaleX = lift
                            scaleY = lift
                            shadowElevation = if (favoritesPreview) 24f else 0f
                        }
                        .cheapPanelGlass(backdrop)
                        .clip(RoundedRectangle(28.dp))
                        .contextDragTarget("playlist_context_header") { onOpenDetail(current) }
                        .glassTap { onOpenDetail(current) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("playlist_context_header"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlaylistCollage(current)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                current.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                CupertinoChevronRightIcon, contentDescription = null,
                                tint = Color(0xFFB9BDC2), modifier = Modifier.size(18.dp),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                playlistOwnerLabel(current),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB9BDC2),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                CupertinoChevronRightIcon, contentDescription = null,
                                tint = Color(0xFF8E9299), modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                    },
                    panel = {
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(max = 640.dp)
                        .cheapPanelGlass(backdrop)
                        .clip(RoundedRectangle(28.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                ) {
                    // Putar | Acak split row (reference top of panel).
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                        PlaylistPlayAction(
                            LucideIcons.Play, stringResource(R.string.play),
                            "playlist_context_play", Modifier.weight(1f),
                            enabled = songs.isNotEmpty(),
                        ) { requireSongs { vm.play(songs, 0); onDismiss() } }
                        Box(
                            Modifier.width(0.7.dp).height(30.dp)
                                .align(Alignment.CenterVertically)
                                .background(Color.White.copy(alpha = 0.10f)),
                        )
                        PlaylistPlayAction(
                            Icons.Rounded.Shuffle, stringResource(R.string.shuffle),
                            "playlist_context_shuffle", Modifier.weight(1f),
                            enabled = songs.isNotEmpty(),
                        ) { requireSongs { vm.play(songs.shuffled(), 0); onDismiss() } }
                    }
                    if (favoritesPreview) {
                        ContextDivider()
                        ContextRow(
                            PlaylistPinIcon,
                            stringResource(R.string.menu_unpin_library),
                            "playlist_context_unpin_library",
                        ) {
                            vm.library.togglePlaylistPin(current.id)
                            vm.showMessageRes(R.string.msg_playlist_unpinned)
                            onDismiss()
                        }
                    } else {
                    ContextDivider()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ContextMiniAction(
                            LucideIcons.Play, stringResource(R.string.menu_play_after),
                            "playlist_context_play_after", Modifier.weight(1f),
                            enabled = songs.isNotEmpty(),
                        ) { requireSongs { vm.playAfterCurrent(songs); onDismiss() } }
                        ContextMiniAction(
                            LucideIcons.ListMusic, stringResource(R.string.menu_insert_queue),
                            "playlist_context_insert_queue", Modifier.weight(1f),
                            enabled = songs.isNotEmpty(),
                        ) {
                            requireSongs {
                                songs.asReversed().forEach { vm.player.playNext(it) }
                                vm.showMessageRes(R.string.msg_play_next)
                                onDismiss()
                            }
                        }
                        ContextMiniAction(
                            LucideIcons.Plus, stringResource(R.string.menu_add_end),
                            "playlist_context_add_end", Modifier.weight(1f),
                            enabled = songs.isNotEmpty(),
                        ) { requireSongs { vm.addSongsToQueueEnd(songs); onDismiss() } }
                    }
                    ContextDivider()
                    ContextRow(
                        LucideIcons.Sparkles, stringResource(R.string.menu_similar),
                        "playlist_context_similar", enabled = songs.isNotEmpty(),
                    ) {
                        requireSongs {
                            vm.playSimilar(songs.first())
                            onDismiss()
                        }
                    }
                    ContextRow(
                        LucideIcons.ListMusic, stringResource(R.string.add_to_playlist),
                        "playlist_context_add_playlist", enabled = songs.isNotEmpty(),
                    ) { showPlaylists = !showPlaylists }
                    if (showPlaylists) {
                        // Plain column: the panel itself scrolls, and a
                        // nested LazyColumn would get infinite height.
                        // "Playlist baru" first: when this is the only
                        // playlist the picker expanded to nothing and
                        // the tap looked dead (same verdict as the
                        // song menu, HP 2026-12-31).
                        val targets = playlists.filter { it.id != current.id }
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.liquidStretch().fillMaxWidth()
                                    .clip(RoundedRectangle(14.dp))
                                    .contextDragTarget("playlist_context_target_new") {
                                        showCreatePlaylist = true
                                    }
                                    .glassTap { showCreatePlaylist = true }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("playlist_context_target_new"),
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            targets.forEach { target ->
                                Row(
                                    Modifier.liquidStretch().fillMaxWidth()
                                        .clip(RoundedRectangle(14.dp))
                                        .contextDragTarget("playlist_context_target_${target.id}") {
                                            vm.addSongsToPlaylist(target.id, songs)
                                            onDismiss()
                                        }
                                        .glassTap {
                                            vm.addSongsToPlaylist(target.id, songs)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .testTag("playlist_context_target_${target.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        target.name, Modifier.weight(1f), color = Color.White,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    val targetIds = target.songs.mapTo(HashSet()) { it.id }
                                    if (songs.isNotEmpty() &&
                                        songs.all { it.id in targetIds }
                                    ) {
                                        Icon(
                                            CupertinoCheckIcon,
                                            contentDescription = stringResource(R.string.confirm),
                                            tint = Color.White, modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (missingDownloads.isNotEmpty()) {
                        ContextRow(
                            LucideIcons.Download, stringResource(R.string.download),
                            "playlist_context_download",
                            subtitle = pluralStringResource(
                                R.plurals.menu_download_playlist_sub,
                                missingDownloads.size,
                                missingDownloads.size,
                            ),
                            enabled = songs.isNotEmpty(),
                        ) {
                            requireSongs {
                                vm.downloadPlaylist(songs)
                                onDismiss()
                            }
                        }
                    }
                    if (downloadedInPlaylist.isNotEmpty()) {
                        ContextRow(
                            LucideIcons.Trash2,
                            stringResource(R.string.menu_remove_playlist_downloads),
                            "playlist_context_remove_download",
                            subtitle = pluralStringResource(
                                R.plurals.menu_remove_playlist_downloads_sub,
                                downloadedInPlaylist.size,
                                downloadedInPlaylist.size,
                            ),
                            destructive = true,
                        ) {
                            vm.removePlaylistDownloads(songs)
                            onDismiss()
                        }
                    }
                    ContextDivider()
                    Text(
                        stringResource(R.string.menu_in_section),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8E9299),
                        modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 2.dp),
                    )
                    // Checked = this playlist is saved in Pustaka;
                    // tapping asks to remove it from Pustaka (delete
                    // with confirmation, never silently). Was a dead
                    // indicator row like the song menu's.
                    ContextCheckRow(
                        stringResource(R.string.menu_in_library), inLibrary,
                        "playlist_context_in_library",
                        trailingIcon = Icons.Rounded.LibraryMusic,
                    ) { showRemoveFromLibrary = true }
                    ContextCheckRow(
                        stringResource(R.string.menu_pinned), pinned,
                        "playlist_context_pinned",
                        trailingIcon = PlaylistPinIcon,
                    ) {
                        val nowPinned = vm.library.togglePlaylistPin(current.id)
                        vm.showMessageRes(
                            if (nowPinned) R.string.msg_playlist_pinned
                            else R.string.msg_playlist_unpinned,
                        )
                    }
                    ContextDivider()
                    ContextRow(
                        CupertinoShareIcon, stringResource(R.string.menu_share_song),
                        "playlist_context_share",
                    ) {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, current.name)
                            putExtra(Intent.EXTRA_TEXT, playlistShareText(current))
                        }
                        context.startActivity(
                            Intent.createChooser(intent, current.name),
                        )
                        onDismiss()
                    }
                    ContextRow(
                        LucideIcons.Image, stringResource(R.string.menu_poster),
                        "playlist_context_poster", enabled = songs.isNotEmpty(),
                    ) { requireSongs { onPoster(songs) } }
                    ContextRow(
                        LucideIcons.Upload, stringResource(R.string.menu_export_file),
                        "playlist_context_export", enabled = songs.isNotEmpty(),
                    ) {
                        requireSongs {
                            exportLauncher.launch(playlistExportFileName(current))
                        }
                    }
                    }
                }
                    },
                )
            }
    }
    if (showCreatePlaylist) {
        // "Playlist baru" from the picker: new playlist containing
        // this playlist's songs, same dialog as the song menu.
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            containerColor = Color(0xFF1C2023).copy(alpha = 0.88f),
            title = {
                Text(
                    stringResource(R.string.create_playlist),
                    color = Color.White,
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
                    modifier = Modifier.testTag("playlist_context_name_field"),
                )
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showCreatePlaylist = false },
                    modifier = Modifier.testTag("playlist_context_create_cancel"),
                ) {
                    Text(stringResource(R.string.cancel), color = Color.White)
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        val name = newPlaylistName.trim()
                        if (name.isNotBlank()) {
                            vm.library.createPlaylist(name, songs)
                            vm.showMessageRes(R.string.msg_added_playlist, name)
                            showCreatePlaylist = false
                            onDismiss()
                        }
                    },
                    enabled = newPlaylistName.isNotBlank(),
                    modifier = Modifier.testTag("playlist_context_create_confirm"),
                ) {
                    Text(stringResource(R.string.create), color = Color.White)
                }
            },
            modifier = Modifier.testTag("playlist_context_create_dialog"),
        )
    }
    if (showRemoveFromLibrary) {
        // Unchecking "Ada di ✓ Pustaka" removes the playlist from
        // Pustaka; destructive, so it confirms first.
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showRemoveFromLibrary = false },
            containerColor = Color(0xFF1C2023).copy(alpha = 0.88f),
            title = {
                Text(
                    stringResource(R.string.playlist_delete_title),
                    color = Color.White,
                )
            },
            text = {
                Text(
                    stringResource(R.string.playlist_delete_body, current.name),
                    color = Color(0xFFB9BDC2),
                )
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showRemoveFromLibrary = false },
                    modifier = Modifier.testTag("playlist_context_remove_cancel"),
                ) {
                    Text(stringResource(R.string.cancel), color = Color.White)
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showRemoveFromLibrary = false
                        vm.library.deletePlaylist(current.id)
                        vm.showMessageRes(
                            R.string.msg_removed_library_song, current.name,
                        )
                        onDismiss()
                    },
                    modifier = Modifier.testTag("playlist_context_remove_confirm"),
                ) {
                    Text(
                        stringResource(R.string.delete),
                        color = Color(0xFFFF453A),
                    )
                }
            },
            modifier = Modifier.testTag("playlist_context_remove_dialog"),
        )
    }
}

@Composable
private fun PlaylistPlayAction(
    icon: ImageVector,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier.liquidStretch(enabled = enabled)
            .clip(RoundedRectangle(16.dp))
            .contextDragTarget(testTag, enabled = enabled) { onClick() }
            .glassTap(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val color = Color.White.copy(alpha = if (enabled) 1f else 0.35f)
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = color, style = MaterialTheme.typography.titleMedium)
    }
}

/** 2x2 artwork collage (reference header); single/empty fallbacks. */
@Composable
private fun PlaylistCollage(playlist: Playlist) {
    val songs = playlist.songs
    when {
        songs.isEmpty() -> Box(
            Modifier.size(56.dp).clip(RoundedRectangle(14.dp))
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.LibraryMusic, contentDescription = null,
                tint = Color(0xFFB9BDC2), modifier = Modifier.size(26.dp),
            )
        }
        songs.size == 1 -> Artwork(songs.first(), Modifier.size(56.dp), corner = 14, requestPx = 192)
        else -> {
            val cells = (songs.take(4) + List(4) { songs.first() }).take(4)
            Column(Modifier.size(56.dp).clip(RoundedRectangle(14.dp))) {
                Row {
                    Artwork(cells[0], Modifier.size(28.dp), corner = 0, requestPx = 128)
                    Artwork(cells[1], Modifier.size(28.dp), corner = 0, requestPx = 128)
                }
                Row {
                    Artwork(cells[2], Modifier.size(28.dp), corner = 0, requestPx = 128)
                    Artwork(cells[3], Modifier.size(28.dp), corner = 0, requestPx = 128)
                }
            }
        }
    }
}

/** Owner line: origin service for imports, song count for local lists. */
@Composable
private fun playlistOwnerLabel(playlist: Playlist): String =
    when (playlist.origin.uppercase()) {
        "YOUTUBE_MUSIC", "YOUTUBE", "YTMUSIC" -> "YouTube Music"
        "SPOTIFY" -> "Spotify"
        "APPLE_MUSIC", "APPLE" -> "Apple Music"
        else -> pluralStringResource(
            R.plurals.songs_count_plurals, playlist.songs.size, playlist.songs.size,
        )
    }
