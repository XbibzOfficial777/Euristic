package com.app.euristic.eq

import org.junit.Assert.assertEquals
import org.junit.Test

class EqStateTest {
    @Test
    fun `bands csv round trips`() {
        val state = EqState(
            enabled = true,
            preset = "Custom",
            bandsMb = listOf(-300, 0, 450, 900),
            bassBoost = 400,
            virtualizer = 200,
            loudnessMb = 600,
        )
        assertEquals("-300,0,450,900", state.bandsCsv())
        assertEquals(state.bandsMb, EqState.parseBands(state.bandsCsv()))
        assertEquals(emptyList<Int>(), EqState.parseBands(""))
        assertEquals(listOf(100), EqState.parseBands(" 100 , junk "))
    }
}
