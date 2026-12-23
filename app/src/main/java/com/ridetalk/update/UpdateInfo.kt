package com.ridetalk.update

import org.json.JSONException
import org.json.JSONObject

/**
 * What the latest GitHub release says, read from its version.json:
 * {"version": "0.3.0", "version_code": 3, "notes": "...", "apk": "https://.../RideTalk.apk", "apk_sha256": "..."}
 */
data class UpdateInfo(
    val version: String,
    val versionCode: Int,
    val notes: String,
    val apkUrl: String,
    val sha256: String,
) {
    fun isNewerThan(installedVersionCode: Int) = versionCode > installedVersionCode

    companion object {
        fun parse(json: String): UpdateInfo {
            val o = try {
                JSONObject(json)
            } catch (e: JSONException) {
                throw IllegalArgumentException("The update information could not be read.")
            }
            if (o.has("error")) throw IllegalStateException(o.getString("error"))
            val apk = o.optString("apk")
            val sha = o.optString("apk_sha256").lowercase()
            val code = o.optInt("version_code", -1)
            require(apk.startsWith("https://")) { "The release has no https download link." }
            require(sha.matches(Regex("^[0-9a-f]{64}$"))) { "The release has no checksum." }
            require(code > 0) { "The release has no version code." }
            return UpdateInfo(o.optString("version", "?"), code, o.optString("notes"), apk, sha)
        }
    }
}

fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

fun friendlyError(e: Throwable): String {
    val m = e.message ?: e.javaClass.simpleName
    return when {
        Regex("\\b404\\b").containsMatchIn(m) ->
            "Nothing is published at the update link yet. If a new version was just released, try again in a few minutes."
        e is java.net.UnknownHostException -> "No internet connection."
        e is java.net.SocketTimeoutException || e is java.net.SocketException -> "The connection was lost or is too slow. Try again."
        else -> m
    }
}
