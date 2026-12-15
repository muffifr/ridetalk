package com.ridetalk.ui

import com.ridetalk.session.State

/** The status card while a ride is on; null between rides. */
fun rideHeadline(state: State, partner: String): Headline? = when (state) {
    State.Idle, State.Ended -> null
    State.Ringing -> Headline("Ride with $partner", "Both helmets are ringing. Answer with your helmet button.", StatusKind.Busy)
    State.WaitingForPartner -> Headline("Waiting for $partner", "You're on. $partner still has to answer.", StatusKind.Busy)
    State.Live -> Headline("Talking with $partner", "Just talk. Hang up with the helmet button.", StatusKind.Ready)
    State.Reconnecting -> Headline(
        "Reconnecting to $partner",
        "The phones lost each other. Stay close: it reconnects by itself for up to 2 minutes.",
        StatusKind.Attention,
    )
    State.OnHold -> Headline("Ride on hold", "A phone call is using your helmet. The ride comes back when it ends.", StatusKind.Busy)
}

/** Why Start ride can't be tapped yet, or null when it can. */
fun startRideBlocker(partner: String?, linkUp: Boolean, missing: List<Missing>): String? = when {
    partner == null -> "Pair with your partner's phone first."
    missing.isNotEmpty() -> "Sort out the list below first."
    !linkUp -> "Looking for $partner's phone. Open RideTalk on it once and keep it close; it stays ready after that."
    else -> null
}

/** True while a ride is ringing, live, reconnecting or on hold. */
fun rideActive(state: State) = state != State.Idle && state != State.Ended
