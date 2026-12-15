package com.ridetalk.telecom

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/** The app's only door into Android's call system. */
class TelecomGateway(private val context: Context) {

    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val handle = PhoneAccountHandle(ComponentName(context, RideConnectionService::class.java), "ridetalk")

    fun registerAccount() {
        val account = PhoneAccount.builder(handle, "RideTalk")
            .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
            .build()
        telecom.registerPhoneAccount(account)
    }

    /** False while a real call is in progress and the system won't accept another. */
    fun canRing(): Boolean = telecom.isIncomingCallPermitted(handle)

    /** Make both the phone and the helmet ring. Results arrive on [listener]. */
    fun showIncomingRide(partnerName: String, listener: TelecomListener) {
        RideConnectionService.pending = RideConnectionService.PendingCall(partnerName, listener)
        val extras = Bundle().apply {
            putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("ridetalk", partnerName, null))
        }
        telecom.addNewIncomingCall(handle, extras)
    }

    /** Answer the ringing ride call from the app, as if the helmet button was pressed. */
    fun answer() {
        RideConnectionService.current?.onAnswer()
    }

    fun setActive() {
        RideConnectionService.current?.activate()
    }

    fun setOnHold() {
        RideConnectionService.current?.hold()
    }

    fun disconnect(cause: Int) {
        RideConnectionService.current?.end(cause)
        RideConnectionService.current = null
    }
}
