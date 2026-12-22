package com.ridetalk.ui

import com.ridetalk.pairing.Partner
import com.ridetalk.service.RideUiState
import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
import com.ridetalk.session.State
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RiderNetworkTest {
    private val saved = listOf(Partner("s", "Sara"), Partner("o", "Omar"))
    private val helmet = Helmet("Cardo", true)

    private fun ride(state: State, vararg riders: Pair<String, RiderLink>) =
        RideUiState(state, riders = riders.map { (id, link) -> Rider(id, id, link = link) })

    private fun links(nodes: List<NetNode>) = nodes.map { it.id to it.link }

    @Test
    fun betweenRides_showsTheGroupAndTheOtherPartners_inSavedOrder() {
        val nodes = networkNodes(ride(State.Idle, "o" to RiderLink.Linked), saved, true, helmet, busy = false)
        assertEquals(listOf("s" to NodeLink.Off, "o" to NodeLink.Linked, "helmet" to NodeLink.Linked), links(nodes))
        assertEquals(NodeLink.Searching, networkNodes(ride(State.Idle, "o" to RiderLink.Searching), saved, true, null, false)[1].link)
    }

    @Test
    fun disconnected_nobodyIsLinked() {
        val nodes = networkNodes(ride(State.Idle, "s" to RiderLink.Searching), saved, linkOn = false, helmet = null, busy = false)
        assertEquals(listOf("s" to NodeLink.Off, "o" to NodeLink.Off), links(nodes))
    }

    @Test
    fun aRide_showsOnlyItsRiders_andWhoIsReallyInIt() {
        val nodes = networkNodes(
            ride(State.Live, "x" to RiderLink.InRide, "s" to RiderLink.Linked, "h" to RiderLink.OnHold), saved, true, null, busy = true,
        )
        // x and h are only saved on the host's phone, so they come after Sara.
        assertEquals(listOf("s" to NodeLink.Searching, "x" to NodeLink.Linked, "h" to NodeLink.Searching), links(nodes))
    }

    @Test
    fun musicOnlyHelmetIsNotLinked() {
        assertEquals(NodeLink.Searching, networkNodes(RideUiState(), emptyList(), true, Helmet("Sena", false), false).single().link)
    }

    @Test
    fun manyPartners_keepTheGroup() {
        val many = List(12) { Partner("p$it", "Rider $it") }
        val ids = networkNodes(ride(State.Idle, "p11" to RiderLink.Linked), many, true, null, false).map { it.id }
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
