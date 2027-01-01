package io.github.pustal.stashwebos

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.core.net.toUri
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches the player's video (and captions) for the WebView, so Chromium
 * never sends those requests itself.
 *
 * Why: the page is served from https://appassets.androidplatform.net/ and a
 * home Stash server sits at a private address (192.168.x.x) over plain http.
 * On phones tested, the WebView never sent the `<video>` element's requests
 * to such a server — the server logged nothing and every source failed with
 * MEDIA_ERR_SRC_NOT_SUPPORTED — while fetch() calls to it (library, images)
 * worked. Routing media through shouldInterceptRequest sidesteps whatever
 * rule the WebView applies (mixed content, private-network access, cleartext):
 * to Chromium the video is just another file of the app's own origin.
 *
 * The page asks for `https://appassets.androidplatform.net/media?u=<url>`
 * (see mediaUrl() in src/host.js). The Range header is passed on and the
 * answer's status and range headers passed back, so seeking works; the body
 * is streamed, so a live transcode starts playing as soon as it arrives.
 *
 * Runs on the WebView's request threads (never the main thread), where
 * blocking network calls are allowed.
 */
object MediaProxy {
    /** Path the page uses for proxied media. */
    const val PATH = "/media"

    /** Request headers passed on to the server. */
    private val FORWARDED_REQUEST_HEADERS = listOf("Range", "Accept", "If-Range")

    /** Response headers passed back to the WebView. */
    private val FORWARDED_RESPONSE_HEADERS =
        listOf("Content-Length", "Content-Range", "Accept-Ranges", "Cache-Control", "Last-Modified", "ETag")

    /** Time allowed to connect, and between bytes (a transcode can be slow to start). */
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000

    /** True when [request] is for proxied media. */
    fun handles(request: WebResourceRequest, appHost: String): Boolean =
        request.url.host == appHost && request.url.path == PATH

    /**
     * Fetches the address in the `u` parameter and answers with what the
     * server sent. Problems become an error response (the player then moves
     * on to its next source and shows the reason).
     */
    fun serve(request: WebResourceRequest): WebResourceResponse {
        val target = request.url.getQueryParameter("u")
            ?: return error(400, "Bad Request", "missing u parameter")
        val scheme = target.toUri().scheme
        if (scheme != "http" && scheme != "https") return error(400, "Bad Request", "only http(s) addresses are proxied")

        return try {
            val conn = (URL(target).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                // Pass bytes through as they are: no transparent gzip.
                setRequestProperty("Accept-Encoding", "identity")
                for (name in FORWARDED_REQUEST_HEADERS) {
                    request.requestHeaders.entries
                        .firstOrNull { it.key.equals(name, ignoreCase = true) }
                        ?.let { setRequestProperty(name, it.value) }
                }
            }
            val status = conn.responseCode
            // WebResourceResponse refuses redirects (3xx); HttpURLConnection
            // only stops at one that switches between http and https.
            if (status in 300..399) {
                conn.disconnect()
                return error(502, "Bad Gateway", "the server redirected to ${conn.getHeaderField("Location")}")
            }
            val body: InputStream = (if (status >= 400) conn.errorStream else conn.inputStream)
                ?: ByteArrayInputStream(ByteArray(0))
            val contentType = conn.contentType ?: "application/octet-stream"
            val headers = HashMap<String, String>()
            for (name in FORWARDED_RESPONSE_HEADERS) {
                conn.getHeaderField(name)?.let { headers[name] = it }
            }
            // WebResourceResponse needs a non-empty reason phrase.
            val reason = conn.responseMessage?.takeIf { it.isNotBlank() } ?: if (status < 400) "OK" else "Error"
            WebResourceResponse(
                contentType.substringBefore(';').trim(),
                null,
                status,
                reason,
                headers,
                ClosingStream(body, conn),
            )
        } catch (e: IOException) {
            error(502, "Bad Gateway", e.message ?: "network error")
        } catch (e: IllegalArgumentException) {
            error(400, "Bad Request", e.message ?: "bad address")
        }
    }

    /** A small plain-text error answer. */
    private fun error(status: Int, reason: String, message: String): WebResourceResponse =
        WebResourceResponse(
            "text/plain",
            "utf-8",
            status,
            reason,
            emptyMap(),
            ByteArrayInputStream(message.toByteArray()),
        )

    /** Closes the connection along with its body, when the WebView is done reading. */
    private class ClosingStream(
        private val inner: InputStream,
        private val conn: HttpURLConnection,
    ) : InputStream() {
        override fun read(): Int = inner.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)
        override fun available(): Int = inner.available()
        override fun close() {
            try {
                inner.close()
            } finally {
                conn.disconnect()
            }
        }
    }
}
