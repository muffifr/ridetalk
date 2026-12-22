package com.ridetalk.pairing

import android.content.Context
import java.util.UUID

/**
 * This phone's id and every partner it has paired with, kept across restarts.
 * Some of them are the current group: the riders the link is (or was last) set up for.
 */
class PartnerStore(context: Context) {
    private val p = context.getSharedPreferences("partner", Context.MODE_PRIVATE)

    init {
        // Before the list, a phone kept one partner: carry it over.
        val oldId = p.getString(KEY_ID, null)
        if (oldId != null && !p.contains(KEY_LIST)) {
            val old = Partner(oldId, p.getString(KEY_NAME, null) ?: "Partner", ProfilePic.decode(p.getString(KEY_PIC, null)) ?: ProfilePic())
            p.edit().putString(KEY_LIST, PartnerList.encode(listOf(old))).putString(KEY_CURRENT, oldId)
                .remove(KEY_ID).remove(KEY_NAME).remove(KEY_PIC).apply()
        }
    }

    /** Every saved partner, in the order they were paired. */
    @Synchronized
    fun all(): List<Partner> = PartnerList.decode(p.getString(KEY_LIST, null))

    /** The riders to link with: one for a pair, more when this phone hosts a group. Empty only when none is saved. */
    @Synchronized
    fun group(): List<Partner> {
        val list = all()
        val ids = p.getString(KEY_CURRENT, null).orEmpty().split(',')
        return list.filter { it.deviceId in ids }.ifEmpty { list.take(1) }
    }

    fun find(deviceId: String): Partner? = all().firstOrNull { it.deviceId == deviceId }

    /** Saves [partner] (new or updated) and makes it the only one in the group. */
    @Synchronized
    fun set(partner: Partner) {
        p.edit().putString(KEY_LIST, PartnerList.encode(PartnerList.put(all(), partner)))
            .putString(KEY_CURRENT, partner.deviceId).apply()
    }

    /** Saves [partner] (new or updated) and leaves the group as it is. */
    @Synchronized
    fun save(partner: Partner) {
        // A phone with nobody chosen rides with the first one saved: write that down before the list changes.
        p.edit().putString(KEY_CURRENT, group().joinToString(",") { it.deviceId })
            .putString(KEY_LIST, PartnerList.encode(PartnerList.put(all(), partner))).apply()
    }

    /** Adds a saved partner to the group, up to [MAX_RIDERS] with this phone. False when the group is full. */
    @Synchronized
    fun addToGroup(deviceId: String): Boolean {
        val ids = group().map { it.deviceId }
        if (deviceId in ids) return true
        if (ids.size >= MAX_RIDERS - 1 || find(deviceId) == null) return false
        p.edit().putString(KEY_CURRENT, (ids + deviceId).joinToString(",")).apply()
        return true
    }

    /** Takes a rider out of the group; they stay saved. The last one can't be taken out: disconnect instead. */
    @Synchronized
    fun removeFromGroup(deviceId: String) {
        val ids = group().map { it.deviceId } - deviceId
        if (ids.isNotEmpty()) p.edit().putString(KEY_CURRENT, ids.joinToString(",")).apply()
    }

    /** New name or picture for a saved partner; does nothing for one that isn't saved. */
    @Synchronized
    fun update(partner: Partner) {
        val list = all()
        if (list.none { it.deviceId == partner.deviceId }) return
        p.edit().putString(KEY_LIST, PartnerList.encode(PartnerList.put(list, partner))).apply()
    }

    @Synchronized
    fun remove(deviceId: String) {
        p.edit().putString(KEY_LIST, PartnerList.encode(all().filter { it.deviceId != deviceId })).apply()
    }

    /** A random id made on first run. Never shown to anyone; it only tells the two phones apart. */
    @Synchronized
    fun myDeviceId(): String = p.getString(KEY_ME, null) ?: UUID.randomUUID().toString().also {
        p.edit().putString(KEY_ME, it).apply()
    }

    private companion object {
        const val KEY_ID = "partner_id"
        const val KEY_NAME = "partner_name"
        const val KEY_PIC = "partner_pic"
        const val KEY_LIST = "partners"
        const val KEY_CURRENT = "current_partner"
        const val KEY_ME = "my_device_id"
    }
}
