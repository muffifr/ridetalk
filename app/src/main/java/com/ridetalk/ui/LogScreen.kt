package com.ridetalk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** Android crashes an app that copies about 1 MB or more at once; the newest lines are the useful ones. */
private const val MAX_COPY = 200_000

/** The helmet call test's log, with a Copy button so it can be pasted into a message. */
@Composable
fun LogScreen(lines: List<String>, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(lines.joinToString("\n").takeLast(MAX_COPY))) }) { Text("Copy") }
            OutlinedButton(onClick = onClear) { Text("Clear") }
        }
        if (lines.isEmpty()) Text("Nothing yet. Run the helmet call test on the home screen.")
        LazyColumn(Modifier.fillMaxWidth()) {
            items(lines) { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        }
    }
}
