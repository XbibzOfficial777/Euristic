package com.app.euristic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.euristic.R
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private data class AmbientPlayerState(
    val current: com.app.euristic.data.Song? = null,
    val isPlaying: Boolean = false,
    val positionSec: Long = 0L,
    val durationMs: Long = 0L,
)

/**
 * Ambient mode per reference: big clock + date over an artwork-tinted
 * gradient, glass card with artwork/title/current lyric/progress/controls,
 * white circular pause, glass close/output buttons in the top corners.
 */
@Composable
fun AmbientScreen(vm: AppViewModel, onClose: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Projection bucketed to whole seconds (lyric line + progress bar
    // are second-resolution here): whole-state collectAsState
    // recomposed this full-screen UI every 500ms tick and kept
    // collecting while the app was backgrounded.
    val playerState by remember(vm) {
        vm.playerState.map { player ->
            AmbientPlayerState(
                current = player.current,
                isPlaying = player.isPlaying,
                positionSec = player.positionMs / 1000L,
                durationMs = player.durationMs,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = AmbientPlayerState())
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val song = playerState.current
    val artwork = rememberArtworkBitmap(song, settings.imageCacheLimitMb)
    val seed = remember(artwork) { ArtworkColors.seedFromBitmap(artwork) }
    var tick by remember { mutableIntStateOf(0) }
    val locale = LocalConfiguration.current.locales[0]

    LaunchedEffect(Unit) {
        // Clock/date are minute-resolution: wake once per minute
        // boundary instead of recomposing this full-screen UI every
        // 10s while it sits idle on a desk.
        while (true) {
            val nowMs = System.currentTimeMillis()
            delay(60_000L - (nowMs % 60_000L) + 250L)
            tick++
        }
    }
    val now = remember(tick) { LocalDateTime.now() }
    val clock = remember(now, locale) {
        now.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    }
    val date = remember(now, locale) {
        now.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
    }
    val currentLyric = remember(lyrics, playerState.positionSec) {
        lyrics?.lineAt(playerState.positionSec * 1000L)?.text.orEmpty()
    }
    val progress = if (playerState.durationMs > 0) {
        playerState.positionSec * 1000f / playerState.durationMs
    } else {
        0f
    }

    Box(
        Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        seed.copy(alpha = 0.85f),
                        seed.copy(alpha = 0.45f),
                        Color.Black,
                    ),
                ),
            )
            .testTag("ambient_screen"),
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier.liquidStretch().align(Alignment.TopStart).padding(16.dp)
                .size(48.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
                .testTag("ambient_close"),
        ) {
            Icon(CupertinoCloseIcon, contentDescription = stringResource(R.string.close),
                tint = Color.White)
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                clock,
                color = Color.White,
                fontSize = 76.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("ambient_clock"),
            )
            Text(
                date,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 17.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            if (song != null) {
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedRectangle(32.dp))
                        .background(Color.Black.copy(alpha = 0.38f))
                        .padding(20.dp)
                        .testTag("ambient_card"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Artwork(
                        song = song,
                        modifier = Modifier.size(150.dp).testTag("ambient_artwork"),
                        corner = 24, requestPx = 448,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        song.title,
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("ambient_title"),
                    )
                    Text(
                        song.artist,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (currentLyric.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            currentLyric,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 16.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("ambient_lyric_0"),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Box(
                        Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.25f)),
                    ) {
                        Box(
                            Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                                .background(Color.White),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { vm.player.previous() },
                            modifier = Modifier.liquidStretch().testTag("ambient_previous"),
                        ) {
                            Icon(Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.previous),
                                tint = Color.White, modifier = Modifier.size(38.dp))
                        }
                        IconButton(
                            onClick = { vm.player.togglePlayPause() },
                            modifier = Modifier.liquidStretch().size(68.dp).clip(CircleShape)
                                .background(Color.White)
                                .testTag("ambient_play_pause"),
                        ) {
                            Icon(
                                if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(
                                    if (playerState.isPlaying) R.string.pause else R.string.play,
                                ),
                                tint = Color.Black, modifier = Modifier.size(38.dp),
                            )
                        }
                        IconButton(
                            onClick = { vm.player.next() },
                            modifier = Modifier.liquidStretch().testTag("ambient_next"),
                        ) {
                            Icon(Icons.Rounded.SkipNext,
                                contentDescription = stringResource(R.string.next),
                                tint = Color.White, modifier = Modifier.size(38.dp))
                        }
                    }
                }
            } else {
                Text(
                    stringResource(R.string.widget_nothing),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 20.sp,
                )
            }
        }
    }
}
