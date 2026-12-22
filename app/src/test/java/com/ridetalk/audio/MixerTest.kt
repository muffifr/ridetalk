package com.ridetalk.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class MixerTest {
    private fun pcm(vararg v: Int) = ByteArray(v.size * 2) { (v[it / 2] shr (8 * (it % 2))).toByte() }

    @Test
    fun voicesAreAdded_andClipped() {
        assertArrayEquals(pcm(300, -300, 32767, -32768), mixPcm(listOf(pcm(100, -100, 30000, -30000), pcm(200, -200, 30000, -30000)), 8))
    }

    @Test
    fun nobody_isSilence_oneVoice_isUntouched() {
        assertArrayEquals(ByteArray(4), mixPcm(emptyList(), 4))
        assertArrayEquals(pcm(5, -5), mixPcm(listOf(pcm(5, -5)), 4))
    }
}
