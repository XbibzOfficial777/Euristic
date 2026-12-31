package com.app.euristic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.eq.AutoEqMapping
import com.app.euristic.eq.AutoEqPreset
import com.app.euristic.eq.EqProfiles
import com.app.euristic.eq.EqState
import com.app.euristic.eq.EqualizerManager
import com.app.euristic.eq.applyState
import com.app.euristic.eq.currentState
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
fun EqualizerScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Narrow projection: whole-PlayerState collection recomposed this
    // screen on every 500 ms position tick.
    val playerKey by remember(vm) {
        vm.playerState.map { it.isPlaying to it.current?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false to null)
    var sessionId by remember { mutableIntStateOf(0) }
    var bandsVersion by remember { mutableIntStateOf(0) }
    var autoEq by remember { mutableStateOf<List<AutoEqPreset>>(emptyList()) }
    var autoEqQuery by remember { mutableStateOf("") }
    var systemPanelMissing by remember { mutableStateOf(false) }
    var bass by remember(settings.bassBoost) { mutableFloatStateOf(settings.bassBoost.toFloat()) }
    var virtualizer by remember(settings.virtualizer) { mutableFloatStateOf(settings.virtualizer.toFloat()) }
    var loudness by remember(settings.loudnessMb) { mutableFloatStateOf(settings.loudnessMb.toFloat()) }
    val outputKey = remember(playerKey.second) { EqProfiles.outputKey(context) }
    val outputLabel = remember(outputKey) { EqProfiles.outputLabel(context) }

    fun persist(preset: String = settings.eqPreset) {
        val state = vm.equalizer.currentState(
            enabled = settings.eqEnabled,
            preset = preset,
            bassBoost = bass.roundToInt(),
            virtualizer = virtualizer.roundToInt(),
            loudnessMb = loudness.roundToInt(),
        )
        EqProfiles.save(context, outputKey, state)
        vm.updateSettings {
            it.copy(
                eqPreset = preset,
                eqBandsCsv = state.bandsCsv(),
                bassBoost = state.bassBoost,
                virtualizer = state.virtualizer,
                loudnessMb = state.loudnessMb,
            )
        }
    }

    // Attach to the live player session; retry while playback starts so the
    // screen works when opened before/without playback and never crashes on
    // emulators or outputs without audio effects.
    LaunchedEffect(playerKey.first, playerKey.second) {
        repeat(12) {
            val id = vm.player.audioSessionId()
            if (id > 0) {
                if (id != sessionId) {
                    sessionId = id
                    vm.equalizer.attach(id)
                    val saved = EqProfiles.load(context, outputKey) ?: EqState(
                        enabled = settings.eqEnabled,
                        preset = settings.eqPreset,
                        bandsMb = EqState.parseBands(settings.eqBandsCsv),
                        bassBoost = settings.bassBoost,
                        virtualizer = settings.virtualizer,
                        loudnessMb = settings.loudnessMb,
                    )
                    vm.equalizer.applyState(saved)
                    bass = saved.bassBoost.toFloat()
                    virtualizer = saved.virtualizer.toFloat()
                    loudness = saved.loudnessMb.toFloat()
                    bandsVersion++
                }
                return@LaunchedEffect
            }
            delay(500)
        }
    }
    LaunchedEffect(Unit) {
        autoEq = withContext(Dispatchers.IO) { AutoEqMapping.loadBundled(context) }
    }

    val bands = remember(bandsVersion, sessionId) { vm.equalizer.bands() }
    val devicePresets = remember(bandsVersion, sessionId) { vm.equalizer.presetNames() }
    val filteredAutoEq = remember(autoEq, autoEqQuery) {
        if (autoEqQuery.isBlank()) autoEq.take(12)
        else autoEq.filter { it.name.contains(autoEqQuery, ignoreCase = true) }.take(24)
    }

    FeatureScaffold(
        title = stringResource(R.string.eq_title),
        testTag = "eq_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        SectionCard {
            ToggleRow(
                title = stringResource(R.string.eq_enable),
                body = outputLabel,
                checked = settings.eqEnabled,
                testTag = "eq_enable",
            ) { checked ->
                vm.equalizer.setEnabled(checked)
                vm.updateSettings { it.copy(eqEnabled = checked) }
            }
            if (sessionId <= 0 || bands.isEmpty()) {
                BodyText(stringResource(R.string.eq_unavailable))
            }
            GlassPill(settings.eqPreset, Modifier.testTag("eq_preset"))
        }

        PrimaryAction(
            text = stringResource(R.string.eq_system_button),
            testTag = "eq_system_button",
        ) {
            val id = vm.player.audioSessionId().takeIf { it > 0 } ?: sessionId
            systemPanelMissing = !EqualizerManager.openSystemPanel(context, id)
        }
        if (systemPanelMissing) {
            BodyText(stringResource(R.string.eq_system_missing))
        }

        if (bands.isNotEmpty()) {
            SectionCard {
                bands.forEach { band ->
                    var level by remember(band.index, bandsVersion) {
                        mutableFloatStateOf(band.levelMb.toFloat())
                    }
                    LabeledSlider(
                        label = formatFreq(band.centerFreqHz),
                        valueText = "%+.1f dB".format(level / 100f),
                        value = level,
                        valueRange = band.minMb.toFloat()..band.maxMb.toFloat(),
                        testTag = "eq_band_${band.index}",
                        neutral = true,
                        onValueChange = {
                            level = it
                            vm.equalizer.setBandLevel(band.index, it.roundToInt())
                        },
                        onValueChangeFinished = { persist(preset = "Custom") },
                    )
                }
            }
        }

        if (devicePresets.isNotEmpty()) {
            SectionCard {
                Text(stringResource(R.string.eq_preset), style = MaterialTheme.typography.titleMedium)
                ChoiceChips(
                    options = devicePresets.mapIndexed { index, name -> index.toString() to name },
                    selected = devicePresets.indexOf(settings.eqPreset).toString(),
                    testTagPrefix = "eq_device_preset",
                ) { value ->
                    val index = value.toIntOrNull() ?: return@ChoiceChips
                    vm.equalizer.usePreset(index)
                    bandsVersion++
                    persist(preset = devicePresets.getOrElse(index) { "Flat" })
                }
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.eq_autoeq) + " · AutoEq · ${autoEq.size}",
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = autoEqQuery,
                onValueChange = { autoEqQuery = it },
                label = { Text(stringResource(R.string.tab_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("eq_autoeq_search"),
            )
            filteredAutoEq.forEach { preset ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(preset.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        preset.source,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SecondaryAction(
                    text = preset.name,
                    testTag = "eq_autoeq_" + preset.name.replace(Regex("[^A-Za-z0-9]"), "_"),
                ) {
                    vm.equalizer.applyAutoEq(preset)
                    vm.updateSettings { it.copy(eqEnabled = true) }
                    bandsVersion++
                    persist(preset = preset.name)
                }
            }
        }

        SectionCard {
            LabeledSlider(
                label = stringResource(R.string.eq_bass),
                valueText = bass.roundToInt().toString(),
                value = bass,
                valueRange = 0f..1000f,
                testTag = "eq_bass",
                neutral = true,
                onValueChange = { bass = it; vm.equalizer.setBassBoost(it.roundToInt()) },
                onValueChangeFinished = { persist() },
            )
            LabeledSlider(
                label = stringResource(R.string.eq_virtualizer),
                valueText = virtualizer.roundToInt().toString(),
                value = virtualizer,
                valueRange = 0f..1000f,
                testTag = "eq_virtualizer",
                neutral = true,
                onValueChange = { virtualizer = it; vm.equalizer.setVirtualizer(it.roundToInt()) },
                onValueChangeFinished = { persist() },
            )
            LabeledSlider(
                label = stringResource(R.string.eq_loudness),
                valueText = "%+.1f dB".format(loudness / 100f),
                value = loudness,
                valueRange = 0f..1500f,
                testTag = "eq_loudness",
                neutral = true,
                onValueChange = { loudness = it; vm.equalizer.setLoudness(it.roundToInt()) },
                onValueChangeFinished = { persist() },
            )
            SecondaryAction(
                text = stringResource(R.string.eq_reset),
                testTag = "eq_reset",
            ) {
                vm.equalizer.reset()
                bass = 0f
                virtualizer = 0f
                loudness = 0f
                bandsVersion++
                persist(preset = "Flat")
            }
        }

    }
}

private fun formatFreq(hz: Int): String =
    if (hz >= 1000) "%.1f kHz".format(hz / 1000f) else "$hz Hz"
