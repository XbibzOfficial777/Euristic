package com.app.euristic.data

import android.content.Context
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.sqlite.driver.AndroidSQLiteDriver

/**
 * Room 3 schema for the local library. Songs are stored once; playlists,
 * favorites and downloads reference them by id with an explicit position so
 * ordering survives round-trips. Per-song stats/metadata overrides and the
 * listening streak (as a proto blob) live in their own tables.
 */

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String,
    val source: String,
    val localUri: String,
    val isrc: String,
    val description: String,
    val views: Long,
) {
    fun toSong(): Song = Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
        source = runCatching { SongSource.valueOf(source) }.getOrDefault(SongSource.YOUTUBE),
        localUri = localUri,
        isrc = isrc,
        description = description,
        views = views,
    )

    companion object {
        fun from(song: Song): SongEntity = SongEntity(
            id = song.id,
            title = song.title,
            artist = song.artist,
            album = song.album,
            durationMs = song.durationMs,
            artworkUrl = song.artworkUrl,
            source = song.source.name,
            localUri = song.localUri,
            isrc = song.isrc,
            description = song.description,
            views = song.views,
        )
    }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val origin: String,
    val position: Int,
    // Added in schema v2 (MIGRATION_1_2 appends them in this order).
    // defaultValue must match the ALTER TABLE defaults or Room's schema
    // validation rejects a migrated database.
    @ColumnInfo(defaultValue = "''") val sourcePlaylistId: String = "",
    @ColumnInfo(defaultValue = "0") val lastSyncedAt: Long = 0L,
)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    indices = [Index("playlistId"), Index("songId")],
)
data class PlaylistSongEntity(
    val playlistId: String,
    val songId: String,
    val position: Int,
)

/** Favorites and downloads: ordered song-id collections. */
@Entity(
    tableName = "song_collections",
    primaryKeys = ["collection", "songId"],
    indices = [Index("collection")],
)
data class SongCollectionEntity(
    val collection: String,
    val songId: String,
    val position: Int,
)

@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey val songId: String,
    val playedAt: Long,
    val playCount: Int,
    val position: Int,
)

@Entity(tableName = "song_stats")
data class SongStatsEntity(
    @PrimaryKey val songId: String,
    val playCount: Int,
    val lastPlayedAt: Long,
    val likedAt: Long,
    val addedToLibraryAt: Long,
    val overrideTitle: String,
    val overrideArtist: String,
    val overrideAlbum: String,
    val overrideArtworkUrl: String,
    val description: String,
    val views: Long,
) {
    fun toStats(): SongStats = SongStats(
        songId = songId,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        likedAt = likedAt,
        addedToLibraryAt = addedToLibraryAt,
        overrideTitle = overrideTitle,
        overrideArtist = overrideArtist,
        overrideAlbum = overrideAlbum,
        overrideArtworkUrl = overrideArtworkUrl,
        description = description,
        views = views,
    )

    companion object {
        fun from(stats: SongStats): SongStatsEntity = SongStatsEntity(
            songId = stats.songId,
            playCount = stats.playCount,
            lastPlayedAt = stats.lastPlayedAt,
            likedAt = stats.likedAt,
            addedToLibraryAt = stats.addedToLibraryAt,
            overrideTitle = stats.overrideTitle,
            overrideArtist = stats.overrideArtist,
            overrideAlbum = stats.overrideAlbum,
            overrideArtworkUrl = stats.overrideArtworkUrl,
            description = stats.description,
            views = stats.views,
        )
    }
}

/** Single-row streak table; payload is a StreakProto blob. */
@Entity(tableName = "streak")
class StreakEntity(
    @PrimaryKey val id: Int = 1,
    val proto: ByteArray,
)

/**
 * Followed artists for new-release notifications (schema v3).
 * defaultValue annotations must match MIGRATION_2_3's CREATE TABLE
 * defaults or Room's schema validation rejects a migrated database.
 */
@Entity(tableName = "followed_artists")
data class FollowedArtistEntity(
    @PrimaryKey val browseId: String,
    val name: String,
    @ColumnInfo(defaultValue = "''") val artworkUrl: String = "",
    @ColumnInfo(defaultValue = "0") val followedAt: Long = 0L,
    @ColumnInfo(defaultValue = "''") val lastSeenReleaseId: String = "",
    @ColumnInfo(defaultValue = "''") val lastSeenReleaseTitle: String = "",
    @ColumnInfo(defaultValue = "''") val lastNotifiedReleaseId: String = "",
    @ColumnInfo(defaultValue = "0") val baselineSet: Boolean = false,
    @ColumnInfo(defaultValue = "0") val lastCheckedAt: Long = 0L,
) {
    fun toFollowedArtist(): FollowedArtist = FollowedArtist(
        browseId = browseId,
        name = name,
        artworkUrl = artworkUrl,
        followedAt = followedAt,
        lastSeenReleaseId = lastSeenReleaseId,
        lastSeenReleaseTitle = lastSeenReleaseTitle,
        lastNotifiedReleaseId = lastNotifiedReleaseId,
        baselineSet = baselineSet,
        lastCheckedAt = lastCheckedAt,
    )

    companion object {
        fun from(artist: FollowedArtist): FollowedArtistEntity = FollowedArtistEntity(
            browseId = artist.browseId,
            name = artist.name,
            artworkUrl = artist.artworkUrl,
            followedAt = artist.followedAt,
            lastSeenReleaseId = artist.lastSeenReleaseId,
            lastSeenReleaseTitle = artist.lastSeenReleaseTitle,
            lastNotifiedReleaseId = artist.lastNotifiedReleaseId,
            baselineSet = artist.baselineSet,
            lastCheckedAt = artist.lastCheckedAt,
        )
    }
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM songs")
    suspend fun allSongs(): List<SongEntity>

    @Query("SELECT * FROM playlists ORDER BY position ASC")
    suspend fun allPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_songs ORDER BY playlistId ASC, position ASC")
    suspend fun allPlaylistSongs(): List<PlaylistSongEntity>

    @Query("SELECT * FROM song_collections WHERE collection = :collection ORDER BY position ASC")
    suspend fun collection(collection: String): List<SongCollectionEntity>

    @Query("SELECT * FROM history ORDER BY position ASC")
    suspend fun allHistory(): List<HistoryEntity>

    @Query("SELECT * FROM song_stats")
    suspend fun allStats(): List<SongStatsEntity>

    @Query("SELECT * FROM streak WHERE id = 1")
    suspend fun streak(): StreakEntity?

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun songCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongs(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylists(playlists: List<PlaylistEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylistSongs(rows: List<PlaylistSongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollection(rows: List<SongCollectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(rows: List<HistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStats(rows: List<SongStatsEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStreak(row: StreakEntity)

    @Query("DELETE FROM playlists")
    suspend fun clearPlaylists()

    @Query("DELETE FROM playlist_songs")
    suspend fun clearPlaylistSongs()

    @Query("DELETE FROM song_collections WHERE collection = :collection")
    suspend fun clearCollection(collection: String)

    @Query("DELETE FROM history")
    suspend fun clearHistory()
}

@Dao
interface FollowedArtistDao {
    @Query("SELECT * FROM followed_artists ORDER BY followedAt ASC")
    suspend fun all(): List<FollowedArtistEntity>

    @Query("SELECT * FROM followed_artists WHERE browseId = :browseId")
    suspend fun byId(browseId: String): FollowedArtistEntity?

    @Query("SELECT COUNT(*) FROM followed_artists")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(artist: FollowedArtistEntity)

    @Query("DELETE FROM followed_artists WHERE browseId = :browseId")
    suspend fun delete(browseId: String)
}

@Database(
    entities = [
        SongEntity::class,
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        SongCollectionEntity::class,
        HistoryEntity::class,
        SongStatsEntity::class,
        StreakEntity::class,
        FollowedArtistEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class EuristicDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun followedArtistDao(): FollowedArtistDao

    companion object {
        /**
         * v1 -> v2: imported playlists gain their external id + last sync
         * time. Plain ALTER TABLE ... ADD COLUMN keeps every existing row
         * (legacy imports get ''/0 and simply cannot dedupe until their
         * next re-import fills the id in). No destructive fallback anywhere:
         * a missing migration must fail loudly, never wipe the library.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE playlists ADD COLUMN sourcePlaylistId TEXT NOT NULL DEFAULT ''",
                )
                connection.execSQL(
                    "ALTER TABLE playlists ADD COLUMN lastSyncedAt INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        /**
         * v2 -> v3: followed_artists table for new-release
         * notifications. Additive only (one CREATE TABLE, no existing
         * table touched), so every v2 library row survives. The SQL is
         * a named constant so the migration regression test can pin it:
         * column names/types/NOT NULL/defaults must match
         * [FollowedArtistEntity] exactly or Room rejects the migrated
         * database at open.
         */
        val MIGRATION_2_3_SQL: String =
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
                "PRIMARY KEY(`browseId`))"

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(MIGRATION_2_3_SQL)
            }
        }

        fun create(context: Context): EuristicDatabase =
            Room.databaseBuilder<EuristicDatabase>(context.applicationContext, "euristic.db")
                .setDriver(AndroidSQLiteDriver())
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
