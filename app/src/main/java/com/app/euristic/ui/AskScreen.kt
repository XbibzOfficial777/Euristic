package com.app.euristic.ui

import android.media.AudioManager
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.ask.AskEngine
import com.app.euristic.ask.AskIntent
import com.app.euristic.ask.AskIntentModel
import com.app.euristic.data.ListeningStats
import com.app.euristic.data.OnDemandAssets
import com.app.euristic.data.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

private data class AskMessage(val fromUser: Boolean, val text: String)

/**
 * Tanya Euristic: on-device intent assistant with real actions (play,
 * control, like, download, navigate, stats). Rule-based fallback always
 * works; the tiny intent model is downloaded on demand (size + progress +
 * cancel below, deletable here and in cache management), then inference
 * runs offline on a background dispatcher. Replies are honest: a failed
 * search/download/volume change says so instead of claiming success.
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
    val context = LocalContext.current
    // Projection + lifecycle: whole-state collectAsState recomposed
    // this screen every 500ms position tick, even backgrounded.
    val state by remember(vm) {
        vm.playerState.map { it.current to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)
    val history by vm.library.history.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var model by remember { mutableStateOf<AskIntentModel?>(null) }
    var modelDownloaded by remember { mutableStateOf(false) }
    var modelProgress by remember { mutableStateOf<Triple<Long, Long, Long>?>(null) }
    var modelJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { OnDemandAssets.loadAskModel(context) }
        model = loaded
        modelDownloaded = loaded != null ||
            withContext(Dispatchers.IO) {
                OnDemandAssets.isDownloaded(context, OnDemandAssets.askIntentModel)
            }
    }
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

    fun adjustSystemVolume(raise: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio == null) {
            reply(unknown)
            return
        }
        audio.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            0,
        )
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val percent = audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        reply(resources.getString(R.string.ask_volume, percent))
    }

    fun handle(raw: String) {
        val text = raw.trim()
        if (text.isBlank()) return
        messages.add(AskMessage(fromUser = true, text = text))
        input = ""
        scope.launch {
            // Inference (rule + model) never runs on the UI thread.
            val result = withContext(Dispatchers.Default) {
                AskEngine.parse(text, model)
            }
            val current = state.first
            when (result.intent) {
            AskIntent.PLAY_QUERY -> {
                reply(resources.getString(R.string.ask_done_search, result.query))
                val songs = runCatching { vm.innerTube.search(result.query) }
                    .getOrDefault(emptyList())
                if (songs.isEmpty()) {
                    reply(resources.getString(R.string.ask_not_found, result.query))
                } else {
                    vm.play(songs, 0)
                }
            }
            AskIntent.PAUSE -> {
                if (current == null) reply(noSong) else {
                    if (state.second) vm.player.togglePlayPause()
                    reply(resources.getString(R.string.ask_done_pause))
                }
            }
            AskIntent.RESUME -> {
                if (current == null) reply(noSong) else {
                    if (!state.second) vm.player.togglePlayPause()
                    reply(resources.getString(R.string.ask_done_resume))
                }
            }
            AskIntent.NEXT -> {
                if (current == null) reply(noSong) else {
                    vm.player.next()
                    reply(resources.getString(R.string.ask_done_next))
                }
            }
            AskIntent.PREVIOUS -> {
                if (current == null) reply(noSong) else {
                    vm.player.previous()
                    reply(resources.getString(R.string.ask_done_previous))
                }
            }
            AskIntent.LIKE_CURRENT -> {
                if (current == null) reply(noSong) else {
                    val wasFavorite = favorites.any { it.id == current.id }
                    vm.library.toggleFavorite(current)
                    reply(
                        resources.getString(
                            if (wasFavorite) {
                                R.string.ask_done_unlike
                            } else {
                                R.string.ask_done_like
                            },
                        ),
                    )
                }
            }
            AskIntent.DOWNLOAD_CURRENT -> {
                if (current == null) reply(noSong) else {
                    reply(resources.getString(R.string.ask_done_download))
                    // Through the view model so the Wi-Fi-only/data-saver
                    // gate and the separate download tier apply here too.
                    vm.download(current)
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
            AskIntent.VOLUME_UP -> adjustSystemVolume(raise = true)
            AskIntent.VOLUME_DOWN -> adjustSystemVolume(raise = false)
            AskIntent.SHUFFLE -> {
                vm.player.toggleShuffle()
                reply(resources.getString(R.string.ask_done_shuffle))
            }
            AskIntent.REPEAT -> {
                vm.player.cycleRepeat()
                reply(resources.getString(R.string.ask_done_repeat))
            }
            AskIntent.GREETING -> reply(greetingReply)
            AskIntent.HELP -> reply(help)
            AskIntent.ABOUT -> reply(about)
            AskIntent.UNKNOWN -> reply(unknown)
            }
        }
    }

    fun downloadModel() {
        if (modelJob?.isActive == true) return
        modelProgress = Triple(0L, OnDemandAssets.askIntentModel.sizeBytes, 0L)
        modelJob = scope.launch {
            val result = try {
                OnDemandAssets.download(
                    context = context,
                    asset = OnDemandAssets.askIntentModel,
                    wifiOnly = settings.cacheWifiOnly,
                    dataSaver = settings.dataSaver,
                    onBytes = { downloaded, total, speed ->
                        modelProgress = Triple(downloaded, total, speed)
                    },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                modelProgress = null // cancelled: .part already removed
                throw e
            }
            modelProgress = null
            if (result.isSuccess) {
                model = withContext(Dispatchers.IO) {
                    OnDemandAssets.loadAskModel(context)
                }
                modelDownloaded = model != null
                if (model == null) reply(resources.getString(R.string.ask_model_failed))
            } else {
                reply(resources.getString(R.string.ask_model_failed))
            }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 150.dp)
            .testTag("ask_screen"),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.liquidStretch().size(44.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .glassTap { onBack() }.testTag("ask_back"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CupertinoBackIcon,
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
                    Modifier.liquidStretch().clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .glassTap { handle(label) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                        .testTag("ask_chip_$labelRes"),
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // On-demand intent model: size, progress, cancel, delete.
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("ask_model_card"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.ask_model_title),
                style = MaterialTheme.typography.titleSmall,
            )
            val progress = modelProgress
            when {
                progress != null -> {
                    val (downloaded, total, speed) = progress
                    val percent = if (total > 0) (downloaded * 100 / total).toInt() else 0
                    Text(
                        stringResource(
                            R.string.ask_model_downloading,
                            percent,
                            formatBytes(downloaded),
                            formatBytes(total),
                            formatBytes(speed),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("ask_model_progress"),
                    )
                    LinearProgressIndicator(
                        progress = {
                            if (total > 0) downloaded.toFloat() / total else 0f
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.ask_model_cancel),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.liquidStretch().glassTap { modelJob?.cancel() }
                            .padding(vertical = 4.dp)
                            .testTag("ask_model_cancel"),
                    )
                }
                modelDownloaded -> {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(
                                R.string.ask_model_ready,
                                formatBytes(OnDemandAssets.askIntentModel.sizeBytes),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("ask_model_ready"),
                        )
                        Text(
                            stringResource(R.string.ask_model_delete),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.liquidStretch().glassTap {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        OnDemandAssets.delete(
                                            context,
                                            OnDemandAssets.askIntentModel,
                                        )
                                    }
                                    model = null
                                    modelDownloaded = false
                                }
                            }.padding(vertical = 4.dp).testTag("ask_model_delete"),
                        )
                    }
                }
                else -> {
                    Text(
                        stringResource(
                            R.string.ask_model_body,
                            formatBytes(OnDemandAssets.askIntentModel.sizeBytes),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(R.string.ask_model_download),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.liquidStretch().glassTap { downloadModel() }
                            .padding(vertical = 4.dp)
                            .testTag("ask_model_download"),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(
                messages,
                key = { index, message -> "ask-$index-${message.fromUser}" },
                contentType = { _, message ->
                    if (message.fromUser) "ask_user" else "ask_assistant"
                },
            ) { _, message ->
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
                Modifier.liquidStretch().size(48.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface)
                    .glassTap { handle(input) }.testTag("ask_send"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CupertinoSendIcon,
                    contentDescription = stringResource(R.string.ask_title),
                    tint = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
