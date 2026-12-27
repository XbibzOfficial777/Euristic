package com.app.euristic.util

import com.app.euristic.data.AudioQualityPref
import com.app.euristic.data.DataSaverMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataSaverPolicyTest {

    @Test
    fun `isActive follows the mode and metered state`() {
        assertTrue(DataSaverPolicy.isActive(DataSaverMode.ON, metered = true))
        assertTrue(DataSaverPolicy.isActive(DataSaverMode.ON, metered = false))
        assertFalse(DataSaverPolicy.isActive(DataSaverMode.OFF, metered = true))
        assertFalse(DataSaverPolicy.isActive(DataSaverMode.OFF, metered = false))
        assertTrue(DataSaverPolicy.isActive(DataSaverMode.AUTO, metered = true))
        assertFalse(DataSaverPolicy.isActive(DataSaverMode.AUTO, metered = false))
    }

    @Test
    fun `active data saver caps streaming at 96k but never raises hemat`() {
        for (quality in AudioQualityPref.entries) {
            for ((mode, metered) in listOf(
                DataSaverMode.ON to false,
                DataSaverMode.ON to true,
                DataSaverMode.AUTO to true, // metered engages AUTO saver
            )) {
                val request = DataSaverPolicy.streamingRequest(mode, metered, quality)
                assertEquals(DataSaverPolicy.SAVER_CAP_BPS, request.capBps)
                assertEquals(minOf(quality.targetBps, 96_000), request.targetBps)
            }
        }
        // HEMAT stays 64k under data saver instead of rising to the cap.
        assertEquals(
            64_000,
            DataSaverPolicy.streamingRequest(
                DataSaverMode.AUTO, metered = true, quality = AudioQualityPref.HEMAT,
            ).targetBps,
        )
    }

    @Test
    fun `inactive data saver streams at the tier target uncapped`() {
        val expected = mapOf(
            AudioQualityPref.HEMAT to 64_000,
            AudioQualityPref.SEIMBANG to 128_000,
            AudioQualityPref.JERNIH to 160_000,
            AudioQualityPref.HI_FI to 256_000,
        )
        for ((quality, target) in expected) {
            // OFF ignores metered; AUTO on unmetered Wi-Fi is inactive.
            for ((mode, metered) in listOf(
                DataSaverMode.OFF to true,
                DataSaverMode.OFF to false,
                DataSaverMode.AUTO to false,
            )) {
                val request = DataSaverPolicy.streamingRequest(mode, metered, quality)
                assertEquals(target, request.targetBps)
                assertEquals(0, request.capBps)
            }
        }
    }

    @Test
    fun `download target is its own tier uncapped by data saver`() {
        for (quality in AudioQualityPref.entries) {
            assertEquals(quality.targetBps, DataSaverPolicy.downloadTargetBps(quality))
        }
    }

    @Test
    fun `artwork is smaller and prefetch is off while data saver is active`() {
        assertEquals(256, DataSaverPolicy.artworkSizePx(DataSaverMode.ON, metered = false))
        assertEquals(256, DataSaverPolicy.artworkSizePx(DataSaverMode.AUTO, metered = true))
        assertEquals(720, DataSaverPolicy.artworkSizePx(DataSaverMode.OFF, metered = true))
        assertEquals(720, DataSaverPolicy.artworkSizePx(DataSaverMode.AUTO, metered = false))

        assertFalse(DataSaverPolicy.shouldPrefetch(DataSaverMode.ON, metered = false))
        assertFalse(DataSaverPolicy.shouldPrefetch(DataSaverMode.AUTO, metered = true))
        assertTrue(DataSaverPolicy.shouldPrefetch(DataSaverMode.OFF, metered = true))
        assertTrue(DataSaverPolicy.shouldPrefetch(DataSaverMode.AUTO, metered = false))
    }

    @Test
    fun `wifi only downloads are blocked off wifi`() {
        assertFalse(
            DataSaverPolicy.canDownload(
                DataSaverMode.OFF, metered = false, wifiOnly = true, onWifi = false,
            ),
        )
        assertTrue(
            DataSaverPolicy.canDownload(
                DataSaverMode.OFF, metered = true, wifiOnly = true, onWifi = true,
            ),
        )
    }

    @Test
    fun `active data saver blocks downloads on metered networks even on wifi`() {
        // A metered Wi-Fi hotspot still counts as metered.
        assertFalse(
            DataSaverPolicy.canDownload(
                DataSaverMode.ON, metered = true, wifiOnly = true, onWifi = true,
            ),
        )
        assertFalse(
            DataSaverPolicy.canDownload(
                DataSaverMode.AUTO, metered = true, wifiOnly = false, onWifi = false,
            ),
        )
    }

    @Test
    fun `downloads are allowed when no rule blocks them`() {
        // Data saver forced on but the network is unmetered: download may proceed.
        assertTrue(
            DataSaverPolicy.canDownload(
                DataSaverMode.ON, metered = false, wifiOnly = true, onWifi = true,
            ),
        )
        assertTrue(
            DataSaverPolicy.canDownload(
                DataSaverMode.AUTO, metered = false, wifiOnly = false, onWifi = false,
            ),
        )
        // Data saver off: metered mobile data is allowed unless wifi-only is set.
        assertTrue(
            DataSaverPolicy.canDownload(
                DataSaverMode.OFF, metered = true, wifiOnly = false, onWifi = false,
            ),
        )
    }
}
