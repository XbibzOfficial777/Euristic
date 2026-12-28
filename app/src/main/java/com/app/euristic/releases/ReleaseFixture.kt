package com.app.euristic.releases

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.app.euristic.R
import com.app.euristic.data.BrowseEntry
import com.app.euristic.data.FollowedArtist
import com.app.euristic.data.InnerTube
import com.app.euristic.data.LibraryStore

/**
 * KVM fixture (debug deep link only, gated by the caller): seeds a
 * followed fixture artist whose baseline is an old release, then runs
 * the production [ReleaseChecker] against a fake artist page serving
 * a newer single. The notification that appears is posted by the real
 * [ReleaseNotifications] path — channel, BigPicture, group, Play
 * action and deep link included — only the artist page data is fake
 * and clearly labelled as sample data.
 */
object ReleaseFixture {
    const val ARTIST_ID: String = "fixture-artist"
    const val RELEASE_ID: String = "fixture-single-1"
    private const val BASELINE_ID: String = "fixture-album-old"

    suspend fun run(context: Context, library: LibraryStore) {
        val artistName = context.getString(R.string.artist_fixture_name)
        val releaseTitle = context.getString(R.string.release_fixture_single)
        // Reset the baseline every run so the fixture is repeatable:
        // the checker must see the single as genuinely new each time.
        library.saveFollowedArtist(
            FollowedArtist(
                browseId = ARTIST_ID,
                name = artistName,
                followedAt = System.currentTimeMillis(),
                lastSeenReleaseId = BASELINE_ID,
                lastSeenReleaseTitle = BASELINE_ID,
                lastNotifiedReleaseId = "",
                baselineSet = true,
            ),
        )
        val checker = ReleaseChecker(
            fetchArtist = {
                InnerTube.ArtistDetail(
                    browseId = ARTIST_ID,
                    name = artistName,
                    artworkUrl = "",
                    latestEntry = BrowseEntry(
                        id = RELEASE_ID,
                        title = releaseTitle,
                        subtitle = "Single • 2026",
                        kind = BrowseEntry.Kind.ALBUM,
                        year = "2026",
                    ),
                )
            },
            loadFollowed = { library.followedArtistsFromDb() },
            saveFollowed = { artist -> library.saveFollowedArtist(artist) },
            notify = { _, candidate ->
                ReleaseNotifications.post(context, candidate, fixtureArtwork(context))
            },
        )
        checker.checkAll()
    }

    /** Euristic emblem on a solid ground, standing in for cover art. */
    private fun fixtureArtwork(context: Context): Bitmap {
        val size = 720
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(0x3A, 0x1F, 0x2E))
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xFF, 0x45, 0x3A)
            style = Paint.Style.STROKE
            strokeWidth = 26f
        }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.34f, ring)
        ContextCompat.getDrawable(context, R.drawable.ic_notification)?.let { icon ->
            val inset = (size * 0.30f).toInt()
            icon.setBounds(inset, inset, size - inset, size - inset)
            icon.draw(canvas)
        }
        return bitmap
    }
}
