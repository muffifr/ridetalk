package com.ridetalk.service

import com.ridetalk.link.Msg
import com.ridetalk.session.Event
import com.ridetalk.session.RING_TIMEOUT_MS
import com.ridetalk.session.State
import com.ridetalk.session.Tone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RideControllerTest {

    private class FakePorts : RidePorts {
        val calls = mutableListOf<String>()
        val sent = mutableListOf<Msg>()
        override fun showIncoming(partnerName: String) { calls += "ring:$partnerName" }
        override fun setActive() { calls += "active" }
        override fun setHold() { calls += "hold" }
        override fun disconnect() { calls += "disconnect" }
        override fun send(m: Msg) { sent += m }
        override fun startAudio() { calls += "audio+" }
        override fun stopAudio() { calls += "audio-" }
        override fun playTone(t: Tone) { calls += "tone:$t" }
    }

    private var config: RideController.Config? = RideController.Config("Sam", "Alex", autoAnswer = false)

    private fun TestScope.controller(ports: FakePorts) =
        RideController(this, ports, { config }, newRideId = { 42L })

    @Test
    fun startRide_needsTheLink() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.startRide(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(p.sent.isEmpty())

        c.linkUp(); c.startRide(); runCurrent()
        assertEquals(State.Ringing, c.ui.value.state)
        assertEquals(Msg.Start(42, "Alex"), p.sent.single())
        assertTrue("ring:Sam" in p.calls)
    }

    @Test
    fun startRide_withoutPartner_doesNothing() = runTest {
        config = null
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.startRide(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(p.sent.isEmpty())
    }

    @Test
    fun partnerStart_ringsThisPhone() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.remote(Msg.Start(7, "Sam")); runCurrent()
        assertEquals(State.Ringing, c.ui.value.state)
        assertEquals(listOf("ring:Sam"), p.calls)
    }

    @Test
    fun bothAnswer_audioFlowsWithRisingSeq() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.remote(Msg.Start(7, "Sam")); runCurrent()
        c.callEvent(Event.LocalAnswer); c.remote(Msg.Answered(7)); runCurrent()
        assertEquals(State.Live, c.ui.value.state)
        assertEquals(7L, c.liveRideId)
        assertTrue("audio+" in p.calls)

        p.sent.clear()
        c.capturedFrame(ByteArray(640)); c.capturedFrame(ByteArray(640))
        assertEquals(listOf(0, 1), p.sent.map { (it as Msg.Audio).seq })

        val played = mutableListOf<Int>()
        c.remoteAudio(Msg.Audio(7, 3, ByteArray(640))) { s, _ -> played += s }
        assertEquals(listOf(3), played)
    }

    @Test
    fun noAudioIsSentBeforeLive() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.remote(Msg.Start(7, "Sam")); runCurrent()
        p.sent.clear()
        c.capturedFrame(ByteArray(640))
        assertTrue(p.sent.isEmpty())
    }

    @Test
    fun ringTimeout_endsAndAllowsANewRide() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.startRide(); runCurrent()
        advanceTimeBy(RING_TIMEOUT_MS + 1)
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue("disconnect" in p.calls)
        assertTrue(Msg.Reject(42) in p.sent)

        p.sent.clear()
        c.startRide(); runCurrent()
        assertEquals(State.Ringing, c.ui.value.state)
    }

    @Test
    fun partnerHangsUp_toneThenDisconnect() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.remote(Msg.Start(7, "Sam")); runCurrent()
        c.callEvent(Event.LocalAnswer); c.remote(Msg.Answered(7)); runCurrent()
        c.remote(Msg.HangUp(7)); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertEquals(null, c.liveRideId)
        assertTrue("tone:Ended" in p.calls)
        assertFalse("the call must stay up while the tone plays", "disconnect" in p.calls)
        advanceTimeBy(RideController.toneMillis(Tone.Ended) + 1)
        assertTrue("disconnect" in p.calls)
    }

    @Test
    fun strayAudio_whileIdle_toldToStopOnce() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp()
        repeat(5) { c.remoteAudio(Msg.Audio(9, it, ByteArray(640))) { _, _ -> error("must not play") } }
        runCurrent()
        assertEquals(listOf<Msg>(Msg.HangUp(9)), p.sent)
    }

    @Test
    fun strayControlMessage_whileIdle_toldToStop_butHangUpIsNot() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.remote(Msg.Answered(5)); c.remote(Msg.HangUp(6)); runCurrent()
        assertEquals(listOf<Msg>(Msg.HangUp(5)), p.sent)
    }

    @Test
    fun linkDrops_whileLive_reconnects() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.remote(Msg.Start(7, "Sam")); runCurrent()
        c.callEvent(Event.LocalAnswer); c.remote(Msg.Answered(7)); runCurrent()
        c.linkDown(); runCurrent()
        assertEquals(State.Reconnecting, c.ui.value.state)
        assertFalse(c.ui.value.linkUp)
        assertEquals(null, c.liveRideId)
        c.linkUp(); runCurrent()
        assertEquals(State.Live, c.ui.value.state)
        assertEquals(7L, c.liveRideId)
    }

    @Test
    fun autoAnswer_afterTheRingPause() = runTest {
        config = RideController.Config("Sam", "Alex", autoAnswer = true)
        val p = FakePorts()
        val c = RideController(this, p, { config }, newRideId = { 42L }, autoAnswerMs = 10_000)
        c.linkUp(); c.remote(Msg.Start(7, "Sam")); runCurrent()
        advanceTimeBy(9_000)
        assertEquals(State.Ringing, c.ui.value.state)
        advanceTimeBy(1_001)
        assertEquals(State.WaitingForPartner, c.ui.value.state)
        assertTrue(Msg.Answered(7) in p.sent)
    }

    @Test
    fun autoAnswer_doesNotAnswerTwice() = runTest {
        config = RideController.Config("Sam", "Alex", autoAnswer = true)
        val p = FakePorts()
        val c = RideController(this, p, { config }, newRideId = { 42L }, autoAnswerMs = 10_000)
        c.linkUp(); c.remote(Msg.Start(7, "Sam")); runCurrent()
        c.callEvent(Event.LocalAnswer); runCurrent()
        advanceTimeBy(11_000)
        assertEquals(1, p.sent.count { it == Msg.Answered(7) })
    }

    @Test
    fun appHangUp_endsBoth() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp(); c.startRide(); runCurrent()
        c.hangUp(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(Msg.HangUp(42) in p.sent)
        assertTrue("disconnect" in p.calls)
    }
}
