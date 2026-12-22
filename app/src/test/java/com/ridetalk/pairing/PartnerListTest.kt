package com.ridetalk.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartnerListTest {
    private val sara = Partner("s-1", "Sara", ProfilePic(PicIcon.Heart, PicColor.Pink))
    private val omar = Partner("o-2", "Omar")

    @Test
    fun roundTrip() {
        assertEquals(listOf(sara, omar), PartnerList.decode(PartnerList.encode(listOf(sara, omar))))
    }

    @Test
    fun empty_andGarbage() {
        assertEquals(emptyList<Partner>(), PartnerList.decode(null))
        assertEquals(emptyList<Partner>(), PartnerList.decode(""))
        assertEquals(emptyList<Partner>(), PartnerList.decode("no-tabs\n\t"))
    }

    @Test
    fun tabsAndLineBreaksInNames_dontBreakTheList() {
        val odd = Partner("x", "A\tB\nC\rD")
        assertEquals(listOf(Partner("x", "A B C D"), omar), PartnerList.decode(PartnerList.encode(listOf(odd, omar))))
    }

    @Test
    fun put_addsNew_updatesKnownInPlace() {
        val list = PartnerList.put(PartnerList.put(emptyList(), sara), omar)
        assertEquals(listOf(sara, omar), list)
        val renamed = sara.copy(name = "Sara K")
        assertEquals(listOf(renamed, omar), PartnerList.put(list, renamed))
    }

    @Test
    fun freeFlag_roundTrips_andKeepsNameAndPic() {
        val free = EndpointInfo.parseAnnounce(EndpointInfo.announce("s-1", "Sara", sara.pic, emptyList(), linked = false))!!
        assertTrue(free.free)
        assertEquals(sara, free.partner)
        val armed = EndpointInfo.parseAnnounce(EndpointInfo.announce("s-1", "Sara", sara.pic, listOf("o-2", "x"), linked = true))!!
        assertFalse(armed.free)
        assertTrue(armed.linked)
        assertEquals(setOf(EndpointInfo.tag("o-2"), EndpointInfo.tag("x")), armed.invites)
        assertEquals(sara, armed.partner)
    }
}
