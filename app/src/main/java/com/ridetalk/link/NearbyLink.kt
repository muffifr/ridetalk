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
    private var connecting = false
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
        val info = EndpointInfo.format(myDeviceId, name, pic)
        client.startAdvertising(info, PAIR_SERVICE, refuseAll, advertising())
            .addOnFailureListener { fail("Pairing: can't announce this phone", it) }
        client.startDiscovery(PAIR_SERVICE, pairDiscovery, discovery())
            .addOnFailureListener { fail("Pairing: can't search", it) }
        onLog("Pairing: searching")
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
        searching = true
        client.startAdvertising(EndpointInfo.format(myDeviceId, name, pic, free = true), RIDE_SERVICE, lifecycle, advertising())
            .addOnFailureListener { fail("Can't announce this phone", it) }
        onLog("Free: waiting for a partner to connect")
    }

    /** Sends one message to the partner, if linked. Safe from any thread. */
    fun send(m: Msg) {
        val id = connected
        if (id == null) {
            if (m !is Msg.Audio) onLog("Not linked: couldn't send $m")
            return
        }
        client.sendPayload(id, Payload.fromBytes(Protocol.encode(m)))
            .addOnFailureListener { if (m !is Msg.Audio) onLog("Send failed for $m: ${it.message}") }
    }

    private fun search() {
        if (searching || partner == null) return
        searching = true
        val info = EndpointInfo.format(myDeviceId, myName, myPic)
        client.startAdvertising(info, RIDE_SERVICE, lifecycle, advertising())
            .addOnFailureListener { fail("Can't announce this phone", it) }
        client.startDiscovery(RIDE_SERVICE, rideDiscovery, discovery())
            .addOnFailureListener { fail("Can't search for partner", it) }
    }

    private fun stopSearching() {
        if (!searching) return
        searching = false
        client.stopAdvertising()
        client.stopDiscovery()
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
        connecting = true
        client.requestConnection(EndpointInfo.format(myDeviceId, myName, myPic), ep, lifecycle)
            .addOnFailureListener {
                connecting = false
                val code = (it as? com.google.android.gms.common.api.ApiException)?.statusCode
                if (code == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) return@addOnFailureListener
                onLog("Connect failed (${it.message}); retrying")
                retryLater()
            }
    }

    private fun retryLater() {
        main.removeCallbacks(retry)
        main.postDelayed(retry, RETRY_MS)
    }

    private val retry = Runnable {
        if (partner == null || connected != null) return@Runnable
        search()
        requestIfMine()
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val p = EndpointInfo.parse(info.endpointName)
            val known = p?.takeIf { it.deviceId == partner?.deviceId || savedPartner(it.deviceId) != null }
            if (known != null && connected == null) {
                incoming[endpointId] = known
                client.acceptConnection(endpointId, payloads)
            } else {
                client.rejectConnection(endpointId)
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            connecting = false
            val who = incoming.remove(endpointId)
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                if (connected != null) {
                    // Two saved partners asked at once: keep the first.
                    client.disconnectFromEndpoint(endpointId)
                    return
                }
                if (who != null && who.deviceId != partner?.deviceId) {
                    // A saved partner connected to us: they become the one this phone stays linked to.
                    partner = who
                    onJoined(who)
                } else if (who != null) {
                    noteInfo(who)
                }
                free = false
                connected = endpointId
                // A point-to-point link carries one partner; searching on would only slow it down.
                stopSearching()
                main.removeCallbacks(retry)
                main.removeCallbacks(fallback)
                onLog("Linked to ${partner?.name}")
                onLinkUp()
            } else {
                onLog("Link refused (${result.status.statusCode}); retrying")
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
            if (partner != null) {
                search()
                retryLater()
            }
        }
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            Protocol.decode(bytes)?.let(onMsg)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private fun fail(what: String, e: Exception) {
        val code = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
        // Already searching / announcing is fine: it's the state we want.
        if (code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING || code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) return
        val name = code?.let { ConnectionsStatusCodes.getStatusCodeString(it) } ?: e.javaClass.simpleName
        onLog("$what: $name (${e.message})")
        onError(explain(code, name))
    }

    private fun explain(@Suppress("UNUSED_PARAMETER") code: Int?, name: String): String = when {
        name.contains("PERMISSION", ignoreCase = true) ->
            "Android blocked the search: a permission is missing ($name). Open App permissions and allow Nearby devices, Location and Phone."
        else -> "Can't search for the other phone ($name). Check Bluetooth, Wi-Fi and Location are on and Google Play services is up to date."
    }

    /** Ends pairing or the armed link. */
    fun stop() {
        main.removeCallbacks(retry)
        main.removeCallbacks(fallback)
        val wasUp = connected != null
        partner = null
        free = false
        incoming.clear()
        pairing = null
        pairFound.clear()
        partnerEndpoint = null
        connecting = false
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
        const val FALLBACK_MS = 8_000L
    }
}
