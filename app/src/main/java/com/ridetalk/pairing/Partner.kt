package com.ridetalk.pairing

/** The other phone in a ride: its stable id and the name its rider chose. */
data class Partner(val deviceId: String, val name: String)

/**
 * What each phone announces over Nearby: `"deviceId|name"`.
 * The id never contains `|`; the name may, so only the first `|` splits.
 */
object EndpointInfo {
    /** Nearby keeps endpoint info short; long names are cut. */
    const val MAX_NAME = 30

    fun format(deviceId: String, name: String): String =
        "$deviceId|${name.trim().take(MAX_NAME).ifEmpty { "Rider" }}"

    fun parse(info: String?): Partner? {
        if (info == null) return null
        val bar = info.indexOf('|')
        if (bar <= 0) return null
        val id = info.substring(0, bar)
        val name = info.substring(bar + 1).ifBlank { "Rider" }
        return Partner(id, name)
    }

    /**
     * Both phones see each other, but only one should ask to connect, or the two requests collide.
     * The phone with the lower id asks; the other waits for it.
     */
    fun iRequest(myId: String, partnerId: String): Boolean = myId < partnerId
}
