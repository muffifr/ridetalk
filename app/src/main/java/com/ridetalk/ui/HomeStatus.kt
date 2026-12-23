package com.ridetalk.ui

/** Where the helmet check's test call is, as the home screen shows it. It joins straight away, like a ride. */
enum class CallPhase { Idle, Talking }

/** Colour of the big status card. */
enum class StatusKind { Ready, Busy, Attention }

/** A Bluetooth audio output the phone can see, reduced to what the status card needs. */
data class AudioOut(val name: String, val kind: Kind) {
    enum class Kind {
        /** Hands-free / headset profile: carries calls, so the helmet mic and speaker work in a ride. */
        Call,
        /** Music (A2DP) only: the helmet plays sound but its mic isn't reachable. */
        Music,
    }
}

data class Helmet(val name: String, val callAudio: Boolean)

/** The helmet headset among the phone's outputs; a call-capable one wins. */
fun findHelmet(outs: List<AudioOut>): Helmet? {
    outs.firstOrNull { it.kind == AudioOut.Kind.Call }?.let { return Helmet(it.name.ifBlank { "Helmet" }, true) }
    outs.firstOrNull { it.kind == AudioOut.Kind.Music }?.let { return Helmet(it.name.ifBlank { "Helmet" }, false) }
    return null
}

data class Headline(val title: String, val detail: String, val kind: StatusKind)

/** The one-glance status at the top of the home screen. */
fun headline(
    phase: CallPhase,
    helmet: Helmet?,
    missing: List<Missing>,
    route: String? = null,
): Headline = when (phase) {
    CallPhase.Talking -> Headline(
        "Call is live",
        if (route != null) "Sound is going to: ${routeName(route)}." else "Speak and you'll hear yourself a second later.",
        StatusKind.Ready,
    )
    CallPhase.Idle -> when {
        Missing.Bluetooth in missing ->
            Headline("Bluetooth is off", "Turn on Bluetooth so RideTalk can reach your helmet.", StatusKind.Attention)
        Missing.Permissions in missing ->
            Headline("RideTalk needs a permission", "Allow the permissions in the list below.", StatusKind.Attention)
        helmet == null ->
            Headline("No helmet connected", "Turn on your helmet headset. If it's new, pair it in Bluetooth settings first.", StatusKind.Attention)
        !helmet.callAudio ->
            Headline("${helmet.name} is connected for music only", "Turn on \"Calls\" (or \"Phone audio\") for it in Bluetooth settings so its mic works.", StatusKind.Attention)
        missing.isNotEmpty() ->
            Headline("${helmet.name} is connected", "Almost ready: see the list below.", StatusKind.Ready)
        else -> Headline("${helmet.name} is connected", "Everything is ready for a ride.", StatusKind.Ready)
    }
}

/** Telecom's route names ("BLUETOOTH", "EARPIECE"...) in plain words. */
fun routeName(route: String): String = when (route.uppercase().trim()) {
    "BLUETOOTH" -> "the helmet"
    "EARPIECE" -> "the phone's earpiece (not the helmet)"
    "SPEAKER" -> "the phone's loudspeaker (not the helmet)"
    "WIRED_HEADSET" -> "a wired headset"
    else -> route.lowercase()
}

/** Where a ride's sound goes, for the call screen: what the phone does, not just what is connected. */
fun soundPlace(route: String?, helmet: Helmet?): String = when (route) {
    "BLUETOOTH" -> helmet?.name ?: "Helmet"
    "WIRED_HEADSET" -> "Earphones"
    "SPEAKER" -> "Phone speaker"
    else -> "Phone"
}

/** Things to sort on this phone before riding, in the order the home screen lists them. */
enum class Setup { Bluetooth, Helmet, Permissions, Wifi, Location, Battery }

/** Only what still needs doing: the home screen hides what's already fine. */
fun setupLeft(s: PhoneState): List<Setup> = buildList {
    if (!s.bluetoothOn) add(Setup.Bluetooth)
    if (s.helmet?.callAudio != true) add(Setup.Helmet)
    if (!s.permsGranted) add(Setup.Permissions)
    if (!s.wifiOn) add(Setup.Wifi)
    if (!s.locationOn) add(Setup.Location)
    if (!s.batteryUnrestricted) add(Setup.Battery)
}

/**
 * The status card between rides, with the partner in view: "ready to ride" only when the helmet,
 * the phone and the link to the partner are all good.
 */
fun homeHeadline(
    phase: CallPhase,
    state: PhoneState,
    partner: String?,
    linkUp: Boolean,
    route: String? = null,
    linkOn: Boolean = true,
    /** Why this phone can't search for the others right now. */
    linkError: String? = null,
): Headline {
    val helmet = state.helmet
    val helmetOk = helmet?.callAudio == true
    val phoneReady = phase == CallPhase.Idle && state.missing.isEmpty() && helmetOk
    // A ride works without a helmet (phone speaker or wired earphones), so only the phone itself must be ready.
    val canRide = phase == CallPhase.Idle && state.missing.isEmpty() && partner != null
    return when {
        canRide && !linkOn ->
            Headline("Disconnected from $partner", "Connect when you want to ride. Your partners can also connect to you.", StatusKind.Busy)
        canRide && linkUp -> Headline(
            "Ready to ride with $partner",
            when {
                helmetOk -> "${helmet!!.name} is connected and the phones are linked."
                helmet != null -> "The phones are linked, but ${helmet.name} is connected for music only, so a ride can't use its mic."
                else -> "The phones are linked. No helmet is connected, so your earphones or the phone's speaker will be used."
            },
            StatusKind.Ready,
        )
        canRide && linkError != null -> Headline("Can't look for $partner's phone", linkError, StatusKind.Attention)
        canRide ->
            Headline("Looking for $partner's phone", "Open RideTalk on it and keep it close. It links by itself.", StatusKind.Busy)
        phoneReady ->
            Headline("${helmet!!.name} is connected", "Pair with your partner's phone to start riding.", StatusKind.Ready)
        else -> headline(phase, helmet, state.missing, route)
    }
}
