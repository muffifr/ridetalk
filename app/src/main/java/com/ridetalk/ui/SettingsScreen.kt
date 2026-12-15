package com.ridetalk.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    partner: String?,
    riding: Boolean,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    onNameChanged: () -> Unit,
    onPair: () -> Unit,
    onForgetPartner: () -> Unit,
    onOpenLog: () -> Unit,
    onOpenHelmetCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalContext.current
    var keepOn by remember { mutableStateOf(prefs.keepScreenOn) }
    var autoAnswer by remember { mutableStateOf(prefs.autoAnswer) }
    var name by remember { mutableStateOf(prefs.myName) }
    var confirmForget by remember { mutableStateOf(false) }
    // The partner's phone learns the new name when the link is set up again.
    DisposableEffect(Unit) { onDispose { if (partner != null && !riding) onNameChanged() } }
    if (confirmForget && partner != null) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget $partner?") },
            text = { Text("You'll need to pair again before you can ride together.") },
            confirmButton = { TextButton(onClick = { confirmForget = false; onForgetPartner() }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Keep") } },
        )
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Spacer(Modifier.height(4.dp))
        Section("You and your partner") {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it.take(EndpointInfo.MAX_NAME)
                    if (name.isNotBlank()) prefs.myName = name
                },
                label = { Text("Your name") },
                supportingText = { Text("Your partner's phone shows this name.") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            when {
                partner == null -> SettingRow("Partner", "Not paired yet. Tap to pair with their phone.", onClick = onPair)
                riding -> SettingRow("Partner", "$partner. You can change partner after this ride.", enabled = false)
                else -> SettingRow("Partner", partner, onClick = { confirmForget = true })
            }
        }

        Section("During a ride") {
            SettingRow(
                "Keep the screen on",
                "So the Hang up button is always there.",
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
                icon = if (state.batteryUnrestricted) null else Icons.Filled.Warning,
                iconTint = MaterialTheme.colorScheme.error,
            ) { PhoneSettings.battery(c) }
            SettingRow("Bluetooth", "Pair or reconnect your helmet headset") { PhoneSettings.bluetooth(c) }
            SettingRow("App permissions", "Microphone, nearby devices, phone, notifications") { PhoneSettings.appDetails(c) }
        }

        Section("Help") {
            SettingRow("Check your helmet", "Speaker, microphone and a test call", onClick = onOpenHelmetCheck)
            SettingRow(
                "Test call answers by itself",
                "If you don't press the helmet button, the helmet check's test call answers after $AUTO_ANSWER_SECONDS seconds.",
                checked = autoAnswer,
            ) {
                autoAnswer = !autoAnswer
                prefs.autoAnswer = autoAnswer
            }
            SettingRow("Test log", "What happened during the last test call, to share if something goes wrong", onClick = onOpenLog)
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
