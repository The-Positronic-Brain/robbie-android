package org.positronicbrain.robbie.phone.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import org.positronicbrain.robbie.core.hasUnnamedVoice
import org.positronicbrain.robbie.core.moveTargets
import org.positronicbrain.robbie.core.writable
import android.widget.Toast
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import org.positronicbrain.robbie.core.OutboxNote
import org.positronicbrain.robbie.core.NOTE_KIND_AUDIO
import org.positronicbrain.robbie.core.NOTE_KIND_TEXT
import org.positronicbrain.robbie.core.CaptureState
import org.positronicbrain.robbie.core.noteMissionChoices
import org.positronicbrain.robbie.core.stillWaiting
import org.positronicbrain.robbie.core.inView
import org.positronicbrain.robbie.phone.audio.NotePlayer

/** The written note's snackbar: the undo offer, and short confirmations. */
@Composable
private fun noteSnackbar(state: NotesState, model: NotesViewModel): SnackbarHostState {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            model.dismissMessage()
        }
    }
    UndoSnackbar(state.undo, snackbar, model::undoNoteDecision, model::undoShown)
    return snackbar
}

/**
 * The app's screens, and how you get back out of them.
 *
 * A real back stack, which the app did not have. A note used to be an overlay drawn on top of
 * the list, so the system back gesture — the one people actually use — skipped past it and
 * closed the app, losing whatever was on screen. With a NavHost, back means "one step back"
 * everywhere: from a note to the list, from the inbox to the list, and from the list out of the
 * app, which is the only place leaving is the right answer.
 *
 * Fourteen routes and no more. Every one of them is somewhere a person goes on purpose; a phone
 * with a drawer full of screens is a phone whose front page failed.
 */
object Routes {
    const val NOTES = "notes"
    const val ALL_NOTES = "notes/all"
    const val SUGGESTIONS = "suggestions"
    const val MISSION_WRITE = "write/mission/{missionId}/{spaceId}"
    fun missionWrite(missionId: String, spaceId: String) = "write/mission/$missionId/$spaceId"
    const val NOTE = "note/{evidenceId}?voices={voices}"
    const val INBOX = "inbox"
    const val SETTINGS = "settings"
    const val REVIEW = "review"
    const val WRITE = "write"
    const val KNOWN = "known"
    const val SEARCH = "search"
    const val GRAPH = "graph"
    const val MISSIONS = "missions"
    const val NEW_MISSION = "missions/new"
    const val MISSION = "mission/{missionId}"
    const val QUESTIONS = "questions"

    /** [nameVoices] opens the note with the naming dialog up. */
    fun note(evidenceId: String, nameVoices: Boolean = false) = "note/$evidenceId?voices=$nameVoices"
    fun mission(missionId: String) = "mission/$missionId"
}

@Composable
fun RobbieNavHost(
    navController: NavHostController,
    state: NotesState,
    model: NotesViewModel,
    player: NotePlayer,
    recording: Boolean,
    elapsedMs: Long,
    amplitude: Int,
    notificationsPermitted: Boolean,
    serverAddress: String?,
    /** The destination of the recording in progress, fixed when it started. */
    recordingSpaceId: String?,
    /** Run after unpairing, for what only the activity holds. */
    onUnpaired: () -> Unit,
    onToggleRecording: (title: String, diarize: Boolean) -> Unit,
    onToggleMissionRecording: (missionId: String, spaceId: String) -> Unit,
    captureState: CaptureState,
    onDescribeRecording: (title: String, diarize: Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onLoadPlayback: (String) -> Unit,
) {
    val playback by player.state.collectAsState()
    // Read from the queued payloads off this thread, when the queue changes.
    val queuedLoops = state.pendingView.answeredLoops
    val pendingNew = state.pendingView.newMissions
    val pendingMoves = state.pendingView.missionMoves

    val filter = state.viewFilter
    val context = LocalContext.current
    LaunchedEffect(state.deleted) {
        if (state.deleted.isEmpty()) return@LaunchedEffect
        val open = navController.currentBackStackEntry
        if (open?.destination?.route == Routes.NOTE && open.arguments?.getString("evidenceId") in state.deleted) {
            player.release()
            navController.popBackStack()
        }
        Toast.makeText(context, "Note deleted", Toast.LENGTH_SHORT).show()
        model.deletionShown()
    }

    CompositionLocalProvider(LocalSpaces provides state.spaces) {
    state.moving?.let { asked ->
        MoveMissionDialog(
            asked,
            targets = moveTargets(state.spaces, asked.sourceId),
            source = state.spaces.firstOrNull { it.id == asked.sourceId },
            onChoose = model::chooseMoveTarget,
            onMove = model::confirmMoveMission,
            onCancel = model::cancelMoveMission,
        )
    }
    state.renaming?.let { RenameDialog(it, model::rename, model::cancelRename) }
    state.deletion?.let { DeleteNoteDialog(it, model::confirmDeletion, model::cancelDeletion) }
    NavHost(navController = navController, startDestination = Routes.NOTES) {
        composable(Routes.NOTES) {
            NotesScreen(
                state = state,
                recording = recording,
                elapsedMs = elapsedMs,
                amplitude = amplitude,
                onToggleRecording = onToggleRecording,
                onRefresh = { model.refresh(userInitiated = true) },
                onOpen = { navController.navigate(Routes.note(it)) },
                onDiscard = { note: OutboxNote -> model.discard(note) },
                onSendAgain = model::sendAgain,
                onDeleteUnsent = model::askDeleteUnsent,
                onRenameUnsent = model::askRenameUnsent,
                onNameRecording = { model.askRenameUnsent(it, NOTE_KIND_AUDIO) },
                onSavedShown = model::savedRecordingShown,
                onOpenInbox = { navController.navigate(Routes.INBOX) },
                onOpenReview = { navController.navigate(Routes.REVIEW) },
                onOpenKnown = { navController.navigate(Routes.KNOWN) },
                onOpenSearch = { navController.navigate(Routes.SEARCH) },
                onOpenGraph = { navController.navigate(Routes.GRAPH) },
                onOpenMission = { mission -> navController.navigate(Routes.mission(mission.id)) },
                onOpenMissions = { navController.navigate(Routes.MISSIONS) },
                onOpenQuestions = { navController.navigate(Routes.QUESTIONS) },
                onWrite = { navController.navigate(Routes.WRITE) },
                onDismissCommand = model::dismissCommand,
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onDismissMessage = model::dismissMessage,
                recordingSpaceId = recordingSpaceId,
                onChooseDestination = model::chooseDestination,
                onChooseFilter = model::chooseViewFilter,
                onChooseForRecording = model::chooseForRecording,
                onChooseForCommand = model::chooseForCommand,
                onClaimWatchNote = model::claimWatchNote,
                onDiscardWatchNote = model::discardWatchNote,
                onClaimStray = model::claimStray,
                onDiscardStray = model::discardStray,
                onDescribeRecording = onDescribeRecording,
                onOpenAllNotes = { navController.navigate(Routes.ALL_NOTES) },
                suggestionCount = stillWaiting(state.suggestions.orEmpty(), state.pendingView.noteDecisions)
                    .count { inView(it.spaceId, filter) },
                onOpenSuggestions = { navController.navigate(Routes.SUGGESTIONS) },
                onDismissInterrupted = model::acknowledgeInterrupted,
            )
        }

        composable(Routes.SUGGESTIONS) {
            SuggestionsScreen(
                notes = stillWaiting(state.suggestions.orEmpty(), state.pendingView.noteDecisions)
                    .filter { inView(it.spaceId, filter) },
                error = state.error,
                message = state.message,
                undo = state.undo,
                onBack = { navController.popBackStack() },
                onRefresh = model::loadSuggestions,
                onDismissError = model::dismissError,
                onOpenNote = { navController.navigate(Routes.note(it)) },
                onDecide = model::decideNote,
                onUndo = model::undoNoteDecision,
                onUndoShown = model::undoShown,
                onDismissMessage = model::dismissMessage,
            )
        }

        composable(Routes.ALL_NOTES) {
            LaunchedEffect(Unit) { model.openAllNotes() }
            AllNotesScreen(
                state = state,
                onRenameUnsent = model::askRenameUnsent,
                onBack = { navController.popBackStack() },
                onSearch = model::searchNotes,
                onKind = model::filterNotesByKind,
                onChooseFilter = model::chooseViewFilter,
                onRefresh = { model.reloadNotes(pulled = true) },
                onMore = model::loadMoreNotes,
                onOpen = { navController.navigate(Routes.note(it)) },
            )
        }

        composable(
            Routes.NOTE,
            arguments = listOf(
                navArgument("evidenceId") { type = NavType.StringType },
                navArgument("voices") {
                    type = NavType.BoolType
                    defaultValue = false
                },
            ),
        ) { entry ->
            val evidenceId = entry.arguments?.getString("evidenceId").orEmpty()

            // Opening is keyed on the id, so returning to a note already loaded does not refetch
            // it, and arriving from a notification loads the right one without a special case.
            LaunchedEffect(evidenceId) {
                model.open(evidenceId)
                if (!model.isWritten(evidenceId)) onLoadPlayback(evidenceId)
            }

            val gone = state.goneNote == evidenceId
            // Nothing of a note that is gone goes on playing.
            LaunchedEffect(gone) { if (gone) player.release() }

            val detail = state.open
            val written = state.written
            // Asked for by the link that brought us here; once, so closing it keeps it closed.
            var askVoices by rememberSaveable { mutableStateOf(entry.arguments?.getBoolean("voices") == true) }
            LaunchedEffect(askVoices, detail?.id) {
                if (askVoices && detail?.id == evidenceId && hasUnnamedVoice(detail.transcript)) {
                    model.askVoices(evidenceId)
                    askVoices = false
                }
            }
            // A row still on this phone is asked for by its own id until the server names it.
            // The missions under either kind of note, once the server has been asked.
            val noteMissions: @Composable (String, String) -> Unit = { noteId, spaceId ->
                val view = state.noteMissions
                if (view != null && view.evidenceId == noteId && !view.unsupported) {
                    NoteMissionsSection(
                        spaceId = spaceId,
                        choices = noteMissionChoices(
                            noteId, spaceId, view.answer, state.missions, state.pendingView.noteDecisions,
                        ),
                        failed = view.failed,
                        onOpenMission = { navController.navigate(Routes.mission(it)) },
                        onDecide = { decision, mission, seen -> model.decideNote(decision, spaceId, mission, noteId, seen) },
                    )
                }
            }
            val mine = written != null &&
                (written.id == evidenceId || state.local.any { it.rowId == evidenceId && it.item.id == written.id })
            val unsent = state.local.firstOrNull { !it.sent && it.rowId == evidenceId }
            val shownId = when {
                unsent != null -> null
                mine -> written?.id
                else -> detail?.id?.takeIf { it == evidenceId }
            }
            LaunchedEffect(shownId) { shownId?.let(model::loadDeletion) }
            LaunchedEffect(shownId) { if (shownId != null) model.checkRename() }
            fun renameShown(spaceId: String, title: String?, auto: Boolean): (() -> Unit)? =
                shownId?.takeIf { state.canRename == true && state.spaces.writable().any { it.id == spaceId } }
                    ?.let { id -> { model.askRename(Renaming(id, RenameTarget.SERVER, title.orEmpty(), auto)) } }
            val mayDelete = shownId != null && state.deletable?.first == shownId && state.deletable.second.canDelete
            if (written != null && mine) {
                WrittenNoteScreen(
                    note = written,
                    claims = state.writtenClaims,
                    onBack = {
                        model.closeDetail()
                        navController.popBackStack()
                    },
                    onOpenReview = { navController.navigate(Routes.REVIEW) },
                    snackbar = noteSnackbar(state, model),
                    missions = { noteMissions(written.id, written.spaceId) },
                    onCheckProcessed = { model.checkProcessed(written.id) },
                    onRename = if (unsent != null) {
                        { model.askRenameUnsent(unsent.rowId, NOTE_KIND_TEXT) }
                    } else {
                        renameShown(written.spaceId, written.title, written.titleIsAuto)
                    },
                    onDelete = when {
                        unsent != null -> ({ model.askDeleteUnsent(unsent.rowId, NOTE_KIND_TEXT, written.spaceId) })
                        mayDelete -> ({ model.askDelete(written.id, NOTE_KIND_TEXT, written.spaceId, evidenceId) })
                        else -> null
                    },
                )
            } else if (detail != null && detail.id == evidenceId) {
                TranscriptScreen(
                    detail = detail,
                    missions = state.missions,
                    playback = playback,
                    saving = state.savingTranscript,
                    message = state.message,
                    onBack = {
                        // Stop the audio on the way out. A recording that keeps playing from a
                        // screen the person has left is the phone talking to itself.
                        player.release()
                        model.closeDetail()
                        navController.popBackStack()
                    },
                    onTogglePlay = player::toggle,
                    onSeek = { player.seekTo(it) },
                    onSave = { edits -> model.saveTranscript(evidenceId, edits) },
                    naming = state.namingVoices?.takeIf { it.evidenceId == detail.id },
                    onNameVoices = { focus -> model.askVoices(evidenceId, focus) },
                    onSaveVoices = model::saveVoices,
                    onCloseVoices = model::closeVoices,
                    onCite = model::cite,
                    onDismissMessage = model::dismissMessage,
                    undo = state.undo,
                    onUndo = model::undoNoteDecision,
                    onUndoShown = model::undoShown,
                    noteMissions = { noteMissions(detail.id, detail.spaceId) },
                    onRename = renameShown(detail.spaceId, detail.title, detail.titleIsAuto),
                    onDelete = if (mayDelete) {
                        { model.askDelete(detail.id, NOTE_KIND_AUDIO, detail.spaceId, evidenceId) }
                    } else {
                        null
                    },
                )
            } else {
                // Fetching, or nothing cached and no signal. Either way the screen says which
                // rather than showing a blank that looks broken.
                LoadingNote(
                    gone = gone,
                    loading = state.openingNote,
                    error = state.error,
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(Routes.INBOX) {
            InboxScreen(
                notifications = state.notifications,
                unreadCount = state.unreadCount,
                onBack = { navController.popBackStack() },
                onOpen = { notification ->
                    // Read, then go. Marking first means a notification about a note that has
                    // since been deleted still stops nagging when the person has read it.
                    if (notification.readAt == null) model.markRead(listOf(notification.id))
                    val subjectId = notification.subjectId
                    when {
                        subjectId == null -> Unit
                        notification.subjectType == "evidence" -> navController.navigate(Routes.note(subjectId))
                        notification.subjectType == "mission" -> navController.navigate(Routes.mission(subjectId))
                        notification.subjectType == "claim" -> navController.navigate(Routes.REVIEW)
                    }
                },
                onMarkAllRead = { model.markRead(null) },
                onRefresh = model::loadInbox,
            )
        }

        composable(
            Routes.MISSION_WRITE,
            arguments = listOf(
                navArgument("missionId") { type = NavType.StringType },
                navArgument("spaceId") { type = NavType.StringType },
            ),
        ) { entry ->
            val missionId = entry.arguments?.getString("missionId").orEmpty()
            val spaceId = entry.arguments?.getString("spaceId").orEmpty()
            WriteScreen(
                onBack = { navController.popBackStack() },
                destination = state.destination,
                onChooseDestination = model::chooseDestination,
                mission = spaceId to (
                    state.mission?.mission?.takeIf { it.id == missionId }?.title
                        ?: state.missions.firstOrNull { it.id == missionId }?.title
                    ),
                onSave = { title, text, done ->
                    model.writeNote(title, text, missionId to spaceId) { error ->
                        done(error)
                        if (error == null && navController.currentBackStackEntry?.id == entry.id) {
                            navController.popBackStack()
                        }
                    }
                },
            )
        }

        composable(Routes.WRITE) { entry ->
            // Read once per visit to this editor; the editor keeps its own text after that.
            val shared = remember(entry.id) { model.takeSharedDraft() }
            WriteScreen(
                onBack = { navController.popBackStack() },
                initialTitle = shared?.first.orEmpty(),
                initialText = shared?.second.orEmpty(),
                destination = state.destination,
                onChooseDestination = model::chooseDestination,
                onSave = { title, text, done ->
                    model.writeNote(title, text) { error ->
                        done(error)
                        // Close only this editor, and only if it is still the screen showing.
                        // A save that finishes after the person already went back must not pop
                        // whatever they are looking at now.
                        if (error == null &&
                            navController.currentBackStackEntry?.id == entry.id
                        ) {
                            navController.popBackStack()
                        }
                    }
                },
            )
        }

        composable(Routes.REVIEW) {
            ReviewScreen(
                claims = state.review,
                loading = state.loadingReview,
                queuedCommands = state.queuedCommands,
                error = state.error,
                message = state.message,
                onBack = { navController.popBackStack() },
                onRefresh = { model.loadReview() },
                onAccept = model::acceptClaim,
                onWithdraw = model::withdrawClaim,
                onNameVoices = { navController.navigate(Routes.note(it, nameVoices = true)) },
                onDismissMessage = model::dismissMessage,
            )
        }

        composable(Routes.KNOWN) {
            KnownScreen(
                beliefs = state.known?.filter { inView(it.spaceId, filter) },
                filter = filter,
                onChooseFilter = model::chooseViewFilter,
                truncated = state.knownTruncated,
                missesRecent = state.knownMissesRecent,
                loading = state.loadingKnown,
                queuedCommands = state.queuedCommands,
                error = state.error,
                message = state.message,
                onBack = { navController.popBackStack() },
                onRefresh = { model.loadKnown() },
                onWithdraw = model::withdrawBelief,
                onOpenGraph = { navController.navigate(Routes.GRAPH) },
                onDismissMessage = model::dismissMessage,
            )
        }

        composable(Routes.GRAPH) {
            GraphScreen(
                loaded = state.graph,
                spaceChoice = state.graphSpace,
                onChooseSpace = model::chooseGraphSpace,
                layout = state.graphLayout,
                loading = state.loadingGraph,
                error = state.error,
                voiceNoteIds = state.graph?.nodes.orEmpty().filter { it.kind == "evidence" }.map { it.id }.toSet(),
                doubtIds = state.review.orEmpty().filter { it.inDoubt }.map { it.id }.toSet(),
                onBack = { navController.popBackStack() },
                onRefresh = {
                    model.loadGraph()
                    model.loadReview()
                },
                onOpenNote = { navController.navigate(Routes.note(it)) },
                onOpenReview = { navController.navigate(Routes.REVIEW) },
                onWithdraw = model::withdrawBelief,
            )
        }

        composable(Routes.MISSIONS) {
            MissionsScreen(
                // Offline and never loaded: the open missions this phone remembers, not nothing.
                missions = (state.allMissions ?: state.missions.takeIf { it.isNotEmpty() })
                    ?.filter { inView(it.spaceId, filter) },
                filter = filter,
                onChooseFilter = model::chooseViewFilter,
                pending = pendingNew.filter { inView(it.spaceId, filter) },
                refused = state.pendingView.refusedMissions,
                onDismissRefused = { model.dismissCommand(it.command) },
                moves = pendingMoves,
                loading = state.loadingMissions,
                error = state.error,
                message = state.message,
                onBack = { navController.popBackStack() },
                onRefresh = model::loadMissions,
                onOpen = { navController.navigate(Routes.mission(it)) },
                onNew = { navController.navigate(Routes.NEW_MISSION) },
                onOpenQuestions = { navController.navigate(Routes.QUESTIONS) },
                onDismissMessage = model::dismissMessage,
            )
        }

        composable(Routes.NEW_MISSION) { entry ->
            NewMissionScreen(
                filter = filter,
                recording = state.destination?.id,
                error = state.error,
                onBack = { navController.popBackStack() },
                onCreate = { title, objective, doneWhen, start, organization ->
                    model.createMission(title, objective, doneWhen, start, organization) {
                        // The mission is queued, with no id yet: back to the list, where it
                        // shows as waiting to send. Only if the form is still showing.
                        if (navController.currentBackStackEntry?.id == entry.id) {
                            navController.popBackStack()
                        }
                    }
                },
            )
        }

        composable(
            Routes.MISSION,
            arguments = listOf(navArgument("missionId") { type = NavType.StringType }),
        ) { entry ->
            val missionId = entry.arguments?.getString("missionId").orEmpty()
            LaunchedEffect(missionId) { model.openMission(missionId) }
            val spaceId = state.mission?.mission?.takeIf { it.id == missionId }?.spaceId
            LaunchedEffect(missionId, spaceId) { if (spaceId != null) model.loadMovable(missionId) }
            MissionScreen(
                onMoveOrganization = spaceId
                    ?.takeIf { state.movableMission == missionId && moveTargets(state.spaces, it).isNotEmpty() }
                    ?.let { source -> { model.askMoveMission(missionId, source) } },
                savedRecording = state.savedRecording,
                onNameRecording = { model.askRenameUnsent(it, NOTE_KIND_AUDIO) },
                onSavedShown = model::savedRecordingShown,
                missionId = missionId,
                snapshot = state.mission,
                timeline = state.missionTimeline,
                loading = state.loadingMission,
                error = state.error,
                message = state.message,
                queuedLoops = queuedLoops,
                queuedMove = pendingMoves[missionId],
                onBack = { navController.popBackStack() },
                onRefresh = { model.openMission(missionId) },
                onMove = { to, reason -> model.moveMission(missionId, to, reason) },
                onAnswer = model::answerQuestion,
                onDismissProposal = model::dismissProposedAnswer,
                onOpenReview = { navController.navigate(Routes.REVIEW) },
                onDismissMessage = model::dismissMessage,
                queued = state.pendingView,
                gone = state.goneMission == missionId,
                entities = state.mission?.mission?.spaceId?.let { state.entities?.of(it) },
                undo = state.undo,
                onUndo = model::undoNoteDecision,
                onUndoShown = model::undoShown,
                onOpenNote = { navController.navigate(Routes.note(it)) },
                onNameVoices = { navController.navigate(Routes.note(it, nameVoices = true)) },
                onDecideNote = { decision, spaceId, note, seen ->
                    model.decideNote(decision, spaceId, missionId, note, seen)
                },
                onLoadEntities = model::loadEntities,
                onSetEntities = { spaceId, ids -> model.setMissionEntities(spaceId, missionId, ids) },
                recording = captureState,
                elapsedMs = elapsedMs,
                onToggleRecording = { spaceId -> onToggleMissionRecording(missionId, spaceId) },
                onWrite = { spaceId -> navController.navigate(Routes.missionWrite(missionId, spaceId)) },
                unsentHere = state.local.count { !it.sent && it.item.missionId == missionId },
            )
        }

        composable(Routes.QUESTIONS) {
            OpenQuestionsScreen(
                questions = state.openQuestions?.filter { inView(it.spaceId, filter) },
                filter = filter,
                onChooseFilter = model::chooseViewFilter,
                loading = state.loadingQuestions,
                error = state.error,
                message = state.message,
                queuedLoops = queuedLoops,
                onBack = { navController.popBackStack() },
                onRefresh = { model.loadOpenQuestions() },
                onOpenMission = { navController.navigate(Routes.mission(it)) },
                onAnswer = model::answerQuestion,
                onDismissProposal = model::dismissProposedAnswer,
                onDismissMessage = model::dismissMessage,
            )
        }

        composable(Routes.SEARCH) {
            SearchScreen(
                query = state.searchQuery,
                hits = state.searchHits,
                degraded = state.searchDegraded,
                searching = state.searching,
                searched = state.searched,
                voiceNoteIds = state.searchHits.map { it.evidenceId }.toSet(),
                error = state.error,
                onBack = { navController.popBackStack() },
                onSearch = model::search,
                onOpenNote = { navController.navigate(Routes.note(it)) },
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                preferences = state.preferences,
                devices = state.devices,
                serverAddress = serverAddress,
                notificationsPermitted = notificationsPermitted,
                onBack = { navController.popBackStack() },
                onLoad = {
                    model.loadPreferences()
                    model.loadDevices()
                    model.loadRereadSupport()
                },
                onSave = model::savePreferences,
                onRevokeDevice = model::revokeDevice,
                reread = state.reread,
                onReread = model::rereadCorrected,
                onRequestNotificationPermission = onRequestNotificationPermission,
                unsent = model.unsentItems(),
                recording = recording,
                onUnpair = {
                    onUnpaired()
                    model.unpair()
                    // Nothing to go back to: the whole stack belonged to a session that no
                    // longer exists.
                    navController.popBackStack(Routes.NOTES, inclusive = false)
                },
            )
        }
    }
    }
}
