package com.ridetalk.link

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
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
import com.ridetalk.pairing.Partner

/**
 * The offline link between the two phones, over Google Nearby Connections
 * (Bluetooth to find each other, then Wi-Fi Direct or hotspot when it can: see docs/latency.md).
 *
 * Two modes, never at once:
 * - **Pairing** ([startPairing]): both phones announce themselves on a separate service id and list
 *   who they see. Nothing connects; each rider confirms the 4-digit code on their own screen.
 * - **Armed** ([arm]): both phones look only for their stored partner, connect as soon as they see
 *   each other, and stay connected. If the link drops they search again and reconnect by themselves,
 *   retrying every [RETRY_MS].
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

    private var myName = "Rider"
    private var partner: Partner? = null
    private var pairing: ((List<Partner>) -> Unit)? = null
    private val pairFound = LinkedHashMap<String, Partner>()

    /** Partner's endpoint id while we can see it (armed). */
    private var partnerEndpoint: String? = null
    private var connecting = false
    @Volatile private var connected: String? = null
    private var searching = false

    // ---- pairing ----

    /** Lists RideTalk phones that are also on their pairing screen. [onFound] gets the full list each time. */
    fun startPairing(name: String, onFound: (List<Partner>) -> Unit) {
        stop()
        myName = name
        pairing = onFound
        pairFound.clear()
        onFound(emptyList())
        val info = EndpointInfo.format(myDeviceId, name)
        client.startAdvertising(info, PAIR_SERVICE, refuseAll, advertising())
            .addOnFailureListener { onLog("Pairing: can't announce this phone ($it)") }
        client.startDiscovery(PAIR_SERVICE, pairDiscovery, discovery())
            .addOnFailureListener { onLog("Pairing: can't search ($it)") }
        onLog("Pairing: searching")
    }

    private val pairDiscovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val p = EndpointInfo.parse(info.endpointName) ?: return
            if (p.deviceId == myDeviceId) return
            pairFound[endpointId] = p
            pairing?.invoke(pairFound.values.distinctBy { it.deviceId })
        }

        override fun onEndpointLost(endpointId: String) {
            if (pairFound.remove(endpointId) != null) pairing?.invoke(pairFound.values.distinctBy { it.deviceId })
        }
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
    fun arm(p: Partner, name: String) {
        if (partner == p && myName == name && pairing == null && (searching || connected != null)) return
        stop()
        partner = p
        myName = name
        onLog("Looking for ${p.name}")
        search()
    }

    val isUp: Boolean get() = connected != null

    /** Sends one message to the partner, if linked. Safe from any thread. */
    fun send(m: Msg) {
        val id = connected ?: return
        client.sendPayload(id, Payload.fromBytes(Protocol.encode(m)))
    }

    private fun search() {
        if (searching || partner == null) return
        searching = true
        val info = EndpointInfo.format(myDeviceId, myName)
        client.startAdvertising(info, RIDE_SERVICE, lifecycle, advertising())
            .addOnFailureListener { onLog("Can't announce this phone ($it)") }
        client.startDiscovery(RIDE_SERVICE, rideDiscovery, discovery())
            .addOnFailureListener { onLog("Can't search for partner ($it)") }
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
            onLog("Found ${p.name}")
            requestIfMine()
            // If the partner hasn't asked within a few seconds (it may not see us), ask ourselves.
            main.removeCallbacks(fallback)
            main.postDelayed(fallback, FALLBACK_MS)
        }

        override fun onEndpointLost(endpointId: String) {
            if (endpointId == partnerEndpoint) partnerEndpoint = null
        }
    }

    private val fallback = Runnable { requestIfMine(force = true) }

    private fun requestIfMine(force: Boolean = false) {
        val p = partner ?: return
        val ep = partnerEndpoint ?: return
        if (connected != null || connecting) return
        if (!force && !EndpointInfo.iRequest(myDeviceId, p.deviceId)) return // the partner asks; we accept
        connecting = true
        client.requestConnection(EndpointInfo.format(myDeviceId, myName), ep, lifecycle)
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
            if (p != null && p.deviceId == partner?.deviceId && connected == null) {
                client.acceptConnection(endpointId, payloads)
            } else {
                client.rejectConnection(endpointId)
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            connecting = false
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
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

    /** Ends pairing or the armed link. */
    fun stop() {
        main.removeCallbacks(retry)
        main.removeCallbacks(fallback)
        val wasUp = connected != null
        partner = null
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
