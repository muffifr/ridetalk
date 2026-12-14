package com.ridetalk.pairing

import java.security.MessageDigest

/** The 4-digit code both phones show while pairing; the same whichever phone computes it. */
object PairingCode {
    fun of(idA: String, idB: String): String {
        val (lo, hi) = if (idA <= idB) idA to idB else idB to idA
        val digest = MessageDigest.getInstance("SHA-256").digest("$lo|$hi".toByteArray(Charsets.UTF_8))
        val n = ((digest[0].toInt() and 0xFF) shl 16) or ((digest[1].toInt() and 0xFF) shl 8) or (digest[2].toInt() and 0xFF)
        return "%04d".format(n % 10_000)
    }
}
