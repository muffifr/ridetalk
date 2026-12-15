package com.ridetalk.service

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

/**
 * Watches real (mobile network) phone calls so a ride never gets in their way:
 * a ringing real call drops a ride that is still connecting, an answered one puts the ride on hold,
 * and when it is over the ride comes back.
 * Needs READ_PHONE_STATE on Android 12+; without it, nothing is watched.
 */
class RealCallWatcher(
    private val context: Context,
    private val onRinging: () -> Unit,
    private val onOffHook: () -> Unit,
    private val onIdle: () -> Unit,
) {
    private val tm = context.getSystemService(TelephonyManager::class.java)
    private var callback: Any? = null

    fun start() {
        if (callback != null) return
        callback = runCatching {
            if (Build.VERSION.SDK_INT >= 31) startNew() else startOld()
        }.getOrNull()
    }

    fun stop() {
        val cb = callback ?: return
        callback = null
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) tm.unregisterTelephonyCallback(cb as TelephonyCallback)
            else @Suppress("DEPRECATION") tm.listen(cb as PhoneStateListener, PhoneStateListener.LISTEN_NONE)
        }
    }

    private fun onState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> onRinging()
            TelephonyManager.CALL_STATE_OFFHOOK -> onOffHook()
            TelephonyManager.CALL_STATE_IDLE -> onIdle()
        }
    }

    @RequiresApi(31)
    private fun startNew(): Any {
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) = onState(state)
        }
        tm.registerTelephonyCallback(ContextCompat.getMainExecutor(context), cb)
        return cb
    }

    @Suppress("DEPRECATION")
    private fun startOld(): Any {
        val cb = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) = onState(state)
        }
        tm.listen(cb, PhoneStateListener.LISTEN_CALL_STATE)
        return cb
    }
}
