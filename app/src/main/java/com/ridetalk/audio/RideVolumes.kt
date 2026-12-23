package com.ridetalk.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.ridetalk.service.RideService
import com.ridetalk.ui.AppPrefs

/** Android's own stream for calls over a Bluetooth headset. Hidden, but it's the one the volume keys move there. */
private const val STREAM_BLUETOOTH_SCO = 6

/**
 * The two volumes that matter on a ride: the partner's voice (the call volume of whatever RideTalk's voice
 * plays on: the phone keeps a separate one for a Bluetooth headset's call link) and music from other apps
 * (media volume). The levels for a helmet and for the phone itself are kept apart.
 *
 * The rider sets each once, from the ride screen or with the phone's volume keys. RideTalk keeps the last
 * level and puts it back at the start of every ride, so nothing needs touching on the next ride.
 * RideTalk never asks other apps to pause or go quiet (no audio focus request), so music keeps playing.
 */
class RideVolumes(context: Context, private val log: (String) -> Unit = {}) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val prefs = AppPrefs(context)

    enum class Kind(val label: String) { Voice("partner's voice"), Music("music") }

    /** The ride's sound goes to a helmet, or will as soon as its call link is open. */
    val onHelmet: Boolean get() = RideService.audioRoute.value == "BLUETOOTH"

    /** The helmet's call link carries sound now. */
    val helmetLinkOpen: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.communicationDevice?.type.let { it == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it == AudioDeviceInfo.TYPE_BLE_HEADSET }
        } else am.isBluetoothScoOn

    private fun stream(k: Kind): Int = when {
        k == Kind.Music -> AudioManager.STREAM_MUSIC
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (am.communicationDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) STREAM_BLUETOOTH_SCO else AudioManager.STREAM_VOICE_CALL
        am.isBluetoothScoOn -> STREAM_BLUETOOTH_SCO
        else -> AudioManager.STREAM_VOICE_CALL
    }

    /** Android refuses to say it for the hidden stream, whose lowest level is 0 or 1: 0 is close enough. */
    private fun min(stream: Int) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { am.getStreamMinVolume(stream) }.getOrDefault(0) else 0

    /** The level the phone is at now, 0–100. */
    fun percent(k: Kind): Int {
        val s = stream(k)
        return VolumeLevel.toPercent(am.getStreamVolume(s), min(s), am.getStreamMaxVolume(s))
    }

    /** The rider moved a slider: set it now and keep it for the next rides. */
    fun set(k: Kind, percent: Int) {
        save(k, percent)
        setNow(k, percent)
    }

    /** Ride starting (helmet audio just switched on): put back the rider's levels. */
    fun restore() {
        for (k in Kind.entries) {
            val saved = saved(k)
            if (saved == VolumeLevel.UNSET) {
                // Never set: leave the phone's level, but don't let music sit muted on the call link.
                if (k == Kind.Music) unmuteMusic()
                continue
            }
            setNow(k, saved)
        }
    }

    /** Ride ending: keep whatever the rider ended on, including volume-key presses during the ride. */
    fun remember() {
        for (k in Kind.entries) runCatching {
            // Muted by the phone, not by the rider: saved as 0 %, music would stay silent on every later ride.
            if (k == Kind.Voice || !am.isStreamMute(AudioManager.STREAM_MUSIC)) save(k, percent(k))
        }
    }

    /** One line for the Test log: what other apps are playing and where it goes. */
    fun musicReport(): String = runCatching {
        val players = am.activePlaybackConfigurations.filter {
            val u = it.audioAttributes.usage
            u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_GAME || u == AudioAttributes.USAGE_UNKNOWN
        }
        val vol = "voice ${percent(Kind.Voice)}%, music ${percent(Kind.Music)}%" +
            if (am.isStreamMute(AudioManager.STREAM_MUSIC)) " (music muted)" else ""
        val where = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            am.getAudioDevicesForAttributes(media).joinToString { name(it.type) }.ifEmpty { "nowhere" }
        } else {
            "?"
        }
        "Volumes: $vol. Music players: ${players.size}, media goes to: $where"
    }.getOrElse { "Volumes: unknown ($it)" }

    private fun saved(k: Kind) = prefs.ridePercent(k == Kind.Music, onHelmet)

    private fun save(k: Kind, percent: Int) = prefs.setRidePercent(k == Kind.Music, onHelmet, percent)

    private fun setNow(k: Kind, percent: Int) {
        runCatching {
            if (k == Kind.Music && percent > 0) unmuteMusic()
            val s = stream(k)
            am.setStreamVolume(s, VolumeLevel.toIndex(percent, min(s), am.getStreamMaxVolume(s)), 0)
        }.onFailure { log("Couldn't set the ${k.label} volume: $it") }
    }

    private fun unmuteMusic() {
        runCatching {
            if (am.isStreamMute(AudioManager.STREAM_MUSIC)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                log("Music was muted during the ride: unmuted it")
            }
        }
    }

    private fun name(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "helmet (call link)"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "helmet (music link)"
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "helmet (LE)"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "phone loudspeaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "phone earpiece"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> "wired earphones"
        else -> "device type $type"
    }
}
