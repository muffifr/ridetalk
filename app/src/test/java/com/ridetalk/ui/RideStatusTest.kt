package com.ridetalk.ui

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
    fun partnerRows() {
        assertEquals("Linked", partnerRowDetail(current = true, linkUp = true))
        assertEquals("Looking for their phone", partnerRowDetail(current = true, linkUp = false))
        assertEquals("Tap to connect", partnerRowDetail(current = false, linkUp = true))
    }
}
