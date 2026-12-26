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
    fun `active data saver caps bitrate regardless of quality preference`() {
        for (quality in AudioQualityPref.entries) {
            assertEquals(
                96_000,
                DataSaverPolicy.maxBitrateBps(DataSaverMode.ON, metered = false, quality = quality),
            )
            assertEquals(
                96_000,
                DataSaverPolicy.maxBitrateBps(DataSaverMode.AUTO, metered = true, quality = quality),
            )
        }
    }

    @Test
    fun `inactive data saver maps each quality preference to its cap`() {
        assertEquals(
            64_000,
            DataSaverPolicy.maxBitrateBps(DataSaverMode.OFF, metered = true, quality = AudioQualityPref.LOW),
        )
        assertEquals(
            128_000,
            DataSaverPolicy.maxBitrateBps(DataSaverMode.OFF, metered = false, quality = AudioQualityPref.MEDIUM),
        )
        assertEquals(
            320_000,
            DataSaverPolicy.maxBitrateBps(DataSaverMode.AUTO, metered = false, quality = AudioQualityPref.HIGH),
        )
        // AUTO quality means unlimited (0) while data saver is inactive.
        assertEquals(
            0,
            DataSaverPolicy.maxBitrateBps(DataSaverMode.AUTO, metered = false, quality = AudioQualityPref.AUTO),
        )
        assertEquals(
            0,
            DataSaverPolicy.maxBitrateBps(DataSaverMode.OFF, metered = true, quality = AudioQualityPref.AUTO),
        )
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
