package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.MissionMovePreview
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.label
import org.positronicbrain.robbie.core.moveWords

/** The move being confirmed. [preview] is what the server says it would do to [target]. */
data class MissionMoving(
    val missionId: String,
    val sourceId: String,
    val targetId: String? = null,
    val preview: MissionMovePreview? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

@Composable
fun MoveMissionDialog(
    asked: MissionMoving,
    targets: List<Space>,
    source: Space?,
    onChoose: (String) -> Unit,
    onMove: () -> Unit,
    onCancel: () -> Unit,
) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
    val target = targets.firstOrNull { it.id == asked.targetId }
    val preview = asked.preview
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Move this mission") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    targets.forEach { space ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = space.id == asked.targetId,
                                    enabled = !asked.busy,
                                    role = Role.RadioButton,
                                    onClick = { onChoose(space.id) },
                                )
                                .heightIn(min = 56.dp)
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(selected = space.id == asked.targetId, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(space.label, style = MaterialTheme.typography.bodyLarge)
                                Text(audience(space), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (target != null && preview != null) {
                    if (preview.canMove) {
                        moveWords(source, target, preview).forEach { Text(it) }
                    } else {
                        Text("You may not move this mission there.")
                    }
                }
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
            TextButton(onClick = onMove, enabled = !asked.busy && preview?.canMove == true) {
                Text(if (asked.busy) "Moving…" else "Move")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !asked.busy, modifier = Modifier.focusRequester(cancel)) {
                Text("Cancel")
            }
        },
    )
}
