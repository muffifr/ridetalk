package com.ridetalk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ridetalk.pairing.Partner
import com.ridetalk.pairing.PicColor
import com.ridetalk.pairing.PicIcon
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.service.RideUiState
import com.ridetalk.service.Rider
import com.ridetalk.update.UpdateBanner

/**
 * What's left to set up on this phone. Only problems are listed, each a full-width row you tap to fix;
 * when nothing is left the list is gone (the status at the top already says so).
 */
@Composable
fun SetupList(s: PhoneState, permsDeniedBefore: Boolean, onAskPermissions: () -> Unit) {
    val c = LocalContext.current
    val left = setupLeft(s)
    if (left.isEmpty()) return
    val t = tone(StatusKind.Attention)
    @Composable
    fun Fix(title: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) =
        SettingRow(title, detail, icon, iconTint = t.strong, iconContainer = t.container, onClick = onClick)

    Section(if (left.size == 1) "1 thing to set up" else "${left.size} things to set up") {
        left.forEachIndexed { i, item ->
            if (i > 0) RowDivider()
            when (item) {
                Setup.Bluetooth -> Fix("Turn on Bluetooth", "Your helmet needs it.", RideIcons.Bluetooth) { PhoneSettings.bluetooth(c) }
                Setup.Helmet -> Fix(
                    if (s.helmet == null) "Connect your helmet" else "Allow calls on ${s.helmet.name}",
                    if (s.helmet == null) "Turn the headset on. If it's new, pair it in Bluetooth settings first."
                    else "It's connected for music only. Turn on Calls for it in Bluetooth settings.",
                    RideIcons.Headset,
                ) { PhoneSettings.bluetooth(c) }
                Setup.Permissions -> Fix(
                    "Allow permissions",
                    "Microphone, nearby devices, phone and notifications." + if (permsDeniedBefore) " Opens app settings." else "",
                    Icons.Filled.Lock,
                ) { if (permsDeniedBefore) PhoneSettings.appDetails(c) else onAskPermissions() }
                Setup.Wifi -> Fix("Turn on Wi-Fi", "It links the two phones. No network or internet is needed.", RideIcons.Wifi) {
                    PhoneSettings.wifi(c)
                }
                Setup.Location -> Fix("Turn on Location", "Android needs it to find the other phone nearby.", Icons.Filled.LocationOn) {
                    PhoneSettings.location(c)
                }
                Setup.Battery -> Fix("Let RideTalk run in your pocket", "Without this, Android may stop it when the screen is off.", RideIcons.Battery) {
                    PhoneSettings.battery(c)
                }
            }
        }
    }
}

/**
 * The ride panel at the top of Home: the linked devices, one pill and one sentence on where things stand,
 * and the one action. Modelled on a phone app's call screen and Zello's single talk button.
 */
@Composable
private fun RideHero(
    network: @Composable () -> Unit,
    pill: Pill,
    headline: Headline,
    live: Boolean,
    actions: @Composable () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            network()
            StatusPill(pill.label, pill.kind)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    headline.title,
                    style = if (live) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    headline.detail,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            actions()
        }
    }
}

@Composable
private fun Hint(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
)

/** Under the network picture during a ride: how to mute there, and everyone at once in a group. */
@Composable
private fun MuteAll(ride: RideUiState, onMuteAll: (Boolean) -> Unit) {
    Hint("Tap a picture to mute or unmute. You're in the middle.")
    if (ride.riders.size < 2) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val button = Modifier.weight(1f).heightIn(min = 52.dp)
        QuietButton("Mute all", { onMuteAll(true) }, button, enabled = ride.riders.any { it.canMute && !it.muted })
        QuietButton("Unmute all", { onMuteAll(false) }, button, enabled = ride.riders.any { it.canMute && it.muted })
    }
}

/** Where the sound goes during a ride: a quiet line under Hang up. */
@Composable
private fun AudioLine(state: PhoneState) {
    val helmet = state.helmet?.takeIf { it.callAudio }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            if (helmet != null) RideIcons.Headset else RideIcons.VolumeUp,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            if (helmet != null) "  Sound on ${helmet.name}" else "  Sound on the phone or its earphones",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun HomeScreen(
    state: PhoneState,
    phase: CallPhase,
    route: String?,
    ride: RideUiState,
    linkOn: Boolean,
    partner: String?,
    /** This rider, in the middle of the network picture. */
    myName: String,
    myPic: ProfilePic,
    /** The picture chosen for the helmet that's connected now. */
    helmetPic: ProfilePic? = null,
    onMyPic: (ProfilePic) -> Unit = {},
    onHelmetPic: (String, ProfilePic) -> Unit = { _, _ -> },
    /** Every saved partner. */
    partners: List<Partner> = emptyList(),
    onConnectTo: (Partner) -> Unit = {},
    onAddRider: (Partner) -> Unit = {},
    onSaveRider: (Rider) -> Unit = {},
    onRemoveRider: (Rider) -> Unit = {},
    onMute: (Rider, Boolean) -> Unit = { _, _ -> },
    onMuteAll: (Boolean) -> Unit = {},
    onMuteMic: (Boolean) -> Unit = {},
    permsDeniedBefore: Boolean,
    onAskPermissions: () -> Unit,
    onHangUp: () -> Unit,
    onPair: () -> Unit,
    onStartRide: () -> Unit,
    onHangUpRide: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHelmetCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val riding = rideActive(ride.state)
    val testCall = phase != CallPhase.Idle
    val who = partner ?: ride.partnerName
    val headline = rideHeadline(ride.state, who ?: "your partner", group = ride.riders.size > 1, hosting = ride.hosting, micMuted = ride.micMuted, mutedBy = ride.mutedBy)
        ?: homeHeadline(phase, state, partner, ride.linkUp, route, linkOn = linkOn)
    val pill = heroPill(ride.state, phase, headline.kind, partner, linkOn, ride.linkUp, ride.micMuted)

    // With a group already, a tap on another partner can mean add them or switch to them, so ask.
    var picked by remember { mutableStateOf<Partner?>(null) }
    fun pick(p: Partner) = if (linkOn && ride.riders.isNotEmpty()) picked = p else onConnectTo(p)
    picked?.let { p -> AddOrSwitchDialog(p, ride, onAddRider, onConnectTo, onDismiss = { picked = null }) }

    var pickingMine by rememberSaveable { mutableStateOf(false) }
    if (pickingMine) PicPickerDialog(myName, myPic, { pickingMine = false; onMyPic(it) }, { pickingMine = false })
    /** The helmet whose picture is being chosen. */
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    pickingFor?.let { h ->
        PicPickerDialog(
            h, helmetPic ?: ProfilePic(PicIcon.Headset, PicColor.Slate), { pickingFor = null; onHelmetPic(h, it) }, { pickingFor = null },
            title = "Helmet icon", note = "Only this phone shows it. Each helmet keeps its own.",
        )
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(4.dp))
        RideHero(
            network = {
                val busy = riding || testCall
                RiderNetwork(
                    myName, myPic,
                    networkNodes(ride, partners, linkOn, state.helmet, busy),
                    onPartner = ::pick,
                    onMute = onMute.takeIf { riding },
                    micMuted = ride.micMuted,
                    onMuteMic = onMuteMic.takeIf { riding },
                    // Between calls only: on the road a stray tap shouldn't open a picker.
                    onMyPic = { pickingMine = true }.takeIf { !busy },
                    helmetPic = helmetPic,
                    onHelmetPic = { pickingFor = state.helmet?.name }.takeIf { !busy },
                    onAdd = onPair.takeIf { !busy && state.missing.isEmpty() },
                )
                if (riding) MuteAll(ride, onMuteAll)
            },
            pill = pill,
            headline = headline,
            live = riding || testCall,
        ) {
            // During a ride (or the helmet test call) the screen is just the status and Hang up.
            when {
                riding -> {
                    BigActionButton("Hang up", RideIcons.CallEnd, onClick = onHangUpRide, danger = true)
                    AudioLine(state)
                    QuietButton("End ride and disconnect", onDisconnect, Modifier.fillMaxWidth().heightIn(min = 52.dp))
                }
                testCall -> BigActionButton("Hang up", RideIcons.CallEnd, onClick = onHangUp, danger = true)
                partner == null -> {
                    val ready = state.missing.isEmpty()
                    BigActionButton("Pair with partner", RideIcons.Link, onClick = onPair, enabled = ready)
                    Hint(
                        if (ready) "Do this once. You both tap Pair and check that you see the same code."
                        else "Finish the setup below first, then pair with your partner's phone.",
                    )
                }
                !linkOn -> BigActionButton("Connect to $partner", RideIcons.Link, onClick = onConnect)
                else -> {
                    val blocker = startRideBlocker(partner, linkOn, ride.linkUp)
                    BigActionButton("Start ride", RideIcons.Motorcycle, onClick = onStartRide, enabled = blocker == null)
                    TextButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Disconnect from $partner")
                    }
                }
            }
        }
        if (riding) {
            RidersOnRide(ride, partners, onSaveRider, onAddRider, onPair)
            RideVolumeCard()
        }
        if (riding || testCall) return@Column

        UpdateBanner(onOpenSettings)
        SetupList(state, permsDeniedBefore, onAskPermissions)
        if (partners.isNotEmpty()) {
            PartnerList(
                partners, ride, linkOn, canPair = state.missing.isEmpty(),
                onPick = ::pick, onRemoveRider = onRemoveRider, onPair = onPair,
            )
        }
        Section(null) {
            SettingRow(
                "Check your helmet",
                "Speaker, microphone and a test call.",
                icon = RideIcons.Headset,
                iconTint = MaterialTheme.colorScheme.primary,
                iconContainer = MaterialTheme.colorScheme.primaryContainer,
                onClick = onOpenHelmetCheck,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
