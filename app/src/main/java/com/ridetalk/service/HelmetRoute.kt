package com.ridetalk.service

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * Sends ride audio through the helmet headset's call link (Bluetooth SCO), without a phone call.
 * With no helmet, uses wired earphones if plugged in, otherwise the phone's loudspeaker and mic
 * (the earpiece would be too quiet away from the ear).
 */
class HelmetRoute(context: Context, private val log: (String) -> Unit) {
    private val am = context.getSystemService(AudioManager::class.java)
    private var on = false
    private var speaker = false

    /** Where the sound went at [start], in the route names the home screen knows ("BLUETOOTH"...), or null. */
    var current: String? = null
        private set

    fun start() {
        if (on) return
        on = true
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devs = am.availableCommunicationDevices
                val dev = PREFERENCE.firstNotNullOfOrNull { t -> devs.firstOrNull { it.type == t } }
                val ok = dev != null && am.setCommunicationDevice(dev)
                log(if (ok) "Ride audio: ${describe(dev!!.type)} (${dev.productName})" else "Ride audio: phone default")
                current = if (ok) routeOf(dev!!.type) else null
            } else {
                @Suppress("DEPRECATION")
                if (am.isBluetoothScoAvailableOffCall) {
                    @Suppress("DEPRECATION")
                    am.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    am.isBluetoothScoOn = true
                    log("Ride audio: helmet (Bluetooth SCO)")
                    current = "BLUETOOTH"
                } else if (!hasWired()) {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = true
                    speaker = true
                    log("Ride audio: no helmet, using the loudspeaker")
                    current = "SPEAKER"
                } else {
                    log("Ride audio: wired earphones")
                    current = "WIRED_HEADSET"
                }
            }
        }.onFailure { log("Ride audio route failed: $it") }
    }

    fun stop() {
        if (!on) return
        on = false
        current = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
                @Suppress("DEPRECATION")
                if (speaker) am.isSpeakerphoneOn = false
                speaker = false
            }
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun hasWired() = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    private fun routeOf(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "SPEAKER"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> "WIRED_HEADSET"
        else -> "BLUETOOTH"
    }

    private fun describe(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "loudspeaker, no helmet"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> "wired earphones"
        else -> "helmet"
    }

    private companion object {
        /** Helmet first, then wired earphones, then the loudspeaker. */
        val PREFERENCE = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )
    }
}
