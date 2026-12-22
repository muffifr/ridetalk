package com.ridetalk.link

import com.ridetalk.audio.Adpcm
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
import java.nio.ByteBuffer

/** Messages exchanged between linked phones. Every message belongs to one ride. */
sealed class Msg {
    abstract val rideId: Long

    data class Start(override val rideId: Long, val partnerName: String) : Msg()
    data class Answered(override val rideId: Long) : Msg()
    data class Reject(override val rideId: Long) : Msg()
    data class HangUp(override val rideId: Long) : Msg()
    data class Hold(override val rideId: Long) : Msg()
    data class Unhold(override val rideId: Long) : Msg()

    /** The other rider tapped Disconnect (or connected to someone else): this phone lets go of the link too. */
    data class Bye(override val rideId: Long = 0) : Msg()

    /** The host tells its group who is in it and how each of them is doing. Not about one ride. */
    data class Riders(val riders: List<Rider>, override val rideId: Long = 0) : Msg()

    /**
     * Rider [from] saved rider [to] as a partner, and hopes [to] does the same: only then can the two connect.
     * Goes through the host, like everything between two guests. Not about one ride.
     */
    data class Save(val from: String, val to: String, override val rideId: Long = 0) : Msg()

    /**
     * Rider [who]'s mic is off ([on]) or on again, for everyone, because [by] said so (possibly [who] themselves).
     * From a guest it's a request; what the host then sends all its guests is how it is.
     */
    data class Mute(override val rideId: Long, val who: String, val by: String, val on: Boolean) : Msg()

    /**
     * 16 kHz mono PCM16 voice: one or more 10 ms frames, [seq] being the first one's number.
     * [speaker] says whose voice it is ([speakerOf]), since a host passes on its group's voices.
     */
    class Audio(override val rideId: Long, val seq: Int, val speaker: Int, val pcm: ByteArray) : Msg() {
        override fun toString() = "Audio(rideId=$rideId, seq=$seq, speaker=$speaker, ${pcm.size} bytes)"
    }

    /** Confirms voice: this message, and all before it on this link, arrived ([VoicePacer]). Builds up to 0.3.1 ignore it. */
    data class Heard(override val rideId: Long, val seq: Int, val speaker: Int) : Msg()

    companion object {
        fun speakerOf(deviceId: String): Int = deviceId.hashCode()
    }
}

/**
 * Wire format: 1 type byte, 8-byte ride id (big-endian), then the payload.
 * Audio payload = 4-byte seq + 4-byte speaker + PCM bytes. Start payload = UTF-8 name.
 * Packed audio payload = the same with the voice as [Adpcm]; only for phones that send Heard.
 * Heard payload = 4-byte seq + 4-byte speaker.
 * Riders payload = UTF-8 lines of id, name, picture code and link state, separated by tabs.
 * Mute payload = UTF-8 ids of who is muted and who did it, then 1 (muted) or 0, separated by tabs.
 * Save payload = UTF-8 ids of who saved and who was saved, separated by a tab.
 */
object Protocol {
    private const val START: Byte = 1
    private const val ANSWERED: Byte = 2
    private const val REJECT: Byte = 3
    private const val HANG_UP: Byte = 4
    private const val HOLD: Byte = 5
    private const val UNHOLD: Byte = 6
    // 7 was audio without a speaker, up to 0.2.11.
    private const val BYE: Byte = 8
    private const val AUDIO: Byte = 9
    private const val RIDERS: Byte = 10
    private const val SAVE: Byte = 11
    private const val HEARD: Byte = 12
    private const val AUDIO_PACKED: Byte = 13
    private const val MUTE: Byte = 14
    private const val HEADER = 9

    fun encode(m: Msg): ByteArray = when (m) {
        is Msg.Start -> {
            val name = m.partnerName.toByteArray(Charsets.UTF_8)
            header(START, m.rideId, name.size).put(name).array()
        }
        is Msg.Answered -> header(ANSWERED, m.rideId, 0).array()
        is Msg.Reject -> header(REJECT, m.rideId, 0).array()
        is Msg.HangUp -> header(HANG_UP, m.rideId, 0).array()
        is Msg.Hold -> header(HOLD, m.rideId, 0).array()
        is Msg.Unhold -> header(UNHOLD, m.rideId, 0).array()
        is Msg.Bye -> header(BYE, m.rideId, 0).array()
        is Msg.Riders -> {
            val lines = m.riders.joinToString("\n") {
                "${it.id}\t${it.name.replace('\t', ' ').replace('\n', ' ')}\t${it.pic.encode()}\t${it.link.name}"
            }.toByteArray(Charsets.UTF_8)
            header(RIDERS, m.rideId, lines.size).put(lines).array()
        }
        is Msg.Save -> {
            val ids = "${m.from}\t${m.to}".toByteArray(Charsets.UTF_8)
            header(SAVE, m.rideId, ids.size).put(ids).array()
        }
        is Msg.Mute -> {
            val f = "${m.who}\t${m.by}\t${if (m.on) 1 else 0}".toByteArray(Charsets.UTF_8)
            header(MUTE, m.rideId, f.size).put(f).array()
        }
        is Msg.Heard -> header(HEARD, m.rideId, 8).putInt(m.seq).putInt(m.speaker).array()
        is Msg.Audio -> header(AUDIO, m.rideId, 8 + m.pcm.size).putInt(m.seq).putInt(m.speaker).put(m.pcm).array()
    }

    /** Voice at a quarter of the size. */
    fun encodePacked(m: Msg.Audio): ByteArray {
        val voice = Adpcm.encode(m.pcm)
        return header(AUDIO_PACKED, m.rideId, 8 + voice.size).putInt(m.seq).putInt(m.speaker).put(voice).array()
    }

    fun decode(b: ByteArray): Msg? {
        if (b.size < HEADER) return null
        val buf = ByteBuffer.wrap(b)
        val type = buf.get()
        val id = buf.getLong()
        return when (type) {
            START -> Msg.Start(id, String(b, HEADER, b.size - HEADER, Charsets.UTF_8))
            ANSWERED -> Msg.Answered(id)
            REJECT -> Msg.Reject(id)
            HANG_UP -> Msg.HangUp(id)
            HOLD -> Msg.Hold(id)
            UNHOLD -> Msg.Unhold(id)
            BYE -> Msg.Bye(id)
            AUDIO, AUDIO_PACKED -> {
                if (b.size < HEADER + 8) return null
                val seq = buf.getInt()
                val speaker = buf.getInt()
                val voice = b.copyOfRange(HEADER + 8, b.size)
                Msg.Audio(id, seq, speaker, if (type == AUDIO_PACKED) Adpcm.decode(voice) else voice)
            }
            HEARD -> if (b.size < HEADER + 8) null else Msg.Heard(id, buf.getInt(), buf.getInt())
            RIDERS -> Msg.Riders(String(b, HEADER, b.size - HEADER, Charsets.UTF_8).lines().mapNotNull(::rider), id)
            SAVE -> {
                val f = String(b, HEADER, b.size - HEADER, Charsets.UTF_8).split('\t')
                if (f.size == 2) Msg.Save(f[0], f[1], id) else null
            }
            MUTE -> {
                val f = String(b, HEADER, b.size - HEADER, Charsets.UTF_8).split('\t')
                if (f.size == 3) Msg.Mute(id, f[0], f[1], f[2] == "1") else null
            }
            else -> null
        }
    }

    private fun rider(line: String): Rider? {
        val f = line.split('\t')
        if (f.size < 4 || f[0].isBlank()) return null
        val link = RiderLink.entries.firstOrNull { it.name == f[3] } ?: return null
        return Rider(f[0], f[1].ifBlank { "Rider" }, ProfilePic.decode(f[2]) ?: ProfilePic(), link)
    }

    private fun header(type: Byte, rideId: Long, payload: Int): ByteBuffer =
        ByteBuffer.allocate(HEADER + payload).put(type).putLong(rideId)
}
