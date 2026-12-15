package com.ridetalk.link

import java.nio.ByteBuffer

/** Messages exchanged between the two phones. Every message belongs to one ride. */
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

    /** 20 ms of 16 kHz mono PCM16 voice. */
    class Audio(override val rideId: Long, val seq: Int, val pcm: ByteArray) : Msg() {
        override fun toString() = "Audio(rideId=$rideId, seq=$seq, ${pcm.size} bytes)"
    }
}

/**
 * Wire format: 1 type byte, 8-byte ride id (big-endian), then the payload.
 * Audio payload = 4-byte seq + PCM bytes. Start payload = UTF-8 name.
 */
object Protocol {
    private const val START: Byte = 1
    private const val ANSWERED: Byte = 2
    private const val REJECT: Byte = 3
    private const val HANG_UP: Byte = 4
    private const val HOLD: Byte = 5
    private const val UNHOLD: Byte = 6
    private const val AUDIO: Byte = 7
    private const val BYE: Byte = 8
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
        is Msg.Audio -> header(AUDIO, m.rideId, 4 + m.pcm.size).putInt(m.seq).put(m.pcm).array()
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
            AUDIO -> {
                if (b.size < HEADER + 4) return null
                val seq = buf.getInt()
                Msg.Audio(id, seq, b.copyOfRange(HEADER + 4, b.size))
            }
            else -> null
        }
    }

    private fun header(type: Byte, rideId: Long, payload: Int): ByteBuffer =
        ByteBuffer.allocate(HEADER + payload).put(type).putLong(rideId)
}
