package com.ridetalk.ui

import com.ridetalk.session.State
import org.junit.Assert.assertEquals
import org.junit.Test

class HeroTest {
    private val ready = PhoneState(Helmet("Cardo", true), true, true, true, true, true)

    @Test
    fun pill_followsTheRide() {
        assertEquals(Pill("On the call", StatusKind.Ready), heroPill(State.Live, CallPhase.Idle, StatusKind.Ready, "Sara", true, true))
        assertEquals("Reconnecting", heroPill(State.Reconnecting, CallPhase.Idle, StatusKind.Attention, "Sara", true, false).label)
        assertEquals("Connecting", heroPill(State.Ringing, CallPhase.Idle, StatusKind.Busy, "Sara", true, true).label)
    }

    @Test
    fun pill_betweenRides_showsTheLink() {
        assertEquals("Linked", heroPill(State.Idle, CallPhase.Idle, StatusKind.Ready, "Sara", true, true).label)
        assertEquals("Searching", heroPill(State.Idle, CallPhase.Idle, StatusKind.Busy, "Sara", true, false).label)
        assertEquals("Disconnected", heroPill(State.Idle, CallPhase.Idle, StatusKind.Busy, "Sara", false, false).label)
        assertEquals("Not paired", heroPill(State.Idle, CallPhase.Idle, StatusKind.Ready, null, true, false).label)
        assertEquals("Needs you", heroPill(State.Idle, CallPhase.Idle, StatusKind.Attention, "Sara", true, true).label)
        assertEquals("Test call live", heroPill(State.Idle, CallPhase.Talking, StatusKind.Ready, "Sara", true, true).label)
    }

    @Test
    fun glance_allGood() {
        val g = glanceStrip(ready, "Sara", linkOn = true, linkUp = true)
        assertEquals(Glance("Helmet", "Cardo", StatusKind.Ready), g.helmet)
        assertEquals(Glance("Sara", "Linked", StatusKind.Ready), g.partner)
        assertEquals(Glance("Phone", "Ready", StatusKind.Ready), g.phone)
    }

    @Test
    fun glance_countsPhoneFixesButNotTheHelmet() {
        val g = glanceStrip(ready.copy(helmet = null, wifiOn = false, locationOn = false), null, linkOn = true, linkUp = false)
        assertEquals("Not connected", g.helmet.value)
        assertEquals("Not paired", g.partner.value)
        assertEquals(Glance("Phone", "2 to fix", StatusKind.Attention), g.phone)
    }
}
