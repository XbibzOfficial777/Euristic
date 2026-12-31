package com.app.euristic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.Song

/**
 * Queue bulk-action helpers for the UI child's QueueSheet. Contract:
 * - [QueueBulkActions.addToPlaylist] creates/saves selected songs
 * - [QueueBulkActions.posterSongs] feeds PosterEditorScreen(initialSongs)
 * - [QueueSwipeLike] wraps a row; swipe toggles favorite in LibraryStore so
 *   the heart state stays in sync everywhere.
 */
/** Drag math for the Up-next bar / queue sheet (1:1 finger tracking). */
internal fun queueDragProgress(current: Float, dragDeltaY: Float, travelPx: Float): Float =
    if (travelPx <= 0f) current else (current - dragDeltaY / travelPx).coerceIn(0f, 1f)

/** Release decision: fling wins, otherwise past 35% open stays open. */
internal fun queueDragSettlesOpen(progress: Float, velocityY: Float): Boolean = when {
    velocityY < -900f -> true
    velocityY > 900f -> false
    else -> progress > 0.35f
}

object QueueBulkActions {
    fun addToPlaylist(vm: AppViewModel, name: String, songs: List<Song>) {
        vm.library.createPlaylist(name, songs.distinctBy { it.id }, origin = "queue")
    }

    fun posterSongs(songs: List<Song>): List<Song> = songs.distinctBy { it.id }.take(12)

    fun shareText(songs: List<Song>): String =
        songs.joinToString("\n") { songLink(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSwipeLike(
    vm: AppViewModel,
    song: Song,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val liked = favorites.any { it.id == song.id }
    val state = rememberSwipeToDismissBoxState()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.settledValue) {
        if (state.settledValue != SwipeToDismissBoxValue.Settled) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            vm.library.toggleFavorite(song)
            state.snapTo(SwipeToDismissBoxValue.Settled) // swipe only toggles like
        }
    }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = false,
        modifier = modifier.testTag("queue_swipe_like_" + song.id.hashCode()),
        backgroundContent = {
            Box(
                Modifier.fillMaxSize()
                    .background(Color(0xFFFF2D55).copy(alpha = 0.18f))
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                // Icon = action the swipe performs (outline = unlike).
                Icon(
                    if (liked) Icons.Rounded.FavoriteBorder else Icons.Rounded.Favorite,
                    contentDescription = stringResource(
                        if (liked) R.string.unfavorite else R.string.favorite,
                    ),
                    tint = Color(0xFFFF2D55),
                )
            }
        },
    ) {
        content()
    }
}
