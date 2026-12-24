package com.ridetalk.ui

import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
import com.ridetalk.session.State

/** The status card while a ride is on; null between rides. */
fun rideHeadline(state: State, partner: String, group: Boolean = false, hosting: Boolean = true, micMuted: Boolean = false, mutedBy: String? = null, othersOnCall: Boolean = false): Headline? = when (state) {
    State.Idle, State.Ended -> null
    State.Ringing, State.WaitingForPartner ->
        Headline("Connecting to $partner", "Both phones are joining the ride call.", StatusKind.Busy)
    State.Live -> Headline(
        "Talking with $partner",
        when {
            micMuted && mutedBy != null -> "$mutedBy muted you, so nobody hears you. Tap your picture to talk."
            micMuted -> "Your mic is off, so nobody hears you. Tap your picture to talk."
            othersOnCall -> "${if (group) "Everyone else is" else "$partner is"} on a phone call. The talk goes on when it ends."
            !group -> "Just talk. Tap Hang up to end the ride for both of you."
            hosting -> "Just talk. You host this ride: Hang up ends it for everyone."
            else -> "Just talk. Tap Hang up to leave; the others go on."
        },
        StatusKind.Ready,
    )
    State.Reconnecting -> Headline(
        "Reconnecting to $partner",
        "The phones lost each other. Stay close: it reconnects by itself for up to 2 minutes.",
        StatusKind.Attention,
    )
    State.OnHold -> Headline("Ride on hold", "A phone call is using your helmet. The ride comes back when it ends.", StatusKind.Busy)
}

/**
 * Why Start ride can't be tapped yet, or null when it can.
 * Only the link to the partner matters: no helmet is needed (the phone's speaker or wired earphones are used).
 */
fun startRideBlocker(partner: String?, linkOn: Boolean, linkUp: Boolean): String? = when {
    partner == null -> "Pair with your partner's phone first."
    !linkOn -> "Disconnected. Tap Connect to link with $partner's phone again."
    !linkUp -> "Looking for $partner's phone. Open RideTalk on it once and keep it close; it stays ready after that."
    else -> null
}

/** True while a ride is ringing, live, reconnecting or on hold. */
fun rideActive(state: State) = state != State.Idle && state != State.Ended

/** The short label in the pill above the home screen's headline. */
data class Pill(val label: String, val kind: StatusKind)

/** One word or two for where things stand, so the hero reads before its sentence does. */
fun heroPill(
    rideState: State,
    phase: CallPhase,
    headlineKind: StatusKind,
    partner: String?,
    linkOn: Boolean,
    linkUp: Boolean,
    micMuted: Boolean = false,
    othersOnCall: Boolean = false,
): Pill = when (rideState) {
    State.Live -> when {
        micMuted -> Pill("You're muted", StatusKind.Attention)
        othersOnCall -> Pill("Waiting: phone call", StatusKind.Busy)
        else -> Pill("On the call", StatusKind.Ready)
    }
    State.Reconnecting -> Pill("Reconnecting", StatusKind.Attention)
    State.Ringing, State.WaitingForPartner -> Pill("Connecting", StatusKind.Busy)
    State.OnHold -> Pill("On hold", StatusKind.Busy)
    State.Idle, State.Ended -> when (phase) {
        CallPhase.Talking -> Pill("Test call live", StatusKind.Ready)
        CallPhase.Idle -> when {
            headlineKind == StatusKind.Attention -> Pill("Needs you", StatusKind.Attention)
            partner == null -> Pill("Not paired", headlineKind)
            !linkOn -> Pill("Disconnected", StatusKind.Busy)
            linkUp -> Pill("Linked", StatusKind.Ready)
            else -> Pill("Searching", StatusKind.Busy)
        }
    }
}

/** What a rider's row says about saving them as a partner; null when there is nothing to say. Both have to save. */
fun saveDetail(r: Rider, saved: Boolean, justSaved: Boolean): String? = when {
    !saved && r.savedYou -> "Saved you. Tap Save to save them too."
    justSaved && !r.savedYou -> "Saved. They need to tap Save too."
    else -> null
}

/** The line under a rider's name, for riders in the group. [riding]: a ride is on. */
fun riderDetail(r: Rider, riding: Boolean): String = when (r.link) {
    RiderLink.Searching -> "Looking for their phone"
    RiderLink.Linked -> if (riding) "Linked, not in the ride" else "Linked"
    RiderLink.InRide -> if (r.muted) "Muted" else "In the ride"
    RiderLink.OnHold -> if (r.muted) "On a phone call, muted" else "On a phone call"
}
