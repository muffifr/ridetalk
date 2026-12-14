package com.ridetalk.telecom

import android.content.Context
import android.net.Uri
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.DisconnectCause
import android.telecom.TelecomManager

/** The ride, as one self-managed call in Android's call system. */
class RideConnection(
    private val context: Context,
    partnerName: String,
    private val listener: TelecomListener,
) : Connection() {

    private val ringer = Ringer(context)
    private var wantBluetooth = false

    init {
        connectionProperties = PROPERTY_SELF_MANAGED
        connectionCapabilities = CAPABILITY_HOLD or CAPABILITY_SUPPORT_HOLD
        audioModeIsVoip = true
        setAddress(Uri.fromParts("ridetalk", partnerName, null), TelecomManager.PRESENTATION_ALLOWED)
        setCallerDisplayName(partnerName, TelecomManager.PRESENTATION_ALLOWED)
    }

    override fun onShowIncomingCallUi() {
        IncomingRideNotification.show(context, callerDisplayName?.toString() ?: "Partner")
        ringer.start()
    }

    override fun onAnswer() {
        stopRinging()
        listener.onAnswer()
    }

    override fun onAnswer(videoState: Int) = onAnswer()

    override fun onReject() {
        stopRinging()
        listener.onReject()
    }

    override fun onDisconnect() {
        stopRinging()
        listener.onHangUp()
    }

    override fun onAbort() = onDisconnect()

    override fun onHold() = listener.onHold()

    override fun onUnhold() = listener.onUnhold()

    @Deprecated("Replaced by CallEndpoint APIs on 34+, still delivered there")
    override fun onCallAudioStateChanged(state: CallAudioState?) {
        state ?: return
        listener.onAudioRoute(CallAudioState.audioRouteToString(state.route))
        if (wantBluetooth && state.route != CallAudioState.ROUTE_BLUETOOTH &&
            state.supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH != 0
        ) {
            @Suppress("DEPRECATION")
            setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
        }
    }

    /** Call is answered on this phone: go active and push audio to the helmet. */
    fun activate() {
        stopRinging()
        setActive()
        wantBluetooth = true
        @Suppress("DEPRECATION")
        setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
    }

    fun hold() = setOnHold()

    /** End the call from our side. Does not call the listener back. */
    fun end(cause: Int) {
        stopRinging()
        setDisconnected(DisconnectCause(cause))
        destroy()
    }

    private fun stopRinging() {
        ringer.stop()
        IncomingRideNotification.cancel(context)
    }
}
