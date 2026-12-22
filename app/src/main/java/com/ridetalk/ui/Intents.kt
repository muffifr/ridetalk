package com.ridetalk.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** Shortcuts into Android's own settings pages, each with a fallback for phones that lack the exact page. */
object PhoneSettings {
    fun bluetooth(c: Context) = open(c, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    fun wifi(c: Context) = open(
        c,
        if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS),
        Intent(Settings.ACTION_WIFI_SETTINGS),
    )

    fun location(c: Context) = open(c, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    fun appDetails(c: Context) = open(
        c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")),
    )

    /** Asks Android to let RideTalk keep running with the screen off (no battery restrictions). */
    fun battery(c: Context) {
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        // Once allowed, Android closes the request at once without showing anything.
        if (c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)) open(c, list)
        else open(c, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")), list)
    }

    private fun open(c: Context, intent: Intent, fallback: Intent? = null) {
        val ok = runCatching { c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!ok) {
            val second = fallback ?: Intent(Settings.ACTION_SETTINGS)
            runCatching { c.startActivity(second.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
