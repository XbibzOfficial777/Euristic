package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueDragTest {
    @Test fun dragUpOpensOneToOne() {
        assertEquals(0.5f, queueDragProgress(0f, -260f, 520f), 0.001f)
        assertEquals(1f, queueDragProgress(0.9f, -520f, 520f), 0.001f)
    }
    @Test fun dragDownCloses() {
        assertEquals(0.5f, queueDragProgress(1f, 260f, 520f), 0.001f)
        assertEquals(0f, queueDragProgress(0.1f, 520f, 520f), 0.001f)
    }
    @Test fun settleDecision() {
        assertTrue(queueDragSettlesOpen(0.4f, 0f))
        assertFalse(queueDragSettlesOpen(0.2f, 0f))
        assertTrue(queueDragSettlesOpen(0.1f, -1500f))
        assertFalse(queueDragSettlesOpen(0.9f, 1500f))
    }
}
