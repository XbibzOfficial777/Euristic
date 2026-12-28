package com.app.euristic.update

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.app.euristic.MainActivity
import com.app.euristic.R
import java.util.Locale

/**
 * All updater notifications: one channel ("updates"), one notification id,
 * so progress/paused/ready/failed/available replace each other instead of
 * stacking. Percent, MB, and version are written into the text directly;
 * the string resources carry no format arguments.
 */
object UpdateNotifications {
    const val CHANNEL_ID: String = "updates"
    const val NOTIFICATION_ID: Int = 4301

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.update_notif_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled()
    }

    private fun openUpdateIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_UPDATE, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun serviceActionIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, UpdateDownloadService::class.java).setAction(action)
        return PendingIntent.getForegroundService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun baseBuilder(context: Context): Notification.Builder {
        ensureChannel(context)
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openUpdateIntent(context, 1))
            .setOnlyAlertOnce(true)
    }

    private fun progressText(downloadedBytes: Long, totalBytes: Long): String {
        val locale = Locale.getDefault()
        val percent = UpdateLogic.percent(downloadedBytes, totalBytes)
        return "$percent% · ${UpdateLogic.formatMb(downloadedBytes, locale)} / " +
            UpdateLogic.formatMb(totalBytes, locale)
    }

    /** Foreground-service notification while downloading (pause + cancel). */
    fun downloading(
        context: Context,
        info: UpdateInfo,
        downloadedBytes: Long,
        totalBytes: Long,
    ): Notification = baseBuilder(context)
        .setContentTitle(context.getString(R.string.update_notif_downloading))
        .setContentText("${info.versionName} · ${progressText(downloadedBytes, totalBytes)}")
        .setProgress(100, UpdateLogic.percent(downloadedBytes, totalBytes), totalBytes <= 0L)
        .setOngoing(true)
        .setCategory(Notification.CATEGORY_PROGRESS)
        .addAction(
            Notification.Action.Builder(
                null,
                context.getString(R.string.update_action_pause),
                serviceActionIntent(context, UpdateDownloadService.ACTION_PAUSE, 2),
            ).build(),
        )
        .addAction(
            Notification.Action.Builder(
                null,
                context.getString(R.string.update_action_cancel),
                serviceActionIntent(context, UpdateDownloadService.ACTION_CANCEL, 3),
            ).build(),
        )
        .build()

    /** Posted when paused; the service stops, resume/cancel restart it. */
    fun notifyPaused(
        context: Context,
        info: UpdateInfo,
        downloadedBytes: Long,
        totalBytes: Long,
    ) {
        if (!canNotify(context)) return
        val notification = baseBuilder(context)
            .setContentTitle(context.getString(R.string.update_notif_paused))
            .setContentText("${info.versionName} · ${progressText(downloadedBytes, totalBytes)}")
            .setProgress(100, UpdateLogic.percent(downloadedBytes, totalBytes), false)
            .setOngoing(false)
            .setAutoCancel(false)
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.update_action_resume),
                    serviceActionIntent(context, UpdateDownloadService.ACTION_RESUME, 4),
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.update_action_cancel),
                    serviceActionIntent(context, UpdateDownloadService.ACTION_CANCEL, 3),
                ).build(),
            )
            .build()
        notify(context, notification)
    }

    fun notifyReady(context: Context, info: UpdateInfo) {
        if (!canNotify(context)) return
        val notification = baseBuilder(context)
            .setContentTitle(context.getString(R.string.update_notif_ready_title))
            .setContentText(
                "${info.versionName} · ${context.getString(R.string.update_notif_ready_text)}",
            )
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        notify(context, notification)
    }

    fun notifyAvailable(context: Context, info: UpdateInfo) {
        if (!canNotify(context)) return
        val notification = baseBuilder(context)
            .setContentTitle(context.getString(R.string.update_available_title))
            .setContentText(
                "${info.versionName} · ${context.getString(R.string.update_available_text)}",
            )
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        notify(context, notification)
    }

    fun notifyFailed(context: Context, info: UpdateInfo?) {
        if (!canNotify(context)) return
        val builder = baseBuilder(context)
            .setContentTitle(context.getString(R.string.update_notif_failed))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ERROR)
        if (info != null) builder.setContentText(info.versionName)
        notify(context, builder.build())
    }

    /** Minimal foreground notification when no update info exists yet. */
    fun placeholder(context: Context): Notification = baseBuilder(context)
        .setContentTitle(context.getString(R.string.update_notif_downloading))
        .setProgress(0, 0, true)
        .setOngoing(true)
        .build()

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            ?.cancel(NOTIFICATION_ID)
    }

    private fun notify(context: Context, notification: Notification) {
        if (!canNotify(context)) return
        // runCatching
        // covers it being revoked between check and post.
        val _ = runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, notification)
        }
    }
}
