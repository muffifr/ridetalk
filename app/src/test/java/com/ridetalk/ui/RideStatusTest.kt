package com.ridetalk.ui

import com.ridetalk.service.RideUiState
import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
import com.ridetalk.session.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideStatusTest {
    @Test
    fun noHeadline_betweenRides() {
        assertNull(rideHeadline(State.Idle, "Sam"))
        assertNull(rideHeadline(State.Ended, "Sam"))
    }

    @Test
    fun everyRideState_namesThePartnerOrHold() {
        for (s in listOf(State.Ringing, State.WaitingForPartner, State.Live, State.Reconnecting)) {
            assertTrue(s.name, rideHeadline(s, "Sam")!!.title.contains("Sam"))
        }
        assertNotNull(rideHeadline(State.OnHold, "Sam"))
        assertEquals(StatusKind.Attention, rideHeadline(State.Reconnecting, "Sam")!!.kind)
    }

    @Test
    fun startRide_blockedUntilPairedReadyAndLinked() {
        assertEquals("Pair with your partner's phone first.", startRideBlocker(null, linkOn = true, linkUp = true))
        assertTrue(startRideBlocker("Sam", linkOn = false, linkUp = false)!!.startsWith("Disconnected"))
        assertTrue(startRideBlocker("Sam", linkOn = true, linkUp = false)!!.startsWith("Looking for Sam"))
        // No helmet or other phone check blocks a ride: only the link does.
        assertNull(startRideBlocker("Sam", linkOn = true, linkUp = true))
    }

    @Test
    fun rideActive_onlyDuringARide() {
        assertTrue(rideActive(State.Live))
        assertTrue(!rideActive(State.Idle))
    }

    @Test
    fun riderRows() {
        val r = Rider("s", "Sam", link = RiderLink.InRide)
        assertEquals("In the ride", riderDetail(r, riding = true))
        assertEquals("Muted", riderDetail(r.copy(muted = true), riding = true))
        assertTrue(rideHeadline(State.Live, "Sam", micMuted = true, mutedBy = "Sam")!!.detail.startsWith("Sam muted you"))
        assertEquals("On a phone call", riderDetail(r.copy(link = RiderLink.OnHold), riding = true))
        assertEquals("Linked", riderDetail(r.copy(link = RiderLink.Linked), riding = false))
        assertEquals("Looking for their phone", riderDetail(r.copy(link = RiderLink.Searching), riding = false))
    }

    @Test
    fun hangUpButton_saysWhoItEndsTheRideFor() {
        val r = List(2) { Rider("$it", "R$it") }
        assertEquals("Hang up", hangUpLabel(RideUiState(riders = r.take(1))))
        assertEquals("End for all", hangUpLabel(RideUiState(riders = r)))
        assertEquals("Leave", hangUpLabel(RideUiState(riders = r, hosting = false)))
    }
}
