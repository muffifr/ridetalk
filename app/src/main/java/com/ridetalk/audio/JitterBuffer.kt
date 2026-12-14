package com.ridetalk.audio

import java.util.TreeMap

/**
 * Smooths out uneven arrival of 20 ms voice frames.
 * Holds back [targetFrames] before playing, plays silence for missing frames,
 * drops frames that arrive too late, and throws away the oldest frames when
 * more than [maxFrames] pile up so delay never builds up.
 * Thread-safe: push from the network thread, pop from the playback thread.
 */
class JitterBuffer(
    private val targetFrames: Int = 3,
    private val maxFrames: Int = 8,
    private val frameBytes: Int = 640,
) {
    private val frames = TreeMap<Int, ByteArray>()
    private var playing = false
    /** The seq of the last frame handed out (played or skipped as silence). */
    private var lastSeq: Int? = null

    val size: Int @Synchronized get() = frames.size

    @Synchronized
    fun push(seq: Int, pcm: ByteArray) {
        val last = lastSeq
        if (last != null && seq <= last) return
        frames[seq] = pcm
        if (frames.size > maxFrames) {
            while (frames.size > targetFrames) frames.pollFirstEntry()
        }
    }

    @Synchronized
    fun pop(): ByteArray {
        if (!playing) {
            if (frames.size < targetFrames) return silence()
            playing = true
            return take(frames.firstKey())
        }
        if (frames.isEmpty()) {
            playing = false // ran dry: build the cushion up again
            return silence()
        }
        val expected = (lastSeq ?: (frames.firstKey() - 1)) + 1
        if (frames.containsKey(expected)) return take(expected)
        // Frames were trimmed ahead of us: jump forward rather than play a run of silence.
        if (frames.firstKey() > expected && frames.size >= targetFrames) return take(frames.firstKey())
        lastSeq = expected
        return silence()
    }

    private fun take(seq: Int): ByteArray {
        lastSeq = seq
        return frames.remove(seq)!!
    }

    private fun silence() = ByteArray(frameBytes)
}
