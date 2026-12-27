package com.app.euristic.playback

import androidx.media3.common.Player
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoplayPolicyTest {

    private fun song(id: String, artist: String = "Artis $id", title: String = "Lagu $id") =
        Song(id = id, title = title, artist = artist)

    // ---- when to prefetch: queue end only, repeat respected ----

    @Test
    fun `prefetch only at queue end with repeat off and play intent`() {
        assertTrue(
            AutoplayPolicy.shouldPrefetch(
                enabled = true, repeatMode = Player.REPEAT_MODE_OFF,
                hasNext = false, playWhenReady = true, queueSize = 1,
            ),
        )
        // Toggle off: queue simply ends.
        assertFalse(
            AutoplayPolicy.shouldPrefetch(
                enabled = false, repeatMode = Player.REPEAT_MODE_OFF,
                hasNext = false, playWhenReady = true, queueSize = 1,
            ),
        )
        // Repeat one/all continue on their own; never fight or grow them.
        assertFalse(
            AutoplayPolicy.shouldPrefetch(
                enabled = true, repeatMode = Player.REPEAT_MODE_ONE,
                hasNext = false, playWhenReady = true, queueSize = 1,
            ),
        )
        assertFalse(
            AutoplayPolicy.shouldPrefetch(
                enabled = true, repeatMode = Player.REPEAT_MODE_ALL,
                hasNext = false, playWhenReady = true, queueSize = 3,
            ),
        )
        // Still has a next song, or paused/restored: no fetch yet.
        assertFalse(
            AutoplayPolicy.shouldPrefetch(
                enabled = true, repeatMode = Player.REPEAT_MODE_OFF,
                hasNext = true, playWhenReady = true, queueSize = 3,
            ),
        )
        assertFalse(
            AutoplayPolicy.shouldPrefetch(
                enabled = true, repeatMode = Player.REPEAT_MODE_OFF,
                hasNext = false, playWhenReady = false, queueSize = 1,
            ),
        )
        assertFalse(
            AutoplayPolicy.shouldPrefetch(
                enabled = true, repeatMode = Player.REPEAT_MODE_OFF,
                hasNext = false, playWhenReady = true, queueSize = 0,
            ),
        )
    }

    @Test
    fun `repeat prunes only unplayed recommendations`() {
        val queue = listOf(
            song("a").copy(isRecommended = true), // already played
            song("b"), // current
            song("c").copy(isRecommended = true),
            song("d"), // user-queued after recommendations
            song("e").copy(isRecommended = true),
        )
        assertEquals(
            listOf(2, 4),
            AutoplayPolicy.pruneIndices(queue, currentIndex = 1, Player.REPEAT_MODE_ALL),
        )
        assertEquals(
            listOf(2, 4),
            AutoplayPolicy.pruneIndices(queue, currentIndex = 1, Player.REPEAT_MODE_ONE),
        )
        assertEquals(
            emptyList<Int>(),
            AutoplayPolicy.pruneIndices(queue, currentIndex = 1, Player.REPEAT_MODE_OFF),
        )
    }

    // ---- candidate filtering: no immediate repeats ----

    @Test
    fun `pick excludes seed recent queued duplicates and local`() {
        val seed = song("seed", artist = "Seed Artist")
        val queue = listOf(song("q1"), seed)
        val candidates = listOf(
            seed,
            song("recent1"),
            song("q1"),
            song("fresh1"),
            song("fresh1"), // duplicate id
            song("local1").copy(source = SongSource.LOCAL, localUri = "content://x"),
            song("fresh2"),
        )
        val picked = AutoplayPolicy.pick(
            candidates, seed, queue, currentIndex = 1,
            recentIds = listOf("q1", "recent1", "seed"),
        )
        assertEquals(listOf("fresh1", "fresh2"), picked.map { it.id })
    }

    @Test
    fun `pick relaxes instead of dying when radio only has recent songs`() {
        val seed = song("seed")
        val queue = listOf(song("old1"), song("old2"), seed)
        val candidates = listOf(song("old1"), song("old2"), seed)
        // old1/old2 are in the recent window and the queue history, but
        // neither is upcoming or in the last three played... old2 is:
        // recent = [old1, x, y, old2, seed], last three = y, old2, seed.
        val picked = AutoplayPolicy.pick(
            candidates, seed, queue, currentIndex = 2,
            recentIds = listOf("old1", "x", "y", "old2", "seed"),
        )
        assertEquals(listOf("old1"), picked.map { it.id })
    }

    @Test
    fun `pick respects batch limit`() {
        val seed = song("seed")
        val candidates = (1..30).map { song("c$it") }
        val picked = AutoplayPolicy.pick(
            candidates, seed, listOf(seed), currentIndex = 0, recentIds = listOf("seed"),
        )
        assertEquals(AutoplayPolicy.BATCH_SIZE, picked.size)
        assertEquals(picked.size, picked.distinctBy { it.id }.size)
    }

    // ---- signal ranking: theme/artist coherence, not random ----

    @Test
    fun `pick boosts seed and queue artists over plain radio order`() {
        val seed = song("seed", artist = "Dewa")
        val queue = listOf(
            song("q1", artist = "Sheila"),
            song("q2", artist = "Sheila"),
            seed,
        )
        val candidates = listOf(
            song("plain1", artist = "Lain"),
            song("plain2", artist = "Beda"),
            song("queueArtist", artist = "Sheila"),
            song("seedArtist", artist = "Dewa"),
        )
        val picked = AutoplayPolicy.pick(
            candidates, seed, queue, currentIndex = 2,
            recentIds = listOf("q1", "q2", "seed"), limit = 2,
        )
        // Seed artist (+6) and dominant queue artist (+4) beat radio order.
        assertEquals(listOf("seedArtist", "queueArtist"), picked.map { it.id })
    }

    @Test
    fun `pick spreads artists instead of filling batch with one artist`() {
        val seed = song("seed", artist = "Dewa")
        val candidates = listOf(
            song("dewa1", artist = "Dewa"),
            song("dewa2", artist = "Dewa"),
            song("dewa3", artist = "Dewa"),
            song("other1", artist = "Sheila"),
            song("other2", artist = "Padi"),
        )
        val picked = AutoplayPolicy.pick(
            candidates, seed, listOf(seed), currentIndex = 0,
            recentIds = listOf("seed"), limit = 3,
        )
        assertEquals("dewa1", picked[0].id)
        assertTrue(picked.count { it.artist == "Dewa" } < 3)
        assertTrue(picked.any { it.artist == "Sheila" })
    }

    @Test
    fun `pick is deterministic for same signals`() {
        val seed = song("seed", artist = "Dewa")
        val queue = listOf(song("q1", artist = "Sheila"), seed)
        val candidates = (1..15).map { song("c$it", artist = "Artis ${it % 4}") }
        val first = AutoplayPolicy.pick(candidates, seed, queue, 1, listOf("seed"))
        val second = AutoplayPolicy.pick(candidates, seed, queue, 1, listOf("seed"))
        assertEquals(first.map { it.id }, second.map { it.id })
    }

    @Test
    fun `queue theme tokens boost matching candidates`() {
        val seed = song("seed", artist = "Dewa")
        val candidates = listOf(
            song("plain", artist = "Lain", title = "Biasa Saja"),
            song("themed", artist = "Beda", title = "Galau Di Malam Hari"),
        )
        val picked = AutoplayPolicy.pick(
            candidates, seed, listOf(seed), currentIndex = 0,
            recentIds = listOf("seed"), queueSource = "Playlist Galau", limit = 1,
        )
        assertEquals(listOf("themed"), picked.map { it.id })
    }

    // ---- fallback queries + reason ----

    @Test
    fun `fallback queries use artist theme and dominant queue artist`() {
        val seed = song("seed", artist = "Dewa")
        val queue = listOf(
            song("q1", artist = "Sheila"),
            song("q2", artist = "Sheila"),
            song("q3", artist = "Dewa"),
            seed,
        )
        assertEquals(
            listOf("Dewa", "Dewa Playlist Galau", "Sheila"),
            AutoplayPolicy.fallbackQueries(seed, "Playlist Galau", queue),
        )
        // Internal source codes are not a theme.
        assertEquals(
            listOf("Dewa", "Sheila"),
            AutoplayPolicy.fallbackQueries(seed, "listen_together", queue),
        )
        assertEquals("Sheila", AutoplayPolicy.dominantArtist(queue, excluding = "Dewa"))
    }

    @Test
    fun `reason seed is the played song title`() {
        assertEquals(
            "Kangen",
            AutoplayPolicy.reasonSeed(song("seed", artist = "Dewa", title = "Kangen")),
        )
        assertEquals(
            "Dewa",
            AutoplayPolicy.reasonSeed(song("seed", artist = "Dewa", title = " ")),
        )
    }

    @Test
    fun `recommendation mark survives persisted queue round trip`() {
        val persisted = PersistedQueue(
            songs = listOf(
                song("a"),
                song("b").copy(isRecommended = true, recommendationSeed = "Lagu a"),
            ),
            index = 0,
        )
        val back = PersistedQueue.fromJson(persisted.toJson())
            ?: throw AssertionError("parse failed")
        assertFalse(back.songs[0].isRecommended)
        assertTrue(back.songs[1].isRecommended)
        assertEquals("Lagu a", back.songs[1].recommendationSeed)
    }
}
