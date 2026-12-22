package com.ridetalk.session

import com.ridetalk.link.Msg

const val RING_TIMEOUT_MS = 45_000L
const val RECONNECT_TIMEOUT_MS = 120_000L

enum class State { Idle, Ringing, WaitingForPartner, Live, Reconnecting, OnHold, Ended }
enum class Tone { Waiting, NoAnswer, Reconnecting, OnHold, Ended }
enum class TimerKind { Ring, Reconnect }

sealed class Event {
    data class LocalStart(val rideId: Long) : Event()
    data class Remote(val msg: Msg) : Event()
    data object LocalAnswer : Event()
    data object LocalReject : Event()
    data object LocalHangUp : Event()
    data object LinkLost : Event()
    data object LinkRestored : Event()
    data object RingTimeout : Event()
    data object ReconnectTimeout : Event()
    /** The user answered a real phone call, so the intercom goes on hold. */
    data object LocalHold : Event()
    data object LocalUnhold : Event()
    /** A real phone call started ringing. */
    data object RealCallIncoming : Event()
}

sealed class Effect {
    data object ShowIncoming : Effect()
    data object SetActive : Effect()
    data object SetHold : Effect()
    data object Disconnect : Effect()
    data object StartAudio : Effect()
    data object StopAudio : Effect()
    data class Send(val msg: Msg) : Effect()
    data class PlayTone(val tone: Tone) : Effect()
    data class StartTimer(val kind: TimerKind, val millis: Long) : Effect()
    data class CancelTimer(val kind: TimerKind) : Effect()
}

/**
 * One ride, from the first ring to the end, as seen by one phone. "The partner" is the rest of the group
 * taken together: RideController boils several riders down to one.
 * Pure logic: the caller feeds [Event]s and carries out the returned [Effect]s in order.
 */
class RideSession(
    private val partnerName: String,
    private val myName: String,
    private val autoAnswer: Boolean,
) {
    var state: State = State.Idle
        private set
    var rideId: Long? = null
        private set

    private var localAnswered = false
    private var remoteAnswered = false
    /** State to return to when the link comes back. */
    private var beforeReconnect: State = State.Live
    /** The last thing we told the partner was that this phone is on hold. */
    private var toldHold = false

    fun handle(e: Event): List<Effect> {
        if (state == State.Ended) return emptyList()
        return when (e) {
            is Event.LocalStart -> onLocalStart(e.rideId)
            is Event.Remote -> onRemote(e.msg)
            Event.LocalAnswer -> if (ringing()) answer() else emptyList()
            Event.LocalReject, Event.RealCallIncoming -> if (ringing()) rejectLocally() else emptyList()
            Event.LocalHangUp -> if (state == State.Idle) emptyList() else hangUpLocally()
            Event.RingTimeout -> if (ringing()) noAnswer(cancelRing = false) else emptyList()
            Event.LinkLost -> onLinkLost()
            Event.LinkRestored -> onLinkRestored()
            Event.ReconnectTimeout -> if (state == State.Reconnecting) {
                end(listOf(Effect.StopAudio, Effect.PlayTone(Tone.Ended), Effect.Disconnect))
            } else emptyList()
            Event.LocalHold -> when {
                state == State.Live -> {
                    state = State.OnHold
                    toldHold = true
                    listOf(Effect.Send(Msg.Hold(id())), Effect.SetHold, Effect.StopAudio)
                }
                // The real call still gets the helmet; the partner is told once the link is back.
                state == State.Reconnecting && beforeReconnect == State.Live -> {
                    beforeReconnect = State.OnHold
                    listOf(Effect.SetHold, Effect.StopAudio)
                }
                // A call placed from this phone goes off-hook without ringing first.
                ringing() -> rejectLocally()
                else -> emptyList()
            }
            Event.LocalUnhold -> when {
                state == State.OnHold -> {
                    state = State.Live
                    toldHold = false
                    listOf(Effect.Send(Msg.Unhold(id())), Effect.SetActive, Effect.StartAudio)
                }
                state == State.Reconnecting && beforeReconnect == State.OnHold -> {
                    beforeReconnect = State.Live
                    listOf(Effect.SetActive, Effect.StartAudio)
                }
                else -> emptyList()
            }
        }
    }

    private fun ringing() = state == State.Ringing || state == State.WaitingForPartner
    private fun id() = rideId!!

    private fun onLocalStart(newId: Long): List<Effect> {
        if (state != State.Idle) return emptyList()
        rideId = newId
        return listOf(Effect.Send(Msg.Start(newId, myName))) + ring()
    }

    private fun ring(): List<Effect> {
        state = State.Ringing
        val fx = listOf(Effect.ShowIncoming, Effect.StartTimer(TimerKind.Ring, RING_TIMEOUT_MS))
        return if (autoAnswer) fx + answer() else fx
    }

    private fun answer(): List<Effect> {
        localAnswered = true
        val fx = listOf(Effect.Send(Msg.Answered(id())), Effect.SetActive)
        return if (remoteAnswered) fx + goLive() else {
            state = State.WaitingForPartner
            fx + Effect.PlayTone(Tone.Waiting)
        }
    }

    private fun goLive(): List<Effect> {
        state = State.Live
        return listOf(Effect.CancelTimer(TimerKind.Ring), Effect.StartAudio)
    }

    private fun onRemote(m: Msg): List<Effect> {
        if (m is Msg.Start) {
            if (state == State.Idle) {
                rideId = m.rideId
                return ring()
            }
            if (ringing() && m.rideId != rideId) {
                // The host's ride wins, whether both tapped at once or the host was already riding.
                // Only a guest gets here: the host's RideController keeps its own ride.
                rideId = m.rideId
                remoteAnswered = false
                return if (localAnswered) listOf(Effect.Send(Msg.Answered(m.rideId))) else emptyList()
            }
        }
        if (m.rideId != rideId) return stale(m)
        return when (m) {
            is Msg.Start -> emptyList()
            is Msg.Answered -> when (state) {
                State.Ringing -> { remoteAnswered = true; emptyList() }
                State.WaitingForPartner -> { remoteAnswered = true; goLive() }
                else -> emptyList()
            }
            is Msg.Reject -> if (ringing()) {
                end(listOf(Effect.CancelTimer(TimerKind.Ring)) + noAnswerTone() + Effect.Disconnect)
            } else emptyList()
            is Msg.HangUp -> end(cancelTimers() + listOf(Effect.StopAudio, Effect.PlayTone(Tone.Ended), Effect.Disconnect))
            is Msg.Hold -> if (state == State.Live) listOf(Effect.StopAudio, Effect.PlayTone(Tone.OnHold)) else emptyList()
            is Msg.Unhold -> if (state == State.Live) listOf(Effect.StartAudio) else emptyList()
            is Msg.Audio -> emptyList() // played by the caller while Live
            is Msg.Riders, is Msg.Save, is Msg.Mute -> emptyList() // about the group: RideController handles it
            is Msg.Bye -> emptyList() // about the link, not the ride: RideService handles it
            is Msg.Heard -> emptyList() // about the link: NearbyLink handles it
        }
    }

    /** A message from a ride this phone isn't in: tell the sender to stop, unless it's already stopping. */
    private fun stale(m: Msg): List<Effect> =
        if (m is Msg.HangUp || m is Msg.Reject || m is Msg.Bye) emptyList() else listOf(Effect.Send(Msg.HangUp(m.rideId)))

    private fun rejectLocally(): List<Effect> =
        end(listOf(Effect.CancelTimer(TimerKind.Ring), Effect.Send(Msg.Reject(id())), Effect.Disconnect))

    private fun hangUpLocally(): List<Effect> =
        end(cancelTimers() + listOf(Effect.Send(Msg.HangUp(id())), Effect.StopAudio, Effect.Disconnect))

    private fun noAnswer(cancelRing: Boolean): List<Effect> {
        val cancel = if (cancelRing) listOf(Effect.CancelTimer(TimerKind.Ring)) else emptyList()
        return end(cancel + noAnswerTone() + Effect.Send(Msg.Reject(id())) + Effect.Disconnect)
    }

    private fun noAnswerTone(): List<Effect> =
        if (localAnswered) listOf(Effect.PlayTone(Tone.NoAnswer)) else emptyList()

    private fun onLinkLost(): List<Effect> = when (state) {
        State.Ringing, State.WaitingForPartner -> noAnswer(cancelRing = true)
        State.Live, State.OnHold -> {
            beforeReconnect = state
            state = State.Reconnecting
            listOf(Effect.PlayTone(Tone.Reconnecting), Effect.StartTimer(TimerKind.Reconnect, RECONNECT_TIMEOUT_MS))
        }
        else -> emptyList()
    }

    private fun onLinkRestored(): List<Effect> {
        if (state != State.Reconnecting) return emptyList()
        state = beforeReconnect
        // Say where this phone stands: a hold may have begun or ended meanwhile, and a partner whose ride
        // ended meanwhile answers any message of this ride with a hang-up (Answered changes nothing for one still in it).
        val now = when {
            state == State.OnHold -> Msg.Hold(id())
            toldHold -> Msg.Unhold(id())
            else -> Msg.Answered(id())
        }
        toldHold = state == State.OnHold
        return listOf(Effect.CancelTimer(TimerKind.Reconnect), Effect.Send(now))
    }

    private fun cancelTimers(): List<Effect> = when (state) {
        State.Ringing, State.WaitingForPartner -> listOf(Effect.CancelTimer(TimerKind.Ring))
        State.Reconnecting -> listOf(Effect.CancelTimer(TimerKind.Reconnect))
        else -> emptyList()
    }

    private fun end(fx: List<Effect>): List<Effect> {
        state = State.Ended
        return fx
    }
}
