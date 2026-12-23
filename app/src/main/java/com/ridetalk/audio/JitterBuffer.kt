package com.ridetalk.audio

import java.util.TreeMap

/**
 * Smooths out uneven arrival of voice frames ([frameMs] each, 10 ms in the intercom), while keeping the delay it adds as small
 * as the link allows.
 *
 * - Holds back a cushion of [target] frames before playing, plays silence for missing frames,
 *   drops frames that arrive too late, and throws away the oldest frames when more than
 *   [maxFrames] pile up so delay never builds up.
 * - **Adaptive** (when [minTarget] < [maxTarget]): every underrun (the cushion ran dry) grows the
 *   cushion by one frame, up to [maxTarget]. After [calmWindows] windows of [windowPops] pops with
 *   no underrun, it shrinks by one frame, down to [minTarget]. So a clean link settles at
 *   20–40 ms of buffering, and a choppy one buys only as much cushion as it needs.
 * - **Catch-up:** if the queue never fell below the cushion during a whole window, the extra
 *   frames are just sitting there adding delay (for example the sender's clock runs a little
 *   fast, or the link delivered a burst after a stall). One oldest frame is dropped at the end of
 *   the window, and the rest of the extra delay is won back by skipping **quiet** frames (pauses
 *   between words, peak below [quietPeak]) as they come up, so it drains within a pause instead of
 *   one frame every few seconds, and no speech is cut.
 *
 * With the defaults (`minTarget = maxTarget = targetFrames`) it behaves as a fixed buffer.
 * Thread-safe: push from the network thread, pop from the playback thread.
 */
class JitterBuffer(
    targetFrames: Int = 3,
    private val maxFrames: Int = 8,
    private val frameBytes: Int = 640,
    private val minTarget: Int = targetFrames,
    private val maxTarget: Int = targetFrames,
    private val windowPops: Int = 100,
    private val calmWindows: Int = 3,
    private val frameMs: Int = 20,
    private val quietPeak: Int = 300,
) {
    init {
        require(minTarget in 1..targetFrames && targetFrames <= maxTarget && maxTarget <= maxFrames) {
            "need 1 <= minTarget <= targetFrames <= maxTarget <= maxFrames"
        }
    }

    private val frames = TreeMap<Int, ByteArray>()
    private var playing = false
    /** The seq of the last frame handed out (played or skipped as silence). */
    private var lastSeq: Int? = null

    /** The cushion currently aimed for, in frames. Changes when adaptive. */
    @get:Synchronized
    var target: Int = targetFrames
        private set

    /** Underruns seen so far (the cushion ran dry mid-speech). */
    @get:Synchronized
    var underruns: Int = 0
        private set

    /** Frames dropped to win back delay (overflow trims and catch-ups). */
    @get:Synchronized
    var dropped: Int = 0
        private set

    private var popsInWindow = 0
    private var lowWater = Int.MAX_VALUE
    private var calm = 0
    /** Extra frames found sitting in the buffer, still to be skipped during a pause. */
    private var excess = 0
    /** Pops since the buffer last ran dry, up to [PAUSE_MS]; counts nothing before the first voice. */
    private var silentPops = PAUSE_MS
    /** Running dry the last time made the cushion bigger. */
    private var grew = false

    val size: Int @Synchronized get() = frames.size

    /** Delay this buffer adds right now, in ms. */
    val delayMs: Int @Synchronized get() = frames.size * frameMs

    @Synchronized
    fun push(seq: Int, pcm: ByteArray) {
        val last = lastSeq
        // Far too old to be late: the other phone started counting again (its app restarted, its clock was set back).
        if (last != null && last - seq > RESTART_FRAMES) restart()
        else if (last != null && seq <= last) return
        frames[seq] = pcm
        if (frames.size > maxFrames) {
            while (frames.size > target) {
                frames.pollFirstEntry()
                dropped++
            }
        }
    }

    @Synchronized
    fun pop(): ByteArray {
        if (!playing) {
            if (frames.size < target) {
                if (silentPops * frameMs < PAUSE_MS && ++silentPops * frameMs >= PAUSE_MS) paused()
                return silence()
            }
            playing = true
            resetWindow()
            val first = take(frames.firstKey())
            track()
            return first
        }
        if (frames.isEmpty()) {
            playing = false // ran dry: build the cushion up again
            underrun()
            return silence()
        }
        val out = next()
        track()
        return out
    }

    private fun next(): ByteArray {
        skipQuiet()
        val expected = (lastSeq ?: (frames.firstKey() - 1)) + 1
        if (frames.containsKey(expected)) return take(expected)
        // Frames were trimmed ahead of us: jump forward rather than play a run of silence.
        if (frames.firstKey() > expected && frames.size >= target) return take(frames.firstKey())
        lastSeq = expected
        return silence()
    }

    /** Winning back extra delay: drop the next frame if it is a pause and the cushion stays full. */
    private fun skipQuiet() {
        while (excess > 0 && frames.size > target) {
            val first = frames.firstEntry()
            val expected = (lastSeq ?: (first.key - 1)) + 1
            if (first.key != expected || !isQuiet(first.value)) return
            frames.pollFirstEntry()
            lastSeq = first.key
            dropped++
            excess--
        }
        if (frames.size <= target) excess = 0
    }

    private fun isQuiet(pcm: ByteArray): Boolean {
        var i = 0
        while (i + 1 < pcm.size) {
            val v = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            if (v > quietPeak || v < -quietPeak) return false
            i += 2
        }
        return true
    }

    /** Called after each pop while playing: watch the low-water mark and adapt once per window. */
    private fun track() {
        if (frames.size < lowWater) lowWater = frames.size
        if (++popsInWindow < windowPops) return
        if (lowWater >= target && frames.isNotEmpty()) {
            // Never dipped into the cushion: drop one stale frame to cut the delay now, and skip
            // the rest of the extra frames during the next pauses.
            lastSeq = frames.pollFirstEntry().key
            dropped++
            excess = lowWater - target
        }
        if (++calm >= calmWindows && target > minTarget) {
            target--
            calm = 0
        }
        popsInWindow = 0
        lowWater = Int.MAX_VALUE
    }

    private fun restart() {
        frames.clear()
        lastSeq = null
        playing = false
        excess = 0
    }

    /**
     * Nothing for this long is the rider's mic going off (or the link dropping), not a choppy link: that takes no
     * bigger cushion, and what was left in the buffer must not be the first thing heard when they're back.
     */
    private fun paused() {
        if (frames.isNotEmpty()) {
            lastSeq = frames.lastKey()
            frames.clear()
        }
        if (grew) target--
        grew = false
        underruns--
    }

    private fun underrun() {
        underruns++
        excess = 0
        silentPops = 0
        grew = target < maxTarget
        if (grew) target++
        calm = 0
        resetWindow()
    }

    private fun resetWindow() {
        popsInWindow = 0
        lowWater = Int.MAX_VALUE
    }

    private fun take(seq: Int): ByteArray {
        lastSeq = seq
        return frames.remove(seq)!!
    }

    private fun silence() = ByteArray(frameBytes)

    companion object {
        const val FRAME_MS = 20
        private const val PAUSE_MS = 500
        private const val RESTART_FRAMES = 1_000
    }
}
