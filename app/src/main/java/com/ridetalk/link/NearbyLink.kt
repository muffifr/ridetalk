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
import com.ridetalk.pairing.EndpointInfo
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.pairing.Partner

/**
 * The offline link between the two phones, over Google Nearby Connections
 * (Bluetooth to find each other, then Wi-Fi Direct or hotspot when it can: see docs/latency.md).
 *
 * Three modes, one at a time:
 * - **Pairing** ([startPairing]): both phones announce themselves on a separate service id and list
 *   who they see. Nothing connects; each rider confirms the 4-digit code on their own screen.
 * - **Armed** ([arm]): both phones look only for their stored partner, connect as soon as they see
 *   each other, and stay connected. If the link drops they search again and reconnect by themselves,
 *   retrying every [RETRY_MS].
 *
 * Nearby sometimes goes quiet: a request whose answer never comes, or a search that stops reporting
 * phones. So a connect attempt gives up after [CONNECT_TIMEOUT_MS], and a search that has found nothing
 * for [REFRESH_MS] starts over.
 * - **Free** ([listen]): not linked to anyone. The phone only announces itself, marked free, and accepts
 *   the first saved partner that asks; it then stays linked to that partner as if armed for it.
 *
 * In every mode a saved partner ([savedPartner]) that asks while this phone isn't linked is accepted,
 * so either rider can connect to any of their saved partners at will.
 *
 * Every message, audio included, is its own BYTES payload (no STREAM payloads: they add delay).
 * All callbacks arrive on the main thread.
 */
class NearbyLink(context: Context, private val myDeviceId: String) {

    private val client = Nearby.getConnectionsClient(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())

    /** Every decoded message from the partner, audio included. */
    var onMsg: (Msg) -> Unit = {}
    var onLinkUp: () -> Unit = {}
    var onLinkDown: () -> Unit = {}
    /** Diagnostics for the log screen. */
    var onLog: (String) -> Unit = {}
    /** Nearby refused to search or announce: a short reason for the screen. */
    var onError: (String) -> Unit = {}

    private var myName = "Rider"
    private var myPic = ProfilePic()
    /** The partner announced a new name or picture: the caller stores it. */
    var onPartnerInfo: (Partner) -> Unit = {}
    private var partner: Partner? = null
    /** Looks up a saved partner by device id: only they may connect. */
    var savedPartner: (String) -> Partner? = { null }
    /** A saved partner other than the armed one connected (or any, while free): the caller makes it current. */
    var onJoined: (Partner) -> Unit = {}
    private var free = false
    /** Who is asking to connect, by endpoint, until the link is up. */
    private val incoming = HashMap<String, Partner>()
    private var pairing: ((List<Partner>) -> Unit)? = null
    private val pairFound = LinkedHashMap<String, Partner>()

    /** Partner's endpoint id while we can see it (armed). */
    private var partnerEndpoint: String? = null
    /** A connection is being set up (our request, or theirs that we accepted); the endpoint, or null. */
    private var connectingTo: String? = null
    private val connecting: Boolean get() = connectingTo != null
    /** When this search started, to log how long linking took. */
    private var searchSince = 0L
    @Volatile private var connected: String? = null
    private var searching = false

    // ---- pairing ----

    /** Lists RideTalk phones that are also on their pairing screen. [onFound] gets the full list each time. */
    fun startPairing(name: String, pic: ProfilePic, onFound: (List<Partner>) -> Unit) {
        stop()
        myName = name
        myPic = pic
        pairing = onFound
        pairFound.clear()
        onFound(emptyList())
        pairSearch.run()
        onLog("Pairing: searching")
    }

    /** Tried again after a failure, so switching Bluetooth on with the pairing screen open is enough. */
    private val pairSearch: Runnable = Runnable {
        if (pairing == null) return@Runnable
        client.startAdvertising(EndpointInfo.format(myDeviceId, myName, myPic), PAIR_SERVICE, refuseAll, advertising())
            .addOnFailureListener { pairFail("Pairing: can't announce this phone", it) }
        client.startDiscovery(PAIR_SERVICE, pairDiscovery, discovery())
            .addOnFailureListener { pairFail("Pairing: can't search", it) }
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

    /** Look for [p] and keep a link to it up until [stop]. */
    fun arm(p: Partner, name: String, pic: ProfilePic) {
        if (partner?.deviceId == p.deviceId && myName == name && myPic == pic && pairing == null && (searching || connected != null)) {
            partner = p
            return
        }
        stop()
        partner = p
        myName = name
        myPic = pic
        onLog("Looking for ${p.name}")
        search()
    }

    val isUp: Boolean get() = connected != null

    /** The partner the link is up with, or null. */
    val linkedId: String? get() = if (connected != null) partner?.deviceId else null

    /** Not linked to anyone: announce this phone as free and wait for a saved partner to connect. */
    fun listen(name: String, pic: ProfilePic) {
        if (free && myName == name && myPic == pic && pairing == null) return
        stop()
        myName = name
        myPic = pic
        free = true
        onLog("Free: waiting for a partner to connect")
        search()
    }

    /** Sends one message to the partner, if linked. Safe from any thread. */
    fun send(m: Msg) {
        val id = connected
        if (id == null) {
            if (m !is Msg.Audio) onLog("Not linked: couldn't send $m")
            return
        }
        val sent = client.sendPayload(id, Payload.fromBytes(Protocol.encode(m)))
        // No listener per voice frame: there are 100 a second and a lost one is not reported.
        if (m !is Msg.Audio) sent.addOnFailureListener { onLog("Send failed for $m: ${it.message}") }
    }

    /** Armed: announce and look for the partner. Free: only announce, marked free. */
    private fun search() {
        if (searching || (partner == null && !free)) return
        searching = true
        if (searchSince == 0L) searchSince = android.os.SystemClock.elapsedRealtime()
        client.startAdvertising(EndpointInfo.format(myDeviceId, myName, myPic, free = free), RIDE_SERVICE, lifecycle, advertising())
            .addOnFailureListener { fail("Can't announce this phone", it) }
        if (!free) {
            client.startDiscovery(RIDE_SERVICE, rideDiscovery, discovery())
                .addOnFailureListener { fail("Can't search for partner", it) }
        }
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, REFRESH_MS)
    }

    private fun stopSearching() {
        main.removeCallbacks(refresh)
        main.removeCallbacks(refreshAgain)
        if (!searching) return
        searching = false
        client.stopAdvertising()
        client.stopDiscovery()
    }

    /** Stops and starts the search again: Nearby's discovery can go stale and stop reporting the partner. */
    private fun restartSearch() {
        if (connected != null) return
        stopSearching()
        partnerEndpoint = null
        search()
    }

    private val refresh: Runnable = Runnable {
        if (connected != null || !searching) return@Runnable
        if (connecting) {
            main.postDelayed(refreshAgain, REFRESH_MS)
            return@Runnable
        }
        onLog(if (free) "Free: announcing this phone again" else "Still looking for ${partner?.name}: starting the search again")
        restartSearch()
    }
    private val refreshAgain: Runnable = Runnable { refresh.run() }

    /** A connection that hasn't come up in time: drop it and start over. */
    private val connectTimeout = Runnable {
        val ep = connectingTo ?: return@Runnable
        if (connected != null) return@Runnable
        onLog("Connecting took too long; starting over")
        connectingTo = null
        incoming.remove(ep)
        client.disconnectFromEndpoint(ep)
        restartSearch()
    }

    private fun startConnecting(ep: String) {
        connectingTo = ep
        main.removeCallbacks(connectTimeout)
        main.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
    }

    private fun doneConnecting() {
        connectingTo = null
        main.removeCallbacks(connectTimeout)
    }

    private val rideDiscovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val p = EndpointInfo.parse(info.endpointName) ?: return
            if (p.deviceId != partner?.deviceId) return
            partnerEndpoint = endpointId
            noteInfo(p)
            onLog("Found ${p.name}")
            // A free phone never asks, so ask at once.
            requestIfMine(force = EndpointInfo.isFree(info.endpointName))
            // If the partner hasn't asked within a few seconds (it may not see us), ask ourselves.
            main.removeCallbacks(fallback)
            main.postDelayed(fallback, FALLBACK_MS)
        }

        override fun onEndpointLost(endpointId: String) {
            if (endpointId == partnerEndpoint) partnerEndpoint = null
        }
    }

    /** Keeps the partner's name and picture current: either rider can change theirs after pairing. */
    private fun noteInfo(p: Partner) {
        val old = partner ?: return
        if (p.name == old.name && p.pic == old.pic) return
        partner = old.copy(name = p.name, pic = p.pic)
        onPartnerInfo(partner!!)
    }

    private val fallback = Runnable { requestIfMine(force = true) }

    private fun requestIfMine(force: Boolean = false) {
        val p = partner ?: return
        val ep = partnerEndpoint ?: return
        if (connected != null || connecting) return
        if (!force && !EndpointInfo.iRequest(myDeviceId, p.deviceId)) return // the partner asks; we accept
        startConnecting(ep)
        onLog("Asking ${p.name} to connect")
        client.requestConnection(EndpointInfo.format(myDeviceId, myName, myPic), ep, lifecycle)
            .addOnFailureListener {
                // Both asked at once and theirs is being set up on this endpoint: leave it alone.
                // Its result, or connectTimeout, decides what happens next.
                if (ep in incoming) return@addOnFailureListener
                if (connectingTo == ep) doneConnecting()
                val code = (it as? com.google.android.gms.common.api.ApiException)?.statusCode
                if (code == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) {
                    // Nearby still holds an old connection we don't use: drop it, or every new try fails.
                    if (connected == ep) return@addOnFailureListener
                    client.disconnectFromEndpoint(ep)
                }
                onLog("Connect failed (${code?.let { c -> ConnectionsStatusCodes.getStatusCodeString(c) } ?: it.message}); retrying")
                retryLater()
            }
    }

    private fun retryLater() {
        main.removeCallbacks(retry)
        main.postDelayed(retry, RETRY_MS)
    }

    private val retry = Runnable {
        if (partner == null || connected != null) return@Runnable
        // The partner's endpoint may be stale after a failure: search afresh if we lost sight of it.
        if (partnerEndpoint == null) restartSearch() else requestIfMine(force = true)
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val p = EndpointInfo.parse(info.endpointName)
            val known = p?.takeIf { it.deviceId == partner?.deviceId || savedPartner(it.deviceId) != null }
            if (known != null && connected == null) {
                incoming[endpointId] = known
                // Our own request to this phone (if any) is now the same connection; don't ask again meanwhile.
                startConnecting(endpointId)
                client.acceptConnection(endpointId, payloads)
            } else {
                client.rejectConnection(endpointId)
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (connectingTo == endpointId) doneConnecting()
            val who = incoming.remove(endpointId)
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                if (connected != null || who == null) {
                    // Two saved partners asked at once: keep the first. Or a late answer to a request we
                    // dropped (stop, connectTimeout): nobody would know whose link this is.
                    client.disconnectFromEndpoint(endpointId)
                    return
                }
                if (who.deviceId != partner?.deviceId) {
                    // A saved partner connected to us: they become the one this phone stays linked to.
                    partner = who
                    onJoined(who)
                } else {
                    noteInfo(who)
                }
                free = false
                connected = endpointId
                // Another partner's request may still be pending: left set, it would block every reconnect.
                doneConnecting()
                // A point-to-point link carries one partner; searching on would only slow it down.
                stopSearching()
                main.removeCallbacks(retry)
                main.removeCallbacks(fallback)
                val took = if (searchSince > 0) (android.os.SystemClock.elapsedRealtime() - searchSince) / 100 / 10.0 else null
                searchSince = 0L
                onLog("Linked to ${partner?.name}" + (took?.let { " after $it s" } ?: ""))
                onLinkUp()
            } else {
                onLog("Link refused (${ConnectionsStatusCodes.getStatusCodeString(result.status.statusCode)}); retrying")
                retryLater()
            }
        }

        /** Nearby moves the link to Wi-Fi when it can; the Test log shows which one carries the voice. */
        override fun onBandwidthChanged(endpointId: String, info: BandwidthInfo) {
            val q = when (info.quality) {
                3 /* BandwidthInfo.Quality.HIGH */ -> "fast (Wi-Fi): lowest delay"
                2 /* MEDIUM */ -> "medium (Bluetooth): more delay, keep Wi-Fi on"
                1 /* LOW */ -> "slow (Bluetooth LE): most delay, keep Wi-Fi and Bluetooth on"
                else -> "unknown"
            }
            onLog("Link speed: $q")
        }

        override fun onDisconnected(endpointId: String) {
            if (endpointId != connected) return
            connected = null
            partnerEndpoint = null
            onLog("Link lost")
            onLinkDown()
            if (partner != null) search()
        }
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            Protocol.decode(bytes)?.let(onMsg)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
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

    /** Ends pairing or the armed link. */
    fun stop() {
        main.removeCallbacks(pairSearch)
        main.removeCallbacks(retry)
        main.removeCallbacks(fallback)
        main.removeCallbacks(refresh)
        main.removeCallbacks(refreshAgain)
        doneConnecting()
        searchSince = 0L
        val wasUp = connected != null
        partner = null
        free = false
        incoming.clear()
        pairing = null
        pairFound.clear()
        partnerEndpoint = null
        connected = null
        searching = false
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        if (wasUp) onLinkDown()
    }

    private fun advertising() = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()
    private fun discovery() = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()

    companion object {
        const val RIDE_SERVICE = "com.ridetalk.intercom"
        const val PAIR_SERVICE = "com.ridetalk.pair"
        const val RETRY_MS = 2_000L
        const val PAIR_RETRY_MS = 3_000L
        /** The phone that normally waits asks itself if nothing came after this long. */
        const val FALLBACK_MS = 2_000L
        const val CONNECT_TIMEOUT_MS = 12_000L
        const val REFRESH_MS = 20_000L
    }
}
