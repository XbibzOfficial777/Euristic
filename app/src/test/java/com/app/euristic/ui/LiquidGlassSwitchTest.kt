package com.app.euristic.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Glass toggle geometry contract (device screenshot: the old 46dp thumb
 * at low alpha read as a solid green-filled capsule). The clear thumb
 * must protrude past the track end and above/below it, and leave a
 * solid band of green track exposed beside it when ON.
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
}
