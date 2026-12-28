package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Glass toggle geometry + alpha contract. Device verdict 2026-12-28
 * (Pengaturan lirik): thumb read as a solid green/gray filled oval
 * with a white outline -- caused by a track-coloured "refracted
 * core" capsule (alpha 0.25, inset 2.5dp, taller/wider than the
 * track) compositing over the same-colour track, plus a full-size
 * shadow capsule showing through. The clear thumb must protrude
 * past the track end and above/below it, leave a solid band of
 * green track exposed beside it when ON, and keep its interior
 * paint near-zero on EVERY tier so the track shows through and
 * protruding parts show the background.
 */
class LiquidGlassSwitchTest {

    @Test fun thumbProtrudesPastTrackAndLeavesGreenExposed() {
        val trackLeft = (SWITCH_CONTAINER_W - SWITCH_TRACK_W) / 2f
        val trackRight = trackLeft + SWITCH_TRACK_W
        val thumbLeftOff = SWITCH_THUMB_X_OFF
        val thumbLeftOn = SWITCH_THUMB_X_OFF + SWITCH_THUMB_TRAVEL
        val thumbRightOn = thumbLeftOn + SWITCH_THUMB_W

        // Protrudes past the resting track end, both sides.
        assertTrue("off thumb must protrude left", thumbLeftOff < trackLeft)
        assertTrue("on thumb must protrude right", thumbRightOn > trackRight)
        // Protrudes above/below the track.
        assertTrue(SWITCH_THUMB_H > SWITCH_TRACK_H)
        // Green band exposed beside the thumb when ON is wide enough to
        // read as the state colour (not just a sliver behind glass).
        assertTrue(
            "exposed green band too narrow",
            thumbLeftOn - trackLeft >= 20f,
        )
        // Thumb is a capsule narrower than the track, not a cover for it.
        assertTrue(SWITCH_THUMB_W < SWITCH_TRACK_W)
        assertTrue(SWITCH_THUMB_W > SWITCH_THUMB_H)
    }

    @Test fun snapFollowsPositionWithoutFling() {
        assertTrue(switchSnapTarget(0.5f, 0f))
        assertTrue(switchSnapTarget(0.9f, 0.4f))
        assertFalse(switchSnapTarget(0.49f, 0f))
        assertFalse(switchSnapTarget(0.1f, -0.4f))
    }

    @Test fun flingWinsOverPosition() {
        // Fast flick right from near-OFF still turns ON, and vice versa.
        assertTrue(switchSnapTarget(0.15f, 2.5f))
        assertFalse(switchSnapTarget(0.85f, -2.5f))
    }

    @Test fun rubberBandResistsPastEnds() {
        assertEquals(0.5f, switchRubberFraction(0.5f), 0.001f)
        assertEquals(-0.05f, switchRubberFraction(-0.2f), 0.001f)
        assertEquals(1.05f, switchRubberFraction(1.2f), 0.001f)
        // Capped: a huge pull never leaves the track area.
        assertEquals(-0.10f, switchRubberFraction(-3f), 0.001f)
        assertEquals(1.10f, switchRubberFraction(4f), 0.001f)
    }

    @Test fun pressInflatesThumbAndDragStretchesIt() {
        assertEquals(1f, switchThumbScaleX(0f, 0f), 0.001f)
        assertEquals(1f, switchThumbScaleY(0f, 0f), 0.001f)
        // Full press grows both axes, taller than wide (iOS 26 thumb).
        assertTrue(switchThumbScaleX(1f, 0f) > 1.10f)
        assertTrue(switchThumbScaleY(1f, 0f) > switchThumbScaleX(1f, 0f))
        // Drag squash stretches X and pinches Y.
        assertTrue(switchThumbScaleX(1f, 0.14f) > switchThumbScaleX(1f, 0f))
        assertTrue(switchThumbScaleY(1f, 0.14f) < switchThumbScaleY(1f, 0f))
        // Pressed thumb still fits the 52dp touch target height.
        assertTrue(SWITCH_THUMB_H * switchThumbScaleY(1f, 0f) < 52f)
    }

    @Test fun thumbOpaqueAtRestClearWhilePressed() {
        // iOS 26 reference: rest = solid opaque thumb, pressed/dragged
        // = bening clear glass over the track, spring in between.
        assertTrue(switchThumbFillAlpha(0f, rich = false) >= 0.95f)
        assertTrue(switchThumbFillAlpha(0f, rich = true) >= 0.95f)
        assertTrue(switchThumbFillAlpha(1f, rich = false) <= 0.10f)
        assertTrue(switchThumbFillAlpha(1f, rich = true) <= 0.10f)
        assertTrue(
            switchThumbFillAlpha(0.5f, rich = true) <
                switchThumbFillAlpha(0f, rich = true),
        )
        assertTrue(
            switchThumbFillAlpha(0.5f, rich = true) >
                switchThumbFillAlpha(1f, rich = true),
        )
        // Press still visibly changes the glass (refraction/specular
        // brighten) even though the interior stays clear.
        assertTrue(switchRefractionAlpha(1f) > switchRefractionAlpha(0f) + 0.15f)
        assertTrue(switchSpecularAlpha(0f) <= 0.20f)
        assertTrue(switchSpecularAlpha(1f) <= 0.34f)
        assertTrue(switchSpecularAlpha(1f) > switchSpecularAlpha(0f))
    }

    @Test fun protrudingThumbPartsHaveNoTrackBehindThem() {
        // The clear-glass proof on screen: thumb caps extend past the
        // track on the resting side and above/below, where only the
        // card background may show through the near-zero fill.
        val trackLeft = (SWITCH_CONTAINER_W - SWITCH_TRACK_W) / 2f
        val trackRight = trackLeft + SWITCH_TRACK_W
        val thumbRightOn = SWITCH_THUMB_X_OFF + SWITCH_THUMB_TRAVEL + SWITCH_THUMB_W
        assertTrue(thumbRightOn - trackRight >= 4f)
        assertTrue(trackLeft - SWITCH_THUMB_X_OFF >= 4f)
        assertTrue((SWITCH_THUMB_H - SWITCH_TRACK_H) / 2f >= 3f)
    }
}
