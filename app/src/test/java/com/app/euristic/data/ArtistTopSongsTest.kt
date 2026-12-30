package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verdict 2026-12-29 23:22: "Lagu teratas Raim Laode cuma 5 lagu".
 * The SONGS shelf really is 5; merging search + discography must
 * produce a realistic full list (>20), deduped, with durations.
 */
class ArtistTopSongsTest {

    private fun song(
        id: String,
        title: String,
        artist: String = "Raim Laode",
        durationMs: Long = 200_000,
        artistId: String = "UCraim",
        views: Long = 0,
    ) = Song(
        id = id, title = title, artist = artist,
        durationMs = durationMs, artistId = artistId, views = views,
    )

    @Test
    fun mergeShelfSearchDiscographyExceedsTwenty() {
        val shelf = listOf(
            song("s1", "Dunia Yang Nanti", durationMs = 0),
            song("s2", "iqro'"),
            song("s3", "Menari-nari"),
            song("s4", "Bersenja Gurau"),
            song("s5", "Lesung Pipi"),
        )
        val search = (1..12).map { song("q$it", "Lagu Cari $it") } +
            listOf(
                // Audio/video twin of a shelf song: must not duplicate,
                // but its duration fills the shelf row.
                song("qdup", "Dunia Yang Nanti (Official Audio)", durationMs = 203_000),
                // Another artist mentioning the name: excluded.
                song("qx", "Untuk Raim Laode", artist = "Orang Lain", artistId = "UClain"),
                // Collab credited to both: included.
                song("qcol", "Kolaborasi", artist = "Seseorang & Raim Laode", artistId = ""),
            )
        val discography = (1..14).map { song("d$it", "Lagu Album $it") } +
            listOf(song("ddup", "Lesung Pipi"))
        val merged = ArtistTopSongsLogic.merge(
            shelf, search, discography, "Raim Laode", "UCraim",
        )
        assertTrue("count=${merged.size}", merged.size > 20)
        assertEquals(merged.size, merged.distinctBy { it.id }.size)
        assertEquals(
            merged.size,
            merged.distinctBy {
                ArtistTopSongsLogic.titleKey(it.title)
            }.size,
        )
        // Shelf order (popularity) stays first.
        assertEquals("Dunia Yang Nanti", merged.first().title)
        assertEquals(203_000L, merged.first().durationMs)
        assertTrue(merged.all { it.durationMs > 0 })
        assertTrue(merged.none { it.id == "qx" })
        assertTrue(merged.any { it.id == "qcol" })
    }

    @Test
    fun belongsToUsesChannelIdWhenPresent() {
        assertTrue(
            ArtistTopSongsLogic.belongsTo(
                song("a", "X", artist = "Nama Lain", artistId = "UCraim"),
                "Raim Laode", "UCraim",
            ),
        )
        assertTrue(
            !ArtistTopSongsLogic.belongsTo(
                song("b", "X", artist = "Raim Laode", artistId = "UClain"),
                "Raim Laode", "UCraim",
            ),
        )
    }

    @Test
    fun artworkNeverPlaceholderWhenArtistArtworkExists() {
        val merged = ArtistTopSongsLogic.merge(
            shelf = listOf(song("s1", "Tanpa Sampul")),
            search = emptyList(),
            discography = listOf(
                song("d1", "Dari Album").copy(artworkUrl = "https://img/album.jpg"),
            ),
            artistName = "Raim Laode", artistId = "UCraim",
            artistArtworkUrl = "https://img/artist.jpg",
        )
        assertEquals("https://img/artist.jpg", merged[0].artworkUrl)
        assertEquals("https://img/album.jpg", merged[1].artworkUrl)
        assertTrue(merged.all { it.artworkUrl.isNotBlank() })
    }
}
