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
        assertTrue(DeviceTierPolicy.glassVibrancy(DeviceTier.MEDIUM)) // Kyant0 pattern: vibrancy + small blur
        // Lag verdict after that: inner-shadow SDF + static-chrome
        // refraction go on MEDIUM; blur/vibrancy/moving-lens stay.
        assertFalse(DeviceTierPolicy.glassInnerShadow(DeviceTier.MEDIUM))
        assertFalse(DeviceTierPolicy.staticChromeRefraction(DeviceTier.MEDIUM))
        assertTrue(DeviceTierPolicy.lensRefraction(DeviceTier.MEDIUM))
        assertTrue(DeviceTierPolicy.staticChromeRefraction(DeviceTier.FULL))
        // Capable SoC with the same RAM/cores stays FULL.
        assertEquals(
            DeviceTier.FULL,
            DeviceTierPolicy.tierFor(8192, false, 8, soc = "SM8550 kalama"),
        )
        assertEquals(8f, DeviceTierPolicy.glassBlurDp(DeviceTier.FULL))
        assertTrue(DeviceTierPolicy.glassVibrancy(DeviceTier.FULL))
        assertTrue(DeviceTierPolicy.glassInnerShadow(DeviceTier.FULL))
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
        // Dialog window blur-behind: one compositor pass over a
        // static page, so MEDIUM affords it; LOW gets none and the
        // surface falls back to a near-opaque tint.
        assertEquals(0f, DeviceTierPolicy.dialogBlurDp(DeviceTier.LOW))
        assertEquals(20f, DeviceTierPolicy.dialogBlurDp(DeviceTier.MEDIUM))
        assertEquals(28f, DeviceTierPolicy.dialogBlurDp(DeviceTier.FULL))
        assertTrue(DeviceTierPolicy.lensRefraction(DeviceTier.MEDIUM))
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
        assertEquals(0f, DeviceTierPolicy.lyricsBlurScale(DeviceTier.MEDIUM))
        assertEquals(0f, DeviceTierPolicy.lyricsBlurScale(DeviceTier.LOW))
        assertEquals(1f, DeviceTierPolicy.lyricsBlurScale(DeviceTier.FULL))
        assertEquals(720, DeviceTierPolicy.npArtworkPx(DeviceTier.MEDIUM))
        assertEquals(960, DeviceTierPolicy.npArtworkPx(DeviceTier.FULL))
        assertEquals(160, DeviceTierPolicy.miniArtworkPx(DeviceTier.MEDIUM))
        assertEquals(16L, DeviceTierPolicy.positionFrameMs(DeviceTier.MEDIUM))
        assertEquals(0L, DeviceTierPolicy.positionFrameMs(DeviceTier.FULL))
        assertTrue(
            DeviceTierPolicy.chromeShadowDp(DeviceTier.MEDIUM) <
                DeviceTierPolicy.chromeShadowDp(DeviceTier.FULL),
        )
        assertTrue(
            DeviceTierPolicy.lensShadowDp(DeviceTier.MEDIUM) <
                DeviceTierPolicy.lensShadowDp(DeviceTier.FULL),
        )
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
        assertEquals(5f, DeviceTierPolicy.glassBlurDp(DeviceTier.MEDIUM, 60f))
        assertEquals(4f, DeviceTierPolicy.glassBlurDp(DeviceTier.LOW, 60f))
        assertEquals(8f, DeviceTierPolicy.glassBlurDp(DeviceTier.FULL, 60f))
        assertEquals(6f, DeviceTierPolicy.glassBlurDp(DeviceTier.MEDIUM, 120f))
        assertEquals(16L, DeviceTierPolicy.positionFrameMs(DeviceTier.FULL, 60f))
        assertEquals(0L, DeviceTierPolicy.positionFrameMs(DeviceTier.FULL, 120f))
    }
}
