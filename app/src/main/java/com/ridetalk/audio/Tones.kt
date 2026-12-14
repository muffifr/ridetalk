package com.ridetalk.audio

import com.ridetalk.session.Tone
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Short beeps played into the helmet, as 16 kHz mono PCM16 (little-endian). */
object Tones {
    private const val RATE = 16_000
    private const val AMPLITUDE = 0.3

    fun pcm(tone: Tone): ByteArray = when (tone) {
        Tone.Waiting -> beep(440.0, 200)
        Tone.NoAnswer -> beep(300.0, 250) + gap(100) + beep(300.0, 250)
        Tone.Reconnecting -> beep(660.0, 100)
        Tone.OnHold -> beep(520.0, 300)
        Tone.Ended -> beep(880.0, 200) + beep(440.0, 200)
    }

    private fun beep(hz: Double, ms: Int): ByteArray {
        val samples = RATE * ms / 1000
        val buf = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        val fade = RATE / 200 // 5 ms fade in/out to avoid clicks
        for (i in 0 until samples) {
            val env = minOf(1.0, i / fade.toDouble(), (samples - i) / fade.toDouble())
            val v = sin(2 * PI * hz * i / RATE) * AMPLITUDE * env * Short.MAX_VALUE
            buf.putShort(v.toInt().toShort())
        }
        return buf.array()
    }

    private fun gap(ms: Int) = ByteArray(RATE * ms / 1000 * 2)
}
