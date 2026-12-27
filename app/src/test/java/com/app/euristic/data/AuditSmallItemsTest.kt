package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit #11 (cache throttle), #14 (playlist batch), #17 (search history). */
class AuditSmallItemsTest {

    // ---- #11 cache enforcement throttle ----

    @Test
    fun `automatic enforcement is throttled, forced always runs`() {
        val now = 1_000_000L
        assertTrue(CacheEnforcePolicy.shouldEnforce(0L, now, force = false))
        assertFalse(CacheEnforcePolicy.shouldEnforce(now - 1_000, now, force = false))
        assertTrue(
            CacheEnforcePolicy.shouldEnforce(
                now - CacheEnforcePolicy.MIN_INTERVAL_MS, now, force = false,
            ),
        )
        assertTrue(CacheEnforcePolicy.shouldEnforce(now - 1_000, now, force = true))
    }

    // ---- #14 playlist download/remove planning ----

    private fun song(id: String, source: SongSource = SongSource.YOUTUBE) =
        Song(id = id, title = id, artist = "a", source = source)

    @Test
    fun `eligible skips downloaded local and duplicates`() {
        val songs = listOf(
            song("a"), song("b"), song("a"),
            song("local:1", SongSource.LOCAL),
            song("c", SongSource.DOWNLOAD),
            song("d"),
        )
        val eligible = PlaylistDownloadPolicy.eligible(songs, setOf("b", "c"))
        assertEquals(listOf("a", "d"), eligible.map { it.id })
    }

    @Test
    fun `removable is the downloaded subset deduped`() {
        val songs = listOf(song("a"), song("b"), song("b"), song("c"))
        assertEquals(
            listOf("b"),
            PlaylistDownloadPolicy.removable(songs, setOf("b")).map { it.id },
        )
        assertTrue(PlaylistDownloadPolicy.removable(songs, emptySet()).isEmpty())
        assertTrue(
            PlaylistDownloadPolicy.eligible(songs, setOf("a", "b", "c")).isEmpty(),
        )
    }

    // ---- #17 search history ----

    @Test
    fun `history records newest first with case-insensitive dedupe`() {
        var history = emptyList<String>()
        history = SearchHistoryPolicy.record(history, "  Coldplay   Yellow ")
        history = SearchHistoryPolicy.record(history, "adele")
        history = SearchHistoryPolicy.record(history, "coldplay yellow")
        assertEquals(listOf("coldplay yellow", "adele"), history)
    }

    @Test
    fun `history ignores fragments and caps length`() {
        assertNull(SearchHistoryPolicy.normalize("a"))
        assertNull(SearchHistoryPolicy.normalize("   "))
        assertNull(SearchHistoryPolicy.normalize("x".repeat(81)))
        var history = emptyList<String>()
        repeat(30) { history = SearchHistoryPolicy.record(history, "query $it") }
        assertEquals(SearchHistoryPolicy.MAX_ENTRIES, history.size)
        assertEquals("query 29", history.first())
    }

    @Test
    fun `history encode decode round trips and survives garbage`() {
        val history = listOf("coldplay", "Adele — Hello")
        assertEquals(history, SearchHistoryPolicy.decode(SearchHistoryPolicy.encode(history)))
        assertTrue(SearchHistoryPolicy.decode("not json").isEmpty())
        assertTrue(SearchHistoryPolicy.decode(null).isEmpty())
        assertEquals(
            listOf("adele"),
            SearchHistoryPolicy.remove(listOf("Coldplay", "adele"), "coldplay"),
        )
    }
}
