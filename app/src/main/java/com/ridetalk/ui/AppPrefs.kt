package com.ridetalk.ui

import android.content.Context
import android.os.Build
import android.provider.Settings

/** The few settings RideTalk keeps on this phone. */
class AppPrefs(private val context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Keep the link to the partner's phone open. Off after the rider taps Disconnect, until Connect. */
    var linkOn: Boolean
        get() = p.getBoolean("link_on", true)
        set(v) = p.edit().putBoolean("link_on", v).apply()

    /** Keep the screen on while a ride or test call is live. */
    var keepScreenOn: Boolean
        get() = p.getBoolean("keep_screen_on", true)
        set(v) = p.edit().putBoolean("keep_screen_on", v).apply()

    /** This rider's profile picture (icon and colour), shown here and on the partner's phone. */
    var myPic: com.ridetalk.pairing.ProfilePic
        get() = com.ridetalk.pairing.ProfilePic.decode(p.getString("my_pic", null)) ?: com.ridetalk.pairing.ProfilePic()
        set(v) = p.edit().putString("my_pic", v.encode()).apply()

    /** The name the partner's phone shows for this one. Defaults to the phone's own name. */
    var myName: String
        get() = p.getString("my_name", null)?.takeIf { it.isNotBlank() } ?: deviceName()
        set(v) = p.edit().putString("my_name", v.trim()).apply()

    private fun deviceName(): String =
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL
}
