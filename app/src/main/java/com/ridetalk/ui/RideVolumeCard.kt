package com.ridetalk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ridetalk.audio.RideVolumes
import kotlinx.coroutines.delay

/**
 * Ride screen volumes: the partner's voice and music from other apps. Each change is kept and put back
 * on the next ride, so the rider sets them once.
 */
@Composable
fun RideVolumeCard(modifier: Modifier = Modifier) {
    val c = LocalContext.current
    val volumes = remember { RideVolumes(c) }
    Section(null, modifier) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            VolumeRow("Partner's voice", RideIcons.Headset, volumes, RideVolumes.Kind.Voice)
            VolumeRow("Music", RideIcons.VolumeUp, volumes, RideVolumes.Kind.Music)
            Text(
                "Kept for your next rides.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VolumeRow(label: String, icon: ImageVector, volumes: RideVolumes, kind: RideVolumes.Kind) {
    var value by remember { mutableFloatStateOf(volumes.percent(kind).toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Follow the phone's volume keys too, while the screen is showing (not all ride long in a pocket).
    LaunchedEffect(kind, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (!dragging) value = volumes.percent(kind).toFloat()
                delay(1_000)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp).width(112.dp))
        Slider(
            value = value,
            onValueChange = {
                dragging = true
                value = it
                volumes.set(kind, it.toInt())
            },
            onValueChangeFinished = {
                dragging = false
                value = volumes.percent(kind).toFloat()
            },
            valueRange = 0f..100f,
            // A thin track with a round white knob, as on iPhone.
            thumb = { Box(Modifier.size(28.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape)) },
            track = {
                SliderDefaults.Track(it, Modifier.height(4.dp), drawStopIndicator = null, thumbTrackGapSize = 0.dp)
            },
            modifier = Modifier.weight(1f).semantics { contentDescription = "$label volume" },
        )
    }
}
