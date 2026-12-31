package io.github.pustal.stashwebos

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import androidx.media.app.NotificationCompat.MediaStyle
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The media notification, and everything else that follows a media session:
 * the lock screen controls, headset and Bluetooth buttons, Android TV's
 * "now playing" card.
 *
 * The page's player reports what plays (src/host.js: mediaStart,
 * mediaState, mediaStop); the buttons go back to it as commands ("play",
 * "seek"…, see [command]). The notification itself is held by
 * [PlaybackService], a foreground service, so Android doesn't stop the app
 * while it plays in the background.
 *
 * Buttons: back, (previous in the play queue), play/pause, (next), forward,
 * and a seek bar where Android draws one (13 and newer).
 */
class MediaNotifier(private val activity: MainActivity) {

    /** What the notification shows about the video (see MediaInfo in src/host.js). */
    private data class Info(
        val title: String,
        val artist: String,
        val artwork: String,
        val durationMs: Long,
        val live: Boolean,
        val hasPrevious: Boolean,
        val hasNext: Boolean,
        val background: Boolean,
    )

    private val session = MediaSessionCompat(activity, "Stash").apply {
        setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = command("play")
            override fun onPause() = command("pause")
            override fun onStop() = command("pause")
            override fun onRewind() = command("back")
            override fun onFastForward() = command("forward")
            override fun onSkipToPrevious() = command("previous")
            override fun onSkipToNext() = command("next")
            override fun onSeekTo(pos: Long) = command("seek", pos / 1000.0)
            override fun onCustomAction(action: String, extras: android.os.Bundle?) = command(action)
        })
    }

    private val loader = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var info: Info? = null
    private var artwork: Bitmap? = null
    private var playing = false
    private var positionMs = 0L
    private var rate = 1f

    /** Pending removal after mediaStop (cancelled when the next video starts). */
    private val stopLater = Runnable { hideNow() }

    init {
        current = WeakReference(this)
        NotificationManagerCompat.from(activity).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Playback")
                .setDescription("Controls for the video playing")
                .setShowBadge(false)
                .build(),
        )
    }

    /** A video is open in the player. */
    val active: Boolean get() = info != null

    /**
     * A video is open and "Keep playing in the background" is on: the page
     * must keep running when the app is left or the screen locks, so the
     * sound goes on and the lock screen's buttons still work.
     */
    fun keepsRunning(): Boolean = info?.background == true

    /** The player opened a video (JSON from the page). */
    fun start(json: String) {
        val parsed = try {
            val o = JSONObject(json)
            Info(
                title = o.optString("title"),
                artist = o.optString("artist"),
                artwork = o.optString("artwork"),
                durationMs = (o.optDouble("duration", 0.0) * 1000).toLong(),
                live = o.optBoolean("live"),
                hasPrevious = o.optBoolean("hasPrevious"),
                hasNext = o.optBoolean("hasNext"),
                background = o.optBoolean("background"),
            )
        } catch (e: JSONException) {
            return
        }
        main.removeCallbacks(stopLater)
        info = parsed
        artwork = null
        playing = false
        positionMs = 0
        session.isActive = true
        updateMetadata()
        updateState()
        show()
        loadArtwork(parsed.artwork)
    }

    /** Playing or not, and where (seconds), from the page. */
    fun state(playing: Boolean, position: Double, duration: Double, rate: Double) {
        val i = info ?: return
        this.playing = playing
        positionMs = (position * 1000).toLong()
        this.rate = if (rate > 0) rate.toFloat() else 1f
        val durationMs = (duration * 1000).toLong()
        if (!i.live && durationMs > 0 && durationMs != i.durationMs) {
            info = i.copy(durationMs = durationMs)
            updateMetadata()
        }
        updateState()
        refresh()
    }

    /**
     * The player closed. The notification goes a moment later, so the next
     * scene in the play queue can take it over without it disappearing.
     */
    fun stop() {
        main.removeCallbacks(stopLater)
        main.postDelayed(stopLater, STOP_DELAY_MS)
    }

    private fun hideNow() {
        info = null
        playing = false
        session.isActive = false
        hide()
    }

    /** Shows the notification (starts the service holding it). Only while the app is visible. */
    fun show() {
        if (info == null) return
        val service = PlaybackService.running()
        if (service != null) {
            service.refresh()
            return
        }
        try {
            ContextCompat.startForegroundService(activity, Intent(activity, PlaybackService::class.java))
        } catch (e: IllegalStateException) {
            // Android 12+ refuses to start it from the background; it shows
            // again when the app comes back (MainActivity.onStart).
        }
    }

    /** Removes the notification (stops the service). */
    fun hide() {
        activity.stopService(Intent(activity, PlaybackService::class.java))
    }

    /** Frees the session (from onDestroy). */
    fun release() {
        main.removeCallbacks(stopLater)
        hideNow()
        session.release()
        loader.shutdownNow()
        if (current?.get() === this) current = null
    }

    /** Redraws the notification if it is up. */
    private fun refresh() {
        PlaybackService.running()?.refresh()
    }

    /** Sends a button to the page's player. */
    fun command(name: String, value: Double = 0.0) {
        activity.sendToPage("window.stashHost.media(${Updater.jsString(name)}, $value)")
    }

    private fun updateMetadata() {
        val i = info ?: return
        val meta = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, i.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, i.artist)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, if (i.live) -1L else i.durationMs)
        artwork?.let {
            meta.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
            meta.putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, it)
        }
        session.setMetadata(meta.build())
    }

    private fun updateState() {
        val i = info ?: return
        var actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP
        if (!i.live) {
            actions = actions or PlaybackStateCompat.ACTION_SEEK_TO or
                PlaybackStateCompat.ACTION_REWIND or PlaybackStateCompat.ACTION_FAST_FORWARD
        }
        if (i.hasPrevious) actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
        if (i.hasNext) actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
        val state = PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(
                if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                positionMs,
                if (playing) rate else 0f,
                SystemClock.elapsedRealtime(),
            )
        // Android 13+ draws the notification's buttons from the session; back
        // and forward only show as custom actions there.
        if (!i.live) {
            state.addCustomAction("back", "Back", R.drawable.ic_media_back)
            state.addCustomAction("forward", "Forward", R.drawable.ic_media_forward)
        }
        session.setPlaybackState(state.build())
    }

    /** The notification as it should look now (built by the service). */
    fun notification(): Notification {
        val i = info
        val builder = NotificationCompat.Builder(activity, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(i?.title ?: "Stash")
            .setContentText(i?.artist ?: "")
            .setLargeIcon(artwork)
            .setContentIntent(openApp())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setOngoing(playing)
        val compact = mutableListOf<Int>()
        var index = 0
        fun add(icon: Int, label: String, command: String, inCompact: Boolean) {
            builder.addAction(icon, label, PlaybackService.commandIntent(activity, command))
            if (inCompact) compact.add(index)
            index += 1
        }
        if (i != null && !i.live) add(R.drawable.ic_media_back, "Back", "back", true)
        if (i?.hasPrevious == true) add(R.drawable.ic_media_previous, "Previous", "previous", false)
        if (playing) add(R.drawable.ic_pip_pause, "Pause", "pause", true)
        else add(R.drawable.ic_pip_play, "Play", "play", true)
        if (i?.hasNext == true) add(R.drawable.ic_media_next, "Next", "next", false)
        if (i != null && !i.live) add(R.drawable.ic_media_forward, "Forward", "forward", true)
        builder.setStyle(
            MediaStyle()
                .setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(*compact.take(3).toIntArray()),
        )
        return builder.build()
    }

    /** Tapping the notification brings the app back. */
    private fun openApp(): PendingIntent {
        val intent = Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        return PendingIntent.getActivity(activity, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Fetches the thumbnail (shrunk) for the notification and the lock screen. */
    private fun loadArtwork(url: String) {
        if (!url.startsWith("https://")) return
        loader.execute {
            val bitmap = try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = ARTWORK_TIMEOUT_MS
                connection.readTimeout = ARTWORK_TIMEOUT_MS
                try {
                    connection.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                null
            } ?: return@execute
            val scaled = shrink(bitmap)
            main.post {
                if (info?.artwork != url) return@post // another video started meanwhile
                artwork = scaled
                updateMetadata()
                refresh()
            }
        }
    }

    /** Keeps the artwork small: notifications don't need more, and it is kept in memory. */
    private fun shrink(b: Bitmap): Bitmap {
        val longest = maxOf(b.width, b.height)
        if (longest <= ARTWORK_PX) return b
        val scale = ARTWORK_PX.toFloat() / longest
        return b.scale((b.width * scale).toInt(), (b.height * scale).toInt())
    }

    companion object {
        const val CHANNEL_ID = "playback"
        private const val STOP_DELAY_MS = 2000L
        private const val ARTWORK_TIMEOUT_MS = 15_000
        private const val ARTWORK_PX = 512

        private var current: WeakReference<MediaNotifier>? = null

        /** The app's notifier, if the app is running (for [PlaybackService]). */
        fun current(): MediaNotifier? = current?.get()
    }
}
