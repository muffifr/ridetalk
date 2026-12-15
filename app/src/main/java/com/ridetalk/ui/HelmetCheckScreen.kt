package com.ridetalk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ridetalk.checks.HelmetChecks
import com.ridetalk.checks.MicResult
import com.ridetalk.checks.MicVerdict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private sealed interface SpeakerState {
    data object Idle : SpeakerState
    data object Playing : SpeakerState
    data class Asking(val helmet: Boolean) : SpeakerState
    data object Heard : SpeakerState
    data class NotHeard(val helmet: Boolean) : SpeakerState
    data class Failed(val message: String) : SpeakerState
}

private sealed interface MicState {
    data object Idle : MicState
    data object Listening : MicState
    data object PlayingBack : MicState
    data class Done(val result: MicResult) : MicState
    data class Failed(val message: String) : MicState
}

/** A numbered step heading: the step's icon in a badge, its number and name. */
@Composable
private fun StepTitle(n: Int, title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(icon, cs.primaryContainer, cs.onPrimaryContainer)
        Column {
            Text("Step $n", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Speaker check, mic check and the full helmet call test, in the order a rider should try them. */
@Composable
fun HelmetTests(
    canTest: Boolean,
    callIdle: Boolean,
    onRing: () -> Unit,
) {
    val context = LocalContext.current
    val checks = remember { HelmetChecks(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var speaker by remember { mutableStateOf<SpeakerState>(SpeakerState.Idle) }
    var mic by remember { mutableStateOf<MicState>(MicState.Idle) }
    var level by remember { mutableFloatStateOf(0f) }
    val busy = speaker == SpeakerState.Playing || mic == MicState.Listening || mic == MicState.PlayingBack
    val enabled = canTest && callIdle && !busy

    Section(null) { Column(SectionPadding.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!canTest) Text("Allow the permissions above to run the tests.", style = MaterialTheme.typography.bodyMedium)
        if (!callIdle) Text("Tests are paused while the helmet call is on.", style = MaterialTheme.typography.bodyMedium)

        // 1. Speaker
        StepTitle(1, "Speaker", RideIcons.VolumeUp)
        when (val s = speaker) {
            SpeakerState.Idle -> Text("Plays three chimes in the helmet.", style = MaterialTheme.typography.bodyMedium)
            SpeakerState.Playing -> Text("Playing… listen in the helmet.")
            is SpeakerState.Asking -> {
                Text(if (s.helmet) "Did you hear three chimes in the helmet?" else "No helmet call link was found, so the chimes played on the phone. Did you hear them?")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { speaker = SpeakerState.Heard }) { Text("Yes") }
                    OutlinedButton(onClick = { speaker = SpeakerState.NotHeard(s.helmet) }) { Text("No") }
                }
            }
            SpeakerState.Heard -> Text("Speaker works.", color = LocalStatusColors.current.tick)
            is SpeakerState.NotHeard -> Text(
                if (s.helmet) "Turn up the helmet volume (use the headset's own volume buttons) and try again. If it's still silent, switch the headset off and on."
                else "Turn on your helmet headset and check it shows as connected for calls, then try again.",
                color = MaterialTheme.colorScheme.error,
            )
            is SpeakerState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
        }
        if (speaker !is SpeakerState.Asking) {
            OutlinedButton(enabled = enabled, onClick = {
                speaker = SpeakerState.Playing
                scope.launch {
                    speaker = try {
                        SpeakerState.Asking(checks.speakerCheck())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        SpeakerState.Failed("Couldn't play the chimes: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            }) { Text(if (speaker == SpeakerState.Idle) "Play chimes" else "Play again") }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        // 2. Mic
        StepTitle(2, "Microphone", RideIcons.Mic)
        when (val m = mic) {
            MicState.Idle -> Text("Say a sentence for 4 seconds. You'll then hear it back.", style = MaterialTheme.typography.bodyMedium)
            MicState.Listening -> {
                Text("Listening… say something, like \"Testing, one, two, three\".")
                LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth().height(12.dp))
            }
            MicState.PlayingBack -> Text("Playing it back… this is how your partner will hear you.")
            is MicState.Done -> {
                val r = m.result
                Text(
                    micAdvice(r.verdict),
                    color = if (r.verdict == MicVerdict.Good) LocalStatusColors.current.tick else MaterialTheme.colorScheme.error,
                )
                Text(
                    if (r.usedHelmet) "Used the helmet mic." else "Used the phone's mic: no helmet call link was found.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            is MicState.Failed -> Text(m.message, color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(enabled = enabled, onClick = {
            mic = MicState.Listening
            scope.launch {
                mic = try {
                    MicState.Done(checks.micCheck(onLevel = { level = it }, onPlayback = { mic = MicState.PlayingBack }))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    MicState.Failed("Couldn't test the mic: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }) { Text(if (mic == MicState.Idle) "Start mic check" else "Check again") }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        // 3. Full call
        StepTitle(3, "Helmet call", RideIcons.Headset)
        Text(
            "RideTalk rings your helmet like a phone call in 5 seconds. Lock the screen, answer with the helmet button " +
                "(or let it answer by itself, if that's on in Settings), and you'll hear your own voice a second later. " +
                "Hang up with the helmet button.",
            style = MaterialTheme.typography.bodyMedium,
        )
        BigActionButton("Ring my helmet", RideIcons.Headset, onClick = onRing, enabled = canTest && callIdle && !busy)
    } }
}

private fun micAdvice(v: MicVerdict) = when (v) {
    MicVerdict.NothingHeard -> "No voice was picked up. Check the helmet mic is plugged in and close to your mouth."
    MicVerdict.TooQuiet -> "Your voice was quiet. Move the mic closer to your mouth. RideTalk boosts quiet voices, but closer is clearer."
    MicVerdict.Good -> "Sounds good. Your partner will hear you clearly."
    MicVerdict.TooLoud -> "Very loud: it may crackle. Move the mic a little away from your mouth."
}

/** Its own page: the helmet checks are occasional, so they don't crowd the home screen. */
@Composable
fun HelmetCheckScreen(canTest: Boolean, callIdle: Boolean, onRing: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "Run these with the helmet on, in order. Each takes a few seconds.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HelmetTests(canTest, callIdle, onRing)
        Spacer(Modifier.height(24.dp))
    }
}
