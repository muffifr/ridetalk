package com.ridetalk.update

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch

private sealed interface UpdState {
    data object Idle : UpdState
    data object Checking : UpdState
    data object UpToDate : UpdState
    data class Available(val info: UpdateInfo) : UpdState
    data class Downloading(val info: UpdateInfo, val pct: Int) : UpdState
    data class NeedsPermission(val info: UpdateInfo) : UpdState
    data class Installing(val info: UpdateInfo) : UpdState
    data class Failed(val message: String) : UpdState
}

internal const val PREFS = "updates"
internal const val KEY_AUTO = "check_on_start"

/** The Updates card: current version, Check for updates, and the download / install flow. */
@Composable
fun UpdateCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val updater = remember { Updater(context.applicationContext) }
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdState>(UpdState.Idle) }
    var auto by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO, true)) }

    fun check(quiet: Boolean) {
        state = UpdState.Checking
        scope.launch {
            state = try {
                updater.check()?.let { UpdState.Available(it) } ?: UpdState.UpToDate
            } catch (e: Exception) {
                if (quiet) UpdState.Idle else UpdState.Failed("Could not check for updates: " + friendlyError(e))
            }
        }
    }

    fun install(info: UpdateInfo) {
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

    fun download(info: UpdateInfo) {
        state = UpdState.Downloading(info, 0)
        scope.launch {
            try {
                updater.download(info) { pct -> state = UpdState.Downloading(info, pct) }
                install(info)
            } catch (e: Exception) {
                state = UpdState.Failed("Could not download the update: " + friendlyError(e))
            }
        }
    }

    LaunchedEffect(Unit) { if (auto) check(quiet = true) }

    // Back from "Install unknown apps": carry on if it is now allowed.
    LifecycleResumeEffect(state) {
        val s = state
        if (s is UpdState.NeedsPermission && updater.canInstall()) install(s.info)
        onPauseOrDispose { }
    }

    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Updates", style = MaterialTheme.typography.titleMedium)
            Text("This is RideTalk ${updater.installedVersion}.", style = MaterialTheme.typography.bodySmall)

            when (val s = state) {
                UpdState.Idle -> Button(onClick = { check(false) }) { Text("Check for updates") }
                UpdState.Checking -> Text("Checking…")
                UpdState.UpToDate -> {
                    Text("RideTalk is up to date.")
                    OutlinedButton(onClick = { check(false) }) { Text("Check again") }
                }
                is UpdState.Available -> {
                    Text("Version ${s.info.version} is available.", style = MaterialTheme.typography.bodyLarge)
                    if (s.info.notes.isNotBlank()) Text(s.info.notes, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Android will ask: Do you want to update this app? Tap Install. Your partner and settings stay.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = { download(s.info) }) { Text("Update to ${s.info.version}") }
                }
                is UpdState.Downloading -> {
                    Text(if (s.pct >= 0) "Downloading… ${s.pct}%" else "Downloading…")
                    if (s.pct >= 0) LinearProgressIndicator(progress = { s.pct / 100f }, Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is UpdState.NeedsPermission -> {
                    Text("Allow \"Install unknown apps\" for RideTalk, then come back here.")
                    Button(onClick = { install(s.info) }) { Text("Try again") }
                }
                is UpdState.Installing -> {
                    Text("Android is asking: tap Install. RideTalk closes and opens again as the new version.")
                    OutlinedButton(onClick = { install(s.info) }) { Text("Open the installer again") }
                }
                is UpdState.Failed -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { check(false) }) { Text("Try again") }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = auto, onCheckedChange = {
                    auto = it
                    prefs.edit().putBoolean(KEY_AUTO, it).apply()
                })
                Text("Check for updates when RideTalk opens", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
