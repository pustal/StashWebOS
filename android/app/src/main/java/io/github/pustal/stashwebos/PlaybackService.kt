package io.github.pustal.stashwebos

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import java.lang.ref.WeakReference

/**
 * Holds the media notification as a foreground service while a video is
 * open, so Android keeps the app (and the sound) going when it is left with
 * "Keep playing in the background" on. The notification's buttons arrive
 * here too, and go to the player through [MediaNotifier.command].
 *
 * The service is started and stopped by [MediaNotifier]; it doesn't
 * restart by itself if Android ends it.
 */
class PlaybackService : Service() {

    override fun onCreate() {
        super.onCreate()
        running = WeakReference(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notifier = MediaNotifier.current()
        if (notifier == null || !notifier.active) {
            // Must still enter the foreground once started that way, then leave.
            if (notifier != null) goForeground(notifier)
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.getStringExtra(EXTRA_COMMAND)?.let { notifier.command(it) }
        goForeground(notifier)
        return START_NOT_STICKY
    }

    /** Redraws the notification (state, artwork, buttons). */
    fun refresh() {
        MediaNotifier.current()?.let { goForeground(it) }
    }

    private fun goForeground(notifier: MediaNotifier) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notifier.notification(), type)
    }

    /** Swiped away from the recent apps: stop the sound too. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        MediaNotifier.current()?.command("pause")
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (running?.get() === this) running = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_COMMAND = "command"

        private var running: WeakReference<PlaybackService>? = null

        /** The service, while it runs. */
        fun running(): PlaybackService? = running?.get()

        /** A notification button: sends `command` to the player through this service. */
        fun commandIntent(context: Context, command: String): PendingIntent {
            val intent = Intent(context, PlaybackService::class.java)
                .setAction("command:$command") // distinct actions keep the PendingIntents apart
                .putExtra(EXTRA_COMMAND, command)
            return PendingIntent.getService(context, command.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
