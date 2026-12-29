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

    @Test fun referenceProportionsAtRest() {
        // iOS 26 reference switch, measured: 63x28 track, 37x24
        // thumb inset 2dp, travel 22dp. Verdict 2026-12-29: the old
        // 44x38 resting thumb (the reference's pressed size) filled
        // the track as a giant white oval on the Tampilan screen.
        assertEquals(63f, SWITCH_TRACK_W, 0.001f)
        assertEquals(28f, SWITCH_TRACK_H, 0.001f)
        assertEquals(37f, SWITCH_THUMB_W, 0.001f)
        assertEquals(24f, SWITCH_THUMB_H, 0.001f)
        assertEquals(22f, SWITCH_THUMB_TRAVEL, 0.001f)
        val trackLeft = (SWITCH_CONTAINER_W - SWITCH_TRACK_W) / 2f
        val trackRight = trackLeft + SWITCH_TRACK_W
        // Resting thumb sits INSIDE the track, 2dp inset both ends,
        // 2dp above/below -- never protruding at rest.
        assertEquals(2f, SWITCH_THUMB_X_OFF - trackLeft, 0.001f)
        assertEquals(
            2f,
            trackRight - (SWITCH_THUMB_X_OFF + SWITCH_THUMB_TRAVEL + SWITCH_THUMB_W),
            0.001f,
        )
        assertEquals(2f, (SWITCH_TRACK_H - SWITCH_THUMB_H) / 2f, 0.001f)
        // Green band exposed beside the thumb when ON.
        assertTrue(SWITCH_THUMB_X_OFF + SWITCH_THUMB_TRAVEL - trackLeft >= 20f)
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
        // Full press swells to the reference ~58x38 clear lens,
        // overhanging the 63x28 track on every side.
        assertEquals(58f, SWITCH_THUMB_W * switchThumbScaleX(1f, 0f), 1f)
        assertEquals(38f, SWITCH_THUMB_H * switchThumbScaleY(1f, 0f), 1f)
        assertTrue(SWITCH_THUMB_H * switchThumbScaleY(1f, 0f) > SWITCH_TRACK_H)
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

    @Test fun pressedThumbOverhangsTrackInsideContainer() {
        // Clear-glass proof on screen: only while PRESSED does the
        // thumb overhang the track ends and above/below, where the
        // card background shows through the near-zero fill; the
        // container is wide enough that it never clips.
        val pressedW = SWITCH_THUMB_W * switchThumbScaleX(1f, 0f)
        val pressedH = SWITCH_THUMB_H * switchThumbScaleY(1f, 0f)
        val trackLeft = (SWITCH_CONTAINER_W - SWITCH_TRACK_W) / 2f
        val offCenter = SWITCH_THUMB_X_OFF + SWITCH_THUMB_W / 2f
        val onCenter = offCenter + SWITCH_THUMB_TRAVEL
        assertTrue(offCenter - pressedW / 2f >= 0f)
        assertTrue(onCenter + pressedW / 2f <= SWITCH_CONTAINER_W)
        assertTrue(offCenter - pressedW / 2f < trackLeft)
        assertTrue(pressedH > SWITCH_TRACK_H)
        assertTrue(pressedH < 52f)
    }
}
