package com.app.euristic.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.Song
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.lucideicons.Play
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Artist long-press target: entry plus its saved songs, when known. */
data class ArtistMenuTarget(
    val entry: BrowseEntry,
    val localSongs: List<Song> = emptyList(),
)

/**
 * Artist context menu (user order 2026-12-29): long-press an artist in
 * Cari/Pustaka/Beranda, same glass + drag-highlight/release-execute/
 * outside-cancel pattern as song/playlist menus (ContextDrag.kt).
 * Every row is real: open artist page, play top songs, shuffle,
 * follow/unfollow, share.
 */
@Composable
fun ArtistContextMenu(
    vm: AppViewModel,
    target: ArtistMenuTarget,
    onDismiss: () -> Unit,
    onOpenArtist: (BrowseEntry) -> Unit,
    backdrop: com.kyant.backdrop.Backdrop? = null,
    reduceMotion: Boolean = false,
) {
    val context = LocalContext.current
    val entry = target.entry
    val followedArtists by vm.followedArtists.collectAsStateWithLifecycle()
    val following = entry.id.isNotBlank() &&
        followedArtists.any { it.browseId == entry.id }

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
        label = "artistContextScale",
    )
    val panelAlpha = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (appeared && !closing) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            if (reduceMotion) 0 else 200, easing = EuristicMotion.easing,
        ),
        label = "artistContextAlpha",
    )
    val dragAnchor = LocalContextDrag.current?.anchor
    val screenHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toFloat()
    }

    fun openArtist() {
        vm.resolveArtistEntry(entry) { resolved ->
            onDismiss()
            onOpenArtist(resolved)
        }
    }

    ContextMenuOverlay(
        onDismissRequest = { requestClose() },
        scrimAlpha = { panelAlpha.value },
    ) { placement ->
        Column(
            placement
                .width(332.dp)
                .graphicsLayer {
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
                .testTag("artist_context_menu"),
        ) {
            Row(
                Modifier.liquidStretch().fillMaxWidth()
                    .cheapPanelGlass(backdrop)
                    .clip(RoundedRectangle(28.dp))
                    .contextDragTarget("artist_context_header") { openArtist() }
                    .glassTap { openArtist() }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("artist_context_header"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(
                    Song(
                        id = entry.id, title = entry.title,
                        artist = entry.title, artworkUrl = entry.artworkUrl,
                    ),
                    Modifier.size(52.dp).clip(CircleShape),
                    corner = 26, requestPx = 192,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            entry.title,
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
                    Text(
                        stringResource(R.string.search_filter_artists),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB9BDC2),
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
            Column(
                Modifier.fillMaxWidth()
                    .cheapPanelGlass(backdrop)
                    .clip(RoundedRectangle(28.dp))
                    .padding(vertical = 10.dp),
            ) {
                ContextRow(
                    Icons.Rounded.LibraryMusic,
                    stringResource(R.string.artist_view),
                    "artist_context_open",
                ) { openArtist() }
                ContextDivider()
                ContextRow(
                    LucideIcons.Play,
                    stringResource(R.string.artist_menu_play_top),
                    "artist_context_play_top",
                ) {
                    vm.playArtistEntry(entry, shuffle = false, target.localSongs)
                    onDismiss()
                }
                ContextRow(
                    Icons.Rounded.Shuffle,
                    stringResource(R.string.shuffle),
                    "artist_context_shuffle",
                ) {
                    vm.playArtistEntry(entry, shuffle = true, target.localSongs)
                    onDismiss()
                }
                ContextDivider()
                ContextRow(
                    if (following) Icons.Rounded.PersonRemove
                    else Icons.Rounded.PersonAdd,
                    stringResource(
                        if (following) R.string.artist_unfollow
                        else R.string.artist_follow,
                    ),
                    "artist_context_follow",
                ) {
                    vm.toggleFollowArtistEntry(entry)
                    onDismiss()
                }
                ContextRow(
                    CupertinoShareIcon,
                    stringResource(R.string.menu_share_song),
                    "artist_context_share",
                ) {
                    vm.resolveArtistEntry(entry) { resolved ->
                        onDismiss()
                        val url =
                            "https://music.youtube.com/channel/${resolved.id}"
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, resolved.title)
                            putExtra(
                                Intent.EXTRA_TEXT,
                                "${resolved.title}\n$url",
                            )
                        }
                        context.startActivity(
                            Intent.createChooser(intent, resolved.title),
                        )
                    }
                }
            }
        }
    }
}
