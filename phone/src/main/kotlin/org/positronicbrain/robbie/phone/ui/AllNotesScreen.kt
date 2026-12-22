@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import org.positronicbrain.robbie.core.NOTE_KIND_AUDIO
import org.positronicbrain.robbie.core.NOTE_KIND_TEXT
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.NotesQuery
import org.positronicbrain.robbie.core.NotesSource
import org.positronicbrain.robbie.core.noteGroup
import org.positronicbrain.robbie.core.notSentYet
import org.positronicbrain.robbie.core.withSent
import org.positronicbrain.robbie.phone.R

@Composable
internal fun OldServerNotice() {
    Text(
        "Only voice notes are listed. Written notes need a newer server.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

/** Every note, spoken and written: searched, narrowed and paged. */
@Composable
fun AllNotesScreen(
    state: NotesState,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onKind: (String?) -> Unit,
    onChooseFilter: (String?) -> Unit,
    onRefresh: () -> Unit,
    onMore: () -> Unit,
    onOpen: (String) -> Unit,
    /** Row id and kind of something that has not been sent. */
    onRenameUnsent: (String, String) -> Unit,
) {
    val all = state.allNotes
    val spaces = state.viewFilter?.let(::listOf) ?: state.spaces.map { it.id }
    val query = NotesQuery(spaces, all.kind, all.text)
    val listed = withSent(all.page, state.local, query)
    val unsent = notSentYet(state.local, query, everySpace = state.viewFilter == null)
    val list = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 8
        }
    }
    LaunchedEffect(nearEnd, all.page.nextCursor, all.moreFailed) {
        if (nearEnd && !all.moreFailed) onMore()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { RobbieTopBar("All notes", onBack) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = all.text,
                onValueChange = onSearch,
                placeholder = { Text("Search notes") },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_lucide_search), contentDescription = null, modifier = Modifier.size(20.dp))
                },
                trailingIcon = {
                    if (all.text.isNotEmpty()) {
                        IconButton(onClick = { onSearch("") }) {
                            Icon(painterResource(R.drawable.ic_lucide_x), contentDescription = "Clear", modifier = Modifier.size(20.dp))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            ) {
                listOf(null to "All", NOTE_KIND_AUDIO to "Voice", NOTE_KIND_TEXT to "Written").forEach { (kind, label) ->
                    FilterChip(selected = all.kind == kind, onClick = { onKind(kind) }, label = { Text(label) })
                }
                SpaceFilterChip(state.viewFilter, onChooseFilter, amongChips = true)
            }
            if (all.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            val total = listed.total + unsent.size
            Text(
                if (total == 1) "1 note" else "$total notes",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (listed.source == NotesSource.CACHE) {
                Text(
                    "Offline. Showing and searching only the notes saved on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            if (listed.source == NotesSource.OLD_SERVER) OldServerNotice()

            PullToRefreshBox(isRefreshing = all.refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (unsent.isNotEmpty()) {
                        item(key = "unsent") {
                            Text(
                                "Not sent yet",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() },
                            )
                        }
                        unsent.forEachIndexed { index, local ->
                            item(key = "u-${local.rowId}") {
                                NoteRow(
                                    note = local.item,
                                    last = index == unsent.lastIndex,
                                    // A recording still here has nothing to open yet.
                                    onClick = if (local.item.kind == NOTE_KIND_TEXT) ({ onOpen(local.rowId) }) else null,
                                    preview = true,
                                    status = "On this phone",
                                )
                                TextButton(
                                    onClick = { onRenameUnsent(local.rowId, local.item.kind) },
                                    modifier = Modifier.padding(start = SPINE_WIDTH + 4.dp).heightIn(min = 48.dp),
                                ) { Text("Rename") }
                            }
                        }
                    }
                    if (listed.items.isEmpty() && unsent.isEmpty() && !all.loading) {
                        item(key = "empty") {
                            val narrowed = all.text.isNotBlank() || all.kind != null || state.viewFilter != null
                            KindEmptyState(
                                NodeShape.HEXAGON, graphColors.evidence, R.drawable.ic_lucide_file_text,
                                title = if (narrowed) "Nothing found" else "No notes yet",
                                detail = when {
                                    listed.source == NotesSource.CACHE -> "Nothing saved on this phone matches."
                                    narrowed -> "Try other words or fewer filters."
                                    else -> "What you say or write appears here."
                                },
                            )
                        }
                    }
                    var group: String? = null
                    val today = LocalDate.now()
                    listed.items.forEachIndexed { index, note ->
                        val next = noteGroup(note.capturedAt, today, ZoneId.systemDefault())
                        if (next != group) {
                            group = next
                            item(key = "g-$next-${note.id}") { DayMarker(next, first = index == 0) }
                        }
                        item(key = note.id) {
                            NoteRow(
                                note = note,
                                last = index == listed.items.lastIndex,
                                onClick = { onOpen(note.id) },
                                preview = true,
                            )
                        }
                    }
                    if (all.loadingMore) {
                        item(key = "more") {
                            CircularProgressIndicator(Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                        }
                    }
                    if (all.moreFailed) {
                        item(key = "more-failed") {
                            TextButton(
                                onClick = onMore,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text("Could not load more. Try again") }
                        }
                    }
                }
            }
        }
    }
}
