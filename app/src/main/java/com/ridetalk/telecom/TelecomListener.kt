package com.ridetalk.telecom

/** What the phone's call system (and the helmet button) tells us about the ride call. */
interface TelecomListener {
    fun onAnswer()
    fun onReject()
    fun onHangUp()
    fun onHold()
    fun onUnhold()
    /** Diagnostics only: where call audio is going (e.g. "BLUETOOTH"). */
    fun onAudioRoute(route: String) {}
}
