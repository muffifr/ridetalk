package com.ridetalk.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ridetalk.BuildConfig
import com.ridetalk.pairing.EndpointInfo
import com.ridetalk.update.UpdateCard

/** A tappable settings line: title, explanation, and what happens on tap. */
@Composable
private fun LinkRow(title: String, detail: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A label and explanation on the left, a switch on the right. */
@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SettingsScreen(
    prefs: AppPrefs,
    state: PhoneState,
    partner: String?,
    riding: Boolean,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    onNameChanged: () -> Unit,
    onPair: () -> Unit,
    onForgetPartner: () -> Unit,
    onOpenLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalContext.current
    var keepOn by remember { mutableStateOf(prefs.keepScreenOn) }
    var autoAnswer by remember { mutableStateOf(prefs.autoAnswer) }
    var name by remember { mutableStateOf(prefs.myName) }
    var confirmForget by remember { mutableStateOf(false) }
    // The partner's phone learns the new name when the link is set up again.
    DisposableEffect(Unit) { onDispose { if (partner != null && !riding) onNameChanged() } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Section("Rides") {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it.take(EndpointInfo.MAX_NAME)
                    if (name.isNotBlank()) prefs.myName = name
                },
                label = { Text("Your name") },
                supportingText = { Text("Shown on your partner's phone when you ring them.") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                "Answer automatically",
                "If nobody presses the helmet button, the helmet test and rides answer by themselves after $AUTO_ANSWER_SECONDS seconds.",
                autoAnswer,
            ) {
                autoAnswer = it
                prefs.autoAnswer = it
            }
            when {
                partner == null -> LinkRow("Pair with partner", "No partner yet. Tap to pair with their phone.", onPair)
                confirmForget -> {
                    Text("Forget $partner? You'll need to pair again to ride together.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { confirmForget = false; onForgetPartner() }) { Text("Forget") }
                        OutlinedButton(onClick = { confirmForget = false }) { Text("Keep") }
                    }
                }
                riding -> LinkRow("Partner: $partner", "You can change partner after this ride.") {}
                else -> LinkRow("Partner: $partner", "Tap to change partner.") { confirmForget = true }
            }
        }

        Section("During a call") {
            SwitchRow(
                "Keep the screen on",
                "While the helmet rings or a ride is on, so the Hang up button is always there.",
                keepOn,
            ) {
                keepOn = it
                prefs.keepScreenOn = it
                onKeepScreenOnChanged(it)
            }
        }

        Section("Phone setup") {
            LinkRow(
                "Run with the screen off",
                if (state.batteryUnrestricted) "Allowed. Android won't stop RideTalk to save battery."
                else "Not allowed yet. Tap to let RideTalk keep running in your pocket.",
            ) { PhoneSettings.battery(c) }
            LinkRow("Bluetooth", "Pair or reconnect your helmet headset.") { PhoneSettings.bluetooth(c) }
            LinkRow("App permissions", "Microphone, nearby devices, phone, notifications.") { PhoneSettings.appDetails(c) }
        }

        UpdateCard()

        Section("Help") {
            LinkRow("Test log", "Step-by-step log of the helmet call test, to share if something goes wrong.", onOpenLog)
            Text(
                "RideTalk ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
