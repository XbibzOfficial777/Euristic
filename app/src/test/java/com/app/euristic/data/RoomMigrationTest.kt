package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Migration regression: v2 -> v3 adds followed_artists additively.
 * The SQL is pinned exactly — column names, types, NOT NULL and
 * defaults must match [FollowedArtistEntity] or Room's schema
 * validation rejects every migrated (existing-user) database at open,
 * and no existing table may be dropped or rewritten.
 */
class RoomMigrationTest {

    @Test
    fun `migration 2 to 3 creates followed_artists with entity-matching schema`() {
        val sql = EuristicDatabase.MIGRATION_2_3_SQL
        assertEquals(
            "CREATE TABLE IF NOT EXISTS `followed_artists` (" +
                "`browseId` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`artworkUrl` TEXT NOT NULL DEFAULT '', " +
                "`followedAt` INTEGER NOT NULL DEFAULT 0, " +
                "`lastSeenReleaseId` TEXT NOT NULL DEFAULT '', " +
                "`lastSeenReleaseTitle` TEXT NOT NULL DEFAULT '', " +
                "`lastNotifiedReleaseId` TEXT NOT NULL DEFAULT '', " +
                "`baselineSet` INTEGER NOT NULL DEFAULT 0, " +
                "`lastCheckedAt` INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY(`browseId`))",
            sql,
        )
    }

    @Test
    fun `migration 2 to 3 is additive only`() {
        val sql = EuristicDatabase.MIGRATION_2_3_SQL.uppercase()
        assertTrue(sql.startsWith("CREATE TABLE IF NOT EXISTS"))
        assertFalse(sql.contains("DROP"))
        assertFalse(sql.contains("DELETE"))
        assertFalse(sql.contains("ALTER"))
    }

    @Test
    fun `followed artist entity round trips the model`() {
        val artist = FollowedArtist(
            browseId = "UC1",
            name = "La Tasya",
            artworkUrl = "https://example.com/a.jpg",
            followedAt = 123L,
            lastSeenReleaseId = "rel1",
            lastSeenReleaseTitle = "Roso Atiku",
            lastNotifiedReleaseId = "rel1",
            baselineSet = true,
            lastCheckedAt = 456L,
        )
        val roundTripped = FollowedArtistEntity.from(artist).toFollowedArtist()
        assertEquals(artist.browseId, roundTripped.browseId)
        assertEquals(artist.name, roundTripped.name)
        assertEquals(artist.artworkUrl, roundTripped.artworkUrl)
        assertEquals(artist.followedAt, roundTripped.followedAt)
        assertEquals(artist.lastSeenReleaseId, roundTripped.lastSeenReleaseId)
        assertEquals(artist.lastSeenReleaseTitle, roundTripped.lastSeenReleaseTitle)
        assertEquals(artist.lastNotifiedReleaseId, roundTripped.lastNotifiedReleaseId)
        assertEquals(artist.baselineSet, roundTripped.baselineSet)
        assertEquals(artist.lastCheckedAt, roundTripped.lastCheckedAt)
    }
}
