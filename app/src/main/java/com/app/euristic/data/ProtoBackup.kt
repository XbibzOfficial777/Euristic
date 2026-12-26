package com.app.euristic.data

import com.app.euristic.data.proto.HistoryProto
import com.app.euristic.data.proto.LibraryBackupProto
import com.app.euristic.data.proto.PlaylistProto
import com.app.euristic.data.proto.SongProto
import com.app.euristic.data.proto.SongStatsProto
import com.app.euristic.data.proto.StreakProto
import com.app.euristic.shared.StreakState
import okio.Buffer
import okio.FileSystem
import okio.Path
import okio.buffer

/**
 * Protocol Buffers mapping for the library backup and streak payload.
 * Binary twin of the JSON export; field numbers in euristic.proto are
 * append-only so older backups keep parsing.
 */
object ProtoBackup {

    fun songToProto(song: Song): SongProto = SongProto.newBuilder()
        .setId(song.id)
        .setTitle(song.title)
        .setArtist(song.artist)
        .setAlbum(song.album)
        .setDurationMs(song.durationMs)
        .setArtworkUrl(song.artworkUrl)
        .setSource(song.source.name)
        .setLocalUri(song.localUri)
        .setIsrc(song.isrc)
        .setDescription(song.description)
        .setViews(song.views)
        .build()

    fun songFromProto(proto: SongProto): Song = Song(
        id = proto.id,
        title = proto.title,
        artist = proto.artist,
        album = proto.album,
        durationMs = proto.durationMs,
        artworkUrl = proto.artworkUrl,
        source = runCatching { SongSource.valueOf(proto.source) }
            .getOrDefault(SongSource.YOUTUBE),
        localUri = proto.localUri,
        isrc = proto.isrc,
        description = proto.description,
        views = proto.views,
    )

    fun statsToProto(stats: SongStats): SongStatsProto = SongStatsProto.newBuilder()
        .setSongId(stats.songId)
        .setPlayCount(stats.playCount)
        .setLastPlayedAt(stats.lastPlayedAt)
        .setLikedAt(stats.likedAt)
        .setAddedToLibraryAt(stats.addedToLibraryAt)
        .setOverrideTitle(stats.overrideTitle)
        .setOverrideArtist(stats.overrideArtist)
        .setOverrideAlbum(stats.overrideAlbum)
        .setOverrideArtworkUrl(stats.overrideArtworkUrl)
        .setDescription(stats.description)
        .setViews(stats.views)
        .build()

    fun statsFromProto(proto: SongStatsProto): SongStats = SongStats(
        songId = proto.songId,
        playCount = proto.playCount,
        lastPlayedAt = proto.lastPlayedAt,
        likedAt = proto.likedAt,
        addedToLibraryAt = proto.addedToLibraryAt,
        overrideTitle = proto.overrideTitle,
        overrideArtist = proto.overrideArtist,
        overrideAlbum = proto.overrideAlbum,
        overrideArtworkUrl = proto.overrideArtworkUrl,
        description = proto.description,
        views = proto.views,
    )

    fun streakToProto(streak: StreakState): StreakProto = StreakProto.newBuilder()
        .addAllDays(streak.days)
        .setRecoveryTokens(streak.recoveryTokens)
        .addAllRecoveredDays(streak.recoveredDays)
        .build()

    fun streakFromProto(proto: StreakProto): StreakState = StreakState(
        days = proto.daysList.toList(),
        recoveryTokens = proto.recoveryTokens,
        recoveredDays = proto.recoveredDaysList.toList(),
    )

    fun backupToProto(
        playlists: List<Playlist>,
        favorites: List<Song>,
        downloads: List<Song>,
        history: List<HistoryEntry>,
        stats: List<SongStats>,
        streak: StreakState,
        exportedAt: Long,
    ): LibraryBackupProto = LibraryBackupProto.newBuilder()
        .setVersion(2)
        .setExportedAt(exportedAt)
        .addAllPlaylists(
            playlists.map { playlist ->
                PlaylistProto.newBuilder()
                    .setId(playlist.id)
                    .setName(playlist.name)
                    .setCreatedAt(playlist.createdAt)
                    .setOrigin(playlist.origin)
                    .addAllSongs(playlist.songs.map(::songToProto))
                    .build()
            },
        )
        .addAllFavorites(favorites.map(::songToProto))
        .addAllDownloads(downloads.map(::songToProto))
        .addAllHistory(
            history.map { entry ->
                HistoryProto.newBuilder()
                    .setSong(songToProto(entry.song))
                    .setPlayedAt(entry.playedAt)
                    .setPlayCount(entry.playCount)
                    .build()
            },
        )
        .addAllStats(stats.map(::statsToProto))
        .setStreak(streakToProto(streak))
        .build()

    /** Write [backup] to [path] via Okio (atomic-ish: write then move). */
    fun writeBackup(fileSystem: FileSystem, path: Path, backup: LibraryBackupProto) {
        val tmp = path.parent?.resolve(path.name + ".tmp") ?: path
        fileSystem.write(tmp) {
            write(backup.toByteArray())
        }
        if (tmp != path) {
            fileSystem.atomicMove(tmp, path)
        }
    }

    fun readBackup(fileSystem: FileSystem, path: Path): LibraryBackupProto? = runCatching {
        fileSystem.read(path) {
            LibraryBackupProto.parseFrom(readByteArray())
        }
    }.getOrNull()

    /** In-memory round-trip helper (also exercises Okio Buffer). */
    fun backupToBytes(backup: LibraryBackupProto): ByteArray {
        val buffer = Buffer()
        buffer.write(backup.toByteArray())
        return buffer.readByteArray()
    }

    fun backupFromBytes(bytes: ByteArray): LibraryBackupProto? = runCatching {
        val source = Buffer().write(bytes).buffer()
        LibraryBackupProto.parseFrom(source.readByteArray())
    }.getOrNull()
}
