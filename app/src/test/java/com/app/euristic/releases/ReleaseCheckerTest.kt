package com.app.euristic.releases

import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.FollowedArtist
import com.app.euristic.data.InnerTube
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checker engine with fakes: baseline silence, one notification per
 * new release, dedupe across passes, permission-denied staying
 * pending, and one artist's failure not starving the rest.
 */
class ReleaseCheckerTest {

    private fun artistPage(browseId: String, latestId: String?): InnerTube.ArtistDetail =
        InnerTube.ArtistDetail(
            browseId = browseId,
            name = "Artist $browseId",
            artworkUrl = "",
            latestEntry = latestId?.let {
                BrowseEntry(it, "Release $it", "Single • 2026", "", BrowseEntry.Kind.ALBUM, "2026")
            },
        )

    private class Harness(
        initial: List<FollowedArtist>,
        val pages: MutableMap<String, InnerTube.ArtistDetail>,
        var notifyResult: Boolean = true,
    ) {
        val stored = initial.associateBy { it.browseId }.toMutableMap()
        val posted = mutableListOf<ReleaseCandidate>()
        var summaries = 0

        fun checker(): ReleaseChecker = ReleaseChecker(
            fetchArtist = { browseId ->
                pages[browseId] ?: throw IllegalStateException("fetch failed")
            },
            loadFollowed = { stored.values.toList() },
            saveFollowed = { artist -> stored[artist.browseId] = artist },
            notify = { _, candidate ->
                if (notifyResult) posted += candidate
                notifyResult
            },
            notifySummary = { summaries++ },
            nowMs = { 1_000L },
        )
    }

    private fun followed(
        browseId: String = "UC1",
        baselineSet: Boolean = true,
        lastSeen: String = "old1",
    ) = FollowedArtist(
        browseId = browseId,
        name = "Artist $browseId",
        lastSeenReleaseId = lastSeen,
        baselineSet = baselineSet,
    )

    @Test
    fun `baseline pass records silently, next new release notifies once`() = runBlocking {
        val harness = Harness(
            initial = listOf(followed(baselineSet = false, lastSeen = "")),
            pages = mutableMapOf("UC1" to artistPage("UC1", "rel1")),
        )
        val first = harness.checker().checkAll()
        assertEquals(1, first.baselined)
        assertTrue(harness.posted.isEmpty())
        assertEquals("rel1", harness.stored["UC1"]?.lastSeenReleaseId)
        assertTrue(harness.stored["UC1"]?.baselineSet == true)

        // Same catalogue again: still silent.
        harness.checker().checkAll()
        assertTrue(harness.posted.isEmpty())

        // A genuinely new release: exactly one notification, then dedupe.
        harness.pages["UC1"] = artistPage("UC1", "rel2")
        val third = harness.checker().checkAll()
        assertEquals(1, third.notified.size)
        assertEquals(listOf("rel2"), harness.posted.map { it.id })
        assertEquals("rel2", harness.stored["UC1"]?.lastNotifiedReleaseId)

        harness.checker().checkAll()
        assertEquals(1, harness.posted.size)
    }

    @Test
    fun `unposted release stays pending until permission granted`() = runBlocking {
        val harness = Harness(
            initial = listOf(followed()),
            pages = mutableMapOf("UC1" to artistPage("UC1", "rel2")),
            notifyResult = false,
        )
        val outcome = harness.checker().checkAll()
        assertEquals(1, outcome.unposted)
        assertTrue(outcome.notified.isEmpty())
        // State must not advance: the release is retried next pass.
        assertEquals("old1", harness.stored["UC1"]?.lastSeenReleaseId)
        assertEquals("", harness.stored["UC1"]?.lastNotifiedReleaseId)

        harness.notifyResult = true
        harness.checker().checkAll()
        assertEquals(listOf("rel2"), harness.posted.map { it.id })
    }

    @Test
    fun `one artist failure does not starve the rest`() = runBlocking {
        val harness = Harness(
            initial = listOf(followed("UCbad"), followed("UCgood")),
            pages = mutableMapOf("UCgood" to artistPage("UCgood", "rel9")),
        )
        val outcome = harness.checker().checkAll()
        assertEquals(2, outcome.checked)
        assertEquals(1, outcome.failures)
        assertEquals(listOf("rel9"), harness.posted.map { it.id })
        assertTrue(!outcome.allFailed)
    }

    @Test
    fun `all fetches failing reports allFailed for worker retry`() = runBlocking {
        val harness = Harness(
            initial = listOf(followed("UCbad")),
            pages = mutableMapOf(),
        )
        val outcome = harness.checker().checkAll()
        assertTrue(outcome.allFailed)
    }

    @Test
    fun `several new releases post a group summary`() = runBlocking {
        val harness = Harness(
            initial = listOf(followed("UC1"), followed("UC2")),
            pages = mutableMapOf(
                "UC1" to artistPage("UC1", "relA"),
                "UC2" to artistPage("UC2", "relB"),
            ),
        )
        val outcome = harness.checker().checkAll()
        assertEquals(2, outcome.notified.size)
        assertEquals(1, harness.summaries)
    }

    @Test
    fun `no candidate keeps baseline and records check time`() = runBlocking {
        val harness = Harness(
            initial = listOf(followed()),
            pages = mutableMapOf("UC1" to artistPage("UC1", null)),
        )
        val outcome = harness.checker().checkAll()
        assertTrue(outcome.notified.isEmpty())
        assertEquals("old1", harness.stored["UC1"]?.lastSeenReleaseId)
        assertEquals(1_000L, harness.stored["UC1"]?.lastCheckedAt)
    }
}
