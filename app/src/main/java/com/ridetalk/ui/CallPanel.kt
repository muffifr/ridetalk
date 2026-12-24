package com.ridetalk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ridetalk.pairing.Partner
import com.ridetalk.service.RideUiState
import com.ridetalk.service.Rider
import com.ridetalk.service.groupName
import com.ridetalk.session.State

/**
 * The whole screen during a ride, laid out like the iPhone's call screen: who, one line on how it's going,
 * the riders, and three round buttons. Everything else waits behind Volume and Riders.
 */
@Composable
fun CallPanel(
    ride: RideUiState,
    who: String,
    pill: Pill,
    /** What the rider should know when the call isn't simply on. */
    detail: String?,
    soundOn: String,
    partners: List<Partner>,
    network: @Composable () -> Unit,
    onMuteAll: (Boolean) -> Unit,
    onSave: (Rider) -> Unit,
    onAddRider: (Partner) -> Unit,
    onPairNew: () -> Unit,
    onHangUp: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var volumeOpen by rememberSaveable { mutableStateOf(false) }
    var ridersOpen by rememberSaveable { mutableStateOf(false) }
    if (volumeOpen) Sheet({ volumeOpen = false }) { RideVolumeCard() }
    if (ridersOpen) Sheet({ ridersOpen = false }) {
        RidersOnRide(ride, partners, onSave, { ridersOpen = false; onAddRider(it) }, { ridersOpen = false; onPairNew() })
    }

    val details: @Composable (Modifier) -> Unit = { m ->
        Column(
            m.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(who, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).background(tone(pill.kind).strong, CircleShape))
                    Text(
                        if (ride.state == State.Live) "${pill.label} · $soundOn" else pill.label,
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }

            network()

            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tap yourself or a rider to mute", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                if (ride.riders.size > 1) {
                    val reachable = ride.riders.filter { it.canMute }
                    val mute = reachable.isEmpty() || reachable.any { !it.muted }
                    QuietButton(if (mute) "Mute all" else "Unmute all", { onMuteAll(mute) }, Modifier.heightIn(min = 56.dp), enabled = reachable.isNotEmpty())
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val unsaved = ride.riders.filter { r -> partners.none { it.deviceId == r.id } }
                if (unsaved.isNotEmpty()) TextButton({ ridersOpen = true }, Modifier.heightIn(min = 48.dp)) {
                    Text("Save ${groupName(unsaved.map { it.name })} as ${if (unsaved.size > 1) "partners" else "a partner"}", textAlign = TextAlign.Center)
                }
                TextButton(onDisconnect, Modifier.heightIn(min = 48.dp)) {
                    Text(if (ride.riders.size > 1 && !ride.hosting) "Leave and disconnect" else "End ride and disconnect", color = cs.onSurfaceVariant)
                }
            }
        }
    }
    val buttons: @Composable (Modifier) -> Unit = { m ->
        Row(m, verticalAlignment = Alignment.Top) {
            val side = Modifier.weight(1f)
            CallButton("Volume", RideIcons.VolumeUp, side, onClick = { volumeOpen = true })
            CallButton(
                hangUpLabel(ride), RideIcons.CallEnd, side, size = 84.dp,
                container = cs.error, content = cs.onError, onClick = onHangUp,
            )
            CallButton("Riders", Icons.Filled.Add, side, onClick = { ridersOpen = true })
        }
    }

    // The three buttons stay put: Hang up must never need scrolling. Under the riders, or beside them on a phone
    // held sideways, where there is no room for both.
    BoxWithConstraints(modifier.padding(bottom = 12.dp)) {
        if (maxHeight < 400.dp && maxWidth >= 560.dp) Row(verticalAlignment = Alignment.CenterVertically) {
            details(Modifier.weight(1f).fillMaxHeight())
            buttons(Modifier.width(280.dp))
        } else Column {
            details(Modifier.weight(1f).fillMaxWidth())
            buttons(Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }
}

/** What the red button does: only the host's ends a group ride for everyone. */
fun hangUpLabel(ride: RideUiState) = when {
    ride.riders.size < 2 -> "Hang up"
    ride.hosting -> "End for all"
    else -> "Leave"
}

/** A round button with its name under it, big enough for a glove. */
@Composable
private fun CallButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 68.dp,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(MaterialTheme.shapes.large).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // One height for all three, so the smaller ones sit level with the red one.
        Box(Modifier.heightIn(min = 84.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(size).background(container, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(size * 0.42f))
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onClose: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content() }
    }
}
