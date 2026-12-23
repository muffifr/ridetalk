package com.ridetalk.ui

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** A snapshot of everything on the phone that a ride depends on. */
data class PhoneState(
    val helmet: Helmet?,
    val bluetoothOn: Boolean,
    val wifiOn: Boolean,
    val locationOn: Boolean,
    val permsGranted: Boolean,
    val batteryUnrestricted: Boolean,
) {
    /** What's still missing on this phone, in the order the home screen lists it (the partner is shown apart). */
    val missing: List<Missing> get() = preflight(wifiOn, bluetoothOn, locationOn, permsGranted, hasPartner = true)

    companion object {
        fun neededPermissions(sdk: Int = Build.VERSION.SDK_INT): Array<String> = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_PHONE_STATE)
            if (sdk >= 31) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            // Finding the partner's phone needs location on Android 12L and older, "nearby devices" after.
            if (sdk <= 32) add(Manifest.permission.ACCESS_FINE_LOCATION)
            // Android 12 and 12L ignore a request for precise location that doesn't also ask for approximate.
            if (sdk in 31..32) add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (sdk >= 33) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()

        /** What Android will ask for, in the words it uses on this version. */
        fun permissionNames(sdk: Int = Build.VERSION.SDK_INT): String = when {
            sdk >= 33 -> "Microphone, nearby devices, phone and notifications"
            sdk >= 31 -> "Microphone, nearby devices, phone and precise location"
            else -> "Microphone, phone and location"
        }

        fun read(context: Context): PhoneState {
            val am = context.getSystemService(AudioManager::class.java)
            val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { d ->
                val kind = when (d.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioOut.Kind.Call
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> AudioOut.Kind.Music
                    else -> if (Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) AudioOut.Kind.Call else null
                } ?: return@mapNotNull null
                AudioOut(d.productName?.toString().orEmpty(), kind)
            }
            val bt = runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }.getOrDefault(false)
            val wifi = runCatching { context.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrDefault(false)
            val location = runCatching {
                if (Build.VERSION.SDK_INT >= 28) {
                    context.getSystemService(LocationManager::class.java).isLocationEnabled
                } else {
                    @Suppress("DEPRECATION")
                    Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE) != Settings.Secure.LOCATION_MODE_OFF
                }
            }.getOrDefault(false)
            val perms = neededPermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
            val battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
            return PhoneState(findHelmet(outs), bt, wifi, location, perms, battery)
        }
    }
}
