package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import org.positronicbrain.robbie.core.MAX_NOTE_NAME
import org.positronicbrain.robbie.phone.R

/** Where a note's name is kept: on this phone until it has left, then on the server. */
enum class RenameTarget { RECORDING, WRITTEN, SERVER }

/** The name being edited. [voices] is null where the number of speakers can no longer change. */
data class Renaming(
    val id: String,
    val target: RenameTarget,
    val name: String,
    val auto: Boolean = false,
    val voices: Boolean? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

/** Saving an automatic name as it stands would make it a given one. */
fun nothingToSave(asked: Renaming, name: String, voices: Boolean?): Boolean =
    name == asked.name && voices == asked.voices

@Composable
fun RenameDialog(asked: Renaming, onSave: (name: String, voices: Boolean?) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable(asked.id, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(asked.name, TextRange(0, asked.name.length)))
    }
    var several by rememberSaveable(asked.id) { mutableStateOf(asked.voices ?: false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // The dialog's window has to be there before it can take the keyboard.
        withFrameNanos { }
        focus.requestFocus()
        keyboard?.show()
    }
    fun save() {
        val voices = several.takeIf { asked.voices != null }
        if (!asked.busy) if (nothingToSave(asked, name.text, voices)) onCancel() else onSave(name.text, voices)
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Rename") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.text.length <= MAX_NOTE_NAME) name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    supportingText = {
                        val automatic = if (asked.auto && name.text == asked.name) "This is the automatic name. " else ""
                        Text(automatic + "Leave it empty and Robbie names it.")
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (asked.voices != null) VoicesChip(several, onChange = { several = it })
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
            TextButton(onClick = ::save, enabled = !asked.busy) { Text(if (asked.busy) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !asked.busy) { Text("Cancel") } },
    )
}

@Composable
fun RenameButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_lucide_pen_line), contentDescription = "Rename", modifier = Modifier.size(20.dp))
    }
}

/** Long enough to be read and reached. */
private const val SAVED_MESSAGE_MS = 12_000L

/** After a recording is stopped: the moment its name is at hand. */
@Composable
fun RecordingSavedMessage(id: String?, host: SnackbarHostState, onName: (String) -> Unit, onShown: () -> Unit) {
    LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        val result = withTimeoutOrNull(SAVED_MESSAGE_MS) {
            host.showSnackbar(
                "Recording saved.",
                actionLabel = "Name it",
                withDismissAction = true,
                duration = SnackbarDuration.Indefinite,
            )
        }
        if (result == SnackbarResult.ActionPerformed) onName(id)
        onShown()
    }
}
