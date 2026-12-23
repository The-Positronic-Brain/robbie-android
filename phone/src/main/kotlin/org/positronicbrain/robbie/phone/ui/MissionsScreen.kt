@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package org.positronicbrain.robbie.phone.ui

import org.positronicbrain.robbie.core.voicesShown
import org.positronicbrain.robbie.core.offersDestinationChoice
import org.positronicbrain.robbie.core.missionOrganization
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.MissionAction
import org.positronicbrain.robbie.core.MissionGroupKind
import org.positronicbrain.robbie.core.MissionListItem
import org.positronicbrain.robbie.core.MissionSnapshot
import org.positronicbrain.robbie.core.MissionStates
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.OpenQuestion
import org.positronicbrain.robbie.core.OpenQuestionState
import org.positronicbrain.robbie.core.PendingMission
import org.positronicbrain.robbie.core.RefusedMission
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.core.TimelineEntry
import org.positronicbrain.robbie.core.describeTimeline
import org.positronicbrain.robbie.core.groupMissions
import org.positronicbrain.robbie.core.loopTypeName
import org.positronicbrain.robbie.core.missionActions
import org.positronicbrain.robbie.core.missionDraftProblem
import org.positronicbrain.robbie.core.missionStateName
import org.positronicbrain.robbie.core.openQuestionState
import org.positronicbrain.robbie.core.openQuestionTotal
import org.positronicbrain.robbie.core.orderOpenQuestions
import org.positronicbrain.robbie.core.timelineNewestFirst
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.CapturePhase
import org.positronicbrain.robbie.core.CaptureState
import org.positronicbrain.robbie.core.EntitySummary
import org.positronicbrain.robbie.core.NoteDecision
import org.positronicbrain.robbie.core.QueuedView
import org.positronicbrain.robbie.core.isTerminalMissionState
import org.positronicbrain.robbie.core.missionNotes
import org.positronicbrain.robbie.phone.R

/*
 * Missions on the phone: the list by status, a new one, one in full, and the open questions
 * across all of them. Every mission is the amber diamond with a flag (DESIGN.md); its state is
 * the outline and the icon, never the colour alone.
 */

/** The filled amber of a mission's primary action, legible in both themes (4.5:1 for text). */
@Composable
private fun missionActionColors(): Pair<Color, Color> {
    val g = graphColors
    return if (isSystemInDarkTheme()) g.mission to g.onNode else g.missionText to Color.White
}

@Composable
private fun ShowMessages(message: String?, snackbar: SnackbarHostState, onDismissMessage: () -> Unit) {
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onDismissMessage()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The list
// ---------------------------------------------------------------------------------------------

@Composable
fun MissionsScreen(
    missions: List<MissionListItem>?,
    /** Created on this phone, not yet confirmed by the brain. */
    pending: List<PendingMission>,
    /** Creations the brain refused or could not finish, kept until the person dismisses them. */
    refused: List<RefusedMission>,
    onDismissRefused: (RefusedMission) -> Unit,
    /** Mission id → the state a queued, unsent move will put it in. */
    moves: Map<String, String>,
    loading: Boolean,
    error: String?,
    message: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onOpenQuestions: () -> Unit,
    onDismissMessage: () -> Unit,
    filter: String?,
    onChooseFilter: (String?) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ShowMessages(message, snackbar, onDismissMessage)
    LaunchedEffect(Unit) { onRefresh() }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val (fabColor, onFab) = missionActionColors()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { RobbieTopBar("Missions", onBack, scroll) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                containerColor = fabColor,
                contentColor = onFab,
                icon = { Icon(painterResource(R.drawable.ic_lucide_plus), contentDescription = null) },
                text = { Text("New mission", fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading && missions != null,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                item(key = "space-filter") {
                    SpaceFilterChip(filter, onChooseFilter, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                if (error != null) item(key = "error") {
                    ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                // Above every state, loading and empty included: a refusal is read whatever the
                // list beneath it could or could not load.
                if (refused.isNotEmpty()) {
                    item(key = "h-refused") {
                        ListHeading("Needs your attention", trailing = "${refused.size}")
                    }
                    items(refused, key = { "r-${it.command.clientCommandId}" }) {
                        RefusedMissionCard(it, onDismiss = { onDismissRefused(it) })
                    }
                }
                when {
                    missions == null && loading -> item(key = "loading") { MissionsLoading() }
                    missions == null && pending.isEmpty() -> item(key = "unknown") {
                        KindEmptyState(
                            NodeShape.DIAMOND, graphColors.mission, R.drawable.ic_lucide_flag,
                            title = "Missions are not loaded",
                            detail = "This phone could not reach the brain. Pull down to try again.",
                            action = "Try again", onAction = onRefresh,
                        )
                    }
                    missions != null && missions.isEmpty() && pending.isEmpty() -> item(key = "empty") {
                        KindEmptyState(
                            NodeShape.DIAMOND, graphColors.mission, R.drawable.ic_lucide_flag,
                            title = "No missions yet",
                            detail = "A mission is something you are working toward. Notes and claims " +
                                "can be filed under it, and agents pick it up where you left off.",
                            outline = Outline.DASHED,
                            action = "Start a mission", onAction = onNew,
                        )
                    }
                    else -> {
                        val known = missions.orEmpty()
                        if (pending.isNotEmpty()) {
                            item(key = "h-pending") {
                                ListHeading("Waiting to send", trailing = "${pending.size}")
                            }
                            items(pending, key = { "p-${it.clientCommandId}" }) { PendingMissionCard(it) }
                        }
                        if (missions == null) item(key = "stale") {
                            QuietLine("The rest could not be loaded. Pull down to try again.")
                        }
                        if (known.isNotEmpty()) item(key = "summary") {
                            MissionsSummary(known, onOpenQuestions)
                        }
                        groupMissions(known).forEach { group ->
                            item(key = "h-${group.kind}") {
                                ListHeading(
                                    group.kind.title,
                                    trailing = "${group.missions.size}",
                                    color = if (group.kind == MissionGroupKind.NEEDS_YOU) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        null
                                    },
                                )
                            }
                            items(group.missions, key = { it.id }) { mission ->
                                MissionCard(mission, moves[mission.id], onClick = { onOpen(mission.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Two numbers that send somewhere: open questions, and missions only a person can close. */
@Composable
private fun MissionsSummary(missions: List<MissionListItem>, onOpenQuestions: () -> Unit) {
    val questions = openQuestionTotal(missions)
    val active = missions.count { it.state == MissionStates.ACTIVE }
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        StatTile(
            value = "$active",
            label = if (active == 1) "active mission" else "active missions",
            color = graphColors.missionText,
            icon = R.drawable.ic_lucide_flag,
            onClick = null,
            modifier = Modifier.weight(1f),
        )
        StatTile(
            // Unknown is a dash, never a zero.
            value = questions?.toString() ?: "–",
            label = if (questions == 1) "open question" else "open questions",
            color = MaterialTheme.colorScheme.primary,
            icon = R.drawable.ic_lucide_message_circle_question,
            onClick = onOpenQuestions,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatTile(value: String, label: String, color: Color, icon: Int, onClick: (() -> Unit)?, modifier: Modifier) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = color.copy(alpha = 0.10f),
        modifier = modifier
            .heightIn(min = 72.dp)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClickLabel = "Open $label", onClick = onClick)
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) { },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
            Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = color)
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MissionCard(mission: MissionListItem, movingTo: String?, onClick: () -> Unit) {
    val g = graphColors
    val closed = mission.state == MissionStates.DONE || mission.state == MissionStates.ABANDONED
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            when (mission.state) {
                MissionStates.REVIEW -> MaterialTheme.colorScheme.primary
                MissionStates.BLOCKED -> g.doubt
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable(onClickLabel = "Open mission", role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { stateDescription = missionStateName(mission.state) },
    ) {
        Row(Modifier.padding(start = 10.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
            MissionGlyph(mission.state, Modifier.size(48.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    mission.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (closed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                SpaceTag(mission.spaceId)
                mission.objective?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Pill(
                        missionStateName(mission.state),
                        when (mission.state) {
                            MissionStates.REVIEW -> MaterialTheme.colorScheme.primary
                            MissionStates.BLOCKED -> g.doubt
                            MissionStates.ACTIVE -> g.missionText
                            else -> null
                        },
                    )
                    mission.openLoopCount?.takeIf { it > 0 }?.let {
                        Pill(if (it == 1) "1 open question" else "$it open questions", MaterialTheme.colorScheme.primary)
                    }
                    mission.claimsInDoubt?.takeIf { it > 0 }?.let {
                        Pill(if (it == 1) "1 claim in doubt" else "$it claims in doubt", g.doubt)
                    }
                    mission.dueAt?.let { Pill(dueLabel(it)) }
                    // A move made here and not yet confirmed: said, not guessed at.
                    movingTo?.let { Pill("Moving to ${missionStateName(it).lowercase()} · waiting to send", MaterialTheme.colorScheme.primary) }
                }
            }
        }
    }
}

/**
 * A mission made on this phone that the brain has not confirmed. It has no id yet, so it cannot
 * be opened; the dashed diamond and the pill say it is still on its way.
 */
@Composable
private fun PendingMissionCard(mission: PendingMission) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .semantics(mergeDescendants = true) { stateDescription = "Waiting to send" },
    ) {
        Row(Modifier.padding(start = 10.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
            MissionGlyph(MissionStates.DRAFT, Modifier.size(48.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(mission.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                SpaceTag(mission.spaceId)
                if (mission.objective.isNotBlank()) {
                    Text(
                        mission.objective,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Pill(
                        if (mission.spaceId.isEmpty()) "Choose where to save it on the home screen" else "Waiting to send",
                        MaterialTheme.colorScheme.primary,
                    )
                    Pill(if (mission.willBe == MissionStates.ACTIVE) "Will start" else "Draft")
                }
            }
        }
    }
}

/** A creation that did not go as asked: the reason stays here until the person has read it. */
@Composable
private fun RefusedMissionCard(mission: RefusedMission, onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                mission.title.ifBlank { "A mission you created" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                mission.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            androidx.compose.material3.TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
            ) { Text("Got it") }
        }
    }
}

@Composable
private fun MissionsLoading() {
    val block = MaterialTheme.colorScheme.surfaceVariant
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.padding(16.dp).semantics { contentDescription = "Loading missions" }) {
        repeat(3) { i ->
            Row(Modifier.fillMaxWidth().height(84.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(48.dp)) {
                    drawPath(
                        nodePath(NodeShape.DIAMOND, center, size.minDimension * 0.34f),
                        line,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f * density, pathEffect = outlineEffect(Outline.DOTTED, density)),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(Modifier.width((200 - i * 40).dp).height(14.dp), shape = RoundedCornerShape(7.dp), color = block) {}
                    Surface(Modifier.width(120.dp).height(10.dp), shape = RoundedCornerShape(5.dp), color = block) {}
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// A new mission
// ---------------------------------------------------------------------------------------------

@Composable
fun NewMissionScreen(
    error: String?,
    onBack: () -> Unit,
    onCreate: (title: String, objective: String, doneWhen: String, start: Boolean, organization: Space?) -> Unit,
    /** The organization the lists are narrowed to, if any, and where recordings go. */
    filter: String?,
    recording: String?,
) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val spaces = LocalSpaces.current
    val organization = missionOrganization(spaces, chosen, filter, recording)
    var title by rememberSaveable { mutableStateOf("") }
    var objective by rememberSaveable { mutableStateOf("") }
    var doneWhen by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf(true) }
    var tried by rememberSaveable { mutableStateOf(false) }
    val problem = missionDraftProblem(title, objective)
    val (buttonColor, onButton) = missionActionColors()
    val cramped = isCramped()
    val create: @Composable () -> Unit = {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.navigationBarsPadding()) {
            Column(Modifier.padding(16.dp)) {
                if (tried && problem != null) {
                    Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = {
                        tried = true
                        if (problem == null) onCreate(title, objective, doneWhen, start, organization)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = buttonColor, contentColor = onButton),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_lucide_flag), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (start) "Create and start" else "Save as draft", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { RobbieTopBar("New mission", onBack) },
        bottomBar = { if (!cramped) create() },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // The diamond it will be, in the state it will start in.
            Row(verticalAlignment = Alignment.CenterVertically) {
                MissionGlyph(if (start) MissionStates.ACTIVE else MissionStates.DRAFT, Modifier.size(56.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    "Something you are working toward. Notes and claims can be filed under it, and " +
                        "only you can close it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            error?.let { ErrorBanner(it) }
            if (offersDestinationChoice(spaces)) {
                Column {
                    Text("Organization", style = MaterialTheme.typography.titleSmall)
                    DestinationChip(organization, onChoose = { chosen = it })
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(300) },
                label = { Text("Name") },
                placeholder = { Text("Porto office lease") },
                singleLine = true,
                isError = tried && title.isBlank(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = objective,
                onValueChange = { objective = it },
                label = { Text("What is it for?") },
                placeholder = { Text("Sign a lease for the Porto office before March") },
                minLines = 3,
                isError = tried && objective.isBlank(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().fitAboveKeyboard(),
            )
            OutlinedTextField(
                value = doneWhen,
                onValueChange = { doneWhen = it },
                label = { Text("Done when… (optional)") },
                placeholder = { Text("The lease is signed and filed") },
                supportingText = { Text("What finished looks like, so it can be checked later.") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().fitAboveKeyboard(),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Switch) { start = !start },
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Start it now", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (start) "It begins as active." else "It stays a draft until you start it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = start, onCheckedChange = null)
            }
            if (cramped) create()
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// One mission
// ---------------------------------------------------------------------------------------------

@Composable
fun MissionScreen(
    missionId: String,
    snapshot: MissionSnapshot?,
    timeline: List<TimelineEntry>,
    loading: Boolean,
    error: String?,
    message: String?,
    queuedLoops: Set<String>,
    /** The state a move made on this phone will put the mission in, until the brain confirms it. */
    queuedMove: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onMove: (toState: String, reason: String?) -> Unit,
    onAnswer: (OpenQuestion, String) -> Unit,
    onDismissProposal: (OpenQuestion) -> Unit,
    onOpenReview: () -> Unit,
    onDismissMessage: () -> Unit,
    /** Queued decisions, so what was just tapped shows before the brain answers. */
    queued: QueuedView,
    gone: Boolean,
    entities: List<EntitySummary>?,
    undo: Undo?,
    onUndo: (Undo) -> Unit,
    onUndoShown: (Undo) -> Unit,
    onOpenNote: (String) -> Unit,
    onNameVoices: (String) -> Unit,
    onDecideNote: (NoteDecision, spaceId: String, evidenceId: String, seen: Int?) -> Unit,
    onLoadEntities: (spaceId: String) -> Unit,
    onSetEntities: (spaceId: String, List<String>) -> Unit,
    recording: CaptureState,
    elapsedMs: Long,
    onToggleRecording: (spaceId: String) -> Unit,
    onWrite: (spaceId: String) -> Unit,
    /** Recorded or written here for this mission and not yet at the brain. */
    unsentHere: Int,
    savedRecording: String?,
    onNameRecording: (String) -> Unit,
    onSavedShown: () -> Unit,
    /** Null where this person may not move the mission, or there is nowhere to move it. */
    onMoveOrganization: (() -> Unit)?,
) {
    val snackbar = remember { SnackbarHostState() }
    RecordingSavedMessage(savedRecording, snackbar, onNameRecording, onSavedShown)
    ShowMessages(message, snackbar, onDismissMessage)
    UndoSnackbar(undo, snackbar, onUndo, onUndoShown)
    var editingAbout by rememberSaveable { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var confirming by remember { mutableStateOf<MissionAction?>(null) }
    val shown = snapshot?.takeIf { it.mission.id == missionId }
    val notes = remember(shown, queued) { shown?.let { missionNotes(it, queued.noteDecisions) } }
    val queuedAbout = queued.entities[missionId]
    val mayWrite = shown != null && canWriteIn(shown.mission.spaceId)

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { RobbieTopBar(shown?.mission?.title ?: "Mission", onBack, scroll) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading && shown != null,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                if (error != null) item(key = "error") {
                    ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (shown == null) {
                    item(key = "state") {
                        if (gone) {
                            KindEmptyState(
                                NodeShape.DIAMOND, graphColors.mission, R.drawable.ic_lucide_flag,
                                title = "This mission is no longer here",
                                detail = "It was moved or deleted, or it is in an organization you can no longer see.",
                            )
                        } else if (loading) {
                            Column(
                                Modifier.fillMaxWidth().padding(48.dp).semantics { contentDescription = "Loading the mission" },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) { CircularProgressIndicator() }
                        } else {
                            KindEmptyState(
                                NodeShape.DIAMOND, graphColors.mission, R.drawable.ic_lucide_flag,
                                title = "Could not open this mission",
                                detail = "Pull down to try again when there is a connection.",
                                action = "Try again", onAction = onRefresh,
                            )
                        }
                    }
                    return@LazyColumn
                }
                val m = shown.mission
                item(key = "hero") { MissionHero(shown) }
                if (queuedMove != null) item(key = "moving") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_lucide_cloud_upload), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Moving to ${missionStateName(queuedMove).lowercase()} is waiting to send.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "actions") {
                    MissionActions(m.state, queuedMove != null, onMoveOrganization) { action ->
                        if (action.needsReason || action.closes) confirming = action else onMove(action.toState, null)
                    }
                }

                // Absent from an older server, and then none of this is offered.
                if (notes != null) {
                    if (mayWrite && !isTerminalMissionState(m.state)) {
                        item(key = "capture") {
                            val busy = recording.phase == CapturePhase.STARTING ||
                                recording.phase == CapturePhase.RECORDING
                            val mine = busy && recording.missionId == m.id
                            MissionCapture(
                                spaceId = m.spaceId,
                                missionTitle = m.title,
                                recordingThis = mine,
                                recordingElsewhere = busy && !mine,
                                elapsedMs = elapsedMs,
                                onToggleRecording = { onToggleRecording(m.spaceId) },
                                onWrite = { onWrite(m.spaceId) },
                            )
                        }
                    }
                    if (unsentHere > 0) item(key = "unsent") {
                        QuietLine(
                            if (unsentHere == 1) "1 note for this mission is waiting to send."
                            else "$unsentHere notes for this mission are waiting to send.",
                        )
                    }
                    missionNoteSections(
                        snapshot = shown,
                        notes = notes,
                        queuedEntities = queuedAbout,
                        entities = entities,
                        onOpenNote = onOpenNote,
                        onNameVoices = onNameVoices,
                        onDecide = { decision, note, seen -> onDecideNote(decision, m.spaceId, note, seen) },
                        onEditEntities = {
                            onLoadEntities(m.spaceId)
                            editingAbout = true
                        },
                    )
                }

                val questions = orderOpenQuestions(
                    shown.openLoops.map { OpenQuestion(it, m.id, m.title, m.spaceId) },
                )
                item(key = "q-h") {
                    ListHeading("Open questions", trailing = "${questions.size}")
                }
                if (questions.isEmpty()) {
                    item(key = "q-none") { QuietLine("Nothing unresolved on this mission.") }
                }
                items(questions, key = { "q-${it.loop.id}" }) { q ->
                    QuestionCard(
                        question = q,
                        showMission = false,
                        queued = q.loop.id in queuedLoops,
                        onAnswer = { onAnswer(q, it) },
                        onDismissProposal = { onDismissProposal(q) },
                    )
                }

                if (shown.claimsNeedingReview.isNotEmpty() || shown.openContradictions.isNotEmpty()) {
                    item(key = "doubt-h") {
                        ListHeading("Needs a second look", trailing = "${shown.claimsNeedingReview.size + shown.openContradictions.size}")
                    }
                    items(shown.claimsNeedingReview, key = { "d-${it.id}" }) { c ->
                        ClaimLine(
                            statement = c.statement,
                            detail = c.reason.ifBlank { null },
                            standing = org.positronicbrain.robbie.core.ClaimStanding.IN_DOUBT,
                            onClick = onOpenReview,
                        )
                    }
                    items(shown.openContradictions, key = { "x-${it.id}" }) { x ->
                        ClaimLine(
                            statement = x.claimAStatement,
                            detail = "Contradicts: ${x.claimBStatement}",
                            standing = org.positronicbrain.robbie.core.ClaimStanding.CONTESTED,
                            onClick = null,
                        )
                    }
                }

                if (shown.verifiedClaims.isNotEmpty()) {
                    item(key = "held-h") { ListHeading("What it rests on", trailing = "${shown.verifiedClaims.size}") }
                    items(shown.verifiedClaims, key = { "c-${it.id}" }) { c ->
                        ClaimLine(c.statement, null, org.positronicbrain.robbie.core.ClaimStanding.HELD, null)
                    }
                }

                if (shown.recentDecisions.isNotEmpty()) {
                    item(key = "dec-h") { ListHeading("Decisions", trailing = "${shown.recentDecisions.size}") }
                    items(shown.recentDecisions, key = { "dec-${it.id}" }) { d ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                            Text(voicesShown(d.title), style = MaterialTheme.typography.titleSmall)
                            if (d.statement.isNotBlank()) {
                                Text(voicesShown(d.statement), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            d.decidedAt?.let { Text(relativeLabel(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }

                item(key = "t-h") { ListHeading("History", trailing = if (timeline.isEmpty()) null else "${timeline.size}") }
                if (timeline.isEmpty()) {
                    item(key = "t-none") { QuietLine(if (loading) "Reading the history…" else "No history could be read.") }
                }
                val newest = timelineNewestFirst(timeline)
                items(newest.size, key = { "t-${newest[it].sequence}-${newest[it].eventType}" }) { i ->
                    TimelineRow(newest[i], last = i == newest.lastIndex, missionTitle = m.title)
                }
            }
        }
    }

    if (editingAbout && shown != null) {
        EntitiesDialog(
            entities = entities,
            selected = (queuedAbout ?: shown.entities.map { it.id }).toSet(),
            onDismiss = { editingAbout = false },
            onSave = {
                editingAbout = false
                onSetEntities(shown.mission.spaceId, it)
            },
        )
    }

    confirming?.let { action ->
        MoveDialog(
            action = action,
            onDismiss = { confirming = null },
            onConfirm = { reason ->
                confirming = null
                onMove(action.toState, reason)
            },
        )
    }
}

@Composable
private fun MissionHero(snapshot: MissionSnapshot) {
    val m = snapshot.mission
    val g = graphColors
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SpaceTag(m.spaceId)
        Row(verticalAlignment = Alignment.CenterVertically) {
            MissionGlyph(m.state, Modifier.size(64.dp))
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Pill(
                    missionStateName(m.state),
                    when (m.state) {
                        MissionStates.REVIEW -> MaterialTheme.colorScheme.primary
                        MissionStates.BLOCKED -> g.doubt
                        else -> g.missionText
                    },
                )
                val meta = listOfNotNull(
                    m.dueAt?.let { dueLabel(it) },
                    m.updatedAt?.let { "Changed ${relativeLabel(it)}" },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (m.objective.isNotBlank()) Text(m.objective, style = MaterialTheme.typography.bodyLarge)
        m.stateReason?.takeIf { it.isNotBlank() }?.let {
            Text(
                "Why: $it",
                style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        m.definitionOfDone?.takeIf { it.isNotBlank() }?.let {
            Surface(shape = RoundedCornerShape(14.dp), color = g.mission.copy(alpha = 0.10f), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_lucide_circle_check),
                        contentDescription = null,
                        tint = g.missionText,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Done when", style = MaterialTheme.typography.labelMedium, color = g.missionText)
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun MissionActions(
    state: String,
    saving: Boolean,
    onMoveOrganization: (() -> Unit)?,
    onAction: (MissionAction) -> Unit,
) {
    val actions = missionActions(state)
    val (fill, onFill) = missionActionColors()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        actions.forEach { action ->
            if (action.primary) {
                Button(
                    onClick = { onAction(action) },
                    enabled = !saving,
                    colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = onFill),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(action.label, fontWeight = FontWeight.SemiBold) }
            } else {
                OutlinedButton(
                    onClick = { onAction(action) },
                    enabled = !saving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        action.label,
                        color = if (action.toState == MissionStates.ABANDONED) graphColors.danger else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        onMoveOrganization?.let {
            // A queued change of state goes first: the move names the version seen.
            TextButton(onClick = it, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Move to another organization")
            }
        }
    }
}

@Composable
private fun MoveDialog(action: MissionAction, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    val ok = !action.needsReason || reason.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${action.label}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when (action.toState) {
                        MissionStates.DONE -> "Only a person closes a mission. Say what finished it, so it can be checked later."
                        MissionStates.ABANDONED -> "The mission and its history are kept. Say why it stops here."
                        MissionStates.BLOCKED -> "Say what it is waiting on."
                        else -> "This is recorded on the mission's history."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text(if (action.needsReason) "Reason" else "Reason (optional)") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().fitAboveKeyboard(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason) }, enabled = ok) { Text(action.label) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun QuietLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

/** A claim in a mission, drawn with its standing: the same encodings as on the map. */
@Composable
private fun ClaimLine(
    statement: String,
    detail: String?,
    standing: org.positronicbrain.robbie.core.ClaimStanding,
    onClick: (() -> Unit)?,
) {
    val g = graphColors
    val icons = rememberGraphIcons()
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Open review", role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { stateDescription = standing.label },
    ) {
        Canvas(Modifier.size(36.dp).clearAndSetSemantics { }) {
            val c = center
            val r = 10.dp.toPx()
            val d = density
            drawPath(nodePath(NodeShape.ROUNDED_SQUARE, c, r), g.claim)
            drawClaimStanding(standing, NodeShape.ROUNDED_SQUARE, c, r, g, g.claim, d)
            drawIcon(icons.claim, c, r * 1.1f, g.onNode)
            drawStandingBadge(standing, c, r, g, icons, 6.dp.toPx())
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(voicesShown(statement), style = MaterialTheme.typography.bodyLarge)
            detail?.let {
                Text(
                    voicesShown(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = when (standing) {
                        org.positronicbrain.robbie.core.ClaimStanding.CONTESTED -> g.danger
                        org.positronicbrain.robbie.core.ClaimStanding.IN_DOUBT -> g.doubt
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/** One event on the history spine: a small dot in the colour of what it was about. */
@Composable
private fun TimelineRow(entry: TimelineEntry, last: Boolean, missionTitle: String) {
    val line = describeTimeline(entry).let { if (it.detail == missionTitle) it.copy(detail = null) else it }
    val g = graphColors
    val color = when (line.kind) {
        "mission" -> g.mission
        "question" -> MaterialTheme.colorScheme.primary
        "claim" -> g.claim
        "decision" -> g.evidence
        else -> MaterialTheme.colorScheme.outline
    }
    val spine = MaterialTheme.colorScheme.outlineVariant
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(start = 20.dp, end = 20.dp)
            .semantics(mergeDescendants = true) { },
    ) {
        Canvas(Modifier.width(24.dp).fillMaxHeight().clearAndSetSemantics { }) {
            val x = size.width / 2
            val y = 14.dp.toPx()
            if (!last) drawLine(spine, Offset(x, y), Offset(x, size.height), strokeWidth = 2f * density)
            drawLine(spine, Offset(x, 0f), Offset(x, y), strokeWidth = 2f * density, cap = StrokeCap.Round)
            if (line.kind == "mission") {
                drawPath(nodePath(NodeShape.DIAMOND, Offset(x, y), 5.dp.toPx()), color)
            } else {
                drawCircle(color, 5.dp.toPx(), Offset(x, y))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(top = 4.dp, bottom = 12.dp)) {
            Text(line.text, style = MaterialTheme.typography.bodyMedium)
            line.detail?.let {
                Text(voicesShown(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(relativeLabel(entry.occurredAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Open questions
// ---------------------------------------------------------------------------------------------

@Composable
fun OpenQuestionsScreen(
    questions: List<OpenQuestion>?,
    loading: Boolean,
    error: String?,
    message: String?,
    queuedLoops: Set<String>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenMission: (String) -> Unit,
    onAnswer: (OpenQuestion, String) -> Unit,
    onDismissProposal: (OpenQuestion) -> Unit,
    onDismissMessage: () -> Unit,
    filter: String?,
    onChooseFilter: (String?) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ShowMessages(message, snackbar, onDismissMessage)
    LaunchedEffect(Unit) { onRefresh() }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { RobbieTopBar("Open questions", onBack, scroll) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading && questions != null,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                item(key = "space-filter") {
                    SpaceFilterChip(filter, onChooseFilter, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                if (error != null) item(key = "error") {
                    ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                when {
                    questions == null && loading -> item(key = "loading") {
                        Column(
                            Modifier.fillMaxWidth().padding(48.dp).semantics { contentDescription = "Loading open questions" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { CircularProgressIndicator() }
                    }
                    questions == null -> item(key = "unknown") {
                        KindEmptyState(
                            NodeShape.CIRCLE, MaterialTheme.colorScheme.primary, R.drawable.ic_lucide_message_circle_question,
                            title = "Questions are not loaded",
                            detail = "This phone could not reach the brain. Pull down to try again.",
                            action = "Try again", onAction = onRefresh,
                        )
                    }
                    questions.isEmpty() -> item(key = "empty") {
                        KindEmptyState(
                            NodeShape.CIRCLE, graphColors.evidence, R.drawable.ic_lucide_check,
                            title = "No open questions",
                            detail = "When something is waiting on an answer, a risk or a follow-up, it shows up here, with or without a mission.",
                            outline = Outline.SOLID,
                        )
                    }
                    else -> {
                        val proposed = questions.count { openQuestionState(it.loop) == OpenQuestionState.PROPOSED }
                        if (proposed > 0) item(key = "hint") {
                            QuietLine(
                                if (proposed == 1) {
                                    "An agent suggested an answer to one of these. Accept it, or answer in your own words."
                                } else {
                                    "Agents suggested answers to $proposed of these. Accept them, or answer in your own words."
                                },
                            )
                        }
                        items(questions, key = { it.loop.id }) { q ->
                            QuestionCard(
                                question = q,
                                showMission = true,
                                queued = q.loop.id in queuedLoops,
                                onAnswer = { onAnswer(q, it) },
                                onDismissProposal = { onDismissProposal(q) },
                                onOpenMission = q.missionId?.let { id -> { onOpenMission(id) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One open question: what is asked, an agent's proposed answer with Accept and Dismiss when there
 * is one, and a field for the person's own answer. Once queued the controls give way to "waiting
 * to send", so the same answer cannot be given twice from a tunnel.
 */
@Composable
fun QuestionCard(
    question: OpenQuestion,
    showMission: Boolean,
    queued: Boolean,
    onAnswer: (String) -> Unit,
    onDismissProposal: () -> Unit,
    onOpenMission: (() -> Unit)? = null,
) {
    val g = graphColors
    val loop = question.loop
    val state = openQuestionState(loop)
    val accent = when (state) {
        OpenQuestionState.OVERDUE -> g.doubt
        else -> MaterialTheme.colorScheme.primary
    }
    var answering by rememberSaveable(loop.id) { mutableStateOf(false) }
    var answer by rememberSaveable(loop.id) { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (state == OpenQuestionState.PROPOSED) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SpaceTag(question.spaceId)
            val missionTitle = question.missionTitle
            if (showMission && question.missionId != null && missionTitle != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .then(
                            if (onOpenMission != null) {
                                Modifier.clickable(onClickLabel = "Open mission", role = Role.Button, onClick = onOpenMission)
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    MissionGlyph(MissionStates.ACTIVE, Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        missionTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = g.missionText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                NodeGlyph(
                    NodeShape.CIRCLE,
                    Outline.DASHED,
                    accent,
                    painterResource(if (state == OpenQuestionState.OVERDUE) R.drawable.ic_lucide_clock else R.drawable.ic_lucide_message_circle_question),
                    Modifier.size(36.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(loop.question, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val waitingOn = loop.blockedOn?.takeIf { it.isNotBlank() }
                        // "Waiting on Ines" already says the type; the bare type is for the rest.
                        if (waitingOn == null || loop.loopType != "waiting_on") Pill(loopTypeName(loop.loopType))
                        waitingOn?.let { Pill("Waiting on $it") }
                        loop.dueAt?.let {
                            Pill(
                                if (state == OpenQuestionState.OVERDUE) "Overdue" else dueLabel(it),
                                if (state == OpenQuestionState.OVERDUE) g.doubt else null,
                            )
                        }
                    }
                }
            }

            if (queued) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                    Icon(painterResource(R.drawable.ic_lucide_cloud_upload), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Your answer is waiting to send.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }

            val proposal = loop.proposedAnswer?.takeIf { it.isNotBlank() }
            if (proposal != null) {
                Surface(shape = RoundedCornerShape(12.dp), color = accent.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_lucide_bot), contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "An agent suggests" + (loop.proposedAt?.let { ", ${relativeLabel(it)}" } ?: ""),
                                style = MaterialTheme.typography.labelLarge,
                                color = accent,
                            )
                        }
                        Text("“$proposal”", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Not settled until you accept it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onAnswer(proposal) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(painterResource(R.drawable.ic_lucide_check), contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Accept")
                            }
                            TextButton(onClick = onDismissProposal, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dismiss") }
                        }
                    }
                }
            }

            if (!answering) {
                OutlinedButton(onClick = { answering = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(painterResource(R.drawable.ic_lucide_pen_line), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (proposal != null) "Answer in my own words" else "Answer")
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        label = { Text("Your answer") },
                        minLines = 1,
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.weight(1f).fitAboveKeyboard(),
                    )
                    IconButton(
                        onClick = {
                            if (answer.isNotBlank()) {
                                onAnswer(answer)
                                answering = false
                                answer = ""
                            }
                        },
                        enabled = answer.isNotBlank(),
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_lucide_send), contentDescription = "Send answer", tint = if (answer.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
