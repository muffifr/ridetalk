package com.ridetalk.ui

import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
import com.ridetalk.session.State

/** The status card while a ride is on; null between rides. */
fun rideHeadline(state: State, partner: String, group: Boolean = false, hosting: Boolean = true): Headline? = when (state) {
    State.Idle, State.Ended -> null
    State.Ringing, State.WaitingForPartner ->
        Headline("Connecting to $partner", "Both phones are joining the ride call.", StatusKind.Busy)
    State.Live -> Headline(
        "Talking with $partner",
        when {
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
): Pill = when (rideState) {
    State.Live -> Pill("On the call", StatusKind.Ready)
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

/** What the home screen's three glance tiles show. A null kind is neutral (nothing wrong, nothing on). */
data class Glance(val label: String, val value: String, val kind: StatusKind?)

data class GlanceStrip(val helmet: Glance, val partner: Glance, val phone: Glance)

fun glanceStrip(s: PhoneState, partner: String?, linkOn: Boolean, linkUp: Boolean): GlanceStrip {
    val helmet = when {
        s.helmet == null -> Glance("Helmet", "Not connected", StatusKind.Busy)
        !s.helmet.callAudio -> Glance("Helmet", "Music only", StatusKind.Attention)
        else -> Glance("Helmet", s.helmet.name, StatusKind.Ready)
    }
    val link = when {
        partner == null -> Glance("Partner", "Not paired", null)
        !linkOn -> Glance(partner, "Off", null)
        linkUp -> Glance(partner, "Linked", StatusKind.Ready)
        else -> Glance(partner, "Searching", StatusKind.Busy)
    }
    val left = setupLeft(s).count { it != Setup.Helmet }
    val phone = if (left == 0) Glance("Phone", "Ready", StatusKind.Ready)
    else Glance("Phone", if (left == 1) "1 to fix" else "$left to fix", StatusKind.Attention)
    return GlanceStrip(helmet, link, phone)
}

/** The line under a rider's name, for riders in the group. [riding]: a ride is on. */
fun riderDetail(r: Rider, riding: Boolean): String = when (r.link) {
    RiderLink.Searching -> "Looking for their phone"
    RiderLink.Linked -> if (riding) "Linked, not in the ride" else "Linked"
    RiderLink.InRide -> if (r.muted) "Muted for you" else "In the ride"
    RiderLink.OnHold -> "On a phone call"
}
