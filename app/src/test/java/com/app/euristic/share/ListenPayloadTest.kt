package com.app.euristic.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ListenPayloadTest {
    @Test
    fun `encode carries song position and room`() {
        val payload = ListenPayload(
            roomCode = "ABC234",
            songId = "xyz",
            title = "Hello World",
            artist = "The Artist",
            positionMs = 42_000L,
            sentAtMs = 1_000L,
            isPlaying = true,
        )
        val encoded = payload.encode()
        assertTrue(encoded.startsWith("euristic://listen?"))
        assertTrue(encoded.contains("room=ABC234"))
        assertTrue(encoded.contains("song=xyz"))
        assertTrue(encoded.contains("pos=42000"))
        assertTrue(encoded.contains("playing=1"))
    }

    @Test
    fun `compensated position adds transit time only while playing`() {
        val playing = ListenPayload("R", "s", "t", "a", 10_000L, 1_000L, true)
        assertEquals(13_000L, playing.compensatedPositionMs(4_000L))
        val paused = playing.copy(isPlaying = false)
        assertEquals(10_000L, paused.compensatedPositionMs(4_000L))
    }

    @Test
    fun `room codes are six unambiguous characters`() {
        repeat(50) {
            val code = ListenPayload.newRoomCode(Random(it.toLong()))
            assertEquals(6, code.length)
            assertTrue(code.none { ch -> ch in "01IOL" })
        }
    }
}
