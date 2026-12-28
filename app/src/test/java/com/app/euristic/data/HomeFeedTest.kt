package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HomeFeedTest {

    private fun song(id: String, artist: String = "Artist $id", title: String = "Song $id") =
        Song(id = id, title = title, artist = artist, durationMs = 200_000)

    private fun inputs(): HomeLocalInputs {
        val familiar = song("f1", "Jenny")
        val repeat = song("f2", "Jenny")
        val once = song("o1", "The 1975")
        return HomeLocalInputs(
            history = listOf(
                HistoryEntry(repeat, 3000, playCount = 9),
                HistoryEntry(familiar, 2000, playCount = 5),
                HistoryEntry(once, 1000, playCount = 1),
            ),
            favorites = listOf(familiar),
            local = listOf(song("l1", "Local Artist"), repeat),
            downloads = listOf(song("d1", "Download Artist")),
        )
    }

    @Test
    fun topArtistsRanksByPlaysAndFavorites() {
        assertEquals(listOf("Jenny", "The 1975"), HomeFeedLogic.topArtists(inputs()))
        assertEquals("f2", HomeFeedLogic.topSongOf(inputs(), "Jenny")?.id)
    }

    @Test
    fun tastePoolsAreRealAndDisjoint() {
        val pools = HomeFeedLogic.tastePools(inputs(), discoveries = listOf(song("k1", "New")))
        // Akrab: favourite + repeat plays; Baru: never played only.
        assertTrue(pools.familiar.map { it.id }.containsAll(listOf("f1", "f2")))
        assertEquals(listOf("l1", "d1", "k1"), pools.fresh.map { it.id })
        assertFalse(pools.fresh.any { it.id == "f2" })
        // Campur interleaves and never duplicates.
        assertEquals(pools.mixed.size, pools.mixed.distinctBy { it.id }.size)
        assertEquals("f1", pools.mixed.first().id)
    }

    @Test
    fun dailySeedIsStableWithinDayAndRotates() {
        val pool = (1..20).joinToString(",") { "song$it" }
        val day = LocalDate.of(2026, 12, 27)
        val first = HomeFeedLogic.dailySeedIndex(day, 20, pool)
        assertEquals(first, HomeFeedLogic.dailySeedIndex(day, 20, pool))
        val picks = (0..13).map {
            HomeFeedLogic.dailySeedIndex(day.plusDays(it.toLong()), 20, pool)
        }.toSet()
        assertTrue("seed should rotate across days", picks.size > 3)
        assertEquals(-1, HomeFeedLogic.dailySeedIndex(day, 0, pool))
    }

    @Test
    fun unknownSongsExcludeKnownAndPreferNewArtists() {
        val candidates = listOf(
            song("f1", "Jenny"),
            song("x1", "Jenny"),
            song("x2", "Brand New"),
        )
        val result = HomeFeedLogic.unknownSongs(candidates, inputs())
        assertEquals(listOf("x2", "x1"), result.map { it.id })
    }

    @Test
    fun coverRemixKeepsMarkedVersionsNeverOriginal() {
        val original = song("orig", "Jenny", "Matimuda")
        val candidates = listOf(
            original,
            song("c1", "Someone", "Matimuda (Acoustic Cover)"),
            song("c2", "DJ X", "Matimuda Remix"),
            song("c3", "Jenny", "Other Song"),
        )
        assertEquals(
            listOf("c1", "c2"),
            HomeFeedLogic.coverRemixSongs(candidates, original).map { it.id },
        )
    }

    @Test
    fun splitReleasesUsesServedYears() {
        fun entry(id: String, subtitle: String) =
            HomeEntry(id, "Title $id", subtitle, "", BrowseEntry.Kind.ALBUM)
        val (rilis, albums) = HomeFeedLogic.splitReleases(
            listOf(
                entry("a", "Jenny • Album • 2024"),
                entry("b", "Jenny • Single • 2026"),
                entry("c", "Jenny • Album • 2025"),
            ),
            currentYear = 2026,
        )
        assertEquals(listOf("b", "c"), rilis.map { it.id })
        assertEquals(listOf("a"), albums.map { it.id })
        // No years served: keep server order, invent nothing.
        val (r2, a2) = HomeFeedLogic.splitReleases(
            (1..8).map { entry("e$it", "Jenny") },
            currentYear = 2026,
        )
        assertEquals(6, r2.size)
        assertEquals(2, a2.size)
    }

    @Test
    fun classifyShelfByServedTitle() {
        assertEquals(
            HomeFeedLogic.ShelfKind.COVER,
            HomeFeedLogic.classifyShelf("Cover dan remix"),
        )
        assertEquals(
            HomeFeedLogic.ShelfKind.RELEASE,
            HomeFeedLogic.classifyShelf("New releases"),
        )
        assertEquals(
            HomeFeedLogic.ShelfKind.OTHER,
            HomeFeedLogic.classifyShelf("Mix lagu"),
        )
    }

    @Test
    fun shelfTitlesLocalizeKnownServerTitles() {
        fun key(title: String) = HomeFeedLogic.shelfTitle(title)?.key
        // The exact English leak from the 2026-12-28 verdict.
        assertEquals(HomeFeedLogic.ShelfTitleKey.SONG_MIXES, key("Song mixes"))
        assertEquals(
            HomeFeedLogic.ShelfTitleKey.TRENDING,
            key("Trending songs for you"),
        )
        assertEquals(
            HomeFeedLogic.ShelfTitleKey.LISTEN_TOGETHER,
            key("Listen together"),
        )
        // Cached shelves in another app language re-localize too.
        assertEquals(HomeFeedLogic.ShelfTitleKey.SONG_MIXES, key("Mix lagu"))
        assertEquals(HomeFeedLogic.ShelfTitleKey.LISTEN_TOGETHER, key("一起听"))
        assertEquals(
            HomeFeedLogic.ShelfTitleKey.COVERS_REMIXES,
            key("  Covers   and remixes "),
        )
        // Pattern titles keep the artist name, casing intact.
        val similar = HomeFeedLogic.shelfTitle("Similar to Jenny")
        assertEquals(HomeFeedLogic.ShelfTitleKey.SIMILAR_TO, similar?.key)
        assertEquals("Jenny", similar?.arg)
        val because = HomeFeedLogic.shelfTitle("Karena kamu mendengar Hindia")
        assertEquals(
            HomeFeedLogic.ShelfTitleKey.BECAUSE_YOU_LISTENED, because?.key,
        )
        assertEquals("Hindia", because?.arg)
        // Unknown / creator-named shelves pass through verbatim.
        assertNull(HomeFeedLogic.shelfTitle("berobat"))
        assertNull(HomeFeedLogic.shelfTitle(""))
        assertNull(HomeFeedLogic.shelfTitle("Similar to"))
    }

    @Test
    fun resumeCandidateOnlyWhenGenuinelyMidPlay() {
        val current = song("cur", "Jenny")
        val history = listOf(HistoryEntry(song("old", "Jenny"), 1000, 3))
        assertEquals(
            current to true,
            HomeFeedLogic.resumeCandidate(current, 96_000, 286_000, history),
        )
        // Near the end: fall back to most recent history, not a resume.
        val nearEnd = HomeFeedLogic.resumeCandidate(current, 280_000, 286_000, history)
        assertEquals("old", nearEnd?.first?.id)
        assertEquals(false, nearEnd?.second)
        assertNull(HomeFeedLogic.resumeCandidate(null, 0, 0, emptyList()))
    }

    @Test
    fun humanQueueSourceHidesInternalCodes() {
        assertEquals("Monster Karaoke", HomeFeedLogic.humanQueueSource("Monster Karaoke"))
        assertEquals("", HomeFeedLogic.humanQueueSource("listen_together"))
        assertEquals("", HomeFeedLogic.humanQueueSource(""))
    }

    @Test
    fun resizedArtworkUrlDownsamplesYouTubeThumbnails() {
        assertEquals(
            "https://i.ytimg.com/vi/x/hqdefault.jpg=w384-h384",
            HomeFeedLogic.resizedArtworkUrl(
                "https://i.ytimg.com/vi/x/hqdefault.jpg=w544-h544", 384,
            ),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=s384",
            HomeFeedLogic.resizedArtworkUrl(
                "https://lh3.googleusercontent.com/abc=s1200", 384,
            ),
        )
        assertEquals(
            "https://example.com/cover.jpg",
            HomeFeedLogic.resizedArtworkUrl("https://example.com/cover.jpg", 384),
        )
    }

    @Test
    fun fixtureFeedIsFullyPopulated() {
        val fixture = HomeFeedFixture.build()
        assertTrue(fixture.feed.hasRemoteContent)
        assertTrue(fixture.feed.kenalan.isNotEmpty())
        assertTrue(fixture.feed.racikan.isNotEmpty())
        assertTrue(fixture.feed.rilis.isNotEmpty())
        assertTrue(fixture.feed.cover.isNotEmpty())
        assertTrue(fixture.feed.stations.isNotEmpty())
        assertTrue(fixture.feed.albums.isNotEmpty())
        assertTrue(fixture.feed.similar.isNotEmpty())
        assertTrue(fixture.inputs.playlists.size >= 2)
        assertTrue(fixture.inputs.history.isNotEmpty())
    }
}
