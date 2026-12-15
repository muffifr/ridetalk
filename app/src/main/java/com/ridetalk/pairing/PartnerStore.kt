package com.ridetalk.pairing

import android.content.Context
import java.util.UUID

/** This phone's id and its one paired partner, kept across restarts. */
class PartnerStore(context: Context) {
    private val p = context.getSharedPreferences("partner", Context.MODE_PRIVATE)

    fun get(): Partner? {
        val id = p.getString(KEY_ID, null) ?: return null
        return Partner(id, p.getString(KEY_NAME, null) ?: "Partner", ProfilePic.decode(p.getString(KEY_PIC, null)) ?: ProfilePic())
    }

    fun set(partner: Partner) {
        p.edit().putString(KEY_ID, partner.deviceId).putString(KEY_NAME, partner.name)
            .putString(KEY_PIC, partner.pic.encode()).apply()
    }

    fun clear() {
        p.edit().remove(KEY_ID).remove(KEY_NAME).remove(KEY_PIC).apply()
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
        const val KEY_ME = "my_device_id"
    }
}
