package com.app.euristic.ui

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val SheetGlass = Color(0xFF14181B).copy(alpha = 0.82f)
private val CardGlass = Color.White.copy(alpha = 0.08f)
private val CardEdge = Color.White.copy(alpha = 0.10f)

/**
 * Output panel (reference 2026-12-27 17:14): dark glass sheet, a big volume
 * tile on the left whose white fill rises from the bottom with the system
 * level (drag/tap sets STREAM_MUSIC), phone-speaker / change-device and
 * listen-together cards on the right, and a wide sleep-timer card below
 * (fade-out lives in the playback service sleep timer).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputPanelSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Sleep-timer end only: whole-PlayerState collection recomposed the
    // sheet on every 500 ms position tick.
    val sleepEnd by remember(vm) {
        vm.playerState.map { it.sleepTimerEndMs }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val audio = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember {
        audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    var volume by remember {
        mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat())
    }
    var draggingVolume by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<AudioDeviceInfo>>(emptyList()) }
    var listenOpen by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    // External volume/device changes while the sheet is open. Guards keep
    // this 1 Hz poll from recomposing the whole sheet: a fresh device list
    // and a new `now` every second invalidated everything even when
    // nothing changed (and `now` only matters with a sleep timer set).
    val sleepActive = sleepEnd != null
    LaunchedEffect(sleepActive) {
        while (true) {
            if (!draggingVolume) {
                val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                if (current != volume) volume = current
            }
            val fresh = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            if (fresh.map { it.id to it.type } != devices.map { it.id to it.type }) {
                devices = fresh
            }
            if (sleepActive) now = System.currentTimeMillis()
            delay(1000)
        }
    }


    // Prefer a connected external output for the card title; otherwise the
    // phone speaker, exactly like the reference card.
    val external = devices.firstOrNull {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            it.type == 26 || // TYPE_BLE_HEADSET (API 31 constant, minSdk 26)
            it.type == 27 || // TYPE_BLE_SPEAKER (API 31 constant)
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Opaque container + deep scrim (was alpha 0.97 over the
        // default light scrim): page text stayed readable through
        // and above the sheet -- double-exposure.
        containerColor = SheetGlass,
        contentColor = Color.White,
        scrimColor = Color.Black.copy(alpha = 0.62f),
        shape = GlassSheetShape,
        modifier = Modifier.testTag("output_panel_sheet"),
    ) {
        GlassWindowEffect(dimAmount = 0f)
        Column(
            Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(218.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VolumeTile(
                    fraction = (volume / maxVolume).coerceIn(0f, 1f),
                    modifier = Modifier.weight(0.92f).fillMaxHeight(),
                    onFraction = { fraction, dragging ->
                        draggingVolume = dragging
                        volume = fraction * maxVolume
                        audio.setStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            (fraction * maxVolume).roundToInt().coerceIn(0, maxVolume),
                            0,
                        )
                    },
                )
                Column(
                    Modifier.weight(1.25f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutputCard(
                        icon = when {
                            external == null -> Icons.Rounded.Smartphone
                            external.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                                external.type == 26 || // TYPE_BLE_HEADSET (API 31)
                                external.type == 27 -> // TYPE_BLE_SPEAKER (API 31)
                                Icons.Rounded.Bluetooth
                            else -> Icons.Rounded.Headphones
                        },
                        title = external?.productName?.toString()?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.output_phone_speaker),
                        subtitle = stringResource(R.string.output_change_device),
                        testTag = "output_switcher",
                        titleTestTag = "output_current",
                        modifier = Modifier.weight(1f),
                    ) {
                        // Android output switcher (media output dialog on
                        // API 31+, sound settings as a safe fallback).
                        val panel = Intent("android.settings.MEDIA_OUTPUT_SETTINGS")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        val opened = runCatching { context.startActivity(panel); true }
                            .getOrDefault(false)
                        if (!opened) {
                            val _ = runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_SOUND_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    }
                    OutputCard(
                        icon = Icons.Rounded.Groups,
                        title = stringResource(R.string.settings_listen_together),
                        subtitle = stringResource(R.string.output_invite_friends),
                        testTag = "output_listen_together",
                        modifier = Modifier.weight(1f),
                    ) { listenOpen = true }
                }
            }

            // Wide sleep-timer card: title + state (Mati / remaining), chips.
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(CardGlass)
                    .border(1.dp, CardEdge, RoundedCornerShape(26.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.sleep_timer),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        val remaining = sleepEnd?.let {
                            ((it - now) / 60000).coerceAtLeast(0).toInt()
                        }
                        Text(
                            if (remaining == null) {
                                stringResource(R.string.sleep_off)
                            } else {
                                stringResource(R.string.sleep_minutes, remaining)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.62f),
                            modifier = Modifier.testTag("sleep_remaining"),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0, 15, 30, 60).forEach { minutes ->
                        FilterChip(
                            selected = (minutes == 0 && sleepEnd == null),
                            onClick = { vm.setSleepTimer(minutes) },
                            label = {
                                Text(
                                    if (minutes == 0) {
                                        stringResource(R.string.sleep_off)
                                    } else {
                                        stringResource(R.string.sleep_minutes, minutes)
                                    },
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color.White,
                                selectedLabelColor = Color.Black,
                                containerColor = Color.White.copy(alpha = 0.10f),
                                labelColor = Color.White,
                            ),
                            modifier = Modifier.liquidStretch().testTag("sleep_$minutes"),
                        )
                    }
                }
            }
        }
    }
    // Listen Together slides over the panel; panel stays alive underneath.
    AnimatedDetailDialog(
        visible = listenOpen,
        onCloseRequest = { listenOpen = false },
    ) { close ->
        ListenTogetherScreen(vm = vm, onBack = close)
    }
}

/** Big left tile: white fill from the bottom = system volume level. */
@Composable
private fun VolumeTile(
    fraction: Float,
    modifier: Modifier = Modifier,
    onFraction: (Float, Boolean) -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val fill by animateFloatAsState(
        targetValue = fraction,
        animationSpec = if (reduceMotion) tween(0) else spring(0.9f, 420f),
        label = "outputVolumeFill",
    )
    val percent = (fraction * 100).roundToInt()
    val volumeLabel = stringResource(R.string.output_volume) + " $percent%"
    var lastStep by remember { mutableIntStateOf(percent) }
    val currentFraction by rememberUpdatedState(fraction)
    val currentOnFraction by rememberUpdatedState(onFraction)
    Box(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .background(CardGlass)
            .border(1.dp, CardEdge, RoundedCornerShape(28.dp))
            .semantics { contentDescription = volumeLabel }
            .testTag("output_volume")
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown()
                        fun apply(y: Float) {
                            val f = (1f - y / size.height.toFloat()).coerceIn(0f, 1f)
                            val step = (f * 100).roundToInt()
                            if (step != lastStep) {
                                lastStep = step
                                haptics.performHapticFeedback(
                                    HapticFeedbackType.SegmentTick,
                                )
                            }
                            currentOnFraction(f, true)
                        }
                        apply(down.position.y)
                        drag(down.id) { change ->
                            apply(change.position.y)
                            change.consume()
                        }
                        currentOnFraction(currentFraction, false)
                    }
                }
            },
    ) {
        Box(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(fill.coerceIn(0f, 1f))
                .background(Color.White),
        )
        Text(
            "$percent%",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (fill > 0.88f) Color.Black else Color.White,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp),
        )
        Icon(
            if (fraction <= 0.01f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = null,
            tint = if (fill > 0.16f) Color.Black else Color.White,
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = 18.dp).size(34.dp),
        )
    }
}

@Composable
private fun OutputCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    modifier: Modifier = Modifier,
    titleTestTag: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier.liquidStretch().fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(CardGlass)
            .border(1.dp, CardEdge, RoundedCornerShape(26.dp))
            .glassTap { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (titleTestTag != null) Modifier.testTag(titleTestTag) else Modifier,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.62f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            CupertinoChevronRightIcon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.55f),
        )
    }
}
