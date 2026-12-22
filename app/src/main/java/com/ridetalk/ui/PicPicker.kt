package com.ridetalk.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ridetalk.pairing.PicColor
import com.ridetalk.pairing.PicIcon
import com.ridetalk.pairing.ProfilePic

/** One choice in the picker: the avatar it gives, with a ring when it's the current one. 48 dp touch target. */
@Composable
private fun Choice(name: String, pic: ProfilePic, selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) { Avatar(name, 38.dp, pic = pic) }
}

@Composable
private fun <T> Grid(items: List<T>, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in items.chunked(5)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (it in row) cell(it) }
        }
    }
}

private val PicSaver = Saver<ProfilePic, String>(save = { it.encode() }, restore = { ProfilePic.decode(it) })

/** Pick an icon and a colour for your profile picture (or your helmet), with a live preview. Saves only on Done. */
@Composable
fun PicPickerDialog(
    name: String,
    current: ProfilePic,
    onDone: (ProfilePic) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Profile picture",
    note: String = "Your partner's phone shows this picture next time the phones link.",
) {
    var pic by rememberSaveable(stateSaver = PicSaver) { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Avatar(name, 88.dp, pic = pic) }
                Text("Icon", style = MaterialTheme.typography.titleSmall)
                Grid(PicIcon.entries) { icon ->
                    Choice(name, pic.copy(icon = icon), pic.icon == icon, if (icon == PicIcon.Initial) "First letter" else icon.name) {
                        pic = pic.copy(icon = icon)
                    }
                }
                Text("Colour", style = MaterialTheme.typography.titleSmall)
                Grid(PicColor.entries) { color ->
                    Choice(name, pic.copy(color = color), pic.color == color, color.name) { pic = pic.copy(color = color) }
                }
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onDone(pic) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
