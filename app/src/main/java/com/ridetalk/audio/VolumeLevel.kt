package com.ridetalk.audio

import kotlin.math.roundToInt

/**
 * Converts between the 0–100 % the rider sees and Android's volume steps for a stream,
 * which run from a phone-specific minimum to maximum (often 1..7 for calls, 0..15 for music).
 */
object VolumeLevel {
    /** -1: the rider never set this one, so RideTalk leaves the phone's own level alone. */
    const val UNSET = -1

    fun toIndex(percent: Int, min: Int, max: Int): Int {
        if (max <= min) return max
        val p = percent.coerceIn(0, 100)
        return (min + (max - min) * p / 100.0).roundToInt().coerceIn(min, max)
    }

    fun toPercent(index: Int, min: Int, max: Int): Int {
        if (max <= min) return 100
        return ((index.coerceIn(min, max) - min) * 100.0 / (max - min)).roundToInt()
    }
}
