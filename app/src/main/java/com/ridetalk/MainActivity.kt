package com.ridetalk

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ridetalk.debug.PocService
import com.ridetalk.pairing.Partner
import com.ridetalk.pairing.PartnerStore
import com.ridetalk.service.RideService
import com.ridetalk.service.groupName
import com.ridetalk.ui.PairScreen
import com.ridetalk.ui.rideActive
import com.ridetalk.ui.AppFrame
import com.ridetalk.ui.AppPrefs
import com.ridetalk.ui.CallPhase
import com.ridetalk.ui.HelmetCheckScreen
import com.ridetalk.ui.HomeScreen
import com.ridetalk.ui.LogScreen
import com.ridetalk.ui.PhoneState
import com.ridetalk.ui.RideTalkTheme
import com.ridetalk.ui.SettingsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private enum class Screen(val title: String) { Home("RideTalk"), Settings("Settings"), Log("Test log"), Pair("Pair with partner"), HelmetCheck("Helmet check") }

class MainActivity : ComponentActivity() {

    private lateinit var prefs: AppPrefs
    private lateinit var partners: PartnerStore
    /** Who this phone links with: one partner, or the group it hosts. */
    private var group by mutableStateOf<List<Partner>>(emptyList())
    private var partnerList by mutableStateOf<List<Partner>>(emptyList())
    private var linkOn by mutableStateOf(true)
    private var phoneState by mutableStateOf<PhoneState?>(null)
    /** Set after the rider answered the permission prompt without allowing everything. */
    private var permsDeniedBefore by mutableStateOf(false)

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        PocService.log("Permissions: " + r.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" })
        refresh()
        if (phoneState?.permsGranted != true) permsDeniedBefore = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        prefs = AppPrefs(this)
        partners = PartnerStore(this)
        linkOn = prefs.linkOn
        permsDeniedBefore = savedInstanceState?.getBoolean(KEY_PERMS_DENIED) == true
        if (PocService.lines.value.isEmpty()) {
            PocService.log("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        }
        refresh()
        if (savedInstanceState == null && phoneState?.permsGranted != true) askPermissions.launch(PhoneState.neededPermissions())
        // Hang up without unlocking, but only while there is something to hang up. Not in the screens' own code:
        // they rest while the phone is locked, which is just when a partner may start the ride.
        lifecycleScope.launch {
            combine(RideService.state, PocService.phase) { r, p -> rideActive(r.state) || p != CallPhase.Idle }
                .distinctUntilChanged().collect(::showOverLockScreen)
        }
        setContent { RideTalkTheme { App() } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PERMS_DENIED, permsDeniedBefore)
    }

    /**
     * For when a screen goes away, maybe with the app already in the background: Android 12+ then refuses (crashes)
     * startForegroundService, but the ride service is already in the foreground, so a plain start still reaches it.
     */
    private fun sendOnLeave(action: String) {
        runCatching { startService(Intent(this, RideService::class.java).setAction(action)) }
            .onFailure { PocService.log("Couldn't reach the ride service: $it") }
    }

    private fun refresh() {
        phoneState = PhoneState.read(this)
        // The service changes these too: a partner connects to us, or disconnects from both phones.
        group = partners.group()
        partnerList = partners.all()
        linkOn = prefs.linkOn
    }

    private fun showOverLockScreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 27) return setShowWhenLocked(on)
        @Suppress("DEPRECATION")
        val flag = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        if (on) window.addFlags(flag) else window.clearFlags(flag)
    }

    private fun applyKeepScreenOn(busy: Boolean) {
        if (prefs.keepScreenOn && busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Composable
    private fun App() {
        var screen by rememberSaveable { mutableStateOf(Screen.Home) }
        /** Where Back goes: Pair and Helmet check open from both Home and Settings. */
        var cameFrom by rememberSaveable { mutableStateOf(Screen.Home) }
        var wasBusy by rememberSaveable { mutableStateOf(false) }
        val phase by PocService.phase.collectAsStateWithLifecycle()
        val route by PocService.audioRoute.collectAsStateWithLifecycle()
        val lines by PocService.lines.collectAsStateWithLifecycle()
        val ride by RideService.state.collectAsStateWithLifecycle()
        val found by RideService.pairCandidates.collectAsStateWithLifecycle()
        val rideRoute by RideService.audioRoute.collectAsStateWithLifecycle()
        val linkError by RideService.error.collectAsStateWithLifecycle()
        val riding = rideActive(ride.state)
        val busy = riding || phase != CallPhase.Idle
        val permsGranted = phoneState?.permsGranted == true
        val lifecycle = LocalLifecycleOwner.current.lifecycle

        // Helmet, radios and permissions can change at any moment (headset switched off, Bluetooth toggled...).
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    refresh()
                    delay(1_000)
                }
            }
        }
        LaunchedEffect(busy) { applyKeepScreenOn(busy) }
        // With saved partners, keep the service up: linked to the current one, or free for any of them to connect.
        val hasPartners = partnerList.isNotEmpty()
        LaunchedEffect(permsGranted, hasPartners) {
            if (permsGranted && hasPartners) RideService.send(this@MainActivity, RideService.ACTION_ARM)
        }
        // A ride or test call takes over the screen whatever page was open, once: not again after a rotation.
        LaunchedEffect(busy) {
            if (busy && !wasBusy) screen = Screen.Home
            wasBusy = busy
        }
        fun goTo(next: Screen) {
            if (next != screen) cameFrom = screen // a double tap must not make a page its own Back target
            screen = next
        }
        fun back() {
            screen = if (screen == Screen.Settings) Screen.Home else cameFrom
        }
        BackHandler(enabled = screen != Screen.Home) { back() }

        AppFrame(
            title = screen.title,
            isHome = screen == Screen.Home,
            onBack = { back() },
            onOpenSettings = { goTo(Screen.Settings) },
        ) { inner ->
            val state = phoneState ?: return@AppFrame
            val body = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp)
            when (screen) {
                Screen.Home -> {
                    var myPic by remember { mutableStateOf(prefs.myPic) }
                    val helmet = state.helmet?.name
                    var helmetPic by remember(helmet) { mutableStateOf(helmet?.let(prefs::helmetPic)) }
                    HomeScreen(
                        state = state,
                        phase = phase,
                        route = if (riding) rideRoute else route,
                        ride = ride,
                        // Linked, the ride knows everyone, also riders only the host has saved.
                        partner = ride.partnerName.takeIf { linkOn && ride.linkUp } ?: groupName(group.map { it.name }),
                        myName = prefs.myName,
                        myPic = myPic,
                        onMyPic = {
                            prefs.myPic = it
                            myPic = it
                            // Links again, which is how the others get to see it.
                            if (partnerList.isNotEmpty()) RideService.send(this, RideService.ACTION_ARM)
                        },
                        helmetPic = helmetPic,
                        onHelmetPic = { h, pic ->
                            prefs.setHelmetPic(h, pic)
                            if (h == helmet) helmetPic = pic
                        },
                        partners = partnerList,
                        onAddRider = { RideService.addRider(this, it) },
                        onSaveRider = { RideService.saveRider(this, it.id) },
                        onRemoveRider = { RideService.removeRider(this, it.id) },
                        onMuteMic = { RideService.setMicMuted(this, it) },
                        onMuteAll = { RideService.setAllMuted(this, it) },
                        onMute = { r, on -> RideService.setMuted(this, r.id, on) },
                        onConnectTo = { p ->
                            group = listOf(p)
                            linkOn = true
                            RideService.connect(this, p)
                        },
                        permsDeniedBefore = permsDeniedBefore,
                        onAskPermissions = { askPermissions.launch(PhoneState.neededPermissions()) },
                        onHangUp = { PocService.send(this, PocService.ACTION_HANG_UP) },
                        onPair = { goTo(Screen.Pair) },
                        onStartRide = { RideService.send(this, RideService.ACTION_START_RIDE) },
                        onHangUpRide = { RideService.send(this, RideService.ACTION_HANG_UP) },
                        linkOn = linkOn,
                        onConnect = {
                            linkOn = true
                            // The whole group again, not just the first of them.
                            prefs.linkOn = true
                            RideService.send(this, RideService.ACTION_ARM)
                        },
                        onDisconnect = {
                            prefs.linkOn = false
                            linkOn = false
                            RideService.send(this, RideService.ACTION_DISCONNECT)
                        },
                        onOpenSettings = { goTo(Screen.Settings) },
                        onOpenHelmetCheck = { goTo(Screen.HelmetCheck) },
                        modifier = body,
                        linkError = linkError.takeIf { !ride.linkUp },
                    )
                }
                Screen.Settings -> SettingsScreen(
                    prefs = prefs,
                    state = state,
                    partners = partnerList,
                    riding = riding,
                    onKeepScreenOnChanged = { applyKeepScreenOn(busy) },
                    onNameChanged = { sendOnLeave(RideService.ACTION_ARM) },
                    onPair = { goTo(Screen.Pair) },
                    onForgetPartner = { p ->
                        RideService.forget(this, p)
                        partnerList = partnerList.filter { it.deviceId != p.deviceId }
                    },
                    onOpenLog = { goTo(Screen.Log) },
                    onOpenHelmetCheck = { goTo(Screen.HelmetCheck) },
                    modifier = body.verticalScroll(rememberScrollState()),
                )
                Screen.Pair -> {
                    var confirmed by remember { mutableStateOf(false) }
                    DisposableEffect(Unit) {
                        // Rotating keeps the search going: a partner who already tapped Confirm no longer announces
                        // itself, so a fresh search would never find it again.
                        if (RideService.pairCandidates.value.isEmpty()) RideService.send(this@MainActivity, RideService.ACTION_PAIR)
                        onDispose { if (!confirmed && !isChangingConfigurations) sendOnLeave(RideService.ACTION_PAIR_STOP) }
                    }
                    PairScreen(
                        myId = partners.myDeviceId(),
                        myName = prefs.myName,
                        found = found,
                        missing = state.missing,
                        error = linkError,
                        onConfirm = {
                            confirmed = true
                            prefs.linkOn = true
                            linkOn = true
                            RideService.confirmPair(this@MainActivity, it)
                            // Shown at once; whether they join or replace the group is for the service to say.
                            partners.save(it)
                            refresh()
                            screen = Screen.Home
                        },
                        modifier = body.verticalScroll(rememberScrollState()),
                    )
                }
                Screen.HelmetCheck -> HelmetCheckScreen(
                    canTest = state.permsGranted,
                    callIdle = !busy,
                    onStartCall = { PocService.send(this, PocService.ACTION_START) },
                    modifier = body.verticalScroll(rememberScrollState()),
                )
                Screen.Log -> LogScreen(lines, onClear = { PocService.lines.value = emptyList() }, modifier = body)
            }
        }
    }

    private companion object {
        const val KEY_PERMS_DENIED = "perms_denied_before"
    }
}
