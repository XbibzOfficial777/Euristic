package com.app.euristic.releases

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.app.euristic.data.InnerTube
import com.app.euristic.data.LibraryStore
import com.app.euristic.data.SettingsStore
import com.app.euristic.util.SecureStore
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isWifi
import kotlinx.coroutines.flow.first

/**
 * Background new-release check (12-hour periodic, network constraint,
 * exponential backoff — see ReleaseScheduler). One small artist browse
 * per followed artist; artwork for the notification picture is the
 * only heavier fetch and honours the data-saver / Wi-Fi-only settings.
 * Retries only when every artist fetch failed (likely a transient
 * network problem); partial failures wait for the next period so a
 * removed channel cannot spin the worker.
 */
class ReleaseCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val settings = SettingsStore(context).settings.first()
        if (!settings.releaseNotifications) {
            // Toggle was turned off after scheduling: make sure the
            // periodic work is gone, not just skipped forever.
            ReleaseScheduler.refresh(context)
            return Result.success()
        }
        val library = LibraryStore(context)
        if (library.followedArtistsFromDb().isEmpty()) {
            ReleaseScheduler.refresh(context)
            return Result.success()
        }
        val secureStore = SecureStore(context)
        val innerTube = InnerTube(
            cookieProvider = { secureStore.get("ytm_cookie") },
            visitorDataProvider = { secureStore.get("ytm_visitor") },
        )
        val fetchArtwork = ReleaseSchedulePolicy.shouldFetchArtwork(
            dataSaver = settings.dataSaver,
            metered = context.isMeteredNetwork(),
            downloadWifiOnly = settings.downloadWifiOnly,
            onWifi = context.isWifi(),
        )
        val checker = ReleaseChecker(
            fetchArtist = { browseId -> innerTube.artist(browseId) },
            loadFollowed = { library.followedArtistsFromDb() },
            saveFollowed = { artist -> library.saveFollowedArtist(artist) },
            notify = { _, candidate ->
                val artwork = if (fetchArtwork) {
                    ReleaseNotifications.fetchArtwork(candidate.artworkUrl)
                } else {
                    null
                }
                ReleaseNotifications.post(context, candidate, artwork)
            },
            notifySummary = { releases ->
                ReleaseNotifications.postSummary(context, releases)
            },
        )
        val outcome = checker.checkAll()
        return if (outcome.allFailed) Result.retry() else Result.success()
    }
}
