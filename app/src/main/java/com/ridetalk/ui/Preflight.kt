package com.ridetalk.ui

/** Things that must be sorted before a ride can start, in the order they're shown. */
enum class Missing { Wifi, Bluetooth, Location, Permissions, Partner }

fun preflight(
    wifiOn: Boolean,
    btOn: Boolean,
    locationOn: Boolean,
    permsGranted: Boolean,
    hasPartner: Boolean,
): List<Missing> = buildList {
    if (!wifiOn) add(Missing.Wifi)
    if (!btOn) add(Missing.Bluetooth)
    if (!locationOn) add(Missing.Location)
    if (!permsGranted) add(Missing.Permissions)
    if (!hasPartner) add(Missing.Partner)
}
