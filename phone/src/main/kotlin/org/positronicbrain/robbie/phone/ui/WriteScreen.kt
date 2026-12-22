@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.MAX_NOTE_CHARS
import org.positronicbrain.robbie.core.Space

/**
 * Writing a note (§11.2, §17.3) — for a meeting, a library, or anywhere speaking is not an
 * option.
 *
 * Saved through the command queue, so it is kept with no signal and sent in order. Markdown is
 * welcome and not required: the note is declared as Markdown and plain prose reads the same.
 * The text survives rotation and process death (`rememberSaveable`), because losing a paragraph
 * someone typed is worse than any other failure this screen could have.
 */
@Composable
fun WriteScreen(
    onBack: () -> Unit,
    /** Filled when another app shared something; the person edits it before saving. */
    initialTitle: String = "",
    initialText: String = "",
    destination: Space?,
    onChooseDestination: (String) -> Unit,
    /**
     * Called with a callback the caller runs exactly once: null when the note is stored on this
     * phone, or the reason it is not.
     */
    onSave: (title: String, text: String, done: (error: String?) -> Unit) -> Unit,
    /** Written from a mission: its space and title. The space is then not a choice. */
    mission: Pair<String, String?>? = null,
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var text by rememberSaveable { mutableStateOf(initialText) }
    // Checked here, before saving, so a long paste is refused with the text still on screen
    // rather than accepted on the phone and refused by the server later.
    val tooLong = text.length > MAX_NOTE_CHARS
    // While the write is in flight: Save cannot be pressed twice, and the text stays on screen.
    // Not saveable: after a restart there is no write in flight to wait for.
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Write a note", style = barTitleStyle()) },
                colors = barColors(),
                navigationIcon = { BackButton(onBack) },
                actions = {
                    TextButton(
                        onClick = {
                            saving = true
                            error = null
                            onSave(title, text) { failure ->
                                saving = false
                                error = failure
                            }
                        },
                        enabled = text.isNotBlank() && !saving && !tooLong,
                    ) {
                        Text(if (saving) "Saving…" else "Save")
                    }
                },
            )
        },
    ) { padding ->
        val cramped = isCramped()
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .then(if (cramped) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (mission == null) {
                DestinationChip(destination, onChooseDestination)
            } else {
                MissionDestination(mission.first, mission.second)
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("What do you want to remember?") },
                modifier = Modifier.fillMaxWidth()
                    .then(if (cramped) Modifier.fitAboveKeyboard().heightIn(min = 120.dp) else Modifier.weight(1f)),
            )
            if (tooLong) {
                Text(
                    "Too long for one note: ${text.length} characters, the limit is " +
                        "$MAX_NOTE_CHARS. Split it, or import it as a file from a computer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                "Saved on this phone first, and sent when there is a connection. Markdown works.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }
}
