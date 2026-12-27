package com.app.euristic.util

import com.app.euristic.data.DataSaverMode
import com.app.euristic.data.EuristicSettings
import com.app.euristic.data.NetworkQuality
import com.app.euristic.data.QualityPreset
import com.app.euristic.data.StreamQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pengaturan Pemutaran quality choices (referensi 2026-12-28). */
class QualityPolicyTest {

    private fun settings(
        preset: QualityPreset,
        wifi: NetworkQuality = NetworkQuality.TINGGI,
        cellular: NetworkQuality = NetworkQuality.TINGGI,
        saver: DataSaverMode = DataSaverMode.OFF,
    ) = EuristicSettings(
        qualityPreset = preset,
        wifiQuality = wifi,
        cellularQuality = cellular,
        dataSaver = saver,
    )

    @Test
    fun `otomatis picks high on wifi, medium on cellular, saver on metered`() {
        val auto = settings(QualityPreset.OTOMATIS)
        assertEquals(
            256_000,
            DataSaverPolicy.qualityRequest(auto, metered = false, onWifi = true).targetBps,
        )
        assertEquals(
            160_000,
            DataSaverPolicy.qualityRequest(auto, metered = false, onWifi = false).targetBps,
        )
        // Metered is respected on either transport: 70k target, 96k cap.
        for (onWifi in listOf(true, false)) {
            val metered = DataSaverPolicy.qualityRequest(auto, metered = true, onWifi = onWifi)
            assertEquals(70_000, metered.targetBps)
            assertEquals(DataSaverPolicy.SAVER_CAP_BPS, metered.capBps)
        }
        // Unmetered automatic is uncapped.
        assertEquals(
            0,
            DataSaverPolicy.qualityRequest(auto, metered = false, onWifi = true).capBps,
        )
    }

    @Test
    fun `presets map to wifi and cellular targets`() {
        fun target(preset: QualityPreset, onWifi: Boolean) =
            DataSaverPolicy.qualityRequest(
                settings(preset), metered = false, onWifi = onWifi,
            ).targetBps
        assertEquals(70_000, target(QualityPreset.HEMAT, onWifi = true))
        assertEquals(50_000, target(QualityPreset.HEMAT, onWifi = false))
        assertEquals(160_000, target(QualityPreset.SEIMBANG, onWifi = true))
        assertEquals(70_000, target(QualityPreset.SEIMBANG, onWifi = false))
        assertEquals(160_000, target(QualityPreset.JERNIH, onWifi = true))
        assertEquals(160_000, target(QualityPreset.JERNIH, onWifi = false))
        assertEquals(320_000, target(QualityPreset.HI_FI, onWifi = true))
        assertEquals(256_000, target(QualityPreset.HI_FI, onWifi = false))
    }

    @Test
    fun `kustom uses per-network choices including otomatis per network`() {
        val custom = settings(
            QualityPreset.KUSTOM,
            wifi = NetworkQuality.HI_FI_320,
            cellular = NetworkQuality.HEMAT_DATA,
        )
        assertEquals(
            320_000,
            DataSaverPolicy.qualityRequest(custom, metered = false, onWifi = true).targetBps,
        )
        assertEquals(
            50_000,
            DataSaverPolicy.qualityRequest(custom, metered = true, onWifi = false).targetBps,
        )
        val customAuto = settings(
            QualityPreset.KUSTOM,
            wifi = NetworkQuality.OTOMATIS,
            cellular = NetworkQuality.OTOMATIS,
        )
        assertEquals(
            256_000,
            DataSaverPolicy.qualityRequest(customAuto, metered = false, onWifi = true)
                .targetBps,
        )
        val meteredCellular = DataSaverPolicy.qualityRequest(
            customAuto, metered = true, onWifi = false,
        )
        assertEquals(70_000, meteredCellular.targetBps)
        assertEquals(DataSaverPolicy.SAVER_CAP_BPS, meteredCellular.capBps)
    }

    @Test
    fun `data saver caps explicit choices but never raises them`() {
        val hifiSaver = settings(QualityPreset.HI_FI, saver = DataSaverMode.ON)
        val capped = DataSaverPolicy.qualityRequest(hifiSaver, metered = false, onWifi = true)
        assertEquals(DataSaverPolicy.SAVER_CAP_BPS, capped.targetBps)
        assertEquals(DataSaverPolicy.SAVER_CAP_BPS, capped.capBps)
        val hematSaver = settings(QualityPreset.HEMAT, saver = DataSaverMode.ON)
        assertEquals(
            50_000,
            DataSaverPolicy.qualityRequest(hematSaver, metered = true, onWifi = false)
                .targetBps,
        )
    }

    @Test
    fun `choice resolves to nearest real YTM format`() {
        // Typical YTM audio ladder for an account (opus/aac mix).
        val ladder = listOf(48_000, 64_000, 96_000, 128_000, 160_000, 256_000)
        fun pickedKbps(targetBps: Int, capBps: Int = 0) =
            ladder[StreamQuality.pickIndex(ladder, targetBps, capBps)] / 1000
        assertEquals(48, pickedKbps(50_000)) // Hemat data ~50k
        assertEquals(64, pickedKbps(70_000)) // Sedang ~70k
        assertEquals(160, pickedKbps(160_000)) // Tinggi
        assertEquals(256, pickedKbps(256_000)) // Hi-Fi 256
        assertEquals(256, pickedKbps(320_000)) // Hi-Fi 320: nearest available
        assertEquals(96, pickedKbps(256_000, capBps = 96_000)) // metered cap
    }

    @Test
    fun `badge label is the real codec and bitrate, never fake lossless`() {
        assertEquals(
            "OPUS · 160 kbps · 48 kHz",
            StreamQuality.label("audio/webm; codecs=\"opus\"", 160_000, 48_000),
        )
        assertEquals(
            "AAC · 256 kbps · 44.1 kHz",
            StreamQuality.label("audio/mp4; codecs=\"mp4a.40.2\"", 256_000, 44_100),
        )
        // YTM AAC/Opus must never be labelled lossless, at any bitrate.
        for (mime in listOf("audio/webm; codecs=\"opus\"", "audio/mp4; codecs=\"mp4a.40.2\"")) {
            assertFalse(StreamQuality.code(mime, 320_000) == "quality_lossless")
            assertFalse(StreamQuality.label(mime, 320_000).contains("FLAC"))
        }
        // Lossless only when the source really is FLAC (local file).
        assertEquals("quality_lossless", StreamQuality.code("audio/flac", 900_000))
        assertTrue(StreamQuality.localLabel("flac", 900_000, 44_100).startsWith("FLAC"))
    }

    @Test
    fun `loudness factor follows target and source data`() {
        // Original: untouched.
        assertEquals(1f, StreamQuality.loudnessFactor(null, 3.0), 0.001f)
        // Track at reference loudness (0 dB offset ~ -14 LUFS) to -16: -2 dB.
        assertEquals(
            Math.pow(10.0, -2.0 / 20.0).toFloat(),
            StreamQuality.loudnessFactor(-16, 0.0),
            0.001f,
        )
        // Quieter targets attenuate more; loud tracks come down harder.
        assertTrue(
            StreamQuality.loudnessFactor(-23, 0.0) <
                StreamQuality.loudnessFactor(-16, 0.0),
        )
        assertTrue(
            StreamQuality.loudnessFactor(-16, 6.0) <
                StreamQuality.loudnessFactor(-16, -6.0),
        )
        // No source data: never a fake boost, only target attenuation.
        assertEquals(1f, StreamQuality.loudnessFactor(-16, null), 0.001f)
        assertTrue(StreamQuality.loudnessFactor(-23, null) < 1f)
        // Clamped: extreme values cannot blast or mute.
        assertTrue(StreamQuality.loudnessFactor(-16, -100.0) <= 2f)
        assertTrue(StreamQuality.loudnessFactor(-23, 100.0) >= 0.1f)
    }
}
