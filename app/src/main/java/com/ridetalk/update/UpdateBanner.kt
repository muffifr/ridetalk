package com.ridetalk.update

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private const val RECHECK_MS = 60 * 60 * 1000L
private var lastAnswer: Pair<Long, String?>? = null     // when GitHub answered, and the newer version if any

/**
 * On the home screen: a quiet check when RideTalk opens (if the rider left that on in Settings),
 * and a small card only when a newer version exists. The download itself lives in Settings.
 */
@Composable
fun UpdateBanner(onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var available by rememberSaveable { mutableStateOf<String?>(null) }
    val updater = remember { Updater(context.applicationContext) }
    LaunchedEffect(Unit) {
        val auto = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, true)
        if (!auto || available != null) return@LaunchedEffect
        // Home is rebuilt on every visit; ask GitHub at most once an hour (failed checks are retried).
        val last = lastAnswer
        if (last != null && SystemClock.elapsedRealtime() - last.first < RECHECK_MS) {
            available = last.second
        } else runCatching { updater.check()?.version }.onSuccess {
            lastAnswer = SystemClock.elapsedRealtime() to it
            available = it
        }
    }
    val v = available ?: return
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
            Text("RideTalk $v is available", style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = onOpenSettings) { Text("Update in Settings") }
        }
    }
}
