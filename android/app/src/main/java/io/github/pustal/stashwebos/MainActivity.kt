package io.github.pustal.stashwebos

import android.annotation.SuppressLint
import android.content.Intent
import android.app.UiModeManager
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import java.lang.ref.WeakReference

/**
 * The whole app: a full-screen WebView showing the web app that also runs
 * on webOS (built into ../dist and packed into the APK's assets).
 *
 * The page is served from https://appassets.androidplatform.net/ instead of
 * file://, so it is an ordinary secure origin: storage, IndexedDB (the
 * thumbnail cache) and crypto (the PIN lock) behave as on a TV. A Stash
 * server at home usually speaks plain http, which a secure page may not
 * reach by default ("mixed content"); the WebView is told to allow it, and
 * Android to allow plain http at all (res/xml/network_security_config.xml).
 * The page only ever talks to the server address the user typed.
 *
 * Keys: a WebView hands the D-pad and OK to the page by itself. Back, the
 * media keys and the colour keys it doesn't, so they are passed on here as
 * the webOS key codes the page understands (see src/host.js).
 *
 * The screen turns with the device (see the manifest); the WebView just
 * resizes and the page switches between its phone and TV layouts.
 */
class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView

    /** Installs updates found on GitHub (see Updater.kt). */
    lateinit var updater: Updater
        private set

    /** Picture-in-picture (see PipController.kt). */
    lateinit var pip: PipController
        private set

    /** The media notification and lock-screen controls (see MediaNotifier.kt). */
    lateinit var media: MediaNotifier
        private set

    /** Plays scenes natively, under the page (see [NativeVideo]). */
    lateinit var video: NativeVideo
        private set

    /** The app is a picture-in-picture window (so onStop means it was closed). */
    private var pipShown = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        goFullScreen()

        // Inspect the page with chrome://inspect in debug builds.
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        val assets = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            // Transparent, so the native video under it shows through where
            // the page draws nothing (its player screen); every other screen
            // paints its own background.
            setBackgroundColor(Color.TRANSPARENT)
            isFocusable = true
            isFocusableInTouchMode = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            // Videos start from the remote's OK, which isn't a "user gesture" to a WebView.
            settings.mediaPlaybackRequiresUserGesture = false
            // The user's own Stash server, often http://<address at home>:9999,
            // from this https page: allowed (see the class comment).
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            // The page sizes itself from the viewport width (see index.html).
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = AppWebViewClient(assets)
            addJavascriptInterface(HostBridge(this@MainActivity), "AndroidHost")
        }
        updater = Updater(this)
        pip = PipController(this)
        pip.register()
        media = MediaNotifier(this)
        video = NativeVideo(this) { script -> sendToPage(script) }

        // The page fills the screen, but stays clear of a camera cut-out
        // (Android 15 and newer draw every app edge to edge).
        val root = FrameLayout(this).apply {
            setBackgroundColor(BACKGROUND)
            addView(video.view, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            addView(webView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            view.setPadding(cutout.left, cutout.top, cutout.right, cutout.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
        running = WeakReference(this)

        // Back (the remote's button, the phone's gesture or button) goes to
        // the page, which goes back a screen or asks before closing.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = sendKey(WEBOS_BACK)
        })

        if (savedInstanceState == null) webView.loadUrl(START_URL)
        else webView.restoreState(savedInstanceState)
        webView.requestFocus()
    }

    /** Hides the status and navigation bars; a swipe from an edge shows them for a moment. */
    private fun goFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goFullScreen()
    }

    /**
     * Passes the keys a WebView keeps to itself on to the page. Key-ups of
     * those keys are swallowed too, so nothing else reacts to them.
     *
     * Lint's RestrictedApi warning here is a known false alarm: overriding
     * Activity.dispatchKeyEvent is public API, androidx only marks its own
     * internal override.
     */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val webOsCode = KEY_MAP[event.keyCode] ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) sendKey(webOsCode)
        return true
    }

    /** Delivers a key to the page as a webOS key code (see src/host.js). */
    fun sendKey(webOsCode: Int) {
        sendToPage("window.stashHost.key($webOsCode)")
    }

    /**
     * Runs a call into the page (from any thread), once the page has set up
     * `window.stashHost`.
     */
    fun sendToPage(script: String) {
        runOnUiThread {
            if (!isDestroyed) webView.evaluateJavascript("window.stashHost && $script", null)
        }
    }

    /**
     * The page's player started or stopped: the screen stays on while a
     * video plays, and picture-in-picture follows it.
     */
    fun setPlayback(playing: Boolean, width: Int, height: Int) {
        if (playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pip.update(playing, width, height)
    }

    /**
     * True on Android TV, Google TV and Fire TV. The page then always uses
     * its TV layout.
     */
    fun isTv(): Boolean {
        val uiMode = getSystemService(UI_MODE_SERVICE) as UiModeManager
        return uiMode.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    /** Home or a swipe up while a video plays: picture-in-picture. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pip.onUserLeaveHint()
    }

    /** The page shows only the video in the small window. */
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipShown = isInPictureInPictureMode
        sendToPage("window.stashHost.pipChanged($isInPictureInPictureMode)")
    }

    /** True while the app is a picture-in-picture window. */
    private fun inPip(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode

    /** Opens a web page in the device's browser, if it has one. */
    fun openInBrowser(url: String) {
        val uri = url.toUri()
        if (uri.scheme != "https" && uri.scheme != "http") return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: android.content.ActivityNotFoundException) {
            // Many TVs have no browser; the page also shows the link as a QR code.
        }
    }

    // The page learns it is hidden from these (it pauses the video and saves
    // where it stopped, as on webOS). WebView.onPause() also stops its media,
    // so it is skipped while the video must go on:
    // - in picture-in-picture the app is "paused" but still on screen, until
    //   the small window is closed (onStop);
    // - with "Keep playing in the background", leaving the app or locking
    //   the screen (which pauses the app first) keeps the page running.
    override fun onPause() {
        if (!inPip() && !media.keepsRunning()) webView.onPause()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        media.show() // if a video is open (it may have been hidden in onStop)
    }

    override fun onStop() {
        when {
            pipShown -> {
                // The small window was closed: stop the sound as well.
                pipShown = false
                media.command("pause")
                video.pause()
                webView.onPause()
            }
            media.keepsRunning() -> Unit // goes on; the notification and lock screen control it
            else -> {
                // The page pauses too (it sees the app hidden), but its
                // scripts may already be stopped: pause the video here.
                video.pause()
                webView.onPause()
                media.hide()
            }
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        if (current() === this) running = null
        pip.unregister()
        media.release()
        video.stop()
        webView.removeJavascriptInterface("AndroidHost")
        webView.destroy()
        super.onDestroy()
    }

    /**
     * Serves the bundled app, and sends links to other sites to the
     * browser instead of opening them inside the app.
     */
    private inner class AppWebViewClient(private val assets: WebViewAssetLoader) : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            assets.shouldInterceptRequest(request.url)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.host == APP_HOST) return false
            openInBrowser(request.url.toString())
            return true
        }
    }

    companion object {
        /** The running activity, for news from the package installer (weak: no leak). */
        private var running: WeakReference<MainActivity>? = null

        /** The running activity, if any (see InstallResultReceiver). */
        fun current(): MainActivity? = running?.get()

        /** WebViewAssetLoader's default host. */
        private const val APP_HOST = "appassets.androidplatform.net"
        private const val START_URL = "https://$APP_HOST/assets/index.html"
        /** --bg in src/styles/app.css. */
        private const val BACKGROUND = 0xFF1D1526.toInt()
        /** The webOS Back key code (src/util/keys.js). */
        private const val WEBOS_BACK = 461

        /** Android key codes → the webOS key codes the page handles (src/util/keys.js). */
        private val KEY_MAP: Map<Int, Int> = mapOf(
            KeyEvent.KEYCODE_MEDIA_PLAY to 415,
            KeyEvent.KEYCODE_MEDIA_PAUSE to 19,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to 179,
            KeyEvent.KEYCODE_HEADSETHOOK to 179,
            KeyEvent.KEYCODE_MEDIA_STOP to 413,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD to 417,
            KeyEvent.KEYCODE_MEDIA_REWIND to 412,
            KeyEvent.KEYCODE_CHANNEL_UP to 33,
            KeyEvent.KEYCODE_CHANNEL_DOWN to 34,
            KeyEvent.KEYCODE_PROG_RED to 403,
            KeyEvent.KEYCODE_PROG_GREEN to 404,
            KeyEvent.KEYCODE_PROG_YELLOW to 405,
            KeyEvent.KEYCODE_PROG_BLUE to 406,
            // Previous / Next in the play queue are Green / Blue in the player.
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to 404,
            KeyEvent.KEYCODE_MEDIA_NEXT to 406,
        )
    }
}
