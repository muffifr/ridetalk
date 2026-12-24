package com.ridetalk.service

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Sends ride audio through the helmet headset's call link (Bluetooth SCO), without a phone call.
 * With no helmet, uses wired earphones if plugged in, otherwise the phone's loudspeaker and mic
 * (the earpiece would be too quiet away from the ear). While started it follows what is connected: a helmet
 * switched on during the ride takes over, and one that drops out gives way to the next best.
 *
 * The route belongs to the whole app, and a partner can start a ride while the helmet test or a helmet
 * check is on, so it is only given back when no [HelmetRoute] uses it any more.
 *
 * [onRoute] hears where the sound goes, in the route names the home screen knows ("BLUETOOTH"...), or null.
 */
class HelmetRoute(
    context: Context,
    private val log: (String) -> Unit,
    private val onRoute: (String?) -> Unit = {},
) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var on = false
    private var speaker = false
    /** The device last asked for. */
    private var device: AudioDeviceInfo? = null
    private var retries = 0

    private val connections = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = devicesChanged()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = devicesChanged()
    }
    private val check = Runnable { checkOpened() }

    fun start(): Unit = synchronized(lock) {
        if (on) return
        on = true
        users++
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            retries = 0
            use(best())
            am.registerAudioDeviceCallback(connections, main)
        }.onFailure { log("Ride audio route failed: $it") }
    }

    fun stop(): Unit = synchronized(lock) {
        if (!on) return
        on = false
        am.unregisterAudioDeviceCallback(connections)
        main.removeCallbacks(check)
        device = null
        users--
        releaseIfUnused {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                stopSco()
                @Suppress("DEPRECATION")
                if (speaker) am.isSpeakerphoneOn = false
                speaker = false
            }
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun devicesChanged(): Unit = synchronized(lock) {
        if (!on) return
        runCatching {
            val best = best()
            if (best == device) return
            retries = 0
            use(best)
        }.onFailure { log("Ride audio route failed: $it") }
    }

    /** The connected device to use, by [PREFERENCE]. */
    private fun best(): AudioDeviceInfo? {
        val devs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.availableCommunicationDevices
        } else {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { it.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO || am.isBluetoothScoAvailableOffCall }
        }
        return PREFERENCE.firstNotNullOfOrNull { t -> devs.firstOrNull { it.type == t } }
    }

    private fun use(dev: AudioDeviceInfo?) {
        device = dev
        main.removeCallbacks(check)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val ok = dev != null && am.setCommunicationDevice(dev)
            log(if (ok) "Ride audio: ${describe(dev!!.type)} (${dev.productName})" else "Ride audio: phone default")
            onRoute(if (ok) routeOf(dev!!.type) else null)
            if (dev != null && routeOf(dev.type) == "BLUETOOTH") main.postDelayed(check, CHECK_MS)
        } else {
            useBeforeS(dev)
        }
    }

    // shortcut: no check that the helmet's link opened before Android 12, add one if such a phone needs it
    @Suppress("DEPRECATION")
    private fun useBeforeS(dev: AudioDeviceInfo?) {
        val route = dev?.let { routeOf(it.type) } ?: "SPEAKER"
        if (route == "BLUETOOTH") {
            am.isSpeakerphoneOn = false
            speaker = false
            am.startBluetoothSco()
            am.isBluetoothScoOn = true
        } else {
            if (am.isBluetoothScoOn) stopSco()
            speaker = route == "SPEAKER"
            am.isSpeakerphoneOn = speaker
        }
        log("Ride audio: ${describe(dev?.type ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)}")
        onRoute(route)
    }

    @Suppress("DEPRECATION")
    private fun stopSco() {
        am.isBluetoothScoOn = false
        am.stopBluetoothSco()
    }

    /**
     * Asking for the helmet only starts opening its call link, and that can fail, often when it has only
     * just connected. Android then plays the ride on the phone, so ask again.
     */
    private fun checkOpened(): Unit = synchronized(lock) {
        val dev = device
        if (!on || dev == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        runCatching {
            if (am.communicationDevice == dev) return
            if (retries == MAX_RETRIES) {
                onRoute(null)
                return log("Ride audio: the ${describe(dev.type)} didn't open its call link")
            }
            retries++
            log("Ride audio is not on the ${describe(dev.type)} yet: asking again")
            am.clearCommunicationDevice() // or Android may take it as the request it already has
            use(dev)
        }.onFailure { log("Ride audio route failed: $it") }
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

    companion object {
        /** Time for the helmet's call link to open before asking again. */
        internal const val CHECK_MS = 5_000L
        internal const val MAX_RETRIES = 3

        private val lock = Any()
        /** How many routes are started: a ride, the helmet test, or both. */
        private var users = 0

        /** Runs [release] (which gives the call audio back to the phone) unless a ride or helmet test needs it. */
        private fun releaseIfUnused(release: () -> Unit): Unit = synchronized(lock) {
            if (users == 0) runCatching(release)
        }

        /** Helmet first, then wired earphones, then the loudspeaker. */
        private val PREFERENCE = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )
    }
}
