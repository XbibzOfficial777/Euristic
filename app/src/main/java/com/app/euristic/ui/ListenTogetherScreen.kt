package com.app.euristic.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.data.formatDuration
import com.app.euristic.qr.QrDecoder
import com.app.euristic.share.ListenPayload
import com.app.euristic.share.ShareRender
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Listen Together without a server: a room code + shareable payload
 * (song, position, timestamp) that the other device applies manually or on
 * a periodic re-share. This is honest manual sync, not realtime streaming.
 */
@Composable
fun ListenTogetherScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    // Song + play state only: position is read fresh when a payload is
    // built, so the screen need not recompose on every position tick.
    val playerKey by remember(vm) {
        vm.playerState.map { it.current to it.isPlaying }.distinctUntilChanged()
    }.collectAsState(initial = null to false)
    val scope = rememberCoroutineScope()
    var roomCode by remember { mutableStateOf(ListenPayload.newRoomCode()) }
    var joinText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var autoSync by remember { mutableStateOf(false) }

    fun currentPayload(): ListenPayload? {
        val song = playerKey.first ?: return null
        return ListenPayload(
            roomCode = roomCode,
            songId = song.id,
            title = song.title,
            artist = song.artist,
            positionMs = vm.playerState.value.positionMs,
            sentAtMs = System.currentTimeMillis(),
            isPlaying = playerKey.second,
        )
    }

    fun applyPayload(payload: ListenPayload) {
        roomCode = payload.roomCode.ifBlank { roomCode }
        scope.launch {
            val song = Song(
                id = payload.songId,
                title = payload.title.ifBlank { payload.songId },
                artist = payload.artist,
                album = "",
                durationMs = 0L,
                artworkUrl = "",
                source = SongSource.YOUTUBE,
            )
            vm.playSong(song)
            delay(1200)
            vm.player.seekTo(payload.compensatedPositionMs(System.currentTimeMillis()))
            status = payload.title + " · " + formatDuration(payload.positionMs)
        }
    }

    // Periodic re-share while auto-sync is on: refresh the payload text so a
    // friend re-opening the link lands near the current position.
    var liveLink by remember { mutableStateOf("") }
    LaunchedEffect(autoSync, playerKey.first?.id) {
        while (autoSync) {
            liveLink = currentPayload()?.encode().orEmpty()
            delay(10_000)
        }
    }

    val qrUnrecognized = stringResource(R.string.msg_qr_unrecognized)
    val linkUnrecognized = stringResource(R.string.msg_link_unrecognized)
    // QR scanner push/pop animated; camera leaves composition on exit.
    val predictiveBack = predictiveBackModifier(enabled = scanning) {
        scanning = false
    }
    AnimatedDetailNav(
        targetState = scanning,
        depth = { if (it) 1 else 0 },
        forward = scanning,
        modifier = Modifier.fillMaxSize().then(predictiveBack),
        label = "listenQrNav",
    ) { shownScanning ->
    if (shownScanning) {
        QrScannerScreen(
            onResult = { scanned ->
                scanning = false
                joinText = scanned
                ListenPayload.decode(scanned)?.let { applyPayload(it) }
                    ?: run { status = qrUnrecognized }
            },
            onBack = { scanning = false },
            bottomPadding = bottomPadding,
        )
    } else {

    FeatureScaffold(
        title = stringResource(R.string.settings_listen_together),
        testTag = "listen_together_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        BodyText(stringResource(R.string.settings_listen_together_body))
        SectionCard {
            Text(
                roomCode,
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.testTag("listen_room_code"),
            )
            val payload = currentPayload()
            if (payload == null) {
                BodyText(stringResource(R.string.widget_nothing))
            } else {
                Text(
                    payload.title + " · " + payload.artist + " · " +
                        formatDuration(payload.positionMs),
                    style = MaterialTheme.typography.bodyLarge,
                )
                val qr = remember(payload.songId, roomCode) {
                    QrDecoder.encodeQr(payload.encode(), sizePx = 512)
                }
                if (qr != null) {
                    Image(
                        bitmap = qr.asImageBitmap(),
                        contentDescription = roomCode,
                        modifier = Modifier.size(220.dp).testTag("listen_qr"),
                    )
                }
                Text(
                    if (autoSync && liveLink.isNotBlank()) liveLink else payload.encode(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("listen_link"),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryAction(
                    text = stringResource(R.string.share),
                    testTag = "listen_share",
                    enabled = payload != null,
                ) {
                    val link = currentPayload()?.encode().orEmpty()
                    val _ = runCatching {
                        context.startActivity(
                            android.content.Intent.createChooser(
                                ShareRender.shareTextIntent(link),
                                roomCode,
                            ),
                        )
                    }
                }
                SecondaryAction(
                    text = roomCode,
                    testTag = "listen_copy",
                    enabled = payload != null,
                ) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                        as ClipboardManager
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText(
                            roomCode,
                            currentPayload()?.encode().orEmpty(),
                        ),
                    )
                }
            }
            ToggleRow(
                title = stringResource(R.string.settings_listen_together) + " · 10s",
                body = stringResource(R.string.settings_listen_together_body),
                checked = autoSync,
                testTag = "listen_auto_sync",
            ) { autoSync = it }
            SecondaryAction(
                text = stringResource(R.string.create),
                testTag = "listen_new_room",
            ) { roomCode = ListenPayload.newRoomCode() }
        }

        SectionCard {
            OutlinedTextField(
                value = joinText,
                onValueChange = { joinText = it },
                label = { Text(stringResource(R.string.import_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("listen_join_input"),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryAction(
                    text = stringResource(R.string.play),
                    testTag = "listen_join",
                    enabled = joinText.isNotBlank(),
                ) {
                    val payload = ListenPayload.decode(joinText)
                    if (payload != null) {
                        applyPayload(payload)
                    } else {
                        status = linkUnrecognized
                    }
                }
                SecondaryAction(
                    text = stringResource(R.string.settings_qr),
                    testTag = "listen_scan",
                ) { scanning = true }
            }
            if (status.isNotBlank()) {
                BodyText(status, MaterialTheme.colorScheme.primary)
            }
        }
    }
    }
    }
}

