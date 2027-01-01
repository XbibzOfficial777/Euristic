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

    @Test fun landscapeMiniPlayerSpansContentWidth() {
        // Full content width right of the 76dp rail, 20dp margins.
        assertEquals(484, landscapeMiniPlayerWidthDp(600))
        assertEquals(684, landscapeMiniPlayerWidthDp(800))
        assertEquals(1164, landscapeMiniPlayerWidthDp(1280))
        assertEquals(0, landscapeMiniPlayerWidthDp(100))
    }

    @Test fun portraitChromeCapsOnTablet() {
        assertEquals(360, portraitChromeMaxWidthDp(360))
        assertEquals(640, portraitChromeMaxWidthDp(800))
        assertEquals(640, portraitChromeMaxWidthDp(1280))
    }

    @Test fun adaptiveColumnsTripleInWideLandscape() {
        assertEquals(1, adaptiveColumns(wideLandscape = false))
        assertEquals(3, adaptiveColumns(wideLandscape = true))
    }

    @Test fun landscapeMiniPlayerDockZeroWhenAbsentAndScalesWithFont() {
        assertEquals(0, landscapeMiniPlayerDockDp(hasMiniPlayer = false, fontScale = 1f))
        assertEquals(0, landscapeMiniPlayerDockDp(hasMiniPlayer = false, fontScale = 1.8f))
        assertEquals(84, landscapeMiniPlayerDockDp(hasMiniPlayer = true, fontScale = 1f))
        assertEquals(84, landscapeMiniPlayerDockDp(hasMiniPlayer = true, fontScale = 1.3f))
        assertTrue(landscapeMiniPlayerDockDp(hasMiniPlayer = true, fontScale = 1.8f) > 84)
        assertTrue(landscapeMiniPlayerDockDp(hasMiniPlayer = true, fontScale = 3.0f) <= 112)
    }
}
