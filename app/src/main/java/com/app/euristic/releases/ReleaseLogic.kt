package com.app.euristic.releases

import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.DataSaverMode
import com.app.euristic.data.FollowedArtist
import com.app.euristic.data.InnerTube
import java.util.Locale

/**
 * Pure new-release logic for followed artists: candidate extraction from
 * an artist page, release-type labelling from served data only, the
 * baseline/dedupe decision, and the scheduling/network policy. No
 * Android types here so every rule is unit-tested on the JVM.
 */

/** Release kind, only when the served data actually says so. */
enum class ReleaseType { SINGLE, ALBUM, EP, UNKNOWN }

/** Whether the candidate opens as an album/single page or one song. */
enum class ReleaseKind { ENTRY, SONG }

/**
 * The newest release of one artist as served right now. [id] is the
 * album/single browseId for [ReleaseKind.ENTRY] or the videoId for
 * [ReleaseKind.SONG]; it is the dedupe key, so it must be stable across
 * checks (browse/video ids are).
 */
data class ReleaseCandidate(
    val id: String,
    val title: String,
    val artistName: String,
    val artworkUrl: String = "",
    val type: ReleaseType = ReleaseType.UNKNOWN,
    val kind: ReleaseKind = ReleaseKind.ENTRY,
    val year: String = "",
) {
    /** Deep link the notification tap / Play action opens. */
    fun deepLink(autoplay: Boolean = false): String = buildString {
        append("euristic://release/")
        append(encode(id))
        append("?kind=").append(if (kind == ReleaseKind.SONG) "song" else "entry")
        append("&title=").append(encode(title))
        append("&artist=").append(encode(artistName))
        if (artworkUrl.isNotBlank()) append("&artwork=").append(encode(artworkUrl))
        append("&type=").append(type.name.lowercase(Locale.ROOT))
        if (year.isNotBlank()) append("&year=").append(encode(year))
        if (autoplay) append("&autoplay=1")
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

object ReleaseLogic {

    /**
     * Newest release candidate from one artist browse response, or null
     * when the page serves no release at all. Preference order mirrors
     * the artist page's own "Baru keluar" card: the served latest entry,
     * then the served latest song, then the newest dated album/single
     * (shelf order breaks year ties, shelves arrive newest-first).
     */
    fun candidateOf(detail: InnerTube.ArtistDetail): ReleaseCandidate? {
        detail.latestEntry?.let { entry ->
            return entryCandidate(entry, detail)
        }
        detail.latestSong?.let { song ->
            if (song.id.isNotBlank()) {
                return ReleaseCandidate(
                    id = song.id,
                    title = song.title,
                    artistName = detail.name.ifBlank { song.artist },
                    artworkUrl = song.artworkUrl,
                    // A lone latest song carries no served type label;
                    // calling it a Single would be inventing data.
                    type = ReleaseType.UNKNOWN,
                    kind = ReleaseKind.SONG,
                )
            }
        }
        val discography = detail.albums + detail.singles
        val newest = discography.filter { it.id.isNotBlank() }
            .maxWithOrNull(
                compareBy<BrowseEntry> { it.year }
                    .thenBy { -discography.indexOf(it) },
            )
        return newest?.let { entryCandidate(it, detail) }
    }

    private fun entryCandidate(
        entry: BrowseEntry,
        detail: InnerTube.ArtistDetail,
    ): ReleaseCandidate = ReleaseCandidate(
        id = entry.id,
        title = entry.title,
        artistName = detail.name,
        artworkUrl = entry.artworkUrl.ifBlank { detail.artworkUrl },
        type = typeOf(entry, detail),
        kind = ReleaseKind.ENTRY,
        year = entry.year,
    )

    /**
     * Release type from served data only: the entry subtitle's own type
     * token ("Single • 2026", "Album • 2026", "EP • 2026", localized
     * variants included), else membership of the Albums shelf. The
     * Singles shelf mixes singles and EPs, so membership there alone
     * proves nothing and stays [ReleaseType.UNKNOWN].
     */
    fun typeOf(entry: BrowseEntry, detail: InnerTube.ArtistDetail): ReleaseType {
        typeFromSubtitle(entry.subtitle)?.let { return it }
        if (detail.albums.any { it.id == entry.id }) return ReleaseType.ALBUM
        return ReleaseType.UNKNOWN
    }

    /** Type token from a served subtitle, or null when it carries none. */
    fun typeFromSubtitle(subtitle: String): ReleaseType? {
        val tokens = subtitle.lowercase(Locale.ROOT)
            .split('•', '·', '-', '—', '|', ',')
            .map { it.trim() }
        for (token in tokens) {
            when {
                token == "single" || token == "singel" || token == "单曲" ->
                    return ReleaseType.SINGLE
                token == "ep" -> return ReleaseType.EP
                token == "album" || token == "专辑" -> return ReleaseType.ALBUM
            }
        }
        return null
    }

    /** What one check of one followed artist should do. */
    sealed interface Decision {
        /** Page served no release; keep the stored state untouched. */
        data object NoCandidate : Decision

        /**
         * First sighting after following: record [candidate] as the
         * baseline WITHOUT notifying, so following an artist never
         * spams their existing catalogue.
         */
        data class Baseline(val candidate: ReleaseCandidate) : Decision

        /** Already accounted for (seen or notified); never re-notify. */
        data class AlreadySeen(val candidate: ReleaseCandidate) : Decision

        /** Genuinely new since the baseline; notify once. */
        data class Notify(val candidate: ReleaseCandidate) : Decision
    }

    fun decide(artist: FollowedArtist, candidate: ReleaseCandidate?): Decision {
        if (candidate == null || candidate.id.isBlank()) return Decision.NoCandidate
        if (!artist.baselineSet) return Decision.Baseline(candidate)
        if (candidate.id == artist.lastSeenReleaseId ||
            candidate.id == artist.lastNotifiedReleaseId
        ) {
            return Decision.AlreadySeen(candidate)
        }
        return Decision.Notify(candidate)
    }

    /**
     * Notifications post with tag = release id under one shared id:
     * re-posting the same release (crash between post and persist,
     * overlapping checks) replaces the visible notification instead of
     * stacking a second one, and two different releases can never
     * collide the way hashed ids could. Ids sit clear of playback
     * (1001), downloads (4201) and updates (4301).
     */
    const val NOTIFICATION_ID: Int = 4401
    const val SUMMARY_NOTIFICATION_ID: Int = 4402

    fun notificationTag(releaseId: String): String = "release:$releaseId"
}

/** When the periodic check may run at all. */
enum class ReleaseWorkAction { SCHEDULE, CANCEL }

object ReleaseSchedulePolicy {
    /** Periodic interval: twice a day is fresh enough, battery-cheap. */
    const val PERIOD_HOURS: Long = 12L

    /**
     * The toggle defaults ON, but work exists only while it is on AND
     * at least one artist is followed; turning the toggle off (or
     * unfollowing the last artist) cancels the periodic work.
     */
    fun action(notificationsEnabled: Boolean, followedCount: Int): ReleaseWorkAction =
        if (notificationsEnabled && followedCount > 0) {
            ReleaseWorkAction.SCHEDULE
        } else {
            ReleaseWorkAction.CANCEL
        }

    /**
     * Network constraint for the periodic check. Data saver explicitly
     * ON defers the whole check to an unmetered network. AUTO/OFF run
     * on any connection: the check itself is one small browse request
     * per followed artist, and the heavier artwork download is gated
     * separately by [shouldFetchArtwork].
     */
    fun requiresUnmetered(dataSaver: DataSaverMode): Boolean =
        dataSaver == DataSaverMode.ON

    /**
     * BigPicture artwork is the only heavy part of a check, so it
     * honours the data-saver and Wi-Fi-only-download settings: skipped
     * (notification still posts, small icon only) when data saver is
     * active on a metered network or downloads are Wi-Fi-only and the
     * device is not on Wi-Fi.
     */
    fun shouldFetchArtwork(
        dataSaver: DataSaverMode,
        metered: Boolean,
        downloadWifiOnly: Boolean,
        onWifi: Boolean,
    ): Boolean {
        if (downloadWifiOnly && !onWifi) return false
        val saverActive = when (dataSaver) {
            DataSaverMode.ON -> true
            DataSaverMode.OFF -> false
            DataSaverMode.AUTO -> metered
        }
        if (saverActive && metered) return false
        return true
    }
}
