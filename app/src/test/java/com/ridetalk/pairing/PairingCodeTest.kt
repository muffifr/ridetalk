package com.ridetalk.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingCodeTest {
    private val a = "3f1c2b9e-0000-4000-8000-000000000001"
    private val b = "9a7d4e21-0000-4000-8000-000000000002"

    @Test
    fun symmetric() {
        assertEquals(PairingCode.of(a, b), PairingCode.of(b, a))
    }

    @Test
    fun fourDigits() {
        assertTrue(PairingCode.of(a, b).matches(Regex("^\\d{4}$")))
    }

    @Test
    fun differentPairs_usuallyDiffer() {
        assertNotEquals(PairingCode.of(a, b), PairingCode.of(a, "something-else"))
    }
}
