package com.ridetalk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ridetalk.BuildConfig
import com.ridetalk.pairing.EndpointInfo
import com.ridetalk.update.UpdateCard

@Composable
fun SettingsScreen(
    prefs: AppPrefs,
    state: PhoneState,
    partners: List<com.ridetalk.pairing.Partner>,
    riding: Boolean,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    onNameChanged: () -> Unit,
    onPair: () -> Unit,
    onForgetPartner: (com.ridetalk.pairing.Partner) -> Unit,
    onOpenLog: () -> Unit,
    onOpenHelmetCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalContext.current
    val warn = tone(StatusKind.Attention)
    var keepOn by remember { mutableStateOf(prefs.keepScreenOn) }
    var name by remember { mutableStateOf(prefs.myName) }
    var pic by remember { mutableStateOf(prefs.myPic) }
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) {
        PicPickerDialog(
            name = name.ifBlank { "?" },
            current = pic,
            onDone = {
                pic = it
                prefs.myPic = it
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
    var confirmForget by remember { mutableStateOf<com.ridetalk.pairing.Partner?>(null) }
    // The partner's phone learns the new name when the link is set up again.
    // Judged when leaving, not when opened: a ride the partner started meanwhile must not lose its link.
    val announce by rememberUpdatedState(partners.isNotEmpty() && !riding)
    DisposableEffect(Unit) { onDispose { if (announce) onNameChanged() } }
    confirmForget?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmForget = null },
            title = { Text("Forget ${p.name}?") },
            text = { Text("You'll need to pair again before you can ride together. Your other partners stay.") },
            confirmButton = { TextButton(onClick = { confirmForget = null; onForgetPartner(p) }) { Text("Forget", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmForget = null }) { Text("Cancel") } },
        )
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Spacer(Modifier.height(4.dp))
        Section("You and your partner") {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.clip(CircleShape).clickable(onClickLabel = "Change profile picture") { picking = true },
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Avatar(name.ifBlank { "?" }, 56.dp, pic = pic)
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = "Profile picture", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
                TextField(
                    value = name,
                    onValueChange = {
                        name = it.take(EndpointInfo.MAX_NAME)
                        if (name.isNotBlank()) prefs.myName = name
                    },
                    label = { Text("Your name") },
                    supportingText = { Text("Your partner's phone shows this name.") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
            RowDivider()
            if (partners.isEmpty()) {
                SettingRow("Partner", "Not paired yet. Tap to pair with their phone.", RideIcons.LinkOff, onClick = onPair)
            } else {
                SettingRow("Pair a new partner", if (riding) "During a ride, pair from the ride screen." else "Your saved partners stay.", RideIcons.Link, enabled = !riding, onClick = onPair)
            }
        }
        if (partners.isNotEmpty()) Section("Saved partners") {
            partners.forEachIndexed { i, p ->
                if (i > 0) RowDivider()
                SettingRow(
                    p.name,
                    if (riding) "You can forget partners after this ride." else "Tap to forget",
                    leading = { Avatar(p.name, 40.dp, pic = p.pic) },
                    enabled = !riding,
                    onClick = { confirmForget = p },
                )
            }
        }

        Section("During a ride") {
            SettingRow(
                "Keep the screen on",
                "So the Hang up button is always there.",
                RideIcons.Brightness,
                checked = keepOn,
            ) {
                keepOn = !keepOn
                prefs.keepScreenOn = keepOn
                onKeepScreenOnChanged(keepOn)
            }
        }

        Section("Phone setup") {
            SettingRow(
                "Run with the screen off",
                if (state.batteryUnrestricted) "Allowed" else "Not allowed yet. Android may stop RideTalk in your pocket.",
                icon = RideIcons.Battery,
                iconTint = if (state.batteryUnrestricted) null else warn.strong,
                iconContainer = if (state.batteryUnrestricted) null else warn.container,
            ) { PhoneSettings.battery(c) }
            RowDivider()
            SettingRow("Bluetooth", "Pair or reconnect your helmet headset", RideIcons.Bluetooth) { PhoneSettings.bluetooth(c) }
            RowDivider()
            SettingRow("App permissions", "Microphone, nearby devices, phone, notifications", Icons.Filled.Lock) { PhoneSettings.appDetails(c) }
        }

        Section("Help") {
            SettingRow("Check your helmet", "Speaker, microphone and a test call", RideIcons.Headset, onClick = onOpenHelmetCheck)
            RowDivider()
            SettingRow("Test log", "What happened during the last test call, to share if something goes wrong", RideIcons.Description, onClick = onOpenLog)
        }

        UpdateCard()

        Text(
            "RideTalk ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
        )
    }
}
