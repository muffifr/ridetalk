package com.ridetalk.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // ---- adaptive cushion (latency) ----

    private fun adaptive() = JitterBuffer(
        targetFrames = 2, minTarget = 1, maxTarget = 6, maxFrames = 10,
        windowPops = 10, calmWindows = 2,
    )

    @Test
    fun fixedByDefault_targetNeverMoves() {
        val jb = JitterBuffer(targetFrames = 3)
        jb.push(0, frame(0)); jb.push(1, frame(1)); jb.push(2, frame(2))
        repeat(5) { jb.pop() } // runs dry
        assertEquals(3, jb.target)
    }

    @Test
    fun underrun_growsCushion() {
        val jb = adaptive()
        var seq = 0
        jb.push(seq++, frame(0)); jb.push(seq++, frame(1))
        jb.pop(); jb.pop()
        jb.pop() // dry
        assertEquals(1, jb.underruns)
        assertEquals(3, jb.target)
        // it now waits for 3 frames before playing again
        jb.push(seq++, frame(2)); jb.push(seq++, frame(3))
        assertArrayEquals(silence, jb.pop())
        jb.push(seq, frame(4))
        assertArrayEquals(frame(2), jb.pop())
    }

    @Test
    fun underrun_growthIsCapped() {
        val jb = adaptive()
        var seq = 0
        repeat(20) {
            while (jb.size < jb.target) { jb.push(seq, frame(seq)); seq++ }
            while (jb.size > 0) jb.pop()
            jb.pop() // dry
        }
        assertEquals(6, jb.target)
    }

    @Test
    fun steadyLink_shrinksToMinimum() {
        val jb = adaptive()
        var seq = 0
        jb.push(seq, frame(seq)); seq++
        jb.push(seq, frame(seq)); seq++
        repeat(200) {
            jb.pop()
            jb.push(seq, frame(seq)); seq++
        }
        assertEquals(0, jb.underruns)
        assertEquals(1, jb.target)
        assertTrue("delay should settle at about one frame, was ${jb.size}", jb.size <= 2)
    }

    @Test
    fun fastSender_delayDoesNotBuildUp() {
        // sender clock 10% fast: 11 frames arrive for every 10 played
        val jb = adaptive()
        var seq = 0
        repeat(2) { jb.push(seq, frame(seq)); seq++ }
        repeat(500) { i ->
            jb.pop()
            jb.push(seq, frame(seq)); seq++
            if (i % 10 == 0) { jb.push(seq, frame(seq)); seq++ }
        }
        assertTrue("buffer must not creep up, was ${jb.size}", jb.size <= 4)
        assertTrue(jb.dropped > 0)
    }

    @Test
    fun catchUp_keepsSequenceContinuous() {
        val jb = JitterBuffer(targetFrames = 2, maxFrames = 10, windowPops = 4)
        for (s in 0 until 8) jb.push(s, frame(s))
        // plays 0..3, then the window ends with 4 extra frames queued: one stale frame is dropped
        for (s in 0 until 4) assertArrayEquals(frame(s), jb.pop())
        assertEquals(1, jb.dropped)
        assertArrayEquals(frame(5), jb.pop())
        assertArrayEquals(frame(6), jb.pop())
    }

    // ---- winning back delay during pauses ----

    private fun quiet(seq: Int) = ByteArray(640) // silence: a pause between words

    @Test
    fun burstAfterStall_extraDelaySkippedDuringPause() {
        val jb = JitterBuffer(targetFrames = 2, maxFrames = 20, windowPops = 4)
        // A stall, then 12 frames at once: 10 frames more than the cushion. The speaker says a word
        // (frames 0..5), then pauses (6..11).
        for (s in 0 until 6) jb.push(s, frame(s))
        for (s in 6 until 12) jb.push(s, quiet(s))
        for (s in 0 until 4) assertArrayEquals("speech is never skipped", frame(s), jb.pop())
        // End of window: frame 4 dropped at once, the rest waits for the pause.
        assertArrayEquals(frame(5), jb.pop())
        // The pause is cut short instead of draining one frame every few seconds.
        jb.pop()
        assertTrue("delay should be back to the cushion, was ${jb.size}", jb.size <= 2)
        assertTrue(jb.dropped >= 5)
    }

    @Test
    fun continuousSpeech_isNotSkipped() {
        val jb = JitterBuffer(targetFrames = 2, maxFrames = 20, windowPops = 4)
        for (s in 0 until 10) jb.push(s, frame(s))
        val played = (0 until 6).map { jb.pop()[0] - 1 }
        // only the one stale frame at the window end is dropped
        assertEquals(listOf(0, 1, 2, 3, 5, 6), played)
    }

    @Test
    fun delayMs_usesFrameLength() {
        val jb = JitterBuffer(targetFrames = 2, frameMs = 10)
        jb.push(0, frame(0)); jb.push(1, frame(1)); jb.push(2, frame(2))
        assertEquals(30, jb.delayMs)
    }

    private fun intercom() = JitterBuffer(targetFrames = 3, minTarget = 2, maxTarget = 12, maxFrames = 20, frameBytes = 4, windowPops = 50, calmWindows = 10, frameMs = 10)

    private fun loud(v: Int = 9) = byteArrayOf(0, v.toByte(), 0, v.toByte())

    @Test
    fun `muting again and again adds no delay`() {
        val b = intercom()
        var seq = 0
        repeat(10) {
            repeat(200) { b.push(seq++, loud()); b.pop() }
            repeat(200) { b.pop() } // muted
        }
        assertTrue("cushion ${b.target}", b.target <= 3)
        assertEquals(0, b.size)
        assertEquals(0, b.underruns)
    }

    @Test
    fun `what was left before a pause is not played after it`() {
        val b = intercom()
        for (i in 0..5) b.push(i, loud(1))
        repeat(10) { b.pop() }
        b.push(6, loud(1)) // the last word's tail, too short to play
        repeat(60) { b.pop() }
        for (i in 7..12) b.push(i, loud(2))
        val heard = List(6) { b.pop()[1].toInt() }
        assertFalse(1 in heard)
        assertTrue(2 in heard)
    }

    @Test
    fun `a rider who counts from the start again is heard`() {
        val b = intercom()
        for (i in 50_000..50_005) { b.push(i, loud()); b.pop() }
        for (i in 10..15) b.push(i, loud(5))
        assertEquals(5, List(4) { b.pop()[1].toInt() }.max())
    }
}
