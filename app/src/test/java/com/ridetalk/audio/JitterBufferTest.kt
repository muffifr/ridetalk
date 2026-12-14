package com.ridetalk.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JitterBufferTest {

    private fun frame(seq: Int) = ByteArray(640) { (seq + 1).toByte() }
    private val silence = ByteArray(640)

    @Test
    fun inOrder_playsAfterTarget() {
        val jb = JitterBuffer(targetFrames = 3)
        jb.push(0, frame(0))
        jb.push(1, frame(1))
        assertArrayEquals("not enough buffered yet", silence, jb.pop())
        jb.push(2, frame(2))
        assertArrayEquals(frame(0), jb.pop())
        assertArrayEquals(frame(1), jb.pop())
        assertArrayEquals(frame(2), jb.pop())
    }

    @Test
    fun outOfOrder_isReordered() {
        val jb = JitterBuffer(targetFrames = 3)
        jb.push(1, frame(1))
        jb.push(0, frame(0))
        jb.push(2, frame(2))
        assertArrayEquals(frame(0), jb.pop())
        assertArrayEquals(frame(1), jb.pop())
    }

    @Test
    fun gap_returnsSilence() {
        val jb = JitterBuffer(targetFrames = 2)
        jb.push(0, frame(0))
        jb.push(2, frame(2))
        assertArrayEquals(frame(0), jb.pop())
        assertArrayEquals(silence, jb.pop())
        assertArrayEquals(frame(2), jb.pop())
    }

    @Test
    fun lateFrame_dropped() {
        val jb = JitterBuffer(targetFrames = 1)
        jb.push(5, frame(5))
        assertArrayEquals(frame(5), jb.pop())
        jb.push(4, frame(4))
        assertEquals(0, jb.size)
    }

    @Test
    fun overflow_trimsToTarget() {
        val jb = JitterBuffer(targetFrames = 3, maxFrames = 8)
        for (seq in 0 until 12) jb.push(seq, frame(seq))
        assertTrue("buffer must stay bounded, was ${jb.size}", jb.size <= 8)
        // the oldest frames were thrown away instead of building up delay
        assertArrayEquals(frame(6), jb.pop())
    }

    @Test
    fun overflowWhilePlaying_jumpsAheadInsteadOfPlayingSilence() {
        val jb = JitterBuffer(targetFrames = 3, maxFrames = 8)
        for (seq in 0 until 3) jb.push(seq, frame(seq))
        assertArrayEquals(frame(0), jb.pop())
        for (seq in 3 until 20) jb.push(seq, frame(seq))
        assertTrue(jb.size <= 8)
        val next = jb.pop()
        assertTrue("expected a real frame, not silence", !next.contentEquals(silence))
    }

    @Test
    fun underrun_rebuffers() {
        val jb = JitterBuffer(targetFrames = 2)
        jb.push(0, frame(0))
        jb.push(1, frame(1))
        jb.pop(); jb.pop()
        assertArrayEquals(silence, jb.pop())
        jb.push(2, frame(2))
        assertArrayEquals("waits for target again", silence, jb.pop())
        jb.push(3, frame(3))
        assertArrayEquals(frame(2), jb.pop())
    }
}
