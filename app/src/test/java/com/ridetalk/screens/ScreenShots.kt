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
import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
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
import org.junit.Before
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
    private val saved = listOf(
        com.ridetalk.pairing.Partner("s", "Sara", com.ridetalk.pairing.ProfilePic(com.ridetalk.pairing.PicIcon.Heart, com.ridetalk.pairing.PicColor.Pink)),
        com.ridetalk.pairing.Partner("o", "Omar", com.ridetalk.pairing.ProfilePic(com.ridetalk.pairing.PicIcon.Motorcycle, com.ridetalk.pairing.PicColor.Blue)),
        com.ridetalk.pairing.Partner("l", "Lina"),
    )

    private val linked = RideUiState(State.Idle, linkUp = true, partnerName = "Sara", riders = riders(RiderLink.Linked))

    private fun riders(link: RiderLink, count: Int = 1) = saved.take(count).map { Rider(it.deviceId, it.name, it.pic, link) }

    private val groupRide = RideUiState(
        State.Live, true, "Sara, Omar and Lina",
        riders(RiderLink.InRide, 3).mapIndexed { i, r -> if (i == 1) r.copy(muted = true) else if (i == 2) r.copy(link = RiderLink.OnHold) else r },
    )

    @Test fun home_mic_muted() = shot("home_mic_muted") { Home(ready, groupRide.copy(micMuted = true), partner = groupRide.partnerName) }

    /** A guest in a pair can add riders too. */
    @Test fun home_pair_add() = shot("home_pair_add") {
        Home(ready, RideUiState(State.Live, true, "Sara", riders(RiderLink.InRide), hosting = false))
    }

    /** On a call with two riders this phone never paired with. */
    @Test fun home_save_riders() = shot("home_save_riders") {
        val others = listOf(Rider("x", "Bilal", link = RiderLink.InRide), Rider("y", "Hamza", link = RiderLink.InRide, savedYou = true))
        Home(ready, RideUiState(State.Live, true, "Sara, Bilal and Hamza", riders(RiderLink.InRide) + others, hosting = false), partner = "Sara, Bilal and Hamza")
    }

    @Test fun home_group_guest() = shot("home_group_guest") {
        Home(ready, RideUiState(State.Live, true, "Sara and Omar", riders(RiderLink.InRide, 2), hosting = false), partner = "Sara and Omar")
    }

    @Test fun home_muted_by_other() = shot("home_muted_by_other") {
        Home(ready, RideUiState(State.Live, true, "Sara", riders(RiderLink.InRide).map { it.copy(muted = true) }, micMuted = true, mutedBy = "Sara"))
    }

    @Test fun home_group_live() = shot("home_group_live") { Home(ready, groupRide, partner = groupRide.partnerName) }

    @Test
    @Config(qualifiers = "+night")
    fun home_group_live_dark() = shot("home_group_live_dark") { Home(ready, groupRide, partner = groupRide.partnerName) }

    @Test fun home_group_ready() = shot("home_group_ready") {
        Home(ready, RideUiState(State.Idle, true, "Sara and Omar", riders(RiderLink.Linked, 2)), partner = "Sara and Omar")
    }

    /** The sizes where Hang up used to be off the screen: a usual phone, and one held sideways. */
    @Test
    @Config(qualifiers = "w360dp-h700dp-xhdpi")
    fun home_group_live_phone() = shot("home_group_live_phone") {
        Home(ready, groupRide.copy(micMuted = true, mutedBy = "Sara"), partner = groupRide.partnerName)
    }

    @Test
    @Config(qualifiers = "w740dp-h340dp-land-xhdpi")
    fun home_group_live_sideways() = shot("home_group_live_sideways") { Home(ready, groupRide, partner = groupRide.partnerName) }

    @Test fun home_partner_on_call() = shot("home_partner_on_call") { Home(ready, RideUiState(State.Live, true, "Sara", riders(RiderLink.OnHold))) }

    @Test fun home_notice() = shot("home_notice") { Home(ready, linked.copy(notice = "Sara can't join now, maybe because of a phone call.")) }

    @Before
    fun noInternet() {
        // Or the pictures would depend on what is released on GitHub just now.
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("updates", android.content.Context.MODE_PRIVATE).edit().putBoolean("check_on_start", false).commit()
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        // Like "Remove animations" on a phone: a capture waits for the screen to be still, which an endless one never is.
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        android.provider.Settings.Global.putFloat(resolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        captureRoboImage("build/outputs/roborazzi/$name.png", RoborazziOptions()) { RideTalkTheme { content() } }
    }

    @Composable
    private fun Home(state: PhoneState, ride: RideUiState = linked, partner: String? = "Sara", phase: CallPhase = CallPhase.Idle, linkOn: Boolean = true, helmetPic: com.ridetalk.pairing.ProfilePic? = null) =
        AppFrame("RideTalk", isHome = true, onBack = {}, onOpenSettings = {}) { inner ->
            HomeScreen(
                state = state, phase = phase, route = if (com.ridetalk.ui.rideActive(ride.state)) "BLUETOOTH" else null, ride = ride, linkOn = linkOn, partner = partner,
                myName = "Ali", myPic = com.ridetalk.pairing.ProfilePic(com.ridetalk.pairing.PicIcon.Helmet, com.ridetalk.pairing.PicColor.Lime),
                helmetPic = helmetPic,
                partners = if (partner == null) emptyList() else saved,
                permsDeniedBefore = false,
                onAskPermissions = {}, onHangUp = {}, onPair = {}, onStartRide = {},
                onHangUpRide = {}, onConnect = {}, onDisconnect = {}, onOpenSettings = {}, onOpenHelmetCheck = {},
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            )
        }

    @Test fun home_firstRun() = shot("home_firstRun") { Home(firstRun, RideUiState(), partner = null) }

    @Test fun home_disconnected() = shot("home_disconnected") { Home(ready, RideUiState(State.Idle, false, null), linkOn = false) }

    @Test fun home_ready() = shot("home_ready") { Home(ready) }

    @Test fun home_helmet_icon() = shot("home_helmet_icon") {
        Home(ready, helmetPic = com.ridetalk.pairing.ProfilePic(com.ridetalk.pairing.PicIcon.Helmet, com.ridetalk.pairing.PicColor.Orange))
    }

    @Test fun helmet_picker() = shot("helmet_picker") {
        com.ridetalk.ui.PicPickerDialog(
            "Cardo Packtalk", com.ridetalk.pairing.ProfilePic(com.ridetalk.pairing.PicIcon.Helmet, com.ridetalk.pairing.PicColor.Orange), {}, {},
            title = "Helmet icon", note = "Only this phone shows it. Each helmet keeps its own.",
        )
    }

    @Test fun sheet_riders() = shot("sheet_riders") {
        androidx.compose.foundation.layout.Column(
            Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
        ) {
            com.ridetalk.ui.RidersOnRide(
                RideUiState(State.Live, true, "Sara and Hamza", riders(RiderLink.InRide) + Rider("y", "Hamza", link = RiderLink.InRide, savedYou = true)),
                saved, {}, {}, {},
            )
            com.ridetalk.ui.RideVolumeCard()
        }
    }

    @Test fun home_live() = shot("home_live") { Home(ready, RideUiState(State.Live, true, "Sara", riders(RiderLink.InRide))) }

    @Test fun home_reconnecting() = shot("home_reconnecting") { Home(ready, RideUiState(State.Reconnecting, false, "Sara", riders(RiderLink.Searching))) }

    @Test fun home_testCall() = shot("home_testCall") { Home(ready, phase = CallPhase.Talking) }

    @Test
    @Config(qualifiers = "+night")
    fun home_live_dark() = shot("home_live_dark") { Home(ready, RideUiState(State.Live, true, "Sara", riders(RiderLink.InRide))) }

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
                prefs = AppPrefs(ApplicationProvider.getApplicationContext()), state = ready, partners = saved, riding = false,
                onKeepScreenOnChanged = {}, onNameChanged = {}, onPair = {}, onForgetPartner = {}, onOpenLog = {}, onOpenHelmetCheck = {},
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            )
        }
    }

    @Test
    fun helmet_check() = shot("helmet_check") {
        AppFrame("Helmet check", isHome = false, onBack = {}, onOpenSettings = {}) { inner ->
            HelmetCheckScreen(
                canTest = true, callIdle = true, onStartCall = {},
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
                partners = saved, riding = false,
                onKeepScreenOnChanged = {}, onNameChanged = {}, onPair = {}, onForgetPartner = {}, onOpenLog = {}, onOpenHelmetCheck = {},
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            )
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h1600dp-xhdpi")
    fun home_halfSetUp_small() = shot("home_halfSetUp_small") {
        Home(ready.copy(wifiOn = false, helmet = Helmet("Sena 50S", false)), RideUiState(State.Idle, false, null, riders(RiderLink.Searching)), partner = "Sara")
    }

    @Test
    @Config(qualifiers = "w320dp-h1600dp-xhdpi")
    fun network_full_small() = shot("network_full_small") {
        val riders = saved + List(3) { Partner("r$it", "Long rider name $it") }
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer) {
            com.ridetalk.ui.RiderNetwork(
                "Ali", null, com.ridetalk.ui.networkNodes(linked, riders, true, Helmet("Cardo Packtalk", true), busy = false), {}, null, {},
                Modifier.padding(horizontal = 36.dp),
            )
        }
    }

    @Test
    fun add_or_switch() = shot("add_or_switch") {
        com.ridetalk.ui.AddOrSwitchDialog(saved[1], linked, {}, {}, {})
    }

    @Test
    fun home_lookingForPartner() = shot("home_lookingForPartner") { Home(ready, RideUiState(State.Idle, false, null, riders(RiderLink.Searching))) }

    @Test
    fun pic_picker() = shot("pic_picker") {
        com.ridetalk.ui.PicPickerDialog(
            "Ali", com.ridetalk.pairing.ProfilePic(com.ridetalk.pairing.PicIcon.Motorcycle, com.ridetalk.pairing.PicColor.Blue), {}, {},
        )
    }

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
