package com.ridetalk.audio

/**
 * Takes the click out of a voice that stops or starts in the middle of a wave, as at every lost frame:
 * a silent frame begins by fading out the last sound, and the frame after it fades in.
 *
 * 16-bit little-endian mono; changes the frame it is given. One per voice, on one thread.
 */
class Declick(private val fadeSamples: Int = 48) {
    private var last = 0
    private var silent = true

    fun process(pcm: ByteArray): ByteArray {
        val n = pcm.size / 2
        if (n == 0) return pcm
        val fade = minOf(fadeSamples, n)
        val empty = pcm.all { it == 0.toByte() }
        if (empty && last != 0) {
            for (i in 0 until fade) put(pcm, i, last * (fade - 1 - i) / fade)
        } else if (!empty && silent) {
            for (i in 0 until fade) put(pcm, i, get(pcm, i) * i / fade)
        }
        silent = empty
        last = if (empty) 0 else get(pcm, n - 1)
        return pcm
    }

    private fun get(b: ByteArray, i: Int) = (b[2 * i].toInt() and 0xFF) or (b[2 * i + 1].toInt() shl 8)

    private fun put(b: ByteArray, i: Int, v: Int) {
        b[2 * i] = v.toByte()
        b[2 * i + 1] = (v shr 8).toByte()
    }
}
