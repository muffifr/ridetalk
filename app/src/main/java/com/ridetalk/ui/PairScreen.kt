package com.ridetalk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Spacer(Modifier.height(4.dp))
        Text(
            "Your partner opens RideTalk on their phone and taps Pair too. Keep the two phones close together.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (missing.isNotEmpty()) {
            Text(
                "Pairing needs Wi-Fi, Bluetooth, location and the permissions. Go back and finish the setup if nothing shows up.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)

        if (found.isEmpty()) {
            Section(null) {
                Row(
                    SectionPadding.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                    Column {
                        Text("Looking for your partner's phone…", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "It shows up here once they're on this screen too.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        for (p in found) {
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Found ${p.name}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        PairingCode.of(myId, p.deviceId),
                        style = MaterialTheme.typography.displayLarge,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 8.sp,
                    )
                    Text(
                        "Does ${p.name}'s screen show the same code? Then both of you tap Confirm.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = { onConfirm(p) }, modifier = Modifier.padding(top = 8.dp).fillMaxWidth().height(56.dp)) {
                        Text("Confirm", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Text(
            "This phone shows up as \"$myName\". You can change the name in Settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
