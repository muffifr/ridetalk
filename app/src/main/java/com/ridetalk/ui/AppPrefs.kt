package com.ridetalk.ui

import android.content.Context

/** The few settings RideTalk keeps on this phone. */
const val AUTO_ANSWER_SECONDS = 10

class AppPrefs(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Answer the ringing helmet by itself after [AUTO_ANSWER_SECONDS] if nobody presses the button. */
    var autoAnswer: Boolean
        get() = p.getBoolean("auto_answer", true)
        set(v) = p.edit().putBoolean("auto_answer", v).apply()

    /** Keep the screen on while the helmet is ringing or a call is live. */
    var keepScreenOn: Boolean
        get() = p.getBoolean("keep_screen_on", true)
        set(v) = p.edit().putBoolean("keep_screen_on", v).apply()
}
