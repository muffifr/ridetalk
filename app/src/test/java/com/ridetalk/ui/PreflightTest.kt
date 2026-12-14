package com.ridetalk.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PreflightTest {
    @Test
    fun allGood_empty() {
        assertEquals(emptyList<Missing>(), preflight(true, true, true, true, true))
    }

    @Test
    fun wifiOff_reportsWifi() {
        assertEquals(listOf(Missing.Wifi), preflight(false, true, true, true, true))
    }

    @Test
    fun multiple_inOrder() {
        assertEquals(
            listOf(Missing.Wifi, Missing.Bluetooth, Missing.Location),
            preflight(wifiOn = false, btOn = false, locationOn = false, permsGranted = true, hasPartner = true),
        )
    }

    @Test
    fun everythingMissing() {
        assertEquals(Missing.entries.toList(), preflight(false, false, false, false, false))
    }
}
