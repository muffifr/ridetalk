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
        val info = EndpointInfo.format("s-1", "Sara", sara.pic, free = true)
        assertTrue(EndpointInfo.isFree(info))
        assertEquals(sara, EndpointInfo.parse(info))
        val armed = EndpointInfo.format("s-1", "Sara", sara.pic)
        assertFalse(EndpointInfo.isFree(armed))
        assertEquals(sara, EndpointInfo.parse(armed))
    }
}
