package com.app.euristic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.ask.AskEngine
import com.app.euristic.ask.AskIntent
import com.app.euristic.data.ListeningStats
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

private data class AskMessage(val fromUser: Boolean, val text: String)

/**
 * Tanya Euristic: on-device intent assistant with real actions (play,
 * control, like, download, navigate, stats). No network model, no chat
 * filler — every recognized intent does something in the app.
 */
@Composable
fun AskScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenLyrics: () -> Unit = {},
    onNavigate: (SettingsEntry) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val state by vm.playerState.collectAsState()
    val history by vm.library.history.collectAsState()
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<AskMessage>() }
    var input by remember { mutableStateOf("") }
    val greeting = stringResource(R.string.ask_greeting)
    val noSong = stringResource(R.string.ask_no_song)
    val help = stringResource(R.string.ask_help)
    val about = stringResource(R.string.ask_about)
    val greetingReply = stringResource(R.string.ask_greeting_reply)
    val unknown = stringResource(R.string.ask_unknown)

    fun reply(text: String) {
        messages.add(AskMessage(fromUser = false, text = text))
    }

    fun handle(raw: String) {
        val text = raw.trim()
        if (text.isBlank()) return
        messages.add(AskMessage(fromUser = true, text = text))
        input = ""
        val result = AskEngine.parse(text)
        val current = state.current
        when (result.intent) {
            AskIntent.PLAY_QUERY -> {
                reply(resources.getString(R.string.ask_done_search, result.query))
                scope.launch {
                    val songs = runCatching { vm.innerTube.search(result.query) }
                        .getOrDefault(emptyList())
                    if (songs.isNotEmpty()) vm.play(songs, 0)
                }
            }
            AskIntent.PAUSE -> {
                if (state.isPlaying) vm.player.togglePlayPause()
                reply(resources.getString(R.string.ask_done_pause))
            }
            AskIntent.RESUME -> {
                if (!state.isPlaying) vm.player.togglePlayPause()
                reply(resources.getString(R.string.ask_done_resume))
            }
            AskIntent.NEXT -> {
                vm.player.next()
                reply(resources.getString(R.string.ask_done_next))
            }
            AskIntent.PREVIOUS -> {
                vm.player.previous()
                reply(resources.getString(R.string.ask_done_previous))
            }
            AskIntent.LIKE_CURRENT -> {
                if (current == null) reply(noSong) else {
                    vm.library.toggleFavorite(current)
                    reply(resources.getString(R.string.ask_done_like))
                }
            }
            AskIntent.DOWNLOAD_CURRENT -> {
                if (current == null) reply(noSong) else {
                    vm.download(current)
                    reply(resources.getString(R.string.ask_done_download))
                }
            }
            AskIntent.OPEN_LYRICS -> onOpenLyrics()
            AskIntent.OPEN_SETTINGS -> onOpenSettings()
            AskIntent.OPEN_EQUALIZER -> onNavigate(SettingsEntry.EQUALIZER)
            AskIntent.OPEN_CACHE -> onNavigate(SettingsEntry.CACHE)
            AskIntent.OPEN_LIBRARY -> onOpenLibrary()
            AskIntent.STATS -> {
                val minutes = (ListeningStats.today(
                    history, ZoneId.systemDefault(), LocalDate.now(),
                ).estimatedMs / 60_000L).toInt()
                reply(resources.getQuantityString(R.plurals.ask_stats, minutes, minutes))
            }
            AskIntent.NOW_PLAYING -> {
                if (current == null) reply(noSong) else {
                    reply(
                        resources.getString(
                            R.string.ask_now_playing,
                            "${current.title} — ${current.artist}",
                        ),
                    )
                }
            }
            AskIntent.VOLUME_UP -> vm.player.setVolumeLevel((state.volume + 0.15f).coerceAtMost(1f))
            AskIntent.VOLUME_DOWN -> vm.player.setVolumeLevel((state.volume - 0.15f).coerceAtLeast(0f))
            AskIntent.SHUFFLE -> vm.player.toggleShuffle()
            AskIntent.REPEAT -> vm.player.cycleRepeat()
            AskIntent.GREETING -> reply(greetingReply)
            AskIntent.HELP -> reply(help)
            AskIntent.ABOUT -> reply(about)
            AskIntent.UNKNOWN -> reply(unknown)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 150.dp)
            .testTag("ask_screen"),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { onBack() }.testTag("ask_back"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                stringResource(R.string.ask_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(greeting, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                R.string.ask_chip_what, R.string.ask_chip_like, R.string.ask_chip_stats,
            ).forEach { labelRes ->
                val label = stringResource(labelRes)
                Box(
                    Modifier.clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { handle(label) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                        .testTag("ask_chip_$labelRes"),
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages) { message ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (message.fromUser) {
                        Arrangement.End
                    } else {
                        Arrangement.Start
                    },
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(20.dp))
                            .background(
                                if (message.fromUser) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            message.text,
                            color = if (message.fromUser) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f).testTag("ask_input"),
                placeholder = { Text(stringResource(R.string.ask_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(percent = 50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
            )
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface)
                    .clickable { handle(input) }.testTag("ask_send"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(R.string.ask_title),
                    tint = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
