package com.app.euristic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.media3.common.util.UnstableApi
class SmartShuffleTest {

    @Test
    fun `permutation covers every index once`() {
        val artists = listOf("A", "A", "B", "C", "A", "B", "D", "C")
        val order = SmartShuffleOrder.smartPermutation(artists, seed = 42L)
        assertEquals(artists.indices.toSet(), order.toSet())
        assertEquals(artists.size, order.size)
    }

    @Test
    fun `same artist never adjacent while others remain`() {
        val artists = List(6) { "A" } + List(6) { "B" } + List(6) { "C" }
        for (seed in 1L..20L) {
            val order = SmartShuffleOrder.smartPermutation(artists, seed)
            val sequence = order.map { artists[it] }
            assertTrue(
                "seed=$seed sequence=$sequence",
                sequence.zipWithNext().none { (a, b) -> a == b },
            )
        }
    }

    @Test
    fun `dominant artist still spreads as evenly as possible`() {
        val artists = List(5) { "A" } + listOf("B", "C")
        val order = SmartShuffleOrder.smartPermutation(artists, seed = 7L)
        val sequence = order.map { artists[it] }
        // 5 A's with 2 others: at most 2 unavoidable AA adjacencies.
        val adjacent = sequence.zipWithNext().count { (a, b) -> a == b }
        assertTrue("sequence=$sequence", adjacent <= 2)
    }

    @Test
    fun `order navigation and clone insert remove stay consistent`() {
        val order = SmartShuffleOrder(listOf("A", "B", "C", "D"), seed = 3L)
        assertEquals(4, order.length)
        var index = order.firstIndex
        val visited = mutableListOf(index)
        while (true) {
            index = order.getNextIndex(index)
            if (index == -1) break
            visited += index
        }
        assertEquals((0..3).toSet(), visited.toSet())
        assertEquals(order.lastIndex, visited.last())

        val inserted = order.cloneAndInsert(2, 1)
        assertEquals(5, inserted.length)
        val removed = inserted.cloneAndRemove(2, 3)
        assertEquals(4, removed.length)
        assertEquals(0, order.cloneAndClear().length)
    }
}
