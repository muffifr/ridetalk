package com.ridetalk.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePacerTest {

    private var t = 0L
    private val pacer = VoicePacer { t }

    private fun voice(seq: Int) = Msg.Audio(1, seq, 7, ByteArray(0))

    /** [settledMaxMs]: the longest delay after the first 5 s. */
    private class Result(val maxDelayMs: Long, val settledMaxMs: Long, val lastDelayMs: Long, val delivered: Int)

    /**
     * One rider talks for [seconds] over a link that, like Nearby, queues everything and sends it in order,
     * taking [msPerMessage] (at a given time) for each 10 ms voice message. Confirmations take 50 ms to come back.
     */
    private fun ride(seconds: Int, confirms: Boolean = true, msPerMessage: (Long) -> Long): Result {
        val queue = ArrayDeque<Pair<Msg.Audio, Long>>()
        val replies = ArrayDeque<Pair<Msg.Heard, Long>>()
        var confirmAt = -1L
        var busyUntil = 0L
        var max = 0L
        var settled = 0L
        var last = 0L
        var delivered = 0
        val start = t
        val end = t + seconds * 1000L
        while (t < end) {
            if (t % 10 == 0L) voice((t / 10).toInt()).let { if (pacer.maySend("b", it)) queue.addLast(it to t) }
            if (queue.isNotEmpty() && t >= busyUntil) {
                val (a, sentAt) = queue.removeFirst()
                busyUntil = t + msPerMessage(t)
                last = busyUntil - sentAt
                max = maxOf(max, last)
                if (t - start > 5_000) settled = maxOf(settled, last)
                delivered++
                if (confirms && pacer.received("a", a)) confirmAt = busyUntil + VoicePacer.CONFIRM_MS
            }
            if (t == confirmAt) pacer.confirmation("a")?.let { replies.addLast(it to t + 50) }
            while (replies.isNotEmpty() && replies.first().second <= t) pacer.heard("b", replies.removeFirst().first)
            t++
        }
        return Result(max, settled, last, delivered)
    }

    @Test
    fun slowLinkWithoutConfirmations_fallsFurtherAndFurtherBehind() {
        // The bug: a link that carries half the voice is 10 s late after 20 s. Also what an older phone still gets.
        val r = ride(20, confirms = false) { 20 }
        assertTrue("${r.lastDelayMs} ms late", r.lastDelayMs > 9_000)
    }

    @Test
    fun slowLink_staysCloseToLive() {
        val r = ride(120) { 20 }
        assertTrue("${r.maxDelayMs} ms late", r.maxDelayMs < 500)
        assertTrue("the link is still used fully: ${r.delivered}", r.delivered > 5_000)
        assertTrue(pacer.skipped > 0)
        assertTrue(pacer.slow)
        t += 60_000
        assertEquals(false, pacer.slow)
    }

    @Test
    fun verySlowLink_staysCloseToLive() {
        // A tenth of what the voice needs: mostly gaps, but what gets through is recent.
        val r = ride(120) { 100 }
        assertTrue("${r.maxDelayMs} ms late at first", r.maxDelayMs < 2_500)
        assertTrue("${r.settledMaxMs} ms late", r.settledMaxMs < 700)
        assertTrue("the link is still used: ${r.delivered}", r.delivered > 900)
    }

    @Test
    fun linkThatTurnsSlowDuringTheRide_staysCloseToLive() {
        val r = ride(60) { if (it < 30_000) 5 else 40 }
        assertTrue("${r.maxDelayMs} ms late", r.maxDelayMs < 2_000)
        assertTrue("${r.lastDelayMs} ms late", r.lastDelayMs < 500)
    }

    @Test
    fun goodLink_losesNothing() {
        val r = ride(60) { 5 }
        assertEquals(0, pacer.skipped)
        assertEquals(false, pacer.slow)
        assertEquals(6_000, r.delivered)
    }

    @Test
    fun shortStall_recoversAtOnce() {
        // Two seconds of nothing, 10 s into the ride.
        val r = ride(20) { if (it in 10_000 until 10_010) 2_000 else 5 }
        assertTrue("${r.lastDelayMs} ms late", r.lastDelayMs < 20)
        assertTrue("skipped ${pacer.skipped}", pacer.skipped in 100..200)
    }

    @Test
    fun lostConfirmation_doesNotSilenceTheRide() {
        pacer.maySend("b", voice(0))
        pacer.heard("b", Msg.Heard(1, 0, 7))
        pacer.maySend("b", voice(1)) // never confirmed
        t = 500
        assertEquals(false, pacer.maySend("b", voice(2)))
        t = 1_000
        assertEquals(true, pacer.maySend("b", voice(3)))
        pacer.heard("b", Msg.Heard(1, 3, 7))
        t = 1_010
        assertEquals(true, pacer.maySend("b", voice(4)))
    }

    @Test
    fun oneSlowRider_doesNotHoldBackTheOther() {
        for (ep in listOf("slow", "fast")) {
            pacer.maySend(ep, voice(0))
            pacer.heard(ep, Msg.Heard(1, 0, 7))
            pacer.maySend(ep, voice(1))
        }
        pacer.heard("fast", Msg.Heard(1, 1, 7))
        t = 500
        assertEquals(false, pacer.maySend("slow", voice(2)))
        assertEquals(true, pacer.maySend("fast", voice(2)))
    }
}
