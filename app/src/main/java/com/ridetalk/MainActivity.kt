package com.ridetalk

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ridetalk.debug.PocService
import com.ridetalk.pairing.Partner
import com.ridetalk.pairing.PartnerStore
import com.ridetalk.service.RideService
import com.ridetalk.ui.PairScreen
import com.ridetalk.ui.rideActive
import com.ridetalk.ui.AppPrefs
import com.ridetalk.ui.CallPhase
import com.ridetalk.ui.HomeScreen
import com.ridetalk.ui.LogScreen
import com.ridetalk.ui.PhoneState
import com.ridetalk.ui.RideTalkTheme
import com.ridetalk.ui.SettingsScreen
import com.ridetalk.ui.secondsUntil
import kotlinx.coroutines.delay

private enum class Screen(val title: String) { Home("RideTalk"), Settings("Settings"), Log("Test log"), Pair("Pair with partner") }

class MainActivity : ComponentActivity() {

    private lateinit var prefs: AppPrefs
    private lateinit var partners: PartnerStore
    private var partner by mutableStateOf<Partner?>(null)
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
        if (PocService.lines.value.isEmpty()) {
            PocService.log("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        }
        refresh()
        if (savedInstanceState == null && phoneState?.permsGranted != true) askPermissions.launch(PhoneState.neededPermissions())
        setContent { RideTalkTheme { App() } }
    }

    private fun refresh() {
        phoneState = PhoneState.read(this)
        partner = partners.get()
    }

    private fun applyKeepScreenOn(busy: Boolean) {
        if (prefs.keepScreenOn && busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun App() {
        var screen by rememberSaveable { mutableStateOf(Screen.Home) }
        val phase by PocService.phase.collectAsStateWithLifecycle()
        val route by PocService.audioRoute.collectAsStateWithLifecycle()
        val lines by PocService.lines.collectAsStateWithLifecycle()
        val ride by RideService.state.collectAsStateWithLifecycle()
        val found by RideService.pairCandidates.collectAsStateWithLifecycle()
        val linkError by RideService.error.collectAsStateWithLifecycle()
        val riding = rideActive(ride.state)
        val busy = riding || phase != CallPhase.Idle
        val permsGranted = phoneState?.permsGranted == true
        val autoAnswerAt by PocService.autoAnswerAt.collectAsStateWithLifecycle()
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(autoAnswerAt) {
            while (autoAnswerAt != null) {
                now = System.currentTimeMillis()
                delay(250)
            }
        }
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
        // With a partner, keep the link armed so a ride from either phone rings both helmets.
        LaunchedEffect(permsGranted, partner, linkOn) {
            if (permsGranted && partner != null && linkOn) RideService.send(this@MainActivity, RideService.ACTION_ARM)
        }
        // A ride takes over the screen whatever page was open.
        LaunchedEffect(riding) { if (riding) screen = Screen.Home }
        BackHandler(enabled = screen != Screen.Home) {
            screen = if (screen == Screen.Log) Screen.Settings else Screen.Home
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(screen.title) },
                    navigationIcon = {
                        if (screen != Screen.Home) {
                            IconButton(onClick = {
                                screen = if (screen == Screen.Log) Screen.Settings else Screen.Home
                            }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                        } else {
                            Image(
                                painterResource(R.drawable.ic_logo),
                                contentDescription = null,
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp).size(36.dp),
                            )
                        }
                    },
                    actions = {
                        if (screen == Screen.Home) IconButton(onClick = { screen = Screen.Settings }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    },
                )
            },
        ) { inner ->
            val state = phoneState ?: return@Scaffold
            val body = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp)
            when (screen) {
                Screen.Home -> HomeScreen(
                    state = state,
                    phase = phase,
                    route = route,
                    ride = ride,
                    partner = partner?.name,
                    autoAnswerIn = secondsUntil(autoAnswerAt, now),
                    permsDeniedBefore = permsDeniedBefore,
                    onAskPermissions = { askPermissions.launch(PhoneState.neededPermissions()) },
                    onRing = { PocService.send(this, PocService.ACTION_RING) },
                    onHangUp = { PocService.send(this, PocService.ACTION_HANG_UP) },
                    onPair = { screen = Screen.Pair },
                    onStartRide = { RideService.send(this, RideService.ACTION_START_RIDE) },
                    onHangUpRide = { RideService.send(this, RideService.ACTION_HANG_UP) },
                    linkOn = linkOn,
                    onConnect = {
                        prefs.linkOn = true
                        linkOn = true
                    },
                    onDisconnect = {
                        prefs.linkOn = false
                        linkOn = false
                        RideService.send(this, RideService.ACTION_DISCONNECT)
                    },
                    onOpenSettings = { screen = Screen.Settings },
                    modifier = body.verticalScroll(rememberScrollState()),
                )
                Screen.Settings -> SettingsScreen(
                    prefs = prefs,
                    state = state,
                    partner = partner?.name,
                    riding = riding,
                    onKeepScreenOnChanged = { applyKeepScreenOn(busy) },
                    onNameChanged = { RideService.send(this, RideService.ACTION_ARM) },
                    onPair = { screen = Screen.Pair },
                    onForgetPartner = {
                        RideService.send(this, RideService.ACTION_FORGET)
                        partners.clear()
                        refresh()
                    },
                    onOpenLog = { screen = Screen.Log },
                    modifier = body.verticalScroll(rememberScrollState()),
                )
                Screen.Pair -> {
                    var confirmed by remember { mutableStateOf(false) }
                    DisposableEffect(Unit) {
                        RideService.send(this@MainActivity, RideService.ACTION_PAIR)
                        onDispose { if (!confirmed) RideService.send(this@MainActivity, RideService.ACTION_PAIR_STOP) }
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
                            partners.set(it)
                            refresh()
                            screen = Screen.Home
                        },
                        modifier = body.verticalScroll(rememberScrollState()),
                    )
                }
                Screen.Log -> LogScreen(lines, onClear = { PocService.lines.value = emptyList() }, modifier = body)
            }
        }
    }
}
