package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheLruTest {
    private fun candidate(path: String, bytes: Long, modified: Long) =
        LruEviction.Candidate(path, bytes, modified)

    @Test
    fun `no eviction when under limit`() {
        val plan = LruEviction.plan(
            listOf(candidate("a", 100, 1), candidate("b", 100, 2)),
            currentBytes = 200,
            limitBytes = 500,
        )
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `evicts oldest first until limit fits`() {
        val plan = LruEviction.plan(
            listOf(
                candidate("new", 400, 30),
                candidate("old", 400, 10),
                candidate("mid", 400, 20),
            ),
            currentBytes = 1200,
            limitBytes = 500,
        )
        assertEquals(listOf("old", "mid"), plan.map { it.path })
    }

    @Test
    fun `protected paths are never evicted`() {
        val plan = LruEviction.plan(
            listOf(candidate("playing", 900, 1), candidate("other", 900, 2)),
            currentBytes = 1800,
            limitBytes = 500,
            protectedPaths = setOf("playing"),
        )
        assertEquals(listOf("other"), plan.map { it.path })
    }
}
