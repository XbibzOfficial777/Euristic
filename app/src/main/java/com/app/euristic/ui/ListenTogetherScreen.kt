package com.app.euristic.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.formatDuration
import com.app.euristic.listen.BlendPlayResult
import com.app.euristic.listen.ListenErrorKind
import com.app.euristic.listen.ListenStatus
import com.app.euristic.listen.ListenTogetherClient
import com.app.euristic.listen.ListenTogetherProtocol
import com.app.euristic.listen.RoomExpiry
import com.app.euristic.listen.TasteProfile
import com.app.euristic.playback.ListenTogetherPayload
import com.app.euristic.qr.QrDecoder
import com.app.euristic.share.ListenPayload
import com.app.euristic.share.ShareRender
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Dengar Bersama + Titik Temu, online for real: create/join a room on
 * the euristic.xbibzsubdo.web.id backend, host-controlled sync over
 * WebSocket, opt-in taste sharing from real play history, and the
 * server blend with a working Play blend queue. The old manual
 * payload link/QR stays as an honest no-server fallback, and old QR
 * codes are still accepted when joining.
 */
@Composable
fun ListenTogetherScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
    initialCode: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = vm.listenTogether
    val status by client.status.collectAsStateWithLifecycle()
    val shareTaste by client.shareTaste.collectAsStateWithLifecycle()
    val driftMs by client.lastDriftMs.collectAsStateWithLifecycle()
    val notice by client.notice.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val playerKey by remember(vm) {
        vm.playerState.map { it.current to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)
    // Manual payload position at second granularity: enough for a QR
    // snapshot without recomposing on every position tick.
    val positionSec by remember(vm) {
        vm.playerState.map { it.positionMs / 1000 }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0L)

    val fallbackName = stringResource(R.string.listen_name_fallback)
    var name by remember { mutableStateOf(client.suggestedName()) }
    var joinText by remember { mutableStateOf(initialCode) }
    var message by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var playingBlend by remember { mutableStateOf(false) }
    var blendPlayedCount by remember { mutableStateOf<Int?>(null) }
    var blendLeftRoom by remember { mutableStateOf(false) }
    var manualRoomCode by remember { mutableStateOf(ListenPayload.newRoomCode()) }

    LaunchedEffect(initialCode) {
        if (initialCode.isNotBlank()) joinText = initialCode
    }

    val qrUnrecognized = stringResource(R.string.msg_qr_unrecognized)
    val copiedText = stringResource(R.string.listen_copied)
    val blendNoResults = stringResource(R.string.listen_blend_no_results)
    val blendLeftRoomText = stringResource(R.string.listen_blend_left_room)

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
            as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        message = copiedText
    }

    fun shareText(text: String, title: String) {
        val _ = runCatching {
            context.startActivity(
                Intent.createChooser(ShareRender.shareTextIntent(text), title),
            )
        }
    }

    fun applyManualPayload(payload: ListenPayload) {
        vm.player.applyListenTogether(
            ListenTogetherPayload(
                songId = payload.songId,
                positionMs = payload.positionMs,
                timestampMs = payload.sentAtMs,
                playing = payload.isPlaying,
                title = payload.title,
                artist = payload.artist,
            ),
        )
        message = payload.title + " · " + formatDuration(payload.positionMs)
    }

    /** Join input accepts room code/link first, legacy payload second. */
    fun submitJoin(text: String) {
        val code = ListenTogetherProtocol.parseInviteCode(text)
        if (code != null) {
            client.join(code, name.ifBlank { fallbackName })
            return
        }
        val payload = ListenPayload.decode(text)
        if (payload != null) {
            applyManualPayload(payload)
        } else {
            message = qrUnrecognized
        }
    }

    AnimatedDetailNav(
        targetState = scanning,
        depth = { if (it) 1 else 0 },
        forward = scanning,
        modifier = Modifier.fillMaxSize(),
        predictiveBackEnabled = scanning,
        onPredictiveBack = { scanning = false },
        label = "listenQrNav",
    ) { shownScanning ->
        if (shownScanning) {
            QrScannerScreen(
                onResult = { scanned ->
                    scanning = false
                    joinText = scanned
                    submitJoin(scanned)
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
                BodyText(stringResource(R.string.listen_online_body))
                notice?.let { kind ->
                    SectionCard {
                        BodyText(
                            stringResource(
                                when (kind) {
                                    ListenErrorKind.HOST_LEFT ->
                                        R.string.listen_error_host_left
                                    ListenErrorKind.NETWORK ->
                                        R.string.listen_error_network
                                    ListenErrorKind.ROOM_NOT_FOUND ->
                                        R.string.listen_error_not_found
                                    ListenErrorKind.ROOM_EXPIRED ->
                                        R.string.listen_error_expired
                                    ListenErrorKind.ROOM_FULL ->
                                        R.string.listen_error_full
                                    ListenErrorKind.INVALID_CODE ->
                                        R.string.listen_error_invalid
                                    ListenErrorKind.SERVER ->
                                        R.string.listen_error_server
                                },
                            ),
                            MaterialTheme.colorScheme.error,
                        )
                    }
                }

                // ------------------------------------------------ status
                SectionCard {
                    when (val current = status) {
                        ListenStatus.Disconnected -> {
                            BodyText(
                                stringResource(R.string.listen_status_disconnected),
                                MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        is ListenStatus.Connecting -> {
                            BodyText(
                                if (current.reconnectAttempt > 0) {
                                    stringResource(
                                        R.string.listen_status_reconnecting,
                                        current.reconnectAttempt,
                                    )
                                } else {
                                    stringResource(R.string.listen_status_connecting)
                                },
                                MaterialTheme.colorScheme.onSurface,
                            )
                            if (current.code.isNotBlank()) {
                                RoomCodeText(current.code)
                            }
                            SecondaryAction(
                                text = stringResource(R.string.listen_leave),
                                testTag = "listen_cancel_connect",
                            ) { client.leave() }
                        }
                        is ListenStatus.Error -> {
                            BodyText(
                                stringResource(
                                    when (current.kind) {
                                        ListenErrorKind.NETWORK ->
                                            R.string.listen_error_network
                                        ListenErrorKind.ROOM_NOT_FOUND ->
                                            R.string.listen_error_not_found
                                        ListenErrorKind.ROOM_EXPIRED ->
                                            R.string.listen_error_expired
                                        ListenErrorKind.ROOM_FULL ->
                                            R.string.listen_error_full
                                        ListenErrorKind.HOST_LEFT ->
                                            R.string.listen_error_host_left
                                        ListenErrorKind.INVALID_CODE ->
                                            R.string.listen_error_invalid
                                        ListenErrorKind.SERVER ->
                                            R.string.listen_error_server
                                    },
                                ),
                                MaterialTheme.colorScheme.error,
                            )
                            if (current.code.isNotBlank()) {
                                RoomCodeText(current.code)
                            }
                            if (current.kind == ListenErrorKind.ROOM_EXPIRED) {
                                PrimaryAction(
                                    text = stringResource(R.string.listen_create_new_code),
                                    testTag = "listen_create_new_code",
                                ) {
                                    client.createRoom(name.ifBlank { fallbackName })
                                }
                            } else if (current.canRetry) {
                                PrimaryAction(
                                    text = stringResource(R.string.listen_retry),
                                    testTag = "listen_retry",
                                ) { client.retry() }
                            }
                        }
                        is ListenStatus.Connected -> {
                            BodyText(
                                stringResource(
                                    if (current.isHost) {
                                        R.string.listen_status_connected_host
                                    } else {
                                        R.string.listen_status_connected_guest
                                    },
                                ),
                                MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                stringResource(R.string.listen_room_code_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            RoomCodeText(current.code)
                            if (current.expiresAtMs > 0L) {
                                RoomCountdown(current.expiresAtMs)
                            }
                            BodyText(
                                stringResource(
                                    if (current.isHost) {
                                        R.string.listen_host_note
                                    } else {
                                        R.string.listen_guest_note
                                    },
                                ),
                            )
                            if (!current.isHost) {
                                val hostState = current.hostState
                                if (hostState == null) {
                                    BodyText(
                                        stringResource(R.string.listen_sync_waiting),
                                    )
                                } else {
                                    BodyText(
                                        stringResource(
                                            R.string.listen_host_now,
                                            listOf(hostState.title, hostState.artist)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · "),
                                        ),
                                    )
                                    val drift = driftMs
                                    if (drift != null) {
                                        val seconds = String.format(
                                            LocalConfiguration.current.locales[0],
                                            "%.1f", abs(drift) / 1000f,
                                        )
                                        BodyText(
                                            if (ListenTogetherClient.isInSync(drift)) {
                                                stringResource(
                                                    R.string.listen_drift_in_sync,
                                                    seconds,
                                                )
                                            } else {
                                                stringResource(
                                                    R.string.listen_drift_off,
                                                    seconds,
                                                )
                                            },
                                            MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            val invite = ListenTogetherProtocol.inviteUrl(current.code)
                            val qr = remember(invite) {
                                QrDecoder.encodeQr(invite, sizePx = 512)
                            }
                            if (qr != null) {
                                Image(
                                    bitmap = qr.asImageBitmap(),
                                    contentDescription = current.code,
                                    modifier = Modifier.size(220.dp)
                                        .testTag("listen_qr"),
                                )
                            }
                            Text(
                                invite,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("listen_invite_link"),
                            )
                            PrimaryAction(
                                text = stringResource(R.string.share),
                                testTag = "listen_share",
                            ) { shareText(invite, current.code) }
                            SecondaryAction(
                                text = stringResource(R.string.listen_copy_link),
                                testTag = "listen_copy",
                            ) { copyToClipboard(current.code, invite) }
                            SecondaryAction(
                                text = stringResource(R.string.listen_leave),
                                testTag = "listen_leave",
                            ) { client.leave() }
                        }
                    }
                }

                // ------------------------------------------- participants
                val connected = status as? ListenStatus.Connected
                if (connected != null && connected.participants.isNotEmpty()) {
                    SectionCard {
                        Text(
                            stringResource(R.string.listen_participants),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        connected.participants.forEach { participant ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .testTag("listen_participant_${participant.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    participant.name.ifBlank { fallbackName },
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                if (participant.isHost) {
                                    Badge(stringResource(R.string.listen_host_badge))
                                }
                                if (participant.id == connected.participantId) {
                                    Badge(stringResource(R.string.listen_you_badge))
                                }
                            }
                        }
                    }
                }

                // -------------------------------------------- create/join
                if (status !is ListenStatus.Connected &&
                    status !is ListenStatus.Connecting
                ) {
                    SectionCard {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text(stringResource(R.string.listen_name_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                                .testTag("listen_name_input"),
                        )
                        PrimaryAction(
                            text = stringResource(R.string.listen_create_room),
                            testTag = "listen_create_room",
                        ) { client.createRoom(name.ifBlank { fallbackName }) }
                        OutlinedTextField(
                            value = joinText,
                            onValueChange = { joinText = it },
                            label = { Text(stringResource(R.string.listen_join_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                                .testTag("listen_join_input"),
                        )
                        PrimaryAction(
                            text = stringResource(R.string.listen_join_button),
                            testTag = "listen_join",
                            enabled = joinText.isNotBlank(),
                        ) { submitJoin(joinText) }
                        SecondaryAction(
                            text = stringResource(R.string.settings_qr),
                            testTag = "listen_scan",
                        ) { scanning = true }
                    }
                }

                // ------------------------------------------ taste + blend
                SectionCard {
                    Text(
                        stringResource(R.string.listen_blend_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    BodyText(stringResource(R.string.listen_blend_body))
                    val taste = remember(history) {
                        TasteProfile.fromHistory(history)
                    }
                    if (taste.isEmpty) {
                        BodyText(stringResource(R.string.listen_taste_empty))
                    } else {
                        BodyText(
                            stringResource(
                                R.string.listen_taste_preview,
                                taste.artists.take(5).joinToString(", ") { it.name },
                            ),
                        )
                    }
                    ToggleRow(
                        title = stringResource(R.string.listen_share_taste),
                        body = stringResource(R.string.listen_share_taste_body),
                        checked = shareTaste,
                        testTag = "listen_share_taste",
                    ) { client.setShareTaste(it) }

                    val blend = connected?.blend
                    if (blend == null || blend.isEmpty) {
                        BodyText(stringResource(R.string.listen_blend_empty))
                    } else {
                        if (blend.participantCount > 0) {
                            BodyText(
                                pluralStringResource(
                                    R.plurals.listen_blend_participants,
                                    blend.participantCount,
                                    blend.participantCount,
                                ),
                            )
                        }
                        blend.artists.forEach { artist ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .testTag("listen_blend_${artist.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    artist.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                if (artist.fromBoth) {
                                    Badge(
                                        stringResource(
                                            R.string.listen_blend_from_both,
                                        ),
                                    )
                                }
                                Text(
                                    blendScoreText(artist.score, blend.artists.firstOrNull()?.score ?: artist.score),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!connected.isHost) {
                            BodyText(stringResource(R.string.listen_blend_guest_note))
                        }
                        PrimaryAction(
                            text = stringResource(R.string.listen_blend_play),
                            testTag = "listen_blend_play",
                            enabled = !playingBlend,
                        ) {
                            playingBlend = true
                            scope.launch {
                                when (val result = client.playBlend()) {
                                    is BlendPlayResult.Played -> {
                                        blendPlayedCount = result.songCount
                                        blendLeftRoom = result.leftRoom
                                        message = ""
                                    }
                                    else -> message = blendNoResults
                                }
                                playingBlend = false
                            }
                        }
                    }
                }

                // --------------------------------------- manual fallback
                SectionCard {
                    Text(
                        stringResource(R.string.listen_manual_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    BodyText(stringResource(R.string.listen_manual_body))
                    val song = playerKey.first
                    if (song == null) {
                        BodyText(stringResource(R.string.widget_nothing))
                    } else {
                        Text(
                            song.title + " · " + song.artist,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        val manualPayload = ListenPayload(
                            roomCode = manualRoomCode,
                            songId = song.id,
                            title = song.title,
                            artist = song.artist,
                            positionMs = positionSec * 1000,
                            sentAtMs = System.currentTimeMillis(),
                            isPlaying = playerKey.second,
                        )
                        val qr = remember(song.id, manualRoomCode) {
                            QrDecoder.encodeQr(manualPayload.encode(), sizePx = 512)
                        }
                        if (qr != null) {
                            Image(
                                bitmap = qr.asImageBitmap(),
                                contentDescription = manualRoomCode,
                                modifier = Modifier.size(220.dp)
                                    .testTag("listen_manual_qr"),
                            )
                        }
                        PrimaryAction(
                            text = stringResource(R.string.share),
                            testTag = "listen_manual_share",
                        ) {
                            val fresh = manualPayload.copy(
                                positionMs = vm.playerState.value.positionMs,
                                sentAtMs = System.currentTimeMillis(),
                                isPlaying = vm.playerState.value.isPlaying,
                            )
                            shareText(fresh.encode(), manualRoomCode)
                        }
                        SecondaryAction(
                            text = stringResource(R.string.copy),
                            testTag = "listen_manual_copy",
                        ) {
                            val fresh = manualPayload.copy(
                                positionMs = vm.playerState.value.positionMs,
                                sentAtMs = System.currentTimeMillis(),
                                isPlaying = vm.playerState.value.isPlaying,
                            )
                            copyToClipboard(manualRoomCode, fresh.encode())
                        }
                        SecondaryAction(
                            text = stringResource(R.string.create),
                            testTag = "listen_new_room",
                        ) { manualRoomCode = ListenPayload.newRoomCode() }
                    }
                }

                blendPlayedCount?.let { count ->
                    BodyText(
                        pluralStringResource(
                            R.plurals.listen_blend_playing, count, count,
                        ),
                        MaterialTheme.colorScheme.primary,
                    )
                    if (blendLeftRoom) {
                        BodyText(blendLeftRoomText, MaterialTheme.colorScheme.primary)
                    }
                }
                if (message.isNotBlank()) {
                    BodyText(message, MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun RoomCodeText(code: String) {
    Text(
        code,
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.testTag("listen_room_code"),
    )
}

@Composable
private fun Badge(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .testTag("listen_badge_$text"),
        )
    }
}

/**
 * Server blend scores are weighted sums (shared artists score above
 * 1.0), so render each as a percentage of the top artist: honest and
 * comparable within the list.
 */
private fun blendScoreText(score: Double, topScore: Double): String {
    val percent = if (topScore > 0) score / topScore * 100 else 0.0
    return percent.roundToInt().coerceIn(0, 100).toString() + "%"
}

/**
 * Lightweight 1s countdown to the room's 10-minute hard expiry.
 * Isolated composable: only this text recomposes each second.
 */
@Composable
private fun RoomCountdown(expiresAtMs: Long) {
    var remainingMs by remember(expiresAtMs) {
        mutableStateOf(RoomExpiry.remainingMs(expiresAtMs, System.currentTimeMillis()))
    }
    // Per-second tick only while this screen is actually visible
    // (RESUMED); recomputed from the wall clock on return, so the
    // countdown stays in sync with the server deadline.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(true) }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState
                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        resumed = lifecycleOwner.lifecycle.currentState
            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(expiresAtMs, resumed) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            remainingMs = RoomExpiry.remainingMs(expiresAtMs, System.currentTimeMillis())
            if (remainingMs <= 0L) break
            delay(1000L)
        }
    }
    BodyText(
        stringResource(
            R.string.listen_room_expires_in,
            RoomExpiry.formatRemaining(remainingMs),
        ),
        MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
