@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.FlowRow
import org.positronicbrain.robbie.core.refusedAccept
import org.positronicbrain.robbie.core.ReviewClaim
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalDensity
import org.positronicbrain.robbie.core.NotesPage
import org.positronicbrain.robbie.core.NotesQuery
import org.positronicbrain.robbie.core.NotesSource
import org.positronicbrain.robbie.core.asVoiceNote
import org.positronicbrain.robbie.core.withSent
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch
import org.positronicbrain.robbie.core.AttentionItem
import org.positronicbrain.robbie.core.AttentionKind
import org.positronicbrain.robbie.core.AudioEvidence
import org.positronicbrain.robbie.core.MissionListItem
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.NoteCache
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.Stray
import org.positronicbrain.robbie.core.inView
import org.positronicbrain.robbie.core.isUnresolvedOwner
import org.positronicbrain.robbie.core.WatchHandoff
import org.positronicbrain.robbie.core.NoteStage
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.core.OutboxNote
import org.positronicbrain.robbie.core.NOTE_KIND_AUDIO
import org.positronicbrain.robbie.core.NOTE_KIND_TEXT
import org.positronicbrain.robbie.core.PendingCommand
import org.positronicbrain.robbie.core.attentionLabel
import org.positronicbrain.robbie.core.homeHeadline
import org.positronicbrain.robbie.core.homeSummary
import org.positronicbrain.robbie.core.missionStateName
import org.positronicbrain.robbie.core.noteStage
import org.positronicbrain.robbie.phone.R

/**
 * The front page: say something, and see what the brain made of everything said so far.
 *
 * It borrows the belief map's visual language on purpose, so the two read as one product: a
 * note is drawn as the map's evidence hexagon, a claim as its rounded square, a mission as its
 * diamond, and a state is an outline — dotted for waiting, dashed for in progress, solid for
 * settled — exactly as on the map. Colour repeats the shape, never replaces it.
 *
 * The one loud thing is the record control, docked at the bottom where a thumb already is.
 * Everything above it is a quiet, ordered answer to "does anything need me", then "what did I
 * say lately".
 */
@Composable
fun NotesScreen(
    state: NotesState,
    recording: Boolean,
    elapsedMs: Long,
    amplitude: Int,
    onToggleRecording: (title: String, diarize: Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    onDiscard: (OutboxNote) -> Unit,
    onSendAgain: (String) -> Unit,
    /** Row id, kind and space of something that has not been sent. */
    onDeleteUnsent: (String, String, String) -> Unit,
    onOpenInbox: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenKnown: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenGraph: () -> Unit,
    onOpenMission: (MissionListItem) -> Unit,
    onOpenMissions: () -> Unit,
    onOpenQuestions: () -> Unit,
    onWrite: () -> Unit,
    onDismissCommand: (PendingCommand) -> Unit,
    onOpenSettings: () -> Unit,
    onDismissMessage: () -> Unit,
    recordingSpaceId: String?,
    onChooseDestination: (String) -> Unit,
    onChooseFilter: (String?) -> Unit,
    onChooseForRecording: (id: String, spaceId: String) -> Unit,
    onChooseForCommand: (id: String, spaceId: String) -> Unit,
    onClaimWatchNote: (String) -> Unit,
    onDiscardWatchNote: (String) -> Unit,
    onClaimStray: (String) -> Unit,
    onDiscardStray: (String) -> Unit,
    /** The title and voices switch as typed, so that any stop keeps them. */
    onDescribeRecording: (title: String, diarize: Boolean) -> Unit,
    onOpenAllNotes: () -> Unit,
    onDismissInterrupted: () -> Unit,
    /** The row id of an unsent recording or written note, and its kind. */
    onRenameUnsent: (String, String) -> Unit,
    onNameRecording: (String) -> Unit,
    onSavedShown: () -> Unit,
    suggestionCount: Int = 0,
    onOpenSuggestions: () -> Unit = {},
) {
    var title by rememberSaveable { mutableStateOf("") }
    var diarize by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val motion = rememberMotionEnabled()
    // What the dock says goes with a recording started from elsewhere too, and is asked again
    // for the next one however this one stopped.
    var wasRecording by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(recording) {
        if (recording) {
            onDescribeRecording(title, diarize)
        } else if (wasRecording) {
            title = ""
            diarize = false
        }
        wasRecording = recording
    }
    RecordingSavedMessage(state.savedRecording, snackbar, onNameRecording, onSavedShown)

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onDismissMessage()
        }
    }

    val summary = remember(
        state.notes, state.queued, state.queuedCommands, state.review, state.unreadCount,
        state.missions, state.openQuestionCount,
    ) {
        homeSummary(
            notes = state.notes.map { it.asVoiceNote() },
            queued = state.queued,
            commands = state.queuedCommands,
            review = state.review,
            unread = state.unreadCount,
            missions = state.missions,
            openQuestionCount = state.openQuestionCount,
        )
    }

    val waiting = state.queued.filter { it.state != OutboxNote.STATE_SENT }
    val waitingCommands = state.queuedCommands.filter { it.state != PendingCommand.STATE_SENT }
    // Narrowed for looking; the counts above stay whole, and capture is not affected.
    val missions = state.missions.filter {
        it.state != "done" && it.state != "archived" && inView(it.spaceId, state.viewFilter)
    }
    // What the server lists, plus what was just sent and it has not listed yet.
    val viewed = state.viewFilter?.let(::listOf)
        ?: (state.spaces.map { it.id } + state.notes.map { it.spaceId }).distinct()
    val listed = withSent(
        NotesPage(
            state.notes.filter { inView(it.spaceId, state.viewFilter) },
            state.noteTotals.filterKeys { inView(it, state.viewFilter) }.values.sum(),
        ),
        state.local,
        NotesQuery(viewed),
    )
    val notes = listed.items.take(HOME_NOTES)

    // Fixed item indices the attention rows scroll to. Header, attention, shortcuts, missions,
    // then "on this phone".
    val phoneSectionIndex = 4 + (if (missions.isNotEmpty()) 1 else 0) + (if (state.interrupted != null) 1 else 0)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            CaptureDock(
                recording = recording,
                elapsedMs = elapsedMs,
                amplitude = amplitude,
                motion = motion,
                title = title,
                onTitleChange = {
                    title = it
                    onDescribeRecording(it, diarize)
                },
                diarize = diarize,
                onDiarizeChange = {
                    diarize = it
                    onDescribeRecording(title, it)
                },
                onToggle = {
                    onToggleRecording(title, diarize)
                },
                onWrite = onWrite,
                onOpenSearch = onOpenSearch,
                destination = if (recording) {
                    state.spaces.firstOrNull { it.id == recordingSpaceId }
                } else {
                    state.destination
                },
                onChooseDestination = onChooseDestination,
            )
        },
    ) { padding ->
        /*
         * Pull down to ask the server what it has.
         *
         * A transcript arrives from a worker completing a job, which is not a change this app
         * is subscribed to, so the gesture people already reach for is the honest way to close
         * the gap. It says "ask again", which is exactly what it does.
         */
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item(key = "header") {
                    HomeHeader(
                        headline = homeHeadline(summary),
                        unread = state.unreadCount,
                        error = state.error,
                        stale = state.fromCache && !state.reached && state.notes.isNotEmpty(),
                        onOpenInbox = onOpenInbox,
                        onOpenSettings = onOpenSettings,
                    )
                }

                state.interrupted?.let { words ->
                    item(key = "interrupted") {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Text(words, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = onDismissInterrupted, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("OK")
                            }
                        }
                    }
                }

                item(key = "attention") {
                    NeedsYou(
                        attention = summary.attention,
                        reviewKnown = summary.proposals != null,
                        onOpen = { item ->
                            when (item.kind) {
                                AttentionKind.IN_DOUBT, AttentionKind.PROPOSALS -> onOpenReview()
                                AttentionKind.UNREAD -> onOpenInbox()
                                AttentionKind.OPEN_QUESTIONS -> onOpenQuestions()
                                AttentionKind.MISSIONS_TO_CLOSE -> onOpenMissions()
                                AttentionKind.FAILED_NOTES ->
                                    state.notes.firstOrNull {
                                        noteStage(it.ingestState) == NoteStage.FAILED
                                    }?.let { onOpen(it.id) }
                                AttentionKind.REFUSED, AttentionKind.WAITING_TO_SEND ->
                                    scope.launch { listState.animateScrollToItem(phoneSectionIndex) }
                            }
                        },
                        onOpenReview = onOpenReview,
                    )
                }

                if (suggestionCount > 0) {
                    item(key = "suggestions") { SuggestionsRow(suggestionCount, onOpenSuggestions) }
                }

                item(key = "shortcuts") {
                    Shortcuts(
                        activeMissions = summary.activeMissions,
                        onOpenKnown = onOpenKnown,
                        onOpenMissions = onOpenMissions,
                        onOpenGraph = onOpenGraph,
                    )
                }

                // Always one item, so the index above stays stable.
                item(key = "space-filter") {
                    SpaceFilterChip(
                        state.viewFilter,
                        onChooseFilter,
                        Modifier.padding(start = 16.dp, top = 12.dp),
                    )
                }

                if (missions.isNotEmpty()) {
                    item(key = "missions") {
                        Missions(missions = missions, onOpen = onOpenMission, onOpenAll = onOpenMissions)
                    }
                }

                // Always present (possibly empty), so the index the attention rows scroll to is
                // stable.
                item(key = "phone-section") {
                    val here = waiting.size + waitingCommands.size + state.unownedWatchNotes.size
                    if (here > 0 || state.strays.isNotEmpty()) {
                        SectionTitle("On this phone", trailing = if (here > 0) "$here" else null)
                    }
                }
                items(state.unownedWatchNotes, key = { "w-${it.id}" }) { note ->
                    UnownedWatchRow(
                        note = note,
                        onClaim = { onClaimWatchNote(note.id) },
                        onDiscard = { onDiscardWatchNote(note.id) },
                    )
                }
                items(state.strays, key = { "s-${it.id}" }) { stray ->
                    StrayRow(
                        stray = stray,
                        onClaim = { onClaimStray(stray.id) },
                        onDiscard = { onDiscardStray(stray.id) },
                    )
                }
                // Queued first, and always visible. A note recorded offline (or on the watch,
                // which hands over through this same queue) is the one whose status the person
                // most wants.
                items(waiting, key = { "q-${it.id}" }) { note ->
                    QueuedRow(
                        note = note,
                        onDiscard = { onDiscard(note) },
                        onSendAgain = { onSendAgain(note.id) },
                        onDelete = { onDeleteUnsent(note.id, NOTE_KIND_AUDIO, note.spaceId) },
                        onRename = { onRenameUnsent(note.id, NOTE_KIND_AUDIO) },
                        onChoose = { onChooseForRecording(note.id, it) },
                    )
                }
                // Decisions still on this phone (§17.3): a different promise from recordings,
                // so shown apart from them.
                items(waitingCommands, key = { "c-${it.clientCommandId}" }) { pending ->
                    PendingCommandRow(
                        pending,
                        name = state.local.firstOrNull { it.rowId == pending.clientCommandId }?.item?.title,
                        onDismiss = { onDismissCommand(pending) },
                        onReview = onOpenReview,
                        review = state.review,
                        onChoose = { onChooseForCommand(pending.clientCommandId, it) },
                        onDelete = { onDeleteUnsent(pending.clientCommandId, NOTE_KIND_TEXT, pending.spaceId) },
                        onRename = { onRenameUnsent(pending.clientCommandId, NOTE_KIND_TEXT) },
                    )
                }

                item(key = "notes-title") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = "See all notes", role = Role.Button, onClick = onOpenAllNotes),
                    ) {
                        SectionTitle(
                            "Notes",
                            trailing = if (summary.transcribing > 0) {
                                "${summary.transcribing} in progress"
                            } else {
                                null
                            },
                        )
                    }
                }

                when {
                    notes.isNotEmpty() -> {
                        // Grouped by day on a single spine: "Today" and "Yesterday" are how
                        // people remember when they said something.
                        var lastDay: String? = null
                        notes.forEachIndexed { index, note ->
                            val day = dayLabel(note.capturedAt)
                            if (day != lastDay) {
                                lastDay = day
                                item(key = "day-$day-${note.id}") {
                                    DayMarker(day, first = index == 0)
                                }
                            }
                            item(key = note.id) {
                                NoteRow(
                                    note = note,
                                    last = index == notes.lastIndex,
                                    onClick = { onOpen(note.id) },
                                )
                            }
                        }
                    }
                    !state.settled && !state.fromCache && waiting.isEmpty() -> {
                        item(key = "loading") { NotesLoading() }
                    }
                    state.notes.isNotEmpty() -> {
                        item(key = "empty-space") {
                            Text(
                                "No notes here yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                    }
                    waiting.isEmpty() -> {
                        item(key = "empty") {
                            NotesEmpty(offline = !state.reached && (state.fromCache || state.error != null))
                        }
                    }
                }

                if (listed.total > 0 || state.notes.isNotEmpty()) {
                    item(key = "see-all") {
                        TextButton(
                            onClick = onOpenAllNotes,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
                        ) {
                            Text(if (listed.total == 1) "See all 1 note" else "See all ${listed.total} notes")
                        }
                    }
                }
                if (state.notesSource == NotesSource.OLD_SERVER) {
                    item(key = "old-server") { OldServerNotice() }
                }
            }
        }
    }
}

private const val HOME_NOTES = 8

/** False when the person has turned animations off (Settings → Accessibility → Remove animations). */
@Composable
fun rememberMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) > 0f
    }
}

// ---------------------------------------------------------------------------------------------
// Header
// ---------------------------------------------------------------------------------------------

@Composable
private fun HomeHeader(
    headline: String,
    unread: Int,
    error: String?,
    stale: Boolean,
    onOpenInbox: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(30.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Robbie",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontSize = 30.sp,
                    letterSpacing = (-0.8).sp,
                ),
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onOpenInbox) {
                BadgedBox(
                    badge = {
                        // Only when there is something. A badge showing "0" is a permanent nag
                        // about nothing.
                        if (unread > 0) Badge { Text(unread.coerceAtMost(99).toString()) }
                    },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_lucide_bell),
                        contentDescription = if (unread > 0) "Inbox, $unread unread" else "Inbox",
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            LucideButton(R.drawable.ic_lucide_settings_2, "Settings", onOpenSettings)
        }

        Text(
            headline,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Normal,
                lineHeight = 28.sp,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .padding(top = 14.dp, end = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )

        // §17.3: a list that is out of date and does not say so looks current.
        if (stale) {
            Text(
                "Showing what this phone remembers. Pull down when you have a connection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, end = 12.dp),
            )
        }
        error?.let {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, end = 12.dp),
            ) {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun LucideButton(icon: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(22.dp))
    }
}

/**
 * The product's mark, drawn from the map's own vocabulary: a note (hexagon) supporting a claim
 * (rounded square) about someone (circle). Decorative, so hidden from TalkBack.
 */
@Composable
internal fun BrandMark(modifier: Modifier) {
    val g = graphColors
    val line = MaterialTheme.colorScheme.outline
    Canvas(modifier.clearAndSetSemantics { }) {
        val w = size.width
        val r = w * 0.17f
        val a = Offset(w * 0.22f, w * 0.74f)
        val b = Offset(w * 0.52f, w * 0.26f)
        val c = Offset(w * 0.82f, w * 0.70f)
        drawLine(line, a, b, strokeWidth = w * 0.05f, cap = StrokeCap.Round)
        drawLine(line, b, c, strokeWidth = w * 0.05f, cap = StrokeCap.Round)
        drawPath(nodePath(NodeShape.HEXAGON, a, r), g.evidence)
        drawPath(nodePath(NodeShape.ROUNDED_SQUARE, b, r), g.claim)
        drawPath(nodePath(NodeShape.CIRCLE, c, r), g.entity)
    }
}

// ---------------------------------------------------------------------------------------------
// Needs you
// ---------------------------------------------------------------------------------------------

@Composable
private fun NeedsYou(
    attention: List<AttentionItem>,
    reviewKnown: Boolean,
    onOpen: (AttentionItem) -> Unit,
    onOpenReview: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 20.dp)) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().animateContentSize(),
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                when {
                    attention.isNotEmpty() -> attention.forEach { item ->
                        AttentionRow(item, onClick = { onOpen(item) })
                    }
                    reviewKnown -> CalmRow(
                        glyph = R.drawable.ic_lucide_check,
                        text = "Nothing waiting for review",
                        detail = "New proposals from your notes will show up here.",
                        onClick = null,
                    )
                    else -> CalmRow(
                        glyph = R.drawable.ic_lucide_quote,
                        text = "Review queue",
                        detail = "Not checked yet. Open it to see what is waiting.",
                        onClick = onOpenReview,
                    )
                }
            }
        }
    }
}

/** How each kind of attention is drawn: the map's shape for what it is about, and its colour. */
private data class AttentionLook(val shape: NodeShape, val outline: Outline, val icon: Int)

private fun lookOf(kind: AttentionKind): AttentionLook = when (kind) {
    AttentionKind.IN_DOUBT ->
        AttentionLook(NodeShape.ROUNDED_SQUARE, Outline.SOLID, R.drawable.ic_lucide_triangle_alert)
    AttentionKind.PROPOSALS ->
        AttentionLook(NodeShape.ROUNDED_SQUARE, Outline.DASHED, R.drawable.ic_lucide_quote)
    AttentionKind.REFUSED -> AttentionLook(NodeShape.CIRCLE, Outline.SOLID, R.drawable.ic_lucide_ban)
    AttentionKind.UNREAD -> AttentionLook(NodeShape.CIRCLE, Outline.SOLID, R.drawable.ic_lucide_bell)
    AttentionKind.OPEN_QUESTIONS ->
        AttentionLook(NodeShape.CIRCLE, Outline.DASHED, R.drawable.ic_lucide_message_circle_question)
    AttentionKind.MISSIONS_TO_CLOSE -> AttentionLook(NodeShape.DIAMOND, Outline.SOLID, R.drawable.ic_lucide_flag)
    AttentionKind.FAILED_NOTES ->
        AttentionLook(NodeShape.HEXAGON, Outline.SOLID, R.drawable.ic_lucide_file_x)
    AttentionKind.WAITING_TO_SEND ->
        AttentionLook(NodeShape.HEXAGON, Outline.DOTTED, R.drawable.ic_lucide_cloud_upload)
}

@Composable
private fun attentionColor(kind: AttentionKind): Color {
    val g = graphColors
    return when (kind) {
        AttentionKind.IN_DOUBT -> g.doubt
        AttentionKind.PROPOSALS -> g.claim
        AttentionKind.OPEN_QUESTIONS -> MaterialTheme.colorScheme.primary
        AttentionKind.MISSIONS_TO_CLOSE -> g.missionText
        AttentionKind.REFUSED, AttentionKind.FAILED_NOTES -> g.danger
        AttentionKind.UNREAD -> MaterialTheme.colorScheme.secondary
        AttentionKind.WAITING_TO_SEND -> g.evidence
    }
}

private fun destinationOf(kind: AttentionKind): String = when (kind) {
    AttentionKind.IN_DOUBT, AttentionKind.PROPOSALS -> "Opens review"
    AttentionKind.UNREAD -> "Opens the inbox"
    AttentionKind.OPEN_QUESTIONS -> "Opens open questions"
    AttentionKind.MISSIONS_TO_CLOSE -> "Opens missions"
    AttentionKind.FAILED_NOTES -> "Opens the note"
    AttentionKind.REFUSED, AttentionKind.WAITING_TO_SEND -> "Shows what is on this phone"
}

@Composable
private fun AttentionRow(item: AttentionItem, onClick: () -> Unit) {
    val look = lookOf(item.kind)
    val color = attentionColor(item.kind)
    val words = attentionLabel(item).removePrefix("${item.count} ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClickLabel = destinationOf(item.kind), role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = attentionLabel(item) + ". " + destinationOf(item.kind)
                role = Role.Button
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        NodeGlyph(look.shape, look.outline, color, painterResource(look.icon), Modifier.size(40.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            item.count.toString(),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = color,
            modifier = Modifier.widthIn(min = 28.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            words,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(R.drawable.ic_lucide_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun CalmRow(glyph: Int, text: String, detail: String, onClick: (() -> Unit)?) {
    val color = graphColors.evidence
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        NodeGlyph(
            NodeShape.CIRCLE,
            if (onClick != null) Outline.DASHED else Outline.SOLID,
            if (onClick != null) graphColors.claim else color,
            painterResource(glyph),
            Modifier.size(40.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.titleMedium)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onClick != null) {
            Icon(
                painterResource(R.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shortcuts and missions
// ---------------------------------------------------------------------------------------------

@Composable
private fun Shortcuts(
    activeMissions: Int,
    onOpenKnown: () -> Unit,
    onOpenMissions: () -> Unit,
    onOpenGraph: () -> Unit,
) {
    val g = graphColors
    // With larger text three columns cannot hold the words, so they stack.
    val stacked = LocalDensity.current.fontScale > 1.15f
    val tiles: @Composable (Modifier) -> Unit = { tile ->
        Shortcut(
            label = "What I know",
            detail = "Accepted claims",
            icon = R.drawable.ic_lucide_book_open,
            color = g.claim,
            onClick = onOpenKnown,
            modifier = tile,
        )
        Shortcut(
            label = "Missions",
            detail = if (activeMissions == 0) "Start one" else "$activeMissions open",
            icon = R.drawable.ic_lucide_flag,
            color = g.missionText,
            onClick = onOpenMissions,
            modifier = tile,
        )
        Shortcut(
            label = "Belief map",
            detail = "How it connects",
            icon = R.drawable.ic_lucide_share_2,
            color = g.entity,
            onClick = onOpenGraph,
            modifier = tile,
        )
    }
    val frame = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)
    if (stacked) {
        Column(frame, verticalArrangement = Arrangement.spacedBy(8.dp)) { tiles(Modifier.fillMaxWidth()) }
    } else {
        Row(frame, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Shortcut(
    label: String,
    detail: String,
    icon: Int,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.10f))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 84.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Column {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Missions(missions: List<MissionListItem>, onOpen: (MissionListItem) -> Unit, onOpenAll: () -> Unit) {
    val g = graphColors
    Column(Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle("Missions", trailing = "${missions.size}") }
            TextButton(onClick = onOpenAll, modifier = Modifier.padding(end = 8.dp, top = 16.dp)) {
                Text("See all")
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(missions, key = { it.id }) { mission ->
                val accent = when (mission.state) {
                    "blocked" -> g.doubt
                    "review" -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
                val questions = mission.openLoopCount ?: 0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, accent, RoundedCornerShape(14.dp))
                        .clickable(onClickLabel = "Open mission", role = Role.Button) { onOpen(mission) }
                        .semantics {
                            stateDescription = missionStateLabel(mission.state) +
                                if (questions > 0) ", $questions open questions" else ""
                        }
                        .heightIn(min = 56.dp)
                        .widthIn(max = 260.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                        .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    MissionGlyph(mission.state, Modifier.size(40.dp))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(
                            mission.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        SpaceTag(mission.spaceId)
                        Text(
                            missionStateLabel(mission.state) +
                                if (questions > 0) " · $questions ${if (questions == 1) "question" else "questions"}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (mission.state == "blocked") g.doubt else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun missionStateLabel(state: String): String = missionStateName(state)

@Composable
private fun SectionTitle(text: String, trailing: String? = null) {
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
            ),
            modifier = Modifier.semantics { heading() },
        )
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                trailing,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The notes spine
// ---------------------------------------------------------------------------------------------

/** Asking the server for the first time: placeholder nodes on the spine, not a blank page. */
@Composable
private fun NotesLoading() {
    val line = MaterialTheme.colorScheme.outlineVariant
    val block = MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier
            .padding(start = 16.dp, end = 20.dp)
            .semantics { contentDescription = "Loading your notes" },
    ) {
        repeat(3) { i ->
            Row(Modifier.fillMaxWidth().height(72.dp)) {
                Canvas(Modifier.width(SPINE_WIDTH).fillMaxHeight()) {
                    val d = density
                    val x = size.width / 2
                    val y = SPINE_NODE_Y.toPx()
                    drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f * d)
                    drawPath(
                        nodePath(NodeShape.HEXAGON, Offset(x, y), 15f * d),
                        line,
                        style = Stroke(1.8f * d, pathEffect = outlineEffect(Outline.DOTTED, d)),
                    )
                }
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.width((180 - i * 30).dp).height(14.dp)
                            .clip(RoundedCornerShape(7.dp)).background(block),
                    )
                    Box(
                        Modifier.width(90.dp).height(10.dp)
                            .clip(RoundedCornerShape(5.dp)).background(block),
                    )
                }
            }
        }
    }
}

/** No notes yet: the spine starts here, and points at the button that adds to it. */
@Composable
private fun NotesEmpty(offline: Boolean) {
    val g = graphColors
    val icon = painterResource(R.drawable.ic_lucide_mic)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 4.dp)) {
        Canvas(Modifier.width(SPINE_WIDTH).height(120.dp).clearAndSetSemantics { }) {
            val d = density
            val x = size.width / 2
            val c = Offset(x, SPINE_NODE_Y.toPx())
            drawPath(nodePath(NodeShape.HEXAGON, c, 15f * d), g.evidence.copy(alpha = 0.12f))
            drawPath(
                nodePath(NodeShape.HEXAGON, c, 15f * d),
                g.evidence,
                style = Stroke(1.8f * d, pathEffect = outlineEffect(Outline.DOTTED, d)),
            )
            drawIcon(icon, c, 15f * d, g.evidence)
            drawLine(
                g.evidence.copy(alpha = 0.5f),
                Offset(x, c.y + 22f * d),
                Offset(x, size.height),
                strokeWidth = 2f * d,
                pathEffect = outlineEffect(Outline.DOTTED, d),
                cap = StrokeCap.Round,
            )
        }
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (offline) "Nothing to show yet" else "Your first note starts here",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (offline) {
                    "This phone has not reached the server. Pull down to try again; " +
                        "you can still record now."
                } else {
                    "Tap the record button below and say something. It is saved on this " +
                        "phone first, and sent when there is a connection."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// On this phone
// ---------------------------------------------------------------------------------------------

@Composable
private fun PhoneRow(
    glyph: Int,
    outline: Outline,
    color: Color,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(12.dp),
    ) {
        NodeGlyph(NodeShape.HEXAGON, outline, color, painterResource(glyph), Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

@Composable
private fun UnownedWatchRow(note: WatchHandoff.Unowned, onClaim: () -> Unit, onDiscard: () -> Unit) {
    PhoneRow(glyph = R.drawable.ic_lucide_mic, outline = Outline.DOTTED, color = graphColors.evidence) {
        Text("Watch note with no known owner", style = MaterialTheme.typography.titleSmall)
        val at = java.time.Instant.ofEpochMilli(note.recordedAtEpochMs).toString()
        Text(
            "${dayLabel(at)} ${timeLabel(at)}, ${formatDuration(note.durationMs)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onClaim, modifier = Modifier.heightIn(min = 48.dp)) { Text("This is mine") }
            TextButton(onClick = onDiscard, modifier = Modifier.heightIn(min = 48.dp)) { Text("Discard") }
        }
    }
}

/** Something nobody can be shown to own: when and what kind, nothing of what is in it. */
@Composable
private fun StrayRow(stray: Stray, onClaim: () -> Unit, onDiscard: () -> Unit) {
    var confirming by remember { mutableStateOf<Boolean?>(null) }
    val kind = strayKind(stray.command)
    PhoneRow(glyph = R.drawable.ic_lucide_ban, outline = Outline.DOTTED, color = graphColors.evidence) {
        Text(
            if (stray.claimable) "$kind from an earlier pairing" else "$kind from another account on this phone",
            style = MaterialTheme.typography.titleSmall,
        )
        val at = java.time.Instant.ofEpochMilli(stray.atEpochMs).toString()
        Text(
            "${dayLabel(at)} ${timeLabel(at)}. Its content is hidden." + if (stray.claimable) {
                " Nothing is sent unless you say it is yours."
            } else {
                " It will be sent if that person pairs this phone again."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (stray.claimable) {
                TextButton(onClick = { confirming = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("This is mine")
                }
            }
            TextButton(onClick = { confirming = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Discard")
            }
        }
    }
    val claim = confirming ?: return
    AlertDialog(
        onDismissRequest = { confirming = null },
        title = { Text(if (claim) "Is this yours?" else "Discard this item?") },
        text = {
            Text(
                when {
                    claim -> "It will be shown to you and sent from your account. Only claim what you made."
                    stray.claimable -> "It is deleted from this phone and cannot be recovered. It may be someone else's."
                    else -> "This destroys another person's work. It is deleted from this phone and cannot be recovered."
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    confirming = null
                    if (claim) onClaim() else onDiscard()
                },
            ) { Text(if (claim) "This is mine" else "Discard") }
        },
        dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } },
    )
}

/** What kind of thing it is, without saying whose. */
private fun strayKind(commandType: String?): String = when (commandType) {
    null -> "A recording"
    "capture.create" -> "A written note"
    "mission.link_note", "mission.unlink_note", "mission.dismiss_note" -> "A note's mission"
    "transcript.correct" -> "A transcript correction"
    "claim.propose", "claim.accept", "claim.retract" -> "A decision about a claim"
    "mission.create", "mission.transition" -> "A mission change"
    "open_loop.answer", "open_loop.dismiss_answer" -> "A decision about a question"
    else -> "An item"
}

/** Kept back until its owner says where it goes. */
private fun needsChoice(owner: String?, spaceId: String, pending: Boolean): Boolean =
    pending && spaceId.isEmpty() && !isUnresolvedOwner(owner)

@Composable
private fun QueuedRow(
    note: OutboxNote,
    onDiscard: () -> Unit,
    onChoose: (String) -> Unit,
    onSendAgain: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
) {
    val held = needsChoice(note.accountId, note.spaceId, note.state == OutboxNote.STATE_PENDING)
    val refused = note.state == OutboxNote.STATE_REFUSED
    val g = graphColors
    PhoneRow(
        glyph = if (refused) R.drawable.ic_lucide_ban else R.drawable.ic_lucide_cloud_upload,
        outline = if (refused) Outline.SOLID else Outline.DOTTED,
        color = if (refused) g.danger else g.evidence,
    ) {
        Text(note.title ?: "Untitled note", style = MaterialTheme.typography.titleSmall)
        SpaceTag(note.spaceId)
        Text(
            "${formatDuration(note.durationMs)}, " +
                if (held) "waiting for you to choose where" else describe(note).replaceFirstChar { it.lowercase() },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (note.state == OutboxNote.STATE_SENDING && note.byteSize > 0) {
            LinearProgressIndicator(
                progress = { note.sentBytes.toFloat() / note.byteSize.toFloat() },
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
        }
        note.lastError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (held) ChooseSpaceButton(onChoose)
        // Until the upload starts; after that the server is asked, from the note.
        if (refused || (note.uploadId == null && note.state != OutboxNote.STATE_SENT)) {
            TextButton(onClick = onRename, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Rename") }
        }
        if (refused) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = onSendAgain, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text("Send again")
                }
                TextButton(onClick = onDiscard, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text("Discard this recording")
                }
            }
        } else if (note.state != OutboxNote.STATE_SENT) {
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text("Delete this recording", color = g.danger)
            }
        }
    }
}

/**
 * What a queued recording is doing. `attempts` is surfaced because "waiting for a connection"
 * and "tried four times and failed" look identical otherwise.
 */
private fun describe(note: OutboxNote): String = when {
    note.state == OutboxNote.STATE_REFUSED -> "Not sent"
    note.state == OutboxNote.STATE_SENT -> "Sent"
    note.state == OutboxNote.STATE_SENDING -> "Sending"
    note.attempts > 0 -> "Not sent yet, tried ${note.attempts} times"
    else -> "Waiting for a connection"
}

@Composable
private fun PendingCommandRow(
    command: PendingCommand,
    /** What a written note is called, when it has been named. */
    name: String?,
    onDismiss: () -> Unit,
    onChoose: (String) -> Unit,
    onReview: () -> Unit,
    review: List<ReviewClaim>?,
    onDelete: () -> Unit,
    onRename: () -> Unit,
) {
    val held = needsChoice(command.accountId, command.spaceId, command.state == PendingCommand.STATE_PENDING)
    val refused = command.state == PendingCommand.STATE_REFUSED
    val g = graphColors
    PhoneRow(
        glyph = if (refused) R.drawable.ic_lucide_ban else R.drawable.ic_lucide_quote,
        outline = if (refused) Outline.SOLID else Outline.DOTTED,
        color = if (refused) g.danger else g.claim,
    ) {
        val refusal = if (refused && command.commandType == "claim.accept") refusedAccept(command, review) else null
        Text(refusal?.title ?: name ?: describeCommand(command.commandType), style = MaterialTheme.typography.titleSmall)
        if (refusal != null) {
            Text("Not accepted", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SpaceTag(command.spaceId)
        // A refusal is the server's considered answer and will not change on its own.
        (refusal?.reason ?: command.refusedReason)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } ?: Text(
            if (held) {
                "Waiting for you to choose where"
            } else if (command.attempts > 0) {
                "Not sent yet, tried ${command.attempts} times"
            } else {
                "Waiting for a connection"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        command.lastError?.takeIf { command.refusedReason == null }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (held) ChooseSpaceButton(onChoose)
        if (command.commandType == "capture.create" && command.state == PendingCommand.STATE_PENDING) {
            if (command.attempts == 0) {
                TextButton(onClick = onRename, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Rename") }
            }
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text("Delete note", color = g.danger)
            }
        }
        if (refused) {
            // Offered, never done for the person: they read it again and decide.
            if (command.commandType == "claim.accept") {
                TextButton(onClick = onReview, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text("Review it again")
                }
            }
            TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text("Dismiss")
            }
        }
    }
}

/** What a queued command is, in the words the rest of the app uses. */
private fun describeCommand(commandType: String): String = when (commandType) {
    "transcript.correct" -> "A transcript you corrected"
    "claim.propose" -> "A line you cited"
    "claim.accept" -> "A claim you accepted"
    "claim.retract" -> "A claim you withdrew"
    "capture.create" -> "A note you wrote"
    "mission.link_note" -> "A note you added to a mission"
    "mission.unlink_note" -> "A note you removed from a mission"
    "mission.dismiss_note" -> "A suggestion you turned down"
    "mission.set_entities" -> "What a mission is about"
    "mission.create" -> "A mission you created"
    "mission.transition" -> "A mission you moved"
    "open_loop.answer" -> "An answer you gave"
    "open_loop.dismiss_answer" -> "A suggestion you dismissed"
    else -> commandType
}

// ---------------------------------------------------------------------------------------------
// The capture dock
// ---------------------------------------------------------------------------------------------

/**
 * Where saying something starts: one tap on the orb, in the thumb's natural reach.
 *
 * The orb is the app's signature. Three small nodes in the map's colours sit on an orbit around
 * it — a note, a claim, someone — the whole idea of the product at a glance. While recording the
 * orbit turns and breathes with the microphone level, the only honest answer to "is this thing
 * hearing me". With animations off it holds still and the level shows as bars alone.
 *
 * The name field appears only while recording, so the first tap is never delayed by a form.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CaptureDock(
    recording: Boolean,
    elapsedMs: Long,
    amplitude: Int,
    motion: Boolean,
    title: String,
    onTitleChange: (String) -> Unit,
    diarize: Boolean,
    onDiarizeChange: (Boolean) -> Unit,
    onToggle: () -> Unit,
    onWrite: () -> Unit,
    onOpenSearch: () -> Unit,
    destination: Space?,
    onChooseDestination: (String) -> Unit,
) {
    val live = recordingColor
    // MediaRecorder reports 0..32767. The square root keeps a quiet voice visible.
    val level = (kotlin.math.sqrt(amplitude.coerceAtLeast(0).toFloat()) / 181f).coerceIn(0f, 1f)
    val history = remember { mutableStateListOf<Float>() }
    LaunchedEffect(elapsedMs, recording) {
        if (!recording) {
            history.clear()
        } else {
            history.add(level)
            while (history.size > 48) history.removeAt(0)
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        shadowElevation = 12.dp,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .then(if (isCramped()) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .animateContentSize(animationSpec = tween(if (motion) 280 else 0))
                .padding(horizontal = 20.dp)
                .padding(top = 14.dp, bottom = 10.dp),
        ) {
            if (recording) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatDuration(elapsedMs),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = live,
                        modifier = Modifier.semantics {
                            contentDescription = "Recording, ${formatDuration(elapsedMs)}"
                        },
                    )
                    Spacer(Modifier.width(16.dp))
                    LevelBars(history, live, Modifier.weight(1f).height(40.dp))
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = onTitleChange,
                    label = { Text("What is this about? (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }

            // Side by side, and on two lines when the text is large.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                DestinationChip(destination, onChooseDestination, locked = recording)
                // Off by default: it roughly doubles the work on the server (ADR 0018).
                VoicesChip(diarize, onDiarizeChange)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                DockAction(
                    icon = R.drawable.ic_lucide_pen_line,
                    label = "Write",
                    description = "Write a note",
                    enabled = !recording,
                    onClick = onWrite,
                    modifier = Modifier.weight(1f),
                )
                RecordOrb(
                    recording = recording,
                    level = level,
                    motion = motion,
                    onToggle = onToggle,
                )
                DockAction(
                    icon = R.drawable.ic_lucide_search,
                    label = "Search",
                    description = "Search your notes",
                    enabled = !recording,
                    onClick = onOpenSearch,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DockAction(
    icon: Int,
    label: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(if (enabled) 1f else 0.38f, label = "dock-alpha")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                if (!enabled) stateDescription = "Unavailable while recording"
            }
            .heightIn(min = 64.dp)
            .padding(top = 8.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(4.dp))
        // One word beside the orb: at the largest text on a narrow phone it shrinks, not breaks.
        val style = MaterialTheme.typography.labelLarge
        var shrink by remember(LocalDensity.current, LocalConfiguration.current) { mutableFloatStateOf(1f) }
        Text(
            label,
            style = style.copy(fontSize = style.fontSize * shrink),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            maxLines = 1,
            softWrap = false,
            onTextLayout = { if (it.didOverflowWidth && shrink > 0.5f) shrink *= 0.9f },
        )
    }
}

@Composable
private fun RecordOrb(recording: Boolean, level: Float, motion: Boolean, onToggle: () -> Unit) {
    val live = recordingColor
    val idle = MaterialTheme.colorScheme.primary
    val onIdle = MaterialTheme.colorScheme.onPrimary
    val g = graphColors
    val orbitColor = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.surface
    val disc by animateColorAsState(if (recording) live else idle, label = "orb-color")
    val corner by animateDpAsState(if (recording) 24.dp else 40.dp, label = "orb-shape")
    val breath by animateFloatAsState(if (recording) level else 0f, label = "orb-level")
    val mic = painterResource(R.drawable.ic_lucide_mic)

    // One orchestrated moment on arrival: the three nodes fan out onto the orbit.
    val arrival = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (motion) arrival.animateTo(1f, tween(700, delayMillis = 150, easing = FastOutSlowInEasing))
    }
    // Only composed while recording, so an idle home screen draws nothing frame by frame.
    val angle = if (recording && motion) {
        val spin = rememberInfiniteTransition(label = "orbit")
        val turning by spin.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart),
            label = "orbit-angle",
        )
        turning
    } else {
        0f
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(116.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = if (recording) "Stop" else "Record", role = Role.Button, onClick = onToggle)
            .clearAndSetSemantics {
                contentDescription = if (recording) "Stop recording" else "Record a voice note"
                role = Role.Button
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val d = density
            val c = center
            val orbit = (46f + 6f * breath) * d * (0.6f + 0.4f * arrival.value)
            drawCircle(
                if (recording) live.copy(alpha = 0.18f + 0.3f * breath) else orbitColor,
                radius = orbit,
                center = c,
                style = Stroke(1.5f * d),
            )
            val nodes = listOf(
                Triple(NodeShape.HEXAGON, g.evidence, -150f),
                Triple(NodeShape.ROUNDED_SQUARE, g.claim, -30f),
                Triple(NodeShape.CIRCLE, g.entity, 90f),
            )
            rotate(angle, c) {
                nodes.forEach { (shape, color, deg) ->
                    val a = (deg * arrival.value) * PI.toFloat() / 180f
                    val p = Offset(c.x + orbit * cos(a), c.y + orbit * sin(a))
                    drawCircle(surface, radius = 7.5f * d, center = p)
                    drawPath(nodePath(shape, p, 5.5f * d), color.copy(alpha = arrival.value))
                }
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(corner))
                .background(disc),
        ) {
            if (recording) {
                Box(
                    Modifier.size(22.dp).clip(RoundedCornerShape(4.dp)).background(Color.White),
                )
            } else {
                Icon(mic, contentDescription = null, tint = onIdle, modifier = Modifier.size(32.dp))
            }
        }
    }
}

/** The last few seconds of microphone level, newest on the right. */
@Composable
private fun LevelBars(history: List<Float>, color: Color, modifier: Modifier) {
    Canvas(modifier.clearAndSetSemantics { }) {
        val d = density
        val bars = 48
        val gap = 2f * d
        val w = ((size.width - gap * (bars - 1)) / bars).coerceAtLeast(1f)
        val offset = bars - history.size
        for (i in 0 until bars) {
            val v = history.getOrNull(i - offset) ?: 0f
            val h = (size.height * (0.08f + 0.92f * v)).coerceAtLeast(2f * d)
            val x = i * (w + gap) + w / 2
            drawLine(
                color.copy(alpha = if (i - offset < 0) 0.25f else 1f),
                Offset(x, size.height / 2 - h / 2),
                Offset(x, size.height / 2 + h / 2),
                strokeWidth = w,
                cap = StrokeCap.Round,
            )
        }
    }
}
