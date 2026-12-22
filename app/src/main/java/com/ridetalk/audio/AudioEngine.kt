package com.ridetalk.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import com.ridetalk.session.Tone
import java.util.concurrent.ConcurrentHashMap

/**
 * Captures the rider's voice and plays the other riders', tuned for the lowest delay the phone allows.
 * See docs/latency.md for where the delay comes from and the budget.
 *
 * What keeps the delay down:
 * - **10 ms frames.** Each frame waits for the whole frame to be recorded before it is sent, and
 *   the buffers further down count in frames, so halving the frame from 20 ms cuts about 30 ms.
 * - **Small device buffers.** The speaker queue is trimmed to [PLAYBACK_START_FRAMES] frames
 *   (setBufferSizeInFrames) and grows one frame only when the phone itself underruns.
 *   A default AudioTrack queue alone is often 80–200 ms.
 * - **Low-latency path** (PERFORMANCE_MODE_LOW_LATENCY) and URGENT_AUDIO thread priority, so the
 *   threads are not starved and the buffers can stay small.
 * - **Playback paced by the speaker clock.** The playback thread blocks on AudioTrack.write
 *   instead of sleeping 20 ms, so it never drifts and stacks up delay.
 * - **Adaptive jitter buffer** starting at 3 frames (30 ms), shrinking to 2 on a clean link and
 *   growing only when frames actually arrive late. Extra delay left by a burst is skipped during
 *   the next pause in speech (see [JitterBuffer]).
 * - **No codec delay:** raw PCM here; the link packs it as [Adpcm], which needs no look-ahead.
 *
 * Mic frames are [FRAME_BYTES] bytes (10 ms of 16 kHz mono PCM16) and go to [onFrame] on the capture
 * thread. Each rider has their own jitter buffer and volume balancing; the voices are added together last.
 */
class AudioEngine(private val onFrame: (ByteArray) -> Unit) {

    /** One rider's incoming voice. */
    private class Voice {
        val jitter = JitterBuffer(
            targetFrames = 3, minTarget = 2,
            // Room for the bursts of a busy radio: throwing them away would cut words. Pauses win the delay back.
            maxTarget = 30, maxFrames = 60, frameBytes = FRAME_BYTES,
            // Adapt every 0.5 s; shrink the cushion after 5 s without a late frame.
            windowPops = 50, calmWindows = 10, frameMs = FRAME_MS,
        )
        val gain = AutoGain(frameMs = FRAME_MS.toDouble())
    }

    private val voices = ConcurrentHashMap<Int, Voice>()

    @Volatile private var running = false
    private var captureThread: Thread? = null
    private var playThread: Thread? = null
    @Volatile private var track: AudioTrack? = null

    private val toneLock = Any()
    private var tone: ByteArray? = null
    private var tonePos = 0

    /** Speaker queue in frames, for [estimatedDelayMs]. */
    @Volatile private var playbackFrames = PLAYBACK_START_FRAMES

    /**
     * Rough one-way delay added on this phone's receiving side (longest jitter buffer + speaker queue), ms.
     * Does not include the network, the sender's mic buffer or the Bluetooth headset.
     */
    val estimatedDelayMs: Int get() = (voices.values.maxOfOrNull { it.jitter.delayMs } ?: 0) + playbackFrames * FRAME_MS

    /** Frames thrown away to win back delay. */
    val dropped: Int get() = voices.values.sumOf { it.jitter.dropped }

    /** Times the phone's own speaker queue ran dry (each one grew it by a frame). */
    @Volatile var speakerUnderruns = 0
        private set

    /** Late-frame underruns so far; a growing number means a choppy link. */
    val underruns: Int get() = voices.values.sumOf { it.jitter.underruns }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        captureThread = Thread({ keepOpen(::captureLoop) }, "ridetalk-capture").also { it.start() }
        playThread = Thread({ keepOpen(::playLoop) }, "ridetalk-play").also { it.start() }
    }

    @Synchronized
    fun stop() {
        running = false
        // Release the track so a blocked write returns at once.
        runCatching { track?.pause(); track?.flush() }
        captureThread?.join(500)
        playThread?.join(500)
        captureThread = null
        playThread = null
    }

    /** Voice from [speaker]: one or more 10 ms frames, the first numbered [seq]. Call from the network thread. */
    fun playIncoming(speaker: Int, seq: Int, pcm: ByteArray) {
        val jitter = voices.getOrPut(speaker) { Voice() }.jitter
        if (pcm.size == FRAME_BYTES) return jitter.push(seq, pcm)
        for (i in 0 until pcm.size / FRAME_BYTES) {
            jitter.push(seq + i, pcm.copyOfRange(i * FRAME_BYTES, (i + 1) * FRAME_BYTES))
        }
    }

    fun playTone(t: Tone) {
        val pcm = Tones.pcm(t) // outside the lock: the playback thread takes it every frame
        synchronized(toneLock) {
            tone = pcm
            tonePos = 0
        }
    }

    /**
     * Runs [loop] until [stop]. It returns early when the phone's mic or speaker fails (busy, or the audio
     * system restarted): open it again, or the ride would go on with one side silent.
     */
    private fun keepOpen(loop: () -> Unit) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        while (running) {
            runCatching(loop)
            if (running) Thread.sleep(REOPEN_MS)
        }
    }

    private fun captureLoop() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // Capture buffer size does not add delay (we read as soon as one frame is ready);
        // it only needs room to survive a scheduling hiccup without losing audio.
        @Suppress("MissingPermission")
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FRAME_BYTES * 4),
        )
        val aec = if (AcousticEchoCanceler.isAvailable()) runCatching {
            AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
        }.getOrNull() else null
        val ns = if (NoiseSuppressor.isAvailable()) runCatching {
            NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
        }.getOrNull() else null
        try {
            rec.startRecording()
            while (running) {
                val f = ByteArray(FRAME_BYTES)
                var got = 0
                while (got < FRAME_BYTES && running) {
                    val n = rec.read(f, got, FRAME_BYTES - got)
                    if (n <= 0) return // the mic failed: reading again would only spin
                    got += n
                }
                if (got == FRAME_BYTES) onFrame(f)
            }
        } finally {
            runCatching { rec.stop() }
            aec?.release()
            ns?.release()
            rec.release()
        }
    }

    private fun playLoop() {
        val min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            // Allocate enough to grow into; the part actually used is set below.
            .setBufferSizeInBytes(maxOf(min, FRAME_BYTES * MAX_PLAYBACK_FRAMES))
            .build()
        try {
            track = t
            var frames = applyQueue(t, PLAYBACK_START_FRAMES)
            var lastUnderruns = t.underrunCount
            t.play()
            while (running) {
                var out = mixPcm(voices.values.map { it.gain.process(it.jitter.pop()) }, FRAME_BYTES)
                out = mixTone(out)
                // Blocks until the speaker has room: this is what paces the loop.
                if (t.write(out, 0, out.size) <= 0) break
                val u = t.underrunCount
                if (u > lastUnderruns) {
                    lastUnderruns = u
                    speakerUnderruns++
                    // The phone itself ran dry: give its queue one more frame, but no more than needed.
                    if (frames < MAX_PLAYBACK_FRAMES) frames = applyQueue(t, frames + 1)
                }
            }
        } finally {
            track = null
            runCatching { t.stop() }
            t.release()
        }
    }

    /** Trims the speaker queue to [frames] frames; returns what the phone actually granted. */
    private fun applyQueue(t: AudioTrack, frames: Int): Int {
        val samples = frames * FRAME_BYTES / 2
        val granted = runCatching { t.setBufferSizeInFrames(samples) }.getOrDefault(-1)
        val got = if (granted > 0) (granted * 2 + FRAME_BYTES - 1) / FRAME_BYTES else frames
        playbackFrames = got
        return maxOf(frames, got)
    }

    private fun mixTone(voice: ByteArray): ByteArray {
        synchronized(toneLock) {
            val tn = tone ?: return voice
            val n = minOf(voice.size, tn.size - tonePos) and 1.inv()
            for (i in 0 until n step 2) {
                val v = (voice[i].toInt() and 0xFF) or (voice[i + 1].toInt() shl 8)
                val p = (tn[tonePos + i].toInt() and 0xFF) or (tn[tonePos + i + 1].toInt() shl 8)
                val s = (v + p).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                voice[i] = (s and 0xFF).toByte()
                voice[i + 1] = (s shr 8).toByte()
            }
            tonePos += n
            if (tonePos >= tn.size) tone = null
            return voice
        }
    }

    companion object {
        const val RATE = 16_000
        const val FRAME_MS = 10
        /** 10 ms of 16 kHz mono PCM16. */
        const val FRAME_BYTES = RATE / 1000 * FRAME_MS * 2
        /** Speaker queue to start with: 2 × 10 ms. Grows by itself if the phone needs more. */
        const val PLAYBACK_START_FRAMES = 2
        /** Never let the speaker queue grow past this (100 ms). */
        const val MAX_PLAYBACK_FRAMES = 10
        /** Wait before opening a failed mic or speaker again; shorter than the join in [stop]. */
        private const val REOPEN_MS = 250L
    }
}
