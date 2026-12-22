package com.ridetalk.link

/**
 * Keeps voice from piling up when a link is slower than the voice sent over it.
 *
 * Nearby puts every message in a queue without a limit and sends them strictly in order, so on a slow link
 * the queue, and with it the delay, grows for as long as the ride lasts. The phone that receives voice
 * therefore confirms what it got ([Msg.Heard]), and the sender leaves out new voice while the oldest
 * unconfirmed message is more than [MAX_LAG_MS] old, or while more messages are under way than the link
 * delivers in good time ([Link.window]): a gap now instead of everything late from then on.
 *
 * Links are named by endpoint. Thread-safe: voice is sent from the mic and the network thread.
 */
class VoicePacer(private val now: () -> Long) {

    private class Sent(val seq: Int, val speaker: Int, val at: Long)

    private class Link {
        val waiting = ArrayDeque<Sent>()
        /** A phone on an older version never confirms, and must still get voice. */
        var confirms = false
        var lastSentAt = 0L
        /** Messages that may be under way at once. Shrinks when confirmations come late, grows back when they don't. */
        var window = START_WINDOW
        var shrunkAt = Long.MIN_VALUE
        /** The newest voice received and not confirmed yet. */
        var toConfirm: Msg.Audio? = null
    }

    private val links = HashMap<String, Link>()

    /** Voice messages left out because a link was behind. */
    @get:Synchronized
    var skipped = 0
        private set

    private var lastSkipAt = Long.MIN_VALUE

    /** A link was behind in the last [SLOW_FOR_MS]. */
    @get:Synchronized
    val slow: Boolean get() = skipped > 0 && now() - lastSkipAt < SLOW_FOR_MS

    /** [ep] confirms voice, so it also understands packed voice: both came in the same version. */
    @Synchronized
    fun confirms(ep: String): Boolean = links[ep]?.confirms == true

    /** Whether [a] should go out to [ep] now. When true, it counts as sent. */
    @Synchronized
    fun maySend(ep: String, a: Msg.Audio): Boolean {
        val l = links.getOrPut(ep) { Link() }
        val t = now()
        val oldest = l.waiting.firstOrNull()
        val behind = l.confirms && oldest != null && (t - oldest.at > MAX_LAG_MS || l.waiting.size >= l.window)
        // One message a second still goes out, so a confirmation that got lost can't silence the ride.
        if (behind && t - l.lastSentAt < PROBE_MS) {
            skipped++
            lastSkipAt = t
            return false
        }
        l.waiting.addLast(Sent(a.seq, a.speaker, t))
        if (l.waiting.size > MAX_WAITING) l.waiting.removeFirst()
        l.lastSentAt = t
        return true
    }

    /** [ep] confirmed this voice, and so everything sent before it. */
    @Synchronized
    fun heard(ep: String, h: Msg.Heard) {
        val l = links[ep] ?: return
        l.confirms = true
        val i = l.waiting.indexOfFirst { it.seq == h.seq && it.speaker == h.speaker }
        if (i < 0) return
        val sentAt = l.waiting[i].at
        repeat(i + 1) { l.waiting.removeFirst() }
        val lag = now() - sentAt
        if (lag <= GOOD_LAG_MS) {
            l.window = minOf(l.window + 2, MAX_WINDOW)
        } else if (lag > SLOW_LAG_MS && sentAt >= l.shrunkAt) {
            // Once per round: what was sent before the last cut says nothing about the smaller window.
            l.window = (l.window * GOOD_LAG_MS / lag).toInt().coerceAtLeast(MIN_WINDOW)
            l.shrunkAt = now()
        }
    }

    /** Voice came in from [ep]. True when the caller should send [confirmation] after [CONFIRM_MS]. */
    @Synchronized
    fun received(ep: String, a: Msg.Audio): Boolean {
        val l = links.getOrPut(ep) { Link() }
        val first = l.toConfirm == null
        l.toConfirm = a
        return first
    }

    /** Confirms the newest voice from [ep]; null when the link is gone. */
    @Synchronized
    fun confirmation(ep: String): Msg.Heard? {
        val l = links[ep] ?: return null
        val a = l.toConfirm ?: return null
        l.toConfirm = null
        return Msg.Heard(a.rideId, a.seq, a.speaker)
    }

    @Synchronized
    fun forget(ep: String) {
        links.remove(ep)
    }

    companion object {
        /**
         * Longest wait for a confirmation (there and back, plus [CONFIRM_MS]) before voice is left out.
         * Well above a normal round trip, even over Bluetooth, so a healthy link never loses any.
         */
        const val MAX_LAG_MS = 400L
        const val CONFIRM_MS = 50L
        private const val GOOD_LAG_MS = 200L
        private const val SLOW_LAG_MS = 300L
        /** Room for a 200 ms round trip of 10 ms messages. */
        private const val START_WINDOW = 20
        private const val MIN_WINDOW = 2
        /** Three voices in 20 ms messages for [MAX_LAG_MS], and some. */
        private const val MAX_WINDOW = 80
        /** Long enough that a slow link doesn't switch back and forth all the time. */
        private const val SLOW_FOR_MS = 30_000L
        private const val PROBE_MS = 1_000L
        /** Only reached with a phone that never confirms. */
        private const val MAX_WAITING = 1_000
    }
}
