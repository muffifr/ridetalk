package com.ridetalk.ui

import android.content.Context

/** The few settings RideTalk keeps on this phone. */
class AppPrefs(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Keep the screen on while the helmet is ringing or a call is live. */
    var keepScreenOn: Boolean
        get() = p.getBoolean("keep_screen_on", true)
        set(v) = p.edit().putBoolean("keep_screen_on", v).apply()
}
