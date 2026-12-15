package com.ridetalk.checks

import kotlin.math.log10
import kotlin.math.sqrt

/** Loudness of 16-bit little-endian mono PCM, for the mic meter and the mic check verdict. */
object Level {
    /** Quieter than this shows as an empty meter. */
    const val FLOOR_DB = -60.0

    /** RMS level of [pcm] in dBFS (0 = full scale); silence is [FLOOR_DB] or lower. */
    fun dbfs(pcm: ByteArray, length: Int = pcm.size): Double {
        val n = length / 2
        if (n == 0) return -120.0
        var sumSq = 0.0
        for (i in 0 until n) {
            val v = (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)
            sumSq += v.toDouble() * v
        }
        val rms = sqrt(sumSq / n)
        return if (rms < 1.0) -120.0 else 20 * log10(rms / 32_768.0)
    }

    /** 0..1 for a meter bar: [FLOOR_DB] or quieter is 0, full scale is 1. */
    fun meter(db: Double): Float = ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
}

enum class MicVerdict { NothingHeard, TooQuiet, Good, TooLoud }

/**
 * What the mic check tells the rider, from the loudest 20 ms frame of their test sentence.
 * Normal speech into a helmet boom mic lands around -30..-10 dBFS.
 */
fun micVerdict(loudestDb: Double): MicVerdict = when {
    loudestDb < -50.0 -> MicVerdict.NothingHeard
    loudestDb < -35.0 -> MicVerdict.TooQuiet
    loudestDb > -3.0 -> MicVerdict.TooLoud
    else -> MicVerdict.Good
}
