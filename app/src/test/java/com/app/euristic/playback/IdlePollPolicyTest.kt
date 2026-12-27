package com.app.euristic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Resource-round policies: idle polling cadence + bounded cache maps. */
class IdlePollPolicyTest {

    @Test
    fun `lockscreen lyrics poll at 1 Hz only while a line can change`() {
        assertEquals(1_000L, IdlePollPolicy.lockscreenDelayMs(true, true, true))
        // Feature off, paused, or nothing loaded: 10 s backoff.
        assertEquals(10_000L, IdlePollPolicy.lockscreenDelayMs(false, true, true))
        assertEquals(10_000L, IdlePollPolicy.lockscreenDelayMs(true, false, true))
        assertEquals(10_000L, IdlePollPolicy.lockscreenDelayMs(true, true, false))
        assertEquals(10_000L, IdlePollPolicy.lockscreenDelayMs(false, false, false))
    }

    @Test
    fun `sleep timer waits in one stretch until the fade window`() {
        assertEquals(3_600_000L, IdlePollPolicy.sleepWaitMs(0L, 3_600_000L))
        assertEquals(0L, IdlePollPolicy.sleepWaitMs(5_000L, 5_000L))
        // Already inside/past the fade window: never a negative delay.
        assertEquals(0L, IdlePollPolicy.sleepWaitMs(9_000L, 5_000L))
    }

    @Test
    fun `trimToMax bounds a cache map and reports drops`() {
        val map = (1..10).associateWith { "v$it" }.toMutableMap()
        assertEquals(6, IdlePollPolicy.trimToMax(map, 4))
        assertEquals(4, map.size)
        // Under the cap: untouched.
        assertEquals(0, IdlePollPolicy.trimToMax(map, 4))
        assertEquals(0, IdlePollPolicy.trimToMax(map, 100))
        assertEquals(4, map.size)
        // Insert-after-trim pattern keeps the new entry and stays bounded.
        IdlePollPolicy.trimToMax(map, 4)
        map[99] = "new"
        assertTrue(map.containsKey(99))
        assertTrue(map.size <= 5)
    }

    @Test
    fun `trimToMax with zero cap empties the map`() {
        val map = mutableMapOf("a" to 1, "b" to 2)
        assertEquals(2, IdlePollPolicy.trimToMax(map, 0))
        assertTrue(map.isEmpty())
    }
}
