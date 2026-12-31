package io.github.pustal.stashwebos

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Installs an update the page found on GitHub (see src/updates.js):
 *
 * 1. Downloads the APK into the app's cache, telling the page how far along
 *    it is.
 * 2. Checks it: it must be this app (same package name) and a higher
 *    version than the one running. Android itself then refuses an APK
 *    signed with another key, so a release can only update an install made
 *    from the same signing key.
 * 3. Hands it to Android's package installer, which asks the user to
 *    confirm. The first time, Android also asks to allow this app to
 *    install apps ("Install unknown apps"); the page asks to try again after.
 *
 * Everything slow happens on a background thread; the page hears back
 * through [MainActivity.sendToPage].
 */
class Updater(private val activity: MainActivity) {

    private val worker = Executors.newSingleThreadExecutor()

    /** True while a download or installation is under way. */
    @Volatile
    private var busy = false

    /**
     * Downloads and installs the APK at [apkUrl].
     * @param version the version the release says it is (for messages only;
     *                the APK's own version code is what is checked)
     */
    fun install(apkUrl: String, version: String) {
        if (busy) return
        val uri = apkUrl.toUri()
        if (uri.scheme != "https") {
            failed("the download address isn't secure")
            return
        }
        if (!canInstallPackages()) {
            askToAllowInstalls()
            failed("allow Stash to install apps in the screen that opened, then try again")
            return
        }
        busy = true
        worker.execute {
            try {
                val apk = download(apkUrl)
                checkApk(apk, version)
                activity.sendToPage("window.stashHost.updateReady()")
                startInstall(apk)
            } catch (e: IOException) {
                failed(e.message ?: "the download failed")
            } catch (e: UpdateRejected) {
                failed(e.message ?: "the downloaded file isn't a newer Stash")
            } finally {
                busy = false
            }
        }
    }

    /** Whether Android lets this app open the installer (always true before Android 8). */
    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()

    /** Opens Android's "Install unknown apps" switch for this app. */
    private fun askToAllowInstalls() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${activity.packageName}".toUri())
        try {
            activity.startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            // Some TV launchers hide the screen; the message tells the user where to look.
        }
    }

    /** Downloads into the cache (replacing an earlier download), reporting progress. */
    private fun download(apkUrl: String): File {
        val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "update.apk")
        val connection = URL(apkUrl).openConnection() as HttpURLConnection
        try {
            // GitHub sends release files from another host: follow the redirect.
            connection.instanceFollowRedirects = true
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub answered ${connection.responseCode}")
            }
            // (contentLengthLong needs Android 7; the header works everywhere.)
            val total = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            var done = 0L
            var lastReport = 0L
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (total > 0 && now - lastReport > PROGRESS_EVERY_MS) {
                            lastReport = now
                            activity.sendToPage("window.stashHost.updateProgress(${done.toDouble() / total})")
                        }
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("the download stopped early")
        } finally {
            connection.disconnect()
        }
        return file
    }

    /**
     * Refuses anything but a newer build of this app.
     * @throws UpdateRejected with a message for the user
     */
    private fun checkApk(apk: File, version: String) {
        val pm = activity.packageManager
        val archive = pm.getPackageArchiveInfo(apk.path, 0)
            ?: throw UpdateRejected("the downloaded file isn't an Android app")
        if (archive.packageName != activity.packageName) {
            throw UpdateRejected("the downloaded app isn't Stash")
        }
        val installed = pm.getPackageInfo(activity.packageName, 0)
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
            throw UpdateRejected("version $version is not newer than the one installed")
        }
    }

    /** Writes the APK into an installer session and commits it; Android asks the user. */
    private fun startInstall(apk: File) {
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(activity.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("stash.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // Android reports back to InstallResultReceiver (it fills in the
            // status, so the intent must be mutable).
            val intent = Intent(activity, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(activity, sessionId, intent, flags)
            session.commit(pending.intentSender)
        }
    }

    private fun failed(message: String) {
        activity.sendToPage("window.stashHost.updateFailed(${jsString(message)})")
    }

    /** A downloaded file that must not be installed. */
    private class UpdateRejected(message: String) : Exception(message)

    companion object {
        private const val TIMEOUT_MS = 30_000
        private const val BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_EVERY_MS = 300L

        /** [text] as a JavaScript string literal. */
        fun jsString(text: String): String = JSONObject.quote(text)
    }
}

/**
 * Hears back from Android's package installer: shows its confirmation
 * screen, and tells the page when the installation failed or was cancelled.
 * On success Android replaces the app, which closes; nothing more to do.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmIntent(intent) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                val reason = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "the installation was cancelled"
                    PackageInstaller.STATUS_FAILURE_CONFLICT ->
                        "it is signed differently from the app installed (uninstall this one first)"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "this device can't run it"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "there isn't enough storage"
                    else -> intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android refused it"
                }
                MainActivity.current()?.sendToPage("window.stashHost.updateFailed(${Updater.jsString(reason)})")
            }
        }
    }

    /** The installer's confirmation screen, from the status intent. */
    private fun confirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
}
