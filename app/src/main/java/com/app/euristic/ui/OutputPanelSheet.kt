package com.app.euristic.ui

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.eq.EqProfiles
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputPanelSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val playerState by vm.playerState.collectAsState()
    val sleepEnd by vm.sleepTimerEnd.collectAsState()
    val audio = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember {
        audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    var volume by remember {
        mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat())
    }
    var devices by remember { mutableStateOf<List<AudioDeviceInfo>>(emptyList()) }
    var listenOpen by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))

    LaunchedEffect(Unit) {
        while (true) {
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
            devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    if (listenOpen) {
        ListenTogetherScreen(vm = vm, onBack = { listenOpen = false })
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("output_panel_sheet"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(R.string.menu_sound),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                EqProfiles.outputLabel(context),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("output_current"),
            )
            LabeledSlider(
                label = stringResource(R.string.share) + " · %",
                valueText = "${(volume / maxVolume * 100).roundToInt()}%",
                value = volume,
                valueRange = 0f..maxVolume.toFloat(),
                steps = (maxVolume - 1).coerceAtLeast(0),
                testTag = "output_volume",
                onValueChange = { value ->
                    volume = value
                    audio.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        value.roundToInt(),
                        0,
                    )
                },
            )
            SectionCard {
                devices.forEach { device ->
                    Row(
                        Modifier.fillMaxWidth()
                            .testTag("output_device_" + device.type),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            device.productName?.toString()?.takeIf { it.isNotBlank() }
                                ?: deviceTypeName(device.type),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            deviceTypeName(device.type),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                PrimaryAction(
                    text = stringResource(R.string.share_open_in),
                    testTag = "output_switcher",
                ) {
                    // Android output switcher (media output dialog on API 31+,
                    // sound settings as a safe fallback).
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
            }
            PrimaryAction(
                text = stringResource(R.string.settings_listen_together),
                testTag = "output_listen_together",
            ) { listenOpen = true }
            BodyText(stringResource(R.string.settings_listen_together_body))
            SectionCard {
                Text(
                    stringResource(R.string.sleep_timer),
                    style = MaterialTheme.typography.titleMedium,
                )
                val remaining = sleepEnd?.let { ((it - now) / 60000).coerceAtLeast(0) }
                if (remaining != null) {
                    Text(
                        stringResource(R.string.sleep_minutes, remaining.toInt()),
                        modifier = Modifier.testTag("sleep_remaining"),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 15, 30, 60).forEach { minutes ->
                        androidx.compose.material3.FilterChip(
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
                            modifier = Modifier.testTag("sleep_$minutes"),
                        )
                    }
                }
                if (playerState.current != null) {
                    Text(
                        playerState.current!!.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun deviceTypeName(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired"
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    else -> "Audio"
}
