package com.ridetalk.service

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.ridetalk.audio.Tones
import com.ridetalk.session.Tone

/** Plays one tone into the call audio (the helmet) when the voice engine isn't running. */
object TonePlayer {
    fun play(t: Tone) {
        val pcm = Tones.pcm(t)
        Thread({
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder().setSampleRate(16_000)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size)
                    .build()
                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    Thread.sleep(pcm.size / 32L + 100)
                } finally {
                    track.release()
                }
            }
        }, "ridetalk-tone").start()
    }
}
