package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.deletionBody
import org.positronicbrain.robbie.core.unsentDeletionBody

/** The last thing on an open note, set apart from what one does with it. */
@Composable
fun DeleteNoteButton(onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        HorizontalDivider()
        TextButton(onClick = onClick, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
            Text("Delete note", color = graphColors.danger)
        }
    }
}

@Composable
fun DeleteNoteDialog(asked: PendingDeletion, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val space = LocalSpaces.current.firstOrNull { it.id == asked.spaceId }
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
    val preview = asked.preview
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Delete this note?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val lines = if (preview == null) {
                    listOf(unsentDeletionBody(asked.kind))
                } else {
                    deletionBody(asked.kind, space, preview)
                }
                lines.forEach { Text(it) }
                asked.error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !asked.busy && preview?.canDelete != false) {
                Text("Delete", color = if (asked.busy) MaterialTheme.colorScheme.outline else graphColors.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !asked.busy, modifier = Modifier.focusRequester(cancel)) {
                Text("Cancel")
            }
        },
    )
}
