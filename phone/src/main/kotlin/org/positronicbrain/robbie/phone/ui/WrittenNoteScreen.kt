@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import org.positronicbrain.robbie.core.voicesShown
import androidx.compose.foundation.clickable
import org.positronicbrain.robbie.core.Asked
import org.positronicbrain.robbie.core.askAgain
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.ClaimStanding
import org.positronicbrain.robbie.core.GraphNode
import org.positronicbrain.robbie.core.NoteDetail

/** A written note, read as it was written, with what the brain holds that rests on it. */
@Composable
fun WrittenNoteScreen(
    note: NoteDetail,
    claims: List<GraphNode>,
    onBack: () -> Unit,
    onOpenReview: () -> Unit,
    snackbar: SnackbarHostState,
    /** The note's missions; nothing where they cannot be offered. */
    missions: @Composable () -> Unit,
    /** Asks the server about a note it is still processing. */
    onCheckProcessed: suspend () -> Asked = { Asked.DONE },
    /** Null where the note cannot be deleted. */
    onDelete: (() -> Unit)? = null,
    /** Null where the note cannot be renamed. */
    onRename: (() -> Unit)? = null,
) {
    val check by rememberUpdatedState(onCheckProcessed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val processing = note.segments.isEmpty()
    var returns by remember { mutableIntStateOf(0) }
    if (processing) WhenNetworkReturns { returns++ }
    // Only while the note is open and the app is in front; a few times, then it stops until the
    // network or the person comes back.
    LaunchedEffect(note.id, processing, lifecycle, returns) {
        if (processing) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { askAgain { check() } }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { RobbieTopBar("Note", onBack) { onRename?.let { RenameButton(it) } } },
    ) { padding ->
        SelectionContainer(Modifier.padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "head") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        NoteTitle(
                            note.title, note.titleIsAuto,
                            style = MaterialTheme.typography.headlineSmall, maxLines = 6,
                            modifier = onRename?.let { Modifier.clickable(onClickLabel = "Rename", onClick = it) }
                                ?: Modifier,
                        )
                        Text(
                            "${dayLabel(note.capturedAt)} ${timeLabel(note.capturedAt)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SpaceTag(note.spaceId)
                    }
                }
                var path: List<String>? = null
                note.segments.sortedBy { it.ordinal }.forEach { segment ->
                    val heading = segment.headingPath?.takeIf { it.isNotEmpty() && it != path }
                    path = segment.headingPath
                    item(key = segment.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            heading?.let {
                                Text(
                                    it.last(),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.semantics { heading() },
                                )
                            }
                            Text(segment.content, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                // Not segmented yet: the text as written, which has not been checked for secrets.
                if (note.segments.isEmpty()) {
                    note.unprocessedText?.let { text ->
                        item(key = "unprocessed") { Text(text, style = MaterialTheme.typography.bodyLarge) }
                    }
                    item(key = "processing") {
                        Text(
                            "This note is still being processed.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "missions") { missions() }
                if (claims.isNotEmpty()) {
                    item(key = "claims-title") {
                        Text(
                            "What the brain holds from this",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    claims.forEach { claim ->
                        item(key = "c-${claim.id}") {
                            val standing = if (claim.needsReview) ClaimStanding.IN_DOUBT else ClaimStanding.HELD
                            Row {
                                ClaimGlyph(standing, Modifier.size(32.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(voicesShown(claim.label), style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        standing.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (note.claims.proposed > 0 || note.claims.inDoubt > 0) {
                    item(key = "review") {
                        TextButton(onClick = onOpenReview, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Review ${note.claims.proposed + note.claims.inDoubt} waiting")
                        }
                    }
                }
                onDelete?.let { item(key = "delete") { DeleteNoteButton(it) } }
            }
        }
    }
}
