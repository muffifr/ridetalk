package com.ridetalk.update

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.ridetalk.ui.QuietButton
import com.ridetalk.ui.RowDivider
import com.ridetalk.ui.Section
import com.ridetalk.ui.SectionPadding
import com.ridetalk.ui.SettingRow

private sealed interface UpdState {
    data object Idle : UpdState
    data object Checking : UpdState
    data object UpToDate : UpdState
    data class Available(val info: UpdateInfo) : UpdState
    data class Downloading(val info: UpdateInfo, val pct: Int) : UpdState
    data class Ready(val info: UpdateInfo) : UpdState
    data class NeedsPermission(val info: UpdateInfo) : UpdState
    data class Installing(val info: UpdateInfo) : UpdState
    data class Failed(val message: String) : UpdState
}

internal const val PREFS = "updates"
internal const val KEY_AUTO = "check_on_start"

/**
 * The update being checked, downloaded or installed. Kept outside the screen, so leaving Settings, turning
 * the phone or a ride starting doesn't throw a download away.
 */
private object UpdateFlow {
    var state by mutableStateOf<UpdState>(UpdState.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val working get() = state is UpdState.Checking || state is UpdState.Downloading

    fun check(updater: Updater, quiet: Boolean) {
        if (working) return
        state = UpdState.Checking
        scope.launch {
            state = try {
                updater.check()?.let { UpdState.Available(it) } ?: UpdState.UpToDate
            } catch (e: Exception) {
                if (quiet) UpdState.Idle else UpdState.Failed("Could not check for updates: " + friendlyError(e))
            }
        }
    }

    fun download(updater: Updater, info: UpdateInfo) {
        if (working) return
        state = UpdState.Downloading(info, 0)
        scope.launch {
            state = try {
                updater.download(info) { pct -> scope.launch { if (state is UpdState.Downloading) state = UpdState.Downloading(info, pct) } }
                UpdState.Ready(info)
            } catch (e: Exception) {
                UpdState.Failed("Could not download the update: " + friendlyError(e))
            }
        }
    }

    fun install(updater: Updater, info: UpdateInfo) {
        if (!updater.canInstall()) {
            state = UpdState.NeedsPermission(info)      // first time: Android must allow installs from RideTalk
            runCatching { updater.openInstallPermissionSettings() }
            return
        }
        state = try {
            updater.startInstaller(); UpdState.Installing(info)
        } catch (e: Exception) {
            UpdState.Failed("Could not open the installer: " + friendlyError(e))
        }
    }
}

/** The Updates card: current version, Check for updates, and the download / install flow. */
@Composable
fun UpdateCard(riding: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val updater = remember { Updater(context.applicationContext) }
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var auto by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO, true)) }
    val state = UpdateFlow.state

    fun check(quiet: Boolean) = UpdateFlow.check(updater, quiet)
    fun install(info: UpdateInfo) = UpdateFlow.install(updater, info)

    LaunchedEffect(Unit) {
        if (auto && (state == UpdState.Idle || state == UpdState.UpToDate || state is UpdState.Failed)) check(quiet = true)
    }

    // Only with this card in front does Android let the installer open: once the download is done, or back from
    // "Install unknown apps" if it is now allowed. Never into a ride, which installing would cut off.
    LifecycleResumeEffect(state, riding) {
        if (!riding) when (state) {
            is UpdState.Ready -> install(state.info)
            is UpdState.NeedsPermission -> if (updater.canInstall()) install(state.info)
            else -> Unit
        }
        onPauseOrDispose { }
    }

    Section("Updates", modifier) {
        Column(SectionPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("This is RideTalk ${updater.installedVersion}.", style = MaterialTheme.typography.bodyMedium)

            if (riding && state !is UpdState.UpToDate && state !is UpdState.Idle) {
                Text("Updating closes RideTalk, so it waits until the ride is over.", style = MaterialTheme.typography.bodySmall)
            }
            when (val s = state) {
                UpdState.Idle -> Button(onClick = { check(false) }) { Text("Check for updates") }
                UpdState.Checking -> Text("Checking…")
                UpdState.UpToDate -> {
                    Text("RideTalk is up to date.")
                    QuietButton("Check again", { check(false) })
                }
                is UpdState.Available -> {
                    Text("Version ${s.info.version} is available.", style = MaterialTheme.typography.bodyLarge)
                    if (s.info.notes.isNotBlank()) Text(s.info.notes, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Android will ask: Do you want to update this app? Tap Install. Your partner and settings stay.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = { UpdateFlow.download(updater, s.info) }) { Text("Update to ${s.info.version}") }
                }
                is UpdState.Downloading -> {
                    Text(if (s.pct >= 0) "Downloading… ${s.pct}%" else "Downloading…")
                    if (s.pct >= 0) LinearProgressIndicator(progress = { s.pct / 100f }, Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is UpdState.Ready -> {
                    Text("Version ${s.info.version} is downloaded.")
                    Button(onClick = { install(s.info) }, enabled = !riding) { Text("Install") }
                }
                is UpdState.NeedsPermission -> {
                    Text("Allow \"Install unknown apps\" for RideTalk, then come back here.")
                    Button(onClick = { install(s.info) }, enabled = !riding) { Text("Try again") }
                }
                is UpdState.Installing -> {
                    Text("Android is asking: tap Install, then Open. RideTalk closes while it updates.")
                    QuietButton("Open the installer again", { install(s.info) }, enabled = !riding)
                }
                is UpdState.Failed -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    QuietButton("Try again", { check(false) })
                }
            }

        }
        RowDivider(indent = 16.dp)
        SettingRow("Check when RideTalk opens", checked = auto) {
            auto = !auto
            prefs.edit().putBoolean(KEY_AUTO, auto).apply()
        }
    }
}
