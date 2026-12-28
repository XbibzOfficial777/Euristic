package com.app.euristic.releases

import android.content.Context
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.app.euristic.data.LibraryStore
import com.app.euristic.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Owns the periodic new-release check (12 h, network-constrained,
 * exponential backoff — same shape as the updater's periodic check).
 * [refresh] is the single entry point after anything that can change
 * the answer: app start, follow/unfollow, the settings toggle, a
 * data-saver change. Work exists only while notifications are enabled
 * AND at least one artist is followed; otherwise it is cancelled.
 */
object ReleaseScheduler {
    const val WORK_NAME: String = "euristic_release_check"
    private const val PREFS: String = "euristic_releases"
    private const val KEY_SIGNATURE: String = "work_signature"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fire-and-forget refresh for UI/app-start callers. */
    fun refreshAsync(context: Context) {
        val appContext = context.applicationContext
        scope.launch { val _ = runCatching { refresh(appContext) } }
    }

    suspend fun refresh(context: Context) {
        val appContext = context.applicationContext
        val settings = SettingsStore(appContext).settings.first()
        val followedCount = LibraryStore(appContext).followedArtistsFromDb().size
        val workManager = WorkManager.getInstance(appContext)
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        when (ReleaseSchedulePolicy.action(settings.releaseNotifications, followedCount)) {
            ReleaseWorkAction.CANCEL -> {
                workManager.cancelUniqueWork(WORK_NAME)
                prefs.edit { remove(KEY_SIGNATURE) }
            }
            ReleaseWorkAction.SCHEDULE -> {
                val unmetered = ReleaseSchedulePolicy.requiresUnmetered(settings.dataSaver)
                val signature = if (unmetered) "unmetered" else "connected"
                val request = PeriodicWorkRequestBuilder<ReleaseCheckWorker>(
                    ReleaseSchedulePolicy.PERIOD_HOURS, TimeUnit.HOURS,
                )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(
                                if (unmetered) NetworkType.UNMETERED
                                else NetworkType.CONNECTED,
                            )
                            .build(),
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                    .build()
                // KEEP while the spec is unchanged so re-scheduling on
                // every app start/follow never pushes the next check
                // out; UPDATE only when the network constraint actually
                // changed (data saver toggled).
                val policy = if (prefs.getString(KEY_SIGNATURE, null) == signature) {
                    ExistingPeriodicWorkPolicy.KEEP
                } else {
                    ExistingPeriodicWorkPolicy.UPDATE
                }
                workManager.enqueueUniquePeriodicWork(WORK_NAME, policy, request)
                prefs.edit { putString(KEY_SIGNATURE, signature) }
            }
        }
    }
}
