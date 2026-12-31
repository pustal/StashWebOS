package io.github.pustal.stashwebos

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

/**
 * Picture-in-picture: the app shrinks to a small window over other apps,
 * showing only the video (the page hides everything else, see `.pip` in
 * src/styles/app.css).
 *
 * - The player's "Small window" button shrinks it on demand.
 * - Leaving the app (Home, a swipe up) while a video plays shrinks it too:
 *   by itself on Android 12+, from [onUserLeaveHint] before.
 * - The small window has a play/pause button, which is sent to the page as
 *   the remote's play/pause key.
 *
 * The page reports whether a video plays and its size through [update], so
 * the window has the video's shape and the button the right icon.
 * Needs Android 8 (API 26); on older devices and TVs without the feature,
 * [supported] is false and the page doesn't offer it.
 */
class PipController(private val activity: MainActivity) {

    /** Whether this device can show picture-in-picture (Android 8 or newer, and the feature). */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.O)
    val supported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** Whether a video is playing (as the page last said). */
    private var playing = false

    /** The video's shape, within the limits Android accepts. */
    private var aspect = Rational(16, 9)

    /** The small window's play/pause button. */
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            activity.sendKey(WEBOS_PLAY_PAUSE)
        }
    }

    /** Starts listening to the small window's button (call from onCreate). */
    fun register() {
        if (!supported) return
        ContextCompat.registerReceiver(
            activity, receiver, IntentFilter(ACTION_PLAY_PAUSE), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** Stops listening (call from onDestroy). */
    fun unregister() {
        if (supported) activity.unregisterReceiver(receiver)
    }

    /**
     * What plays now, from the page.
     * @param width  the video's width in pixels (0 when not known yet)
     */
    fun update(playing: Boolean, width: Int, height: Int) {
        this.playing = playing
        if (width > 0 && height > 0) aspect = clamp(Rational(width, height))
        if (supported) activity.setPictureInPictureParams(params())
    }

    /**
     * Shrinks to the small window.
     * @return false when the device can't, or refused
     */
    fun enter(): Boolean {
        if (!supported) return false
        return try {
            activity.enterPictureInPictureMode(params())
        } catch (e: IllegalStateException) {
            false // e.g. turned off for this app in Android's settings
        }
    }

    /** Leaving the app while a video plays: shrink (Android 12+ does it by itself). */
    fun onUserLeaveHint() {
        if (playing && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enter()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun params(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(aspect)
            .setActions(listOf(playPauseAction()))
        videoRect()?.let { builder.setSourceRectHint(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(playing)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun playPauseAction(): RemoteAction {
        val intent = Intent(ACTION_PLAY_PAUSE).setPackage(activity.packageName)
        val pending = PendingIntent.getBroadcast(activity, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val label = if (playing) "Pause" else "Play"
        val icon = Icon.createWithResource(activity, if (playing) R.drawable.ic_pip_pause else R.drawable.ic_pip_play)
        return RemoteAction(icon, label, label, pending)
    }

    /**
     * Where the video is on screen, for the shrinking animation: the player
     * fills the window and fits the video in it, centred.
     */
    private fun videoRect(): Rect? {
        val view = activity.window.decorView
        val w = view.width
        val h = view.height
        if (w == 0 || h == 0) return null
        val ratio = aspect.toFloat()
        return if (w.toFloat() / h > ratio) {
            val vw = (h * ratio).toInt()
            Rect((w - vw) / 2, 0, (w + vw) / 2, h)
        } else {
            val vh = (w / ratio).toInt()
            Rect(0, (h - vh) / 2, w, (h + vh) / 2)
        }
    }

    /** Android refuses shapes wider than 2.39:1 or taller than 1:2.39. */
    private fun clamp(r: Rational): Rational = when {
        r.toFloat() > MAX_RATIO.toFloat() -> MAX_RATIO
        r.toFloat() < MIN_RATIO.toFloat() -> MIN_RATIO
        else -> r
    }

    private companion object {
        const val ACTION_PLAY_PAUSE = "io.github.pustal.stashwebos.PIP_PLAY_PAUSE"
        /** The webOS play/pause key code (src/util/keys.js). */
        const val WEBOS_PLAY_PAUSE = 179
        val MAX_RATIO = Rational(239, 100)
        val MIN_RATIO = Rational(100, 239)
    }
}
