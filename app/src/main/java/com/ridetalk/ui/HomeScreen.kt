package com.ridetalk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ridetalk.service.RideUiState
import com.ridetalk.update.UpdateBanner

/**
 * What's left to set up on this phone. Only problems are listed, each a full-width row you tap to fix;
 * when nothing is left it shrinks to a single "all set" line.
 */
@Composable
fun SetupList(s: PhoneState, permsDeniedBefore: Boolean, onAskPermissions: () -> Unit) {
    val c = LocalContext.current
    val left = setupLeft(s)
    val tick = LocalStatusColors.current.tick
    if (left.isEmpty()) {
        Section(null) {
            SettingRow(
                "Phone and helmet are set up",
                "Bluetooth, helmet, permissions, Wi-Fi, location and battery are all good.",
                icon = Icons.Filled.CheckCircle,
                iconTint = tick,
            )
        }
        return
    }
    val warn = MaterialTheme.colorScheme.error
    Section(if (left.size == 1) "1 thing to set up" else "${left.size} things to set up") {
        for (item in left) when (item) {
            Setup.Bluetooth -> SettingRow(
                "Turn on Bluetooth", "Your helmet needs it.", Icons.Filled.Warning, warn,
            ) { PhoneSettings.bluetooth(c) }
            Setup.Helmet -> SettingRow(
                if (s.helmet == null) "Connect your helmet" else "Allow calls on ${s.helmet.name}",
                if (s.helmet == null) "Turn the headset on. If it's new, pair it in Bluetooth settings first."
                else "It's connected for music only. Turn on Calls for it in Bluetooth settings.",
                Icons.Filled.Warning, warn,
            ) { PhoneSettings.bluetooth(c) }
            Setup.Permissions -> SettingRow(
                "Allow permissions",
                "Microphone, nearby devices, phone and notifications." + if (permsDeniedBefore) " Opens app settings." else "",
                Icons.Filled.Warning, warn,
            ) { if (permsDeniedBefore) PhoneSettings.appDetails(c) else onAskPermissions() }
            Setup.Wifi -> SettingRow(
                "Turn on Wi-Fi", "It links the two phones. No network or internet is needed.", Icons.Filled.Warning, warn,
            ) { PhoneSettings.wifi(c) }
            Setup.Location -> SettingRow(
                "Turn on Location", "Android needs it to find the other phone nearby.", Icons.Filled.Warning, warn,
            ) { PhoneSettings.location(c) }
            Setup.Battery -> SettingRow(
                "Let RideTalk run in your pocket", "Without this, Android may stop it when the screen is off.", Icons.Filled.Warning, warn,
            ) { PhoneSettings.battery(c) }
        }
    }
}

/** The one big button at the bottom of the hero: Hang up during a call, otherwise Start ride or Pair. */
@Composable
private fun MainAction(text: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = if (danger) {
            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
        } else ButtonDefaults.buttonColors(),
        modifier = Modifier.fillMaxWidth().height(64.dp),
    ) { Text(text, style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun Hint(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
)

@Composable
fun HomeScreen(
    state: PhoneState,
    phase: CallPhase,
    route: String?,
    ride: RideUiState,
    linkOn: Boolean,
    partner: String?,
    autoAnswerIn: Int?,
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(4.dp))
        StatusCard(
            rideHeadline(ride.state, partner ?: ride.partnerName ?: "your partner")
                ?: homeHeadline(phase, state, partner, ride.linkUp, route, autoAnswerIn, linkOn),
        )

        // During a ride (or the helmet test call) the screen is just the status and Hang up.
        when {
            riding -> {
                MainAction("Hang up", danger = true, onClick = onHangUpRide)
                OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("End ride and disconnect")
                }
                return@Column
            }
            testCall -> {
                MainAction("Hang up", danger = true, onClick = onHangUp)
                return@Column
            }
            partner == null -> {
                val ready = state.missing.isEmpty()
                MainAction("Pair with partner", enabled = ready, onClick = onPair)
                Hint(
                    if (ready) "Do this once. You both tap Pair and check that you see the same code."
                    else "Finish the setup below first, then pair with your partner's phone.",
                )
            }
            !linkOn -> {
                MainAction("Connect to $partner", onClick = onConnect)
                Hint("RideTalk stays disconnected from $partner's phone until you tap Connect.")
            }
            else -> {
                val blocker = startRideBlocker(partner, linkOn, ride.linkUp)
                MainAction("Start ride", enabled = blocker == null, onClick = onStartRide)
                // When the phones are still looking for each other, the status card already says so.
                if (blocker == null) {
                    Hint("Both phones join the call straight away. No helmet? The phone's speaker, or wired earphones, are used.")
                }
                TextButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) { Text("Disconnect from $partner") }
            }
        }

        UpdateBanner(onOpenSettings)
        SetupList(state, permsDeniedBefore, onAskPermissions)
        Section(null) {
            SettingRow("Check your helmet", "Speaker, microphone and a test call.", onClick = onOpenHelmetCheck)
        }
        Spacer(Modifier.height(24.dp))
    }
}
