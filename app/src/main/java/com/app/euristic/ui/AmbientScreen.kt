package com.app.euristic.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.euristic.R
import com.app.euristic.data.formatDuration
import com.kyant.shapes.Capsule
import kotlinx.coroutines.delay
import kotlin.math.sin

/**
 * OLED ambient / lockscreen mode: pure-black background, minimal controls,
 * dimmed artwork glow, slow burn-in shift, reduce-motion aware.
 */
@Composable
fun AmbientScreen(vm: AppViewModel, onClose: () -> Unit) {
    val settings by vm.settings.collectAsState()
    val playerState by vm.playerState.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val song = playerState.current
    val artwork = rememberArtworkBitmap(song, settings.imageCacheLimitMb)
    val seed = remember(artwork) { ArtworkColors.seedFromBitmap(artwork) }
    var showControls by remember { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(showControls) {
        if (showControls) {
            delay(5000)
            showControls = false
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tick++
        }
    }
    // Gentle burn-in shift (disabled with reduce motion).
    val shiftX = if (settings.reduceMotion) 0.dp else ((tick % 5) - 2).dp
    val shiftY = if (settings.reduceMotion) 0.dp else (((tick / 5) % 5) - 2).dp

    val transition = rememberInfiniteTransition(label = "ambient_glow")
    val glow by transition.animateFloat(
        initialValue = 0.10f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(
            tween(if (settings.reduceMotion) 1 else 6000, easing = LinearEasing),
            RepeatMode.Reverse,
        ),
        label = "glow_alpha",
    )

    val activeIndex = remember(lyrics, playerState.positionMs) {
        val lines = lyrics?.lines.orEmpty()
        lines.indexOfLast { it.startMs <= playerState.positionMs }.coerceAtLeast(0)
    }
    val visibleLines = lyrics?.lines.orEmpty()
        .drop((activeIndex - 1).coerceAtLeast(0)).take(4)

    Box(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .clickable { showControls = !showControls }
            .testTag("ambient_screen"),
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(seed.copy(alpha = if (settings.reduceMotion) 0.12f else glow), Color.Black),
                ),
            ),
        )
        Column(
            Modifier.fillMaxSize()
                .offset(x = shiftX, y = shiftY)
                .padding(horizontal = 28.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (song != null) {
                Artwork(
                    song = song,
                    modifier = Modifier.size(180.dp)
                        .clip(Capsule())
                        .alpha(0.92f)
                        .testTag("ambient_artwork"),
                    corner = 90,
                )
                Text(
                    song.title,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 22.dp).testTag("ambient_title"),
                )
                Text(
                    song.artist,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 17.sp,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    stringResource(R.string.widget_nothing),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 20.sp,
                )
            }
            Column(
                Modifier.padding(top = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (visibleLines.isEmpty()) {
                    Text(
                        stringResource(R.string.lyrics_none),
                        color = Color.White.copy(alpha = 0.45f),
                    )
                }
                visibleLines.forEachIndexed { offset, line ->
                    val isActive = (activeIndex - 1).coerceAtLeast(0) + offset == activeIndex
                    val wobble = if (settings.reduceMotion) 1f else
                        1f + sin((tick + offset).toFloat()) * 0.01f
                    Text(
                        line.text,
                        color = Color.White.copy(alpha = if (isActive) 1f else 0.38f),
                        fontSize = (if (isActive) 24 else 19).sp,
                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.alpha(wobble.coerceIn(0.9f, 1f))
                            .testTag("ambient_lyric_$offset"),
                    )
                }
            }
            Text(
                formatDuration(playerState.positionMs) + " / " +
                    formatDuration(playerState.durationMs),
                color = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.padding(top = 26.dp),
            )
        }
        if (showControls) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopEnd).padding(14.dp)
                    .clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                    .testTag("ambient_close"),
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = Color.White,
                )
            }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { vm.player.previous() },
                    modifier = Modifier.testTag("ambient_previous"),
                ) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.previous),
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
                IconButton(
                    onClick = { vm.player.togglePlayPause() },
                    modifier = Modifier.size(72.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .testTag("ambient_play_pause"),
                ) {
                    Icon(
                        if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (playerState.isPlaying) R.string.pause else R.string.play,
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
                IconButton(
                    onClick = { vm.player.next() },
                    modifier = Modifier.testTag("ambient_next"),
                ) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.next),
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
            }
        }
    }
}
