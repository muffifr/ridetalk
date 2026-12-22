package com.ridetalk.audio

import kotlin.math.abs

/**
 * Packs 16-bit mono voice to a quarter of its size (IMA ADPCM, 4 bits a sample) without adding delay.
 * Each packet stands alone, so one that is left out doesn't spoil the next.
 *
 * Packet = first sample (2 bytes, big-endian), step index (1 byte), then two samples a byte, low half first.
 */
object Adpcm {
    private const val HEADER = 3

    private val STEPS = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97,
        107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
        876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871,
        5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623,
        27086, 29794, 32767,
    )
    private val INDEX = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

    /** The decoder's state, which the encoder follows step by step. */
    private class State(var value: Int, var index: Int) {
        fun apply(code: Int): Int {
            val step = STEPS[index]
            var d = step shr 3
            if (code and 4 != 0) d += step
            if (code and 2 != 0) d += step shr 1
            if (code and 1 != 0) d += step shr 2
            value = (if (code and 8 != 0) value - d else value + d).coerceIn(-32768, 32767)
            index = (index + INDEX[code and 7]).coerceIn(0, STEPS.lastIndex)
            return value
        }
    }

    /** [pcm]: little-endian 16-bit samples, a multiple of 4 bytes. */
    fun encode(pcm: ByteArray): ByteArray {
        val n = pcm.size / 2
        if (n == 0) return ByteArray(0)
        fun sample(i: Int) = (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)
        // Start at the step that fits this packet's loudness: there is no earlier packet to learn it from.
        var change = 0L
        for (i in 1 until n) change += abs(sample(i) - sample(i - 1))
        val start = STEPS.indexOfFirst { it >= change / n }.let { if (it < 0) STEPS.lastIndex else it }
        val s = State(sample(0), start)
        val out = ByteArray(HEADER + n / 2)
        out[0] = (s.value shr 8).toByte()
        out[1] = s.value.toByte()
        out[2] = start.toByte()
        for (i in 0 until n / 2 * 2) {
            val diff = sample(i) - s.value
            val code = (if (diff < 0) 8 else 0) or (abs(diff) * 4 / STEPS[s.index]).coerceAtMost(7)
            s.apply(code)
            val at = HEADER + i / 2
            out[at] = (out[at].toInt() or (code shl (4 * (i and 1)))).toByte()
        }
        return out
    }

    fun decode(b: ByteArray): ByteArray {
        if (b.size <= HEADER) return ByteArray(0)
        val s = State((b[0].toInt() shl 8) or (b[1].toInt() and 0xFF), b[2].toInt().coerceIn(0, STEPS.lastIndex))
        val out = ByteArray((b.size - HEADER) * 4)
        for (i in 0 until out.size / 2) {
            val v = s.apply(b[HEADER + i / 2].toInt() shr (4 * (i and 1)) and 15)
            out[2 * i] = v.toByte()
            out[2 * i + 1] = (v shr 8).toByte()
        }
        return out
    }
}
