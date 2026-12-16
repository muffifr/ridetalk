package com.ridetalk.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ridetalk.R
import com.ridetalk.pairing.Partner
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.service.RideUiState
import com.ridetalk.update.UpdateBanner

/**
 * What's left to set up on this phone. Only problems are listed, each a full-width row you tap to fix;
 * when nothing is left the list is gone (the glance tiles already say "Ready").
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

/** The partner's avatar, or the logo before there is a partner; during a call it sits in soft rings. */
@Composable
private fun HeroPicture(name: String?, pic: ProfilePic?, size: Dp, ring: Color?, halo: Color?) {
    Box(contentAlignment = Alignment.Center) {
        if (halo != null) {
            Box(Modifier.size(size + 64.dp).clip(CircleShape).background(halo.copy(alpha = 0.08f)))
            Box(Modifier.size(size + 32.dp).clip(CircleShape).background(halo.copy(alpha = 0.16f)))
        }
        if (name != null) Avatar(name, size, ring = ring, pic = pic)
        else Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(size))
    }
}

/**
 * The ride panel at the top of Home: who you ride with, one pill and one sentence on where things stand,
 * and the one action. Modelled on a phone app's call screen and Zello's single talk button.
 */
@Composable
private fun RideHero(
    picture: String?,
    picturePic: ProfilePic?,
    pill: Pill,
    headline: Headline,
    live: Boolean,
    actions: @Composable () -> Unit,
) {
    val t = tone(pill.kind)
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (live) 32.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HeroPicture(
                picture,
                picturePic,
                size = if (live) 112.dp else 88.dp,
                ring = if (picture != null) t.strong else null,
                halo = if (live) t.strong else null,
            )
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

/**
 * Helmet, partner link and phone, side by side, like a headset app's device status.
 * On narrow screens (or with very large text) the three would squeeze their words, so they stack as rows.
 */
@Composable
private fun GlanceRow(g: GlanceStrip) {
    val items = listOf(
        RideIcons.Headset to g.helmet,
        (if (g.partner.kind == null) RideIcons.LinkOff else RideIcons.Link) to g.partner,
        RideIcons.Smartphone to g.phone,
    )
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / scale >= 340.dp) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((icon, it) in items) GlanceTile(icon, it.label, it.value, it.kind, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Section(null) {
                items.forEachIndexed { i, (icon, it) ->
                    if (i > 0) RowDivider()
                    val t = it.kind?.let { k -> tone(k) }
                    SettingRow(
                        it.label, it.value, icon,
                        iconTint = t?.strong, iconContainer = t?.container,
                    )
                }
            }
        }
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
            if (helmet != null) "  Sound on ${helmet.name}" else "  Sound on the phone",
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
    partnerPic: ProfilePic? = null,
    /** Every saved partner; the current one is [currentId]. */
    partners: List<Partner> = emptyList(),
    currentId: String? = null,
    onConnectTo: (Partner) -> Unit = {},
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
    val headline = rideHeadline(ride.state, who ?: "your partner")
        ?: homeHeadline(phase, state, partner, ride.linkUp, route, linkOn = linkOn)
    val pill = heroPill(ride.state, phase, headline.kind, partner, linkOn, ride.linkUp)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(4.dp))
        RideHero(
            picture = if (testCall && !riding) null else who,
            picturePic = partnerPic,
            pill = pill,
            headline = headline,
            live = riding || testCall,
        ) {
            // During a ride (or the helmet test call) the screen is just the status and Hang up.
            when {
                riding -> {
                    BigActionButton("Hang up", RideIcons.CallEnd, onClick = onHangUpRide, danger = true)
                    AudioLine(state)
                    OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text("End ride and disconnect")
                    }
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
        if (riding) RideVolumeCard()
        if (riding || testCall) return@Column

        UpdateBanner(onOpenSettings)
        GlanceRow(glanceStrip(state, partner, linkOn, ride.linkUp))
        SetupList(state, permsDeniedBefore, onAskPermissions)
        if (partners.isNotEmpty()) {
            PartnerList(partners, currentId, linkOn, ride.linkUp, canPair = state.missing.isEmpty(), onConnectTo, onPair)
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

/**
 * Every saved partner. Tap one to connect to it: the phone says goodbye to the current partner first.
 * The current partner's row shows the link instead.
 */
@Composable
private fun PartnerList(
    partners: List<Partner>,
    currentId: String?,
    linkOn: Boolean,
    linkUp: Boolean,
    canPair: Boolean,
    onConnectTo: (Partner) -> Unit,
    onPair: () -> Unit,
) {
    Section("Your partners") {
        partners.forEachIndexed { i, p ->
            if (i > 0) RowDivider()
            val current = linkOn && p.deviceId == currentId
            SettingRow(
                p.name,
                partnerRowDetail(current, linkUp),
                leading = { Avatar(p.name, 40.dp, pic = p.pic) },
                onClick = if (current) null else ({ onConnectTo(p) }),
            )
        }
        RowDivider()
        SettingRow("Pair a new partner", "Add someone else. Your saved partners stay.", RideIcons.Link, enabled = canPair, onClick = onPair)
    }
}
