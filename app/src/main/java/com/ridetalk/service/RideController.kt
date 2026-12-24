package com.ridetalk.service

import com.ridetalk.audio.AudioEngine
import com.ridetalk.audio.Tones
import com.ridetalk.link.Msg
import com.ridetalk.pairing.MAX_RIDERS
import com.ridetalk.pairing.Partner
import com.ridetalk.pairing.ProfilePic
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
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

enum class RiderLink { Searching, Linked, InRide, OnHold }

/** Another rider in this phone's group. [muted]: their mic is off for the whole ride. */
data class Rider(
    val id: String,
    val name: String,
    val pic: ProfilePic = ProfilePic(),
    val link: RiderLink = RiderLink.Searching,
    val muted: Boolean = false,
    /** They saved this rider as a partner during this call or an earlier one, so saving them back is enough to connect. */
    val savedYou: Boolean = false,
) {
    /** Whether another rider can mute or unmute them now. */
    val canMute: Boolean get() = link == RiderLink.InRide || link == RiderLink.OnHold
}

/** What the app screen shows about rides. */
data class RideUiState(
    val state: State = State.Idle,
    /** At least one rider is linked. */
    val linkUp: Boolean = false,
    /** The other riders' names, as one phrase. */
    val partnerName: String? = null,
    /** Everyone in the group but this phone. When not [hosting], the first one is the host. */
    val riders: List<Rider> = emptyList(),
    /** The others link to this phone (or will); only the host adds or removes riders. */
    val hosting: Boolean = true,
    /** This rider's mic is off: nobody hears them. */
    val micMuted: Boolean = false,
    /** Who muted this rider; null when they did it themselves. */
    val mutedBy: String? = null,
    /** Why the last ride didn't start or ended by itself, until the next one; null when there is nothing to explain. */
    val notice: String? = null,
) {
    /** The ride is on, but everyone else is on a phone call: silence, with a reason. */
    val othersOnCall: Boolean
        get() = state == State.Live && riders.any { it.link == RiderLink.OnHold } && riders.none { it.link == RiderLink.InRide }

    /** In a pair either rider can: a guest who adds someone links again as the host. */
    val canAddRider: Boolean get() = riders.size < MAX_RIDERS - 1 && (hosting || riders.size == 1)
}

/** "Sam", "Sam and Omar", "Sam, Omar and Lina"; null for nobody. */
fun groupName(names: List<String>): String? = when (names.size) {
    0 -> null
    1 -> names[0]
    else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
}

/** The Android pieces a ride drives: the call system, the links to the other phones and the audio. */
interface RidePorts {
    fun showIncoming(partnerName: String)
    fun setActive()
    fun setHold()
    fun disconnect()
    fun send(to: Collection<String>, m: Msg)
    /** How many 10 ms mic frames go into one voice message. */
    val framesPerMessage: Int get() = 1
    fun startAudio()
    fun stopAudio()
    fun playTone(t: Tone)
}

/**
 * Runs rides: creates a [RideSession] for each one, feeds it events and carries out its effects.
 *
 * The phones form a star. A guest is linked only to the host; the host passes every guest's voice on to the
 * other guests and tells them who is in the group ([Msg.Riders]). The session sees one partner: this class
 * tracks each rider and tells the session "lost", "on hold" or "hung up" only when that holds for all of them.
 *
 * Every event goes through [scope], which must be single-threaded, so the session is never touched
 * from two threads. Timers are coroutines on the same scope. The two audio paths skip the queue
 * (docs/latency.md): [capturedFrame] and [remoteAudio] only read [wire].
 */
class RideController(
    private val scope: CoroutineScope,
    private val ports: RidePorts,
    private val config: () -> Config?,
    private val myId: String,
    private val newRideId: () -> Long = { Random.nextLong(1, Long.MAX_VALUE) },
    /** Whether a rider is in this phone's partner list. */
    private val isSaved: (String) -> Boolean = { false },
    /** Step-by-step ride log, for the Test log screen. */
    private val log: (String) -> Unit = {},
) {
    /** Null when there is no partner. [riders]: who this phone links with; for a guest, just the host. */
    data class Config(val myName: String, val riders: List<Partner>)

    private var session: RideSession? = null
    private val timers = mutableMapOf<TimerKind, Job>()
    /** Counts 10 ms frames. Starts from the clock, so a rider who comes back mid-ride isn't taken for late audio. */
    private val seq = AtomicInteger((System.currentTimeMillis() / AudioEngine.FRAME_MS and 0x3FFFFFFF).toInt())
    /** Rides we already told a rider to hang up, so stray audio doesn't trigger 50 messages a second. */
    private val toldToStop = ArrayDeque<Pair<String, Long>>()
    /** Rides this rider hung up: a host's invitation back into one of them is declined. */
    private val left = ArrayDeque<Long>()

    /** A real phone call is ringing or up. */
    private var realCall = false

    private val linked = linkedSetOf<String>()
    private var hosting = true
    /** What the host last said about the group; empty on the host itself. */
    private var roster = emptyList<Rider>()
    private var sentRoster = emptyList<Rider>()
    /** Riders who told us they saved this phone as a partner. */
    private val savedBy = mutableSetOf<String>()

    // About the current ride:
    /** Riders this ride includes who haven't hung up. */
    private val asked = mutableSetOf<String>()
    /** Those who answered. */
    private val joined = mutableSetOf<String>()
    private val held = mutableSetOf<String>()
    /** Whose mic is off, this phone's rider included, and who did that. The host's word goes. */
    private val mutes = mutableMapOf<String, String>()
    /** The session was told the others are on hold. */
    private var allHeld = false
    private var notice: String? = null

    private val _ui = MutableStateFlow(uiState())
    val ui: StateFlow<RideUiState> = _ui

    /** What the audio threads need to know about the ride. */
    private class Wire(
        val rideId: Long,
        val live: Boolean,
        val hosting: Boolean,
        /** Phones to send voice to. */
        val peers: Set<String>,
        val muted: Set<Int>,
        val micMuted: Boolean,
    )

    @Volatile private var wire: Wire? = null

    /** The ride id while audio flows. */
    val liveRideId: Long? get() = wire?.takeIf { it.live }?.rideId

    // ---- inputs ----

    /** The rider tapped Start ride. Needs a link to someone. */
    fun startRide() = post {
        if (session != null || linked.isEmpty()) return@post
        if (realCall) {
            log("Ride not started: a phone call is using the helmet")
            notice = "You're on a phone call. Start the ride when it ends."
            return@post publish()
        }
        left.clear()
        val s = newSession() ?: return@post
        asked += linked
        run(s, Event.LocalStart(newRideId()))
    }

    /** Hang up from the app: a guest leaves the ride, the host ends it for everyone. */
    fun hangUp() = post {
        session?.let { s ->
            s.rideId?.let { left.addLast(it); if (left.size > 8) left.removeFirst() }
            run(s, Event.LocalHangUp)
        }
    }

    /** A real phone call started ringing. */
    fun realCallRinging() = realCall(true, Event.RealCallIncoming)

    /** A real phone call was answered: the ride goes on hold. */
    fun realCallAnswered() = realCall(true, Event.LocalHold)

    /** No real call is up any more: the ride comes off hold. */
    fun realCallEnded() = realCall(false, Event.LocalUnhold)

    private fun realCall(up: Boolean, e: Event) = post {
        realCall = up
        session?.let { run(it, e) }
    }

    /** Mute or unmute rider [id] for everyone, for this ride. Any rider can undo any mute (the user's choice). */
    fun setMuted(id: String, on: Boolean) = post { mute(id, on) }

    /** Mute or unmute everyone else at once. */
    fun setAllMuted(on: Boolean) = post { riders().forEach { mute(it.id, on) } }

    /** Mute or unmute this rider's own mic, for this ride. */
    fun setMicMuted(on: Boolean) = post { mute(myId, on) }

    private fun mute(id: String, on: Boolean) {
        val ride = session?.rideId ?: return
        if (id != myId && riders().none { it.id == id && it.canMute }) return
        applyMute(id, myId, on)
        if (hosting) tellMute(id, joined) else ports.send(linked.toSet(), Msg.Mute(ride, id, myId, on))
        publish()
    }

    private fun applyMute(who: String, by: String, on: Boolean) {
        if (on) mutes.putIfAbsent(who, by) else mutes -= who
    }

    /** As the host: how it is with [who]'s mic. */
    private fun tellMute(who: String, to: Collection<String>) {
        val ride = session?.rideId ?: return
        ports.send(to.filter { it in linked }, Msg.Mute(ride, who, mutes[who] ?: who, who in mutes))
    }

    private fun remoteMute(from: String, m: Msg.Mute) {
        val was = mutes[myId]
        if (hosting) {
            // Only in the sender's own name, or about the sender: back on the ride, they say who had muted them.
            if ((m.by != from && m.who != from) || (m.who != myId && m.who !in joined)) return
            applyMute(m.who, m.by, m.on)
            // Also to the sender: two riders may have tapped at once, and everyone must end up with the same.
            tellMute(m.who, joined)
        } else if (m.on) mutes[m.who] = m.by else mutes -= m.who
        if (mutes[myId] != was) log(if (was == null) "Mic muted by another rider" else "Mic unmuted by another rider")
        publish()
    }

    /** The host brought this phone into its ride, maybe back into it: it tells us about the others, we tell it about us. */
    private fun shareOwnMute() {
        val ride = session?.rideId ?: return
        mutes.keys.retainAll(setOf(myId))
        mutes[myId]?.let { ports.send(linked.toSet(), Msg.Mute(ride, myId, it, true)) }
        publish()
    }

    /** This rider saved [id], another guest, as a partner: tells them, so they can do the same. */
    fun partnerSaved(id: String) = post {
        if (!hosting) ports.send(linked.toSet(), Msg.Save(myId, id))
        publish()
    }

    /** Linked to [id]; [asHost]: they connected to us. */
    fun linkUp(id: String, asHost: Boolean) = post {
        hosting = asHost
        linked += id
        // They'll say so again if they're (still) on a phone call.
        held -= id
        sentRoster = emptyList()
        toldToStop.removeAll { it.first == id } // the last link may have dropped before our hang-up got through
        if (session == null) {
            notice = null
            return@post publish()
        }
        // Also when they were in it already: their app may have restarted. Before anything else about this ride,
        // which a phone that isn't in it would answer with a hang-up.
        if (asHost) invite(setOf(id))
        sync()
        val ride = session?.rideId ?: return@post
        if (session?.state == State.OnHold) ports.send(setOf(id), Msg.Hold(ride))
    }

    fun linkDown(id: String) = post {
        linked -= id
        if (!hosting) roster = emptyList()
        if (linked.isEmpty()) hosting = true
        sync()
    }

    /** [id] left the group. */
    fun riderGone(id: String) = post {
        linked -= id
        drop(id)
        sync()
    }

    /** A control message from rider [from]. */
    fun remote(from: String, m: Msg) = post {
        if (m is Msg.Riders) {
            if (!hosting) roster = m.riders.filter { it.id != myId && it.id != from }
            return@post sync()
        }
        if (m is Msg.Save) return@post saved(from, m)
        var s = session
        if (s != null && m is Msg.Start && m.rideId != s.rideId) {
            if (hosting) return@post invite(setOf(from)) // our ride is on: they join it instead of theirs
            if (s.state != State.WaitingForPartner) {
                // The host began a new ride while we still held on to the old one.
                run(s, Event.Remote(Msg.HangUp(s.rideId ?: 0)))
                s = null
            }
        }
        if (s == null) return@post when (m) {
            is Msg.Start -> when {
                m.rideId in left -> tellToStop(from, m.rideId)
                // Real calls win: joining now would take the helmet away from one.
                realCall -> ports.send(setOf(from), Msg.Reject(m.rideId))
                else -> join(from, m)
            }
            // A ride we're not in: tell the sender to stop, unless it already is.
            is Msg.HangUp, is Msg.Reject, is Msg.Bye -> Unit
            else -> tellToStop(from, m.rideId)
        }
        if (m.rideId != s.rideId && m !is Msg.Start) {
            if (m !is Msg.HangUp && m !is Msg.Reject && m !is Msg.Bye) tellToStop(from, m.rideId)
            return@post
        }
        when (m) {
            is Msg.Answered -> {
                asked += from
                joined += from
                run(s, Event.Remote(m))
                sync()
            }
            is Msg.HangUp, is Msg.Reject -> {
                drop(from)
                sync(endWith = m)
            }
            is Msg.Hold -> { held += from; sync() }
            is Msg.Unhold -> { held -= from; sync() }
            is Msg.Mute -> remoteMute(from, m)
            is Msg.Start -> {
                run(s, Event.Remote(m))
                if (!hosting) shareOwnMute()
            }
            else -> run(s, Event.Remote(m))
        }
    }

    private fun saved(from: String, m: Msg.Save) {
        if (hosting) {
            // Pass it on, but only in the sender's own name.
            if (m.from == from && m.to in linked) ports.send(setOf(m.to), m)
            return
        }
        if (m.to != myId || !savedBy.add(m.from)) return
        // Saved them before this: say so, or their phone would keep waiting for it. Once only, or it never ends.
        if (isSaved(m.from)) ports.send(linked.toSet(), Msg.Save(myId, m.from))
        publish()
    }

    /** A rider's voice, on the link's thread: passed on by the host, and played at once while this ride is live. */
    fun remoteAudio(from: String, a: Msg.Audio, play: (Msg.Audio) -> Unit) {
        val w = wire
        if (w == null || a.rideId != w.rideId) return post { if (session == null) tellToStop(from, a.rideId) }.let {}
        if (w.hosting) {
            if (from !in w.peers) return // left or removed; their phone just doesn't know yet
            val others = w.peers - from
            // Also while this phone is on hold: the others keep talking.
            if (others.isNotEmpty()) ports.send(others, a)
        }
        if (w.live && a.speaker !in w.muted) play(a)
    }

    // Only the capture thread touches these.
    private val waiting = ArrayList<ByteArray>()
    private var waitingSeq = 0

    /** A 10 ms mic frame, on the capture thread: sent while live, alone or a few together ([RidePorts.framesPerMessage]). */
    fun capturedFrame(pcm: ByteArray) {
        val w = wire?.takeIf { it.live && it.peers.isNotEmpty() } ?: return waiting.clear()
        if (w.micMuted) {
            waiting.clear() // else half a message from before the mute would go out after it
            return
        }
        val n = seq.getAndIncrement()
        if (waiting.isEmpty()) waitingSeq = n
        waiting += pcm
        if (waiting.size < ports.framesPerMessage) return
        val voice = waiting.reduce(ByteArray::plus)
        waiting.clear()
        ports.send(w.peers, Msg.Audio(w.rideId, waitingSeq, me, voice))
    }

    private val me = Msg.speakerOf(myId)

    /** The group changed: someone added, removed, renamed or given a new picture. */
    fun partnerChanged() = post { publish() }

    // ---- inner workings ----

    private fun post(block: () -> Unit): Job = scope.launch { block() }

    private fun newSession(): RideSession? {
        val c = config() ?: return null
        // No ringing: both phones join the moment a ride starts (the user's choice), so every ride answers itself.
        return RideSession(groupName(c.riders.map { it.name }) ?: "Partner", c.myName, autoAnswer = true).also { session = it }
    }

    /** [from] started a ride: join it, and as the host bring in the rest of the group. */
    private fun join(from: String, m: Msg.Start) {
        val s = newSession() ?: return
        asked += from
        run(s, Event.Remote(m))
        if (hosting && session != null) (linked - from).takeIf { it.isNotEmpty() }?.let(::invite)
    }

    private fun invite(ids: Set<String>) {
        val ride = session?.rideId ?: return
        asked += ids
        ports.send(ids, Msg.Start(ride, config()?.myName.orEmpty()))
        ports.send(ids, Msg.Answered(ride))
        for (id in ids) {
            // They may have changed it while the link was down. If they're still muted, they say so.
            if (mutes.remove(id) != null) tellMute(id, joined - id)
        }
        for (who in mutes.keys) tellMute(who, ids)
        publish()
    }

    private fun drop(id: String) {
        asked -= id
        joined -= id
        held -= id
        if (mutes.remove(id) != null && hosting) tellMute(id, joined)
    }

    /** Tells the session what the riders amount to, after any of them changed. */
    private fun sync(endWith: Msg? = null) {
        val s = session ?: return publish()
        val waiting = s.state == State.WaitingForPartner
        if (asked.isEmpty()) return run(s, Event.Remote(if (endWith != null && waiting) endWith else Msg.HangUp(s.rideId ?: 0)))
        if (asked.none { it in linked }) return if (s.state == State.Reconnecting) publish() else run(s, Event.LinkLost)
        if (s.state == State.Reconnecting) run(s, Event.LinkRestored)
        val links = riders().map { it.link }
        val nowHeld = RiderLink.OnHold in links && RiderLink.InRide !in links
        if (nowHeld != allHeld) {
            allHeld = nowHeld
            run(s, Event.Remote(if (nowHeld) Msg.Hold(s.rideId ?: 0) else Msg.Unhold(s.rideId ?: 0)))
        }
        publish()
    }

    private fun tellToStop(to: String, rideId: Long) {
        if (to to rideId in toldToStop) return
        toldToStop.addLast(to to rideId)
        if (toldToStop.size > 8) toldToStop.removeFirst()
        ports.send(setOf(to), Msg.HangUp(rideId))
    }

    private fun riders(): List<Rider> {
        val mine = config()?.riders.orEmpty().map { p ->
            val link = when {
                p.deviceId !in linked -> RiderLink.Searching
                session == null || p.deviceId !in joined -> RiderLink.Linked
                p.deviceId in held -> RiderLink.OnHold
                else -> RiderLink.InRide
            }
            Rider(p.deviceId, p.name, p.pic, link).withMute()
        }
        return mine + roster.filter { r -> mine.none { it.id == r.id } }.map { it.copy(savedYou = it.id in savedBy).withMute() }
    }

    private fun Rider.withMute() = copy(muted = id in mutes)

    private fun uiState(): RideUiState {
        val r = riders()
        return RideUiState(
            session?.state ?: State.Idle, linked.isNotEmpty(), groupName(r.map { it.name }), r, hosting, myId in mutes,
            mutedBy = mutes[myId]?.let { by -> r.firstOrNull { it.id == by }?.name }, notice = notice,
        )
    }

    /** Brings the screen, the audio threads and (on the host) the guests' lists up to date. */
    private fun publish() {
        val u = uiState()
        val s = session
        val ride = s?.rideId
        val talking = u.riders.filter { it.link == RiderLink.InRide }
        wire = if (ride == null) null else Wire(
            ride,
            live = s.state == State.Live,
            hosting = hosting,
            // A guest's voice reaches everyone through the host, even while the host is on a phone call.
            peers = if (hosting) talking.map { it.id }.toSet() else if (talking.isEmpty()) emptySet() else linked.toSet(),
            muted = mutes.keys.map(Msg::speakerOf).toSet(),
            micMuted = myId in mutes,
        )
        _ui.value = u
        if (hosting && linked.isNotEmpty()) {
            val now = u.riders.map { it.copy(muted = false) }
            // A pair has nothing to tell, unless the group just shrank to one.
            if (now != sentRoster && (now.size > 1 || sentRoster.size > 1)) ports.send(linked.toSet(), Msg.Riders(now))
            sentRoster = now
        }
    }

    private fun run(s: RideSession, e: Event) {
        var toneMs = 0L
        val before = s.state
        val fx = s.handle(e)
        log("Ride: ${describe(e)} | $before -> ${s.state} | " + fx.joinToString { describe(it) })
        for (f in fx) when (f) {
            Effect.ShowIncoming -> ports.showIncoming(_ui.value.partnerName ?: "Partner")
            Effect.SetActive -> ports.setActive()
            Effect.SetHold -> ports.setHold()
            Effect.Disconnect -> if (toneMs > 0) {
                // Let the closing tone reach the helmet before the call (and its audio route) goes.
                val wait = toneMs + TONE_TAIL_MS
                scope.launch {
                    delay(wait)
                    if (session == null) ports.disconnect()
                }
            } else ports.disconnect()
            is Effect.Send -> ports.send(asked.filter { it in linked }, f.msg)
            Effect.StartAudio -> ports.startAudio()
            Effect.StopAudio -> ports.stopAudio()
            // A real phone call has the helmet: no beeps into it.
            is Effect.PlayTone -> if (!realCall) {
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
        notice = if (s.state == State.Ended) whyEnded(before, e) else null
        if (s.state == State.Ended) {
            timers.values.forEach { it.cancel() }
            timers.clear()
            session = null
            asked.clear()
            joined.clear()
            held.clear()
            mutes.clear()
            allHeld = false
        }
        publish()
    }

    /** For the screen, when a ride ends and nobody on this phone tapped Hang up. */
    private fun whyEnded(before: State, e: Event): String? {
        val who = _ui.value.partnerName ?: "Your partner"
        val connecting = before == State.Ringing || before == State.WaitingForPartner || before == State.Idle
        return when {
            e == Event.ReconnectTimeout -> "The ride ended: the phones couldn't find each other for 2 minutes."
            !connecting -> null
            e is Event.Remote && e.msg is Msg.Reject -> "$who can't join now, maybe because of a phone call."
            e == Event.RingTimeout -> "$who didn't join. Try again."
            e == Event.LinkLost -> "The phones lost each other before the ride started."
            e == Event.RealCallIncoming || e == Event.LocalHold -> "A phone call came in, so the ride didn't start."
            else -> null
        }
    }

    private fun describe(e: Event): String = if (e is Event.Remote) "got ${e.msg}" else e.toString()

    private fun describe(f: Effect): String = when (f) {
        is Effect.Send -> "send ${f.msg}"
        else -> f.toString()
    }

    companion object {
        /** Opening the tone's track and the way to the helmet take time too. */
        const val TONE_TAIL_MS = 300L

        fun toneMillis(t: Tone): Long = Tones.pcm(t).size / 32L // 16 kHz × 2 bytes = 32 bytes per ms
    }
}
