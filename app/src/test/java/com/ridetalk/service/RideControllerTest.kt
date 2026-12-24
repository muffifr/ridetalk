package com.ridetalk.service

import com.ridetalk.link.Msg
import com.ridetalk.pairing.Partner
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
        override fun send(to: Collection<String>, m: Msg) { if (to.isNotEmpty()) sent += m }
        override fun startAudio() { calls += "audio+" }
        override fun stopAudio() { calls += "audio-" }
        override fun playTone(t: Tone) { calls += "tone:$t" }
        override var framesPerMessage = 1
    }

    private var config: RideController.Config? = RideController.Config("Alex", listOf(Partner("sam", "Sam")))

    private fun TestScope.controller(ports: FakePorts) =
        RideController(this, ports, { config }, "alex", newRideId = { 42L })

    @Test
    fun startRide_needsTheLink() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.startRide(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(p.sent.isEmpty())

        c.linkUp("sam", true); c.startRide(); runCurrent()
        // No ringing: this phone joins at once and waits for the partner's phone to join too.
        assertEquals(State.WaitingForPartner, c.ui.value.state)
        assertEquals(listOf<Msg>(Msg.Start(42, "Alex"), Msg.Answered(42)), p.sent)
        assertTrue("active" in p.calls)
    }

    @Test
    fun startRide_withoutPartner_doesNothing() = runTest {
        config = null
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.startRide(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(p.sent.isEmpty())
    }

    @Test
    fun partnerStart_joinsThisPhoneWithoutRinging() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Start(7, "Sam")); runCurrent()
        assertEquals(State.WaitingForPartner, c.ui.value.state)
        assertEquals(listOf<Msg>(Msg.Answered(7)), p.sent)
        c.remote("sam", Msg.Answered(7)); runCurrent()
        assertEquals(State.Live, c.ui.value.state)
        assertTrue("audio+" in p.calls)
    }

    @Test
    fun bothPhones_endUpLive() = runTest {
        val pa = FakePorts(); val pb = FakePorts()
        val a = RideController(this, pa, { RideController.Config("A", listOf(Partner("b", "B"))) }, "a", newRideId = { 42L })
        val b = RideController(this, pb, { RideController.Config("B", listOf(Partner("a", "A"))) }, "b", newRideId = { 99L })
        a.linkUp("b", true); b.linkUp("a", false); runCurrent()
        a.startRide(); runCurrent()
        pa.sent.toList().forEach { b.remote("a", it) }; runCurrent()
        pb.sent.toList().forEach { a.remote("b", it) }; runCurrent()
        assertEquals(State.Live, a.ui.value.state)
        assertEquals(State.Live, b.ui.value.state)
    }

    @Test
    fun realCall_holdsThenResumes() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Start(7, "Sam")); c.remote("sam", Msg.Answered(7)); runCurrent()
        c.realCallAnswered(); runCurrent()
        assertEquals(State.OnHold, c.ui.value.state)
        assertTrue("hold" in p.calls)
        c.realCallEnded(); runCurrent()
        assertEquals(State.Live, c.ui.value.state)
    }

    @Test
    fun bothAnswer_audioFlowsWithRisingSeq() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Start(7, "Sam")); runCurrent()
        c.remote("sam", Msg.Answered(7)); runCurrent()
        assertEquals(State.Live, c.ui.value.state)
        assertEquals(7L, c.liveRideId)
        assertTrue("audio+" in p.calls)

        p.sent.clear()
        repeat(4) { c.capturedFrame(ByteArray(320)) }
        val sent = p.sent.map { it as Msg.Audio }
        assertEquals(listOf(320, 320, 320, 320), sent.map { it.pcm.size })
        assertEquals(listOf(0, 1, 2, 3), sent.map { it.seq - sent[0].seq })

        val played = mutableListOf<Int>()
        c.remoteAudio("sam", Msg.Audio(7, 3, Msg.speakerOf("sam"), ByteArray(640))) { played += it.seq }
        assertEquals(listOf(3), played)
    }

    @Test
    fun slowLink_getsFewerLongerVoiceMessages() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Start(7, "Sam")); runCurrent()
        c.remote("sam", Msg.Answered(7)); runCurrent()
        p.sent.clear()
        p.framesPerMessage = 4
        repeat(8) { c.capturedFrame(ByteArray(320)) }
        p.framesPerMessage = 2
        repeat(2) { c.capturedFrame(ByteArray(320)) }
        val sent = p.sent.map { it as Msg.Audio }
        assertEquals(listOf(1280, 1280, 640), sent.map { it.pcm.size })
        assertEquals(listOf(0, 4, 8), sent.map { it.seq - sent[0].seq })
    }

    @Test
    fun noAudioIsSentBeforeLive() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Start(7, "Sam")); runCurrent()
        assertEquals(State.WaitingForPartner, c.ui.value.state)
        p.sent.clear()
        repeat(2) { c.capturedFrame(ByteArray(640)) }
        assertTrue(p.sent.isEmpty())
    }

    @Test
    fun ringTimeout_endsAndAllowsANewRide() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.startRide(); runCurrent()
        advanceTimeBy(RING_TIMEOUT_MS + 1)
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(Msg.Reject(42) in p.sent)
        assertTrue("tone:NoAnswer" in p.calls)
        advanceTimeBy(RideController.toneMillis(Tone.NoAnswer) + RideController.TONE_TAIL_MS + 1)
        assertTrue("disconnect" in p.calls)

        p.sent.clear()
        c.startRide(); runCurrent()
        assertEquals(State.WaitingForPartner, c.ui.value.state)
    }

    @Test
    fun partnerHangsUp_toneThenDisconnect() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Start(7, "Sam")); runCurrent()
        c.remote("sam", Msg.Answered(7)); runCurrent()
        c.remote("sam", Msg.HangUp(7)); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertEquals(null, c.liveRideId)
        assertTrue("tone:Ended" in p.calls)
        assertFalse("the call must stay up while the tone plays", "disconnect" in p.calls)
        advanceTimeBy(RideController.toneMillis(Tone.Ended) + RideController.TONE_TAIL_MS + 1)
        assertTrue("disconnect" in p.calls)
    }

    @Test
    fun strayAudio_whileIdle_toldToStopOnce() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true)
        repeat(5) { c.remoteAudio("sam", Msg.Audio(9, it, 1, ByteArray(640))) { error("must not play") } }
        runCurrent()
        assertEquals(listOf<Msg>(Msg.HangUp(9)), p.sent)
    }

    @Test
    fun strayAudio_afterANewLink_isToldToStopAgain() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Answered(9)); runCurrent()
        c.linkDown("sam"); c.linkUp("sam", true); c.remote("sam", Msg.Answered(9)); runCurrent()
        assertEquals(listOf<Msg>(Msg.HangUp(9), Msg.HangUp(9)), p.sent)
    }

    @Test
    fun realCallUp_noRideTakesTheHelmet() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.realCallAnswered(); c.remote("sam", Msg.Start(7, "Sam")); c.startRide(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertEquals(listOf<Msg>(Msg.Reject(7)), p.sent)
        assertTrue(p.calls.isEmpty())

        c.realCallEnded(); c.remote("sam", Msg.Start(8, "Sam")); runCurrent()
        assertEquals(State.WaitingForPartner, c.ui.value.state)
        c.hangUp(); runCurrent()
    }

    @Test
    fun strayControlMessage_whileIdle_toldToStop_butHangUpIsNot() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.remote("sam", Msg.Answered(5)); c.remote("sam", Msg.HangUp(6)); runCurrent()
        assertEquals(listOf<Msg>(Msg.HangUp(5)), p.sent)
    }

    @Test
    fun linkDrops_whileLive_reconnects() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.remote("sam", Msg.Start(7, "Sam")); runCurrent()
        c.remote("sam", Msg.Answered(7)); runCurrent()
        c.linkDown("sam"); runCurrent()
        assertEquals(State.Reconnecting, c.ui.value.state)
        assertFalse(c.ui.value.linkUp)
        assertEquals(null, c.liveRideId)
        c.linkUp("sam", true); runCurrent()
        assertEquals(State.Live, c.ui.value.state)
        assertEquals(7L, c.liveRideId)
    }

    @Test
    fun appHangUp_endsBoth() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.startRide(); runCurrent()
        c.hangUp(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(Msg.HangUp(42) in p.sent)
        assertTrue("disconnect" in p.calls)
    }

    @Test
    fun startDuringAPhoneCall_saysWhy() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.realCallAnswered(); c.startRide(); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertEquals("You're on a phone call. Start the ride when it ends.", c.ui.value.notice)
        c.realCallEnded(); c.startRide(); runCurrent()
        assertEquals(null, c.ui.value.notice)
        c.remote("sam", Msg.Reject(42)); runCurrent()
        assertEquals("Sam can't join now, maybe because of a phone call.", c.ui.value.notice)
    }

    @Test
    fun partnerOnAPhoneCall_showsAndHangUpLeavesNoNotice() = runTest {
        val c = controller(FakePorts())
        c.linkUp("sam", true); c.startRide(); c.remote("sam", Msg.Answered(42)); runCurrent()
        assertFalse(c.ui.value.othersOnCall)
        c.remote("sam", Msg.Hold(42)); runCurrent()
        assertTrue(c.ui.value.othersOnCall)
        c.remote("sam", Msg.HangUp(42)); runCurrent()
        assertEquals(null, c.ui.value.notice)
    }

    @Test
    fun noBeepsIntoAPhoneCall() = runTest {
        val p = FakePorts()
        val c = controller(p)
        c.linkUp("sam", true); c.startRide(); c.remote("sam", Msg.Answered(42)); c.realCallAnswered(); runCurrent()
        p.calls.clear()
        c.linkDown("sam"); c.linkUp("sam", true); c.remote("sam", Msg.HangUp(42)); runCurrent()
        assertEquals(State.Idle, c.ui.value.state)
        assertTrue(p.calls.toString(), p.calls.none { it.startsWith("tone") })
    }
}
