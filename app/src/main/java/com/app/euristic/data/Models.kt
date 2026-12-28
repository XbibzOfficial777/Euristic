package com.app.euristic.data

import dev.drewhamilton.poko.Poko
import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class SongSource { YOUTUBE, LOCAL, DOWNLOAD }

/**
 * A song. [description] and [views] are only filled when the source actually
 * provides them (InnerTube song info); empty/0 means unknown, never faked.
 * Kept as a data class because callers rely on copy().
 */
@Serializable
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String = "",
    val source: SongSource = SongSource.YOUTUBE,
    val localUri: String = "",
    val isrc: String = "",
    val description: String = "",
    val views: Long = 0L,
    /** True only for autoplay recommendations appended to the queue. */
    val isRecommended: Boolean = false,
    /** Seed song title for the "because you played …" reason. */
    val recommendationSeed: String = "",
    /** InnerTube artist channel browseId (UC…); blank when the source
     *  did not provide one (local files, imports, legacy saves). The
     *  artist page resolves it by search only then, never guesses. */
    val artistId: String = "",
    /** True for a YouTube Music podcast episode (MUSIC_VIDEO_TYPE_PODCAST_EPISODE
     *  or a musicMultiRowListItemRenderer row). [album] then holds the show
     *  title and [artist] the show author/channel. Episodes play through the
     *  same stream path as songs; the flag only drives UI wording, speed
     *  control, and skipping song-radio autoplay/lyrics. */
    val isPodcastEpisode: Boolean = false,
    /** Server-localized publish date text for episodes ("12 Jan 2026",
     *  "3 hari lalu"); blank when the source did not serve one. */
    val publishedText: String = "",
) {
    val isLocal: Boolean get() = source != SongSource.YOUTUBE
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("artist", artist).put("album", album)
        .put("durationMs", durationMs).put("artworkUrl", artworkUrl)
        .put("source", source.name).put("localUri", localUri).put("isrc", isrc)
        .put("description", description).put("views", views)
        .put("isRecommended", isRecommended).put("recommendationSeed", recommendationSeed)
        .put("artistId", artistId)
        .put("isPodcastEpisode", isPodcastEpisode).put("publishedText", publishedText)

    companion object {
        fun fromJson(o: JSONObject): Song = Song(
            id = o.optString("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album"),
            durationMs = o.optLong("durationMs"),
            artworkUrl = o.optString("artworkUrl"),
            source = runCatching { SongSource.valueOf(o.optString("source")) }
                .getOrDefault(SongSource.YOUTUBE),
            localUri = o.optString("localUri"),
            isrc = o.optString("isrc"),
            description = o.optString("description"),
            views = o.optLong("views"),
            isRecommended = o.optBoolean("isRecommended"),
            recommendationSeed = o.optString("recommendationSeed"),
            artistId = o.optString("artistId"),
            isPodcastEpisode = o.optBoolean("isPodcastEpisode"),
            publishedText = o.optString("publishedText"),
        )
    }
}

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val songs: List<Song> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val origin: String = "",
    /** External playlist id on [origin] service; empty for local/legacy. */
    val sourcePlaylistId: String = "",
    /** Epoch ms of the last import/sync from [origin]; 0 = never/unknown. */
    val lastSyncedAt: Long = 0L,
) {
    val artworkUrl: String get() = songs.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl.orEmpty()
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("createdAt", createdAt).put("origin", origin)
        .put("sourcePlaylistId", sourcePlaylistId).put("lastSyncedAt", lastSyncedAt)
        .put("songs", JSONArray().also { arr -> songs.forEach { arr.put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): Playlist {
            val arr = o.optJSONArray("songs") ?: JSONArray()
            return Playlist(
                id = o.optString("id"),
                name = o.optString("name"),
                createdAt = o.optLong("createdAt"),
                origin = o.optString("origin"),
                sourcePlaylistId = o.optString("sourcePlaylistId"),
                lastSyncedAt = o.optLong("lastSyncedAt"),
                songs = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(Song::fromJson) },
            )
        }
    }
}

@Poko
@Serializable
class HistoryEntry(val song: Song, val playedAt: Long, val playCount: Int = 1) {
    fun copy(
        song: Song = this.song,
        playedAt: Long = this.playedAt,
        playCount: Int = this.playCount,
    ): HistoryEntry = HistoryEntry(song, playedAt, playCount)

    fun toJson(): JSONObject = JSONObject()
        .put("song", song.toJson()).put("playedAt", playedAt).put("playCount", playCount)

    companion object {
        fun fromJson(o: JSONObject): HistoryEntry? =
            o.optJSONObject("song")?.let {
                HistoryEntry(Song.fromJson(it), o.optLong("playedAt"), o.optInt("playCount", 1))
            }
    }
}

@Poko
class BrowseSection(val title: String, val songs: List<Song>, val browseId: String = "")

@Poko
@Serializable
class ImportTrack(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val isrc: String = "",
)

/**
 * Per-song personal stats + local metadata overrides. Timestamps are epoch
 * ms; 0 means unset. Override fields are empty when the user has not edited
 * the local metadata; [description]/[views] mirror what the source provided
 * (empty/0 = unknown, never fabricated).
 */
@Poko
@Serializable
class SongStats(
    val songId: String,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val likedAt: Long = 0L,
    val addedToLibraryAt: Long = 0L,
    val overrideTitle: String = "",
    val overrideArtist: String = "",
    val overrideAlbum: String = "",
    val overrideArtworkUrl: String = "",
    val description: String = "",
    val views: Long = 0L,
) {
    fun copy(
        songId: String = this.songId,
        playCount: Int = this.playCount,
        lastPlayedAt: Long = this.lastPlayedAt,
        likedAt: Long = this.likedAt,
        addedToLibraryAt: Long = this.addedToLibraryAt,
        overrideTitle: String = this.overrideTitle,
        overrideArtist: String = this.overrideArtist,
        overrideAlbum: String = this.overrideAlbum,
        overrideArtworkUrl: String = this.overrideArtworkUrl,
        description: String = this.description,
        views: Long = this.views,
    ): SongStats = SongStats(
        songId, playCount, lastPlayedAt, likedAt, addedToLibraryAt,
        overrideTitle, overrideArtist, overrideAlbum, overrideArtworkUrl,
        description, views,
    )

    /** [song] with any local metadata overrides applied for display. */
    fun applyOverrides(song: Song): Song = song.copy(
        title = overrideTitle.ifBlank { song.title },
        artist = overrideArtist.ifBlank { song.artist },
        album = overrideAlbum.ifBlank { song.album },
        artworkUrl = overrideArtworkUrl.ifBlank { song.artworkUrl },
        description = description.ifBlank { song.description },
        views = if (views > 0) views else song.views,
    )

    fun toJson(): JSONObject = JSONObject()
        .put("songId", songId).put("playCount", playCount)
        .put("lastPlayedAt", lastPlayedAt).put("likedAt", likedAt)
        .put("addedToLibraryAt", addedToLibraryAt)
        .put("overrideTitle", overrideTitle).put("overrideArtist", overrideArtist)
        .put("overrideAlbum", overrideAlbum).put("overrideArtworkUrl", overrideArtworkUrl)
        .put("description", description).put("views", views)

    companion object {
        fun fromJson(o: JSONObject): SongStats? {
            val id = o.optString("songId")
            if (id.isBlank()) return null
            return SongStats(
                songId = id,
                playCount = o.optInt("playCount"),
                lastPlayedAt = o.optLong("lastPlayedAt"),
                likedAt = o.optLong("likedAt"),
                addedToLibraryAt = o.optLong("addedToLibraryAt"),
                overrideTitle = o.optString("overrideTitle"),
                overrideArtist = o.optString("overrideArtist"),
                overrideAlbum = o.optString("overrideAlbum"),
                overrideArtworkUrl = o.optString("overrideArtworkUrl"),
                description = o.optString("description"),
                views = o.optLong("views"),
            )
        }
    }
}

/**
 * An artist the user follows for new-release notifications. Persisted in
 * Room (followed_artists, schema v3). [lastSeenReleaseId] is the newest
 * release already accounted for: the baseline captured when following
 * (never notified) or the last release a notification was posted for.
 * [baselineSet] distinguishes "no baseline captured yet" (first check
 * only records, never notifies) from "baseline captured and the artist
 * had no release then" ([lastSeenReleaseId] blank, so the first real
 * release afterwards does notify).
 */
@Poko
class FollowedArtist(
    val browseId: String,
    val name: String,
    val artworkUrl: String = "",
    val followedAt: Long = 0L,
    val lastSeenReleaseId: String = "",
    val lastSeenReleaseTitle: String = "",
    val lastNotifiedReleaseId: String = "",
    val baselineSet: Boolean = false,
    val lastCheckedAt: Long = 0L,
) {
    fun copy(
        browseId: String = this.browseId,
        name: String = this.name,
        artworkUrl: String = this.artworkUrl,
        followedAt: Long = this.followedAt,
        lastSeenReleaseId: String = this.lastSeenReleaseId,
        lastSeenReleaseTitle: String = this.lastSeenReleaseTitle,
        lastNotifiedReleaseId: String = this.lastNotifiedReleaseId,
        baselineSet: Boolean = this.baselineSet,
        lastCheckedAt: Long = this.lastCheckedAt,
    ): FollowedArtist = FollowedArtist(
        browseId, name, artworkUrl, followedAt, lastSeenReleaseId,
        lastSeenReleaseTitle, lastNotifiedReleaseId, baselineSet, lastCheckedAt,
    )
}

fun formatDuration(ms: Long): String {
    if (ms <= 0) return "--:--"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
}
