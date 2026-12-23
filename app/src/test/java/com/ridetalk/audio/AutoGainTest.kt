package com.ridetalk.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class AutoGainTest {

    /** A 20 ms, 16 kHz PCM16 sine frame with the given peak amplitude. */
    private fun sine(amp: Int, phaseStart: Int = 0): ByteArray {
        val out = ByteArray(640)
        for (i in 0 until 320) {
            val s = (amp * sin(2 * PI * 300 * (phaseStart + i) / 16_000.0)).roundToInt()
            out[2 * i] = (s and 0xFF).toByte()
            out[2 * i + 1] = (s shr 8).toByte()
        }
        return out
    }

    private fun samples(f: ByteArray) = IntArray(f.size / 2) { i ->
        (f[2 * i].toInt() and 0xFF) or (f[2 * i + 1].toInt() shl 8)
    }

    private fun rms(f: ByteArray): Double = samples(f).let { s -> sqrt(s.sumOf { it.toDouble() * it } / s.size) }
    private fun peak(f: ByteArray): Int = samples(f).maxOf { abs(it) }
    private fun db(x: Double) = 20 * log10(x / 32768.0)

    /** Feeds [seconds] of the sine through [agc] and returns the last processed frame. */
    private fun run(agc: AutoGain, amp: Int, seconds: Double): ByteArray {
        var last = ByteArray(640)
        val frames = (seconds * 50).toInt()
        for (n in 0 until frames) last = agc.process(sine(amp, n * 320))
        return last
    }

    @Test
    fun quietVoice_isBoostedTowardTarget() {
        val agc = AutoGain()
        // About -36 dBFS RMS: a partner who is hard to hear.
        val out = run(agc, amp = 750, seconds = 4.0)
        val level = db(rms(out))
        assertTrue("quiet voice should end near the target, was $level dBFS", level > -24 && level < -16)
    }

    @Test
    fun boost_isCapped() {
        val agc = AutoGain(maxGainDb = 18.0)
        // About -50 dBFS RMS: too quiet to reach the target within the cap.
        val out = run(agc, amp = 150, seconds = 6.0)
        val gainDb = db(rms(out)) - db(150 / sqrt(2.0))
        assertTrue("gain must not pass 18 dB, was $gainDb", gainDb <= 18.2)
        assertTrue("gain should reach the cap, was $gainDb", gainDb >= 17.0)
    }

    @Test
    fun loudVoice_isBroughtDownALittle() {
        val agc = AutoGain()
        val out = run(agc, amp = 30_000, seconds = 2.0)
        assertTrue("loud voice should be turned down", rms(out) < 30_000 / sqrt(2.0))
    }

    @Test
    fun neverClips() {
        val agc = AutoGain()
        run(agc, amp = 600, seconds = 4.0) // gain climbs high on a quiet voice
        // The partner suddenly shouts: the first loud frame must not overflow.
        val out = agc.process(sine(30_000))
        assertTrue("peak ${peak(out)} clipped", peak(out) <= 32_767)
        assertTrue("limiter should hold the peak down", peak(out) <= AutoGain.PEAK_LIMIT + 1)
    }

    @Test
    fun silence_staysSilent_andGainHolds() {
        val agc = AutoGain()
        val out = run(agc, amp = 0, seconds = 3.0)
        assertEquals(0, peak(out))
        // Background hiss below the gate is not pumped up during pauses.
        val hiss = run(agc, amp = 40, seconds = 3.0)
        assertTrue("hiss was boosted to ${peak(hiss)}", peak(hiss) <= 45)
    }

    @Test
    fun gainRises_gradually() {
        val agc = AutoGain()
        val first = agc.process(sine(750))
        // One frame in, the quiet voice is barely changed: no sudden jump in loudness.
        assertTrue(peak(first) < 750 * 1.2)
    }

    @Test
    fun outputLength_matchesInput() {
        assertEquals(640, AutoGain().process(sine(1000)).size)
    }

    @Test
    fun `wind between two sentences is not turned up`() {
        val g = AutoGain(frameMs = 10.0)
        fun noise(peak: Int) = ByteArray(320).also { for (i in 0 until 160) { val v = if (i % 2 == 0) peak else -peak; it[2 * i] = v.toByte(); it[2 * i + 1] = (v shr 8).toByte() } }
        repeat(300) { g.process(noise(3_000)) } // speech, about -21 dBFS
        val before = g.currentGainDb
        repeat(500) { g.process(noise(150)) } // about -47 dBFS for 5 s
        assertTrue("${g.currentGainDb}", g.currentGainDb <= before + 0.1)
    }
}
