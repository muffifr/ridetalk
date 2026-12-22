package com.ridetalk.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ridetalk.pairing.MAX_RIDERS
import com.ridetalk.pairing.Partner
import com.ridetalk.service.RideUiState
import com.ridetalk.service.Rider

private fun List<Partner>.notIn(ride: RideUiState) = filter { p -> ride.riders.none { it.id == p.deviceId } }

/**
 * During a ride: everyone in it, each with a mute button and, for those not in the partner list yet, a save button.
 * Then who can still be added: saved partners, or someone new.
 */
@Composable
fun RidersOnRide(
    ride: RideUiState,
    partners: List<Partner>,
    onMute: (Rider, Boolean) -> Unit,
    onSave: (Rider) -> Unit,
    onAddRider: (Partner) -> Unit,
    onPairNew: () -> Unit,
) {
    /** Saved on this screen; the partner list itself follows a moment later. */
    var justSaved by remember { mutableStateOf(emptySet<String>()) }
    if (ride.riders.isNotEmpty()) Section("On this ride") {
        ride.riders.forEachIndexed { i, r ->
            if (i > 0) RowDivider()
            val saved = r.id in justSaved || partners.any { it.deviceId == r.id }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SettingRow(r.name, saveDetail(r, saved, r.id in justSaved) ?: riderDetail(r, riding = true), leading = { Avatar(r.name, 40.dp, pic = r.pic) })
                }
                if (!saved) {
                    FilledTonalButton(
                        onClick = { justSaved = justSaved + r.id; onSave(r) },
                        modifier = Modifier.padding(end = 8.dp).heightIn(min = 56.dp).semantics { contentDescription = "Save ${r.name} as a partner" },
                    ) { Text("Save") }
                }
                MuteButton(r, onMute)
            }
        }
    }
    val full = ride.riders.size >= MAX_RIDERS - 1
    if (!full) Section("Add to this ride") {
        if (!ride.canAddRider) {
            SettingRow("Ask ${ride.riders.first().name} to add someone", "They host this ride, so only they can add riders.", RideIcons.Link)
            return@Section
        }
        // Not while the link is down: the phones are busy finding each other, and a guest doesn't know the group then.
        partners.notIn(ride).forEach { p ->
            SettingRow(
                p.name,
                // A guest links again as the host.
                if (ride.hosting) "Tap to add" else "Tap to add. The call drops for a few seconds.",
                leading = { Avatar(p.name, 40.dp, pic = p.pic) },
                enabled = ride.linkUp,
                onClick = { onAddRider(p) },
            )
            RowDivider()
        }
        SettingRow(
            "Pair someone new",
            if (ride.linkUp) "The call goes on while you pair. They tap Pair on their phone too." else "When the ride is connected again.",
            RideIcons.Link, enabled = ride.linkUp, onClick = onPairNew,
        )
    }
}

/** Big enough for a glove. Mutes the rider on this phone only. */
@Composable
private fun MuteButton(r: Rider, onMute: (Rider, Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    FilledIconToggleButton(
        checked = r.muted,
        onCheckedChange = { onMute(r, it) },
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface,
            checkedContainerColor = cs.error, checkedContentColor = cs.onError,
        ),
        modifier = Modifier.padding(end = 12.dp).size(56.dp),
    ) {
        Icon(if (r.muted) RideIcons.VolumeOff else RideIcons.VolumeUp, contentDescription = "Mute ${r.name}")
    }
}

/**
 * Between rides: the group first, then every other saved partner. Tapping one of those ([onPick]) connects to them,
 * or, when there is a group already, asks whether to add them or switch to them ([AddOrSwitchDialog]).
 */
@Composable
fun PartnerList(
    partners: List<Partner>,
    ride: RideUiState,
    linkOn: Boolean,
    canPair: Boolean,
    onPick: (Partner) -> Unit,
    onRemoveRider: (Rider) -> Unit,
    onPair: () -> Unit,
) {
    var removing by remember { mutableStateOf<Rider?>(null) }
    val group = if (linkOn) ride.riders else emptyList()
    val others = if (linkOn) partners.notIn(ride) else partners

    if (group.isNotEmpty()) Section(if (group.size > 1) "Your group" else "Riding with") {
        group.forEachIndexed { i, r ->
            if (i > 0) RowDivider()
            SettingRow(
                r.name,
                riderDetail(r, riding = false) + if (!ride.hosting && i == 0 && group.size > 1) ", hosts the group" else "",
                leading = { Avatar(r.name, 40.dp, pic = r.pic) },
                onClick = if (ride.hosting && group.size > 1) ({ removing = r }) else null,
            )
        }
    }
    Section(if (group.isEmpty()) "Your partners" else "Add a rider") {
        others.forEach { p ->
            SettingRow(
                p.name,
                if (group.isEmpty()) "Tap to connect" else "Tap to add or switch",
                leading = { Avatar(p.name, 40.dp, pic = p.pic) },
                onClick = { onPick(p) },
            )
            RowDivider()
        }
        SettingRow("Pair a new partner", "Add someone else. Your saved partners stay.", RideIcons.Link, enabled = canPair, onClick = onPair)
    }

    removing?.let { r ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${r.name} from the group?") },
            text = { Text("${r.name} stays a saved partner. You can add them again any time.") },
            confirmButton = { TextButton(onClick = { removing = null; onRemoveRider(r) }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

/** A tap on a partner while there is a group: ride with everyone, or only with [p]. */
@Composable
fun AddOrSwitchDialog(p: Partner, ride: RideUiState, onAdd: (Partner) -> Unit, onSwitch: (Partner) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ride with ${p.name}?") },
        text = {
            Text(
                when {
                    ride.canAddRider -> "Add ${p.name} to ride with ${ride.partnerName} too, or switch and ride with ${p.name} only."
                    !ride.hosting -> "Only ${ride.riders.firstOrNull()?.name}, who hosts the group, can add riders. You can leave the group and ride with ${p.name}."
                    else -> "A ride holds up to $MAX_RIDERS riders. You can switch and ride with ${p.name} only."
                },
            )
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onSwitch(p) }) { Text("Switch") }
            if (ride.canAddRider) TextButton(onClick = { onDismiss(); onAdd(p) }) { Text("Add ${p.name}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
