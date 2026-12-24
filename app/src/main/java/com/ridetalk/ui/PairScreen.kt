package com.ridetalk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ridetalk.pairing.PairingCode
import com.ridetalk.pairing.Partner

/** Two phones side by side, with a spinner between them while they look for each other. */
@Composable
private fun PhonesPicture(searching: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(RideIcons.Smartphone, cs.primaryContainer, cs.onPrimaryContainer, size = 64.dp)
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (searching) CircularProgressIndicator(Modifier.size(40.dp), strokeWidth = 3.dp)
            else Icon(RideIcons.Link, contentDescription = null, tint = cs.primary, modifier = Modifier.size(32.dp))
        }
        IconBadge(RideIcons.Smartphone, cs.primaryContainer, cs.onPrimaryContainer, size = 64.dp)
    }
}

/** The four digits, each in its own box, so both riders can compare them at a glance. */
@Composable
private fun CodeBoxes(code: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (d in code) {
            Box(
                Modifier.weight(1f, fill = false).widthIn(max = 60.dp).fillMaxWidth().height(76.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Text(d.toString(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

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
    val cs = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(4.dp))
        if (missing.isNotEmpty()) {
            StatusCard(
                Headline(
                    "Setup isn't finished",
                    "Pairing needs Wi-Fi, Bluetooth, location and the permissions. Go back and finish the setup if nothing shows up.",
                    StatusKind.Attention,
                ),
            )
        }
        if (error != null) StatusCard(Headline("Couldn't pair", error, StatusKind.Attention))

        if (found.isEmpty()) {
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PhonesPicture(searching = true)
                    StatusPill("Searching", StatusKind.Busy)
                    Text("Looking for your partner's phone", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text(
                        "Your partner opens RideTalk and taps Pair too. Keep the two phones close together.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        for (p in found) {
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Avatar(p.name, 72.dp, ring = LocalStatusColors.current.readyStrong, pic = p.pic)
                    StatusPill("Found ${p.name}", StatusKind.Ready)
                    CodeBoxes(PairingCode.of(myId, p.deviceId))
                    Text(
                        "Does ${p.name}'s screen show the same code? Then both of you tap Confirm.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    BigActionButton("Confirm", null, onClick = { onConfirm(p) })
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(cs.primary))
            Spacer(Modifier.width(12.dp))
            Text(
                "This phone shows up as \"$myName\". You can change the name in Settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
            )
        }
    }
}
