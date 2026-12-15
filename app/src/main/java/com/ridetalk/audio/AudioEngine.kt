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

/**
 * Captures the rider's voice and plays the partner's, tuned for the lowest delay the phone allows.
 * See docs/latency.md for where the delay comes from and the budget.
 *
 * What keeps the delay down:
 * - **Small device buffers.** The speaker queue is trimmed to [PLAYBACK_START_FRAMES] frames
 *   (setBufferSizeInFrames) and grows one frame only when the phone itself underruns.
 *   A default AudioTrack queue alone is often 80–200 ms.
 * - **Low-latency path** (PERFORMANCE_MODE_LOW_LATENCY) and URGENT_AUDIO thread priority, so the
 *   threads are not starved and the buffers can stay small.
 * - **Playback paced by the speaker clock.** The playback thread blocks on AudioTrack.write
 *   instead of sleeping 20 ms, so it never drifts and stacks up delay.
 * - **Adaptive jitter buffer** starting at 2 frames (40 ms), shrinking to 1 on a clean link and
 *   growing only when frames actually arrive late (see [JitterBuffer]).
 * - **Raw PCM, 20 ms frames:** no codec delay.
 *
 * Mic frames are 640 bytes (20 ms of 16 kHz mono PCM16) and go to [onFrame] on the capture thread.
 */
class AudioEngine(private val onFrame: (ByteArray) -> Unit) {

    private val jitter = JitterBuffer(
        targetFrames = 2, minTarget = 1, maxTarget = 6, maxFrames = 10, frameBytes = FRAME_BYTES,
    )
    private val gain = AutoGain()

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
     * Rough one-way delay added on this phone's receiving side (jitter buffer + speaker queue), ms.
     * Does not include the network, the sender's mic buffer or the Bluetooth headset.
     */
    val estimatedDelayMs: Int get() = jitter.delayMs + playbackFrames * JitterBuffer.FRAME_MS

    /** Late-frame underruns so far; a growing number means a choppy link. */
    val underruns: Int get() = jitter.underruns

    @Synchronized
    fun start() {
        if (running) return
        running = true
        captureThread = Thread(::captureLoop, "ridetalk-capture").also { it.start() }
        playThread = Thread(::playLoop, "ridetalk-play").also { it.start() }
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

    /** A frame from the partner. Call from the network thread. */
    fun playIncoming(seq: Int, pcm: ByteArray) {
        if (pcm.size == FRAME_BYTES) jitter.push(seq, pcm)
    }

    fun playTone(t: Tone) {
        synchronized(toneLock) {
            tone = Tones.pcm(t)
            tonePos = 0
        }
    }

    private fun captureLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // Capture buffer size does not add delay (we read as soon as one frame is ready);
        // it only needs room to survive a scheduling hiccup without losing audio.
        @Suppress("MissingPermission")
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FRAME_BYTES * 2),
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
                    if (n <= 0) break
                    got += n
                }
                if (got == FRAME_BYTES) onFrame(f)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { rec.stop() }
            aec?.release()
            ns?.release()
            rec.release()
        }
    }

    private fun playLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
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
        track = t
        var frames = PLAYBACK_START_FRAMES
        frames = applyQueue(t, frames)
        var lastUnderruns = t.underrunCount
        try {
            t.play()
            while (running) {
                var out = gain.process(jitter.pop())
                out = mixTone(out)
                // Blocks until the speaker has room: this is what paces the loop.
                if (t.write(out, 0, out.size) < 0) break
                val u = t.underrunCount
                if (u > lastUnderruns) {
                    lastUnderruns = u
                    // The phone itself ran dry: give its queue one more frame, but no more than needed.
                    if (frames < MAX_PLAYBACK_FRAMES) frames = applyQueue(t, frames + 1)
                }
            }
        } catch (_: Exception) {
        } finally {
            track = null
            runCatching { t.stop() }
            t.release()
        }
    }

    /** Trims the speaker queue to [frames] 20 ms frames; returns what the phone actually granted. */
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
        const val FRAME_BYTES = 640
        /** Speaker queue to start with: 2 × 20 ms. */
        const val PLAYBACK_START_FRAMES = 2
        /** Never let the speaker queue grow past this (100 ms). */
        const val MAX_PLAYBACK_FRAMES = 5
    }
}
