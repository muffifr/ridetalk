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
        assertEquals("Pair with your partner's phone first.", startRideBlocker(null, true, emptyList()))
        assertEquals("Sort out the list below first.", startRideBlocker("Sam", true, listOf(Missing.Wifi)))
        assertTrue(startRideBlocker("Sam", false, emptyList())!!.startsWith("Looking for Sam"))
        assertNull(startRideBlocker("Sam", true, emptyList()))
    }

    @Test
    fun rideActive_onlyDuringARide() {
        assertTrue(rideActive(State.Live))
        assertTrue(!rideActive(State.Idle))
    }
}
