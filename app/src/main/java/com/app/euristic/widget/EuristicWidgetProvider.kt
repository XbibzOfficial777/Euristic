package com.app.euristic.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.app.euristic.MainActivity
import com.app.euristic.R
import com.app.euristic.playback.EuristicPlaybackService
import com.google.common.util.concurrent.MoreExecutors

/**
 * Home-screen widget: shows current title/artist and play state, with
 * previous / play-pause / next controls wired to the media session through
 * a MediaController. State is cached in preferences so the widget renders
 * instantly and survives process death; playback updates arrive via
 * [ACTION_UPDATE] broadcasts.
 */
open class EuristicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildViews(context))
        }
        refreshFromSession(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_UPDATE -> {
                val prefs = prefs(context)
                prefs.edit {
                    putString(KEY_TITLE, intent.getStringExtra(EXTRA_TITLE) ?: prefs.getString(KEY_TITLE, ""))
                    putString(KEY_ARTIST, intent.getStringExtra(EXTRA_ARTIST) ?: prefs.getString(KEY_ARTIST, ""))
                    putBoolean(KEY_PLAYING, intent.getBooleanExtra(EXTRA_PLAYING, prefs.getBoolean(KEY_PLAYING, false)))
                }
                updateAll(context)
            }
            ACTION_PLAY_PAUSE, ACTION_NEXT, ACTION_PREVIOUS -> {
                withController(context) { controller ->
                    when (intent.action) {
                        ACTION_PLAY_PAUSE ->
                            if (controller.isPlaying) controller.pause() else controller.play()
                        ACTION_NEXT -> controller.seekToNextMediaItem()
                        ACTION_PREVIOUS -> controller.seekToPreviousMediaItem()
                    }
                    saveState(context, controller)
                    updateAll(context)
                }
            }
        }
    }

    private fun refreshFromSession(context: Context) {
        withController(context) { controller ->
            saveState(context, controller)
            updateAll(context)
        }
    }

    // Service class is marked @UnstableApi for its internal Media3 use;
    // referencing it by class literal here is safe.
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    private fun withController(context: Context, block: (MediaController) -> Unit) {
        val _ = runCatching {
            val token = SessionToken(
                context,
                ComponentName(context, EuristicPlaybackService::class.java),
            )
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener(
                {
                    val _ = runCatching {
                        val controller = future.get()
                        block(controller)
                        controller.release()
                    }
                },
                MoreExecutors.directExecutor(),
            )
        }
    }

    private fun saveState(context: Context, controller: MediaController) {
        val metadata = controller.mediaMetadata
        prefs(context).edit {
            putString(KEY_TITLE, metadata.title?.toString().orEmpty())
            putString(KEY_ARTIST, metadata.artist?.toString().orEmpty())
            putBoolean(KEY_PLAYING, controller.isPlaying)
        }
    }

    private fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            ComponentName(context, EuristicWidgetProvider::class.java),
        )
        ids.forEach { id -> manager.updateAppWidget(id, buildViews(context)) }
    }

    private fun buildViews(context: Context): RemoteViews {
        val prefs = prefs(context)
        val title = prefs.getString(KEY_TITLE, "").orEmpty()
        val artist = prefs.getString(KEY_ARTIST, "").orEmpty()
        val playing = prefs.getBoolean(KEY_PLAYING, false)
        return RemoteViews(context.packageName, R.layout.widget_euristic).apply {
            setTextViewText(
                R.id.widget_title,
                title.ifBlank { context.getString(R.string.app_name) },
            )
            setTextViewText(
                R.id.widget_artist,
                artist.ifBlank { context.getString(R.string.widget_nothing) },
            )
            setImageViewResource(
                R.id.widget_play,
                if (playing) android.R.drawable.ic_media_pause
                else android.R.drawable.ic_media_play,
            )
            setContentDescription(
                R.id.widget_play,
                context.getString(if (playing) R.string.pause else R.string.play),
            )
            setContentDescription(R.id.widget_prev, context.getString(R.string.previous))
            setContentDescription(R.id.widget_next, context.getString(R.string.next))
            setContentDescription(R.id.widget_root, context.getString(R.string.widget_open_app))
            setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 0,
                    Intent(context, MainActivity::class.java)
                        .setAction("com.app.euristic.action.NOW_PLAYING")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            setOnClickPendingIntent(R.id.widget_play, actionIntent(context, ACTION_PLAY_PAUSE, 1))
            setOnClickPendingIntent(R.id.widget_next, actionIntent(context, ACTION_NEXT, 2))
            setOnClickPendingIntent(R.id.widget_prev, actionIntent(context, ACTION_PREVIOUS, 3))
        }
    }

    private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, EuristicWidgetControlReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        const val ACTION_UPDATE = "com.app.euristic.widget.UPDATE"
        const val ACTION_PLAY_PAUSE = "com.app.euristic.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "com.app.euristic.widget.NEXT"
        const val ACTION_PREVIOUS = "com.app.euristic.widget.PREVIOUS"
        const val EXTRA_TITLE = "title"
        const val EXTRA_ARTIST = "artist"
        const val EXTRA_PLAYING = "playing"
        private const val PREFS = "euristic_widget"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_PLAYING = "playing"

        /** Called by playback/UI code when the current song or state changes. */
        fun notifyState(context: Context, title: String, artist: String, playing: Boolean) {
            context.sendBroadcast(
                Intent(context, EuristicWidgetControlReceiver::class.java)
                    .setAction(ACTION_UPDATE)
                    .putExtra(EXTRA_TITLE, title)
                    .putExtra(EXTRA_ARTIST, artist)
                    .putExtra(EXTRA_PLAYING, playing),
            )
        }
    }
}

/**
 * Non-exported twin receiving widget control/update actions. The exported
 * provider above only accepts APPWIDGET_UPDATE from the system, so other
 * apps cannot broadcast PLAY_PAUSE/NEXT or fake the widget title.
 */
class EuristicWidgetControlReceiver : EuristicWidgetProvider()
