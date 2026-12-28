package com.app.euristic.releases

import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.DataSaverMode
import com.app.euristic.data.FollowedArtist
import com.app.euristic.data.InnerTube
import com.app.euristic.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * New-release pure logic: candidate extraction, served-type labelling,
 * baseline/dedupe decisions, and the scheduling/network policy.
 */
class ReleaseLogicTest {

    private fun entry(
        id: String,
        title: String = id,
        subtitle: String = "",
        year: String = "",
    ) = BrowseEntry(id, title, subtitle, "", BrowseEntry.Kind.ALBUM, year)

    private fun detail(
        latestEntry: BrowseEntry? = null,
        latestSong: Song? = null,
        albums: List<BrowseEntry> = emptyList(),
        singles: List<BrowseEntry> = emptyList(),
    ) = InnerTube.ArtistDetail(
        browseId = "UCartist",
        name = "La Tasya",
        artworkUrl = "https://example.com/artist.jpg",
        albums = albums,
        singles = singles,
        latestSong = latestSong,
        latestEntry = latestEntry,
    )

    private fun followed(
        baselineSet: Boolean = true,
        lastSeen: String = "old1",
        lastNotified: String = "",
    ) = FollowedArtist(
        browseId = "UCartist",
        name = "La Tasya",
        lastSeenReleaseId = lastSeen,
        lastNotifiedReleaseId = lastNotified,
        baselineSet = baselineSet,
    )

    // ---- candidate extraction ----

    @Test
    fun `latest entry wins and carries served single type`() {
        val candidate = ReleaseLogic.candidateOf(
            detail(
                latestEntry = entry(
                    "MPREnew", "Roso Atiku (feat. Fafa Vadesta)",
                    subtitle = "Single • 2026", year = "2026",
                ),
                latestSong = Song(id = "vid1", title = "Other", artist = "La Tasya"),
            ),
        )
        assertEquals("MPREnew", candidate?.id)
        assertEquals("Roso Atiku (feat. Fafa Vadesta)", candidate?.title)
        assertEquals(ReleaseType.SINGLE, candidate?.type)
        assertEquals(ReleaseKind.ENTRY, candidate?.kind)
    }

    @Test
    fun `latest song is a song candidate with unknown type`() {
        val candidate = ReleaseLogic.candidateOf(
            detail(latestSong = Song(id = "vid9", title = "Baru", artist = "La Tasya")),
        )
        assertEquals("vid9", candidate?.id)
        assertEquals(ReleaseKind.SONG, candidate?.kind)
        // No served type label: never invent "Single".
        assertEquals(ReleaseType.UNKNOWN, candidate?.type)
    }

    @Test
    fun `discography fallback picks newest dated release`() {
        val candidate = ReleaseLogic.candidateOf(
            detail(
                albums = listOf(
                    entry("alb2024", subtitle = "Album • 2024", year = "2024"),
                    entry("alb2026", subtitle = "Album • 2026", year = "2026"),
                ),
                singles = listOf(
                    entry("sin2025", subtitle = "Single • 2025", year = "2025"),
                ),
            ),
        )
        assertEquals("alb2026", candidate?.id)
        assertEquals(ReleaseType.ALBUM, candidate?.type)
    }

    @Test
    fun `no served release means no candidate`() {
        assertNull(ReleaseLogic.candidateOf(detail()))
    }

    // ---- type labelling from served data only ----

    @Test
    fun `type comes from subtitle tokens in all app languages`() {
        assertEquals(ReleaseType.SINGLE, ReleaseLogic.typeFromSubtitle("Single • 2026"))
        assertEquals(ReleaseType.SINGLE, ReleaseLogic.typeFromSubtitle("Singel • 2026"))
        assertEquals(ReleaseType.SINGLE, ReleaseLogic.typeFromSubtitle("单曲 • 2026"))
        assertEquals(ReleaseType.EP, ReleaseLogic.typeFromSubtitle("EP • 2026"))
        assertEquals(ReleaseType.ALBUM, ReleaseLogic.typeFromSubtitle("Album • 2026"))
        assertEquals(ReleaseType.ALBUM, ReleaseLogic.typeFromSubtitle("专辑 • 2026"))
        assertEquals(
            ReleaseType.SINGLE,
            ReleaseLogic.typeFromSubtitle("La Tasya • Single • 2026"),
        )
    }

    @Test
    fun `subtitle without a type token proves nothing`() {
        assertNull(ReleaseLogic.typeFromSubtitle("2026"))
        assertNull(ReleaseLogic.typeFromSubtitle("La Tasya"))
        assertNull(ReleaseLogic.typeFromSubtitle(""))
        // A title word must not leak into the type: only exact tokens.
        assertNull(ReleaseLogic.typeFromSubtitle("Singlehanded • 2026"))
    }

    @Test
    fun `albums shelf membership labels album, singles shelf does not guess`() {
        val album = entry("alb1", subtitle = "2026", year = "2026")
        val singleOrEp = entry("sin1", subtitle = "2026", year = "2026")
        val page = detail(albums = listOf(album), singles = listOf(singleOrEp))
        assertEquals(ReleaseType.ALBUM, ReleaseLogic.typeOf(album, page))
        assertEquals(ReleaseType.UNKNOWN, ReleaseLogic.typeOf(singleOrEp, page))
    }

    // ---- baseline / dedupe decisions ----

    @Test
    fun `first sighting baselines without notifying`() {
        val candidate = ReleaseCandidate("new1", "Baru", "La Tasya")
        val decision = ReleaseLogic.decide(followed(baselineSet = false, lastSeen = ""), candidate)
        assertTrue(decision is ReleaseLogic.Decision.Baseline)
    }

    @Test
    fun `same release as baseline never notifies`() {
        val candidate = ReleaseCandidate("old1", "Lama", "La Tasya")
        val decision = ReleaseLogic.decide(followed(), candidate)
        assertTrue(decision is ReleaseLogic.Decision.AlreadySeen)
    }

    @Test
    fun `already notified release never re-notifies`() {
        val candidate = ReleaseCandidate("new1", "Baru", "La Tasya")
        val decision = ReleaseLogic.decide(
            followed(lastSeen = "old1", lastNotified = "new1"), candidate,
        )
        assertTrue(decision is ReleaseLogic.Decision.AlreadySeen)
    }

    @Test
    fun `genuinely new release notifies`() {
        val candidate = ReleaseCandidate("new1", "Baru", "La Tasya")
        val decision = ReleaseLogic.decide(followed(), candidate)
        assertTrue(decision is ReleaseLogic.Decision.Notify)
    }

    @Test
    fun `artist with no release at follow time notifies first release`() {
        // Baseline captured while the artist had nothing: lastSeen is
        // blank but baselineSet, so the first real release announces.
        val candidate = ReleaseCandidate("first1", "Debut", "La Tasya")
        val decision = ReleaseLogic.decide(followed(lastSeen = ""), candidate)
        assertTrue(decision is ReleaseLogic.Decision.Notify)
    }

    @Test
    fun `missing candidate keeps state`() {
        assertEquals(
            ReleaseLogic.Decision.NoCandidate,
            ReleaseLogic.decide(followed(), null),
        )
    }

    // ---- deep link ----

    @Test
    fun `deep link carries release identity and autoplay`() {
        val candidate = ReleaseCandidate(
            id = "MPREnew",
            title = "Roso Atiku (feat. Fafa Vadesta)",
            artistName = "La Tasya",
            artworkUrl = "https://example.com/a.jpg",
            type = ReleaseType.SINGLE,
            year = "2026",
        )
        val link = candidate.deepLink(autoplay = true)
        assertTrue(link.startsWith("euristic://release/MPREnew?"))
        assertTrue(link.contains("kind=entry"))
        assertTrue(link.contains("type=single"))
        assertTrue(link.contains("autoplay=1"))
        assertFalse(candidate.deepLink().contains("autoplay"))
    }

    // ---- scheduling / network policy ----

    @Test
    fun `work exists only when enabled and following someone`() {
        assertEquals(
            ReleaseWorkAction.SCHEDULE,
            ReleaseSchedulePolicy.action(notificationsEnabled = true, followedCount = 1),
        )
        assertEquals(
            ReleaseWorkAction.CANCEL,
            ReleaseSchedulePolicy.action(notificationsEnabled = true, followedCount = 0),
        )
        assertEquals(
            ReleaseWorkAction.CANCEL,
            ReleaseSchedulePolicy.action(notificationsEnabled = false, followedCount = 3),
        )
        assertEquals(
            ReleaseWorkAction.CANCEL,
            ReleaseSchedulePolicy.action(notificationsEnabled = false, followedCount = 0),
        )
    }

    @Test
    fun `data saver on defers check to unmetered, auto and off do not`() {
        assertTrue(ReleaseSchedulePolicy.requiresUnmetered(DataSaverMode.ON))
        assertFalse(ReleaseSchedulePolicy.requiresUnmetered(DataSaverMode.AUTO))
        assertFalse(ReleaseSchedulePolicy.requiresUnmetered(DataSaverMode.OFF))
    }

    @Test
    fun `artwork honours wifi-only and data saver, notification still posts`() {
        // Wi-Fi-only downloads + cellular: no artwork download.
        assertFalse(
            ReleaseSchedulePolicy.shouldFetchArtwork(
                DataSaverMode.OFF, metered = true, downloadWifiOnly = true, onWifi = false,
            ),
        )
        // Wi-Fi-only + on Wi-Fi: artwork fine.
        assertTrue(
            ReleaseSchedulePolicy.shouldFetchArtwork(
                DataSaverMode.OFF, metered = false, downloadWifiOnly = true, onWifi = true,
            ),
        )
        // Data saver AUTO on metered: skip artwork.
        assertFalse(
            ReleaseSchedulePolicy.shouldFetchArtwork(
                DataSaverMode.AUTO, metered = true, downloadWifiOnly = false, onWifi = false,
            ),
        )
        // Data saver AUTO on unmetered: artwork fine.
        assertTrue(
            ReleaseSchedulePolicy.shouldFetchArtwork(
                DataSaverMode.AUTO, metered = false, downloadWifiOnly = false, onWifi = false,
            ),
        )
        // Data saver ON but unmetered Wi-Fi: artwork fine.
        assertTrue(
            ReleaseSchedulePolicy.shouldFetchArtwork(
                DataSaverMode.ON, metered = false, downloadWifiOnly = false, onWifi = true,
            ),
        )
    }
}
