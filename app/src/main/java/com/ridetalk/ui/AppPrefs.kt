package com.ridetalk.ui

import android.content.Context
import android.os.Build
import android.provider.Settings

/** The few settings RideTalk keeps on this phone. */
const val AUTO_ANSWER_SECONDS = 10

class AppPrefs(private val context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Answer the ringing helmet by itself after [AUTO_ANSWER_SECONDS] if nobody presses the button. */
    var autoAnswer: Boolean
        get() = p.getBoolean("auto_answer", true)
        set(v) = p.edit().putBoolean("auto_answer", v).apply()

    /** Keep the link to the partner's phone open. Off after the rider taps Disconnect, until Connect. */
    var linkOn: Boolean
        get() = p.getBoolean("link_on", true)
        set(v) = p.edit().putBoolean("link_on", v).apply()

    /** Keep the screen on while the helmet is ringing or a call is live. */
    var keepScreenOn: Boolean
        get() = p.getBoolean("keep_screen_on", true)
        set(v) = p.edit().putBoolean("keep_screen_on", v).apply()

    /** The name the partner's phone shows for this one. Defaults to the phone's own name. */
    var myName: String
        get() = p.getString("my_name", null)?.takeIf { it.isNotBlank() } ?: deviceName()
        set(v) = p.edit().putString("my_name", v.trim()).apply()

    private fun deviceName(): String =
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL
}
