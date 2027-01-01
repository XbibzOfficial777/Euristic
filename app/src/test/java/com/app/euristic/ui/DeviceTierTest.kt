package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTierTest {
    @Test
    fun `redmi note 13 helio g99 caps at medium despite 8gb 8 cores`() {
        // RAM/cores alone read FULL, but the G99's Mali-G57 MC2 at
        // 1080x2400 120Hz is the bottleneck: MEDIUM keeps blur + lens
        // refraction, drops vibrancy + inner shadow, slows clocks.
        assertEquals(
            DeviceTier.MEDIUM,
            DeviceTierPolicy.tierFor(8192, false, 8, soc = "MT6789 mt6789"),
        )
        assertEquals(
            DeviceTier.MEDIUM,
            DeviceTierPolicy.tierFor(8192, false, 8, soc = "Helio G99"),
        )
        // Lag verdict after that: inner-shadow SDF + static-chrome
        // refraction go on MEDIUM; blur/vibrancy/moving-lens stay.
        // Capable SoC with the same RAM/cores stays FULL.
        assertEquals(
            DeviceTier.FULL,
            DeviceTierPolicy.tierFor(8192, false, 8, soc = "SM8550 kalama"),
        )
    }

    @Test
    fun `weak devices reduce glass automatically`() {
        assertEquals(DeviceTier.LOW, DeviceTierPolicy.tierFor(2048, false, 8))
        assertEquals(DeviceTier.LOW, DeviceTierPolicy.tierFor(8192, true, 8))
        assertEquals(DeviceTier.LOW, DeviceTierPolicy.tierFor(4096, false, 4))
        assertTrue(
            DeviceTierPolicy.flameFrameMs(DeviceTier.LOW) >
                DeviceTierPolicy.flameFrameMs(DeviceTier.FULL),
        )
    }

    @Test
    fun `mid devices get middle blur`() {
        assertEquals(DeviceTier.MEDIUM, DeviceTierPolicy.tierFor(6144, false, 8))
        assertEquals(DeviceTier.MEDIUM, DeviceTierPolicy.tierFor(8192, false, 6))
        // Dialog window blur-behind: one compositor pass over a
        // static page, so MEDIUM affords it; LOW gets none and the
        // surface falls back to a near-opaque tint.
    }

    @Test
    fun `very weak soc caps at low and tier policies deepen`() {
        assertEquals(
            DeviceTier.LOW,
            DeviceTierPolicy.tierFor(8192, false, 8, soc = "MT6765 mt6765"),
        )
        assertEquals(
            DeviceTier.LOW,
            DeviceTierPolicy.tierFor(8192, false, 8, soc = "sdm625"),
        )
        // MEDIUM (Redmi Note 13): blur/shadow/artwork/clocks reduced,
        // lens refraction kept; FULL keeps the reference values.
        assertEquals(720, DeviceTierPolicy.npArtworkPx(DeviceTier.MEDIUM))
        assertEquals(960, DeviceTierPolicy.npArtworkPx(DeviceTier.FULL))
        assertEquals(160, DeviceTierPolicy.miniArtworkPx(DeviceTier.MEDIUM))
        assertEquals(16L, DeviceTierPolicy.positionFrameMs(DeviceTier.MEDIUM))
        assertEquals(0L, DeviceTierPolicy.positionFrameMs(DeviceTier.FULL))
    }

    @Test
    fun `unknown memory does not downgrade`() {
        assertEquals(DeviceTier.FULL, DeviceTierPolicy.tierFor(0, false, 8))
    }

    @Test
    fun `ambient clocks align to display frames`() {
        // 120Hz: MEDIUM eq 83ms -> 10 frames = 83ms; FULL flame 42 -> 41.
        assertEquals(83L, DeviceTierPolicy.eqTickMs(DeviceTier.MEDIUM, 120f))
        assertEquals(41L, DeviceTierPolicy.flameFrameMs(DeviceTier.FULL, 120f))
        assertEquals(100L, DeviceTierPolicy.flameFrameMs(DeviceTier.MEDIUM, 120f))
        // 60Hz: MEDIUM eq -> 5 frames = 83ms.
        assertEquals(83L, DeviceTierPolicy.eqTickMs(DeviceTier.MEDIUM, 60f))
        // Unknown refresh falls back to the tier base.
        assertEquals(83L, DeviceTierPolicy.eqTickMs(DeviceTier.MEDIUM, 0f))
    }

    @Test
    fun `60hz frame budget trims blur on weak tiers only`() {
        assertEquals(16L, DeviceTierPolicy.positionFrameMs(DeviceTier.FULL, 60f))
        assertEquals(0L, DeviceTierPolicy.positionFrameMs(DeviceTier.FULL, 120f))
    }
}
