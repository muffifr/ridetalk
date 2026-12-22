package com.ridetalk.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random

class AdpcmTest {

    private fun pcm(n: Int, f: (Int) -> Int) = ByteArray(n * 2).also {
        for (i in 0 until n) { it[2 * i] = f(i).toByte(); it[2 * i + 1] = (f(i) shr 8).toByte() }
    }

    private fun samples(b: ByteArray) = IntArray(b.size / 2) { (b[2 * it].toInt() and 0xFF) or (b[2 * it + 1].toInt() shl 8) }

    /** Voice-like: a 150 Hz tone with overtones, in 10 ms packets that each decode alone. */
    private fun snrDb(level: Double): Double {
        var signal = 0.0
        var noise = 0.0
        for (packet in 0 until 100) {
            val one = pcm(160) { i ->
                val t = (packet * 160 + i) / 16_000.0
                (level * (1..12).sumOf { h -> sin(2 * PI * 150 * h * t + h * h) / h }).toInt()
            }
            val back = samples(Adpcm.decode(Adpcm.encode(one)))
            samples(one).forEachIndexed { i, v -> signal += v.toDouble() * v; noise += (v - back[i]).toDouble().let { it * it } }
        }
        return 10 * log10(signal / noise)
    }

    @Test
    fun voice_staysClear_quietAndLoud() {
        for (level in listOf(200.0, 2_000.0, 10_000.0)) assertTrue("$level: ${snrDb(level)} dB", snrDb(level) > 20)
    }

    @Test
    fun aQuarterOfTheSize_andSameLengthBack() {
        assertEquals(83, Adpcm.encode(ByteArray(320)).size)
        for (n in listOf(320, 640, 1280)) assertEquals(n, Adpcm.decode(Adpcm.encode(ByteArray(n))).size)
    }

    @Test
    fun silence_staysSilent() {
        assertTrue(samples(Adpcm.decode(Adpcm.encode(ByteArray(320)))).all { it in -20..20 })
    }

    @Test
    fun anyBytes_decodeWithoutFailing() {
        assertArrayEquals(ByteArray(0), Adpcm.decode(ByteArray(3)))
        repeat(200) { Adpcm.decode(Random(it).nextBytes(it)) }
        Adpcm.encode(pcm(160) { if (it % 2 == 0) 32767 else -32768 }).let(Adpcm::decode)
    }
}
