package com.ridetalk.telecom

import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle

/** Android's call system asks this service for our ride call when we report an incoming one. */
class RideConnectionService : ConnectionService() {

    override fun onCreateIncomingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?): Connection {
        val p = pending ?: return Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR))
        pending = null
        val c = RideConnection(applicationContext, p.partnerName, p.listener)
        c.setRinging()
        current = c
        return c
    }

    override fun onCreateIncomingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) {
        // Usually because a real call is in progress: the ride ring is dropped.
        com.ridetalk.debug.PocService.log("Android refused the ride call (onCreateIncomingConnectionFailed)")
        pending?.listener?.onReject()
        pending = null
    }

    data class PendingCall(val partnerName: String, val listener: TelecomListener)

    companion object {
        @Volatile var pending: PendingCall? = null
        @Volatile var current: RideConnection? = null
    }
}
