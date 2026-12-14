package com.ridetalk.audio

import com.ridetalk.session.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TonesTest {
    @Test
    fun lengths() {
        // 16 kHz mono PCM16 = 32 bytes per ms
        assertEquals(6400, Tones.pcm(Tone.Waiting).size)     // 200 ms
        assertEquals(19200, Tones.pcm(Tone.NoAnswer).size)   // 250 + 100 gap + 250 ms
        assertEquals(3200, Tones.pcm(Tone.Reconnecting).size) // 100 ms
        assertEquals(9600, Tones.pcm(Tone.OnHold).size)      // 300 ms
        assertEquals(12800, Tones.pcm(Tone.Ended).size)      // 200 + 200 ms
    }

    @Test
    fun tonesAreAudible() {
        for (t in Tone.entries) {
            assertTrue("$t is silent", Tones.pcm(t).any { it.toInt() != 0 })
        }
    }
}
