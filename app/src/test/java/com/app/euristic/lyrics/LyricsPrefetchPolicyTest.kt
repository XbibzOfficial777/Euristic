package com.app.euristic.lyrics

import com.app.euristic.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit #18: next-song lyrics prefetch planning. */
class LyricsPrefetchPolicyTest {

    private fun song(id: String) = Song(id = id, title = id, artist = "a")
    private val queue = listOf(song("a"), song("b"), song("c"))

    @Test
    fun `next is the following queue song in order`() {
        assertEquals(
            "b",
            LyricsPrefetchPolicy.nextSong(queue, 0, LyricsPrefetchPolicy.REPEAT_OFF, false)?.id,
        )
        assertNull(
            LyricsPrefetchPolicy.nextSong(queue, 2, LyricsPrefetchPolicy.REPEAT_OFF, false),
        )
    }

    @Test
    fun `repeat all wraps, repeat one and shuffle have no knowable next`() {
        assertEquals(
            "a",
            LyricsPrefetchPolicy.nextSong(queue, 2, LyricsPrefetchPolicy.REPEAT_ALL, false)?.id,
        )
        assertNull(
            LyricsPrefetchPolicy.nextSong(queue, 0, LyricsPrefetchPolicy.REPEAT_ONE, false),
        )
        assertNull(
            LyricsPrefetchPolicy.nextSong(queue, 0, LyricsPrefetchPolicy.REPEAT_OFF, true),
        )
        assertNull(
            LyricsPrefetchPolicy.nextSong(
                listOf(song("a")), 0, LyricsPrefetchPolicy.REPEAT_ALL, false,
            ),
        )
        assertNull(LyricsPrefetchPolicy.nextSong(emptyList(), 0, 0, false))
        assertNull(LyricsPrefetchPolicy.nextSong(queue, -1, 0, false))
    }

    @Test
    fun `shouldPrefetch gates data saver offline and repeats`() {
        val next = song("b")
        assertTrue(
            LyricsPrefetchPolicy.shouldPrefetch("a", next, false, true, ""),
        )
        assertFalse(
            LyricsPrefetchPolicy.shouldPrefetch("a", next, true, true, ""),
        )
        assertFalse(
            LyricsPrefetchPolicy.shouldPrefetch("a", next, false, false, ""),
        )
        assertFalse(
            LyricsPrefetchPolicy.shouldPrefetch(
                "a", next, false, true, LyricsPrefetchPolicy.key("a", "b"),
            ),
        )
        assertFalse(
            LyricsPrefetchPolicy.shouldPrefetch("b", next, false, true, ""),
        )
        assertFalse(
            LyricsPrefetchPolicy.shouldPrefetch(null, next, false, true, ""),
        )
        assertFalse(
            LyricsPrefetchPolicy.shouldPrefetch("a", null, false, true, ""),
        )
    }
}
