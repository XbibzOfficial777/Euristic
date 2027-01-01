package com.app.euristic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

/**
 * Auto-sync decisions + provider payload mapping (verdict 18:22).
 * Pure JVM: no Android, no network.
 */
class AccountSyncTest {

    private fun song(id: String) = Song(id = id, title = "Song $id", artist = "Artist")

    // ---- trigger decision ----

    @Test
    fun `auto sync runs when connected and never synced or stale`() {
        val now = 100L * SYNC_STALE_MS
        assertTrue(shouldAutoSync(connected = true, lastSyncAt = 0L, now = now))
        assertTrue(
            shouldAutoSync(connected = true, lastSyncAt = now - SYNC_STALE_MS - 1, now = now),
        )
        assertFalse(
            shouldAutoSync(connected = true, lastSyncAt = now - SYNC_STALE_MS + 1, now = now),
        )
        assertFalse(shouldAutoSync(connected = true, lastSyncAt = now, now = now))
    }

    @Test
    fun `manual force syncs even when fresh but never when disconnected`() {
        val now = 100L * SYNC_STALE_MS
        assertTrue(
            shouldAutoSync(connected = true, lastSyncAt = now, now = now, force = true),
        )
        assertFalse(shouldAutoSync(connected = false, lastSyncAt = 0L, now = now))
        assertFalse(
            shouldAutoSync(connected = false, lastSyncAt = 0L, now = now, force = true),
        )
    }

    @Test
    fun `clock moved backwards does not suppress sync forever`() {
        val now = 100L * SYNC_STALE_MS
        assertTrue(
            shouldAutoSync(
                connected = true,
                lastSyncAt = now + SYNC_STALE_MS + 1,
                now = now,
            ),
        )
    }

    // ---- YouTube id mapping ----

    @Test
    fun `youtube browse ids normalize to source playlist ids`() {
        assertEquals("PLabc123", youtubeSourcePlaylistId("VLPLabc123"))
        assertEquals("PLabc123", youtubeSourcePlaylistId("PLabc123"))
        assertEquals("LM", youtubeSourcePlaylistId("VLLM"))
        assertEquals("OLAK5uy_abc", youtubeSourcePlaylistId("VLOLAK5uy_abc"))
        // Library shelves and radio are not user playlists.
        assertEquals("", youtubeSourcePlaylistId("FEmusic_liked_playlists"))
        assertEquals("", youtubeSourcePlaylistId("RDAMVMxyz"))
        assertEquals("", youtubeSourcePlaylistId(""))
        assertEquals("", youtubeSourcePlaylistId("  "))
    }

    @Test
    fun `liked playlist detection`() {
        assertTrue(isYoutubeLikedPlaylistId("LM"))
        assertTrue(isYoutubeLikedPlaylistId("VLLM"))
        assertFalse(isYoutubeLikedPlaylistId("PLabc"))
    }

    // ---- favorites merge ----

    @Test
    fun `favorites merge keeps local order and appends new liked only`() {
        val existing = listOf(song("a"), song("b"))
        val liked = listOf(song("b"), song("c"), song("c"), song("d"))
        assertEquals(
            listOf("a", "b", "c", "d"),
            mergeFavorites(existing, liked).map { it.id },
        )
        assertEquals(existing, mergeFavorites(existing, emptyList()))
        assertEquals(
            listOf("x"),
            mergeFavorites(emptyList(), listOf(song("x"), song("x"))).map { it.id },
        )
    }

    // ---- Apple parsing ----

    @Test
    fun `apple playlists and tracks pages parse`() {
        val playlists = JSONObject(
            """
            {"data":[
              {"id":"p.abc","attributes":{"name":"Pustaka Saya"}},
              {"id":"","attributes":{"name":"skip"}}
            ],"next":"/v1/me/library/playlists?offset=100"}
            """.trimIndent(),
        )
        val (refs, next) = parseApplePlaylistsPage(playlists)
        assertEquals(listOf("p.abc"), refs.map { it.id })
        assertEquals("Pustaka Saya", refs[0].name)
        assertEquals(
            "https://amp-api.music.apple.com/v1/me/library/playlists?offset=100",
            next,
        )

        val tracksJson = JSONObject(
            """
            {"data":[
              {"id":"i.1","attributes":{"name":"Lagu","artistName":"Artis",
                "albumName":"Album","durationInMillis":180000,"isrc":"IDYYY1234567"}},
              {"id":"i.2","attributes":{"artistName":"Tanpa Judul"}}
            ]}
            """.trimIndent(),
        )
        val (tracks, trackNext) = parseAppleTracksPage(tracksJson)
        assertEquals(1, tracks.size)
        assertEquals("Lagu", tracks[0].title)
        assertEquals(180_000L, tracks[0].durationMs)
        assertEquals(null, trackNext)
    }

    @Test
    fun `apple media user token extraction`() {
        assertEquals(
            "tok123",
            appleMediaUserToken("itspod=x; media-user-token=tok123; myacinfo=y"),
        )
        assertEquals(null, appleMediaUserToken("itspod=x"))
        assertEquals(null, appleMediaUserToken(null))
        assertEquals(null, appleMediaUserToken("media-user-token="))
    }

    // ---- followed-artist notification sync ----

    @Test
    fun `same artist from both providers is followed once`() {
        val existing = listOf(FollowedArtist("UC1", "Raim Laode"))
        val incoming = listOf(
            FollowedArtist("UC1", "Raim Laode"), // same browseId (YouTube)
            FollowedArtist("UC9", "raim  laode"), // same name (Apple-resolved)
            FollowedArtist("UC2", "The Jansen"),
            FollowedArtist("UC3", "THE JANSEN"), // duplicate within batch
            FollowedArtist("", "No Id"),
        )
        val fresh = newFollowedArtists(existing, incoming)
        assertEquals(listOf("UC2"), fresh.map { it.browseId })
    }

    @Test
    fun `artist name normalization strips diacritics and punctuation`() {
        assertEquals("beyonce", normalizedArtistName("Beyoncé"))
        assertEquals("ac dc", normalizedArtistName("AC/DC"))
    }

    @Test
    fun `apple artists page parses names and next`() {
        val json = JSONObject(
            """{"data":[{"id":"1","attributes":{"name":"Raim Laode"}},
            {"id":"2","attributes":{"name":""}}],"next":"/v1/me/library/artists?offset=100"}""",
        )
        val (names, next) = parseAppleArtistsPage(json)
        assertEquals(listOf("Raim Laode"), names)
        assertEquals(
            "https://amp-api.music.apple.com/v1/me/library/artists?offset=100",
            next,
        )
    }

    // ---- error mapping ----

    @Test
    fun `sync errors map to stable ui codes`() {
        assertEquals("login_expired", syncErrorCode(InnerTubeException("login_expired")))
        assertEquals("login_expired", syncErrorCode(InnerTubeException("login_required")))
        assertEquals(
            "rate_limited",
            syncErrorCode(InnerTubeException("innertube_rate_limited")),
        )
        assertEquals("offline", syncErrorCode(UnknownHostException("x")))
        assertEquals(
            "apple_needs_developer_token",
            syncErrorCode(SyncUnavailableException("apple_needs_developer_token")),
        )
        assertEquals("login_expired", syncHttpErrorCode(401))
        assertEquals("forbidden", syncHttpErrorCode(403))
        assertEquals("rate_limited", syncHttpErrorCode(429))
        assertEquals("generic", syncHttpErrorCode(500))
    }
}
