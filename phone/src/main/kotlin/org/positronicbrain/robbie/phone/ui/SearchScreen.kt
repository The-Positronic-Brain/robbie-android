@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.SearchHit

/**
 * Search what has been captured (§12.1), from the phone.
 *
 * Every result shows the passage that matched, quoted from the note, because a title alone
 * does not say why something came up. A voice note recorded on this phone opens; anything else
 * (a typed note, an imported file) shows its passages here and opens on a computer.
 */
@Composable
fun SearchScreen(
    query: String,
    hits: List<SearchHit>,
    degraded: List<String>,
    searching: Boolean,
    searched: Boolean,
    voiceNoteIds: Set<String>,
    error: String?,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onOpenNote: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(query) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Search") },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).imePadding().fillMaxSize(),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("What are you looking for?") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(text) }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (searching) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (degraded.isNotEmpty()) {
                // The server searched less than it was asked to; say so rather than let a thin
                // result read as "not in your notes".
                Text(
                    "Searched by words only: " + degraded.joinToString("; "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (searched && !searching && hits.isEmpty() && error == null) {
                EmptyState(
                    title = "Nothing found",
                    detail = "No note matched \"$query\". A note still on its way, or still " +
                        "being transcribed, is not searchable yet.",
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(hits, key = { it.evidenceId }) { hit ->
                    HitCard(
                        hit = hit,
                        opens = hit.evidenceId in voiceNoteIds,
                        onOpen = { onOpenNote(hit.evidenceId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HitCard(hit: SearchHit, opens: Boolean, onOpen: () -> Unit) {
    val modifier = Modifier.fillMaxWidth()
    Card(modifier = if (opens) modifier.clickable(onClick = onOpen) else modifier) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                hit.title?.takeIf { it.isNotBlank() } ?: "Untitled note",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            hit.citations.take(2).forEach { citation ->
                Text(
                    "“${citation.snippet.trim()}”",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                buildList {
                    hit.createdAt?.let { add("${dayLabel(it)} ${timeLabel(it)}".trim()) }
                    add(sourceLabel(hit.sourceType))
                    if (opens) add("tap to open")
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Where a piece of evidence came from, in words. Shared with the graph. */
internal fun sourceLabel(sourceType: String?): String = when (sourceType) {
    "device" -> "from a device"
    "user" -> "written by you"
    "import" -> "imported"
    "connector" -> "from a connector"
    "model" -> "written by a model"
    else -> "source unknown"
}
