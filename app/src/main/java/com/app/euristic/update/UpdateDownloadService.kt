package com.app.euristic.update

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service (dataSync) for the user-visible update download.
 * Exists only while downloading: pause/finish/failure post their
 * notification, detach it from the foreground, and stop the service.
 * Notification actions arrive here via PendingIntent.getForegroundService,
 * so every onStartCommand path calls startForeground first.
 */
class UpdateDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = UpdateManager.get(this)
        // Must go foreground immediately on every start, including
        // pause/cancel actions, or the system kills the process.
        startForegroundWith(manager.state.value, manager)
        observe(manager)
        when (intent?.action) {
            ACTION_START, ACTION_RESUME -> manager.beginDownload()
            ACTION_PAUSE -> manager.pauseDownload()
            ACTION_CANCEL -> manager.cancelDownload()
            else -> manager.beginDownload()
        }
        return START_NOT_STICKY
    }

    private fun observe(manager: UpdateManager) {
        if (observeJob?.isActive == true) return
        observeJob = scope.launch {
            // The first emission can be the pre-download Available state;
            // only stop on Available/Idle after an active download was
            // seen (that transition means cancelled/finished).
            var seenActive = false
            manager.state.collect { state ->
                when (state) {
                    is UpdateState.Downloading -> {
                        seenActive = true
                        startForegroundWith(state, manager)
                    }
                    is UpdateState.Paused -> {
                        UpdateNotifications.notifyPaused(
                            this@UpdateDownloadService,
                            state.info,
                            state.downloadedBytes,
                            state.totalBytes,
                        )
                        stopForeground(STOP_FOREGROUND_DETACH)
                        stopSelf()
                    }
                    is UpdateState.Downloaded, is UpdateState.Failed -> {
                        // Manager already posted ready/failed notification
                        // under the same id; keep it, drop foreground.
                        stopForeground(STOP_FOREGROUND_DETACH)
                        stopSelf()
                    }
                    is UpdateState.Available, UpdateState.Idle, UpdateState.UpToDate -> {
                        if (seenActive) {
                            // Cancelled: remove notification and stop.
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                    UpdateState.Checking, UpdateState.Installing -> Unit
                }
            }
        }
    }

    private fun startForegroundWith(state: UpdateState, manager: UpdateManager) {
        val info = when (state) {
            is UpdateState.Downloading -> state.info
            is UpdateState.Paused -> state.info
            else -> manager.currentInfo()
        }
        if (info == null) {
            // Started via startForegroundService: startForeground is owed
            // even when there is nothing to download.
            @Suppress("DEPRECATION")
            startForeground(
                UpdateNotifications.NOTIFICATION_ID,
                UpdateNotifications.placeholder(this),
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val downloaded = when (state) {
            is UpdateState.Downloading -> state.downloadedBytes
            is UpdateState.Paused -> state.downloadedBytes
            else -> 0L
        }
        val notification = UpdateNotifications.downloading(
            this, info, downloaded, info.sizeBytes,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                UpdateNotifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(UpdateNotifications.NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START: String = "com.app.euristic.update.START"
        const val ACTION_PAUSE: String = "com.app.euristic.update.PAUSE"
        const val ACTION_RESUME: String = "com.app.euristic.update.RESUME"
        const val ACTION_CANCEL: String = "com.app.euristic.update.CANCEL"
    }
}
