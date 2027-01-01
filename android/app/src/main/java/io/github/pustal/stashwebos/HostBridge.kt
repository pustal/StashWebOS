package io.github.pustal.stashwebos

import android.webkit.JavascriptInterface
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * `window.AndroidHost` in the page (see src/host.js): what the web app asks
 * of the Android app. JavaScript calls arrive on a WebView thread, so each
 * one is handed to the UI thread (or, for network work, a thread of its own).
 */
class HostBridge(private val activity: MainActivity) {

    /** Closes the app (Close on the page's "Close Stash?" question). */
    @JavascriptInterface
    fun exit() {
        activity.runOnUiThread { activity.finish() }
    }

    /**
     * Signs in to Stash with a username and password (see StashLogin.kt), the
     * Android counterpart of the webOS sign-in service. The answer goes back to
     * `window.stashHost.loginDone(id, answer)`, `answer` being the webOS
     * service's JSON: `{returnValue: true, apiKey}` or
     * `{returnValue: false, errorCode, errorText}`.
     * @param id  matches the answer to the call (src/api/login.js)
     */
    @JavascriptInterface
    fun login(id: Int, serverUrl: String, username: String, password: String) {
        thread(name = "stash-login", isDaemon = true) {
            val answer = try {
                JSONObject().put("returnValue", true).put("apiKey", StashLogin.login(serverUrl, username, password))
            } catch (e: StashLogin.Failure) {
                JSONObject().put("returnValue", false).put("errorCode", e.code).put("errorText", e.message)
            } catch (e: Exception) {
                // An address the URL parser refuses, or anything unforeseen: say so rather than hang.
                JSONObject().put("returnValue", false).put("errorCode", "network")
                    .put("errorText", e.message ?: "The sign-in failed.")
            }
            activity.sendToPage("window.stashHost.loginDone($id, ${Updater.jsString(answer.toString())})")
        }
    }

    /**
     * Whether a video plays, and its size: keeps the screen on while it does,
     * and shapes the picture-in-picture window (see PipController.kt).
     */
    @JavascriptInterface
    fun setPlayback(playing: Boolean, width: Int, height: Int) {
        activity.runOnUiThread { activity.setPlayback(playing, width, height) }
    }

    /** A video opened in the player: the media notification (JSON, see MediaInfo in src/host.js). */
    @JavascriptInterface
    fun mediaStart(info: String) {
        activity.runOnUiThread { activity.media.start(info) }
    }

    /** Playing or not, and where (seconds): the notification's button and seek bar. */
    @JavascriptInterface
    fun mediaState(playing: Boolean, position: Double, duration: Double, rate: Double) {
        activity.runOnUiThread { activity.media.state(playing, position, duration, rate) }
    }

    /** The player closed. */
    @JavascriptInterface
    fun mediaStop() {
        activity.runOnUiThread { activity.media.stop() }
    }

    /** True on a TV: the page keeps its TV layout whatever the screen size (see src/host.js). */
    @JavascriptInterface
    fun isTv(): Boolean = activity.isTv()

    /** Whether picture-in-picture is available (asked once by the player). */
    @JavascriptInterface
    fun canPip(): Boolean = activity.pip.supported

    /** The player's "Small window" button. */
    @JavascriptInterface
    fun enterPip() {
        activity.runOnUiThread { activity.pip.enter() }
    }

    /** Opens a link (GitHub, Ko-fi) in the device's browser. */
    @JavascriptInterface
    fun openUrl(url: String) {
        activity.runOnUiThread { activity.openInBrowser(url) }
    }

    /** Downloads and installs a newer release (see Updater.kt and src/updates.js). */
    @JavascriptInterface
    fun installUpdate(apkUrl: String, version: String) {
        activity.runOnUiThread { activity.updater.install(apkUrl, version) }
    }

    // -----------------------------------------------------------------------
    // Native video (NativeVideo; src/player/nativeVideo.js)
    // -----------------------------------------------------------------------

    /** The page can play through [NativeVideo] (the stand-in checks for this). */
    @JavascriptInterface
    fun hasNativeVideo(): Boolean = true

    /** Loads a stream address and plays it from [startMs]. */
    @JavascriptInterface
    fun videoLoad(url: String, startMs: Double) {
        activity.runOnUiThread { activity.video.load(url, startMs.toLong()) }
    }

    @JavascriptInterface
    fun videoPlay() {
        activity.runOnUiThread { activity.video.play() }
    }

    @JavascriptInterface
    fun videoPause() {
        activity.runOnUiThread { activity.video.pause() }
    }

    /** Seeks to [positionMs] from the start of the loaded stream. */
    @JavascriptInterface
    fun videoSeek(positionMs: Double) {
        activity.runOnUiThread { activity.video.seek(positionMs.toLong()) }
    }

    @JavascriptInterface
    fun videoRate(rate: Double) {
        activity.runOnUiThread { activity.video.setRate(rate.toFloat()) }
    }

    /** Shows these WebVTT subtitles, or none when blank. */
    @JavascriptInterface
    fun videoSubtitles(vtt: String) {
        activity.runOnUiThread { activity.video.setSubtitles(vtt) }
    }

    /** Stops and hides the native video (the player screen closed). */
    @JavascriptInterface
    fun videoStop() {
        activity.runOnUiThread { activity.video.stop() }
    }
}
