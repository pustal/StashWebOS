package io.github.pustal.stashwebos

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.io.File

/**
 * Plays the scene with Media3 ExoPlayer, under the (transparent) WebView.
 *
 * Why not the page's own `<video>`: Android's WebView didn't send the
 * element's requests to a Stash server at a private http address (the server
 * never saw them, and every source failed), and it plays few formats.
 * ExoPlayer, as other Android Stash clients use, fetches the video itself,
 * plays MP4, MKV, WebM and HLS, and uses the device's hardware decoders
 * (HEVC, AV1 where there is one), so far fewer scenes need a transcode.
 *
 * The page keeps its own controls: src/player/nativeVideo.js stands in for
 * the `<video>` element and calls the methods here through [HostBridge];
 * what happens is reported back as the usual media events (play, playing,
 * pause, waiting, canplay, loadedmetadata, timeupdate, progress, seeked,
 * ratechange, ended, error) through `window.stashHost.video(event, state)`.
 *
 * Every method must be called on the main thread.
 */
@SuppressLint("UnsafeOptInUsageError")
class NativeVideo(
    private val context: Context,
    /** Runs a script in the page (MainActivity.sendToPage). */
    private val toPage: (String) -> Unit,
) {
    /** The surface (and subtitles); added to the layout under the WebView. */
    val view: PlayerView = PlayerView(context).apply {
        useController = false
        setShutterBackgroundColor(Color.BLACK)
        setBackgroundColor(Color.BLACK)
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        keepScreenOn = false
        visibility = View.GONE
    }

    private var player: ExoPlayer? = null
    private val handler = Handler(Looper.getMainLooper())

    /** The address and subtitles of what is loaded (subtitles need a reload). */
    private var currentUrl: String? = null
    private var subtitleFile: File? = null

    /** True once the current item reported loadedmetadata / canplay. */
    private var announcedMetadata = false
    private var announcedCanPlay = false
    private var seeking = false

    /** Sends timeupdate and progress while something is loaded. */
    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (p.isPlaying) send("timeupdate")
            send("progress")
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> send("waiting")
                Player.STATE_READY -> {
                    if (!announcedMetadata) {
                        announcedMetadata = true
                        send("loadedmetadata")
                        send("durationchange")
                    }
                    if (!announcedCanPlay) {
                        announcedCanPlay = true
                        send("canplay")
                    }
                    if (seeking) {
                        seeking = false
                        send("seeked")
                    }
                }
                Player.STATE_ENDED -> send("ended")
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) send("playing")
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            send(if (playWhenReady) "play" else "pause")
        }

        override fun onPlaybackParametersChanged(params: PlaybackParameters) {
            send("ratechange")
        }

        override fun onPlayerError(error: PlaybackException) {
            lastError = error
            send("error")
        }
    }

    /** The last playback error, reported as the element's `error`. */
    private var lastError: PlaybackException? = null

    /**
     * Loads [url] and starts playing at [startMs].
     * @param url a Stash stream address (direct file, MP4 or HLS transcode)
     */
    fun load(url: String, startMs: Long) {
        val p = player ?: create()
        currentUrl = url
        lastError = null
        announcedMetadata = false
        announcedCanPlay = false
        seeking = false
        view.visibility = View.VISIBLE
        p.setMediaItem(mediaItem(url), startMs.coerceAtLeast(0))
        p.prepare()
        p.playWhenReady = true
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    fun play() {
        val p = player ?: return
        // After an error, play() tries the same item again, as a <video> would.
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        p.playWhenReady = true
    }

    fun pause() {
        player?.playWhenReady = false
    }

    fun seek(positionMs: Long) {
        val p = player ?: return
        seeking = true
        p.seekTo(positionMs.coerceAtLeast(0))
        send("seeking")
    }

    fun setRate(rate: Float) {
        player?.setPlaybackSpeed(rate.coerceIn(0.25f, 4f))
    }

    /**
     * Shows subtitles from WebVTT [vtt] (the page already fetched and
     * shifted them), or none when it is blank. ExoPlayer takes side-loaded
     * subtitles only as part of the media item, so the item is set again at
     * the same position.
     */
    fun setSubtitles(vtt: String) {
        subtitleFile?.delete()
        subtitleFile = if (vtt.isBlank()) null else
            File(context.cacheDir, "subtitles-${System.currentTimeMillis()}.vtt").apply { writeText(vtt) }
        val p = player ?: return
        val url = currentUrl ?: return
        val position = p.currentPosition
        val playing = p.playWhenReady
        p.setMediaItem(mediaItem(url), position)
        p.prepare()
        p.playWhenReady = playing
    }

    /** Stops and frees the player (leaving the player screen, or closing the app). */
    fun stop() {
        handler.removeCallbacks(ticker)
        player?.removeListener(listener)
        player?.release()
        player = null
        currentUrl = null
        subtitleFile?.delete()
        subtitleFile = null
        view.player = null
        view.visibility = View.GONE
    }

    /** What the page's stand-in element reports: times in seconds. */
    fun state(): JSONObject {
        val p = player
        val json = JSONObject()
        if (p == null) {
            json.put("t", 0).put("d", 0).put("b", 0).put("paused", true).put("rs", 0)
            return json
        }
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        json.put("t", p.currentPosition / 1000.0)
        json.put("d", duration / 1000.0)
        json.put("b", p.bufferedPosition / 1000.0)
        json.put("paused", !p.playWhenReady)
        json.put("seeking", seeking)
        json.put("rate", p.playbackParameters.speed.toDouble())
        json.put("ended", p.playbackState == Player.STATE_ENDED)
        json.put("w", p.videoSize.width)
        json.put("h", p.videoSize.height)
        // HTMLMediaElement.readyState: 0 nothing, 1 metadata, 4 enough to play.
        json.put(
            "rs",
            when {
                p.playbackState == Player.STATE_READY -> 4
                announcedMetadata -> 1
                else -> 0
            },
        )
        lastError?.let { json.put("err", errorJson(it)) }
        return json
    }

    private fun create(): ExoPlayer {
        // Plain http to a home server is allowed (see network_security_config.xml);
        // redirects between http and https are followed.
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)
            .setUserAgent("Stash for Android")
        val p = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setHandleAudioBecomingNoisy(true)
            .build()
        p.addListener(listener)
        view.player = p
        player = p
        return p
    }

    private fun mediaItem(url: String): MediaItem {
        val builder = MediaItem.Builder().setUri(url)
        // Stash's HLS address has no .m3u8 ending ExoPlayer could go by.
        if (url.contains(".m3u8")) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        subtitleFile?.let {
            builder.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(it))
                        .setMimeType(MimeTypes.TEXT_VTT)
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build(),
                ),
            )
        }
        return builder.build()
    }

    /** Sends one media event and the state with it to the page. */
    private fun send(event: String) {
        toPage("window.stashHost && window.stashHost.video('$event', ${state()})")
    }

    companion object {
        /** How often timeupdate and progress are sent while playing (a <video> fires about every 250 ms). */
        private const val TICK_MS = 250L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 60_000

        /**
         * The error as the page's MediaError: code 2 network, 3 decode,
         * 4 format not supported or refused; message names ExoPlayer's error
         * and the underlying cause (e.g. an HTTP status).
         */
        fun errorJson(e: PlaybackException): JSONObject {
            val code = when (e.errorCode) {
                in 2000..2999 -> if (e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                    e.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) 4 else 2
                in 3000..3999 -> 4 // parsing: not a format ExoPlayer reads
                in 4000..4999 -> 3 // decoding
                else -> 4
            }
            val cause = generateSequence(e.cause) { it.cause }.mapNotNull { it.message }.firstOrNull()
            val message = e.errorCodeName + (if (cause != null) ": $cause" else "")
            return JSONObject().put("code", code).put("message", message.take(300))
        }
    }
}
