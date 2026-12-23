@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package org.positronicbrain.robbie.phone.ui

import org.positronicbrain.robbie.core.unnamedNotice
import org.positronicbrain.robbie.core.voicesShown
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.label
import org.positronicbrain.robbie.core.ClaimStanding
import org.positronicbrain.robbie.core.EntitySummary
import org.positronicbrain.robbie.core.LinkedNoteClaim
import org.positronicbrain.robbie.core.MissionListItem
import org.positronicbrain.robbie.core.MissionNoteRow
import org.positronicbrain.robbie.core.MissionNotes
import org.positronicbrain.robbie.core.MissionSnapshot
import org.positronicbrain.robbie.core.NOTE_KIND_AUDIO
import org.positronicbrain.robbie.core.NoteDecision
import org.positronicbrain.robbie.core.NoteMissionChoices
import org.positronicbrain.robbie.core.WaitingNote
import org.positronicbrain.robbie.core.reasonText
import org.positronicbrain.robbie.core.writable
import org.positronicbrain.robbie.core.sourceCorrectedNotice
import org.positronicbrain.robbie.phone.R

/*
 * Notes in missions (server ADR 0027). A link a person confirmed carries Memory Gold; a
 * suggestion is drawn neutral and does nothing until tapped.
 */

/** Whether this person may decide anything in [spaceId]; read-only members only see. */
@Composable
fun canWriteIn(spaceId: String): Boolean = LocalSpaces.current.writable().any { it.id == spaceId }

/** Offers to take back the last link or unlink. */
@Composable
fun UndoSnackbar(undo: Undo?, snackbar: SnackbarHostState, onUndo: (Undo) -> Unit, onShown: (Undo) -> Unit) {
    LaunchedEffect(undo?.id) {
        if (undo == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(undo.message, actionLabel = "Undo", duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) onUndo(undo) else onShown(undo)
    }
}

private fun noteIcon(kind: String) = if (kind == NOTE_KIND_AUDIO) R.drawable.ic_lucide_mic else R.drawable.ic_lucide_file_text

private fun nameOf(title: String?) = title?.takeIf { it.isNotBlank() } ?: "Untitled note"

@Composable
private fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Where a capture made from a mission goes. Said, and not changeable. */
@Composable
fun MissionDestination(spaceId: String, missionTitle: String?, modifier: Modifier = Modifier) {
    val space = LocalSpaces.current.firstOrNull { it.id == spaceId }
    val words = listOfNotNull(
        space?.let { "Saving to ${it.label} · ${audience(it)}" },
        "For ${missionTitle ?: "this mission"}",
    )
    Column(modifier.semantics(mergeDescendants = true) { }) {
        words.forEach { Muted(it) }
    }
}

/** The claims a linked note supports, each with its own standing: linking accepts nothing. */
@Composable
private fun LinkedClaims(claims: List<LinkedNoteClaim>, onNameVoices: (() -> Unit)?) {
    claims.take(CLAIMS_SHOWN).forEach { claim ->
        val standing = when {
            claim.needsReviewReason != null -> ClaimStanding.IN_DOUBT
            claim.reviewState == "accepted" -> ClaimStanding.HELD
            else -> ClaimStanding.PROPOSED
        }
        Row {
            ClaimGlyph(standing, Modifier.size(28.dp))
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(voicesShown(claim.statement), style = MaterialTheme.typography.bodySmall)
                Text(
                    standing.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                sourceCorrectedNotice(claim.sourceCorrected, claim.reviewState == "accepted")?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = graphColors.doubt)
                }
                unnamedNotice(claim.statement)?.takeIf { claim.reviewState != "accepted" }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    onNameVoices?.let { name ->
                        TextButton(onClick = name, contentPadding = PaddingValues(vertical = 8.dp)) { Text("Name voices") }
                    }
                }
            }
        }
    }
    if (claims.size > CLAIMS_SHOWN) Muted("and ${claims.size - CLAIMS_SHOWN} more")
}

private const val CLAIMS_SHOWN = 3

@Composable
private fun LinkedNoteCard(
    note: MissionNoteRow,
    writable: Boolean,
    onOpen: () -> Unit,
    onNameVoices: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = "Open note", onClick = onOpen)
                    .heightIn(min = 48.dp)
                    .semantics(mergeDescendants = true) { },
            ) {
                Icon(
                    painterResource(noteIcon(note.kind)),
                    contentDescription = if (note.waiting) "Waiting to send" else "Added by a person",
                    tint = if (note.waiting) MaterialTheme.colorScheme.onSurfaceVariant else humanAuthorityColor,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(nameOf(note.title), style = MaterialTheme.typography.titleSmall)
                    Muted(
                        if (note.waiting) "Waiting to send" else note.createdAt?.let { dayLabel(it) }.orEmpty(),
                    )
                }
            }
            LinkedClaims(note.claims, onNameVoices.takeIf { writable && !note.waiting && note.kind == NOTE_KIND_AUDIO })
            if (writable && !note.waiting) {
                TextButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .align(Alignment.End)
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Remove ${nameOf(note.title)} from this mission" },
                ) { Text("Remove") }
            }
        }
    }
}

/** A suggestion: what it is, why, and the two answers. */
@Composable
private fun SuggestionCard(
    title: String,
    reason: String,
    addLabel: String,
    writable: Boolean,
    onOpen: (() -> Unit)?,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (onOpen == null) Modifier
                        else Modifier.clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen),
                    )
                    .heightIn(min = 48.dp)
                    .semantics(mergeDescendants = true) { },
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Muted(reason)
            }
            if (writable) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onAdd,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .semantics { contentDescription = "$addLabel: $title" },
                    ) { Text(addLabel) }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .semantics { contentDescription = "Not this one: $title" },
                    ) { Text("Not this one") }
                }
            }
        }
    }
}

/** The mission screen's part: its notes, what may belong, and what it is about. */
fun LazyListScope.missionNoteSections(
    snapshot: MissionSnapshot,
    notes: MissionNotes,
    /** Ids queued for "about", or null when nothing is waiting. */
    queuedEntities: List<String>?,
    entities: List<EntitySummary>?,
    onOpenNote: (String) -> Unit,
    onNameVoices: (String) -> Unit,
    onDecide: (NoteDecision, evidenceId: String, seen: Int?) -> Unit,
    onEditEntities: () -> Unit,
) {
    val spaceId = snapshot.mission.spaceId
    item(key = "notes-h") {
        ListHeading("Notes", trailing = "${notes.linked.size}")
    }
    if (notes.linked.isEmpty()) {
        item(key = "notes-none") {
            Muted("No notes yet. Add one from the note, or record it from here.", Modifier.padding(horizontal = 20.dp))
        }
    }
    items(notes.linked, key = { "n-${it.evidenceId}" }) { note ->
        LinkedNoteCard(
            note,
            writable = canWriteIn(spaceId),
            onOpen = { onOpenNote(note.evidenceId) },
            onNameVoices = { onNameVoices(note.evidenceId) },
            onRemove = { onDecide(NoteDecision.UNLINK_NOTE, note.evidenceId, note.decisionVersion) },
        )
    }
    if (notes.suggested.isNotEmpty()) {
        item(key = "sug-h") { ListHeading("May belong here", trailing = "${notes.suggested.size}") }
        items(notes.suggested, key = { "s-${it.evidenceId}" }) { note ->
            SuggestionCard(
                title = nameOf(note.title),
                reason = reasonText(note.reason),
                addLabel = "Add",
                writable = canWriteIn(spaceId),
                onOpen = { onOpenNote(note.evidenceId) },
                onAdd = { onDecide(NoteDecision.LINK_NOTE, note.evidenceId, note.decisionVersion) },
                onDismiss = { onDecide(NoteDecision.DISMISS_NOTE, note.evidenceId, note.decisionVersion) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
    item(key = "about") {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("What it is about")
            val names = if (queuedEntities == null) {
                snapshot.entities.map { it.name }
            } else {
                queuedEntities.map { id ->
                    entities?.firstOrNull { it.id == id }?.name
                        ?: snapshot.entities.firstOrNull { it.id == id }?.name
                        ?: "a new name"
                }
            }
            if (names.isEmpty()) {
                Muted("Nobody has said. Naming people, projects or places helps find its notes.")
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    names.forEach { Pill(it) }
                }
            }
            if (queuedEntities != null) Muted("Waiting to send")
            if (canWriteIn(spaceId)) {
                TextButton(onClick = onEditEntities, modifier = Modifier.heightIn(min = 48.dp)) { Text("Change") }
            }
        }
    }
}

@Composable
fun EntitiesDialog(
    /** Null while loading. */
    entities: List<EntitySummary>?,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var chosen by remember(selected) { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What is it about?") },
        text = {
            when {
                entities == null -> Muted("Reading the names…")
                entities.isEmpty() -> Muted("No people, projects or places are known here yet.")
                else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(entities, key = { it.id }) { entity ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .toggleable(value = entity.id in chosen, role = Role.Checkbox) { on ->
                                    chosen = if (on) chosen + entity.id else chosen - entity.id
                                },
                        ) {
                            Checkbox(checked = entity.id in chosen, onCheckedChange = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(entity.name, style = MaterialTheme.typography.bodyLarge)
                                Muted(entity.kind)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            // The server takes at most 50.
            TextButton(
                onClick = { onSave(chosen.toList()) },
                enabled = entities != null && chosen.size <= 50,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A note's missions, under the note. */
@Composable
fun NoteMissionsSection(
    spaceId: String,
    choices: NoteMissionChoices,
    /** Suggestions and confirmed links could not be read. */
    failed: Boolean,
    onOpenMission: (String) -> Unit,
    onDecide: (NoteDecision, missionId: String, seen: Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val writable = canWriteIn(spaceId)
    // Saveable: the transcript can scroll this item away while the dialog is open.
    var adding by rememberSaveable { mutableStateOf(false) }
    if (!writable && choices.linked.isEmpty() && choices.suggested.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHeading("Missions")
        if (failed) Muted("Its missions could not be read just now.")
        choices.linked.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(role = Role.Button, onClickLabel = "Open mission") { onOpenMission(row.missionId) }
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) { },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_lucide_flag),
                        contentDescription = if (row.waiting) "Waiting to send" else "Added by a person",
                        tint = if (row.waiting) MaterialTheme.colorScheme.onSurfaceVariant else humanAuthorityColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(row.title, style = MaterialTheme.typography.bodyLarge)
                        if (row.waiting) Muted("Waiting to send")
                    }
                }
                if (writable && !row.waiting) {
                    TextButton(
                        onClick = { onDecide(NoteDecision.UNLINK_NOTE, row.missionId, row.decisionVersion) },
                        modifier = Modifier.heightIn(min = 48.dp)
                            .semantics { contentDescription = "Remove from ${row.title}" },
                    ) { Text("Remove") }
                }
            }
        }
        choices.suggested.forEach { suggestion ->
            SuggestionCard(
                title = suggestion.title,
                reason = reasonText(suggestion.reason),
                addLabel = "Add",
                writable = writable,
                onOpen = { onOpenMission(suggestion.missionId) },
                onAdd = { onDecide(NoteDecision.LINK_NOTE, suggestion.missionId, suggestion.decisionVersion) },
                onDismiss = { onDecide(NoteDecision.DISMISS_NOTE, suggestion.missionId, suggestion.decisionVersion) },
            )
        }
        if (writable) {
            TextButton(onClick = { adding = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_lucide_plus), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add to a mission")
            }
        }
    }
    if (adding) {
        AddToMissionDialog(
            choices.addable,
            onDismiss = { adding = false },
            // A version only if the server offered this very mission; otherwise none is known.
            onPick = { id ->
                adding = false
                onDecide(NoteDecision.LINK_NOTE, id, choices.addableVersions[id])
            },
        )
    }
}

@Composable
private fun AddToMissionDialog(missions: List<MissionListItem>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to a mission") },
        text = {
            if (missions.isEmpty()) {
                Muted("No other open mission where this note is.")
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(missions, key = { it.id }) { mission ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { onPick(mission.id) }
                                .heightIn(min = 48.dp)
                                .padding(vertical = 6.dp),
                        ) {
                            Text(mission.title, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One quiet row on the home screen, however many are waiting. */
@Composable
fun SuggestionsRow(count: Int, onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "See suggestions", onClick = onOpen)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) { },
    ) {
        Icon(
            painterResource(R.drawable.ic_lucide_flag),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Muted(
            if (count == 1) "1 note may belong to a mission" else "$count notes may belong to a mission",
            Modifier.weight(1f),
        )
        Icon(
            painterResource(R.drawable.ic_lucide_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun SuggestionsScreen(
    notes: List<WaitingNote>,
    error: String?,
    message: String?,
    undo: Undo?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenNote: (String) -> Unit,
    onDecide: (NoteDecision, spaceId: String, missionId: String, evidenceId: String, seen: Int?) -> Unit,
    onUndo: (Undo) -> Unit,
    onUndoShown: (Undo) -> Unit,
    onDismissMessage: () -> Unit,
    onDismissError: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { onRefresh() }
    // A snackbar, not a banner at the top of the list: the card answered may be far down it. Kept
    // here so that a later refresh clearing the error does not take the words away mid-read.
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(error) {
        if (error != null) {
            problem = error
            onDismissError()
        }
    }
    LaunchedEffect(problem) {
        problem?.let {
            snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long)
            problem = null
        }
    }
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            onDismissMessage()
        }
    }
    UndoSnackbar(undo, snackbar, onUndo, onUndoShown)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { RobbieTopBar("May belong to a mission", onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (notes.isEmpty()) item(key = "none") { Muted("Nothing is waiting for an answer.") }
            items(notes, key = { it.evidenceId }) { note ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = "Open note") { onOpenNote(note.evidenceId) }
                            .heightIn(min = 48.dp)
                            .semantics(mergeDescendants = true) { },
                    ) {
                        Text(nameOf(note.title), style = MaterialTheme.typography.titleMedium)
                        if (note.excerpt.isNotBlank()) {
                            Text(note.excerpt, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                        SpaceTag(note.spaceId)
                    }
                    note.missions.forEach { mission ->
                        SuggestionCard(
                            title = mission.title,
                            reason = reasonText(mission.reason),
                            addLabel = "Add",
                            writable = canWriteIn(note.spaceId),
                            onOpen = null,
                            onAdd = {
                                onDecide(
                                    NoteDecision.LINK_NOTE, note.spaceId, mission.missionId, note.evidenceId,
                                    mission.decisionVersion,
                                )
                            },
                            onDismiss = {
                                onDecide(
                                    NoteDecision.DISMISS_NOTE, note.spaceId, mission.missionId, note.evidenceId,
                                    mission.decisionVersion,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** The mission screen's two ways of adding a note: by voice or in writing. */
@Composable
fun MissionCapture(
    spaceId: String,
    missionTitle: String,
    /** Recording for this mission right now. */
    recordingThis: Boolean,
    recordingElsewhere: Boolean,
    elapsedMs: Long,
    onToggleRecording: () -> Unit,
    onWrite: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onToggleRecording,
                enabled = !recordingElsewhere,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(painterResource(R.drawable.ic_lucide_mic), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (recordingThis) "Stop · ${formatDuration(elapsedMs)}" else "Record a note")
            }
            OutlinedButton(onClick = onWrite, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_lucide_pen_line), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Write a note")
            }
        }
        if (recordingElsewhere) Muted("Already recording another note.")
        MissionDestination(spaceId, missionTitle)
    }
}
