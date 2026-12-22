package com.ridetalk.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private fun phone(id: String, invites: List<String>, linked: Boolean = false) =
        EndpointInfo.parseAnnounce(EndpointInfo.announce(id, id, ProfilePic(), invites, linked))!!

    private fun joins(me: String, mine: List<String>, them: Announce) = EndpointInfo.shouldJoin(me, mine, them)

    @Test
    fun pair_exactlyOnePhoneAsks() {
        assertNotEquals(joins("a", listOf("b"), phone("b", listOf("a"))), joins("b", listOf("a"), phone("a", listOf("b"))))
        // The other one may, if nothing happens.
        assertTrue(EndpointInfo.mayAsk("a", listOf("b"), phone("b", listOf("a"))))
    }

    @Test
    fun biggerGroup_hosts_whateverTheIds() {
        assertTrue(joins("a", listOf("z"), phone("z", listOf("a", "c"))))
        assertFalse(joins("z", listOf("a", "c"), phone("a", listOf("z"))))
        // The host of a group never asks: it couldn't take the others any more.
        assertFalse(EndpointInfo.mayAsk("z", listOf("a", "c"), phone("a", listOf("z"))))
    }

    @Test
    fun phoneThatAlreadyHosts_isJoined() {
        assertTrue(joins("a", listOf("z", "c"), phone("z", listOf("a", "d"), linked = true)))
    }

    @Test
    fun freePhone_joinsAGroup_andIsAskedByAPair() {
        assertTrue(joins("a", emptyList(), phone("z", listOf("a", "c"))))
        assertFalse(joins("a", emptyList(), phone("z", listOf("a"))))
        assertTrue(EndpointInfo.mayAsk("z", listOf("a"), phone("a", emptyList())))
        assertTrue(EndpointInfo.mayAsk("a", emptyList(), phone("z", listOf("a"))))
    }

    @Test
    fun uninvited_neverJoins() {
        assertFalse(joins("a", emptyList(), phone("z", listOf("b", "c"))))
        assertFalse(joins("a", listOf("z"), phone("z", listOf("b"))))
    }

    @Test
    fun announcement_fitsNearbysLimit() {
        val id = "123e4567-e89b-12d3-a456-426614174000"
        for (name in listOf("x".repeat(40), "س".repeat(40), "漢".repeat(40), "🏍".repeat(40))) {
            val info = EndpointInfo.announce(id, name, ProfilePic(), List(MAX_RIDERS - 1) { "$id-$it" }, linked = true)
            assertTrue("${info.toByteArray().size} bytes", info.toByteArray().size <= 131)
        }
    }
}
