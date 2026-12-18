package com.ridetalk.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeLevelTest {
    @Test fun endsMapToEnds() {
        assertEquals(1, VolumeLevel.toIndex(0, 1, 7))
        assertEquals(7, VolumeLevel.toIndex(100, 1, 7))
        assertEquals(0, VolumeLevel.toPercent(1, 1, 7))
        assertEquals(100, VolumeLevel.toPercent(7, 1, 7))
    }

    @Test fun roundTripKeepsTheStep() {
        for (i in 0..15) assertEquals(i, VolumeLevel.toIndex(VolumeLevel.toPercent(i, 0, 15), 0, 15))
        for (i in 1..7) assertEquals(i, VolumeLevel.toIndex(VolumeLevel.toPercent(i, 1, 7), 1, 7))
    }

    @Test fun outOfRangeIsClamped() {
        assertEquals(15, VolumeLevel.toIndex(250, 0, 15))
        assertEquals(0, VolumeLevel.toIndex(-5, 0, 15))
        assertEquals(100, VolumeLevel.toPercent(20, 0, 15))
    }

    @Test fun degenerateRange() {
        assertEquals(5, VolumeLevel.toIndex(30, 5, 5))
        assertEquals(100, VolumeLevel.toPercent(5, 5, 5))
    }
}
