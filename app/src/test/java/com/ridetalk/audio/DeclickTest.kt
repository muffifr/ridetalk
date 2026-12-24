package com.ridetalk.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DeclickTest {
    private fun flat(v: Int) = ByteArray(320).also { for (i in 0 until 160) { it[2 * i] = v.toByte(); it[2 * i + 1] = (v shr 8).toByte() } }
    private fun samples(b: ByteArray) = List(b.size / 2) { (b[2 * it].toInt() and 0xFF) or (b[2 * it + 1].toInt() shl 8) }

    @Test
    fun `a lost frame makes no jump on either side`() {
        val d = Declick()
        val out = listOf(flat(5000), flat(5000), ByteArray(320), flat(-5000), flat(-5000)).flatMap { samples(d.process(it)) }
        assertTrue(out.zipWithNext { a, b -> abs(a - b) }.max() < 200)
    }

    @Test
    fun `sound without gaps is left alone`() {
        val d = Declick()
        d.process(flat(700))
        assertArrayEquals(flat(700), d.process(flat(700)))
    }
}
