package com.ridetalk.pairing

import android.content.Context
import java.util.UUID

/**
 * This phone's id and every partner it has paired with, kept across restarts.
 * One of them is the current partner: the one the link is (or was last) connected to.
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

    /** The current partner, or null when none is saved. */
    @Synchronized
    fun get(): Partner? {
        val list = all()
        val id = p.getString(KEY_CURRENT, null)
        return list.firstOrNull { it.deviceId == id } ?: list.firstOrNull()
    }

    fun find(deviceId: String): Partner? = all().firstOrNull { it.deviceId == deviceId }

    /** Saves [partner] (new or updated) and makes it the current one. */
    @Synchronized
    fun set(partner: Partner) {
        p.edit().putString(KEY_LIST, PartnerList.encode(PartnerList.put(all(), partner)))
            .putString(KEY_CURRENT, partner.deviceId).apply()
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
