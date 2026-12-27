package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioQualityPrefTest {

    @Test
    fun `tiers carry real target kbps and mb per hour`() {
        assertEquals(64, AudioQualityPref.HEMAT.targetKbps)
        assertEquals(128, AudioQualityPref.SEIMBANG.targetKbps)
        assertEquals(160, AudioQualityPref.JERNIH.targetKbps)
        assertEquals(256, AudioQualityPref.HI_FI.targetKbps)
        assertEquals(28.8, AudioQualityPref.HEMAT.mbPerHour, 0.001)
        assertEquals(57.6, AudioQualityPref.SEIMBANG.mbPerHour, 0.001)
        assertEquals(72.0, AudioQualityPref.JERNIH.mbPerHour, 0.001)
        assertEquals(115.2, AudioQualityPref.HI_FI.mbPerHour, 0.001)
    }

    @Test
    fun `legacy stored values migrate to nearest tier`() {
        assertEquals(AudioQualityPref.HEMAT, AudioQualityPref.fromStored("LOW"))
        assertEquals(AudioQualityPref.SEIMBANG, AudioQualityPref.fromStored("MEDIUM"))
        // HIGH was a 320k cap and AUTO unlimited: both heard the best
        // available format, which is HI_FI now.
        assertEquals(AudioQualityPref.HI_FI, AudioQualityPref.fromStored("HIGH"))
        assertEquals(AudioQualityPref.HI_FI, AudioQualityPref.fromStored("AUTO"))
        assertEquals(AudioQualityPref.JERNIH, AudioQualityPref.fromStored("JERNIH"))
        // Fresh install / corrupt value: default tier, or the caller's
        // fallback (download tier inherits the streaming tier once).
        assertEquals(AudioQualityPref.JERNIH, AudioQualityPref.fromStored(null))
        assertEquals(
            AudioQualityPref.SEIMBANG,
            AudioQualityPref.fromStored("bogus", fallback = AudioQualityPref.SEIMBANG),
        )
    }

    @Test
    fun `streaming and download defaults are separate`() {
        val settings = EuristicSettings()
        assertEquals(AudioQualityPref.JERNIH, settings.audioQuality)
        assertEquals(AudioQualityPref.HI_FI, settings.downloadQuality)
    }
}
