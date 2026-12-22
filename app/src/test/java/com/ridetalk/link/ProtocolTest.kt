package com.ridetalk.link

import com.ridetalk.pairing.PicColor
import com.ridetalk.pairing.PicIcon
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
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
        val audio = roundTrip(Msg.Audio(id, 42, -7, pcm))
        assertTrue(audio is Msg.Audio)
        audio as Msg.Audio
        assertEquals(id, audio.rideId)
        assertEquals(42, audio.seq)
        assertEquals(-7, audio.speaker)
        assertArrayEquals(pcm, audio.pcm)
    }

    @Test
    fun packedAudio_isSmaller_andComesBackAsVoice() {
        val b = Protocol.encodePacked(Msg.Audio(3, 42, -7, ByteArray(320)))
        assertEquals(100, b.size)
        val a = Protocol.decode(b) as Msg.Audio
        assertEquals(3L, a.rideId)
        assertEquals(listOf(42, -7, 320), listOf(a.seq, a.speaker, a.pcm.size))
    }

    @Test
    fun riders_roundTrip() {
        val m = Msg.Riders(
            listOf(
                Rider("s-1", "سارہ", ProfilePic(PicIcon.Heart, PicColor.Pink), RiderLink.InRide),
                Rider("o-2", "Omar", link = RiderLink.Searching),
            ),
        )
        assertEquals(m, roundTrip(m))
        assertEquals(Msg.Riders(emptyList()), roundTrip(Msg.Riders(emptyList())))
        // Line breaks and tabs in a name don't break the list.
        assertEquals("A B", (roundTrip(Msg.Riders(listOf(Rider("x", "A\tB")))) as Msg.Riders).riders[0].name)
    }

    @Test
    fun mute_roundTrip() {
        for (on in listOf(true, false)) assertEquals(Msg.Mute(5, "a-1", "b-2", on), roundTrip(Msg.Mute(5, "a-1", "b-2", on)))
    }

    @Test
    fun save_roundTrip() {
        assertEquals(Msg.Save("a-1", "b-2"), roundTrip(Msg.Save("a-1", "b-2")))
        assertEquals(Msg.Heard(5, 123, -9), roundTrip(Msg.Heard(5, 123, -9)))
    }

    @Test
    fun decode_garbage_returnsNull() {
        assertNull(Protocol.decode(byteArrayOf()))
        assertNull(Protocol.decode(byteArrayOf(0x7F, 0, 0, 0, 0, 0, 0, 0, 1)))
    }

    @Test
    fun audio_header_is17Bytes() {
        assertEquals(657, Protocol.encode(Msg.Audio(1L, 0, 0, ByteArray(640))).size)
    }
}
