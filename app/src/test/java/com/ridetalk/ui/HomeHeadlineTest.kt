package com.ridetalk.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeHeadlineTest {
    private val helmet = Helmet("Cardo", true)
    private val ready = PhoneState(helmet, bluetoothOn = true, wifiOn = true, locationOn = true, permsGranted = true, batteryUnrestricted = true)

    @Test
    fun setupLeft_allGood_isEmpty() {
        assertEquals(emptyList<Setup>(), setupLeft(ready))
    }

    @Test
    fun setupLeft_listsOnlyProblems_inOrder() {
        val s = ready.copy(helmet = Helmet("Sena", false), wifiOn = false, batteryUnrestricted = false)
        assertEquals(listOf(Setup.Helmet, Setup.Wifi, Setup.Battery), setupLeft(s))
    }

    @Test
    fun setupLeft_firstRun_listsEverything() {
        assertEquals(Setup.entries.toList(), setupLeft(PhoneState(null, false, false, false, false, false)))
    }

    @Test
    fun linkedPartner_isReadyToRide() {
        val h = homeHeadline(CallPhase.Idle, ready, "Sara", linkUp = true)
        assertEquals("Ready to ride with Sara", h.title)
        assertEquals(StatusKind.Ready, h.kind)
    }

    @Test
    fun partnerNotLinked_isLooking() {
        val h = homeHeadline(CallPhase.Idle, ready, "Sara", linkUp = false)
        assertEquals("Looking for Sara's phone", h.title)
        assertEquals(StatusKind.Busy, h.kind)
    }

    @Test
    fun noPartner_asksToPair() {
        assertEquals("Pair with your partner's phone to start riding.", homeHeadline(CallPhase.Idle, ready, null, false).detail)
    }

    @Test
    fun noHelmet_canStillRide() {
        val h = homeHeadline(CallPhase.Idle, ready.copy(helmet = null), "Sara", linkUp = true)
        assertEquals("Ready to ride with Sara", h.title)
    }

    @Test
    fun disconnected_saysSo() {
        assertEquals("Disconnected from Sara", homeHeadline(CallPhase.Idle, ready, "Sara", linkUp = false, linkOn = false).title)
    }

    @Test
    fun phoneProblem_winsOverPartner() {
        val h = homeHeadline(CallPhase.Idle, ready.copy(bluetoothOn = false), "Sara", linkUp = true)
        assertEquals("Bluetooth is off", h.title)
    }
}
