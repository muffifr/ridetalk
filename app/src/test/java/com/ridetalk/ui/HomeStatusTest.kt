package com.ridetalk.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStatusTest {
    private val callHelmet = Helmet("Cardo Packtalk", true)

    @Test
    fun findHelmet_prefersCallCapableOutput() {
        val outs = listOf(AudioOut("Speaker", AudioOut.Kind.Music), AudioOut("Sena 50S", AudioOut.Kind.Call))
        assertEquals(Helmet("Sena 50S", true), findHelmet(outs))
    }

    @Test
    fun findHelmet_musicOnly_isMarked() {
        assertEquals(Helmet("Sena", false), findHelmet(listOf(AudioOut("Sena", AudioOut.Kind.Music))))
    }

    @Test
    fun findHelmet_none_isNull() {
        assertNull(findHelmet(emptyList()))
    }

    @Test
    fun findHelmet_blankName_getsDefault() {
        assertEquals("Helmet", findHelmet(listOf(AudioOut(" ", AudioOut.Kind.Call)))!!.name)
    }

    @Test
    fun idle_allGood_isReady() {
        val h = headline(CallPhase.Idle, callHelmet, emptyList())
        assertEquals(StatusKind.Ready, h.kind)
        assertEquals("Cardo Packtalk is connected", h.title)
    }

    @Test
    fun idle_bluetoothOff_winsOverEverything() {
        val h = headline(CallPhase.Idle, null, listOf(Missing.Bluetooth, Missing.Permissions))
        assertEquals("Bluetooth is off", h.title)
        assertEquals(StatusKind.Attention, h.kind)
    }

    @Test
    fun idle_noHelmet_needsAttention() {
        val h = headline(CallPhase.Idle, null, emptyList())
        assertEquals("No helmet connected", h.title)
        assertEquals(StatusKind.Attention, h.kind)
    }

    @Test
    fun idle_musicOnlyHelmet_needsAttention() {
        val h = headline(CallPhase.Idle, Helmet("Sena", false), emptyList())
        assertEquals(StatusKind.Attention, h.kind)
        assertTrue(h.title.contains("music only"))
    }

    @Test
    fun idle_helmetButWifiOff_isReadyWithHint() {
        val h = headline(CallPhase.Idle, callHelmet, listOf(Missing.Wifi))
        assertEquals(StatusKind.Ready, h.kind)
        assertTrue(h.detail.startsWith("Almost ready"))
    }

    @Test
    fun calls_overrideIdleProblems() {
        assertEquals(StatusKind.Busy, headline(CallPhase.Ringing, null, listOf(Missing.Bluetooth)).kind)
        val live = headline(CallPhase.Talking, callHelmet, emptyList(), route = "BLUETOOTH")
        assertEquals("Call is live", live.title)
        assertTrue(live.detail.contains("the helmet"))
    }

    @Test
    fun ringing_mentionsAutoAnswerCountdown() {
        assertTrue(headline(CallPhase.Ringing, callHelmet, emptyList(), autoAnswerIn = 7).detail.contains("by itself in 7 s"))
        assertEquals("Answer with the helmet button.", headline(CallPhase.Ringing, callHelmet, emptyList()).detail)
    }

    @Test
    fun secondsUntil_roundsUpAndStopsAtZero() {
        assertNull(secondsUntil(null, 0))
        assertEquals(10, secondsUntil(10_000, 0))
        assertEquals(10, secondsUntil(10_000, 1))
        assertEquals(1, secondsUntil(10_000, 9_500))
        assertEquals(0, secondsUntil(10_000, 12_000))
    }

    @Test
    fun routeName_flagsPhoneRoutes() {
        assertTrue(routeName("EARPIECE").contains("not the helmet"))
        assertEquals("the helmet", routeName("BLUETOOTH"))
        assertEquals("something", routeName("SOMETHING"))
    }
}
