@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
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
    /**
     * Called with a callback the caller runs exactly once: null when the note is stored on this
     * phone, or the reason it is not.
     */
    onSave: (title: String, text: String, done: (error: String?) -> Unit) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    // While the write is in flight: Save cannot be pressed twice, and the text stays on screen.
    // Not saveable: after a restart there is no write in flight to wait for.
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Write a note") },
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
                        enabled = text.isNotBlank() && !saving,
                    ) {
                        Text(if (saving) "Saving…" else "Save")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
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
