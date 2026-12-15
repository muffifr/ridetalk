package com.ridetalk.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    private fun roundTrip(m: Msg): Msg = Protocol.decode(Protocol.encode(m))!!

    @Test
    fun roundTrip_everyType() {
        val id = 0x0102030405060708L
        assertEquals(Msg.Start(id, "Asha"), roundTrip(Msg.Start(id, "Asha")))
        assertEquals(Msg.Answered(id), roundTrip(Msg.Answered(id)))
        assertEquals(Msg.Reject(id), roundTrip(Msg.Reject(id)))
        assertEquals(Msg.HangUp(id), roundTrip(Msg.HangUp(id)))
        assertEquals(Msg.Hold(id), roundTrip(Msg.Hold(id)))
        assertEquals(Msg.Unhold(id), roundTrip(Msg.Unhold(id)))
        assertEquals(Msg.Bye(), roundTrip(Msg.Bye()))

        val pcm = ByteArray(640) { it.toByte() }
        val audio = roundTrip(Msg.Audio(id, 42, pcm))
        assertTrue(audio is Msg.Audio)
        audio as Msg.Audio
        assertEquals(id, audio.rideId)
        assertEquals(42, audio.seq)
        assertArrayEquals(pcm, audio.pcm)
    }

    @Test
    fun decode_garbage_returnsNull() {
        assertNull(Protocol.decode(byteArrayOf()))
        assertNull(Protocol.decode(byteArrayOf(0x7F, 0, 0, 0, 0, 0, 0, 0, 1)))
    }

    @Test
    fun audio_header_is13Bytes() {
        assertEquals(653, Protocol.encode(Msg.Audio(1L, 0, ByteArray(640))).size)
    }
}
