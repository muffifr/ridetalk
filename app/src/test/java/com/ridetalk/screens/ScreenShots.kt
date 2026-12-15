package com.ridetalk.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.ridetalk.pairing.Partner
import com.ridetalk.service.RideUiState
import com.ridetalk.session.State
import com.ridetalk.ui.AppFrame
import com.ridetalk.ui.AppPrefs
import com.ridetalk.ui.CallPhase
import com.ridetalk.ui.Helmet
import com.ridetalk.ui.HelmetCheckScreen
import com.ridetalk.ui.HomeScreen
import com.ridetalk.ui.PairScreen
import com.ridetalk.ui.PhoneState
import com.ridetalk.ui.RideTalkTheme
import com.ridetalk.ui.SettingsScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real screens in typical states and saves them as PNGs (build/outputs/roborazzi),
 * so the UI can be looked at without a phone. Also fails if a screen crashes while drawing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xhdpi")
class ScreenShots {
    private val ready = PhoneState(Helmet("Cardo Packtalk", true), true, true, true, true, true)
    private val firstRun = PhoneState(null, false, false, false, false, false)
    private val linked = RideUiState(State.Idle, linkUp = true, partnerName = "Sara")

    private fun shot(name: String, content: @Composable () -> Unit) =
        captureRoboImage("build/outputs/roborazzi/$name.png", RoborazziOptions()) { RideTalkTheme { content() } }

    @Composable
    private fun Home(state: PhoneState, ride: RideUiState = linked, partner: String? = "Sara", phase: CallPhase = CallPhase.Idle, linkOn: Boolean = true) =
        AppFrame("RideTalk", isHome = true, onBack = {}, onOpenSettings = {}) { inner ->
            HomeScreen(
                state = state, phase = phase, route = null, ride = ride, linkOn = linkOn, partner = partner,
                autoAnswerIn = if (phase == CallPhase.Ringing) 7 else null, permsDeniedBefore = false,
                onAskPermissions = {}, onHangUp = {}, onPair = {}, onStartRide = {},
                onHangUpRide = {}, onConnect = {}, onDisconnect = {}, onOpenSettings = {}, onOpenHelmetCheck = {},
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            )
        }

    @Test fun home_firstRun() = shot("home_firstRun") { Home(firstRun, RideUiState(), partner = null) }

    @Test fun home_disconnected() = shot("home_disconnected") { Home(ready, RideUiState(State.Idle, false, null), linkOn = false) }

    @Test fun home_ready() = shot("home_ready") { Home(ready) }

    @Test fun home_live() = shot("home_live") { Home(ready, RideUiState(State.Live, true, "Sara")) }

    @Test fun home_reconnecting() = shot("home_reconnecting") { Home(ready, RideUiState(State.Reconnecting, false, "Sara")) }

    @Test fun home_testRinging() = shot("home_testRinging") { Home(ready, phase = CallPhase.Ringing) }

    @Test
    @Config(qualifiers = "+night")
    fun home_live_dark() = shot("home_live_dark") { Home(ready, RideUiState(State.Live, true, "Sara")) }

    @Test
    @Config(qualifiers = "+night")
    fun pair_found_dark() = shot("pair_found_dark") {
        AppFrame("Pair with partner", isHome = false, onBack = {}, onOpenSettings = {}) { inner ->
            PairScreen(
                myId = "a1", myName = "Ali's phone", found = listOf(Partner("b2", "Sara")), missing = emptyList(), error = null,
                onConfirm = {}, modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            )
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_ready_dark() = shot("home_ready_dark") { Home(ready) }

    @Test
    fun home_ready_bigText() {
        RuntimeEnvironment.setFontScale(1.5f)
        shot("home_ready_bigText") { Home(ready) }
    }

    @Test
    @Config(qualifiers = "w320dp-h1600dp-xhdpi")
    fun home_firstRun_small() = shot("home_firstRun_small") { Home(firstRun, RideUiState(), partner = null) }

    @Test
    fun settings() = shot("settings") {
        AppFrame("Settings", isHome = false, onBack = {}, onOpenSettings = {}) { inner ->
            SettingsScreen(
                prefs = AppPrefs(ApplicationProvider.getApplicationContext()), state = ready, partner = "Sara", riding = false,
                onKeepScreenOnChanged = {}, onNameChanged = {}, onPair = {}, onForgetPartner = {}, onOpenLog = {}, onOpenHelmetCheck = {},
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            )
        }
    }

    @Test
    fun helmet_check() = shot("helmet_check") {
        AppFrame("Helmet check", isHome = false, onBack = {}, onOpenSettings = {}) { inner ->
            HelmetCheckScreen(
                canTest = true, callIdle = true, onRing = {},
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            )
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun settings_dark() = shot("settings_dark") {
        AppFrame("Settings", isHome = false, onBack = {}, onOpenSettings = {}) { inner ->
            SettingsScreen(
                prefs = AppPrefs(ApplicationProvider.getApplicationContext()), state = ready.copy(batteryUnrestricted = false),
                partner = "Sara", riding = false,
                onKeepScreenOnChanged = {}, onNameChanged = {}, onPair = {}, onForgetPartner = {}, onOpenLog = {}, onOpenHelmetCheck = {},
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            )
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h1600dp-xhdpi")
    fun home_halfSetUp_small() = shot("home_halfSetUp_small") {
        Home(ready.copy(wifiOn = false, helmet = Helmet("Sena 50S", false)), RideUiState(State.Idle, false, null), partner = "Sara")
    }

    @Test
    fun home_lookingForPartner() = shot("home_lookingForPartner") { Home(ready, RideUiState(State.Idle, false, null)) }

    @Test
    fun pair_found() = shot("pair_found") {
        AppFrame("Pair with partner", isHome = false, onBack = {}, onOpenSettings = {}) { inner ->
            PairScreen(
                myId = "a1", myName = "Ali's phone", found = listOf(Partner("b2", "Sara")), missing = emptyList(), error = null,
                onConfirm = {}, modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            )
        }
    }

    @Test
    fun pair_searching() = shot("pair_searching") {
        AppFrame("Pair with partner", isHome = false, onBack = {}, onOpenSettings = {}) { inner ->
            PairScreen(
                myId = "a1", myName = "Ali's phone", found = emptyList(), missing = emptyList(), error = null,
                onConfirm = {}, modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            )
        }
    }
}
