package com.ridetalk.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilePicTest {
    @Test
    fun everyChoice_roundTrips() {
        for (i in PicIcon.entries) for (c in PicColor.entries) {
            assertEquals(ProfilePic(i, c), ProfilePic.decode(ProfilePic(i, c).encode()))
        }
    }

    @Test
    fun codes_areUnique() {
        assertEquals(PicIcon.entries.size, PicIcon.entries.map { it.code }.toSet().size)
        assertEquals(PicColor.entries.size, PicColor.entries.map { it.code }.toSet().size)
    }

    @Test
    fun garbage_isNull() {
        assertNull(ProfilePic.decode(null))
        assertNull(ProfilePic.decode(""))
        assertNull(ProfilePic.decode("zz"))
        assertNull(ProfilePic.decode("mlx"))
    }

    @Test
    fun textColour_followsBackground() {
        assertTrue(PicColor.Amber.isLight)
        assertFalse(PicColor.Indigo.isLight)
    }

    @Test
    fun endpointInfo_carriesPicture() {
        val pic = ProfilePic(PicIcon.Motorcycle, PicColor.Blue)
        assertEquals(Partner("id", "Sara", pic), EndpointInfo.parse(EndpointInfo.format("id", "Sara", pic)))
    }

    @Test
    fun endpointInfo_fromOlderApp_hasDefaultPicture() {
        assertEquals(Partner("id", "Sara", ProfilePic()), EndpointInfo.parse("id|Sara"))
    }

    @Test
    fun separatorInName_isRemoved() {
        val p = EndpointInfo.parse(EndpointInfo.format("id", "Sa${EndpointInfo.PIC_SEP}ra", ProfilePic(PicIcon.Star, PicColor.Red)))!!
        assertEquals("Sa ra", p.name)
        assertEquals(ProfilePic(PicIcon.Star, PicColor.Red), p.pic)
    }
}
