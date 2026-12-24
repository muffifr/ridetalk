package com.ridetalk.link

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.BandwidthInfo
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.ridetalk.pairing.Announce
import com.ridetalk.pairing.EndpointInfo
import com.ridetalk.pairing.MAX_RIDERS
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.pairing.Partner
import kotlin.random.Random

/**
 * The offline links between the riders' phones, over Google Nearby Connections
 * (Bluetooth to find each other, then Wi-Fi Direct or hotspot when it can: see docs/latency.md).
 *
 * Links form a star (Strategy.P2P_STAR): one phone **hosts** and accepts the others; each **guest** is linked
 * to the host only. The phone that asks becomes the guest, so [EndpointInfo.shouldJoin] decides who asks.
 *
 * Two riders use Strategy.P2P_POINT_TO_POINT and plain 10 ms voice instead, as before group rides: on real phones
 * the star was seconds late. Nearby runs one strategy at a time and phones only see others on the same one. So a
 * phone that wants more than one rider announces a star on its own service id, and a phone that wants one rider or
 * is free looks for such a host in turns ([groupTurn]), or at once when it was just told a group is forming.
 *
 * Three modes, one at a time:
 * - **Pairing** ([startPairing]): both phones announce themselves on a separate service id and list
 *   who they see. Nothing connects; each rider confirms the 4-digit code on their own screen.
 * - **Armed** ([arm]): this phone wants a group of riders linked. It announces who it invites and looks for
 *   them; if a link drops, both sides search again and reconnect by themselves, retrying every [RETRY_MS].
 *   A host keeps announcing itself until everyone it wants is linked.
 * - **Free** ([listen]): no group wanted. The phone joins the first saved partner that invites it, or accepts
 *   one that asks, and then stays linked to them as if armed for them.
 *
 * Nearby sometimes goes quiet: a request whose answer never comes, or a search that stops reporting
 * phones. So a connect attempt gives up after [CONNECT_TIMEOUT_MS], and a search that has found nothing
 * for [REFRESH_MS] starts over.
 *
 * Every message, audio included, is its own BYTES payload (no STREAM payloads: they add delay).
 * All callbacks arrive on the main thread, and everything but [send] must be called on it.
 */
class NearbyLink(context: Context, private val myDeviceId: String) {

    private val client = Nearby.getConnectionsClient(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())

    /** Every decoded message, audio included, with the id of the linked rider it came from. */
    var onMsg: (String, Msg) -> Unit = { _, _ -> }
    /** Linked to a rider; true when this phone is the host. */
    var onLinkUp: (String, Boolean) -> Unit = { _, _ -> }
    var onLinkDown: (String) -> Unit = {}
    /** Diagnostics for the log screen. */
    var onLog: (String) -> Unit = {}
    /** Nearby refused to search or announce: a short reason for the screen; null once a search works. */
    var onError: (String?) -> Unit = {}
    /** A rider announced a new name or picture: the caller stores it. */
    var onPartnerInfo: (Partner) -> Unit = {}
    /** Looks up a saved partner by device id: only they may connect. */
    var savedPartner: (String) -> Partner? = { null }
    /** A saved partner outside the wanted group connected: the caller makes them the group. */
    var onJoined: (Partner) -> Unit = {}

    private var myName = "Rider"
    private var myPic = ProfilePic()
    /** Riders to link with, by device id. Empty while free. */
    private var wanted = LinkedHashMap<String, Partner>()
    private var free = false
    private var pairing: ((List<Partner>) -> Unit)? = null
    private val pairFound = LinkedHashMap<String, Partner>()

    /** Phones seen while searching, by endpoint. */
    private val seen = LinkedHashMap<String, Announce>()
    /** Connections being set up (our request, or theirs that we accepted), each with its timeout. */
    private val connecting = HashMap<String, Runnable>()
    /** Who each of those is, once known, and whether this phone asked (so it joins as a guest). */
    private val incoming = HashMap<String, Pair<Partner, Boolean>>()
    /** Riders linked right now, endpoint to device id. Replaced, never changed, so any thread can read it. */
    @Volatile private var links: Map<String, String> = emptyMap()
    /** The links, or the search for them, are point-to-point; otherwise a star. */
    @Volatile private var pairMode = true
    val isPair: Boolean get() = pairMode
    /** This phone, wanting one rider at most, is looking for a group's host rather than a pair. */
    private var groupTurn = false
    /** The host of the group this phone was last a guest in: they only meet on a star, so look there for longer. */
    private var groupHost: String? = null
    /** The other phone said it is about to host a group. */
    private var groupForming = false
    private val pacer = VoicePacer(android.os.SystemClock::elapsedRealtime)
    /** Voice messages not sent because a link was too slow to carry them in time. */
    val voiceSkipped: Int get() = pacer.skipped
    /** How long voice and its confirmation last took, there and back. */
    val roundTripMs: Long get() = pacer.roundTripMs
    val slow: Boolean get() = pacer.slow
    /** 10 ms frames per voice message: each message costs the radio extra, which only counts in a group. */
    val framesPerMessage: Int get() = if (pairMode) 1 else if (pacer.slow) 4 else 2
    /** This phone asked to join someone, so it is a guest and takes no other links. */
    private var guest = false
    /** When this search started, to log how long linking took. */
    private var searchSince = 0L
    private var searching = false

    // ---- pairing ----

    /**
     * Lists RideTalk phones that are also on their pairing screen. [onFound] gets the full list each time.
     * With [keepLinks] a ride goes on meanwhile; finish with [endPairing] then, not [stop].
     */
    fun startPairing(name: String, pic: ProfilePic, keepLinks: Boolean, onFound: (List<Partner>) -> Unit) {
        if (keepLinks) {
            stopSearching()
            dropPending()
        } else stop()
        myName = name
        myPic = pic
        pairing = onFound
        pairFound.clear()
        pairGroupTurn = false
        onFound(emptyList())
        pairSearch.run()
        onLog("Pairing: searching")
    }

    /** Back from pairing during a ride: the links are still there, and missing riders are looked for again. */
    fun endPairing() {
        if (pairing == null) return
        main.removeCallbacks(pairSearch)
        main.removeCallbacks(pairFlip)
        pairing = null
        pairFound.clear()
        client.stopAdvertising()
        client.stopDiscovery()
        search()
    }

    /** Tried again after a failure, so switching Bluetooth on with the pairing screen open is enough. */
    private val pairSearch: Runnable = Runnable {
        if (pairing == null) return@Runnable
        // With a ride's links up Nearby allows only their strategy; a phone without any looks for both in turns.
        val pair = if (links.isNotEmpty()) pairMode else !pairGroupTurn
        client.startAdvertising(EndpointInfo.format(myDeviceId, myName, myPic), PAIR_SERVICE, refuseAll, advertising(pair))
            .addOnFailureListener { pairFail("Pairing: can't announce this phone", it) }
        client.startDiscovery(PAIR_SERVICE, pairDiscovery, discovery(pair))
            .addOnFailureListener { pairFail("Pairing: can't search", it) }
        main.removeCallbacks(pairFlip)
        // Each turn a little different in length: two phones in the same rhythm could keep missing each other.
        if (links.isEmpty()) main.postDelayed(pairFlip, (if (pair) PAIR_TURN_MS else PAIR_GROUP_TURN_MS).let { it + Random.nextLong(it) })
    }

    private var pairGroupTurn = false
    private val pairFlip = Runnable {
        if (pairing == null) return@Runnable
        client.stopAdvertising()
        client.stopDiscovery()
        pairGroupTurn = !pairGroupTurn
        pairSearch.run()
    }

    private fun pairFail(what: String, e: Exception) {
        if (!fail(what, e) || pairing == null) return
        main.removeCallbacks(pairSearch)
        main.postDelayed(pairSearch, PAIR_RETRY_MS)
    }

    private val pairDiscovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val p = EndpointInfo.parse(info.endpointName) ?: return
            if (p.deviceId == myDeviceId) return
            pairFound[endpointId] = p
            pairing?.invoke(pairFound.values.distinctBy { it.deviceId })
        }

        // A phone that drops out is kept on the list: once its rider taps Confirm it stops announcing
        // itself, and the other rider must still be able to confirm it.
        override fun onEndpointLost(endpointId: String) {}
    }

    /** Pairing never connects, so any request is refused. */
    private val refuseAll = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            client.rejectConnection(endpointId)
        }
        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {}
        override fun onDisconnected(endpointId: String) {}
    }

    // ---- armed ----

    /** Look for the riders in [group] and keep them linked until [stop]. */
    fun arm(group: List<Partner>, name: String, pic: ProfilePic) {
        val ids = group.map { it.deviceId }.toSet()
        val going = pairing == null && !free && (searching || links.isNotEmpty())
        if (going && myName == name && myPic == pic && ids == wanted.keys) {
            wanted = group.associateByTo(LinkedHashMap()) { it.deviceId }
            return
        }
        // A pair's link can't take a third rider: that starts over as a star.
        if (going && links.isNotEmpty() && !guest && ids != wanted.keys && !(pairMode && ids.size > 1)) {
            // The host's group changed: keep the riders who stay.
            myName = name
            myPic = pic
            wanted = group.associateByTo(LinkedHashMap()) { it.deviceId }
            drop(links.values.filter { it !in ids })
            onLog("Group is now ${names()}")
            stopSearching()
            search()
            return
        }
        stop()
        wanted = group.associateByTo(LinkedHashMap()) { it.deviceId }
        myName = name
        myPic = pic
        groupTurn = backToGroup()
        onLog("Looking for ${names()}")
        search()
    }

    private fun names() = wanted.values.joinToString { it.name }

    /** The others link to this phone. */
    val isHost: Boolean get() = !guest

    val isUp: Boolean get() = links.isNotEmpty()

    /** Device ids of the riders this phone wants linked. */
    val wantedIds: Set<String> get() = wanted.keys

    /** Device ids of the riders linked right now. */
    val linkedIds: Set<String> get() = links.values.toSet()

    /** Not linked to anyone: wait for a saved partner to invite this phone or connect to it. */
    fun listen(name: String, pic: ProfilePic) {
        if (free && myName == name && myPic == pic && pairing == null) return
        stop()
        myName = name
        myPic = pic
        free = true
        onLog("Free: waiting for a partner to connect")
        search()
    }

    /** Sends one message to the riders in [to] that are linked. Safe from any thread. */
    fun send(to: Collection<String>, m: Msg) {
        val eps = links.filterValues { it in to }.keys.toList()
        if (eps.isEmpty()) {
            if (m !is Msg.Audio) onLog("Not linked: couldn't send $m")
            return
        }
        if (m is Msg.Audio) {
            // No failure listener: there are 100 a second and a lost one is not reported.
            if (pairMode) {
                eps.forEach { pacer.maySend(it, m, always = true) }
                client.sendPayload(eps, Payload.fromBytes(Protocol.encode(m)))
                return
            }
            val (packed, raw) = eps.filter { pacer.maySend(it, m) }.partition(pacer::confirms)
            if (packed.isNotEmpty()) client.sendPayload(packed, Payload.fromBytes(Protocol.encodePacked(m)))
            if (raw.isNotEmpty()) client.sendPayload(raw, Payload.fromBytes(Protocol.encode(m)))
            return
        }
        client.sendPayload(eps, Payload.fromBytes(Protocol.encode(m)))
            .addOnFailureListener { onLog("Send failed for $m: ${it.message}") }
    }

    /** Tells these riders this phone lets go of them; [drop] or [stop] follows a moment later. */
    fun sayBye(ids: Collection<String>) {
        send(ids, Msg.Bye())
        // They let go at once, and that must not make this phone look for them again.
        if (ids.containsAll(wanted.keys)) wanted = LinkedHashMap()
    }

    /** Wants just the host of the group it was in. */
    private fun backToGroup() = groupHost != null && wanted.keys.singleOrNull() == groupHost

    /** Lets go of these riders' links; the others stay. */
    fun drop(ids: Collection<String>) {
        for ((ep, id) in links) if (id in ids) {
            client.disconnectFromEndpoint(ep)
            unlinked(ep, id)
        }
    }

    /** Announce this phone and, until someone is linked, look for others too. A guest does neither. */
    private fun search() {
        if (searching || pairing != null || guest || (wanted.isEmpty() && !free)) return
        if (links.isNotEmpty() && links.values.containsAll(wanted.keys)) return
        searching = true
        if (searchSince == 0L) searchSince = android.os.SystemClock.elapsedRealtime()
        if (links.isEmpty()) pairMode = wanted.size <= 1 && !groupTurn
        val service = if (pairMode) RIDE_SERVICE else GROUP_SERVICE
        // Only a host announces a star: two riders who both look for one must not end up linked as one.
        val seeking = !pairMode && wanted.size <= 1
        if (!seeking) {
            val info = EndpointInfo.announce(myDeviceId, myName, myPic, wanted.keys, linked = links.isNotEmpty())
            client.startAdvertising(info, service, lifecycle, advertising(pairMode))
                .addOnFailureListener { if (fail("Can't announce this phone", it) && links.isNotEmpty()) announceAgainIn(ANNOUNCE_RETRY_MS) }
        }
        // A host with a rider linked only waits for the rest: searching would slow the voice down.
        if (links.isNotEmpty()) return announceAgainIn(ANNOUNCE_AGAIN_MS)
        client.startDiscovery(service, rideDiscovery, discovery(pairMode, lowPower = free))
            .addOnSuccessListener { onError(null) }
            .addOnFailureListener { fail("Can't search for partners", it) }
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, if (seeking && !backToGroup()) GROUP_TURN_MS else REFRESH_MS)
    }

    /** Announcing can fail or go stale too, and a missing rider must still find the way back into the ride. */
    private val announceAgain: Runnable = Runnable {
        if (links.isEmpty() || !searching) return@Runnable
        if (connecting.isNotEmpty()) return@Runnable announceAgainIn(ANNOUNCE_RETRY_MS)
        stopSearching()
        search()
    }

    private fun announceAgainIn(ms: Long) {
        main.removeCallbacks(announceAgain)
        main.postDelayed(announceAgain, ms)
    }

    private fun stopSearching() {
        main.removeCallbacks(announceAgain)
        main.removeCallbacks(refresh)
        main.removeCallbacks(fallback)
        main.removeCallbacks(retry)
        seen.clear()
        if (!searching) return
        searching = false
        client.stopAdvertising()
        client.stopDiscovery()
    }

    /** Stops and starts the search again: Nearby's discovery can go stale and stop reporting phones. */
    private fun restartSearch() {
        if (links.isNotEmpty()) return
        stopSearching()
        search()
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (links.isNotEmpty() || !searching) return
            if (connecting.isNotEmpty()) {
                main.postDelayed(this, REFRESH_MS)
                return
            }
            if (!free && !groupTurn) onLog("Still looking for ${names()}: starting the search again")
            groupTurn = wanted.size <= 1 && !groupTurn
            restartSearch()
        }
    }

    /** Gives a connection [CONNECT_TIMEOUT_MS] to come up, then drops it and starts over. */
    private fun startConnecting(ep: String) {
        doneConnecting(ep)
        val timeout = Runnable {
            connecting.remove(ep)
            incoming.remove(ep)
            onLog("Connecting took too long; starting over")
            client.disconnectFromEndpoint(ep)
            restartSearch()
        }
        connecting[ep] = timeout
        main.postDelayed(timeout, CONNECT_TIMEOUT_MS)
    }

    private fun doneConnecting(ep: String) {
        connecting.remove(ep)?.let(main::removeCallbacks)
    }

    private val rideDiscovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val a = EndpointInfo.parseAnnounce(info.endpointName) ?: return
            val id = a.partner.deviceId
            if (id !in wanted && savedPartner(id) == null) return
            seen.values.removeAll { it.partner.deviceId == id }
            seen[endpointId] = a
            noteInfo(a.partner)
            if (id in wanted) onLog("Found ${a.partner.name}")
            // A free phone leaves it to us, so ask at once.
            ask(anyway = a.free)
            // If the other phone hasn't asked within a few seconds (it may not see us), ask ourselves.
            main.removeCallbacks(fallback)
            main.postDelayed(fallback, FALLBACK_MS)
        }

        override fun onEndpointLost(endpointId: String) {
            seen.remove(endpointId)
        }
    }

    /** Keeps a rider's name and picture current: they can change them after pairing. */
    private fun noteInfo(p: Partner) {
        val old = wanted[p.deviceId] ?: return
        if (p == old) return
        wanted[p.deviceId] = p
        onPartnerInfo(p)
    }

    private val fallback = Runnable { ask(anyway = true) }

    /** Asks to join a phone in sight if it's for us to ask; with [anyway], also when a pair could wait for them. */
    private fun ask(anyway: Boolean) {
        if (links.isNotEmpty() || connecting.isNotEmpty() || !searching) return
        val (ep, a) = seen.entries.firstOrNull { EndpointInfo.shouldJoin(myDeviceId, wanted.keys, it.value) }
            ?: seen.entries.firstOrNull { anyway && EndpointInfo.mayAsk(myDeviceId, wanted.keys, it.value) }
            ?: return
        startConnecting(ep)
        onLog("Asking ${a.partner.name} to connect")
        client.requestConnection(EndpointInfo.format(myDeviceId, myName, myPic), ep, lifecycle)
            .addOnFailureListener {
                // Both asked at once and theirs is being set up on this endpoint: leave it alone.
                // Its result, or its timeout, decides what happens next.
                if (ep in incoming) return@addOnFailureListener
                val code = (it as? com.google.android.gms.common.api.ApiException)?.statusCode
                if (code == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) {
                    // Nearby still holds an old connection we don't use: drop it, or every new try fails.
                    if (ep in links) return@addOnFailureListener
                    client.disconnectFromEndpoint(ep)
                }
                doneConnecting(ep)
                onLog("Connect failed (${code?.let { c -> ConnectionsStatusCodes.getStatusCodeString(c) } ?: it.message}); retrying")
                retryLater()
            }
    }

    private fun retryLater() {
        main.removeCallbacks(retry)
        main.postDelayed(retry, RETRY_MS)
    }

    private val retry = Runnable {
        if (links.isNotEmpty() || !searching) return@Runnable
        // The other phone's endpoint may be stale after a failure: search afresh if we lost sight of it.
        if (seen.isEmpty()) restartSearch() else ask(anyway = true)
    }

    /** Whether [id] may link to this phone now. */
    private fun welcome(id: String): Boolean = when {
        guest -> false
        links.isNotEmpty() -> id in wanted && id !in links.values && links.size < MAX_RIDERS - 1
        else -> id in wanted || (wanted.size <= 1 && savedPartner(id) != null)
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // On our own request too: the info is the other phone's either way.
            val p = EndpointInfo.parse(info.endpointName)
            if (p != null && welcome(p.deviceId)) {
                incoming[endpointId] = p to !info.isIncomingConnection
                // Our own request to this phone (if any) is now the same connection; don't ask again meanwhile.
                startConnecting(endpointId)
                client.acceptConnection(endpointId, payloads)
            } else {
                doneConnecting(endpointId)
                client.rejectConnection(endpointId)
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            doneConnecting(endpointId)
            val (who, joining) = incoming.remove(endpointId) ?: (null to false)
            if (result.status.statusCode != ConnectionsStatusCodes.STATUS_OK) {
                onLog("Link refused (${ConnectionsStatusCodes.getStatusCodeString(result.status.statusCode)}); retrying")
                retryLater()
                return
            }
            // Someone else may have linked while this one was being set up; a guest can't also host.
            if (who == null || !welcome(who.deviceId) || (joining && links.isNotEmpty())) {
                client.disconnectFromEndpoint(endpointId)
                return
            }
            linked(endpointId, who, joining)
        }

        /** Nearby moves the link to Wi-Fi when it can; the Test log shows which one carries the voice. */
        override fun onBandwidthChanged(endpointId: String, info: BandwidthInfo) {
            val q = when (info.quality) {
                3 /* BandwidthInfo.Quality.HIGH */ -> "fast (Wi-Fi): lowest delay"
                2 /* MEDIUM */ -> "medium (Bluetooth): more delay, keep Wi-Fi on"
                1 /* LOW */ -> "slow (Bluetooth LE): most delay, keep Wi-Fi and Bluetooth on"
                else -> "unknown"
            }
            onLog("Link speed${links[endpointId]?.let { id -> " to ${wanted[id]?.name}" } ?: ""}: $q")
        }

        override fun onDisconnected(endpointId: String) {
            val id = links[endpointId] ?: return
            onLog("Link to ${wanted[id]?.name ?: "a rider"} lost")
            unlinked(endpointId, id)
            // Announce again, now that someone is missing. The ride matters more than pairing someone new.
            if (pairing != null) {
                endPairing()
                onError("The link to the ride dropped, so pairing stopped while the phones find each other. Go back and try again.")
            }
            stopSearching()
            search()
        }
    }

    private fun linked(ep: String, who: Partner, joining: Boolean) {
        guest = joining
        groupHost = who.deviceId.takeIf { joining && !pairMode }
        // Left behind, another rider's pending request would hold up every reconnect.
        if (joining) dropPending()
        val group = who.deviceId in wanted
        // A guest is linked to the host alone; a saved partner from outside the group replaces it.
        if (joining || !group) wanted = linkedMapOf(who.deviceId to (wanted[who.deviceId] ?: who))
        if (group) noteInfo(who)
        if (joining || !group) onJoined(who)
        free = false
        links = links + (ep to who.deviceId)
        val took = if (searchSince > 0) (android.os.SystemClock.elapsedRealtime() - searchSince) / 100 / 10.0 else null
        searchSince = 0L
        onLog((if (pairMode) "Two-phone link: " else "Group link: ") + "Linked to ${who.name}" + (took?.let { " after $it s" } ?: "") + if (joining) ", who hosts" else "")
        stopSearching()
        search() // a host still missing riders announces on; otherwise this does nothing
        onLinkUp(who.deviceId, !joining)
    }

    private fun unlinked(ep: String, id: String) {
        links = links - ep
        pacer.forget(ep)
        // Back to the group first, when that's where the other phone will be.
        groupTurn = groupForming || (guest && !pairMode)
        groupForming = false
        guest = false
        onLinkDown(id)
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            val from = links[endpointId] ?: return
            val m = Protocol.decode(bytes) ?: return
            if (m is Msg.Heard) return pacer.heard(endpointId, m)
            // From a pair's partner, or from the only guest left in a group. A host sends its group these all the time.
            if (m is Msg.Riders && (pairMode || !guest) && m.riders.size > 1) groupForming = true
            if (m is Msg.Audio && pacer.received(endpointId, m)) {
                main.postDelayed({ confirmVoice(endpointId) }, if (pairMode) VoicePacer.PAIR_CONFIRM_MS else VoicePacer.CONFIRM_MS)
            }
            onMsg(from, m)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private fun confirmVoice(ep: String) {
        pacer.confirmation(ep)?.let { client.sendPayload(ep, Payload.fromBytes(Protocol.encode(it))) }
    }

    /** False when nothing is wrong after all. */
    private fun fail(what: String, e: Exception): Boolean {
        val code = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
        // Already searching / announcing is fine: it's the state we want.
        if (code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING || code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) return false
        val name = code?.let { ConnectionsStatusCodes.getStatusCodeString(it) } ?: e.javaClass.simpleName
        onLog("$what: $name (${e.message})")
        onError(explain(code, name))
        return true
    }

    private fun explain(@Suppress("UNUSED_PARAMETER") code: Int?, name: String): String = when {
        name.contains("PERMISSION", ignoreCase = true) ->
            "Android blocked the search: a permission is missing ($name). Open App permissions and allow Nearby devices, Location and Phone."
        else -> "Can't search for the other phone ($name). Check Bluetooth, Wi-Fi and Location are on and Google Play services is up to date."
    }

    /** Forgets connections being set up; one that still comes up is dropped, since nobody knows whose it is. */
    private fun dropPending() {
        connecting.values.forEach(main::removeCallbacks)
        connecting.clear()
        incoming.clear()
    }

    /** Ends pairing and every link. */
    fun stop() {
        main.removeCallbacks(pairSearch)
        main.removeCallbacks(pairFlip)
        groupTurn = false
        groupForming = false
        stopSearching()
        dropPending()
        searchSince = 0L
        wanted = LinkedHashMap()
        free = false
        guest = false
        pairing = null
        pairFound.clear()
        val were = links.values
        links.keys.forEach(pacer::forget)
        links = emptyMap()
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        were.forEach(onLinkDown)
    }

    private fun strategy(pair: Boolean) = if (pair) Strategy.P2P_POINT_TO_POINT else Strategy.P2P_STAR
    private fun advertising(pair: Boolean) = AdvertisingOptions.Builder().setStrategy(strategy(pair)).build()
    private fun discovery(pair: Boolean, lowPower: Boolean = false) =
        DiscoveryOptions.Builder().setStrategy(strategy(pair)).setLowPower(lowPower).build()

    companion object {
        const val RIDE_SERVICE = "com.ridetalk.intercom"
        const val GROUP_SERVICE = "com.ridetalk.group"
        const val PAIR_SERVICE = "com.ridetalk.pair"
        const val RETRY_MS = 2_000L
        const val PAIR_RETRY_MS = 3_000L
        /** The phone that normally waits asks itself if nothing came after this long. */
        const val FALLBACK_MS = 2_000L
        const val CONNECT_TIMEOUT_MS = 12_000L
        const val REFRESH_MS = 20_000L
        const val ANNOUNCE_AGAIN_MS = 60_000L
        const val ANNOUNCE_RETRY_MS = 5_000L
        /** Shorter than [REFRESH_MS], so two phones that look for each other always meet as a pair. */
        const val GROUP_TURN_MS = 8_000L
        /** Turns on the pairing screen last this long up to twice as long. */
        const val PAIR_TURN_MS = 10_000L
        const val PAIR_GROUP_TURN_MS = 5_000L
    }
}
