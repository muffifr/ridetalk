package com.ridetalk.session

import com.ridetalk.link.Msg
import com.ridetalk.session.Effect.CancelTimer
import com.ridetalk.session.Effect.Disconnect
import com.ridetalk.session.Effect.PlayTone
import com.ridetalk.session.Effect.Send
import com.ridetalk.session.Effect.SetActive
import com.ridetalk.session.Effect.SetHold
import com.ridetalk.session.Effect.ShowIncoming
import com.ridetalk.session.Effect.StartAudio
import com.ridetalk.session.Effect.StartTimer
import com.ridetalk.session.Effect.StopAudio
import com.ridetalk.session.Event.LinkLost
import com.ridetalk.session.Event.LinkRestored
import com.ridetalk.session.Event.LocalAnswer
import com.ridetalk.session.Event.LocalHangUp
import com.ridetalk.session.Event.LocalHold
import com.ridetalk.session.Event.LocalStart
import com.ridetalk.session.Event.LocalUnhold
import com.ridetalk.session.Event.RealCallIncoming
import com.ridetalk.session.Event.ReconnectTimeout
import com.ridetalk.session.Event.Remote
import com.ridetalk.session.Event.RingTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class RideSessionTest {

    private val id = 100L
    private fun session(autoAnswer: Boolean = false) =
        RideSession(partnerName = "Pillion", myName = "Rider", autoAnswer = autoAnswer)

    /** A session where both sides have answered and audio is flowing. */
    private fun live(): RideSession = session().apply {
        handle(LocalStart(id))
        handle(Remote(Msg.Answered(id)))
        handle(LocalAnswer)
        assertEquals(State.Live, state)
    }

    @Test
    fun localStart_ringsAndSendsStart() {
        val s = session()
        val fx = s.handle(LocalStart(id))
        assertEquals(State.Ringing, s.state)
        assertEquals(id, s.rideId)
        assertEquals(
            listOf(Send(Msg.Start(id, "Rider")), ShowIncoming, StartTimer(TimerKind.Ring, RING_TIMEOUT_MS)),
            fx,
        )
    }

    @Test
    fun remoteStart_rings() {
        val s = session()
        val fx = s.handle(Remote(Msg.Start(id, "Pillion")))
        assertEquals(State.Ringing, s.state)
        assertEquals(id, s.rideId)
        assertEquals(listOf(ShowIncoming, StartTimer(TimerKind.Ring, RING_TIMEOUT_MS)), fx)
    }

    @Test
    fun autoAnswer_answersImmediately() {
        val s = session(autoAnswer = true)
        val fx = s.handle(Remote(Msg.Start(id, "Pillion")))
        assertEquals(State.WaitingForPartner, s.state)
        assertEquals(
            listOf(
                ShowIncoming, StartTimer(TimerKind.Ring, RING_TIMEOUT_MS),
                Send(Msg.Answered(id)), SetActive, PlayTone(Tone.Waiting),
            ),
            fx,
        )
    }

    @Test
    fun answerFirst_waitsWithTone() {
        val s = session()
        s.handle(LocalStart(id))
        val fx = s.handle(LocalAnswer)
        assertEquals(State.WaitingForPartner, s.state)
        assertEquals(listOf(Send(Msg.Answered(id)), SetActive, PlayTone(Tone.Waiting)), fx)
    }

    @Test
    fun bothAnswer_goesLive() {
        // partner answers second
        val a = session()
        a.handle(LocalStart(id))
        a.handle(LocalAnswer)
        assertEquals(listOf(CancelTimer(TimerKind.Ring), StartAudio), a.handle(Remote(Msg.Answered(id))))
        assertEquals(State.Live, a.state)

        // partner answers first
        val b = session()
        b.handle(LocalStart(id))
        assertEquals(emptyList<Effect>(), b.handle(Remote(Msg.Answered(id))))
        assertEquals(State.Ringing, b.state)
        assertEquals(
            listOf(Send(Msg.Answered(id)), SetActive, CancelTimer(TimerKind.Ring), StartAudio),
            b.handle(LocalAnswer),
        )
        assertEquals(State.Live, b.state)
    }

    @Test
    fun ringTimeout_endsWithNoAnswer() {
        // we answered, partner never did
        val a = session()
        a.handle(LocalStart(id))
        a.handle(LocalAnswer)
        assertEquals(listOf(PlayTone(Tone.NoAnswer), Send(Msg.Reject(id)), Disconnect), a.handle(RingTimeout))
        assertEquals(State.Ended, a.state)

        // nobody answered: no tone
        val b = session()
        b.handle(LocalStart(id))
        assertEquals(listOf(Send(Msg.Reject(id)), Disconnect), b.handle(RingTimeout))
        assertEquals(State.Ended, b.state)
    }

    @Test
    fun rejectFromPartner_ends() {
        val s = session()
        s.handle(LocalStart(id))
        s.handle(LocalAnswer)
        val fx = s.handle(Remote(Msg.Reject(id)))
        assertEquals(State.Ended, s.state)
        assertEquals(listOf(CancelTimer(TimerKind.Ring), PlayTone(Tone.NoAnswer), Disconnect), fx)
    }

    @Test
    fun localReject_ends() {
        val s = session()
        s.handle(Remote(Msg.Start(id, "Pillion")))
        val fx = s.handle(Event.LocalReject)
        assertEquals(State.Ended, s.state)
        assertEquals(listOf(CancelTimer(TimerKind.Ring), Send(Msg.Reject(id)), Disconnect), fx)
    }

    @Test
    fun localHangUp_endsBoth() {
        val s = live()
        val fx = s.handle(LocalHangUp)
        assertEquals(State.Ended, s.state)
        assertEquals(listOf(Send(Msg.HangUp(id)), StopAudio, Disconnect), fx)
    }

    @Test
    fun remoteHangUp_ends() {
        val s = live()
        val fx = s.handle(Remote(Msg.HangUp(id)))
        assertEquals(State.Ended, s.state)
        assertEquals(listOf(StopAudio, PlayTone(Tone.Ended), Disconnect), fx)
    }

    @Test
    fun linkLost_reconnects_thenRestored() {
        val s = live()
        assertEquals(
            listOf(PlayTone(Tone.Reconnecting), StartTimer(TimerKind.Reconnect, RECONNECT_TIMEOUT_MS)),
            s.handle(LinkLost),
        )
        assertEquals(State.Reconnecting, s.state)
        // Answered lets a partner whose ride ended meanwhile say so; one still in the ride ignores it.
        assertEquals(listOf(CancelTimer(TimerKind.Reconnect), Send(Msg.Answered(id))), s.handle(LinkRestored))
        assertEquals(State.Live, s.state)
    }

    @Test
    fun hangUpWhileReconnecting_cancelsTimer() {
        val s = live()
        s.handle(LinkLost)
        assertEquals(
            listOf(CancelTimer(TimerKind.Reconnect), Send(Msg.HangUp(id)), StopAudio, Disconnect),
            s.handle(LocalHangUp),
        )
        assertEquals(State.Ended, s.state)
    }

    @Test
    fun reconnectTimeout_ends() {
        val s = live()
        s.handle(LinkLost)
        assertEquals(listOf(StopAudio, PlayTone(Tone.Ended), Disconnect), s.handle(ReconnectTimeout))
        assertEquals(State.Ended, s.state)
    }

    @Test
    fun linkLostBeforeLive_endsAsNoAnswer() {
        val s = session()
        s.handle(LocalStart(id))
        s.handle(LocalAnswer)
        assertEquals(
            listOf(CancelTimer(TimerKind.Ring), PlayTone(Tone.NoAnswer), Send(Msg.Reject(id)), Disconnect),
            s.handle(LinkLost),
        )
        assertEquals(State.Ended, s.state)
    }

    @Test
    fun hold_and_unhold() {
        val s = live()
        assertEquals(listOf(Send(Msg.Hold(id)), SetHold, StopAudio), s.handle(LocalHold))
        assertEquals(State.OnHold, s.state)
        assertEquals(listOf(Send(Msg.Unhold(id)), SetActive, StartAudio), s.handle(LocalUnhold))
        assertEquals(State.Live, s.state)
    }

    @Test
    fun linkLostWhileOnHold_restoresToOnHold() {
        val s = live()
        s.handle(LocalHold)
        s.handle(LinkLost)
        s.handle(LinkRestored)
        assertEquals(State.OnHold, s.state)
    }

    @Test
    fun realCallAnsweredWhileReconnecting_getsTheHelmet() {
        val s = live()
        s.handle(LinkLost)
        assertEquals(listOf(SetHold, StopAudio), s.handle(LocalHold))
        assertEquals(listOf(CancelTimer(TimerKind.Reconnect), Send(Msg.Hold(id))), s.handle(LinkRestored))
        assertEquals(State.OnHold, s.state)
        assertEquals(listOf(Send(Msg.Unhold(id)), SetActive, StartAudio), s.handle(LocalUnhold))
        assertEquals(State.Live, s.state)
    }

    @Test
    fun realCallEndsWhileReconnecting_rideComesOffHold() {
        val s = live()
        s.handle(LocalHold)
        s.handle(LinkLost)
        assertEquals(listOf(SetActive, StartAudio), s.handle(LocalUnhold))
        assertEquals(listOf(CancelTimer(TimerKind.Reconnect), Send(Msg.Unhold(id))), s.handle(LinkRestored))
        assertEquals(State.Live, s.state)
    }

    @Test
    fun realCallPlacedWhileWaiting_rejectsRide() {
        val s = session(autoAnswer = true)
        s.handle(LocalStart(id))
        assertEquals(listOf(CancelTimer(TimerKind.Ring), Send(Msg.Reject(id)), Disconnect), s.handle(LocalHold))
        assertEquals(State.Ended, s.state)
    }

    @Test
    fun remoteHold_playsTone() {
        val s = live()
        assertEquals(listOf(StopAudio, PlayTone(Tone.OnHold)), s.handle(Remote(Msg.Hold(id))))
        assertEquals(State.Live, s.state)
        assertEquals(listOf(StartAudio), s.handle(Remote(Msg.Unhold(id))))
    }

    @Test
    fun realCallDuringRing_rejectsRide() {
        val s = session()
        s.handle(Remote(Msg.Start(id, "Pillion")))
        val fx = s.handle(RealCallIncoming)
        assertEquals(State.Ended, s.state)
        assertEquals(listOf(CancelTimer(TimerKind.Ring), Send(Msg.Reject(id)), Disconnect), fx)
    }

    @Test
    fun realCallWhileLive_doesNothingUntilHold() {
        val s = live()
        assertEquals(emptyList<Effect>(), s.handle(RealCallIncoming))
        assertEquals(State.Live, s.state)
    }

    @Test
    fun simultaneousStart_keepsLowerRideId() {
        // our id is higher: adopt theirs, no second ring
        val a = session()
        a.handle(LocalStart(200L))
        assertEquals(emptyList<Effect>(), a.handle(Remote(Msg.Start(100L, "Pillion"))))
        assertEquals(100L, a.rideId)
        assertEquals(State.Ringing, a.state)

        // our id is lower: keep ours
        val b = session()
        b.handle(LocalStart(100L))
        assertEquals(emptyList<Effect>(), b.handle(Remote(Msg.Start(200L, "Rider"))))
        assertEquals(100L, b.rideId)

        // after adopting, answers for the kept id are accepted
        a.handle(LocalAnswer)
        a.handle(Remote(Msg.Answered(100L)))
        assertEquals(State.Live, a.state)
    }

    @Test
    fun simultaneousStart_withAutoAnswer_bothEndUpLive() {
        val a = session(autoAnswer = true)
        val b = session(autoAnswer = true)
        fun sent(fx: List<Effect>) = fx.filterIsInstance<Send>().map { it.msg }
        val toB = ArrayDeque(sent(a.handle(LocalStart(200L))))
        val toA = ArrayDeque(sent(b.handle(LocalStart(100L))))
        while (toA.isNotEmpty() || toB.isNotEmpty()) {
            toA.removeFirstOrNull()?.let { toB += sent(a.handle(Remote(it))) }
            toB.removeFirstOrNull()?.let { toA += sent(b.handle(Remote(it))) }
        }
        assertEquals(State.Live, a.state)
        assertEquals(State.Live, b.state)
        assertEquals(100L, a.rideId)
        assertEquals(100L, b.rideId)
    }

    @Test
    fun staleRideId_onReconnect_endsSession() {
        // Phone A already ended ride 100 and is idle; phone B is still reconnecting on ride 100.
        val idleA = session()
        assertEquals(listOf(Send(Msg.HangUp(id))), idleA.handle(Remote(Msg.Audio(id, 7, ByteArray(640)))))
        assertEquals(State.Idle, idleA.state)

        val b = live()
        b.handle(LinkLost)
        b.handle(LinkRestored)
        assertEquals(listOf(StopAudio, PlayTone(Tone.Ended), Disconnect), b.handle(Remote(Msg.HangUp(id))))
        assertEquals(State.Ended, b.state)
    }

    @Test
    fun mismatchedRideId_whileLive_isAnsweredWithHangUp() {
        val s = live()
        assertEquals(listOf(Send(Msg.HangUp(999L))), s.handle(Remote(Msg.Answered(999L))))
        assertEquals(State.Live, s.state)
        // never answer a stale HangUp/Reject with another message (no ping-pong)
        assertEquals(emptyList<Effect>(), s.handle(Remote(Msg.HangUp(999L))))
        assertEquals(emptyList<Effect>(), s.handle(Remote(Msg.Reject(999L))))
    }

    @Test
    fun ended_ignoresEverything() {
        val s = live()
        s.handle(LocalHangUp)
        assertEquals(emptyList<Effect>(), s.handle(LocalHangUp))
        assertEquals(emptyList<Effect>(), s.handle(Remote(Msg.Answered(id))))
        assertEquals(State.Ended, s.state)
    }
}
