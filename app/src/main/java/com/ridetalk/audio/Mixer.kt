package com.ridetalk.audio

/** Adds PCM16 frames of the same length into one, clipping at full scale. A single frame is returned as it is. */
fun mixPcm(frames: List<ByteArray>, frameBytes: Int): ByteArray {
    if (frames.isEmpty()) return ByteArray(frameBytes)
    if (frames.size == 1) return frames[0]
    val out = ByteArray(frameBytes)
    for (i in 0 until frameBytes - 1 step 2) {
        var sum = 0
        for (f in frames) sum += (f[i].toInt() and 0xFF) or (f[i + 1].toInt() shl 8)
        val s = sum.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        out[i] = s.toByte()
        out[i + 1] = (s shr 8).toByte()
    }
    return out
}
