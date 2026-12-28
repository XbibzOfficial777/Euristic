package com.app.euristic.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Background update check (6-hour periodic, network-connected constraint,
 * exponential backoff on retry — see UpdateManager.schedulePeriodicChecks).
 * Posts the "update available" notification only for a version that has
 * not been offered before; the manager tracks that in persisted state.
 */
class UpdateCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val retryable = UpdateManager.get(applicationContext).checkFromWorker()
        return if (retryable) Result.retry() else Result.success()
    }
}
