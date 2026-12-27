package com.app.euristic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source mapping + re-import dedupe + schema v2 defaults for imported
 * playlists (TASK G). All pure JVM: no Android, no network, no Room open.
 */
class ImportedPlaylistTest {

    private val importer = PlaylistImporter(InnerTube({ null }, { null }))

    private fun song(id: String) = Song(id = id, title = "Song $id", artist = "Artist")

    // ---- external id extraction (parser -> ImportPreview) ----

    @Test
    fun `extractSourcePlaylistId reads spotify youtube and apple ids`() {
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            importer.extractSourcePlaylistId(
                "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc",
            ),
        )
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            importer.extractSourcePlaylistId("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertEquals(
            "PLabc123_-XYZ",
            importer.extractSourcePlaylistId(
                "https://music.youtube.com/playlist?list=PLabc123_-XYZ",
            ),
        )
        assertEquals(
            "pl.u-abc123",
            importer.extractSourcePlaylistId(
                "https://music.apple.com/id/playlist/top-hits/pl.u-abc123",
            ),
        )
        assertEquals(
            "pl.1234567890",
            importer.extractSourcePlaylistId(
                "https://music.apple.com/us/playlist/today/pl.1234567890?l=en",
            ),
        )
    }

    @Test
    fun `extractSourcePlaylistId is blank when the link carries no id`() {
        // spotify.link short links only reveal the id after resolving;
        // fetchImport returns it then, extraction alone must not invent one.
        assertEquals("", importer.extractSourcePlaylistId("https://spotify.link/abc123"))
        assertEquals("", importer.extractSourcePlaylistId("https://example.com/playlist/1"))
        assertEquals("", importer.extractSourcePlaylistId(""))
    }

    // ---- origin mapping ----

    @Test
    fun `origin mapping is canonical and accepts legacy aliases`() {
        assertEquals("SPOTIFY", ImportSource.SPOTIFY.toOrigin())
        assertEquals("APPLE", ImportSource.APPLE.toOrigin())
        assertEquals("YOUTUBE", ImportSource.YOUTUBE.toOrigin())
        assertEquals("", ImportSource.UNKNOWN.toOrigin())

        assertEquals(ImportSource.SPOTIFY, playlistOriginSource("spotify"))
        assertEquals(ImportSource.APPLE, playlistOriginSource("APPLE_MUSIC"))
        assertEquals(ImportSource.YOUTUBE, playlistOriginSource("YOUTUBE_MUSIC"))
        assertEquals(ImportSource.YOUTUBE, playlistOriginSource("YTMUSIC"))
        assertNull(playlistOriginSource(""))
        assertNull(playlistOriginSource("queue"))
        assertNull(playlistOriginSource("local"))
    }

    // ---- dedupe / upsert ----

    @Test
    fun `first import creates and re-import updates in place`() {
        val first = upsertImportedPlaylist(
            existing = emptyList(),
            name = "Mix",
            songs = listOf(song("a"), song("b"), song("a")),
            origin = "SPOTIFY",
            sourcePlaylistId = "sp1",
            now = 1_000L,
            createId = { "pl_new" },
        )
        assertFalse(first.updated)
        assertEquals(1, first.playlists.size)
        assertEquals(listOf("a", "b"), first.playlist.songs.map { it.id })
        assertEquals("sp1", first.playlist.sourcePlaylistId)
        assertEquals(1_000L, first.playlist.lastSyncedAt)

        val second = upsertImportedPlaylist(
            existing = first.playlists,
            name = "Mix renamed upstream",
            songs = listOf(song("b"), song("c")),
            origin = "spotify",
            sourcePlaylistId = "sp1",
            now = 2_000L,
            createId = { "pl_other" },
        )
        assertTrue(second.updated)
        assertEquals(1, second.playlists.size)
        // Local identity + creation time survive; content + sync refresh.
        assertEquals("pl_new", second.playlist.id)
        assertEquals(1_000L, second.playlist.createdAt)
        assertEquals("Mix renamed upstream", second.playlist.name)
        assertEquals(listOf("b", "c"), second.playlist.songs.map { it.id })
        assertEquals("SPOTIFY", second.playlist.origin)
        assertEquals(2_000L, second.playlist.lastSyncedAt)
    }

    @Test
    fun `update keeps list position and badge origin for legacy alias`() {
        val legacy = Playlist(
            id = "pl_old", name = "Old", songs = listOf(song("a")),
            createdAt = 10L, origin = "YOUTUBE_MUSIC", sourcePlaylistId = "PL1",
            lastSyncedAt = 20L,
        )
        val local = Playlist(id = "pl_local", name = "Local", createdAt = 30L)
        val result = upsertImportedPlaylist(
            existing = listOf(local, legacy),
            name = "Old",
            songs = listOf(song("a"), song("d")),
            origin = "YOUTUBE",
            sourcePlaylistId = "PL1",
            now = 40L,
            createId = { "pl_new" },
        )
        assertTrue(result.updated)
        assertEquals(listOf("pl_local", "pl_old"), result.playlists.map { it.id })
        assertEquals("YOUTUBE", result.playlist.origin)
        assertEquals(40L, result.playlist.lastSyncedAt)
    }

    @Test
    fun `blank external id and local playlists never merge by name`() {
        val legacyImport = Playlist(
            id = "pl_legacy", name = "Mix", createdAt = 10L, origin = "SPOTIFY",
        )
        val local = Playlist(id = "pl_local", name = "Mix", createdAt = 20L)
        val result = upsertImportedPlaylist(
            existing = listOf(local, legacyImport),
            name = "Mix",
            songs = listOf(song("a")),
            origin = "SPOTIFY",
            sourcePlaylistId = "sp1",
            now = 30L,
            createId = { "pl_new" },
        )
        assertFalse(result.updated)
        assertEquals(3, result.playlists.size)
        assertEquals("pl_new", result.playlists.first().id)
    }

    @Test
    fun `same external id on different sources stays separate`() {
        val spotify = Playlist(
            id = "pl_sp", name = "Mix", createdAt = 10L,
            origin = "SPOTIFY", sourcePlaylistId = "same-id",
        )
        val result = upsertImportedPlaylist(
            existing = listOf(spotify),
            name = "Mix",
            songs = listOf(song("a")),
            origin = "APPLE",
            sourcePlaylistId = "same-id",
            now = 30L,
            createId = { "pl_ap" },
        )
        assertFalse(result.updated)
        assertEquals(2, result.playlists.size)
    }

    // ---- model / schema v2 ----

    @Test
    fun `playlist json round trip keeps source id and last sync`() {
        val playlist = Playlist(
            id = "pl1", name = "Mix", songs = listOf(song("a")),
            createdAt = 1_700_000_000_000, origin = "APPLE",
            sourcePlaylistId = "pl.u-abc", lastSyncedAt = 1_700_000_100_000,
        )
        assertEquals(playlist, Playlist.fromJson(JSONObject(playlist.toJson().toString())))

        // Legacy JSON without the new fields defaults to unknown, not crash.
        val legacy = Playlist.fromJson(
            JSONObject("""{"id":"pl0","name":"Old","origin":"SPOTIFY"}"""),
        )
        assertEquals("", legacy.sourcePlaylistId)
        assertEquals(0L, legacy.lastSyncedAt)
    }

    @Test
    fun `migration 1 to 2 and entity defaults match the v2 columns`() {
        val migration = EuristicDatabase.MIGRATION_1_2
        assertEquals(1, migration.startVersion)
        assertEquals(2, migration.endVersion)

        // Rows created before v2 (or by older code paths) default to
        // unknown id / never synced, matching the ALTER TABLE defaults.
        val entity = PlaylistEntity(
            id = "pl1", name = "Mix", createdAt = 1L, origin = "SPOTIFY", position = 0,
        )
        assertEquals("", entity.sourcePlaylistId)
        assertEquals(0L, entity.lastSyncedAt)
    }

    // ---- debug fixture shape (3 imported + 1 local) ----

    @Test
    fun `fixture playlists cover three providers plus one local`() {
        val fixtures = importedPlaylistFixtures()
        assertEquals(4, fixtures.size)
        assertEquals(
            listOf(ImportSource.YOUTUBE, ImportSource.SPOTIFY, ImportSource.APPLE, null),
            fixtures.map { playlistOriginSource(it.origin) },
        )
        assertTrue(fixtures.take(3).all { it.sourcePlaylistId.isNotBlank() })
        assertEquals("", fixtures.last().origin)
        assertEquals("", fixtures.last().sourcePlaylistId)
        assertTrue(fixtures.all { it.songs.isNotEmpty() })
    }
}
