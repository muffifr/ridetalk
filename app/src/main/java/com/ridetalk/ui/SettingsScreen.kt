package com.ridetalk.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ridetalk.BuildConfig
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

@Composable
fun SettingsScreen(
    prefs: AppPrefs,
    state: PhoneState,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    onOpenLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalContext.current
    var keepOn by remember { mutableStateOf(prefs.keepScreenOn) }
    var autoAnswer by remember { mutableStateOf(prefs.autoAnswer) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Section("During a call") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Answer automatically", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "If nobody presses the helmet button, the call answers by itself after $AUTO_ANSWER_SECONDS seconds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = autoAnswer, onCheckedChange = {
                    autoAnswer = it
                    prefs.autoAnswer = it
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Keep the screen on", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "While the helmet rings or a call is live, so the Hang up button is always there.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = keepOn, onCheckedChange = {
                    keepOn = it
                    prefs.keepScreenOn = it
                    onKeepScreenOnChanged(it)
                })
            }
        }

        Section("Phone setup") {
            LinkRow(
                "Run with the screen off",
                if (state.batteryUnrestricted) "Allowed. Android won't stop RideTalk to save battery."
                else "Not allowed yet. Tap to let RideTalk keep running in your pocket.",
            ) { PhoneSettings.battery(c) }
            LinkRow("Bluetooth", "Pair or reconnect your helmet headset.") { PhoneSettings.bluetooth(c) }
            LinkRow("App permissions", "Microphone, Bluetooth, notifications.") { PhoneSettings.appDetails(c) }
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
