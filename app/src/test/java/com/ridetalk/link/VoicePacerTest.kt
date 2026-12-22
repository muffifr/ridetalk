package com.ridetalk.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePacerTest {

    private var t = 0L
    private val pacer = VoicePacer { t }

    private fun voice(seq: Int) = Msg.Audio(1, seq, 7, ByteArray(0))

    /** [settledMaxMs]: the longest delay after the first 10 s. */
    private class Result(val maxDelayMs: Long, val settledMaxMs: Long, val lastDelayMs: Long, val heard: Double)

    /**
     * One rider talks for [seconds] over a link that, like Nearby, queues everything and sends it in order,
     * taking [msPerMessage] (at a given time) for each. A message then takes [latency] to arrive, and so
     * does its confirmation. Messages hold 20 ms of voice, or 40 ms while the link is slow, as in a ride.
     */
    private fun ride(seconds: Int, latency: Long = 20, confirms: Boolean = true, msPerMessage: (Long) -> Long): Result {
        val queue = ArrayDeque<Pair<Msg.Audio, Long>>()
        val arriving = ArrayDeque<Triple<Msg.Audio, Long, Long>>()
        val replies = ArrayDeque<Pair<Msg.Heard, Long>>()
        var confirmAt = -1L
        var busyUntil = 0L
        var max = 0L
        var settled = 0L
        var last = 0L
        var voiceMs = 0L
        var nextVoice = 0L
        var seq = 0
        while (t < seconds * 1000L) {
            if (t >= nextVoice) {
                val length = if (pacer.slow) 40 else 20
                nextVoice = t + length
                val a = Msg.Audio(1, seq++, 7, ByteArray(length))
                if (pacer.maySend("b", a)) queue.addLast(a to t)
            }
            if (queue.isNotEmpty() && t >= busyUntil) {
                val (a, sentAt) = queue.removeFirst()
                busyUntil = t + msPerMessage(t)
                arriving.addLast(Triple(a, sentAt, busyUntil + latency))
            }
            while (arriving.isNotEmpty() && arriving.first().third <= t) {
                val (a, sentAt, _) = arriving.removeFirst()
                last = t - sentAt
                max = maxOf(max, last)
                if (t > 10_000) settled = maxOf(settled, last)
                voiceMs += a.pcm.size
                if (confirms && pacer.received("a", a)) confirmAt = t + VoicePacer.CONFIRM_MS
            }
            if (t == confirmAt) pacer.confirmation("a")?.let { replies.addLast(it to t + latency) }
            while (replies.isNotEmpty() && replies.first().second <= t) pacer.heard("b", replies.removeFirst().first)
            t++
        }
        return Result(max, settled, last, voiceMs / (seconds * 1000.0))
    }

    @Test
    fun slowLinkWithoutConfirmations_fallsFurtherAndFurtherBehind() {
        // The first bug: a link that carries half the voice is 10 s late after 20 s.
        val r = ride(20, confirms = false) { 40 }
        assertTrue("${r.lastDelayMs} ms late", r.lastDelayMs > 9_000)
    }

    @Test
    fun linkThatAnswersSlowly_losesNothing() {
        // The second bug: with room to spare but a long way there and back, 0.3.2 left out 9 of 10 messages.
        for (latency in listOf(100L, 250L, 500L, 650L)) {
            t = 0
            val p = VoicePacerTest().ride(60, latency) { 5 }
            assertTrue("$latency ms: ${p.heard} heard", p.heard > 0.97)
        }
    }

    @Test
    fun radioThatStallsAllTheTime_losesNothing() {
        // Nothing for 600 ms in every 2 s, as when a helmet and Wi-Fi share the radio.
        var stalled = -1L
        val r = ride(60) { if (it / 2_000 != stalled) { stalled = it / 2_000; 600 } else 5 }
        assertEquals(0, pacer.skipped)
        assertTrue("${r.maxDelayMs} ms late", r.maxDelayMs < 700)
    }

    @Test
    fun goodLink_losesNothing() {
        ride(60) { 5 }
        assertEquals(0, pacer.skipped)
        assertEquals(false, pacer.slow)
    }

    @Test
    fun slowLink_stopsFallingBehind() {
        // A message takes 60 ms and holds 40 ms of voice: a third has to go.
        val r = ride(120) { 60 }
        assertTrue("${r.settledMaxMs} ms late", r.settledMaxMs < 2_500)
        assertTrue("${r.heard} heard", r.heard > 0.6)
        assertTrue(pacer.slow)
    }

    @Test
    fun halfSpeedLink_carriesEverythingInLongerMessages() {
        val r = ride(60) { 30 }
        assertTrue("${r.heard} heard", r.heard > 0.95)
        assertTrue("${r.settledMaxMs} ms late", r.settledMaxMs < 1_500)
    }

    @Test
    fun longStall_recoversAtOnce() {
        val r = ride(30) { if (it in 10_000 until 10_020) 4_000 else 5 }
        assertTrue("${r.lastDelayMs} ms late", r.lastDelayMs < 100)
        assertTrue("${r.heard} heard", r.heard > 0.85)
    }

    @Test
    fun lostConfirmation_doesNotSilenceTheRide() {
        pacer.maySend("b", voice(0))
        pacer.heard("b", Msg.Heard(1, 0, 7))
        pacer.maySend("b", voice(1)) // never confirmed
        t = 900
        assertEquals(true, pacer.maySend("b", voice(2)))
        t = 1_600
        assertEquals(false, pacer.maySend("b", voice(3)))
        t = 1_900
        assertEquals(true, pacer.maySend("b", voice(4)))
        pacer.heard("b", Msg.Heard(1, 4, 7))
        t = 1_920
        assertEquals(true, pacer.maySend("b", voice(5)))
    }

    @Test
    fun pair_isTimedButNeverHeldBack() {
        pacer.maySend("b", voice(0), always = true)
        pacer.heard("b", Msg.Heard(1, 0, 7))
        pacer.maySend("b", voice(1), always = true)
        t = 5_000
        assertEquals(true, pacer.maySend("b", voice(2), always = true))
        t = 5_010
        assertEquals(true, pacer.maySend("b", voice(3), always = true))
        assertEquals(0, pacer.skipped)
        pacer.heard("b", Msg.Heard(1, 1, 7))
        assertEquals(5_010, pacer.roundTripMs)
    }

    @Test
    fun oneSlowRider_doesNotHoldBackTheOther() {
        for (ep in listOf("slow", "fast")) {
            pacer.maySend(ep, voice(0))
            pacer.heard(ep, Msg.Heard(1, 0, 7))
            pacer.maySend(ep, voice(1))
            t = 1_000
            pacer.maySend(ep, voice(2))
            t = 0
        }
        pacer.heard("fast", Msg.Heard(1, 2, 7))
        t = 1_600
        assertEquals(false, pacer.maySend("slow", voice(3)))
        assertEquals(true, pacer.maySend("fast", voice(3)))
    }
}
