package com.ridetalk.debug

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ridetalk.update.UpdateCard

/** Helmet test screen: ring this phone's helmet and see what the call system reports. */
class PocActivity : ComponentActivity() {

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        PocService.log("Permissions: " + r.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askPermissions.launch(neededPermissions())
        PocService.log("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        setContent { MaterialTheme { Surface { PocScreen() } } }
    }

    @Composable
    private fun PocScreen() {
        val lines by PocService.lines.collectAsStateWithLifecycle()
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("Helmet test", style = MaterialTheme.typography.headlineMedium)
            Text("Connect your helmet headset, tap Ring me, lock the screen, then answer with the helmet button.")
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { PocService.send(this@PocActivity, PocService.ACTION_RING) }) { Text("Ring me in 5 s") }
                Button(onClick = { PocService.send(this@PocActivity, PocService.ACTION_HANG_UP) }) { Text("Hang up") }
            }
            UpdateCard(Modifier.padding(bottom = 12.dp))
            LazyColumn { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } }
        }
    }

    private fun neededPermissions(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
}
