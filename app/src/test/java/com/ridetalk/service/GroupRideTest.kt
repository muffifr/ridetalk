package com.ridetalk.service

import com.ridetalk.link.Msg
import com.ridetalk.link.Protocol
import com.ridetalk.pairing.Partner
import com.ridetalk.session.State
import com.ridetalk.session.Tone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whole rides between several phones: real controllers, joined by a fake link that carries the real wire format. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupRideTest {

    private inner class Phone(val id: String, val scope: TestScope, var group: List<String>) : RidePorts {
        val links = mutableSetOf<String>()
        /** Partners saved from a call, on top of the group. */
        val saved = mutableSetOf<String>()
        var audioOn = false
        /** Whose voice this rider heard. */
        val heard = mutableListOf<String>()
        val c = RideController(scope, this, { RideController.Config(id, group.map { Partner(it, it.uppercase()) }) }, id, { id.hashCode().toLong() }, { it in group || it in saved })
        val state get() = c.ui.value.state

        override fun showIncoming(partnerName: String) {}
        override fun setActive() {}
        override fun setHold() {}
        override fun disconnect() {}
        override fun startAudio() { audioOn = true }
        override fun stopAudio() { audioOn = false }
        override fun playTone(t: Tone) {}
        override val framesPerMessage = 2
        override fun send(to: Collection<String>, m: Msg) {
            for (t in to) if (t in links) phones.getValue(t).receive(id, Protocol.decode(Protocol.encode(m))!!)
        }

        private fun receive(from: String, m: Msg) {
            if (m is Msg.Audio) c.remoteAudio(from, m) { a -> if (audioOn) heard += phones.keys.first { Msg.speakerOf(it) == a.speaker } }
            else c.remote(from, m)
        }

        fun rider(other: String) = c.ui.value.riders.first { it.id == other }
        fun save(other: String) { saved += other; c.partnerSaved(other) }
        fun talk() = repeat(2) { c.capturedFrame(ByteArray(320)) }
    }

    private val phones = LinkedHashMap<String, Phone>()

    private fun TestScope.link(host: String, guest: String) {
        phones.getValue(host).links += guest
        phones.getValue(guest).links += host
        phones.getValue(host).c.linkUp(guest, true)
        phones.getValue(guest).c.linkUp(host, false)
        runCurrent()
    }

    private fun TestScope.cut(host: String, guest: String) {
        phones.getValue(host).links -= guest
        phones.getValue(guest).links -= host
        phones.getValue(host).c.linkDown(guest)
        phones.getValue(guest).c.linkDown(host)
        runCurrent()
    }

    /** h hosts a, b and c. */
    private fun TestScope.group(guests: List<String> = listOf("a", "b", "c"), linkNow: List<String> = guests) {
        phones["h"] = Phone("h", this, guests)
        for (g in guests) phones[g] = Phone(g, this, listOf("h"))
        for (g in linkNow) link("h", g)
    }

    private fun TestScope.start(who: String) {
        phones.getValue(who).c.startRide()
        runCurrent()
    }

    /** Everyone says something; returns who heard whom. */
    private fun TestScope.talkRound(): Map<String, Set<String>> {
        phones.values.forEach { it.heard.clear() }
        phones.values.forEach { it.talk() }
        runCurrent()
        return phones.mapValues { it.value.heard.toSet() }
    }

    private fun assertEveryoneHearsEveryone(heard: Map<String, Set<String>>, who: Set<String> = phones.keys) {
        for (p in who) assertEquals("heard by $p", who - p, heard.getValue(p))
    }

    @Test
    fun hostStarts_allFourTalk() = runTest {
        group()
        start("h")
        for (p in phones.values) assertEquals(p.id, State.Live, p.state)
        assertEveryoneHearsEveryone(talkRound())
        // Each voice arrives once.
        assertEquals(phones.getValue("a").heard.size, phones.getValue("a").heard.toSet().size)
    }

    @Test
    fun guestStarts_theWholeGroupJoins() = runTest {
        group()
        start("b")
        for (p in phones.values) assertEquals(p.id, State.Live, p.state)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun everyoneTapsStartAtOnce_oneRide() = runTest {
        group()
        phones.values.forEach { it.c.startRide() }
        runCurrent()
        assertEquals(1, phones.values.map { it.c.liveRideId }.toSet().size)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun pair_bothTapStartAtOnce_oneRide() = runTest {
        group(listOf("a"))
        phones.values.forEach { it.c.startRide() }
        runCurrent()
        for (p in phones.values) assertEquals(p.id, State.Live, p.state)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun guestsKnowTheWholeGroup() = runTest {
        group()
        val a = phones.getValue("a").c.ui.value
        assertFalse(a.hosting)
        assertEquals(listOf("h", "b", "c"), a.riders.map { it.id })
        assertEquals("H, B and C", a.partnerName)
        assertTrue(phones.getValue("h").c.ui.value.hosting)
        assertFalse("four is the limit", phones.getValue("h").c.ui.value.canAddRider)
        cut("h", "c")
        assertEquals(RiderLink.Searching, phones.getValue("a").rider("c").link)
    }

    @Test
    fun mute_silencesOnePersonOnThisPhoneOnly() = runTest {
        group()
        start("h")
        phones.getValue("a").c.setMuted("b", true) // a guest mutes another guest
        phones.getValue("h").c.setMuted("c", true) // the host mutes a guest: the others must still hear them
        runCurrent()
        assertTrue(phones.getValue("a").rider("b").muted)
        assertFalse(phones.getValue("c").rider("b").muted)
        val heard = talkRound()
        assertEquals(setOf("h", "c"), heard["a"])
        assertEquals(setOf("a", "b"), heard["h"])
        assertEquals(setOf("h", "a", "c"), heard["b"])
        assertEquals(setOf("h", "a", "b"), heard["c"])

        phones.getValue("a").c.setMuted("b", false); phones.getValue("h").c.setMuted("c", false)
        runCurrent()
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun ownMic_mutedAndUnmuted() = runTest {
        group()
        start("h")
        for (p in listOf("h", "a")) {
            val me = phones.getValue(p)
            me.c.setMicMuted(true); runCurrent()
            assertTrue(me.c.ui.value.micMuted)
            val heard = talkRound()
            assertEquals("still hears the others", phones.keys - p, heard[p])
            for (o in phones.keys - p) assertEquals("heard by $o", phones.keys - o - p, heard[o])
            me.c.setMicMuted(false); runCurrent()
            assertEveryoneHearsEveryone(talkRound())
        }
    }

    @Test
    fun ownMic_isOnAgainForTheNextRide() = runTest {
        group(listOf("a"))
        start("h")
        phones.getValue("a").c.setMicMuted(true); runCurrent()
        phones.getValue("h").c.hangUp(); runCurrent()
        start("h")
        assertFalse(phones.getValue("a").c.ui.value.micMuted)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun mute_endsWithTheRide() = runTest {
        group(listOf("a"))
        start("h")
        phones.getValue("h").c.setMuted("a", true); runCurrent()
        phones.getValue("h").c.hangUp(); runCurrent()
        start("h")
        assertFalse(phones.getValue("h").rider("a").muted)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun guestHangsUp_theRestRideOn_andTheyCanComeBack() = runTest {
        group()
        start("h")
        phones.getValue("a").c.hangUp(); runCurrent()
        assertEquals(State.Idle, phones.getValue("a").state)
        assertEveryoneHearsEveryone(talkRound(), setOf("h", "b", "c"))
        assertEquals(RiderLink.Linked, phones.getValue("b").rider("a").link)

        start("a")
        assertEquals(State.Live, phones.getValue("a").state)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun hostHangsUp_endsForEveryone() = runTest {
        group()
        start("a")
        phones.getValue("h").c.hangUp(); runCurrent()
        for (p in phones.values) assertEquals(p.id, State.Idle, p.state)
    }

    @Test
    fun lastGuestHangsUp_endsTheRide() = runTest {
        group(listOf("a", "b"))
        start("h")
        phones.getValue("a").c.hangUp(); runCurrent()
        phones.getValue("b").c.hangUp(); runCurrent()
        assertEquals(State.Idle, phones.getValue("h").state)
    }

    @Test
    fun oneGuestDropsOut_othersRideOn_andTheyAreBackWhenRelinked() = runTest {
        group()
        start("h")
        cut("h", "a")
        assertEquals(State.Reconnecting, phones.getValue("a").state)
        assertEquals(State.Live, phones.getValue("h").state)
        assertEveryoneHearsEveryone(talkRound(), setOf("h", "b", "c"))
        link("h", "a")
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun riderAddedMidRide_joinsByThemselves() = runTest {
        group(linkNow = listOf("a", "b"))
        start("h")
        link("h", "c")
        assertEquals(State.Live, phones.getValue("c").state)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun pair_theGuestAddsAThirdMidRide_andBecomesTheHost() = runTest {
        group(listOf("a"))
        start("h")
        val a = phones.getValue("a")
        assertTrue(a.c.ui.value.canAddRider)
        val ride = a.c.liveRideId
        a.group = listOf("h", "c")
        phones["c"] = Phone("c", this, listOf("a"))
        cut("h", "a")
        link("a", "h")
        link("a", "c")
        assertTrue(a.c.ui.value.hosting)
        assertEquals("the same ride goes on", ride, phones.getValue("h").c.liveRideId)
        assertFalse("now a guest in a group", phones.getValue("h").c.ui.value.canAddRider)
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun savingAnotherGuest_onlyTheyAreTold() = runTest {
        group()
        start("h")
        val (a, b, c) = listOf("a", "b", "c").map(phones::getValue)
        a.save("b"); runCurrent()
        assertTrue(b.rider("a").savedYou)
        assertFalse(a.rider("b").savedYou)
        assertFalse(c.rider("a").savedYou)
        b.save("a"); runCurrent()
        assertTrue(a.rider("b").savedYou)
    }

    @Test
    fun savingSomeoneWhoHadSavedYouBefore_bothKnow() = runTest {
        group()
        phones.getValue("b").saved += "a"
        phones.getValue("a").save("b"); runCurrent()
        assertTrue(phones.getValue("a").rider("b").savedYou)
        assertTrue(phones.getValue("b").rider("a").savedYou)
    }

    @Test
    fun save_inSomeoneElsesName_isNotPassedOn() = runTest {
        group()
        phones.getValue("h").c.remote("a", Msg.Save("c", "b")); runCurrent()
        assertFalse(phones.getValue("b").rider("c").savedYou)
    }

    @Test
    fun hungUpWhileOutOfRange_isNotPulledBackIn() = runTest {
        group()
        start("h")
        cut("h", "a")
        phones.getValue("a").c.hangUp(); runCurrent()
        link("h", "a")
        assertEquals(State.Idle, phones.getValue("a").state)
        assertEquals(State.Live, phones.getValue("h").state)
        assertEquals(RiderLink.Linked, phones.getValue("h").rider("a").link)
    }

    @Test
    fun hostOnAPhoneCall_guestsKeepTalking() = runTest {
        group()
        start("h")
        phones.getValue("h").c.realCallAnswered(); runCurrent()
        assertEquals(RiderLink.OnHold, phones.getValue("a").rider("h").link)
        assertEveryoneHearsEveryone(talkRound(), setOf("a", "b", "c"))
        phones.getValue("h").c.realCallEnded(); runCurrent()
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun guestOnAPhoneCall_restKeepTalking() = runTest {
        group()
        start("h")
        phones.getValue("a").c.realCallAnswered(); runCurrent()
        assertEquals(RiderLink.OnHold, phones.getValue("c").rider("a").link)
        assertEveryoneHearsEveryone(talkRound(), setOf("h", "b", "c"))
        phones.getValue("a").c.realCallEnded(); runCurrent()
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun pair_holdEndedWhileUnlinked_audioComesBack() = runTest {
        group(listOf("a"))
        start("h")
        phones.getValue("a").c.realCallAnswered(); runCurrent()
        assertFalse(phones.getValue("h").audioOn)
        cut("h", "a")
        phones.getValue("a").c.realCallEnded(); runCurrent()
        link("h", "a")
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun hostStartsANewRide_whileAGuestStillHoldsTheOldOne() = runTest {
        group(listOf("a", "b"))
        start("h")
        cut("h", "a")
        phones.getValue("h").c.hangUp(); runCurrent()
        start("b")
        link("h", "a")
        assertEveryoneHearsEveryone(talkRound())
    }

    @Test
    fun riderRemoved_restRideOn() = runTest {
        group()
        start("h")
        phones.getValue("h").c.riderGone("a"); runCurrent()
        assertEquals(State.Live, phones.getValue("h").state)
        assertEquals(setOf("b", "c"), talkRound()["h"])
    }
}
