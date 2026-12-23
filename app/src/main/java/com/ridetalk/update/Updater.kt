package com.ridetalk.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.ridetalk.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * In-app updates, the same way as EPS Calc: read version.json from the latest GitHub release,
 * download the APK, check its SHA-256, then hand it to Android's installer (the user taps Install).
 */
class Updater(private val context: Context) {

    val installedVersion: String get() = BuildConfig.VERSION_NAME
    val installedVersionCode: Int get() = BuildConfig.VERSION_CODE

    /** The latest release, or null when this copy is already up to date. */
    suspend fun check(url: String = UPDATE_URL): UpdateInfo? = withContext(Dispatchers.IO) {
        val c = open(url)
        val body = c.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0 || out.size() > MAX_JSON) break
                out.write(buf, 0, n)
            }
            out.toString("UTF-8")
        }
        val newer = UpdateInfo.parse(body).takeIf { it.isNewerThan(installedVersionCode) }
        // up to date, so any downloaded APK (or half of one) is just taking up space
        if (newer == null) updateDir().listFiles()?.forEach { it.delete() }
        newer
    }

    /** Downloads the APK and checks it. [progress] gets 0..100, or -1 when the size is unknown. */
    suspend fun download(info: UpdateInfo, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val f = apkFile()
        // Left over from a download that Android cut short; only one runs at a time (UpdateFlow).
        updateDir().listFiles { x -> x.name.endsWith(".part") }?.forEach { it.delete() }
        val part = File.createTempFile("RideTalk", ".part", updateDir())
        try {
            val c = open(info.apkUrl)
            val total = c.contentLengthLong
            val md = MessageDigest.getInstance("SHA-256")
            var got = 0L
            var last = -2
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        ensureActive()      // the rider left Settings: stop using their data
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        got += n
                        if (got > MAX_APK) throw IOException("the file is too large")
                        val pct = if (total > 0) (got * 100 / total).toInt() else -1
                        if (pct / 5 != last / 5) { last = pct; progress(pct) }
                    }
                }
            }
            if (!hex(md.digest()).equals(info.sha256, ignoreCase = true)) {
                throw IOException("The download did not match its checksum. Nothing was installed; try again.")
            }
            if (!part.renameTo(f)) throw IOException("Could not save the update.")
            f
        } finally {
            part.delete()       // nothing left to delete after a successful rename
        }
    }

    /** Android 8+ asks once per app before it may install other apps. */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Opens Android's "Do you want to update this app?" screen for the downloaded APK. */
    fun startInstaller() {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apkFile())
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun updateDir() = File(context.cacheDir, "update").apply { mkdirs() }

    private fun apkFile() = File(updateDir(), "RideTalk.apk")

    private fun open(url: String): HttpURLConnection {
        if (!url.startsWith("https://")) throw IOException("The update link must start with https://")
        val u = url + (if ('?' in url) "&" else "?") + "t=" + System.currentTimeMillis() / 1000   // no stale copies
        val c = URL(u).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", "RideTalk-Updater")
        c.setRequestProperty("Cache-Control", "no-cache")
        val code = c.responseCode
        if (code != 200) throw IOException("HTTP $code")
        return c
    }

    companion object {
        const val UPDATE_URL = BuildConfig.UPDATE_URL
        private const val MAX_JSON = 262_144
        private const val MAX_APK = 200L * 1024 * 1024
    }
}
