package io.github.pustal.stashwebos

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Signs in to a Stash server with a username and password and returns its API
 * key: the Android counterpart of the webOS service (services/login/stashLogin.js),
 * step for step.
 *
 * Why native code? Stash's sign-in creates a session cookie, and Stash answers
 * cross-origin requests with "Access-Control-Allow-Origin: *", which browsers
 * never combine with cookies, so the page itself can't keep a Stash session.
 * Native code has no such limit, so this:
 *
 *  1. POSTs the username and password to `<server>/login`,
 *  2. uses the session cookie it gets back to read the server's API key,
 *  3. creates an API key only if the server has none yet (an existing key is
 *     never replaced, so other clients keep working),
 *  4. returns the key. The password is not stored anywhere.
 *
 * Blocking: call it off the UI thread (HostBridge runs it on its own thread).
 */
object StashLogin {

    /** Connect and read timeouts, as in the webOS service. */
    private const val TIMEOUT_MS = 15_000

    /** A sign-in that didn't work, with the same codes the webOS service answers. */
    class Failure(val code: String, message: String) : Exception(message)

    /** A response: status, cookies set, body. */
    private class Response(val status: Int, val cookies: List<String>, val body: String)

    /**
     * Signs in and returns the API key.
     * @param serverUrl  the server's base address, e.g. http://192.168.1.10:9999
     * @throws Failure with code "network", "credentials", "http", "auth" or "graphql"
     */
    fun login(serverUrl: String, username: String, password: String): String {
        val base = serverUrl.trimEnd('/')
        val form = listOf("username" to username, "password" to password, "returnURL" to "/")
            .joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val res = try {
            request("POST", "$base/login", "application/x-www-form-urlencoded", form, cookie = null)
        } catch (e: IOException) {
            throw Failure("network", "Can't reach $base.")
        }
        if (res.status == 401) throw Failure("credentials", "Wrong username or password.")
        // Newer Stash answers 200; older versions redirect (302) after signing in.
        if (res.status != 200 && res.status != 302 && res.status != 303) {
            throw Failure("http", "Stash answered the sign-in with HTTP ${res.status}.")
        }
        val cookie = res.cookies.joinToString("; ") { it.substringBefore(';') }
        if (cookie.isEmpty()) throw Failure("credentials", "Wrong username or password.")

        val existing = graphql(base, cookie, "{ configuration { general { apiKey } } }")
            .optJSONObject("configuration")?.optJSONObject("general")?.optString("apiKey").orEmpty()
        if (existing.isNotEmpty()) return existing
        // No key yet: create one (clear: false generates a new key).
        val created = graphql(base, cookie, "mutation { generateAPIKey(input: { clear: false }) }")
            .optString("generateAPIKey")
        if (created.isEmpty()) throw Failure("graphql", "Stash did not create an API key.")
        return created
    }

    /** Runs a GraphQL query with the session cookie and returns its `data`. */
    private fun graphql(base: String, cookie: String, query: String): JSONObject {
        val res = try {
            request("POST", "$base/graphql", "application/json", JSONObject().put("query", query).toString(), cookie)
        } catch (e: IOException) {
            throw Failure("network", "Can't reach $base.")
        }
        if (res.status == 401 || res.status == 403) throw Failure("auth", "Stash did not accept the sign-in.")
        val json = try {
            JSONObject(res.body)
        } catch (e: org.json.JSONException) {
            throw Failure("http", "Unexpected answer from Stash (HTTP ${res.status}).")
        }
        val errors = json.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            throw Failure("graphql", errors.optJSONObject(0)?.optString("message") ?: "Stash refused the request.")
        }
        return json.optJSONObject("data") ?: JSONObject()
    }

    /**
     * One request. Redirects are not followed: Stash's 302 after signing in
     * carries the session cookie, which is what is wanted from it.
     */
    private fun request(method: String, url: String, contentType: String, body: String, cookie: String?): Response {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", contentType)
            if (cookie != null) connection.setRequestProperty("Cookie", cookie)
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val cookies = connection.headerFields.entries
                .filter { it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value }
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return Response(status, cookies, text)
        } finally {
            connection.disconnect()
        }
    }
}
