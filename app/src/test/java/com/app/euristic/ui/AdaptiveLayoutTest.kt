package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {

    @Test fun wideLandscapeNeedsLandscapeAspectAnd600dp() {
        // Phone landscape (reference frames): rail + capsule shell.
        assertTrue(isWideLandscape(800, 360))
        assertTrue(isWideLandscape(600, 360))
        assertTrue(isWideLandscape(1280, 800))
        // Portrait phone / tablet portrait: bottom navbar shell.
        assertFalse(isWideLandscape(360, 800))
        assertFalse(isWideLandscape(800, 1280))
        // Narrow landscape (split-screen): keep portrait chrome.
        assertFalse(isWideLandscape(599, 360))
        assertFalse(isWideLandscape(500, 300))
        // Square is not landscape.
        assertFalse(isWideLandscape(800, 800))
    }

    @Test fun adaptiveColumnsDoubleInWideLandscape() {
        assertEquals(1, adaptiveColumns(wideLandscape = false))
        assertEquals(2, adaptiveColumns(wideLandscape = true))
    }
}
