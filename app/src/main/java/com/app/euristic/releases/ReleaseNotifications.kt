package com.app.euristic.releases

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.app.euristic.MainActivity
import com.app.euristic.R
import com.app.euristic.data.RendererParser
import com.app.euristic.util.AppLocale
import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * New-release notifications for followed artists: own channel, one
 * notification per release (tag = release id, so a re-post replaces
 * instead of duplicating), grouped with a summary when a single check
 * finds several. Tap opens the release page; the Play action opens it
 * with autoplay. Artwork is the large icon collapsed and the
 * BigPicture expanded, matching the reference layout (title, release
 * line, artwork right, app icon, time) with Euristic's own vector
 * small icon.
 */
object ReleaseNotifications {
    const val CHANNEL_ID: String = "new_releases"
    private const val GROUP_KEY: String = "euristic_new_releases"
    private const val MAX_ARTWORK_BYTES: Int = 2 * 1024 * 1024
    private const val ARTWORK_MAX_PX: Int = 720

    /** Strings in the app's language even from a background worker. */
    private fun localized(context: Context): Context =
        AppLocale.wrap(context, AppLocale.cachedSettingTag(context))

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val local = localized(context)
        val channel = NotificationChannel(
            CHANNEL_ID,
            local.getString(R.string.release_notif_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = local.getString(R.string.release_notif_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false
        if (!manager.areNotificationsEnabled()) return false
        // A channel the user muted in system settings counts as cannot
        // notify: the release stays pending instead of being marked
        // seen behind a notification nobody will ever see.
        val channel = manager.getNotificationChannel(CHANNEL_ID)
        return channel == null ||
            channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun releaseIntent(
        context: Context,
        candidate: ReleaseCandidate,
        autoplay: Boolean,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = candidate.deepLink(autoplay).toUri()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            candidate.id.hashCode() xor if (autoplay) 0x504C4159 else 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun typeLabel(context: Context, type: ReleaseType): String? = when (type) {
        ReleaseType.SINGLE -> context.getString(R.string.release_type_single)
        ReleaseType.ALBUM -> context.getString(R.string.release_type_album)
        ReleaseType.EP -> context.getString(R.string.release_type_ep)
        ReleaseType.UNKNOWN -> null
    }

    /**
     * Post one release notification. Returns false (posting nothing)
     * when notifications cannot be shown, so the checker keeps the
     * release pending for a later check.
     */
    fun post(
        context: Context,
        candidate: ReleaseCandidate,
        artwork: Bitmap? = null,
    ): Boolean {
        if (!canNotify(context)) return false
        ensureChannel(context)
        val local = localized(context)
        val type = typeLabel(local, candidate.type)
        val text = if (type != null) "${candidate.title} · $type" else candidate.title
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                local.getString(R.string.release_notif_title, candidate.artistName),
            )
            .setContentText(text)
            .setContentIntent(releaseIntent(context, candidate, autoplay = false))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SOCIAL)
            .setGroup(GROUP_KEY)
            .setShowWhen(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    local.getString(R.string.play),
                    releaseIntent(context, candidate, autoplay = true),
                ).build(),
            )
        if (artwork != null) {
            builder.setLargeIcon(artwork)
            builder.setStyle(
                Notification.BigPictureStyle()
                    .bigPicture(artwork)
                    .bigLargeIcon(null as Bitmap?),
            )
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(text))
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false
        return runCatching {
            manager.notify(
                ReleaseLogic.notificationTag(candidate.id),
                ReleaseLogic.NOTIFICATION_ID,
                builder.build(),
            )
            true
        }.getOrDefault(false)
    }

    /** Group summary for a check that found several new releases. */
    fun postSummary(context: Context, releases: List<ReleaseChecker.NotifiedRelease>) {
        if (releases.size < 2 || !canNotify(context)) return
        ensureChannel(context)
        val local = localized(context)
        val style = Notification.InboxStyle()
        releases.forEach { release ->
            val type = typeLabel(local, release.candidate.type)
            style.addLine(
                buildString {
                    append(release.candidate.artistName)
                    append(" · ")
                    append(release.candidate.title)
                    if (type != null) append(" · ").append(type)
                },
            )
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = "euristic://library".toUri()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                local.resources.getQuantityString(
                    R.plurals.release_notif_summary,
                    releases.size,
                    releases.size,
                ),
            )
            .setStyle(style)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    ReleaseLogic.SUMMARY_NOTIFICATION_ID,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setAutoCancel(true)
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            .build()
        val _ = runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(ReleaseLogic.SUMMARY_NOTIFICATION_ID, notification)
        }
    }

    /**
     * Download + downsample release artwork for BigPicture. Bounded
     * bytes and pixels; any failure returns null and the notification
     * simply posts without a picture.
     */
    suspend fun fetchArtwork(url: String): Bitmap? {
        if (!url.startsWith("https://")) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(RendererParser.resizeArtwork(url, ARTWORK_MAX_PX))
                    .header("User-Agent", Http.USER_AGENT)
                    .build()
                Http.fastClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.body?.bytes() ?: return@use null
                    if (bytes.size > MAX_ARTWORK_BYTES) return@use null
                    decodeDownsampled(bytes)
                }
            }.getOrNull()
        }
    }

    private fun decodeDownsampled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= ARTWORK_MAX_PX ||
            bounds.outHeight / (sample * 2) >= ARTWORK_MAX_PX
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
