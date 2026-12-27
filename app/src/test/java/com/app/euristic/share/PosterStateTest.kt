package com.app.euristic.share

import com.app.euristic.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PosterStateTest {
    private fun songs(count: Int): List<Song> =
        (1..count).map { Song(id = "s$it", title = "Song $it", artist = "Artist $it") }

    @Test
    fun `ratios have expected export sizes`() {
        assertEquals(1080 to 1920, PosterRatio.STORY_9_16.width to PosterRatio.STORY_9_16.height)
        assertEquals(1440 to 1440, PosterRatio.SQUARE_1_1.width to PosterRatio.SQUARE_1_1.height)
        assertEquals(1080 to 1350, PosterRatio.PORTRAIT_4_5.width to PosterRatio.PORTRAIT_4_5.height)
        assertEquals(1920 to 1080, PosterRatio.WIDE_16_9.width to PosterRatio.WIDE_16_9.height)
    }

    @Test
    fun `every layout keeps cards on canvas`() {
        val base = PosterState.fromSongs(songs(9))
        PosterLayout.entries.forEach { layout ->
            val arranged = base.applyLayout(layout)
            assertEquals(9, arranged.cards.size)
            arranged.cards.forEach { card ->
                assertTrue("$layout x=${card.x}", card.x in -0.05f..1.05f)
                assertTrue("$layout y=${card.y}", card.y in -0.05f..1.05f)
                assertTrue(card.scale > 0f)
            }
        }
    }

    @Test
    fun `presets change layout and seed deterministically`() {
        val base = PosterState.fromSongs(songs(4))
        val sunset = base.applyPreset(PosterPreset.SUNSET)
        assertEquals(PosterLayout.CIRCLE, sunset.layout)
        assertEquals(PosterPreset.SUNSET, sunset.preset)
        val random1 = base.applyPreset(PosterPreset.RANDOM, Random(7))
        val random2 = base.applyPreset(PosterPreset.RANDOM, Random(7))
        assertEquals(random1.layout, random2.layout)
        assertEquals(random1.backgroundSeed, random2.backgroundSeed)
    }

    @Test
    fun `undo and redo restore states`() {
        val history = PosterHistory()
        val first = PosterState.fromSongs(songs(2))
        val second = first.applyLayout(PosterLayout.GRID)
        history.push(first)
        assertTrue(history.canUndo)
        assertEquals(first, history.undo(second))
        assertTrue(history.canRedo)
        assertEquals(second, history.redo(first))
    }

    @Test
    fun `ready styles install their thumbnail seed on the canvas`() {
        // Reference 2026-12-27: Kamar cokelat, Hujan biru, Kota marun,
        // Senja cokelat — the swatch color is the canvas backdrop.
        val base = PosterState.fromSongs(songs(4))
        assertEquals(0xFF6D4C41.toInt(), PosterPreset.ROOM.seed)
        assertEquals(0xFF1565C0.toInt(), PosterPreset.RAIN.seed)
        assertEquals(0xFF6A1B2A.toInt(), PosterPreset.CITY.seed)
        assertEquals(0xFF5D4037.toInt(), PosterPreset.SUNSET.seed)
        PosterPreset.entries.filter { it != PosterPreset.RANDOM }.forEach { preset ->
            val applied = base.applyPreset(preset)
            assertEquals("$preset seed", preset.seed, applied.backgroundSeed)
            assertEquals("$preset preset", preset, applied.preset)
        }
        // Applying a style re-arranges the cards, never drops them.
        val rain = base.applyPreset(PosterPreset.RAIN)
        assertEquals(PosterLayout.RIBBON, rain.layout)
        assertEquals(base.cards.size, rain.cards.size)
    }

    @Test
    fun `updateCard ignores out of range index`() {
        val state = PosterState.fromSongs(songs(2))
        assertEquals(state, state.updateCard(9) { it.copy(x = 0f) })
        val moved = state.updateCard(0) { it.copy(x = 0.25f) }
        assertEquals(0.25f, moved.cards[0].x)
    }
}
