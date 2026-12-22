package com.ridetalk.pairing

/** The other phone in a ride: its stable id, the name its rider chose and their profile picture. */
data class Partner(val deviceId: String, val name: String, val pic: ProfilePic = ProfilePic())

/** A ride holds this many riders at most, this phone included: every extra one adds a voice for the host to pass on. */
const val MAX_RIDERS = 4

/** What a phone looking for others announces: who it is and who it wants linked. */
data class Announce(
    val partner: Partner,
    /** [EndpointInfo.tag]s of the riders it wants in its group; empty when it is free and waits for anyone saved. */
    val invites: Set<String> = emptySet(),
    /** It already hosts at least one rider, so others join it rather than the other way round. */
    val linked: Boolean = false,
) {
    val free: Boolean get() = invites.isEmpty()
}

/**
 * What each phone announces over Nearby: `"deviceId|name"`, then [PIC_SEP] and the two-character profile picture,
 * then, for the ride link, [PIC_SEP] and either [FREE] or [GROUP]/[LINKED] followed by the tags of the invited riders.
 * The id never contains `|`; the name may, so only the first `|` splits. An older app's info has no picture.
 */
object EndpointInfo {
    /** Nearby keeps endpoint info to 131 bytes; long names are cut, in characters and in bytes. */
    const val MAX_NAME = 30
    private const val MAX_NAME_BYTES = 60

    /** Separates the parts; a control character no one types into a name. */
    const val PIC_SEP = '\u001F'

    private const val FREE = "F"
    private const val GROUP = 'G'
    private const val LINKED = 'L'

    /** A short stand-in for a device id: whole ids of a group wouldn't fit. */
    fun tag(deviceId: String): String = Integer.toUnsignedString(deviceId.hashCode(), 36)

    fun format(deviceId: String, name: String, pic: ProfilePic = ProfilePic()): String =
        "$deviceId|${cut(name).ifEmpty { "Rider" }}$PIC_SEP${pic.encode()}"

    /** [format] plus who this phone wants linked; nobody means it is free. */
    fun announce(deviceId: String, name: String, pic: ProfilePic, invites: Collection<String>, linked: Boolean): String =
        format(deviceId, name, pic) + PIC_SEP +
            if (invites.isEmpty()) FREE else (if (linked) LINKED else GROUP) + invites.joinToString(",") { tag(it) }

    private fun cut(name: String): String {
        var s = name.replace(PIC_SEP, ' ').trim().take(MAX_NAME)
        while (s.toByteArray().size > MAX_NAME_BYTES) s = s.dropLast(1)
        return s
    }

    fun parse(info: String?): Partner? = parseAnnounce(info)?.partner

    fun parseAnnounce(info: String?): Announce? {
        if (info == null) return null
        val bar = info.indexOf('|')
        if (bar <= 0) return null
        // A tab or line break would corrupt the saved partner list, a comma the saved group.
        if (info.substring(0, bar).any { it.isISOControl() || it == ',' }) return null
        val f = info.substring(bar + 1).split(PIC_SEP)
        val p = Partner(info.substring(0, bar), f[0].ifBlank { "Rider" }, ProfilePic.decode(f.getOrNull(1)) ?: ProfilePic())
        val mode = f.getOrNull(2).orEmpty()
        if (mode.firstOrNull() != GROUP && mode.firstOrNull() != LINKED) return Announce(p)
        return Announce(p, mode.drop(1).split(',').filter { it.isNotEmpty() }.toSet(), linked = mode[0] == LINKED)
    }

    /**
     * Whether this phone ([myId], wanting [mine] linked, linked to nobody yet) should connect to [them].
     * Links form a star: the phone that is asked becomes the host. When two phones invite each other, the one
     * already hosting wins, then the one with the bigger group, then the lower id, so exactly one asks.
     */
    fun shouldJoin(myId: String, mine: Collection<String>, them: Announce): Boolean {
        if (tag(myId) !in them.invites) return false
        if (mine.isEmpty() && them.invites.size == 1 && !them.linked) return false // a pair asks a free phone itself
        if (them.partner.deviceId !in mine) return mine.size <= 1 // free, or waiting for someone else: whoever calls first wins
        return when {
            them.linked -> true
            them.invites.size != mine.size -> them.invites.size > mine.size
            else -> them.partner.deviceId < myId
        }
    }

    /** Whether this phone may ask [them] although it's their turn: only a pair can have either phone as host. */
    fun mayAsk(myId: String, mine: Collection<String>, them: Announce): Boolean = !them.linked &&
        if (mine.isEmpty()) tag(myId) in them.invites else mine.size == 1 && them.partner.deviceId in mine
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
