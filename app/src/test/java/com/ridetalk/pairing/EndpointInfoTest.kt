package com.ridetalk.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EndpointInfoTest {
    @Test
    fun roundTrip() {
        assertEquals(Partner("abc-1", "Sam"), EndpointInfo.parse(EndpointInfo.format("abc-1", "Sam")))
    }

    @Test
    fun nameMayContainBar() {
        assertEquals(Partner("id", "A|B"), EndpointInfo.parse("id|A|B"))
    }

    @Test
    fun longName_isCut_blankName_becomesRider() {
        assertEquals(EndpointInfo.MAX_NAME, EndpointInfo.parse(EndpointInfo.format("id", "x".repeat(80)))!!.name.length)
        assertEquals("Rider", EndpointInfo.parse(EndpointInfo.format("id", "  "))!!.name)
    }

    @Test
    fun garbage_isNull() {
        assertNull(EndpointInfo.parse(null))
        assertNull(EndpointInfo.parse("no-bar"))
        assertNull(EndpointInfo.parse("|name"))
        assertNull(EndpointInfo.parse("id\tx\nid2|name"))
    }

    @Test
    fun exactlyOnePhoneRequests() {
        assertNotEquals(EndpointInfo.iRequest("a", "b"), EndpointInfo.iRequest("b", "a"))
    }
}
