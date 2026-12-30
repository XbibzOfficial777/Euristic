package com.app.euristic.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongMenuPolicyTest {
    @Test
    fun playingSongGetsNoQueueActions() {
        assertFalse(SongMenuPolicy.showQueueActions("a", "a"))
    }

    @Test
    fun otherSongKeepsQueueActions() {
        assertTrue(SongMenuPolicy.showQueueActions("b", "a"))
        assertTrue(SongMenuPolicy.showQueueActions("b", null))
    }

    @Test
    fun playbackRowsOnlyForPlayingSongOrNowPlaying() {
        assertTrue(SongMenuPolicy.showPlaybackRows("a", "a", false))
        assertTrue(SongMenuPolicy.showPlaybackRows("a", "a", true))
        assertTrue(SongMenuPolicy.showPlaybackRows("b", "a", true))
        assertFalse(SongMenuPolicy.showPlaybackRows("b", "a", false))
        assertFalse(SongMenuPolicy.showPlaybackRows("b", null, false))
    }
}
