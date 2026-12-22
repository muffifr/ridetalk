package com.ridetalk.ui

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Test

class NeededPermissionsTest {
    private fun location(sdk: Int) = PhoneState.neededPermissions(sdk).filter { it.contains("LOCATION") }

    @Test
    fun android12_asksForApproximateWithPrecise() {
        val both = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        assertEquals(both, location(31))
        assertEquals(both, location(32))
    }

    @Test
    fun otherVersions_unchanged() {
        assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION), location(30))
        assertEquals(emptyList<String>(), location(33))
    }
}
