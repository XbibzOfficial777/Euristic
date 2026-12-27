package com.app.euristic.eq

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.log10
import kotlin.math.pow

data class EqBand(val index: Int, val centerFreqHz: Int, val levelMb: Int, val minMb: Int, val maxMb: Int)

data class AutoEqPreset(
    val name: String,
    val source: String,
    val preampDb: Double,
    val filters: List<AutoEqFilter>,
)

data class AutoEqFilter(val type: String, val fc: Double, val gainDb: Double, val q: Double)

/**
 * In-app equalizer on the player's audio session, AutoEq preset mapping,
 * bass boost / virtualizer / loudness, and the Android system EQ panel.
 * Every effect is optional: devices without an effect simply report it absent.
 */
@Suppress("DEPRECATION") // Virtualizer: deprecated by Android, no replacement API
class EqualizerManager {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var sessionId: Int = 0

    val isAvailable: Boolean get() = equalizer != null

    fun attach(sessionId: Int) {
        if (sessionId <= 0 || sessionId == this.sessionId && equalizer != null) return
        release()
        this.sessionId = sessionId
        equalizer = runCatching { Equalizer(0, sessionId) }.getOrNull()
        bassBoost = runCatching { BassBoost(0, sessionId) }.getOrNull()
        virtualizer = runCatching { Virtualizer(0, sessionId) }.getOrNull()
        loudness = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
    }

    fun setEnabled(enabled: Boolean) {
        val _ = runCatching { equalizer?.enabled = enabled }
        val _ = runCatching { bassBoost?.enabled = enabled && (bassBoost?.roundedStrength ?: 0) > 0 }
        val _ = runCatching { virtualizer?.enabled = enabled && (virtualizer?.roundedStrength ?: 0) > 0 }
    }

    fun bands(): List<EqBand> {
        val eq = equalizer ?: return emptyList()
        return runCatching {
            val range = eq.bandLevelRange
            (0 until eq.numberOfBands.toInt()).map { band ->
                EqBand(
                    index = band,
                    centerFreqHz = eq.getCenterFreq(band.toShort()) / 1000,
                    levelMb = eq.getBandLevel(band.toShort()).toInt(),
                    minMb = range[0].toInt(),
                    maxMb = range[1].toInt(),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun setBandLevel(band: Int, levelMb: Int) {
        val _ = runCatching { equalizer?.setBandLevel(band.toShort(), levelMb.toShort()) }
    }

    fun presetNames(): List<String> {
        val eq = equalizer ?: return emptyList()
        return runCatching {
            (0 until eq.numberOfPresets.toInt()).map { eq.getPresetName(it.toShort()) }
        }.getOrDefault(emptyList())
    }

    fun usePreset(index: Int) {
        val _ = runCatching { equalizer?.usePreset(index.toShort()) }
    }

    fun setBassBoost(strength: Int) {
        val _ = runCatching {
            bassBoost?.let {
                it.setStrength(strength.coerceIn(0, 1000).toShort())
                it.enabled = strength > 0
            }
        }
    }

    fun setVirtualizer(strength: Int) {
        val _ = runCatching {
            virtualizer?.let {
                it.setStrength(strength.coerceIn(0, 1000).toShort())
                it.enabled = strength > 0
            }
        }
    }

    fun setLoudness(gainMb: Int) {
        val _ = runCatching {
            loudness?.let {
                it.setTargetGain(gainMb.coerceIn(0, 1500))
                it.enabled = gainMb > 0
            }
        }
    }

    fun reset() {
        bands().forEach { setBandLevel(it.index, 0) }
        setBassBoost(0)
        setVirtualizer(0)
        setLoudness(0)
    }

    /** Map an AutoEq parametric preset onto this device's fixed bands. */
    fun applyAutoEq(preset: AutoEqPreset) {
        val eq = equalizer ?: return
        val range = runCatching { eq.bandLevelRange }.getOrNull() ?: return
        for (band in bands()) {
            val gainDb = AutoEqMapping.gainAtFrequency(preset, band.centerFreqHz.toDouble())
            val levelMb = (gainDb * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt())
            setBandLevel(band.index, levelMb)
        }
        val _ = runCatching { eq.enabled = true }
    }

    fun release() {
        val _ = runCatching { equalizer?.release() }
        val _ = runCatching { bassBoost?.release() }
        val _ = runCatching { virtualizer?.release() }
        val _ = runCatching { loudness?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudness = null
        sessionId = 0
    }

    companion object {
        /**
         * Open Android's built-in audio effect panel for [sessionId].
         * Returns false when the device has no panel, so the UI can explain
         * and keep the in-app equalizer.
         */
        fun openSystemPanel(context: Context, sessionId: Int): Boolean {
            if (sessionId <= 0) return false
            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            }
            // No panel on this device: report false so UI shows fallback
            // instead of silently doing nothing.
            if (context.packageManager.resolveActivity(intent, 0) == null) return false
            // Panel must open even from a non-Activity context / service.
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}

/** Approximate magnitude response of AutoEq biquad filters at a frequency. Pure, unit-tested. */
object AutoEqMapping {
    fun gainAtFrequency(preset: AutoEqPreset, freqHz: Double): Double {
        var total = preset.preampDb
        for (filter in preset.filters) {
            total += filterGain(filter, freqHz)
        }
        return total.coerceIn(-15.0, 15.0)
    }

    private fun filterGain(filter: AutoEqFilter, freqHz: Double): Double {
        if (filter.fc <= 0 || freqHz <= 0) return 0.0
        val ratio = freqHz / filter.fc
        val octaves = log10(ratio) / log10(2.0)
        return when (filter.type.uppercase()) {
            "LSC", "LS" -> filter.gainDb / (1.0 + ratio.pow(2.0))
            "HSC", "HS" -> filter.gainDb / (1.0 + (1.0 / ratio).pow(2.0))
            else -> {
                // Peaking filter: gaussian falloff in log-frequency, width from Q.
                val bandwidth = 1.0 / filter.q.coerceAtLeast(0.1)
                val x = octaves / bandwidth
                filter.gainDb * kotlin.math.exp(-x * x)
            }
        }
    }

    fun parsePresets(json: String): List<AutoEqPreset> {
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val presets = mutableListOf<AutoEqPreset>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val filtersArray = item.optJSONArray("filters") ?: JSONArray()
            val filters = (0 until filtersArray.length()).mapNotNull { j ->
                val f = filtersArray.optJSONObject(j) ?: return@mapNotNull null
                AutoEqFilter(
                    type = f.optString("type", "PK"),
                    fc = f.optDouble("fc"),
                    gainDb = f.optDouble("gain"),
                    q = f.optDouble("q", 1.0),
                )
            }
            presets += AutoEqPreset(
                name = item.optString("name"),
                source = item.optString("source"),
                preampDb = item.optDouble("preampDb"),
                filters = filters,
            )
        }
        return presets.filter { it.name.isNotBlank() }
    }

    fun loadBundled(context: Context): List<AutoEqPreset> = runCatching {
        val text = context.assets.open("autoeq_presets.json").bufferedReader().use { it.readText() }
        parsePresets(text)
    }.getOrDefault(emptyList())
}

/** Saved EQ state (settings eqBandsCsv + loudnessMb + bass/virtualizer). */
data class EqState(
    val enabled: Boolean = false,
    val preset: String = "Flat",
    val bandsMb: List<Int> = emptyList(),
    val bassBoost: Int = 0,
    val virtualizer: Int = 0,
    val loudnessMb: Int = 0,
) {
    fun bandsCsv(): String = bandsMb.joinToString(",")
    companion object {
        fun parseBands(csv: String): List<Int> =
            csv.split(",").mapNotNull { it.trim().toIntOrNull() }
    }
}

/**
 * Apply/restore helpers + per-output profiles. The output key is the routed
 * device type + name (speaker, a Bluetooth headset, USB DAC...), stored in a
 * small private prefs file so each output remembers its own curve while the
 * global settings fields remain the fallback / last-used state.
 */
object EqProfiles {
    private const val PREFS = "euristic_eq_profiles"

    fun outputKey(context: Context): String {
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        val device = runCatching {
            audio?.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                ?.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE
                }
        }.getOrNull()
        return if (device == null) {
            "speaker"
        } else {
            val name = device.productName?.toString()?.trim().orEmpty()
                .replace(Regex("[^A-Za-z0-9 ]"), "").trim().ifBlank { "output" }
            "${device.type}:$name"
        }
    }

    fun outputLabel(context: Context): String {
        val key = outputKey(context)
        return if (key == "speaker") "Speaker" else key.substringAfter(":")
    }

    fun save(context: Context, key: String, state: EqState) {
        val _ = runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putString(
                    key,
                    listOf(
                        state.enabled.toString(), state.preset, state.bandsCsv(),
                        state.bassBoost.toString(), state.virtualizer.toString(),
                        state.loudnessMb.toString(),
                    ).joinToString("|"),
                )
            }
        }
    }

    fun load(context: Context, key: String): EqState? = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, null) ?: return null
        val parts = raw.split("|")
        if (parts.size < 6) return null
        EqState(
            enabled = parts[0].toBoolean(),
            preset = parts[1],
            bandsMb = EqState.parseBands(parts[2]),
            bassBoost = parts[3].toIntOrNull() ?: 0,
            virtualizer = parts[4].toIntOrNull() ?: 0,
            loudnessMb = parts[5].toIntOrNull() ?: 0,
        )
    }.getOrNull()
}

/** Push a saved state onto the live effects; safe when no effect exists. */
fun EqualizerManager.applyState(state: EqState) {
    state.bandsMb.forEachIndexed { index, level -> setBandLevel(index, level) }
    setBassBoost(state.bassBoost)
    setVirtualizer(state.virtualizer)
    setLoudness(state.loudnessMb)
    setEnabled(state.enabled)
}

fun EqualizerManager.currentState(
    enabled: Boolean,
    preset: String,
    bassBoost: Int,
    virtualizer: Int,
    loudnessMb: Int,
): EqState = EqState(
    enabled = enabled,
    preset = preset,
    bandsMb = bands().map { it.levelMb },
    bassBoost = bassBoost,
    virtualizer = virtualizer,
    loudnessMb = loudnessMb,
)
