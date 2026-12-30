package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Saved-to-Pustaka collection behind the song menu "Ada di ✓ Pustaka"
 * row (verdict HP 2026-12-31: the row was a dead indicator). Pure JVM.
 */
class LibraryCollectionTest {

    private fun song(id: String) = Song(id = id, title = "Song $id", artist = "Artist")

    @Test
    fun `toggle saves to front then removes on second toggle`() {
        val a = song("a")
        val b = song("b")
        val saved = toggleLibrarySongs(listOf(b), a)
        assertTrue(saved.saved)
        assertEquals(listOf("a", "b"), saved.songs.map { it.id })

        val removed = toggleLibrarySongs(saved.songs, a)
        assertFalse(removed.saved)
        assertEquals(listOf("b"), removed.songs.map { it.id })
    }

    @Test
    fun `toggle identity is song id not instance`() {
        val current = listOf(song("a"))
        val result = toggleLibrarySongs(current, song("a").copy(title = "Other"))
        assertFalse(result.saved)
        assertTrue(result.songs.isEmpty())
    }

    @Test
    fun `merge keeps incoming first and dedupes by id`() {
        val merged = mergeLibrarySongs(
            incoming = listOf(song("b"), song("a")),
            existing = listOf(song("a"), song("c")),
        )
        assertEquals(listOf("b", "a", "c"), merged.map { it.id })
    }

    @Test
    fun `merge of empty incoming keeps existing saved songs`() {
        // Proto/serialization backups carry no library field; restoring
        // one must not wipe the saved collection.
        val existing = listOf(song("a"))
        assertEquals(existing, mergeLibrarySongs(emptyList(), existing))
    }
}
