package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTierTest {
    @Test
    fun `redmi note 13 class stays full`() {
        // 8 GB / 8 cores: full glass, no visual downgrade.
        assertEquals(DeviceTier.FULL, DeviceTierPolicy.tierFor(8192, false, 8))
        assertEquals(8f, DeviceTierPolicy.glassBlurDp(DeviceTier.FULL))
        assertTrue(DeviceTierPolicy.lensRefraction(DeviceTier.FULL))
    }

    @Test
    fun `weak devices reduce glass automatically`() {
        assertEquals(DeviceTier.LOW, DeviceTierPolicy.tierFor(2048, false, 8))
        assertEquals(DeviceTier.LOW, DeviceTierPolicy.tierFor(8192, true, 8))
        assertEquals(DeviceTier.LOW, DeviceTierPolicy.tierFor(4096, false, 4))
        assertEquals(4f, DeviceTierPolicy.glassBlurDp(DeviceTier.LOW))
        assertFalse(DeviceTierPolicy.glassVibrancy(DeviceTier.LOW))
        assertFalse(DeviceTierPolicy.lensRefraction(DeviceTier.LOW))
        assertTrue(
            DeviceTierPolicy.flameFrameMs(DeviceTier.LOW) >
                DeviceTierPolicy.flameFrameMs(DeviceTier.FULL),
        )
    }

    @Test
    fun `mid devices get middle blur`() {
        assertEquals(DeviceTier.MEDIUM, DeviceTierPolicy.tierFor(6144, false, 8))
        assertEquals(DeviceTier.MEDIUM, DeviceTierPolicy.tierFor(8192, false, 6))
        assertEquals(6f, DeviceTierPolicy.glassBlurDp(DeviceTier.MEDIUM))
        assertTrue(DeviceTierPolicy.lensRefraction(DeviceTier.MEDIUM))
    }

    @Test
    fun `unknown memory does not downgrade`() {
        assertEquals(DeviceTier.FULL, DeviceTierPolicy.tierFor(0, false, 8))
    }
}
