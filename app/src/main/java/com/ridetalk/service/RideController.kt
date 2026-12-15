package com.ridetalk.service

import com.ridetalk.audio.Tones
import com.ridetalk.link.Msg
import com.ridetalk.session.Effect
import com.ridetalk.session.Event
import com.ridetalk.session.RideSession
import com.ridetalk.session.State
import com.ridetalk.session.TimerKind
import com.ridetalk.session.Tone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** What the app screen shows about rides. */
data class RideUiState(
    val state: State = State.Idle,
    val linkUp: Boolean = false,
    val partnerName: String? = null,
)

/** The Android pieces a ride drives: the call system, the phone-to-phone link and the audio. */
interface RidePorts {
    fun showIncoming(partnerName: String)
    fun setActive()
    fun setHold()
    fun disconnect()
    fun send(m: Msg)
    fun startAudio()
    fun stopAudio()
    fun playTone(t: Tone)
}

/**
 * Runs rides: creates a [RideSession] for each one, feeds it events and carries out its effects.
 *
 * Every event goes through [scope], which must be single-threaded, so the session is never touched
 * from two threads. Timers are coroutines on the same scope. The two audio paths skip the queue
 * (docs/latency.md): [capturedFrame] and [remoteAudio] only read [liveRideId].
 */
class RideController(
    private val scope: CoroutineScope,
    private val ports: RidePorts,
    private val config: () -> Config?,
    private val newRideId: () -> Long = { Random.nextLong(1, Long.MAX_VALUE) },
    private val autoAnswerMs: Long = 10_000L,
    /** Step-by-step ride log, for the Test log screen. */
    private val log: (String) -> Unit = {},
) {
    /** Null when there is no partner. [autoAnswer]: answer by itself after [autoAnswerMs] if no button press. */
    data class Config(val partnerName: String, val myName: String, val autoAnswer: Boolean)

    private val _ui = MutableStateFlow(RideUiState(partnerName = config()?.partnerName))
    val ui: StateFlow<RideUiState> = _ui

    private var session: RideSession? = null
    private val timers = mutableMapOf<TimerKind, Job>()
    private var autoAnswerJob: Job? = null
    private var autoAnswer = false
    private val seq = AtomicInteger()
    /** Rides we already told to hang up, so stray audio doesn't trigger 50 messages a second. */
    private val toldToStop = ArrayDeque<Long>()

    /** The ride id while audio flows, read from the audio threads. */
    @Volatile var liveRideId: Long? = null
        private set

    // ---- inputs ----

    /** The rider tapped Start ride. Needs the link to the partner. */
    fun startRide() = post {
        if (session != null || !_ui.value.linkUp) return@post
        val s = newSession() ?: return@post
        run(s, Event.LocalStart(newRideId()))
    }

    /** Hang up from the app. */
    fun hangUp() = post { session?.let { run(it, Event.LocalHangUp) } }

    /** From the call system: answer, reject, hang up, hold and unhold. */
    fun callEvent(e: Event) = post { session?.let { run(it, e) } }

    /** A real phone call started ringing. */
    fun realCallRinging() = callEvent(Event.RealCallIncoming)

    /** No real call is up any more: Telecom doesn't take the ride off hold by itself. */
    fun realCallEnded() = callEvent(Event.LocalUnhold)

    fun linkUp() = post {
        _ui.update { it.copy(linkUp = true) }
        session?.let { run(it, Event.LinkRestored) }
    }

    fun linkDown() = post {
        _ui.update { it.copy(linkUp = false) }
        session?.let { run(it, Event.LinkLost) }
    }

    /** A control message from the partner. */
    fun remote(m: Msg) {
        if (m is Msg.Audio) return remoteAudio(m) {_, _ -> }
        post {
            val s = session
            if (s != null) return@post run(s, Event.Remote(m))
            when (m) {
                is Msg.Start -> newSession()?.let { run(it, Event.Remote(m)) }
                // A ride we're not in: tell the sender to stop, unless it already is.
                is Msg.HangUp, is Msg.Reject -> Unit
                else -> tellToStop(m.rideId)
            }
        }
    }

    /** Partner audio, on the link's thread: played at once while this ride is live. */
    fun remoteAudio(a: Msg.Audio, play: (seq: Int, pcm: ByteArray) -> Unit) {
        if (a.rideId == liveRideId) return play(a.seq, a.pcm)
        post { if (session == null) tellToStop(a.rideId) }
    }

    /** A 20 ms mic frame, on the capture thread: sent at once while live. */
    fun capturedFrame(pcm: ByteArray) {
        val id = liveRideId ?: return
        ports.send(Msg.Audio(id, seq.getAndIncrement(), pcm))
    }

    /** The partner changed (paired again or forgotten). */
    fun partnerChanged() = post { _ui.update { it.copy(partnerName = config()?.partnerName) } }

    // ---- inner workings ----

    private fun post(block: () -> Unit) {
        scope.launch { block() }
    }

    private fun newSession(): RideSession? {
        val c = config() ?: return null
        _ui.update { it.copy(partnerName = c.partnerName) }
        seq.set(0)
        autoAnswer = c.autoAnswer
        // The session's own auto-answer is instant; here the helmet rings first and answers after a pause.
        return RideSession(c.partnerName, c.myName, autoAnswer = false).also { session = it }
    }

    private fun tellToStop(rideId: Long) {
        if (rideId in toldToStop) return
        toldToStop.addLast(rideId)
        if (toldToStop.size > 8) toldToStop.removeFirst()
        ports.send(Msg.HangUp(rideId))
    }

    private fun run(s: RideSession, e: Event) {
        var toneMs = 0L
        val before = s.state
        val fx = s.handle(e)
        log("Ride: ${describe(e)} | $before -> ${s.state} | " + fx.joinToString { describe(it) })
        for (f in fx) when (f) {
            Effect.ShowIncoming -> {
                ports.showIncoming(_ui.value.partnerName ?: "Partner")
                if (autoAnswer) {
                    autoAnswerJob?.cancel()
                    autoAnswerJob = scope.launch {
                        delay(autoAnswerMs)
                        if (session === s && s.state == State.Ringing) run(s, Event.LocalAnswer)
                    }
                }
            }
            Effect.SetActive -> ports.setActive()
            Effect.SetHold -> ports.setHold()
            Effect.Disconnect -> if (toneMs > 0) {
                // Let the closing tone reach the helmet before the call (and its audio route) goes.
                val wait = toneMs
                scope.launch {
                    delay(wait)
                    if (session == null) ports.disconnect()
                }
            } else ports.disconnect()
            is Effect.Send -> ports.send(f.msg)
            Effect.StartAudio -> ports.startAudio()
            Effect.StopAudio -> ports.stopAudio()
            is Effect.PlayTone -> {
                ports.playTone(f.tone)
                toneMs = toneMillis(f.tone)
            }
            is Effect.StartTimer -> {
                timers.remove(f.kind)?.cancel()
                timers[f.kind] = scope.launch {
                    delay(f.millis)
                    timers.remove(f.kind)
                    if (session === s) run(s, if (f.kind == TimerKind.Ring) Event.RingTimeout else Event.ReconnectTimeout)
                }
            }
            is Effect.CancelTimer -> timers.remove(f.kind)?.cancel()
        }
        if (s.state == State.Ended) {
            timers.values.forEach { it.cancel() }
            timers.clear()
            autoAnswerJob?.cancel()
            autoAnswerJob = null
            session = null
        }
        val now = session
        liveRideId = if (now != null && now.state == State.Live) now.rideId else null
        _ui.update { it.copy(state = now?.state ?: State.Idle) }
    }

    private fun describe(e: Event): String = if (e is Event.Remote) "got ${e.msg}" else e.toString()

    private fun describe(f: Effect): String = when (f) {
        is Effect.Send -> "send ${f.msg}"
        else -> f.toString()
    }

    companion object {
        fun toneMillis(t: Tone): Long = Tones.pcm(t).size / 32L // 16 kHz × 2 bytes = 32 bytes per ms
    }
}
