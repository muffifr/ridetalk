package com.ridetalk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ridetalk.pairing.PairingCode
import com.ridetalk.pairing.Partner

/**
 * One-time pairing. Both riders open this screen; each phone lists the other with a 4-digit code.
 * The codes match on both screens only for the right pair of phones, so each rider checks and confirms.
 */
@Composable
fun PairScreen(
    myId: String,
    myName: String,
    found: List<Partner>,
    missing: List<Missing>,
    error: String?,
    onConfirm: (Partner) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Section("Pair with your partner") {
            Text(
                "Your partner opens RideTalk on their phone and taps Pair too. Keep the phones close.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "This phone shows up as \"$myName\". You can change the name in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (missing.isNotEmpty()) {
                Text(
                    "Pairing needs Wi-Fi, Bluetooth, location and the permissions on the home screen. " +
                        "Sort those out first if nothing shows up.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        if (found.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("Looking for your partner's phone…")
            }
        }
        for (p in found) {
            Section(p.name) {
                Text("Code", style = MaterialTheme.typography.bodySmall)
                Text(
                    PairingCode.of(myId, p.deviceId),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Check your partner's screen shows the same code, then both of you tap Confirm. " +
                        "It's fine if one of you confirms first.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { onConfirm(p) }, modifier = Modifier.fillMaxWidth()) { Text("Confirm ${p.name}") }
            }
        }
    }
}
