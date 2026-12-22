package com.ridetalk.ui

import com.ridetalk.pairing.Partner
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RiderNetworkTest {
    private val saved = listOf(Partner("s", "Sara"), Partner("o", "Omar"))
    private val helmet = Helmet("Cardo", true)

    private fun links(nodes: List<NetNode>) = nodes.associate { it.id to it.link }

    @Test
    fun onlyTheCurrentPartnerIsLinked() {
        val nodes = networkNodes(saved, "o", linkOn = true, linkUp = true, helmet = helmet, busy = false)
        assertEquals(mapOf("s" to NodeLink.Off, "o" to NodeLink.Linked, "helmet" to NodeLink.Linked), links(nodes))
        // Saved order is kept, so nobody jumps around when the link changes.
        assertEquals(listOf("s", "o", "helmet"), nodes.map { it.id })
    }

    @Test
    fun lostLinkIsSearching_andDisconnectedIsOff() {
        assertEquals(NodeLink.Searching, links(networkNodes(saved, "s", true, false, null, false))["s"])
        assertEquals(NodeLink.Off, links(networkNodes(saved, "s", false, false, null, false))["s"])
    }

    @Test
    fun aCallShowsOnlyTheRidersInIt() {
        assertEquals(listOf("s", "helmet"), networkNodes(saved, "s", true, true, helmet, busy = true).map { it.id })
    }

    @Test
    fun musicOnlyHelmetIsNotLinked() {
        assertEquals(NodeLink.Searching, networkNodes(emptyList(), null, true, false, Helmet("Sena", false), false).single().link)
    }

    @Test
    fun manyPartners_keepTheCurrentOne() {
        val many = List(12) { Partner("p$it", "Rider $it") }
        val ids = networkNodes(many, "p11", true, true, null, false).map { it.id }
        assertEquals(MAX_NETWORK_RIDERS, ids.size)
        assertTrue("p11" in ids)
    }

    @Test
    fun slots() {
        assertTrue(slotAngles(0).isEmpty())
        assertEquals(PI, slotAngles(2)[0], 1e-9)
        assertEquals(-PI / 2, slotAngles(3)[0], 1e-9)
    }
}
