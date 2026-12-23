package com.ridetalk.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Volume balancing for the partner's voice. Brings a quiet speaker up to a level that is easy
 * to hear in a helmet, and turns a loud one down a little, so both riders sound about the same.
 *
 * Works on 16 kHz mono PCM16 little-endian frames (20 ms = 640 bytes).
 * - Gain rises slowly (about [riseDbPerSec]) so the voice doesn't jump, and falls fast so a
 *   sudden shout isn't blasted into the helmet.
 * - Frames quieter than [gateDb] (pauses, hiss) don't change the gain, so noise isn't pumped up. Nor do frames
 *   more than [pauseDb] below the voice heard lately raise it: that is wind or engine between two sentences.
 * - A per-frame peak limiter keeps the boosted signal below [PEAK_LIMIT]: it never clips.
 * - Gain changes are spread across the frame to avoid clicks.
 *
 * Not thread-safe: use one instance per audio stream, on its own thread.
 */
class AutoGain(
    private val targetDb: Double = -20.0,
    private val maxGainDb: Double = 18.0,
    private val minGainDb: Double = -6.0,
    private val gateDb: Double = -52.0,
    private val riseDbPerSec: Double = 6.0,
    private val fallDbPerSec: Double = 60.0,
    private val frameMs: Double = 20.0,
    private val pauseDb: Double = 15.0,
) {
    /** How loud the voice was lately: follows it up at once, and slowly down. */
    private var voiceDb = -120.0
    private var gainDb = 0.0
    private var lastGain = 1.0

    /** Current gain in dB, for logging. */
    val currentGainDb: Double get() = gainDb

    fun process(pcm: ByteArray): ByteArray {
        val n = pcm.size / 2
        if (n == 0) return pcm.copyOf()
        val s = IntArray(n) { i -> (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8) }

        var sumSq = 0.0
        var peak = 0
        for (v in s) {
            sumSq += v.toDouble() * v
            val a = abs(v)
            if (a > peak) peak = a
        }
        val rms = sqrt(sumSq / n)
        val levelDb = if (rms < 1.0) -120.0 else 20 * log10(rms / FULL_SCALE)

        if (levelDb > gateDb) {
            voiceDb = maxOf(levelDb, voiceDb - VOICE_FALL_DB_PER_SEC * frameMs / 1000.0)
            var wanted = (targetDb - levelDb).coerceIn(minGainDb, maxGainDb)
            if (levelDb < voiceDb - pauseDb) wanted = minOf(wanted, gainDb)
            val step = if (wanted > gainDb) riseDbPerSec else fallDbPerSec
            val maxStep = step * frameMs / 1000.0
            gainDb += (wanted - gainDb).coerceIn(-maxStep, maxStep)
        }

        // Limiter: never let this frame's loudest sample go past the ceiling.
        val ceiling = if (peak > 0) PEAK_LIMIT.toDouble() / peak else Double.MAX_VALUE
        val target = min(10.0.pow(gainDb / 20.0), ceiling)

        val out = ByteArray(pcm.size)
        val start = lastGain
        for (i in 0 until n) {
            val g = min(start + (target - start) * (i + 1) / n, ceiling)
            val v = (s[i] * g).toInt().coerceIn(-PEAK_LIMIT, PEAK_LIMIT)
            out[2 * i] = (v and 0xFF).toByte()
            out[2 * i + 1] = (v shr 8).toByte()
        }
        lastGain = target
        return out
    }

    companion object {
        /** About -1 dBFS: headroom below full scale. */
        const val PEAK_LIMIT = 29_000
        private const val VOICE_FALL_DB_PER_SEC = 1.0
        private const val FULL_SCALE = 32_768.0
    }
}
