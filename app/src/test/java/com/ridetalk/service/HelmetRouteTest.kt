package com.ridetalk.service

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HelmetRouteTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val am = context.getSystemService(AudioManager::class.java)
    private val phone = shadowOf(am)

    private val speaker = device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
    private val helmet = device(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
    private val earphones = device(AudioDeviceInfo.TYPE_WIRED_HEADSET)

    private val routes = mutableListOf<String?>()
    private val route = HelmetRoute(context, log = {}, onRoute = { routes += it })

    private fun device(type: Int) = AudioDeviceInfoBuilder.newBuilder().setType(type).build()

    private fun pass(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    @After
    fun tearDown() = route.stop()

    @Test
    fun `a helmet connected before the ride is used`() {
        phone.setAvailableCommunicationDevices(listOf(speaker, helmet))
        route.start()
        assertEquals(helmet, am.communicationDevice)
    }

    @Test
    fun `a helmet that connects during the ride takes over from the loudspeaker`() {
        phone.setAvailableCommunicationDevices(listOf(speaker))
        route.start()
        assertEquals(speaker, am.communicationDevice)

        phone.addAvailableCommunicationDevice(helmet, true)
        assertEquals(helmet, am.communicationDevice)
        assertEquals(listOf<String?>("SPEAKER", "BLUETOOTH"), routes)
    }

    @Test
    fun `a helmet that drops out falls back to the loudspeaker and is used again when it returns`() {
        phone.setAvailableCommunicationDevices(listOf(speaker, helmet))
        route.start()

        phone.removeAvailableCommunicationDevice(helmet, true)
        assertEquals(speaker, am.communicationDevice)

        phone.addAvailableCommunicationDevice(helmet, true)
        assertEquals(helmet, am.communicationDevice)
    }

    @Test
    fun `earphones plugged in during the ride don't take over from the helmet`() {
        phone.setAvailableCommunicationDevices(listOf(speaker, helmet))
        route.start()
        phone.addAvailableCommunicationDevice(earphones, true)
        assertEquals(helmet, am.communicationDevice)
        assertEquals(listOf<String?>("BLUETOOTH"), routes)
    }

    @Test
    fun `asks again when the helmet's call link didn't open`() {
        phone.setAvailableCommunicationDevices(listOf(speaker, helmet))
        route.start()
        am.clearCommunicationDevice() // the link failed: Android is back on the phone's own sound

        pass(HelmetRoute.CHECK_MS)
        assertEquals(helmet, am.communicationDevice)
    }

    @Test
    fun `stops asking a helmet that never answers`() {
        phone.setAvailableCommunicationDevices(listOf(speaker, helmet))
        phone.lockCommunicationDevice(true)
        route.start()
        pass(HelmetRoute.CHECK_MS * 20)
        // Every time it asked, then once more to say the sound isn't on the helmet.
        assertEquals(1 + HelmetRoute.MAX_RETRIES + 1, routes.size)
        assertEquals(null, routes.last())
    }

    @Test
    fun `a helmet connecting after the ride is left alone`() {
        phone.setAvailableCommunicationDevices(listOf(speaker))
        route.start()
        route.stop()
        phone.addAvailableCommunicationDevice(helmet, true)
        pass(HelmetRoute.CHECK_MS * 2)
        assertNull(am.communicationDevice)
    }

    @Test
    @Config(sdk = [30])
    fun `on Android 11 the helmet also takes over during the ride`() {
        phone.setIsBluetoothScoAvailableOffCall(true)
        phone.setOutputDevices(listOf(speaker))
        route.start()
        assertTrue(am.isSpeakerphoneOn)

        phone.addOutputDevice(helmet, true)
        assertFalse(am.isSpeakerphoneOn)
        assertTrue(am.isBluetoothScoOn)

        phone.removeOutputDevice(helmet, true)
        assertTrue(am.isSpeakerphoneOn)
        assertFalse(am.isBluetoothScoOn)
    }
}
