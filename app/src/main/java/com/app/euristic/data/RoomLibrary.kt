package com.app.euristic.data

import android.content.Context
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

@Database(
    entities = [
        SongEntity::class,
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        SongCollectionEntity::class,
        HistoryEntity::class,
        SongStatsEntity::class,
        StreakEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class EuristicDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        fun create(context: Context): EuristicDatabase =
            Room.databaseBuilder<EuristicDatabase>(context.applicationContext, "euristic.db")
                .setDriver(AndroidSQLiteDriver())
                .build()
    }
}
