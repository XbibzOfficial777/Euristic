package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the liquid-glass button stretch (verdict HP
 * 2026-12-27 18:29: glass buttons are pulled/stretched by the finger).
 * The gesture/semantics half needs a device; the math half is pinned here.
 */
class PressStretchTest {

    @Test
    fun `rubber band is zero at rest and grows with drag`() {
        assertEquals(0f, pressRubber(0f, 144f), 0.0001f)
        val small = pressRubber(36f, 144f)
        val oneWidth = pressRubber(144f, 144f)
        val far = pressRubber(720f, 144f)
        assertTrue(small > 0.25f)
        assertTrue(oneWidth > 0.6f)
        assertTrue(far > oneWidth && far < 1f)
    }

    @Test
    fun `rubber band is symmetric and sign-preserving`() {
        assertEquals(
            pressRubber(80f, 144f),
            -pressRubber(-80f, 144f),
            0.0001f,
        )
    }

    @Test
    fun `small round button may stretch fully, wide row only breathes`() {
        // 48dp button at density 3 = 144px, cap 34dp = 102px.
        assertEquals(0.24f, pressCap(0.24f, 144f, 102f), 0.0001f)
        // Full-width row ~360dp = 1080px: growth capped near 9 percent.
        val rowCap = pressCap(0.24f, 1080f, 102f)
        assertTrue(rowCap in 0.08f..0.10f)
    }

    @Test
    fun `press grows, drag stretches, perpendicular squashes`() {
        assertEquals(1f, pressScale(0f, 0f, 0.24f, 0f, 0.24f), 0.0001f)
        assertTrue(pressScale(1f, 0f, 0.24f, 0f, 0.24f) > 1.04f)
        val stretched = pressScale(1f, 0.64f, 0.24f, 0f, 0.24f)
        assertTrue(stretched > 1.19f)
        // Pulling purely sideways squashes the vertical axis below rest.
        val squashed = pressScale(0f, 0f, 0.24f, 0.64f, 0.24f)
        assertTrue(squashed < 1f && squashed >= 0.90f)
    }

    // Ref9 anchored search button: button never moves, only the glyph
    // rotates/distorts inside it and returns to identity at rest.
    @Test
    fun `search glyph is identity at rest and distorts with pull`() {
        assertEquals(0f, searchIconRotation(0f, 0f), 0.0001f)
        assertEquals(1f, searchIconScaleX(0f, 0f, 0f), 0.0001f)
        assertEquals(1f, searchIconScaleY(0f, 0f, 0f), 0.0001f)
        // Pull right: handle tilts, lens elongates sideways, squashes Y.
        assertTrue(searchIconRotation(0.55f, 0f) > 5f)
        assertTrue(searchIconScaleX(1f, 0.55f, 0f) > 1.12f)
        assertTrue(searchIconScaleY(0f, 0.55f, 0f) < 1f)
        // Pull left mirrors the tilt; extreme pulls stay capped.
        assertEquals(
            searchIconRotation(0.55f, 0f),
            -searchIconRotation(-0.55f, 0f),
            0.0001f,
        )
        assertTrue(searchIconRotation(1f, -1f) <= 22f)
        assertTrue(searchIconScaleX(1f, 1f, 0f) <= 1.24f)
        assertTrue(searchIconScaleY(1f, 0f, 1f) <= 1.22f)
    }
}
