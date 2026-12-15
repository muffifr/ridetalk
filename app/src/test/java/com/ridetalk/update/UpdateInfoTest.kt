package com.ridetalk.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateInfoTest {
    private val sha = "a".repeat(64)
    private val good = """
        {"version": "0.3.0", "version_code": 3, "notes": "Better audio",
         "apk": "https://github.com/muffifr/ridetalk/releases/download/v0.3.0/RideTalk.apk",
         "apk_sha256": "$sha"}
    """.trimIndent()

    @Test
    fun parsesVersionJson() {
        val i = UpdateInfo.parse(good)
        assertEquals("0.3.0", i.version)
        assertEquals(3, i.versionCode)
        assertEquals("Better audio", i.notes)
        assertEquals("https://github.com/muffifr/ridetalk/releases/download/v0.3.0/RideTalk.apk", i.apkUrl)
        assertEquals(sha, i.sha256)
    }

    @Test
    fun newerOnlyWhenVersionCodeIsHigher() {
        val i = UpdateInfo.parse(good)
        assertTrue(i.isNewerThan(2))
        assertFalse(i.isNewerThan(3))
        assertFalse(i.isNewerThan(4))
    }

    @Test
    fun notesAreOptional() {
        val i = UpdateInfo.parse(good.replace("\"notes\": \"Better audio\",", ""))
        assertEquals("", i.notes)
    }

    @Test
    fun errorFieldBecomesAnError() {
        val e = runCatching { UpdateInfo.parse("""{"error": "boom"}""") }.exceptionOrNull()
        assertEquals("boom", e?.message)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPlainHttpApk() {
        UpdateInfo.parse(good.replace("https://github.com", "http://github.com"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingChecksum() {
        UpdateInfo.parse(good.replace(sha, "abc"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsGarbage() {
        UpdateInfo.parse("<html>not json</html>")
    }

    @Test
    fun hexIsLowercaseTwoDigitsPerByte() {
        assertEquals("000fff", hex(byteArrayOf(0, 15, -1)))
    }

    @Test
    fun friendlyMessageFor404() {
        val m = friendlyError(java.io.IOException("HTTP 404"))
        assertTrue(m, m.contains("Nothing is published"))
    }
}
