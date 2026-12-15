package com.ridetalk.service

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * Sends ride audio through the helmet headset's call link (Bluetooth SCO), without a phone call.
 * Falls back to the phone's own speaker and mic when no helmet is connected for calls.
 */
class HelmetRoute(context: Context, private val log: (String) -> Unit) {
    private val am = context.getSystemService(AudioManager::class.java)
    private var on = false

    fun start() {
        if (on) return
        on = true
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val dev = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                val ok = dev != null && am.setCommunicationDevice(dev)
                log(if (ok) "Ride audio: helmet (${dev?.productName})" else "Ride audio: no helmet found, using the phone")
            } else {
                @Suppress("DEPRECATION")
                if (am.isBluetoothScoAvailableOffCall) {
                    @Suppress("DEPRECATION")
                    am.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    am.isBluetoothScoOn = true
                    log("Ride audio: helmet (Bluetooth SCO)")
                } else log("Ride audio: no helmet found, using the phone")
            }
        }.onFailure { log("Ride audio route failed: $it") }
    }

    fun stop() {
        if (!on) return
        on = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
            }
            am.mode = AudioManager.MODE_NORMAL
        }
    }
}
