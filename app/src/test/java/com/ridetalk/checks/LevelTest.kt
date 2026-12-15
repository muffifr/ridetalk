package com.ridetalk.checks

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class LevelTest {
    private fun sine(amplitude: Double, samples: Int = 320): ByteArray {
        val b = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples) b.putShort((sin(2 * PI * 400 * i / 16_000) * amplitude * 32_767).toInt().toShort())
        return b.array()
    }

    @Test
    fun silence_isFloorAndEmptyMeter() {
        val db = Level.dbfs(ByteArray(640))
        assertEquals(-120.0, db, 0.0)
        assertEquals(0f, Level.meter(db))
    }

    @Test
    fun fullScaleSine_isAboutMinus3dB() {
        // RMS of a sine is peak / sqrt(2), i.e. -3 dB
        assertEquals(-3.0, Level.dbfs(sine(1.0)), 0.2)
    }

    @Test
    fun tenthScaleSine_isAboutMinus23dB() {
        assertEquals(-23.0, Level.dbfs(sine(0.1)), 0.2)
    }

    @Test
    fun meter_mapsFloorToZeroAndFullScaleToOne() {
        assertEquals(0f, Level.meter(-60.0))
        assertEquals(0.5f, Level.meter(-30.0), 0.001f)
        assertEquals(1f, Level.meter(0.0))
        assertEquals(1f, Level.meter(6.0))
    }

    @Test
    fun length_limitsTheSamplesRead() {
        val loudThenSilent = sine(1.0) + ByteArray(640)
        assertEquals(-3.0, Level.dbfs(loudThenSilent, 640), 0.2)
    }

    @Test
    fun verdicts() {
        assertEquals(MicVerdict.NothingHeard, micVerdict(-70.0))
        assertEquals(MicVerdict.TooQuiet, micVerdict(-40.0))
        assertEquals(MicVerdict.Good, micVerdict(-20.0))
        assertEquals(MicVerdict.TooLoud, micVerdict(-1.0))
    }
}
