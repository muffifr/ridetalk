package com.ridetalk.checks

import android.annotation.SuppressLint
import android.content.Context
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import com.ridetalk.audio.Tones
import com.ridetalk.debug.PocService
import com.ridetalk.service.HelmetRoute
import com.ridetalk.session.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.coroutineContext

/** Result of a mic check: how loud the rider was, and whether the helmet (not the phone) did the listening. */
data class MicResult(val loudestDb: Double, val usedHelmet: Boolean) {
    val verdict: MicVerdict get() = micVerdict(loudestDb)
}

/**
 * Speaker and mic checks outside a ride. Voice audio is sent over the helmet's call link
 * (Bluetooth SCO), the same path a ride uses, so a pass here means the helmet works for RideTalk.
 */
class HelmetChecks(private val context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)

    /** Plays three short chimes. Returns true if they went to the helmet rather than the phone. */
    suspend fun speakerCheck(): Boolean = withHelmet { helmet ->
        val chime = Tones.pcm(Tone.Ended)
        val gap = ByteArray(RATE * 2 * 400 / 1000)
        play(chime + gap + chime + gap + chime)
        helmet
    }

    /**
     * Records [seconds] of the rider's voice, reporting the meter level (0..1) as it goes,
     * then plays the recording back so they hear what their partner will hear.
     */
    suspend fun micCheck(
        seconds: Int = 4,
        onLevel: (Float) -> Unit,
        onPlayback: () -> Unit,
    ): MicResult = withHelmet { helmet ->
        val recording = record(seconds, onLevel)
        onPlayback()
        play(recording.second)
        MicResult(recording.first, helmet)
    }

    @SuppressLint("MissingPermission") // the screen only offers the check once RECORD_AUDIO is granted
    private suspend fun record(seconds: Int, onLevel: (Float) -> Unit): Pair<Double, ByteArray> {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, FRAME * 4),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("the microphone is busy (is another app using it?)")
        }
        val out = ByteArrayOutputStream()
        var loudest = -120.0
        try {
            rec.startRecording()
            val frame = ByteArray(FRAME)
            repeat(seconds * 1000 / 20) {
                coroutineContext.ensureActive()
                val n = rec.read(frame, 0, FRAME)
                check(n >= 0) { "the microphone stopped (is another app using it?)" }
                if (n > 0) {
                    out.write(frame, 0, n)
                    val db = Level.dbfs(frame, n)
                    if (db > loudest) loudest = db
                    onLevel(Level.meter(db))
                }
            }
        } finally {
            onLevel(0f)
            runCatching { rec.stop() }
            rec.release()
        }
        return loudest to out.toByteArray()
    }

    private suspend fun play(pcm: ByteArray) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        try {
            track.play()
            var off = 0
            while (off < pcm.size) {
                coroutineContext.ensureActive()
                val n = track.write(pcm, off, minOf(FRAME * 10, pcm.size - off))
                if (n <= 0) break
                off += n
            }
            track.stop() // stream mode: plays out what's buffered, then stops
            delay(400)
        } finally {
            track.release()
        }
    }

    /** Runs [block] on a background thread with the sound going where a ride's would: helmet, earphones or loudspeaker. */
    private suspend fun <T> withHelmet(block: suspend (helmet: Boolean) -> T): T = withContext(Dispatchers.IO) {
        var to: String? = null
        val route = HelmetRoute(context, PocService::log) { to = it }
        try {
            // Inside the try: leaving the screen while the link opens must still give the route back.
            route.start()
            block(to == "BLUETOOTH" && helmetOpens())
        } finally {
            route.stop()
        }
    }

    /** The Bluetooth voice link takes a moment to open; sound sent before that is lost. */
    private suspend fun helmetOpens(): Boolean {
        repeat(30) {
            if (helmetOpen()) {
                delay(500)
                return true
            }
            delay(100)
        }
        return false
    }

    private fun helmetOpen(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val type = am.communicationDevice?.type
            return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
        // Android keeps the last state around, so asking needs no receiver.
        @Suppress("DEPRECATION")
        val last = context.registerReceiver(null, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED))
        return last?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) == AudioManager.SCO_AUDIO_STATE_CONNECTED
    }

    private companion object {
        const val RATE = 16_000
        const val FRAME = 640 // 20 ms
    }
}
