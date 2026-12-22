package com.ridetalk.pairing

/** The other phone in a ride: its stable id, the name its rider chose and their profile picture. */
data class Partner(val deviceId: String, val name: String, val pic: ProfilePic = ProfilePic())

/**
 * What each phone announces over Nearby: `"deviceId|name"`, then [PIC_SEP] and the two-character profile picture,
 * then, on a phone that is free and waiting for any saved partner to connect, [PIC_SEP] and [FREE].
 * The id never contains `|`; the name may, so only the first `|` splits. An older app's info has no picture.
 */
object EndpointInfo {
    /** Nearby keeps endpoint info short; long names are cut. */
    const val MAX_NAME = 30

    /** Separates the name from the picture code; a control character no one types into a name. */
    const val PIC_SEP = '\u001F'

    /** Marks a phone that isn't linked to anyone and accepts any saved partner. */
    const val FREE = "F"

    fun format(deviceId: String, name: String, pic: ProfilePic = ProfilePic(), free: Boolean = false): String =
        "$deviceId|${name.replace(PIC_SEP, ' ').trim().take(MAX_NAME).ifEmpty { "Rider" }}$PIC_SEP${pic.encode()}" +
            (if (free) "$PIC_SEP$FREE" else "")

    /** True when [info] comes from a phone waiting, unlinked, for any of its saved partners. */
    fun isFree(info: String?): Boolean = info != null && info.endsWith("$PIC_SEP$FREE")

    fun parse(info: String?): Partner? {
        if (info == null) return null
        val bar = info.indexOf('|')
        if (bar <= 0) return null
        val id = info.substring(0, bar)
        if (id.any { it.isISOControl() }) return null // a tab or line break would corrupt the saved partner list
        var rest = info.substring(bar + 1)
        if (isFree(info)) rest = rest.dropLast(2)
        val sep = rest.lastIndexOf(PIC_SEP)
        val pic = if (sep >= 0) ProfilePic.decode(rest.substring(sep + 1)) else null
        if (sep >= 0) rest = rest.substring(0, sep)
        return Partner(id, rest.ifBlank { "Rider" }, pic ?: ProfilePic())
    }

    /**
     * Both phones see each other, but only one should ask to connect, or the two requests collide.
     * The phone with the lower id asks; the other waits for it.
     */
    fun iRequest(myId: String, partnerId: String): Boolean = myId < partnerId
}

/**
 * The partners saved on this phone, one per line: `id`, name and picture code separated by tabs.
 * Names lose tabs and line breaks; ids never have them.
 */
object PartnerList {
    fun encode(list: List<Partner>): String = list.joinToString("\n") {
        "${it.deviceId}\t${it.name.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')}\t${it.pic.encode()}"
    }

    fun decode(s: String?): List<Partner> = s.orEmpty().lines().mapNotNull { line ->
        val f = line.split('\t')
        if (f.size < 2 || f[0].isBlank()) null
        else Partner(f[0], f[1].ifBlank { "Partner" }, f.getOrNull(2)?.let(ProfilePic::decode) ?: ProfilePic())
    }.distinctBy { it.deviceId }

    /** Adds [p], or updates the saved partner with its id, keeping the list's order. */
    fun put(list: List<Partner>, p: Partner): List<Partner> =
        if (list.any { it.deviceId == p.deviceId }) list.map { if (it.deviceId == p.deviceId) p else it } else list + p
}
